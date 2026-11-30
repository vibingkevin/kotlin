/*
 * Copyright (C) 2026 Huawei Device Co., Ltd.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the LICENSE file.
 */

#include "LockRegistry.hpp"

#include <algorithm>
#include <atomic>
#include <chrono>
#include <condition_variable>
#include <cstdio>
#include <cstring>
#include <memory>
#include <mutex>
#include <set>
#include <string>
#include <string_view>
#include <thread>
#include <unordered_map>
#include <unordered_set>
#include <utility>
#include <vector>

#include "DisallowSafepointScope.h"
#include "Logging.hpp"
#include "Porting.h"
#include "StackTrace.hpp"

#if ENABLE_LOCK_REGISTRY
#include "ThreadDump.hpp"
#include "concurrent/UtilityThread.hpp"
#endif

using namespace kotlin;

#if ENABLE_LOCK_REGISTRY

namespace {

// Same path as MemoryDump: RuntimeLog -> StderrLogger -> consoleErrorUtf8 (hilog on OHOS).
constexpr auto kTagLockRegistry = logging::Tag::kRT;
constexpr const char* kKotlinLockType = "kotlin.native.concurrent.Lock";
constexpr uint64_t kDefaultWatchdogIntervalMs = 1000;
constexpr uint64_t kDefaultContentionTimeoutMs = 5000;
constexpr size_t LOCK_CAPTURE_SKIP_FRAMES = 2;
constexpr size_t LOCK_REPORT_MESSAGE_RESERVE_BYTES = 256;

struct CapturedStack {
    StackTrace<> frames;
};

struct Waiter {
    uint64_t tid = 0;
    uint64_t waitSinceMs = 0;
    // Captured only from notifyBeforeLock (contention/waiting); uncontended acquires capture no stack.
    CapturedStack stack;
    bool timeoutReported = false;
};

struct LockEntry {
    uint64_t lockId = 0;
    const char* lockType = nullptr;
    uint64_t holderTid = 0; // 0 = no holder
    uint32_t reentrantCount = 0;
    // The holder's acquire stack is not cached here: the uncontended path captures nothing; at report time it is
    // reconstructed from the waiters table (in a cycle the holder is usually waiting on another lock).
    // Cross-thread capture uses ThreadDump when enabled.
    std::vector<Waiter> waiters;
};

enum class KeyKind : uint8_t { kObj, kMutex };

struct LockKey {
    KeyKind kind = KeyKind::kObj;
    uint64_t id = 0;

    bool operator==(const LockKey& other) const noexcept {
        return kind == other.kind && id == other.id;
    }
};

struct LockKeyHash {
    size_t operator()(const LockKey& key) const noexcept {
        return std::hash<uint64_t>{}(key.id) ^ (static_cast<size_t>(key.kind) << 1);
    }
};

std::string formatStack(const CapturedStack& stack) {
    if (stack.frames.size() == 0) {
        // Common when a slow holder is not waiting on another lock;
        // AB-BA cycles are usually recoverable from the waiter table.
        return "  (unavailable; stack captured only on wait path; "
#if KONAN_OHOS
               "cross-thread dump via ThreadDump failed or skipped)\n";
#else
               "cross-thread dump deferred to ThreadDump)\n";
#endif
    }
    auto lines = GetStackTraceStrings(stack.frames.data());
    std::string out;
    for (size_t i = 0; i < lines.size(); ++i) {
        out += "  #";
        out += std::to_string(i);
        out += " ";
        out += lines[i];
        out += "\n";
    }
    return out;
}

CapturedStack captureStack() {
    CapturedStack stack;
    // Skip captureStack / notify* frames, then cap at the user-visible limit
    // (the cap keeps the topmost frames).
    stack.frames = StackTrace<>::current(
            /* skipFrames = */ LOCK_CAPTURE_SKIP_FRAMES, thread_dump::kMaxUserVisibleStackFrames);
    return stack;
}

// Report phase: builds the dual stack from contention stacks on each lock's waiters (no cross-thread capture).
CapturedStack resolveStackFromWaiters(
        const std::unordered_map<uint64_t, CapturedStack>& stacksByTid, uint64_t tid) {
    auto it = stacksByTid.find(tid);
    if (it == stacksByTid.end()) {
        return CapturedStack{};
    }
    return it->second;
}

uint64_t nowMs() noexcept {
    return konan::getTimeMillis();
}

LockKey objKey(uint64_t lockToken) noexcept {
    return LockKey{KeyKind::kObj, lockToken};
}

LockKey mutexKey(const pthread_mutex_t* mutex) noexcept {
    return LockKey{KeyKind::kMutex, static_cast<uint64_t>(reinterpret_cast<uintptr_t>(mutex))};
}

// Unlike RepeatedTimer, the constructor is intentionally non-noexcept so pthread_create
// failures (EAGAIN under thread exhaustion) unwind to LockRegistry catch blocks instead
// of calling std::terminate() on an optional diagnostic path.
class WatchdogTimer final {
public:
    template <typename F>
    WatchdogTimer(std::string_view name, std::chrono::milliseconds interval, F&& task) :
        interval_(interval),
        nextWakeup_(std::chrono::steady_clock::now() + interval_),
        thread_(name, [this, cb = std::forward<F>(task)]() mutable { runLoop(std::move(cb)); }) {}

    ~WatchdogTimer() {
        {
            std::lock_guard<std::mutex> lock(mutex_);
            running_ = false;
            interrupted_ = true;
        }
        wakeupCv_.notify_all();
        if (thread_.joinable()) {
            thread_.join();
        }
    }

    WatchdogTimer(const WatchdogTimer&) = delete;
    WatchdogTimer& operator=(const WatchdogTimer&) = delete;

    void restart(std::chrono::milliseconds interval) noexcept {
        {
            std::lock_guard<std::mutex> lock(mutex_);
            interval_ = interval;
            nextWakeup_ = std::chrono::steady_clock::now() + interval_;
            interrupted_ = true;
        }
        wakeupCv_.notify_all();
    }

private:
    template <typename Task>
    void runLoop(Task task) noexcept {
        std::unique_lock<std::mutex> lock(mutex_);
        while (running_) {
            interrupted_ = false;
            if (wakeupCv_.wait_until(lock, nextWakeup_, [this] { return interrupted_ || !running_; })) {
                continue;
            }
            lock.unlock();
            task();
            lock.lock();
            nextWakeup_ = std::chrono::steady_clock::now() + interval_;
        }
    }

    std::mutex mutex_;
    std::condition_variable wakeupCv_;
    bool running_ = true;
    bool interrupted_ = false;
    std::chrono::milliseconds interval_;
    std::chrono::steady_clock::time_point nextWakeup_;
    UtilityThread thread_;
};

struct ReportEvent {
    uint64_t lockId = 0;
    const char* lockType = nullptr;
    uint64_t holderTid = 0;
    uint64_t waiterTid = 0;
    uint64_t waitMs = 0;
    CapturedStack holderStack;
    CapturedStack waiterStack;
    bool isCycle = false;
};

class LockRegistry {
public:
    static LockRegistry& instance() noexcept {
        static LockRegistry registry;
        return registry;
    }

    void setReportCallback(lock_registry::LockReportCallback callback, void* ctx) noexcept {
        {
            std::lock_guard guard(callbackMutex_);
            reportCtx_ = ctx;
            reportCallback_ = callback;
        }
        if (callback == nullptr) {
            while (inFlightCallbacks_.load(std::memory_order_acquire) != 0) {
                std::this_thread::yield();
            }
        }
    }

    uint64_t getContentionTimeoutMs() const noexcept { return contentionTimeoutMs_.load(std::memory_order_relaxed); }
    uint64_t getWatchdogIntervalMs() const noexcept { return watchdogIntervalMs_.load(std::memory_order_relaxed); }

    void setLogCallback(lock_registry::LogCallback callback) noexcept {
        logCallback_.store(callback, std::memory_order_release);
    }

    void setContentionTimeoutMs(uint64_t timeoutMs) noexcept {
        contentionTimeoutMs_.store(timeoutMs, std::memory_order_relaxed);
    }

    void setWatchdogIntervalMs(uint64_t intervalMs) noexcept {
        if (intervalMs == 0) {
            intervalMs = kDefaultWatchdogIntervalMs;
        }
        watchdogIntervalMs_.store(intervalMs, std::memory_order_relaxed);
        try {
            std::lock_guard<std::mutex> guard(watchdogMutex_);
            const auto interval = std::chrono::milliseconds(intervalMs);
            if (!watchdog_) {
                watchdog_ = std::make_unique<WatchdogTimer>(
                        "LockRegistryWatchdog", interval, [] { LockRegistry::instance().runDetectionPass(); });
                watchdogStarted_.store(true, std::memory_order_release);
                return;
            }
            watchdog_->restart(interval);
        } catch (...) {
            // Keep runtime diagnostics optional if timer allocation or thread creation fails.
        }
    }

    void clear() noexcept {
        std::lock_guard guard(registryLock_);
        byLockId_.clear();
        keyToLockId_.clear();
        cycleReported_.clear();
    }

    void notifyBeforeLock(const LockKey& key, const char* lockType) noexcept {
        try {
        if (!lock_registry::runtimeEnabled()) {
            return;
        }
        auto tid = static_cast<uint64_t>(konan::currentThreadId());
        auto since = nowMs();
        // Publish the waiter before releasing the lock to capture its stack. Otherwise this
        // thread can acquire and release the application lock during capture, then be re-added
        // here as a stale waiter after notifyLockAcquired() already removed its first record.
        uint64_t lockId = 0;
        {
            std::lock_guard guard(registryLock_);
            if (!lock_registry::runtimeEnabled()) {
                return;
            }
            auto& entry = getOrCreateEntryLocked(key, lockType);
            for (const auto& waiter : entry.waiters) {
                if (waiter.tid == tid) {
                    return;
                }
            }
            Waiter waiter;
            waiter.tid = tid;
            waiter.waitSinceMs = since;
            entry.waiters.push_back(std::move(waiter));
            lockId = entry.lockId;
        }
        ensureWatchdogStarted();
        // Capture only on the contention path and never backtrace inside the registry mutex.
        auto stack = captureStack();
        {
            std::lock_guard guard(registryLock_);
            if (!lock_registry::runtimeEnabled()) {
                return;
            }
            auto entryIt = byLockId_.find(lockId);
            if (entryIt == byLockId_.end()) {
                return;
            }
            auto waiterIt = std::find_if(entryIt->second.waiters.begin(), entryIt->second.waiters.end(),
                    [tid](const Waiter& waiter) { return waiter.tid == tid; });
            if (waiterIt == entryIt->second.waiters.end()) {
                return;
            }
            waiterIt->stack = std::move(stack);
        }
        // Run cycle detection immediately only for Kotlin Lock (Obj) to catch AB-BA quickly.
        // Worker mutex hot paths rely on the watchdog to avoid sync runDetectionPass /
        // stack symbolization storms under contention that can stress GC.
        if (key.kind == KeyKind::kObj) {
            runDetectionPass();
        }
        } catch (...) {
            // Lock diagnostics must never turn allocation failure into process termination.
        }
    }

    void notifyLockAcquired(const LockKey& key, const char* lockType) noexcept {
        try {
        // Uncontended / acquired: update the holder only, no capture (hot normal path).
        if (!lock_registry::runtimeEnabled()) {
            return;
        }
        auto tid = static_cast<uint64_t>(konan::currentThreadId());
        std::lock_guard guard(registryLock_);
        if (!lock_registry::runtimeEnabled()) {
            return;
        }
        auto& entry = getOrCreateEntryLocked(key, lockType);
        if (entry.holderTid == tid) {
            // Re-entry: increment the count only.
            entry.reentrantCount += 1;
            removeWaiterLocked(entry, tid);
            return;
        }
        entry.holderTid = tid;
        entry.reentrantCount = 0;
        removeWaiterLocked(entry, tid);
        clearReportedForLockLocked(entry.lockId);
        } catch (...) {
            // The application lock already succeeded; dropping this observation is safe.
        }
    }

    void notifyLockReleased(const LockKey& key) noexcept {
        try {
        if (!lock_registry::runtimeEnabled()) {
            return;
        }
        std::lock_guard guard(registryLock_);
        if (!lock_registry::runtimeEnabled()) {
            return;
        }
        auto itKey = keyToLockId_.find(key);
        if (itKey == keyToLockId_.end()) {
            return;
        }
        auto lockId = itKey->second;
        auto it = byLockId_.find(lockId);
        if (it == byLockId_.end()) {
            return;
        }
        auto& entry = it->second;
        auto tid = static_cast<uint64_t>(konan::currentThreadId());
        if (entry.holderTid != tid) {
            return;
        }
        if (entry.reentrantCount > 0) {
            entry.reentrantCount -= 1;
            return;
        }
        entry.holderTid = 0;
        clearReportedForLockLocked(lockId);
        if (entry.waiters.empty()) {
            keyToLockId_.erase(itKey);
            byLockId_.erase(it);
        }
        } catch (...) {
            // The application lock is already released; dropping registry state is safe.
        }
    }

    void runDetectionPass() noexcept {
        try {
        uint64_t timeoutMs = contentionTimeoutMs_.load(std::memory_order_relaxed);
        uint64_t now = nowMs();
        // Under the lock, collect metadata + waiter stack indices only; symbolization happens outside (emitReport).
        struct ReportMeta {
            uint64_t lockId = 0;
            const char* lockType = nullptr;
            uint64_t holderTid = 0;
            uint64_t waiterTid = 0;
            uint64_t waitMs = 0;
            bool isCycle = false;
        };
        std::vector<ReportMeta> metas;
        std::unordered_map<uint64_t, CapturedStack> stacksByTid;

        {
            std::lock_guard guard(registryLock_);

            for (const auto& [lockId, entry] : byLockId_) {
                for (const auto& waiter : entry.waiters) {
                    stacksByTid[waiter.tid] = waiter.stack;
                }
            }

            // Cycle detection first: (lockId, waiterTid) pairs already reported as a cycle no longer raise timeouts.
            std::unordered_map<uint64_t, uint64_t> waitingForHolder;
            std::unordered_map<uint64_t, uint64_t> waitingForLock;
            for (auto& [lockId, entry] : byLockId_) {
                if (entry.holderTid == 0) {
                    continue;
                }
                for (const auto& waiter : entry.waiters) {
                    if (waiter.tid == entry.holderTid) {
                        continue;
                    }
                    waitingForHolder[waiter.tid] = entry.holderTid;
                    waitingForLock[waiter.tid] = lockId;
                }
            }

            std::unordered_set<uint64_t> visited;
            for (const auto& [startTid, _] : waitingForHolder) {
                if (visited.count(startTid) != 0) continue;
                std::unordered_set<uint64_t> inStack;
                std::vector<uint64_t> path;
                uint64_t cur = startTid;
                while (true) {
                    if (inStack.count(cur) != 0) {
                        auto cycleBegin = std::find(path.begin(), path.end(), cur);
                        for (auto it = cycleBegin; it != path.end(); ++it) {
                            uint64_t waiterTid = *it;
                            auto lockIt = waitingForLock.find(waiterTid);
                            if (lockIt == waitingForLock.end()) continue;
                            uint64_t lockId = lockIt->second;
                            auto reportKey = std::make_pair(lockId, waiterTid);
                            if (cycleReported_.count(reportKey) != 0) continue;
                            cycleReported_.insert(reportKey);
                            auto entryIt = byLockId_.find(lockId);
                            if (entryIt == byLockId_.end()) continue;
                            auto& entry = entryIt->second;
                            auto waiterIt = std::find_if(
                                    entry.waiters.begin(), entry.waiters.end(),
                                    [waiterTid](const Waiter& w) { return w.tid == waiterTid; });
                            // The cycle already covers this waiter; mark timeout so it is not reported again.
                            if (waiterIt != entry.waiters.end()) {
                                waiterIt->timeoutReported = true;
                            }
                            ReportMeta m;
                            m.lockId = lockId;
                            m.lockType = entry.lockType;
                            m.holderTid = entry.holderTid;
                            m.waiterTid = waiterTid;
                            m.waitMs = 0;
                            if (waiterIt != entry.waiters.end()) {
                                m.waitMs = now >= waiterIt->waitSinceMs ? now - waiterIt->waitSinceMs : 0;
                            }
                            m.isCycle = true;
                            metas.push_back(m);
                        }
                        break;
                    }
                    if (visited.count(cur) != 0) break;
                    visited.insert(cur);
                    inStack.insert(cur);
                    path.push_back(cur);
                    auto nextIt = waitingForHolder.find(cur);
                    if (nextIt == waitingForHolder.end()) break;
                    cur = nextIt->second;
                }
            }

            for (auto& [lockId, entry] : byLockId_) {
                for (auto& waiter : entry.waiters) {
                    if (entry.holderTid == 0) continue;
                    uint64_t waited = now >= waiter.waitSinceMs ? now - waiter.waitSinceMs : 0;
                    if (waited < timeoutMs) continue;
                    if (waiter.timeoutReported) continue;
                    // If a cycle was already reported for this key, do not report a timeout.
                    if (cycleReported_.count(std::make_pair(lockId, waiter.tid)) != 0) {
                        waiter.timeoutReported = true;
                        continue;
                    }
                    waiter.timeoutReported = true;
                    ReportMeta m;
                    m.lockId = lockId;
                    m.lockType = entry.lockType;
                    m.holderTid = entry.holderTid;
                    m.waiterTid = waiter.tid;
                    m.waitMs = waited;
                    m.isCycle = false;
                    metas.push_back(m);
                }
            }
        }

#if KONAN_OHOS
        // OHOS: capture missing holder stacks via ThreadDump (no registry lock; exclusive with kdump).
        auto supplementStack = [](uint64_t tid, CapturedStack existing) -> CapturedStack {
            if (existing.frames.size() > 0 || tid == 0) {
                return existing;
            }
            thread_dump::ExclusiveDumpGuard exclusive;
            if (!exclusive) {
                return existing;
            }
            CapturedStack captured;
            captured.frames = thread_dump::captureThreadStack(tid);
            return captured.frames.size() > 0 ? std::move(captured) : existing;
        };
#endif

        for (const auto& m : metas) {
            ReportEvent r;
            r.lockId = m.lockId;
            r.lockType = m.lockType;
            r.holderTid = m.holderTid;
            r.waiterTid = m.waiterTid;
            r.waitMs = m.waitMs;
            r.isCycle = m.isCycle;
#if KONAN_OHOS
            r.waiterStack = supplementStack(m.waiterTid, resolveStackFromWaiters(stacksByTid, m.waiterTid));
            r.holderStack = supplementStack(m.holderTid, resolveStackFromWaiters(stacksByTid, m.holderTid));
#else
            r.waiterStack = resolveStackFromWaiters(stacksByTid, m.waiterTid);
            r.holderStack = resolveStackFromWaiters(stacksByTid, m.holderTid);
#endif
            emitReport(r);
        }
        } catch (...) {
            // Detection is best-effort and runs on diagnostic/background paths.
        }
    }

private:
    LockRegistry() = default;

    LockEntry& getOrCreateEntryLocked(const LockKey& key, const char* lockType) {
        auto it = keyToLockId_.find(key);
        if (it != keyToLockId_.end()) {
            auto& entry = byLockId_[it->second];
            if (lockType != nullptr) {
                entry.lockType = lockType;
            }
            return entry;
        }
        uint64_t id = nextLockId_++;
        keyToLockId_[key] = id;
        LockEntry entry;
        entry.lockId = id;
        entry.lockType = lockType != nullptr ? lockType : "unknown";
        auto [inserted, _] = byLockId_.emplace(id, std::move(entry));
        return inserted->second;
    }

    static void removeWaiterLocked(LockEntry& entry, uint64_t tid) noexcept {
        auto& waiters = entry.waiters;
        waiters.erase(
                std::remove_if(waiters.begin(), waiters.end(), [tid](const Waiter& w) { return w.tid == tid; }),
                waiters.end());
    }

    void clearReportedForLockLocked(uint64_t lockId) noexcept {
        for (auto it = cycleReported_.begin(); it != cycleReported_.end();) {
            if (it->first == lockId) {
                it = cycleReported_.erase(it);
            } else {
                ++it;
            }
        }
        auto entryIt = byLockId_.find(lockId);
        if (entryIt != byLockId_.end()) {
            for (auto& w : entryIt->second.waiters) {
                w.timeoutReported = false;
            }
        }
    }

    void ensureWatchdogStarted() noexcept {
        if (watchdogStarted_.load(std::memory_order_acquire)) {
            return;
        }
        try {
            std::lock_guard<std::mutex> guard(watchdogMutex_);
            if (watchdog_) {
                return;
            }
            const auto interval = std::chrono::milliseconds(watchdogIntervalMs_.load(std::memory_order_relaxed));
            // Background periodic scan for timeouts and cycles; hooks must not take app locks.
            watchdog_ = std::make_unique<WatchdogTimer>(
                    "LockRegistryWatchdog", interval, [] { LockRegistry::instance().runDetectionPass(); });
            watchdogStarted_.store(true, std::memory_order_release);
        } catch (...) {
            // Keep lock diagnostics optional when thread or heap resources are exhausted.
        }
    }

    static void emitLogLines(const std::string& block) noexcept {
        // RuntimeLog truncates each formatted entry to 1024 B (Logging.cpp logEntry / message); emit line-by-line so
        // multi-frame stacks are not truncated. Format slices directly so OOM cannot std::terminate() here.
        constexpr size_t kMaxLogSlice = 1024;
        size_t pos = 0;
        while (pos < block.size()) {
            const size_t nl = block.find('\n', pos);
            const size_t end = nl == std::string::npos ? block.size() : nl;
            size_t cur = pos;
            while (cur < end) {
                const size_t len = std::min(end - cur, kMaxLogSlice);
                RuntimeLogInfo({kTagLockRegistry}, "%.*s", static_cast<int>(len), block.data() + cur);
                cur += len;
            }
            pos = nl == std::string::npos ? block.size() : nl + 1;
        }
    }

    void emitReport(const ReportEvent& r) noexcept {
        try {
        std::string holderStr = formatStack(r.holderStack);
        std::string waiterStr = formatStack(r.waiterStack);
        const char* kind = r.isCycle ? "suspected deadlock (cycle)" : "lock contention timeout";

        // Fielded RuntimeLogInfo like MemoryDump (needs -Xruntime-logs=rt=info).
        RuntimeLogInfo(
                {kTagLockRegistry},
                "[Thread lock %s] "
                "lockId=%llu lockType=%s holderTid=%llu waiterTid=%llu waitMs=%llu",
                kind,
                static_cast<unsigned long long>(r.lockId),
                r.lockType != nullptr ? r.lockType : "unknown",
                static_cast<unsigned long long>(r.holderTid),
                static_cast<unsigned long long>(r.waiterTid),
                static_cast<unsigned long long>(r.waitMs));
        RuntimeLogInfo({kTagLockRegistry}, "holderStack:");
        emitLogLines(holderStr);
        RuntimeLogInfo({kTagLockRegistry}, "waiterStack:");
        emitLogLines(waiterStr);

        // LogCallback still receives the full text for app-side handling.
        std::string message;
        message.reserve(LOCK_REPORT_MESSAGE_RESERVE_BYTES + holderStr.size() + waiterStr.size());
        message += "[Thread lock ";
        message += kind;
        message += "]\n";
        message += "lockId: ";
        message += std::to_string(r.lockId);
        message += "\nlockType: ";
        message += r.lockType != nullptr ? r.lockType : "unknown";
        message += "\nholder: tid=";
        message += std::to_string(r.holderTid);
        message += "\nwaiter: tid=";
        message += std::to_string(r.waiterTid);
        message += "\nwaitMs: ";
        message += std::to_string(r.waitMs);
        message += "\nholderStack:\n";
        message += holderStr;
        message += "waiterStack:\n";
        message += waiterStr;

        auto cb = logCallback_.load(std::memory_order_acquire);
        if (cb != nullptr) {
            cb(message.c_str());
        }

        // CDP KMPLock callback: stack PCs are valid only during the callback; the consumer copies/symbolizes them.
        lock_registry::LockReportCallback rcb = nullptr;
        void* ctx = nullptr;
        {
            std::lock_guard guard(callbackMutex_);
            rcb = reportCallback_;
            ctx = reportCtx_;
            if (rcb != nullptr) {
                inFlightCallbacks_.fetch_add(1, std::memory_order_acq_rel);
            }
        }
        if (rcb != nullptr) {
            lock_report::LockReport lr;
            lr.isCycle = r.isCycle;
            lr.lockId = r.lockId;
            lr.lockType = r.lockType;
            lr.holderTid = r.holderTid;
            lr.waiterTid = r.waiterTid;
            lr.waitMs = r.waitMs;
            auto waiterSpan = r.waiterStack.frames.data();
            lr.waiterPcs = waiterSpan.data();
            lr.waiterPcCount = waiterSpan.size();
            rcb(lr, ctx);
            inFlightCallbacks_.fetch_sub(1, std::memory_order_acq_rel);
        }
        } catch (...) {
            // Formatting failures must not escape a noexcept watchdog path.
        }
    }

    // Detection can run for milliseconds; a sleeping mutex avoids spinning lock/unlock hot paths.
    std::mutex registryLock_;
    std::unordered_map<uint64_t, LockEntry> byLockId_;
    std::unordered_map<LockKey, uint64_t, LockKeyHash> keyToLockId_;
    uint64_t nextLockId_ = 1;
    // Dedup cycle reports by (lockId, waiterTid).
    std::set<std::pair<uint64_t, uint64_t>> cycleReported_;

    std::atomic<lock_registry::LogCallback> logCallback_{nullptr};
    std::mutex callbackMutex_;
    lock_registry::LockReportCallback reportCallback_{nullptr};
    void* reportCtx_{nullptr};
    std::atomic<int> inFlightCallbacks_{0};
    std::atomic<uint64_t> contentionTimeoutMs_{kDefaultContentionTimeoutMs};
    std::atomic<uint64_t> watchdogIntervalMs_{kDefaultWatchdogIntervalMs};
    std::atomic<bool> watchdogStarted_{false};
    std::mutex watchdogMutex_;
    std::unique_ptr<WatchdogTimer> watchdog_;
};

std::atomic<bool> g_runtimeEnabled{false};
std::atomic<uint64_t> g_nextObjectLockToken{1};

} // namespace

void lock_registry::setLogCallback(LogCallback callback) noexcept {
    LockRegistry::instance().setLogCallback(callback);
}

void lock_registry::setReportCallback(kotlin::lock_registry::LockReportCallback callback, void* ctx) noexcept {
    LockRegistry::instance().setReportCallback(callback, ctx);
}

bool lock_registry::enabled() noexcept {
    return runtimeEnabled();
}

void lock_registry::setRuntimeEnabled(bool on) noexcept {
    g_runtimeEnabled.store(on, std::memory_order_relaxed);
    if (!on) {
        LockRegistry::instance().clear();
    }
}

bool lock_registry::runtimeEnabled() noexcept {
    return g_runtimeEnabled.load(std::memory_order_relaxed);
}

uint64_t lock_registry::getContentionTimeoutMs() noexcept {
    return LockRegistry::instance().getContentionTimeoutMs();
}

uint64_t lock_registry::getWatchdogIntervalMs() noexcept {
    return LockRegistry::instance().getWatchdogIntervalMs();
}

void lock_registry::setContentionTimeoutMs(uint64_t timeoutMs) noexcept {
    LockRegistry::instance().setContentionTimeoutMs(timeoutMs);
}

void lock_registry::setWatchdogIntervalMs(uint64_t intervalMs) noexcept {
    LockRegistry::instance().setWatchdogIntervalMs(intervalMs);
}

uint64_t lock_registry::nextObjectLockToken() noexcept {
    return g_nextObjectLockToken.fetch_add(1, std::memory_order_relaxed);
}

void lock_registry::notifyBeforeLock(uint64_t lockToken, const char* lockType) noexcept {
    if (lockToken == 0 || !hotPathEnabled()) {
        return;
    }
    LockRegistry::instance().notifyBeforeLock(objKey(lockToken), lockType);
}

void lock_registry::notifyLockAcquired(uint64_t lockToken, const char* lockType) noexcept {
    if (lockToken == 0 || !hotPathEnabled()) {
        return;
    }
    LockRegistry::instance().notifyLockAcquired(objKey(lockToken), lockType);
}

void lock_registry::notifyLockReleased(uint64_t lockToken) noexcept {
    if (lockToken == 0 || !hotPathEnabled()) {
        return;
    }
    LockRegistry::instance().notifyLockReleased(objKey(lockToken));
}

void lock_registry::notifyBeforeLock(pthread_mutex_t* mutex, const char* lockType) noexcept {
    if (mutex == nullptr || !hotPathEnabled()) {
        return;
    }
    LockRegistry::instance().notifyBeforeLock(mutexKey(mutex), lockType);
}

void lock_registry::notifyLockAcquired(pthread_mutex_t* mutex, const char* lockType) noexcept {
    if (mutex == nullptr || !hotPathEnabled()) {
        return;
    }
    LockRegistry::instance().notifyLockAcquired(mutexKey(mutex), lockType);
}

void lock_registry::notifyLockReleased(pthread_mutex_t* mutex) noexcept {
    if (mutex == nullptr || !hotPathEnabled()) {
        return;
    }
    LockRegistry::instance().notifyLockReleased(mutexKey(mutex));
}

NO_SAFEPOINT
extern "C" RUNTIME_NOTHROW KLong Kotlin_LockRegistry_nextToken() {
    return static_cast<KLong>(lock_registry::nextObjectLockToken());
}

HAS_SAFEPOINT
extern "C" RUNTIME_NOTHROW void Kotlin_LockRegistry_notifyBeforeLock(KLong lockToken) {
    lock_registry::notifyBeforeLock(static_cast<uint64_t>(lockToken), kKotlinLockType);
}

NO_SAFEPOINT
extern "C" RUNTIME_NOTHROW void Kotlin_LockRegistry_notifyLockAcquired(KLong lockToken) {
    lock_registry::notifyLockAcquired(static_cast<uint64_t>(lockToken), kKotlinLockType);
}

NO_SAFEPOINT
extern "C" RUNTIME_NOTHROW void Kotlin_LockRegistry_notifyLockReleased(KLong lockToken) {
    lock_registry::notifyLockReleased(static_cast<uint64_t>(lockToken));
}

#else // !ENABLE_LOCK_REGISTRY

void lock_registry::setLogCallback(LogCallback) noexcept {}
void lock_registry::setReportCallback(kotlin::lock_registry::LockReportCallback, void*) noexcept {}
bool lock_registry::enabled() noexcept { return false; }
void lock_registry::setRuntimeEnabled(bool) noexcept {}
bool lock_registry::runtimeEnabled() noexcept { return false; }
uint64_t lock_registry::getContentionTimeoutMs() noexcept { return 0; }
uint64_t lock_registry::getWatchdogIntervalMs() noexcept { return 0; }
void lock_registry::setContentionTimeoutMs(uint64_t) noexcept {}
void lock_registry::setWatchdogIntervalMs(uint64_t) noexcept {}
uint64_t lock_registry::nextObjectLockToken() noexcept { return 0; }
void lock_registry::notifyBeforeLock(uint64_t, const char*) noexcept {}
void lock_registry::notifyLockAcquired(uint64_t, const char*) noexcept {}
void lock_registry::notifyLockReleased(uint64_t) noexcept {}
void lock_registry::notifyBeforeLock(pthread_mutex_t*, const char*) noexcept {}
void lock_registry::notifyLockAcquired(pthread_mutex_t*, const char*) noexcept {}
void lock_registry::notifyLockReleased(pthread_mutex_t*) noexcept {}

NO_SAFEPOINT
extern "C" RUNTIME_NOTHROW KLong Kotlin_LockRegistry_nextToken() { return 0; }
HAS_SAFEPOINT
extern "C" RUNTIME_NOTHROW void Kotlin_LockRegistry_notifyBeforeLock(KLong) {}
NO_SAFEPOINT
extern "C" RUNTIME_NOTHROW void Kotlin_LockRegistry_notifyLockAcquired(KLong) {}
NO_SAFEPOINT
extern "C" RUNTIME_NOTHROW void Kotlin_LockRegistry_notifyLockReleased(KLong) {}

#endif // ENABLE_LOCK_REGISTRY

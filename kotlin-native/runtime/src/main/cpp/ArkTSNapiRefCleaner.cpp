/*
 * Copyright (c) 2026 Huawei Device Co., Ltd.
 * Licensed under the Apache License, Version 2.0.
 */

#ifdef KONAN_OHOS

#include "ArkTSNapiRefCleaner.h"

#include <algorithm>
#include <atomic>
#include <chrono>
#include <condition_variable>
#include <memory>
#include <mutex>
#include <thread>
#include <unordered_map>
#include <unistd.h>
#include <vector>

#include "ArkTSConfig.h"
#include "Logging.hpp"

namespace {

const pid_t g_mainThreadId = getpid();
// This main-thread TSFN is used by both NapiRefCleaner and the String fallback-copy path.
// The TSFN is intentionally never cleared or explicitly released.
std::atomic<napi_threadsafe_function> g_mainThreadSafeFunc{nullptr};

int64_t nowSeconds() {
    return std::chrono::duration_cast<std::chrono::seconds>(
            std::chrono::steady_clock::now().time_since_epoch()).count();
}

/**
 * Per-napi_env state used to delete references on the ArkTS thread that owns the env.
 *
 * References are enqueued by the Kotlin finalizer thread and drained on the ArkTS
 * owner thread, so the pending queue is protected by a mutex. Each context owns a
 * TSFN that runs deletion on the owner thread, while closing prevents new work
 * during env teardown.
 */
class EnvContext {
public:
    explicit EnvContext(napi_env env) : env(env), lastCleanTimeSec(nowSeconds()) {}

    bool enqueue(napi_ref ref, size_t* pendingCount) {
        std::lock_guard<std::mutex> lock(mutex);
        if (closing.load(std::memory_order_acquire)) return false;
        pending.push_back(ref);
        *pendingCount = pending.size();
        return true;
    }

    std::vector<napi_ref> takePending() {
        std::vector<napi_ref> result;
        std::lock_guard<std::mutex> lock(mutex);
        pending.swap(result);
        return result;
    }

    void closeAndDiscardPending() {
        std::lock_guard<std::mutex> lock(mutex);
        closing.store(true, std::memory_order_release);
        // The env is being destroyed and releases its N-API references itself.
        pending.clear();
    }

    bool hasPending() {
        std::lock_guard<std::mutex> lock(mutex);
        return !pending.empty();
    }

    napi_env env;
    napi_threadsafe_function tsfn = nullptr;
    std::atomic<bool> closing{false};
    std::atomic<int64_t> lastCleanTimeSec;

private:
    std::mutex mutex;
    std::vector<napi_ref> pending;
};

/**
 * NapiRefCleaner is a process-wide singleton used to batch-delete napi_refs on the
 * ArkTS thread that owns each napi_env.
 *
 * NOTE:
 *  1. Each napi_env has an EnvContext whose TSFN runs deletion on the owner thread.
 *     The main-thread TSFN is also used by the ArkTS String fallback-copy path.
 *  2. A clean task is automatically triggered when the number of pending napi_refs
 *     reaches the configured batch threshold.
 *  3. If no clean task has been performed within the configured cleanup interval and
 *     there are still pending napi_refs, a forced clean task is triggered.
 *  4. A worker env cleanup hook closes its context and discards pending references
 *     that env teardown will reclaim. The process-lifetime main EnvContext and its
 *     TSFN are retained and never explicitly released.
 *  5. The singleton is deliberately leaked and has no C++ destructor: it must stay
 *     valid while N-API finalizers run during process shutdown, and a destroyed
 *     singleton would make cleaner() return a dead object. The timer thread is
 *     stopped by StopNapiRefCleaner(), a .fini_array entry point that runs while
 *     dlclose() still has this module mapped.
 */
class NapiRefCleaner {
public:
    bool registerEnv(napi_env env);
    void enqueue(napi_env env, napi_ref ref);
    void schedule(EnvContext* context);
    void drainOnOwnerThread(EnvContext* context);
    void cleanupEnv(EnvContext* context);
    // Stops and joins the timer thread if it is running. Called by
    // StopNapiRefCleaner() from the module destructor; idempotent because
    // shuttingDown_ stays set and timerThread_ is empty after the join.
    void stopTimer();

private:
    // Must be called with mutex_ held (enqueue does so).
    void startTimerIfNeeded();
    void runTimerLoop();
    void deleteRefs(EnvContext* context, std::vector<napi_ref> refs);

    std::mutex mutex_;
    // The TSFN owns each context and deletes it in finalizeThreadSafeFunction.
    // Access to the borrowed map pointers is protected by mutex_.
    std::unordered_map<napi_env, EnvContext*> contexts_;
    std::condition_variable cv_;
    bool shuttingDown_ = false; // guarded by mutex_
    // Written under mutex_ only; joinable() expresses whether the timer is running.
    std::thread timerThread_; // joined in stopTimer()
};

// Published once by cleaner() and read by StopNapiRefCleaner(). The singleton is
// never destroyed, so this pointer cannot dangle while the module is loaded.
std::atomic<NapiRefCleaner*> g_napiRefCleanerInstance{nullptr};

NapiRefCleaner& cleaner() {
    // Intentionally process-lifetime (never deleted) so that N-API finalizers can
    // still reach it while the process shuts down. Teardown is driven by
    // StopNapiRefCleaner(), not by a C++ destructor, which is why the instance is
    // published for the module destructor instead of relying on static destruction.
    static auto* instance = [] {
        auto* created = new NapiRefCleaner();
        g_napiRefCleanerInstance.store(created, std::memory_order_release);
        return created;
    }();
    return *instance;
}

struct CallbackData {
    std::function<void()> callback;
};

napi_status submit(napi_threadsafe_function tsfn, std::function<void()> callback) {
    auto callbackData = std::make_unique<CallbackData>();
    callbackData->callback = std::move(callback);
    auto status = napi_call_threadsafe_function(
        tsfn, callbackData.get(), napi_tsfn_nonblocking);
    if (status == napi_ok) callbackData.release();
    return status;
}

void callOnOwnerThread(napi_env env, napi_value, void*, void* data) {
    std::unique_ptr<CallbackData> callbackData(static_cast<CallbackData*>(data));
    // N-API may drain queued data with a null env when the TSFN is aborted.
    if (env == nullptr) return;
    napi_handle_scope scope;
    napi_open_handle_scope(env, &scope);
    callbackData->callback();
    napi_close_handle_scope(env, scope);
}

void finalizeThreadSafeFunction(napi_env, void* finalizeData, void*) {
    delete static_cast<EnvContext*>(finalizeData);
}

void envCleanupHook(void* data) {
    cleaner().cleanupEnv(static_cast<EnvContext*>(data));
}

bool NapiRefCleaner::registerEnv(napi_env env) {
    if (env == nullptr) return false;

    auto isMainThread = IsArkTSMainThread();
    // The process has a single process-lifetime main env. Once its TSFN has been
    // published, subsequent main-thread registrations need no registry lookup.
    if (isMainThread && g_mainThreadSafeFunc.load(std::memory_order_acquire) != nullptr) return true;

    std::lock_guard<std::mutex> lock(mutex_);
    if (contexts_.find(env) != contexts_.end()) return true;

    auto* context = new EnvContext(env);
    napi_value name = nullptr;
    auto status = napi_create_string_utf8(
        env, isMainThread ? "kotlin-main-env-context" : "kotlin-napi-ref-cleaner",
        NAPI_AUTO_LENGTH, &name);
    if (status != napi_ok) {
        RuntimeLogError({kotlin::logging::Tag::kRT},
                        "NapiRefCleaner: napi_create_string_utf8 failed, status = %d", status);
        delete context;
        return false;
    }

    status = napi_create_threadsafe_function(
        env, nullptr, nullptr, name, 0, 1, context, finalizeThreadSafeFunction,
        nullptr, callOnOwnerThread, &context->tsfn);
    if (status != napi_ok) {
        RuntimeLogError({kotlin::logging::Tag::kRT},
                        "NapiRefCleaner: napi_create_threadsafe_function failed, status = %d", status);
        delete context;
        return false;
    }

    status = napi_add_env_cleanup_hook(env, envCleanupHook, context);
    if (status != napi_ok) {
        napi_release_threadsafe_function(context->tsfn, napi_tsfn_abort);
        RuntimeLogError({kotlin::logging::Tag::kRT},
                        "NapiRefCleaner: napi_add_env_cleanup_hook failed, status = %d", status);
        return false;
    }

    status = napi_unref_threadsafe_function(env, context->tsfn);
    if (status != napi_ok) {
        RuntimeLogWarning({kotlin::logging::Tag::kRT},
                          "NapiRefCleaner: napi_unref_threadsafe_function failed, status = %d", status);
    }

    contexts_.emplace(env, context);
    if (isMainThread) {
        g_mainThreadSafeFunc.store(context->tsfn, std::memory_order_release);
    }
    return true;
}

void NapiRefCleaner::enqueue(napi_env env, napi_ref ref) {
    if (env == nullptr || ref == nullptr) return;

    std::lock_guard<std::mutex> lock(mutex_);
    auto it = contexts_.find(env);
    if (it == contexts_.end()) {
        RuntimeLogWarning({kotlin::logging::Tag::kRT},
                          "NapiRefCleaner: dropping ref for an unregistered or closed env");
        return;
    }
    auto* context = it->second;

    size_t pendingCount = 0;
    if (!context->enqueue(ref, &pendingCount)) return;
    startTimerIfNeeded();
    auto batchSize = std::max(1, Kotlin_ArkTSConfig_getNapiRefCleanupBatchSize());
    if (pendingCount == static_cast<size_t>(batchSize)) schedule(context);
}

void NapiRefCleaner::schedule(EnvContext* context) {
    if (context->closing.load(std::memory_order_acquire)) return;
    // The TSFN keeps context alive until the queued callback is processed or aborted.
    auto status = submit(context->tsfn, [context] { cleaner().drainOnOwnerThread(context); });
    if (status != napi_ok && status != napi_closing) {
        RuntimeLogError({kotlin::logging::Tag::kRT},
                        "NapiRefCleaner: napi_call_threadsafe_function failed, status = %d", status);
    }
}

void NapiRefCleaner::deleteRefs(EnvContext* context, std::vector<napi_ref> refs) {
    for (auto ref : refs) {
        auto status = napi_delete_reference(context->env, ref);
        if (status != napi_ok) {
            RuntimeLogError({kotlin::logging::Tag::kRT},
                            "NapiRefCleaner: napi_delete_reference failed, status = %d", status);
        }
    }
    context->lastCleanTimeSec.store(nowSeconds(), std::memory_order_relaxed);
}

void NapiRefCleaner::drainOnOwnerThread(EnvContext* context) {
    deleteRefs(context, context->takePending());
}

void NapiRefCleaner::cleanupEnv(EnvContext* context) {
    context->closeAndDiscardPending();
    {
        std::lock_guard<std::mutex> lock(mutex_);
        auto it = contexts_.find(context->env);
        if (it != contexts_.end() && it->second == context) contexts_.erase(it);
    }
    auto mainThreadSafeFunc = g_mainThreadSafeFunc.load(std::memory_order_acquire);
    if (context->tsfn != nullptr && context->tsfn != mainThreadSafeFunc) {
        auto status = napi_release_threadsafe_function(context->tsfn, napi_tsfn_abort);
        if (status != napi_ok && status != napi_closing) {
            RuntimeLogWarning({kotlin::logging::Tag::kRT},
                              "NapiRefCleaner: napi_release_threadsafe_function failed, status = %d", status);
        }
    }
}

void NapiRefCleaner::stopTimer() {
    // Move the thread out under the lock, then wake it and wait for runTimerLoop()
    // to return. shuttingDown_ stays set, so enqueue() cannot start a new timer
    // thread while the join is in progress.
    std::thread timerThread;
    {
        std::lock_guard<std::mutex> lock(mutex_);
        shuttingDown_ = true;
        timerThread = std::move(timerThread_);
    }
    if (!timerThread.joinable()) {
        return;
    }
    cv_.notify_all();
    RuntimeAssert(timerThread.get_id() != std::this_thread::get_id(),
                  "NapiRefCleaner cannot join its own timer thread");
    timerThread.join();
    RuntimeLogInfo({kotlin::logging::Tag::kRT},
                   "NapiRefCleaner: timer thread stopped");
}

void NapiRefCleaner::startTimerIfNeeded() {
    // Caller must hold mutex_ (enqueue does so).
    if (shuttingDown_ || timerThread_.joinable()) {
        return;
    }
    timerThread_ = std::thread([this] { runTimerLoop(); });
}

void NapiRefCleaner::runTimerLoop() {
    std::unique_lock<std::mutex> lock(mutex_);
    while (!shuttingDown_) {
        // Re-read the interval on every iteration so runtime updates via
        // Kotlin_ArkTSConfig_setNapiRefCleanupIntervalSec() take effect.
        auto intervalSec = std::max(1, Kotlin_ArkTSConfig_getNapiRefCleanupIntervalSec());
        cv_.wait_for(lock, std::chrono::seconds(intervalSec),
                     [this]() { return shuttingDown_; });
        if (shuttingDown_) {
            break;
        }
        auto now = nowSeconds();
        for (const auto& entry : contexts_) {
            auto* context = entry.second;
            if (context->hasPending() &&
                now - context->lastCleanTimeSec.load(std::memory_order_relaxed) >= intervalSec) {
                schedule(context);
            }
        }
    }
    RuntimeLogInfo({kotlin::logging::Tag::kRT},
                   "NapiRefCleaner: timer loop stopped");
}

} // namespace

// dlclose() runs .fini_array destructors while this module and its code are still
// mapped, and only unmaps afterwards. Joining the timer here guarantees that no
// thread is executing module code by the time the mapping disappears; otherwise
// the timer would wake up inside unmapped code and crash the process.
// This entry point is the only place that stops the timer: the singleton is never
// destroyed, so do not go back to a detached thread -- nothing else guards this.
__attribute__((destructor)) static void StopNapiRefCleaner() {
    if (auto* instance = g_napiRefCleanerInstance.load(std::memory_order_acquire)) {
        instance->stopTimer();
    }
}

bool IsArkTSMainThread() {
    return gettid() == g_mainThreadId;
}

bool SubmitTaskToArkTSMainThread(std::function<void()> callback) {
    if (IsArkTSMainThread()) {
        callback();
        return true;
    }

    auto tsfn = g_mainThreadSafeFunc.load(std::memory_order_acquire);
    if (tsfn == nullptr) return false;
    return submit(tsfn, std::move(callback)) == napi_ok;
}

bool RegisterNapiRefCleaner(napi_env env) {
    return cleaner().registerEnv(env);
}

void EnqueueNapiRefDelete(napi_env env, napi_ref ref) {
    cleaner().enqueue(env, ref);
}

#endif // KONAN_OHOS

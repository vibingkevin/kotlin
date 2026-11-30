/*
 * Copyright (C) 2026 Huawei Device Co., Ltd.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the LICENSE file.
 *
 * Thread dump (deadlock diagnostics): enabled on OHOS only; other platforms keep no-op stubs.
 */

#include "ThreadDump.hpp"

#include "Common.h"
#include "KString.h"
#include "Logging.hpp"
#include "Porting.h"
#include "StackTrace.hpp"

#if KONAN_OHOS

#include <atomic>
#include <cerrno>
#include <chrono>
#include <cinttypes>
#include <cstdio>
#include <limits>
#include <cstring>
#include <memory>
#include <string>
#include <mutex>
#include <thread>
#include <vector>

#include <pthread.h>
#include <signal.h>
#include <sys/uio.h>
#include <ucontext.h>
#include <sys/syscall.h>
#include <sys/types.h>
#include <unistd.h>
#include <fcntl.h>
#include <link.h>

#include "MemoryDump.hpp"
#include "NativeStackAnchor.hpp"
#include "SafePoint.hpp"
#include "ThreadData.hpp"
#include "ThreadRegistry.hpp"
#include "ThreadState.hpp"
#include "std_support/Span.hpp"

using namespace kotlin;

namespace {

constexpr auto kTagThreadDump = logging::Tag::kRT;
// Pre-allocated slot for the signal handler. Keep it large enough for the
// user-visible limit and the initial PC/link-register frames.
constexpr size_t kMaxCaptureFrames = 128; // matches kMaxUserVisibleStackFrames for both capture paths
constexpr size_t FRAME_RECORD_WORD_COUNT = 2;
#if defined(__aarch64__)
constexpr size_t FRAME_POINTER_REGISTER = 29;
constexpr size_t LINK_REGISTER = 30;
#endif
constexpr int CAPTURE_IDLE_STATE = 0;
constexpr int CAPTURE_PENDING_STATE = 1;
constexpr int CAPTURE_COMPLETE_STATE = 2;
constexpr size_t THREAD_NAME_STATE_FIELD_OFFSET = 2;
constexpr size_t ELF_NOTE_ALIGNMENT = 4;
constexpr size_t SAFE_POINT_POLL_INTERVAL = 16;
constexpr size_t BUILD_ID_NAME_LENGTH = 4;
constexpr size_t BUILD_ID_NAME_COMPARE_LENGTH = 3;
constexpr size_t FILE_BUFFER_BYTES = 16 * 1024;
// Grace after a timed-out capture so an in-flight handler can finish writing
// before the next request reuses gSlot.frames (generation already invalidates it).
constexpr auto kCaptureTimeoutGrace = std::chrono::microseconds(200);
constexpr int64_t POST_TIMEOUT_DRAIN_GRACE_MS = 2;

// Addresses below a page are small integers spilled on the stack, not call targets.
constexpr uintptr_t kMinCodeAddress = 0x1000;
constexpr size_t kMaxExecutableRanges = 256;

// Maximum FP-chain walk distance in bytes between consecutive frames.
// A corrupted chain may produce arbitrary jumps; this bound prevents
// runaway walks into unmapped memory.
constexpr uintptr_t kMaxWalkBytes = 1u * 1024 * 1024;
// Total window above the interrupted SP. Caller frames live at higher addresses
// (the stack grows down). The signal handler itself is below that SP.
constexpr uintptr_t kMaxStackWindow = 8u * 1024 * 1024;

void appendEscapedThreadName(std::string& output, const std::string& name) {
    for (char character : name) {
        switch (character) {
            case '\\':
                output += "\\\\";
                break;
            case '\t':
                output += "\\t";
                break;
            case '\n':
                output += "\\n";
                break;
            case '\r':
                output += "\\r";
                break;
            default:
                output += character;
                break;
        }
    }
}

// One quoted header per thread. Store the escape text (a backslash, then a
// letter or two hex digits). A C string such as "\n" is the control character
// itself and would split the record onto a second line.
std::string escapeThreadNameForDump(const std::string& name) {
    constexpr char kHexDigits[] = "0123456789ABCDEF";
    constexpr unsigned char kMinPrintable = 0x20;
    constexpr unsigned char kDelete = 0x7F;
    constexpr unsigned int kNibbleShift = 4;
    constexpr unsigned char kNibbleMask = 0x0F;
    std::string escaped;
    escaped.reserve(name.size());
    for (unsigned char character : name) {
        switch (character) {
            case '\\':
                escaped.push_back('\\');
                escaped.push_back('\\');
                break;
            case '"':
                escaped.push_back('\\');
                escaped.push_back('"');
                break;
            case '\t':
                escaped.push_back('\\');
                escaped.push_back('t');
                break;
            case '\n':
                escaped.push_back('\\');
                escaped.push_back('n');
                break;
            case '\r':
                escaped.push_back('\\');
                escaped.push_back('r');
                break;
            default:
                if (character < kMinPrintable || character == kDelete) {
                    escaped.push_back('\\');
                    escaped.push_back('x');
                    escaped.push_back(kHexDigits[character >> kNibbleShift]);
                    escaped.push_back(kHexDigits[character & kNibbleMask]);
                } else {
                    escaped.push_back(static_cast<char>(character));
                }
                break;
        }
    }
    return escaped;
}
std::once_flag gHandlerOnce;
std::mutex gCaptureMutex;
int gCaptureSignal = 0;

struct CaptureSlot {
    std::atomic<int> state{0}; // 0 idle, 1 requested, 2 done
    std::atomic<uint64_t> targetTid{0};
    std::atomic<uint64_t> generation{0};
    std::atomic<uint32_t> handlersInFlight{0};
    void* frames[kMaxCaptureFrames]{};
    std::atomic<size_t> frameCount{0};
#if defined(__x86_64__)
    void* anchoredFrames[kMaxCaptureFrames]{};
    size_t anchoredFrameCount = 0;
#endif
};

CaptureSlot gSlot;

#if defined(__x86_64__)
static_assert(std::atomic<uintptr_t>::is_always_lock_free);
// OHOS rejects initial-exec TLS in dlopen-loaded libraries. Its dynamic TLS resolver
// only reads the current thread's TLS vector, which the loader initializes before use.
thread_local thread_dump::NativeStackAnchorStack g_nativeStackAnchors __attribute__((tls_model("local-dynamic")));
#endif

// The registry's ThreadState answers "which world is this thread standing in"
// (Kotlin managed code vs native code) - it is an execution-domain label, not an
// OS scheduling state. Reported as domain="Kotlin"|"Native".
const char* domainName(ThreadState state) noexcept {
    switch (state) {
        case ThreadState::kRunnable:
            return "Kotlin";
        case ThreadState::kNative:
            return "Native";
        default:
            return "Unknown";
    }
}

// OS scheduling state from /proc/self/task/<tid>/stat (letter after the last ')'):
// R running, S sleeping, D disk sleep, T/t stopped, Z zombie, X/x dead, I idle.
std::string osStateNameByTid(int tid) {
    char path[64];
    std::snprintf(path, sizeof(path), "/proc/self/task/%d/stat", tid);
    FILE* f = std::fopen(path, "r");
    if (f == nullptr) {
        return "Unknown";
    }
    char buf[512];
    const char* parsed = "Unknown";
    if (std::fgets(buf, sizeof(buf), f) != nullptr) {
        // The comm field may contain spaces and parens: skip to the last ')'.
        const char* close = std::strrchr(buf, ')');
        if (close != nullptr && close[1] == ' ') {
            switch (close[THREAD_NAME_STATE_FIELD_OFFSET]) {
                case 'R': parsed = "Running"; break;
                case 'S': parsed = "Sleeping"; break;
                case 'D': parsed = "DiskSleep"; break;
                case 'T': case 't': parsed = "Stopped"; break;
                case 'Z': parsed = "Zombie"; break;
                case 'X': case 'x': parsed = "Dead"; break;
                case 'I': parsed = "Idle"; break;
                default: parsed = "Unknown"; break;
            }
        }
    }
    std::fclose(f);
    return parsed;
}

std::string threadNameByTid(uint64_t tid) {
    // OHOS/musl typically lacks pthread_getname_np; read /proc comm by tid.
    char path[64];
    std::snprintf(path, sizeof(path), "/proc/self/task/%d/comm", static_cast<int>(tid));
    FILE* f = std::fopen(path, "r");
    if (f == nullptr) {
        return {};
    }
    char buf[64];
    buf[0] = '\0';
    if (std::fgets(buf, sizeof(buf), f) != nullptr) {
        size_t n = std::strlen(buf);
        while (n > 0 && (buf[n - 1] == '\n' || buf[n - 1] == '\r')) {
            buf[--n] = '\0';
        }
    }
    std::fclose(f);
    return std::string(buf);
}

// AArch64 instructions are 4-byte aligned. x86-64 instructions are byte-aligned.
bool isPlausibleCode(uintptr_t address) noexcept {
    if (address < kMinCodeAddress) {
        return false;
    }
#if defined(__aarch64__)
    constexpr uintptr_t AARCH64_INSTRUCTION_ALIGNMENT_MASK = 0x3u;
    return (address & AARCH64_INSTRUCTION_ALIGNMENT_MASK) == 0;
#elif defined(__x86_64__)
    return true;
#else
#error "ThreadDump supports only OHOS arm64 and x86-64"
#endif
}

// Caller frames sit at or above the interrupted SP. The signal handler runs
// further down the same stack, so a frame pointer below SP is the handler
// itself or a corrupt register and must not be followed.
bool frameOnInterruptedStack(uintptr_t fp, uintptr_t sp) noexcept {
    constexpr uintptr_t STACK_ALIGNMENT_MASK = 0x7u;
    if ((sp & STACK_ALIGNMENT_MASK) != 0 || sp < kMinCodeAddress) {
        return false;
    }
    if ((fp & STACK_ALIGNMENT_MASK) != 0 || fp < sp) {
        return false;
    }
    const uintptr_t maxAddress = std::numeric_limits<uintptr_t>::max();
    if (sp > maxAddress - kMaxStackWindow ||
        fp > maxAddress - FRAME_RECORD_WORD_COUNT * sizeof(uintptr_t)) {
        return false;
    }
    const uintptr_t stackHigh = sp + kMaxStackWindow;
    return fp + FRAME_RECORD_WORD_COUNT * sizeof(uintptr_t) <= stackHigh;
}

// A damaged frame pointer can still fall inside the broad stack window but point into an unmapped
// page. Read through the kernel so a diagnostic signal handler reports an incomplete trace instead
// of faulting the process while following the chain.
bool safeReadStackWords(uintptr_t address, uintptr_t& first, uintptr_t& second) noexcept {
    if (address > std::numeric_limits<uintptr_t>::max() - FRAME_RECORD_WORD_COUNT * sizeof(uintptr_t)) {
        return false;
    }
    uintptr_t words[FRAME_RECORD_WORD_COUNT]{};
    struct iovec local {words, sizeof(words)};
    struct iovec remote {reinterpret_cast<void*>(address), FRAME_RECORD_WORD_COUNT * sizeof(uintptr_t)};
    // The variadic syscall reads flags as a full word, including when passed on the stack.
    const long bytesRead = syscall(__NR_process_vm_readv, static_cast<long>(getpid()), &local, 1UL, &remote, 1UL, 0UL);
    if (bytesRead != static_cast<long>(sizeof(words))) {
        return false;
    }
    first = words[0];
    second = words[1];
    return true;
}

#if defined(__x86_64__)
bool safeReadStackWord(uintptr_t address, uintptr_t& value) noexcept {
    if (address > std::numeric_limits<uintptr_t>::max() - sizeof(uintptr_t)) {
        return false;
    }
    struct iovec local {&value, sizeof(uintptr_t)};
    struct iovec remote {reinterpret_cast<void*>(address), sizeof(uintptr_t)};
    const long bytesRead = syscall(__NR_process_vm_readv, static_cast<long>(getpid()), &local, 1UL, &remote, 1UL, 0UL);
    return bytesRead == static_cast<long>(sizeof(uintptr_t));
}
#endif

// Returns false when the chain must stop (not code, or the slot is full).
bool pushCodeAddress(void** out, size_t outSize, size_t& count, uintptr_t address) noexcept {
    if (!isPlausibleCode(address) || count >= outSize) {
        return false;
    }
    out[count++] = reinterpret_cast<void*>(address);
    return true;
}

// OHOS Kotlin emits frame pointers for non-leaf functions only. The saved
// return address is at [fp + sizeof(uintptr_t)]. A non-code value ends the chain.
size_t walkCallerFrames(uintptr_t fp, uintptr_t sp, void** out, size_t outSize, size_t count) noexcept {
    uintptr_t previous = 0;
    while (count < outSize && frameOnInterruptedStack(fp, sp)) {
        if (previous != 0 && (fp <= previous || fp - previous < FRAME_RECORD_WORD_COUNT * sizeof(uintptr_t) ||
                              fp - previous > kMaxWalkBytes)) {
            break;
        }
        uintptr_t next = 0;
        uintptr_t returnAddress = 0;
        if (!safeReadStackWords(fp, next, returnAddress)) {
            break;
        }
        if (!pushCodeAddress(out, outSize, count, returnAddress)) {
            break;
        }
        previous = fp;
        if (next <= fp) {
            break;
        }
        fp = next;
    }
    return count;
}

struct ExecutableRange {
    uintptr_t start;
    uintptr_t end;
};

struct ExecutableMap {
    ExecutableRange ranges[kMaxExecutableRanges];
    size_t count = 0;
    bool overflow = false;
};

int collectExecutableRanges(struct dl_phdr_info* info, size_t, void* data) {
    auto* map = static_cast<ExecutableMap*>(data);
    const uintptr_t base = static_cast<uintptr_t>(info->dlpi_addr);
    for (ElfW(Half) index = 0; index < info->dlpi_phnum; ++index) {
        const ElfW(Phdr)& header = info->dlpi_phdr[index];
        if (header.p_type != PT_LOAD || (header.p_flags & PF_X) == 0) {
            continue;
        }
        if (map->count >= kMaxExecutableRanges) {
            map->overflow = true;
            return 1;
        }
        const uintptr_t start = base + static_cast<uintptr_t>(header.p_vaddr);
        map->ranges[map->count].start = start;
        map->ranges[map->count].end = start + static_cast<uintptr_t>(header.p_memsz);
        ++map->count;
    }
    return 0;
}

bool rangeContains(const ExecutableMap& map, uintptr_t address) noexcept {
    for (size_t index = 0; index < map.count; ++index) {
        if (address >= map.ranges[index].start && address < map.ranges[index].end) {
            return true;
        }
    }
    return false;
}

// Drop the first address that is not inside an executable mapping, and
// everything after it. A broken link often still points at file bytes
// (a path string in the binary); symbolizing those bytes invents a frame.
size_t retainExecutablePrefix(void** frames, size_t count) noexcept {
    if (count == 0) {
        return 0;
    }
    ExecutableMap map;
    dl_iterate_phdr(collectExecutableRanges, &map);
    if (map.count == 0) {
        return count;
    }
    size_t kept = 0;
    for (; kept < count; ++kept) {
        const uintptr_t address = reinterpret_cast<uintptr_t>(frames[kept]);
        if (rangeContains(map, address)) {
            continue;
        }
        if (map.overflow) {
            continue;
        }
        break;
    }
    return kept;
}

void publishCapture(uint64_t generation, void** local, size_t count, void** anchored, size_t anchoredCount) noexcept {
    if (gSlot.generation.load(std::memory_order_acquire) != generation) {
        return;
    }
    if (gSlot.state.load(std::memory_order_acquire) != CAPTURE_PENDING_STATE) {
        return;
    }
    for (size_t index = 0; index < count; ++index) {
        gSlot.frames[index] = local[index];
    }
#if defined(__x86_64__)
    for (size_t index = 0; index < anchoredCount; ++index) {
        gSlot.anchoredFrames[index] = anchored[index];
    }
    gSlot.anchoredFrameCount = anchoredCount;
#else
    static_cast<void>(anchored);
    static_cast<void>(anchoredCount);
#endif
    gSlot.frameCount.store(count, std::memory_order_release);
    if (gSlot.generation.load(std::memory_order_acquire) != generation) {
        return;
    }
    int expectedState = CAPTURE_PENDING_STATE;
    gSlot.state.compare_exchange_strong(expectedState, CAPTURE_COMPLETE_STATE, std::memory_order_release);
}

// pc is the interrupted instruction. x29 of a non-leaf points at {prevFp, savedLr}.
// A leaf did not save x30, so record the live link register and do not follow x29
// when the slot it names is not a code address.
size_t captureInterruptedStack(const ucontext_t* context, void** out, size_t outSize) noexcept {
    size_t count = 0;
    uintptr_t pc = 0;
    uintptr_t sp = 0;
    uintptr_t fp = 0;
    uintptr_t link = 0;
#if defined(__aarch64__)
    pc = static_cast<uintptr_t>(context->uc_mcontext.pc);
    sp = static_cast<uintptr_t>(context->uc_mcontext.sp);
    fp = static_cast<uintptr_t>(context->uc_mcontext.regs[FRAME_POINTER_REGISTER]);
    link = static_cast<uintptr_t>(context->uc_mcontext.regs[LINK_REGISTER]);
#elif defined(__x86_64__)
    pc = static_cast<uintptr_t>(context->uc_mcontext.gregs[REG_RIP]);
    sp = static_cast<uintptr_t>(context->uc_mcontext.gregs[REG_RSP]);
    fp = static_cast<uintptr_t>(context->uc_mcontext.gregs[REG_RBP]);
    // A leaf function has no saved frame pointer. The caller's return address
    // is at the interrupted RSP and is read with the same fault-safe path.
    if (sp != 0) {
        safeReadStackWord(sp, link);
    }
#else
#error "captureInterruptedStack is only implemented for OHOS arm64 and x86-64"
#endif
    pushCodeAddress(out, outSize, count, pc);
    if (!frameOnInterruptedStack(fp, sp)) {
        pushCodeAddress(out, outSize, count, link);
        return count;
    }
    uintptr_t savedFp = 0;
    uintptr_t savedLink = 0;
    if (!safeReadStackWords(fp, savedFp, savedLink)) {
        pushCodeAddress(out, outSize, count, link);
        return count;
    }
    if (!isPlausibleCode(savedLink)) {
        pushCodeAddress(out, outSize, count, link);
        return count;
    }
    return walkCallerFrames(fp, sp, out, outSize, count);
}

#if defined(__x86_64__)
// Recover the managed suffix when the interrupted native frame has no usable frame chain.
// Intermediate native frames are not available on this path.
size_t captureAnchoredStack(const ucontext_t& context, void** frames, size_t capacity) noexcept {
    const auto anchor = g_nativeStackAnchors.current();
    const auto fp = anchor.framePointer;
    const auto sp = static_cast<uintptr_t>(context.uc_mcontext.gregs[REG_RSP]);
    if (!frameOnInterruptedStack(fp, sp)) {
        return 0;
    }
    const auto nativePc = static_cast<uintptr_t>(context.uc_mcontext.gregs[REG_RIP]);
    const auto anchorPc = anchor.programCounter;
    size_t count = 0;
    if (!pushCodeAddress(frames, capacity, count, nativePc) ||
        !pushCodeAddress(frames, capacity, count, anchorPc)) {
        return 0;
    }
    return walkCallerFrames(fp, sp, frames, capacity, count);
}
#endif

void captureSignalHandler(int /*sig*/, siginfo_t* /*info*/, void* uctx) noexcept {
    // Async-signal-safe: read the interrupted ucontext and walk that frame
    // pointer. No malloc, no locks, no libunwind. _Unwind_Backtrace takes the
    // loader lock via dl_iterate_phdr and deadlocks if another thread holds it.
    // The handler's own frame pointer is not used: the musl trampoline does not
    // link it to the interrupted frame, and following it reads spilled slots
    // that later symbolize as unrelated functions.
    const int savedErrno = errno;
    gSlot.handlersInFlight.fetch_add(1, std::memory_order_acq_rel);
    struct HandlerExit {
        int previousErrno = 0;
        ~HandlerExit() {
            gSlot.handlersInFlight.fetch_sub(1, std::memory_order_release);
            errno = previousErrno;
        }
    } handlerExit{savedErrno};
    const uint64_t generation = gSlot.generation.load(std::memory_order_acquire);
    const auto expectedTid = gSlot.targetTid.load(std::memory_order_acquire);
    if (static_cast<uint64_t>(konan::currentThreadId()) != expectedTid) {
        return;
    }
    if (gSlot.state.load(std::memory_order_acquire) != CAPTURE_PENDING_STATE) {
        return;
    }

    void* local[kMaxCaptureFrames];
    void* anchored[kMaxCaptureFrames];
    size_t count = 0;
    size_t anchoredCount = 0;
    if (uctx != nullptr) {
        const auto* context = static_cast<const ucontext_t*>(uctx);
        count = captureInterruptedStack(context, local, kMaxCaptureFrames);
#if defined(__x86_64__)
        if (count <= thread_dump::kMaxPrimaryFramesForAnchorFallback) {
            anchoredCount = captureAnchoredStack(*context, anchored, kMaxCaptureFrames);
        }
#endif
    }
    publishCapture(generation, local, count, anchored, anchoredCount);
}

void installCaptureHandlerOnce() noexcept {
    try {
    std::call_once(gHandlerOnce, [] {
        struct sigaction sa {};
        sa.sa_sigaction = captureSignalHandler;
        sa.sa_flags = SA_SIGINFO | SA_RESTART;
        sigemptyset(&sa.sa_mask);
        // Reserve an unused real-time signal instead of replacing an application signal
        // handler such as SIGUSR2. If every RT signal is claimed, remote capture remains disabled.
        for (int signal = SIGRTMAX; signal >= SIGRTMIN; --signal) {
            struct sigaction current {};
            if (sigaction(signal, nullptr, &current) != 0 || current.sa_handler != SIG_DFL) {
                continue;
            }
            if (sigaction(signal, &sa, nullptr) == 0) {
                gCaptureSignal = signal;
                return;
            }
        }
    });
    } catch (...) {
        // Remote capture stays unavailable if handler installation cannot be initialized.
        gCaptureSignal = 0;
    }
}

bool sendCaptureSignal(uint64_t tid) noexcept {
    if (gCaptureSignal == 0) {
        return false;
    }
    long rc = syscall(__NR_tgkill, getpid(), static_cast<int>(tid), gCaptureSignal);
    return rc == 0;
}

// Acquire the ThreadRegistry iteration lock without blocking a kRunnable diagnostic
// thread across a concurrent GC stop-the-world request that already holds LockForIter().
mm::ThreadRegistry::Iterable lockThreadRegistrySafepointAware() noexcept {
    auto& registry = mm::ThreadRegistry::Instance();
    for (;;) {
        thread_dump::serviceSafePointIfNeeded();
        if (auto iter = registry.TryLockForIter()) {
            return std::move(*iter);
        }
        std::this_thread::yield();
    }
}

bool waitForInFlightHandlers(std::chrono::steady_clock::time_point deadline) noexcept {
    size_t pollCounter = 0;
    while (gSlot.handlersInFlight.load(std::memory_order_acquire) != 0) {
        if (std::chrono::steady_clock::now() >= deadline) {
            return false;
        }
        std::this_thread::sleep_for(kCaptureTimeoutGrace);
        if ((pollCounter + 1) % SAFE_POINT_POLL_INTERVAL == 0) {
            thread_dump::serviceSafePointIfNeeded();
        }
        ++pollCounter;
    }
    return true;
}

// Thread info for one tid: state from the registry, name from /proc comm.
// Returns false when the tid is not registered.
bool findThreadInfo(uint64_t tid, thread_dump::ThreadInfo& out) {
    bool found = false;
    {
        auto iter = lockThreadRegistrySafepointAware();
        for (auto& thread : iter) {
            if (static_cast<uint64_t>(thread.threadId()) == tid) {
                out.tid = tid;
                out.domain = domainName(thread.state());
                found = true;
                break;
            }
        }
    }
    if (!found) {
        return false;
    }
    out.osState = osStateNameByTid(static_cast<int>(tid));
    out.name = threadNameByTid(tid);
    return true;
}

bool isRegisteredTid(uint64_t tid) noexcept {
    try {
    auto iter = lockThreadRegistrySafepointAware();
    for (auto& thread : iter) {
        if (static_cast<uint64_t>(thread.threadId()) == tid) {
            return true;
        }
    }
    return false;
    } catch (...) {
        return false;
    }
}

StackTrace<> captureRemoteThreadStack(uint64_t tid, int64_t budgetMs, thread_dump::CaptureStatus& status) noexcept {
    status = thread_dump::CaptureStatus::FAILED;
    try {
    if (budgetMs <= 0) {
        status = thread_dump::CaptureStatus::TIMED_OUT;
        return StackTrace<>{};
    }
    const auto deadline = std::chrono::steady_clock::now() + std::chrono::milliseconds(budgetMs);
    if (!isRegisteredTid(tid)) {
        status = thread_dump::CaptureStatus::NOT_REGISTERED;
        return StackTrace<>{};
    }
    installCaptureHandlerOnce();

    std::lock_guard lock(gCaptureMutex);
    if (!waitForInFlightHandlers(deadline)) {
        status = thread_dump::CaptureStatus::TIMED_OUT;
        return StackTrace<>{};
    }
    gSlot.frameCount.store(0, std::memory_order_relaxed);
#if defined(__x86_64__)
    gSlot.anchoredFrameCount = 0;
#endif
    gSlot.targetTid.store(tid, std::memory_order_release);
    gSlot.generation.fetch_add(1, std::memory_order_acq_rel);
    gSlot.state.store(CAPTURE_PENDING_STATE, std::memory_order_release);

    if (!sendCaptureSignal(tid)) {
        gSlot.state.store(CAPTURE_IDLE_STATE, std::memory_order_release);
        status = thread_dump::CaptureStatus::FAILED;
        return StackTrace<>{};
    }

    // Servicing safe points while waiting keeps this thread responsive to GC
    // stop-the-world during the multi-hundred-millisecond spin, preventing the
    // GC-STW vs registry-lock deadlock. Polling every ~16ms keeps capture latency
    // unaffected: the fast path is a cheap relaxed load.
    size_t pollCounter = 0;
    while (gSlot.state.load(std::memory_order_acquire) != CAPTURE_COMPLETE_STATE) {
        if (std::chrono::steady_clock::now() >= deadline) {
            // Degraded-capture diagnostics: report which thread failed so a stall in
            // the dumpAll loop is attributable from hilog alone.
            RuntimeLogInfo({kTagThreadDump}, "[ThreadDump] capture timeout tid=%llu",
                           static_cast<unsigned long long>(tid));
            gSlot.generation.fetch_add(1, std::memory_order_acq_rel);
            gSlot.state.store(CAPTURE_IDLE_STATE, std::memory_order_release);
            // Bound post-timeout drain: gSlot is static storage and the next capture
            // re-checks handlersInFlight against its own deadline before reusing gSlot.
            static_cast<void>(waitForInFlightHandlers(
                    std::chrono::steady_clock::now() + std::chrono::milliseconds(POST_TIMEOUT_DRAIN_GRACE_MS)));
            status = thread_dump::CaptureStatus::TIMED_OUT;
            return StackTrace<>{};
        }
        std::this_thread::sleep_for(std::chrono::milliseconds(1));
        if ((pollCounter + 1) % SAFE_POINT_POLL_INTERVAL == 0) {
            thread_dump::serviceSafePointIfNeeded();
        }
        ++pollCounter;
    }

    size_t n = gSlot.frameCount.load(std::memory_order_acquire);
    if (n > thread_dump::kMaxUserVisibleStackFrames) {
        n = thread_dump::kMaxUserVisibleStackFrames;
    }
    std::vector<void*> frames(gSlot.frames, gSlot.frames + n);
    gSlot.state.store(CAPTURE_IDLE_STATE, std::memory_order_release);
    n = retainExecutablePrefix(frames.data(), frames.size());
    frames.resize(n);
#if defined(__x86_64__)
    if (thread_dump::shouldUseNativeStackAnchorFallback(n, gSlot.anchoredFrameCount)) {
        const size_t anchored = retainExecutablePrefix(gSlot.anchoredFrames, gSlot.anchoredFrameCount);
        if (anchored > n) {
            frames.assign(gSlot.anchoredFrames, gSlot.anchoredFrames + anchored);
        }
    }
#endif
    status = thread_dump::CaptureStatus::CAPTURED;
    return StackTrace<>::fromFrames(std::move(frames));
    } catch (...) {
        RuntimeLogInfo({kTagThreadDump}, "[ThreadDump] remote capture failed tid=%llu",
                       static_cast<unsigned long long>(tid));
        status = thread_dump::CaptureStatus::FAILED;
        return StackTrace<>{};
    }
}

// Module identity for host-side symbolization. Stripped builds carry no symbol
// data on the device, so every frame's module-relative offset must be paired with
// the build-id of the exact image it came from: that is what lets the host pick
// the matching symbol file (see docs/feasibility/ohos-kmp-symbol-strip-host-contract.md).
struct DumpModule {
    std::string name;
    std::string buildId;
};

// Read .note.gnu.build-id straight out of the loaded image's PT_NOTE segments.
// Reading memory (not the file) keeps this independent of sandbox path permissions.
void readBuildIdFromPhdrs(struct dl_phdr_info* info, DumpModule& module) noexcept {
    constexpr char kLowerHexDigits[] = "0123456789abcdef";
    constexpr unsigned int kNibbleShift = 4;
    constexpr unsigned char kNibbleMask = 0x0F;
    try {
    for (int i = 0; i < info->dlpi_phnum; ++i) {
        const ElfW(Phdr)& phdr = info->dlpi_phdr[i];
        if (phdr.p_type != PT_NOTE) {
            continue;
        }
        const char* notePtr = reinterpret_cast<const char*>(info->dlpi_addr + phdr.p_vaddr);
        size_t remaining = phdr.p_memsz;
        while (remaining >= sizeof(ElfW(Nhdr))) {
            const auto* note = reinterpret_cast<const ElfW(Nhdr)*>(notePtr);
            remaining -= sizeof(ElfW(Nhdr));
            const char* name = notePtr + sizeof(ElfW(Nhdr));
            const size_t nameSize = (static_cast<size_t>(note->n_namesz) + ELF_NOTE_ALIGNMENT - 1u) &
                                    ~size_t(ELF_NOTE_ALIGNMENT - 1u);
            if (nameSize > remaining) {
                break;
            }
            const size_t descSize = (static_cast<size_t>(note->n_descsz) + ELF_NOTE_ALIGNMENT - 1u) &
                                    ~size_t(ELF_NOTE_ALIGNMENT - 1u);
            if (descSize > remaining - nameSize || note->n_descsz > descSize) {
                break;
            }
            const char* desc = name + nameSize;
            if (note->n_type == NT_GNU_BUILD_ID && note->n_namesz == BUILD_ID_NAME_LENGTH &&
                std::memcmp(name, "GNU", BUILD_ID_NAME_COMPARE_LENGTH) == 0) {
                for (size_t j = 0; j < note->n_descsz; ++j) {
                    const auto byte = static_cast<unsigned char>(desc[j]);
                    module.buildId.push_back(kLowerHexDigits[byte >> kNibbleShift]);
                    module.buildId.push_back(kLowerHexDigits[byte & kNibbleMask]);
                }
                return;
            }
            const size_t payloadBytes = nameSize + descSize;
            notePtr = name + payloadBytes;
            remaining -= payloadBytes;
        }
    }
    } catch (...) {
        module.buildId.clear();
    }
}

int collectDumpModules(struct dl_phdr_info* info, size_t, void* data) noexcept {
    try {
    auto* modules = static_cast<std::vector<DumpModule>*>(data);
    const char* path = info->dlpi_name;
    if (path == nullptr || path[0] == '\0') {
        return 0;
    }
    const char* slash = std::strrchr(path, '/');
    DumpModule module;
    module.name = slash != nullptr ? slash + 1 : path;
    // Only the Kotlin/Native image can be symbolized host-side; other loaded
    // modules would just add noise to the header.
    if (module.name.rfind("libkn", 0) != 0) {
        return 0;
    }
    readBuildIdFromPhdrs(info, module);
    if (!module.buildId.empty()) {
        modules->push_back(std::move(module));
    }
    return 0;
    } catch (...) {
        return 1;
    }
}

// Dump header (v2). "#"-prefixed so v1 line readers can skip it.
bool emitDumpHeader(FILE* out) noexcept {
    try {
    std::fprintf(out, "# dfx-dump v2\n");
    std::vector<DumpModule> modules;
    dl_iterate_phdr(collectDumpModules, &modules);
    for (const auto& module : modules) {
        std::fprintf(out, "# module: name=%s build-id=%s\n",
                     module.name.c_str(), module.buildId.c_str());
    }
    return std::ferror(out) == 0;
    } catch (...) {
        return false;
    }
}

// Write one thread's symbolicated stack to a FILE* in the human-readable
// thread-dump format: a quoted-name header followed by one line per frame
// ("    at <symbol> (<file>:<line>) [<image>+0x<offset>]"). The image offset is
// kept so consumers can re-symbolicate with the matching .so.
// Returns false on write error.
bool emitStackToFile(FILE* out, const thread_dump::ThreadInfo& thread, const StackTrace<>& frames) noexcept {
    try {
    const std::string name = thread.name.empty() ? "unnamed" : escapeThreadNameForDump(thread.name);
    int written = std::fprintf(out, "\"%s\" tid=%llu domain=%s osState=%s frames=%zu\n",
                               name.c_str(),
                               static_cast<unsigned long long>(thread.tid),
                               thread.domain,
                               thread.osState.c_str(),
                               frames.size());
    if (written < 0) {
        return false;
    }
    if (frames.size() == 0) {
        return std::fprintf(out, "    (unavailable)\n") >= 0 && std::ferror(out) == 0;
    }
    auto parts = GetStackTraceFrameParts(frames.data());
    for (const auto& part : parts) {
        if (part.inlinedFramesSkipped) {
            if (std::fprintf(out, "    ... [some inlined frames skipped]\n") < 0) {
                return false;
            }
            continue;
        }
        const bool unresolved = part.symbol.empty() || part.symbol == "0x0";
        std::string line = "    at ";
        line += unresolved ? "<unknown>" : part.symbol;
        if (!part.location.empty()) {
            line += ' ';
            line += part.location;
        }
        if (part.inlined) {
            line += " [inlined]";
        }
        char address[80];
        std::snprintf(address, sizeof(address), " [%s+0x%" PRIxPTR "]",
                      part.image.c_str(), part.imageOffset);
        line += address;
        if (std::fprintf(out, "%s\n", line.c_str()) < 0) {
            return false;
        }
    }
    return std::ferror(out) == 0;
    } catch (...) {
        return false;
    }
}

// Emit a concise hilog summary line (one line per thread, no frame details).
void emitStackSummary(uint64_t tid, const StackTrace<>& frames) noexcept {
    RuntimeLogInfo({kTagThreadDump}, "[ThreadDump] tid=%llu frames=%zu",
                   static_cast<unsigned long long>(tid), frames.size());
}

// Symbolicated frames for hilog. RuntimeLog truncates each formatted entry to 1024 B,
// so each frame is a separate line (same approach as LockRegistry).
void emitStackToHilog(const thread_dump::ThreadInfo& thread, const StackTrace<>& frames) noexcept {
    try {
    const std::string name = thread.name.empty() ? "-" : escapeThreadNameForDump(thread.name);
    RuntimeLogInfo(
            {kTagThreadDump}, "[ThreadDump] thread tid=%llu domain=%s osState=%s name=%s frames=%zu",
            static_cast<unsigned long long>(thread.tid), thread.domain, thread.osState.c_str(),
            name.c_str(), frames.size());
    if (frames.size() == 0) {
        RuntimeLogInfo({kTagThreadDump}, "[ThreadDump]     (unavailable)");
        return;
    }
    auto parts = GetStackTraceFrameParts(frames.data());
    for (const auto& part : parts) {
        if (part.inlinedFramesSkipped) {
            RuntimeLogInfo({kTagThreadDump}, "[ThreadDump]     ... [some inlined frames skipped]");
            continue;
        }
        const bool unresolved = part.symbol.empty() || part.symbol == "0x0";
        std::string line = "[ThreadDump]     at ";
        line += unresolved ? "<unknown>" : part.symbol;
        if (!part.location.empty()) {
            line += ' ';
            line += part.location;
        }
        if (part.inlined) {
            line += " [inlined]";
        }
        char address[80];
        std::snprintf(address, sizeof(address), " [%s+0x%" PRIxPTR "]",
                      part.image.c_str(), part.imageOffset);
        line += address;
        RuntimeLogInfo({kTagThreadDump}, "%s", line.c_str());
    }
    } catch (...) {
        RuntimeLogInfo({kTagThreadDump}, "[ThreadDump] failed to format stack tid=%llu",
                       static_cast<unsigned long long>(thread.tid));
    }
}

} // namespace

#if defined(__x86_64__)
void thread_dump::setNativeStackAnchor(uintptr_t framePointer, uintptr_t programCounter) noexcept {
    g_nativeStackAnchors.setCurrent({framePointer, programCounter});
}

void thread_dump::clearCurrentNativeStackAnchor() noexcept {
    g_nativeStackAnchors.clearCurrent();
}

void thread_dump::clearNativeStackAnchor() noexcept {
    g_nativeStackAnchors.clearAll();
}

void thread_dump::pushNativeStackAnchor() noexcept {
    g_nativeStackAnchors.pushCurrent();
}

void thread_dump::popNativeStackAnchor() noexcept {
    g_nativeStackAnchors.popCurrent();
}
#endif

bool thread_dump::tryAcquireDumpExclusive() noexcept {
    return mm::tryAcquireDumpExclusive();
}

void thread_dump::releaseDumpExclusive() noexcept {
    mm::releaseDumpExclusive();
}

bool thread_dump::isDumpExclusiveHeld() noexcept {
    return mm::isDumpExclusiveHeld();
}

void thread_dump::serviceSafePointIfNeeded() noexcept {
    if (!mm::ThreadRegistry::IsCurrentThreadRegistered()) {
        return;
    }
    const ThreadState currentState = mm::ThreadRegistry::Instance().CurrentThreadData()->state();
    if (currentState == ThreadState::kRunnable) {
        mm::safePoint();
    }
}

std::vector<thread_dump::ThreadInfo> thread_dump::listThreads() noexcept {
    try {
    std::vector<ThreadInfo> out;
    {
        // Copy tid/state under a safepoint-aware non-blocking registry lock, then read
        // /proc outside it: avoids both GC-vs-registry deadlock and holding the lock during I/O.
        auto iter = lockThreadRegistrySafepointAware();
        for (auto& thread : iter) {
            ThreadInfo info;
            info.tid = static_cast<uint64_t>(thread.threadId());
            info.domain = domainName(thread.state());
            out.push_back(std::move(info));
        }
    }
    for (auto& info : out) {
        info.osState = osStateNameByTid(static_cast<int>(info.tid));
        info.name = threadNameByTid(info.tid);
    }
    return out;
    } catch (...) {
        RuntimeLogInfo({kTagThreadDump}, "[ThreadDump] failed to list threads");
        return {};
    }
}

StackTrace<> thread_dump::captureThreadStack(uint64_t tid, int64_t budgetMs, CaptureStatus& status) noexcept {
    try {
    if (budgetMs <= 0) {
        status = CaptureStatus::TIMED_OUT;
        return StackTrace<>{};
    }
    if (tid == 0) {
        status = CaptureStatus::NOT_REGISTERED;
        return StackTrace<>{};
    }
    if (tid == static_cast<uint64_t>(konan::currentThreadId())) {
        // Skip the diagnostic frame, then cap at the user-visible limit;
        // the cap keeps the topmost frames.
        status = CaptureStatus::CAPTURED;
        return StackTrace<>::current(/* skipFrames = */ 1, thread_dump::kMaxUserVisibleStackFrames);
    }
    return captureRemoteThreadStack(tid, budgetMs, status);
    } catch (...) {
        status = CaptureStatus::FAILED;
        RuntimeLogInfo({kTagThreadDump}, "[ThreadDump] failed to capture stack tid=%llu",
                       static_cast<unsigned long long>(tid));
        return StackTrace<>{};
    }
}

StackTrace<> thread_dump::captureThreadStack(uint64_t tid) noexcept {
    CaptureStatus status = CaptureStatus::FAILED;
    return captureThreadStack(tid, kSingleCaptureBudgetMs, status);
}

bool thread_dump::dumpThreadStack(uint64_t tid) noexcept {
    try {
    if (tid == 0) {
        return false;
    }
    ExclusiveDumpGuard exclusive;
    if (!exclusive) {
        RuntimeLogInfo({kTagThreadDump}, "[ThreadDump] dumpThreadStack skipped: exclusive dump in progress");
        return false;
    }
    auto frames = captureThreadStack(tid);
    bool ok = frames.size() > 0;
    thread_dump::ThreadInfo info;
    if (!findThreadInfo(tid, info)) {
        info.tid = tid;
    }
    emitStackToHilog(info, frames);
    return ok;
    } catch (...) {
        RuntimeLogInfo({kTagThreadDump}, "[ThreadDump] failed to dump stack tid=%llu",
                       static_cast<unsigned long long>(tid));
        return false;
    }
}

bool thread_dump::dumpAllThreadStacks() noexcept {
    try {
    ExclusiveDumpGuard exclusive;
    if (!exclusive) {
        RuntimeLogInfo({kTagThreadDump}, "[ThreadDump] dumpAllThreadStacks skipped: exclusive dump in progress");
        return false;
    }
    bool any = false;
    auto threads = listThreads();
    RuntimeLogInfo({kTagThreadDump}, "[ThreadDump] dumpAll count=%zu", threads.size());
    for (const auto& t : threads) {
        // Service any pending GC suspension before each capture: keeps the
        // dumper responsive to GC stop-the-world between captures, avoiding
        // the registry-lock deadlock (see captureRemoteThreadStack).
        serviceSafePointIfNeeded();
        auto frames = captureThreadStack(t.tid);
        if (frames.size() > 0) {
            any = true;
        }
        emitStackToHilog(t, frames);
    }
    return any;
    } catch (...) {
        RuntimeLogInfo({kTagThreadDump}, "[ThreadDump] failed to dump all stacks");
        return false;
    }
}

bool thread_dump::dumpThreadStackToFd(uint64_t tid, int fd) noexcept {
    try {
    if (fd < 0 || tid == 0) {
        return false;
    }
    ExclusiveDumpGuard exclusive;
    if (!exclusive) {
        RuntimeLogInfo({kTagThreadDump}, "[ThreadDump] dumpThreadStackToFd skipped: exclusive dump in progress");
        return false;
    }
    // Service any pending GC suspension before capture, so a GC
    // stop-the-world can complete instead of deadlocking on the
    // registry lock (see captureRemoteThreadStack).
    serviceSafePointIfNeeded();
    auto frames = captureThreadStack(tid);
    bool ok = frames.size() > 0;
    const int duplicateFd = dup(fd);
    if (duplicateFd < 0) {
        RuntimeLogInfo({kTagThreadDump}, "[ThreadDump] dup failed (single dump)");
        return false;
    }
    std::unique_ptr<FILE, int (*)(FILE*)> out(fdopen(duplicateFd, "a"), &std::fclose);
    if (out == nullptr) {
        // POSIX leaves the descriptor open when fdopen fails. Close only
        // the duplicate; the caller retains ownership of fd.
        close(duplicateFd);
        RuntimeLogInfo({kTagThreadDump}, "[ThreadDump] fdopen failed (single dump)");
        return false;
    }
    bool writeOk = emitDumpHeader(out.get());
    thread_dump::ThreadInfo info;
    if (!findThreadInfo(tid, info)) {
        info.tid = tid;
    }
    writeOk = emitStackToFile(out.get(), info, frames) && writeOk;
    if (!writeOk) {
        RuntimeLogInfo({kTagThreadDump}, "[ThreadDump] write failed tid=%llu",
                       static_cast<unsigned long long>(tid));
    }
    const int flushResult = std::fflush(out.get());
    const int closeResult = std::fclose(out.release());
    emitStackSummary(tid, frames);
    return ok && writeOk && flushResult == 0 && closeResult == 0;
    } catch (...) {
        RuntimeLogInfo({kTagThreadDump}, "[ThreadDump] failed to write stack tid=%llu",
                       static_cast<unsigned long long>(tid));
        return false;
    }
}

bool thread_dump::dumpAllThreadStacksToFd(int fd) noexcept {
    try {
    if (fd < 0) {
        return false;
    }
    ExclusiveDumpGuard exclusive;
    if (!exclusive) {
        RuntimeLogInfo({kTagThreadDump}, "[ThreadDump] dumpAllThreadStacksToFd skipped: exclusive dump in progress");
        return false;
    }
    bool any = false;
    auto threads = listThreads();
    RuntimeLogInfo({kTagThreadDump}, "[ThreadDump] dumpAll count=%zu", threads.size());

    // A registered thread yielding zero frames means its capture failed
    // (typically a 500ms timeout). Baseline threads with empty stacks can do
    // this only rarely, so a budget of threads/3+1 failures means capture is
    // systematically broken (e.g. signals blocked for most threads); aborting
    // beats grinding through a full timeout per remaining thread. Returning
    // false (not hanging) is the safe outcome for the caller.
    size_t timeoutBudget = threads.size() / 3 + 1;
    size_t timeoutsThisRun = 0;
    bool aborted = false;

    const int duplicateFd = dup(fd);
    if (duplicateFd < 0) {
        RuntimeLogInfo({kTagThreadDump}, "[ThreadDump] dup failed (all stacks)");
        return false;
    }
    std::unique_ptr<FILE, int (*)(FILE*)> outFile(fdopen(duplicateFd, "a"), &std::fclose);
    if (outFile == nullptr) {
        close(duplicateFd);
        RuntimeLogInfo({kTagThreadDump}, "[ThreadDump] fdopen failed (all stacks)");
        return false;
    }
    // Flush after every thread: FUSE-backed app sandboxes on the OHOS
    // emulator stall intermittent large write bursts (~0.8MB+), so keep
    // each write burst to one thread's ~3KB of symbolized frames.
    bool fileWriteOk = std::setvbuf(outFile.get(), nullptr, _IOFBF, FILE_BUFFER_BYTES) == 0;
    fileWriteOk = emitDumpHeader(outFile.get()) && fileWriteOk;

    for (const auto& t : threads) {
        // Service any pending GC suspension before each capture: keeps the
        // dumper responsive to GC stop-the-world between captures, avoiding
        // the registry-lock deadlock (see captureRemoteThreadStack).
        serviceSafePointIfNeeded();
        auto captureStart = std::chrono::steady_clock::now();
        auto frames = captureThreadStack(t.tid);
        auto captureMs = std::chrono::duration_cast<std::chrono::milliseconds>(
                                 std::chrono::steady_clock::now() - captureStart)
                                 .count();
        if (frames.size() > 0) {
            any = true;
        } else if (t.tid != 0) {
            // Registered thread yielded zero frames: count as a capture failure.
            ++timeoutsThisRun;
            if (timeoutsThisRun >= timeoutBudget) {
                RuntimeLogInfo(
                        {kTagThreadDump}, "[ThreadDump] dumpAll aborted: too many capture timeouts (%zu/%zu)",
                        timeoutsThisRun, timeoutBudget);
                aborted = true;
                break;
            }
        }
        if (fileWriteOk) {
            // Progress + per-capture latency to hilog even in file mode: makes a
            // mid-dump stall attributable (which capture, how long it took)
            // without routing frame data through hilog.
            RuntimeLogInfo(
                    {kTagThreadDump}, "[ThreadDump] capture done tid=%llu frames=%zu ms=%lld",
                    static_cast<unsigned long long>(t.tid), frames.size(),
                    static_cast<long long>(captureMs));
            if (!emitStackToFile(outFile.get(), t, frames)) {
                RuntimeLogInfo({kTagThreadDump}, "[ThreadDump] write failed tid=%llu",
                               static_cast<unsigned long long>(t.tid));
                fileWriteOk = false;
            }
            // Keep write bursts small (see setvbuf above): one flush per thread.
            if (std::fflush(outFile.get()) != 0 || std::ferror(outFile.get()) != 0) {
                fileWriteOk = false;
            }
        }
    }
    if (fileWriteOk) {
        if (std::fprintf(outFile.get(), "[ThreadDump] end count=%zu\n", threads.size()) < 0) {
            fileWriteOk = false;
        }
    }
    const int closeResult = std::fclose(outFile.release());
    RuntimeLogInfo({kTagThreadDump}, "[ThreadDump] dumpAll done, count=%zu, timeouts=%zu/%zu, output=%s",
                   threads.size(), timeoutsThisRun, timeoutBudget, "file");
    if (aborted) {
        return false;
    }
    return any && fileWriteOk && closeResult == 0;
    } catch (...) {
        RuntimeLogInfo({kTagThreadDump}, "[ThreadDump] failed to write all stacks");
        return false;
    }
}

#else // !KONAN_OHOS: empty implementation, preserving pre-existing runtime behaviour.

using namespace kotlin;

bool thread_dump::tryAcquireDumpExclusive() noexcept { return true; }
void thread_dump::releaseDumpExclusive() noexcept {}
bool thread_dump::isDumpExclusiveHeld() noexcept { return false; }
void thread_dump::serviceSafePointIfNeeded() noexcept {}

std::vector<thread_dump::ThreadInfo> thread_dump::listThreads() noexcept {
    return {};
}

StackTrace<> thread_dump::captureThreadStack(uint64_t, int64_t, CaptureStatus& status) noexcept {
    status = CaptureStatus::NOT_REGISTERED;
    return StackTrace<>{};
}

StackTrace<> thread_dump::captureThreadStack(uint64_t tid) noexcept {
    CaptureStatus status = CaptureStatus::FAILED;
    return captureThreadStack(tid, kSingleCaptureBudgetMs, status);
}

bool thread_dump::dumpThreadStack(uint64_t) noexcept { return false; }
bool thread_dump::dumpAllThreadStacks() noexcept { return false; }
bool thread_dump::dumpThreadStackToFd(uint64_t, int) noexcept { return false; }
bool thread_dump::dumpAllThreadStacksToFd(int) noexcept { return false; }

#endif // KONAN_OHOS

HAS_SAFEPOINT
extern "C" OBJ_GETTER0(Kotlin_native_runtime_Debugging_listThreadsSnapshot) {
#if KONAN_OHOS
    constexpr size_t SNAPSHOT_THREAD_RESERVE_BYTES = 32;
    try {
    auto threads = thread_dump::listThreads();
    std::string buf;
    buf.reserve(threads.size() * SNAPSHOT_THREAD_RESERVE_BYTES);
    for (const auto& t : threads) {
        buf += std::to_string(t.tid);
        buf += '\t';
        buf += t.domain;
        buf += '\t';
        buf += t.osState;
        buf += '\t';
        appendEscapedThreadName(buf, t.name);
        buf += '\n';
    }
    RETURN_RESULT_OF(CreateStringFromCString, buf.c_str());
    } catch (...) {
        RuntimeLogInfo({kTagThreadDump}, "[ThreadDump] failed to create thread snapshot");
        RETURN_RESULT_OF(CreateStringFromCString, "");
    }
#else
    RETURN_RESULT_OF(CreateStringFromCString, "");
#endif
}

HAS_SAFEPOINT
extern "C" RUNTIME_NOTHROW bool Kotlin_native_runtime_Debugging_dumpThreadStack(KRef, KLong tid) {
#if KONAN_OHOS
    return thread_dump::dumpThreadStack(static_cast<uint64_t>(tid));
#else
    (void)tid;
    return false;
#endif
}

HAS_SAFEPOINT
extern "C" RUNTIME_NOTHROW bool Kotlin_native_runtime_Debugging_dumpAllThreadStacks(KRef) {
#if KONAN_OHOS
    return thread_dump::dumpAllThreadStacks();
#else
    return false;
#endif
}

HAS_SAFEPOINT
extern "C" RUNTIME_NOTHROW bool Kotlin_native_runtime_Debugging_dumpThreadStackToFile(KRef, KLong tid, KInt fd) {
#if KONAN_OHOS
    return thread_dump::dumpThreadStackToFd(static_cast<uint64_t>(tid), static_cast<int>(fd));
#else
    (void)tid; (void)fd;
    return false;
#endif
}

HAS_SAFEPOINT
extern "C" RUNTIME_NOTHROW bool Kotlin_native_runtime_Debugging_dumpAllThreadStacksToFile(KRef, KInt fd) {
#if KONAN_OHOS
    return thread_dump::dumpAllThreadStacksToFd(static_cast<int>(fd));
#else
    (void)fd;
    return false;
#endif
}


/*
 * Copyright 2024 JetBrains s.r.o. Use of this source code is governed by the Apache 2.0 license
 * that can be found in the LICENSE file.
 */

#include "MemoryDump.hpp"
#include "MemoryDumpInternal.hpp"

#ifdef KONAN_OHOS
#include <csignal>
#include <sys/wait.h>
#include <unistd.h>
#include <cerrno>
#include <cstdio>
#include <cstring>
#endif
#include <chrono>
#include <mutex>
#include <system_error>

#include "Logging.hpp"

namespace kotlin::mm {

#ifdef KONAN_OHOS
// Last forked dump child.
//
// SIGCHLD is ignored, matching develop-2.2.21-OH: finished dump children are
// kernel-reaped and a still-running child skips the next fork. HiDebug may see
// ECHILD in WaitForLastForkedDump without exit status; OOM does not wait. SIG_IGN
// is process-wide (same caveat as 2.2.21).
//
// HiDebug waitpid runs after DumpGuard is released, so a concurrent dump can
// enter CanStartForkedDump in that window. A child owned by a waiter is only
// observed here (/proc state, no reap) and reaped in WaitForLastForkedDump.
// Reaping it early drops the exit status or waits for a different child.
static std::once_flag gSigchldIgnOnce;
static std::mutex gForkMu;
static pid_t gChildPid = 0;
static int gWaiters = 0;
static bool gChildOwnedByWaiter = false;

// Upper bound for a forked dump child. A torn address-space snapshot can corrupt a region chain
// into a cycle, and the child would spin instead of exiting; SIGALRM terminates it (the default
// action is an abnormal exit), which WaitForLastForkedDump reports via waitpid, so the dump
// worker cannot hang forever in a blocking waitpid.
static constexpr unsigned kForkedDumpWatchdogSeconds = 120;

enum class ChildLiveness { kRunning, kExited, kGone, kError };

static pid_t WaitPidRetry(pid_t pid, int* status, int options) {
    pid_t waited;
    do {
        waited = waitpid(pid, status, options);
    } while (waited < 0 && errno == EINTR);
    return waited;
}

// Does not reap. Zombie (state Z) means the child has exited and still holds
// its status for WaitForLastForkedDump.
static ChildLiveness QueryChild(pid_t pid) {
    char path[64];
    std::snprintf(path, sizeof(path), "/proc/%d/stat", static_cast<int>(pid));
    FILE* file = std::fopen(path, "r");
    if (file == nullptr) {
        if (errno == ENOENT) return ChildLiveness::kGone;
        return ChildLiveness::kError;
    }
    char buf[512];
    char* line = std::fgets(buf, sizeof(buf), file);
    int readErrno = errno;
    std::fclose(file);
    if (line == nullptr) {
        errno = readErrno;
        return ChildLiveness::kError;
    }
    // comm may contain spaces and ')'. After the last ')' comes " <state>".
    constexpr int kSpaceAfterComm = 1;
    constexpr int kStateAfterComm = 2;
    char* rparen = std::strrchr(buf, ')');
    if (rparen == nullptr || rparen[kSpaceAfterComm] != ' ' || rparen[kStateAfterComm] == '\0') {
        return ChildLiveness::kError;
    }
    if (rparen[kStateAfterComm] == 'Z') return ChildLiveness::kExited;
    return ChildLiveness::kRunning;
}

static bool CanStartForkedDump() {
    std::call_once(gSigchldIgnOnce, [] {
        (void)signal(SIGCHLD, SIG_IGN);
    });
    std::lock_guard<std::mutex> lock(gForkMu);
    if (gChildPid <= 0) return true;

    const pid_t pid = gChildPid;
    const ChildLiveness state = QueryChild(pid);
    if (state == ChildLiveness::kError) {
        if (gChildOwnedByWaiter) {
            RuntimeLogWarning({kTagMemDump},
                "Cannot read /proc/%d/stat errno=%d, leaving child for waitpid.", pid, errno);
            return false;
        }
        int status = 0;
        pid_t waited = WaitPidRetry(pid, &status, WNOHANG);
        if (waited == 0) {
            RuntimeLogInfo({kTagMemDump},
                "Previous forked dump (pid=%d) still running, skipping.", pid);
            return false;
        }
        if (waited < 0 && errno != ECHILD) {
            RuntimeLogWarning({kTagMemDump},
                "waitpid(%d, WNOHANG) failed errno=%d, skipping dump.", pid, errno);
            return false;
        }
        gChildPid = 0;
        gChildOwnedByWaiter = false;
        return true;
    }
    if (state == ChildLiveness::kRunning) {
        RuntimeLogInfo({kTagMemDump},
            "Previous forked dump (pid=%d) still running, skipping.", pid);
        return false;
    }
    // A waiter still owns this pid. kGone means /proc vanished (already reaped
    // by SIGCHLD=SIG_IGN or waitpid(-1)); do not start another dump or the
    // waiter will waitpid the wrong child.
    if (gChildOwnedByWaiter &&
            (state == ChildLiveness::kExited || state == ChildLiveness::kGone)) {
        RuntimeLogInfo({kTagMemDump},
            "Previous forked dump (pid=%d) %s; leaving it for waitpid.",
            pid, state == ChildLiveness::kGone ? "is gone" : "exited");
        return false;
    }
    if (state == ChildLiveness::kExited) {
        int status = 0;
        if (WaitPidRetry(pid, &status, 0) < 0 && errno != ECHILD) {
            RuntimeLogWarning({kTagMemDump},
                "waitpid(%d) failed errno=%d, skipping dump.", pid, errno);
            return false;
        }
    }
    gChildPid = 0;
    gChildOwnedByWaiter = false;
    return true;
}

void ArmForkedDumpWaiter() noexcept {
    std::lock_guard<std::mutex> lock(gForkMu);
    ++gWaiters;
}

void DisarmForkedDumpWaiter() noexcept {
    std::lock_guard<std::mutex> lock(gForkMu);
    if (gWaiters > 0) {
        --gWaiters;
    }
}

static bool DumpMemoryAsyncFork(int fd, bool isStrip, double prepMs, bool allowParallel) {
    if (!CanStartForkedDump()) { return false; }

    using Clock = std::chrono::high_resolution_clock;
    RuntimeLogInfo({kTagMemDump}, "Attempting to fork process for memory dump.");
    auto forkStart = Clock::now();
    int pid = fork();
    auto forkEnd = Clock::now();
    if (pid < 0) {
        RuntimeLogError({kTagMemDump}, "Failed to fork process for memory dump.");
        return false;
    }
    if (pid == 0) {
        // Bound the child: a corrupted (torn) snapshot must not hang the dump worker in waitpid.
        alarm(kForkedDumpWatchdogSeconds);
        RuntimeLogInfo({kTagMemDump},
            "  fork/child: fork=%.2f ms, prepare=%.2f ms",
            std::chrono::duration<double, std::milli>(forkEnd - forkStart).count(), prepMs);
        // Parallel dump/gzip matches #323. OOM uses the same parallel child.
        try {
            DumpMemoryOrThrow(fd, isStrip, allowParallel);
        } catch (...) {
            _exit(1);
        }
        RuntimeLogInfo({kTagMemDump}, "Forked process memory dump done.");
        _exit(0);
    }
    {
        std::lock_guard<std::mutex> lock(gForkMu);
        gChildPid = pid;
        gChildOwnedByWaiter = gWaiters > 0;
    }
    RuntimeLogInfo({kTagMemDump},
        "  fork/parent: fork=%.2f ms, prepare=%.2f ms, child_pid=%d",
        std::chrono::duration<double, std::milli>(forkEnd - forkStart).count(), prepMs, pid);
    return true;
}

bool WaitForLastForkedDump() noexcept {
    pid_t pid = 0;
    {
        std::lock_guard<std::mutex> lock(gForkMu);
        pid = gChildPid;
        if (pid > 0) {
            // Keep gChildPid registered until waitpid returns. Clearing it here
            // would make CanStartForkedDump see pid<=0 and fork a second child
            // while this one is still writing the dump.
            gChildOwnedByWaiter = true;
        }
        if (gWaiters > 0) {
            --gWaiters;
        }
    }
    if (pid <= 0) {
        return true;
    }
    int status = 0;
    pid_t waited = WaitPidRetry(pid, &status, 0);
    const int waitErrno = errno;
    {
        std::lock_guard<std::mutex> lock(gForkMu);
        if (gChildPid == pid) {
            gChildPid = 0;
            gChildOwnedByWaiter = false;
        }
    }
    if (waited != pid) {
        // ECHILD: child already reaped (SIGCHLD ignored). Gzip should be done.
        if (waited < 0 && waitErrno == ECHILD) {
            RuntimeLogWarning({kTagMemDump},
                "waitpid(%d) got ECHILD; dump child was already reaped", pid);
            return true;
        }
        RuntimeLogError({kTagMemDump}, "waitpid(%d) for dump child failed", pid);
        return false;
    }
    if (!WIFEXITED(status) || WEXITSTATUS(status) != 0) {
        RuntimeLogError({kTagMemDump}, "Dump child pid=%d exited abnormally status=%d", pid, status);
        return false;
    }
    return true;
}
#endif

bool DumpMemoryAsync(int fd, bool isStrip, bool allowParallel) noexcept {
#ifndef KONAN_OHOS
    (void)allowParallel;
    if (isStrip) {
        RuntimeLogError({kTagMemDump}, "Stripped asynchronous memory dump is only supported on OHOS");
        return false;
    }
    // Non-OHOS matches upstream: synchronous raw dump, no gzip and no fork.
    return DumpMemory(fd);
#else
    using Clock = std::chrono::high_resolution_clock;
    auto prepStart = Clock::now();
    PrepareForMemoryDump();
    auto prepEnd = Clock::now();
    double prepMs = std::chrono::duration<double, std::milli>(prepEnd - prepStart).count();
    bool success = true;
    try {
        success = DumpMemoryAsyncFork(fd, isStrip, prepMs, allowParallel);
    } catch (const std::system_error& e) {
        success = false;
        RuntimeLogError({kTagMemDump}, "Memory dump error: %s", e.what());
    }
    return success;
#endif
}

} // namespace kotlin::mm

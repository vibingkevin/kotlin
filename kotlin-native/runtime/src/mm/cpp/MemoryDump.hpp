/*
 * Copyright 2024 JetBrains s.r.o. Use of this source code is governed by the Apache 2.0 license
 * that can be found in the LICENSE file.
 */

#ifndef RUNTIME_MEMORY_DUMP_HPP
#define RUNTIME_MEMORY_DUMP_HPP

namespace kotlin::mm {

/**
 * Non-blocking dump gate shared by heap dump (DumpGuard) and thread dump
 * (ThreadDump / LockRegistry holder-stack capture). Returns false when another
 * dump already holds the gate.
 */
bool tryAcquireDumpExclusive() noexcept;
void releaseDumpExclusive() noexcept;
bool isDumpExclusiveHeld() noexcept;

/**
 * RAII guard ensuring only one dump runs at a time.
 *
 * Uses non-blocking try-lock semantics: if another dump is already in
 * progress, acquisition fails and `operator bool()` returns false.
 * The caller should check the guard before proceeding:
 *
 *   DumpGuard guard;
 *   if (!guard) return false;  // another dump is running
 *
 * On the OHOS fork path the parent holds the guard until DumpMemoryAsync
 * returns (after fork). The child inherits a locked flag and _exit()s
 * without running the destructor. HiDebug waitpid is WaitForLastForkedDump.
 */
class DumpGuard {
public:
    DumpGuard() noexcept;
    ~DumpGuard();
    explicit operator bool() const noexcept { return acquired_; }
    DumpGuard(const DumpGuard&) = delete;
    DumpGuard& operator=(const DumpGuard&) = delete;
private:
    bool acquired_;
};

/**
 * Dumps memory into the given POSIX file in raw Kotlin/Native Dump file format
 * (no compression, no fork), and returns success flag. Must be called during STW.
 *
 * The dump includes raw contents of Kotlin objects in binary form, together
 * with corresponding type layouts. The dump can be combined with additional
 * metadata emitted by the compiler and converted to the "hprof" format by an
 * external tool.
 *
 * This function matches the official Kotlin framework interface signature.
 * Does not close `fd`.
 */
bool DumpMemory(int fd) noexcept;

/**
 * Gzip dump. Must be called during STW.
 *
 * On OHOS the dump runs in a forked child so the parent can resume after
 * fork. `allowParallel` selects parallel heap walk and gzip in that child.
 * On other platforms this falls back to DumpMemory (raw, strip unsupported).
 *
 * Does not close `fd`. Does not wait for the OHOS child. HiDebug must
 * ArmForkedDumpWaiter before this call and WaitForLastForkedDump after
 * ResumeThreads so the gzip stream is complete and the child is not reaped
 * by a concurrent dump.
 */
bool DumpMemoryAsync(int fd, bool isStrip, bool allowParallel = true) noexcept;

/**
 * DumpGuard plus STW, then DumpMemoryAsync. The Kotlin two-argument API
 * and the OOM path both pass allowParallel=true.
 */
bool DumpMemoryAsyncGuarded(int fd, bool isStrip, bool allowParallel = true) noexcept;

#ifdef KONAN_OHOS
/**
 * Mark the next forked dump as owned by a caller that will waitpid.
 * CanStartForkedDump will not reap that child. Pair with
 * WaitForLastForkedDump, or DisarmForkedDumpWaiter if fork was not accepted.
 */
void ArmForkedDumpWaiter() noexcept;
void DisarmForkedDumpWaiter() noexcept;
/**
 * Blocking waitpid for the last forked dump child. No-op if none.
 * The child stays registered until waitpid returns so CanStartForkedDump
 * cannot start another fork in that window.
 */
bool WaitForLastForkedDump() noexcept;
#endif

} // namespace kotlin::mm

#endif // RUNTIME_MEMORY_DUMP_HPP

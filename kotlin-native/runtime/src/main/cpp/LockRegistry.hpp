/*
 * Copyright (C) 2026 Huawei Device Co., Ltd.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the LICENSE file.
 */

#ifndef RUNTIME_LOCK_REGISTRY_H
#define RUNTIME_LOCK_REGISTRY_H

#include <atomic>
#include <cstdint>
#include <pthread.h>

#include "Memory.h"
#include "Types.h"

#ifndef ENABLE_LOCK_REGISTRY
#define ENABLE_LOCK_REGISTRY 0
#endif

namespace kotlin {
namespace lock_registry {

// Optional structured log callback for IDE/agent consumers; default nullptr (stderr only historically).
using LogCallback = void (*)(const char* message);

void setLogCallback(LogCallback callback) noexcept;

// Emit a timeout report when wait exceeds this threshold (ms); default 5000.
void setContentionTimeoutMs(uint64_t timeoutMs) noexcept;

// Watchdog scan interval (ms); default 1000.
void setWatchdogIntervalMs(uint64_t intervalMs) noexcept;

// Allocates a unique non-zero token for a Kotlin Lock instance so moving GCs (CMC) never
// invalidate registry map keys when an object is relocated while held.
uint64_t nextObjectLockToken() noexcept;

void notifyBeforeLock(uint64_t lockToken, const char* lockType) noexcept;
void notifyLockAcquired(uint64_t lockToken, const char* lockType) noexcept;
void notifyLockReleased(uint64_t lockToken) noexcept;

void notifyBeforeLock(pthread_mutex_t* mutex, const char* lockType) noexcept;
void notifyLockAcquired(pthread_mutex_t* mutex, const char* lockType) noexcept;
void notifyLockReleased(pthread_mutex_t* mutex) noexcept;

// DFX runtime master switch: compile-time presence stays in ENABLE_LOCK_REGISTRY;
// the hot-path guard reads this flag so the host app can toggle the registry
// from its own configuration. Default false (no behaviour change unless enabled).
void setRuntimeEnabled(bool on) noexcept;
bool runtimeEnabled() noexcept;

/** Hot-path guard: compile-time presence AND runtime switch, one relaxed load. */
inline bool hotPathEnabled() noexcept {
#if ENABLE_LOCK_REGISTRY
    return runtimeEnabled();
#else
    return false;
#endif
}

} // namespace lock_registry

// Structured lock report (consumed by the CDP KMPLock domain): fires once when the watchdog detects a timeout/cycle.
// Pointers/stacks are valid only during the callback; waiter stacks come from notifyBeforeLock captures
// (uncontended acquires capture nothing).
namespace lock_report {

struct LockReport {
    bool isCycle = false;
    uint64_t lockId = 0;
    const char* lockType = nullptr; // valid only during the callback
    uint64_t holderTid = 0;         // 0 = unknown/no holder
    uint64_t waiterTid = 0;
    uint64_t waitMs = 0;
    const void* const* waiterPcs = nullptr; // valid only during the callback; may be null
    size_t waiterPcCount = 0;
};

} // namespace lock_report

namespace lock_registry {

using LockReportCallback = void (*)(const lock_report::LockReport& report, void* ctx) noexcept;

/**
 * Structured report callback (coexists with setLogCallback); ctx is passed back unchanged.
 * Empty implementation in noop builds.
 */
void setReportCallback(LockReportCallback callback, void* ctx) noexcept;

/** True when compiled with ENABLE_LOCK_REGISTRY=1 and the runtime switch is on. */
bool enabled() noexcept;

uint64_t getContentionTimeoutMs() noexcept;
uint64_t getWatchdogIntervalMs() noexcept;

} // namespace lock_registry
} // namespace kotlin

#ifdef __cplusplus
extern "C" {
#endif

// Kotlin @GCUnsafeCall entry points; no-ops when the macro is off so linking always succeeds.
RUNTIME_NOTHROW KLong Kotlin_LockRegistry_nextToken();
RUNTIME_NOTHROW void Kotlin_LockRegistry_notifyBeforeLock(KLong lockToken);
RUNTIME_NOTHROW void Kotlin_LockRegistry_notifyLockAcquired(KLong lockToken);
RUNTIME_NOTHROW void Kotlin_LockRegistry_notifyLockReleased(KLong lockToken);

#ifdef __cplusplus
} // extern "C"
#endif

#endif // RUNTIME_LOCK_REGISTRY_H

/*
 * Copyright 2010-2018 JetBrains s.r.o. Use of this source code is governed by the Apache 2.0 license
 * that can be found in the LICENSE file.
 */

@file:OptIn(ExperimentalAtomicApi::class)

package kotlin.native.concurrent

import kotlin.experimental.ExperimentalNativeApi
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.decrementAndFetch
import kotlin.concurrent.atomics.incrementAndFetch
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.native.internal.GCUnsafeCall

@ThreadLocal
private object CurrentThread {
    val id = Any()
}

@OptIn(ExperimentalNativeApi::class)
internal class Lock {
    private val locker_ = AtomicInt(0)
    private val reenterCount_ = AtomicInt(0)
    // Stable monotonic token: moving GCs (CMC) can relocate `this` while the lock is held.
    private val registryToken_ = nextLockRegistryToken()

    // TODO: make it properly reschedule instead of spinning.
    @OptIn(ExperimentalStdlibApi::class)
    fun lock() {
        val lockData = CurrentThread.id.hashCode()
        // Register at most one waiter per contended wait attempt to avoid flooding the registry while spinning.
        var waitingLogged = false
        loop@ do {
            val old = locker_.compareAndExchange(0, lockData)
            when (old) {
                lockData -> {
                    // Was locked by us already.
                    val _ = reenterCount_.incrementAndFetch()
                    break@loop
                }
                0 -> {
                    // We just got the lock.
                    assert(reenterCount_.load() == 0)
                    notifyLockAcquired(registryToken_)
                    break@loop
                }
                else -> {
                    if (!waitingLogged) {
                        notifyBeforeLock(registryToken_)
                        waitingLogged = true
                    }
                }
            }
        } while (true)
    }

    @OptIn(ExperimentalStdlibApi::class)
    fun unlock() {
        if (reenterCount_.load() > 0) {
            val _ = reenterCount_.decrementAndFetch()
        } else {
            val lockData = CurrentThread.id.hashCode()
            val old = locker_.compareAndExchange(lockData, 0)
            assert(old == lockData)
            notifyLockReleased(registryToken_)
        }
    }
}

internal inline fun <R> locked(lock: Lock, block: () -> R): R {
    lock.lock()
    try {
        return block()
    } finally {
        lock.unlock()
    }
}

@GCUnsafeCall("Kotlin_LockRegistry_nextToken")
private external fun nextLockRegistryToken(): Long

@GCUnsafeCall("Kotlin_LockRegistry_notifyBeforeLock")
private external fun notifyBeforeLock(lockToken: Long)

@GCUnsafeCall("Kotlin_LockRegistry_notifyLockAcquired")
private external fun notifyLockAcquired(lockToken: Long)

@GCUnsafeCall("Kotlin_LockRegistry_notifyLockReleased")
private external fun notifyLockReleased(lockToken: Long)

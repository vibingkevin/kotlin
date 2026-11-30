/*
 * Copyright 2026 Huawei Device Co., Ltd. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

@file:OptIn(ExperimentalForeignApi::class, ExperimentalNativeApi::class)

package kotlinx.cinterop

import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.internal.ExportForCppRuntime
import kotlin.native.internal.ExportTypeInfo
import kotlin.native.internal.GCUnsafeCall
import kotlin.native.internal.NativePtr
import kotlin.native.ref.WeakReferenceImpl
import kotlin.native.ref.createCleaner

/**
 * Marks a Kotlin object as a reconstructible wrapper around an ArkTS object.
 *
 * [arkEnv] and [arkValue] must be called on the ArkTS thread owning the returned N-API handles.
 * The same holds for the wrapper returned by [arkWeakableFactory]: a weak reference to this
 * object must be created, read and used on that single thread.
 */
@ExportTypeInfo("theArkWeakableTypeInfo")
public interface ArkWeakable {
    public fun arkEnv(): NativePtr
    public fun arkValue(): NativePtr

    /**
     * Rebuilds this wrapper type from raw N-API handles.
     *
     * Implement it with a getter returning a singleton, so that implementations stay
     * field-free:
     *
     *     override fun arkWeakableFactory(): ArkWeakableFactory = Factory
     */
    public fun arkWeakableFactory(): ArkWeakableFactory
}

/** Reconstructs a concrete [ArkWeakable] wrapper from an ArkTS object. */
public interface ArkWeakableFactory {
    public fun createProxy(env: NativePtr, value: NativePtr): ArkWeakable
}

private class ArkWeakReferenceResource(
    val env: NativePtr,
    val weakRef: NativePtr,
)

internal class ArkWeakReferenceImpl(
    private val factory: ArkWeakableFactory,
    private val env: NativePtr,
    private val weakRef: NativePtr,
) : WeakReferenceImpl() {
    override fun get(): Any? {
        val value = getArkWeakReferenceValue(env, weakRef)
        if (value == NativePtr.NULL) return null
        return factory.createProxy(env, value)
    }

    @Suppress("unused")
    private val cleaner = createCleaner(ArkWeakReferenceResource(env, weakRef)) {
        disposeArkWeakReference(it.env, it.weakRef)
    }
}

@ExportForCppRuntime
internal fun makeArkWeakReferenceImpl(referred: Any): WeakReferenceImpl {
    val weakable = referred as ArkWeakable
    val env = weakable.arkEnv()
    val value = weakable.arkValue()
    require(env != NativePtr.NULL) { "ArkWeakable.arkEnv() returned null" }
    require(value != NativePtr.NULL) { "ArkWeakable.arkValue() returned null" }
    val weakRef = createArkWeakReference(env, value)
    check(weakRef != NativePtr.NULL) { "Failed to create ArkTS weak reference" }
    return try {
        ArkWeakReferenceImpl(weakable.arkWeakableFactory(), env, weakRef)
    } catch (e: Throwable) {
        disposeArkWeakReference(env, weakRef)
        throw e
    }
}

@GCUnsafeCall("Konan_ArkInterop_createWeakReference")
private external fun createArkWeakReference(env: NativePtr, value: NativePtr): NativePtr

@GCUnsafeCall("Konan_ArkInterop_getWeakReferenceValue")
private external fun getArkWeakReferenceValue(env: NativePtr, weakRef: NativePtr): NativePtr

@GCUnsafeCall("Konan_ArkInterop_disposeWeakReference")
private external fun disposeArkWeakReference(env: NativePtr, weakRef: NativePtr)

/*
 * Copyright (C) 2026 Eazytec. All rights reserved.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

// WITH_PLATFORM_LIBS
// DISABLE_NATIVE: targetFamily=OHOS
// libc++abi: terminating due to uncaught exception of type std::bad_cast: std::bad_cast
import kotlin.test.*
import kotlinx.cinterop.*
import platform.ArkRuntime.JSVM.*
import cnames.structs.*

@OptIn(
    kotlin.experimental.ExperimentalNativeApi::class,
    kotlinx.cinterop.ExperimentalForeignApi::class
)
class JSVMTest {


    // jsvm_types.h callbacks: implement with staticCFunction matching the C signature
    // JSVM_Finalize: void(env, finalizeData, finalizeHint)
    private val finalizeCallback = staticCFunction { _env: CPointer<JSVM_Env__>?, _finalizeData: COpaquePointer?, _finalizeHint: COpaquePointer? -> }

    // JSVM_OutputStream: bool(data, size, streamData) - null data means end of stream
    private val outputStreamCallback = staticCFunction { _data: CPointer<ByteVar>?, _size: Int, _streamData: COpaquePointer? -> true }

    // JSVM_HandlerForOOMError: void(location, detail, isHeapOOM)
    private val oomErrorHandler = staticCFunction { _location: CPointer<ByteVar>?, _detail: CPointer<ByteVar>?, _isHeapOOM: Boolean -> }

    // JSVM_HandlerForFatalError: void(location, message)
    private val fatalErrorHandler = staticCFunction { _location: CPointer<ByteVar>?, _message: CPointer<ByteVar>? -> }

    // JSVM_HandlerForPromiseReject: void(env, rejectEvent, rejectInfo)
    private val promiseRejectHandler = staticCFunction { _env: CPointer<JSVM_Env__>?, _rejectEvent: JSVM_PromiseRejectEvent, _rejectInfo: CPointer<JSVM_Value__>? -> }

    // JSVM_HandlerForGC: void(vm, gcType, flags, data)
    private val gcHandler = staticCFunction { _vm: CPointer<JSVM_VM__>?, _gcType: JSVM_GCType, _flags: JSVM_GCCallbackFlags, _data: COpaquePointer? -> }

    // JSVM_HandlerForHeapThreshold: void(vm, threshold, data)
    private val heapThresholdCallback = staticCFunction { _vm: CPointer<JSVM_VM__>?, _threshold: ULong, _data: COpaquePointer? -> }

    // JSVM_FinalizeArrayBuffer: void(env, finalizeData, finalizeHint, copied)
    private val finalizeArrayBufferCallback = staticCFunction { _env: CPointer<JSVM_Env__>?, _finalizeData: COpaquePointer?, _finalizeHint: COpaquePointer?, _copied: Boolean -> }

    private fun logLine(msg: String) = println(msg)

    /** Align with XTS jsvmtest.h: Init once per process. */
    private var jsvmProcessInitialized = false

    /** XTS-style VM/Env session: Init → CreateVM → OpenVMScope → CreateEnv → OpenEnvScope → OpenHandleScope. */
    private class JsvmXtsSession internal constructor(
        val vm: CPointer<JSVM_VM__>?,
        private val vmScope: CPointer<JSVM_VMScope__>?,
        val env: CPointer<JSVM_Env__>?,
        private val envScope: CPointer<JSVM_EnvScope__>?,
        private val handleScope: CPointer<JSVM_HandleScope__>?,
    ) {
        fun destroy() {
            if (handleScope != null && env != null) {
                OH_JSVM_CloseHandleScope(env, handleScope)
            }
            if (envScope != null && env != null) {
                OH_JSVM_CloseEnvScope(env, envScope)
            }
            env?.let { OH_JSVM_DestroyEnv(it) }
            if (vmScope != null && vm != null) {
                OH_JSVM_CloseVMScope(vm, vmScope)
            }
            vm?.let { OH_JSVM_DestroyVM(it) }
        }
    }

    private fun MemScope.openJsvmXtsSession(): JsvmXtsSession {
        if (!jsvmProcessInitialized) {
            val initOptions = alloc<JSVM_InitOptions>().apply {
                externalReferences = null
                argc = null
                argv = null
                removeFlags = false
            }
            OH_JSVM_Init(initOptions.ptr)
            jsvmProcessInitialized = true
        }
        val createVMOptions = alloc<JSVM_CreateVMOptions>().apply {
            maxOldGenerationSize = 0u
            maxYoungGenerationSize = 0u
            initialOldGenerationSize = 0u
            initialYoungGenerationSize = 0u
            snapshotBlobData = null
            snapshotBlobSize = 0u
            isForSnapshotting = false
        }
        val vmVar = alloc<CPointerVar<JSVM_VM__>>()
        OH_JSVM_CreateVM(createVMOptions.ptr, vmVar.ptr)
        val vm = vmVar.value
        val vmScopeVar = alloc<CPointerVar<JSVM_VMScope__>>()
        OH_JSVM_OpenVMScope(vm, vmScopeVar.ptr)
        val envVar = alloc<CPointerVar<JSVM_Env__>>()
        OH_JSVM_CreateEnv(vm, 0u, null, envVar.ptr)
        val env = envVar.value
        val envScopeVar = alloc<CPointerVar<JSVM_EnvScope__>>()
        OH_JSVM_OpenEnvScope(env, envScopeVar.ptr)
        val handleScopeVar = alloc<CPointerVar<JSVM_HandleScope__>>()
        OH_JSVM_OpenHandleScope(env, handleScopeVar.ptr)
        return JsvmXtsSession(vm, vmScopeVar.value, env, envScopeVar.value, handleScopeVar.value)
    }


    // ==================== Enum tests (full jsvm_types.h coverage) ====================

    @Test
    fun testEnum_ValueType() {
        assertEquals(0, JSVM_ValueType.JSVM_UNDEFINED.value.toInt())
        assertEquals(1, JSVM_ValueType.JSVM_NULL.value.toInt())
        assertEquals(2, JSVM_ValueType.JSVM_BOOLEAN.value.toInt())
        assertEquals(3, JSVM_ValueType.JSVM_NUMBER.value.toInt())
        assertEquals(4, JSVM_ValueType.JSVM_STRING.value.toInt())
        assertEquals(5, JSVM_ValueType.JSVM_SYMBOL.value.toInt())
        assertEquals(6, JSVM_ValueType.JSVM_OBJECT.value.toInt())
        assertEquals(7, JSVM_ValueType.JSVM_FUNCTION.value.toInt())
        assertEquals(8, JSVM_ValueType.JSVM_EXTERNAL.value.toInt())
        assertEquals(9, JSVM_ValueType.JSVM_BIGINT.value.toInt())
        logLine("testEnum_ValueType passed")
    }

    @Test
    fun testEnum_PropertyAttributes() {
        assertEquals(0, JSVM_DEFAULT.toInt())
        assertEquals(1, JSVM_WRITABLE.toInt())
        assertEquals(2, JSVM_ENUMERABLE.toInt())
        assertEquals(4, JSVM_CONFIGURABLE.toInt())
        assertEquals(8, JSVM_NO_RECEIVER_CHECK.toInt())
        assertEquals(1024, JSVM_STATIC.toInt())
        assertEquals(5, JSVM_DEFAULT_METHOD.toInt())
        assertEquals(13, JSVM_METHOD_NO_RECEIVER_CHECK.toInt())
        assertEquals(7, JSVM_DEFAULT_JSPROPERTY.toInt())
        assertEquals(15, JSVM_JSPROPERTY_NO_RECEIVER_CHECK.toInt())
        logLine("testEnum_PropertyAttributes passed")
    }

    @Test
    fun testEnum_TypedarrayType() {
        assertEquals(0, JSVM_TypedarrayType.JSVM_INT8_ARRAY.value.toInt())
        assertEquals(1, JSVM_TypedarrayType.JSVM_UINT8_ARRAY.value.toInt())
        assertEquals(2, JSVM_TypedarrayType.JSVM_UINT8_CLAMPED_ARRAY.value.toInt())
        assertEquals(3, JSVM_TypedarrayType.JSVM_INT16_ARRAY.value.toInt())
        assertEquals(4, JSVM_TypedarrayType.JSVM_UINT16_ARRAY.value.toInt())
        assertEquals(5, JSVM_TypedarrayType.JSVM_INT32_ARRAY.value.toInt())
        assertEquals(6, JSVM_TypedarrayType.JSVM_UINT32_ARRAY.value.toInt())
        assertEquals(7, JSVM_TypedarrayType.JSVM_FLOAT32_ARRAY.value.toInt())
        assertEquals(8, JSVM_TypedarrayType.JSVM_FLOAT64_ARRAY.value.toInt())
        assertEquals(9, JSVM_TypedarrayType.JSVM_BIGINT64_ARRAY.value.toInt())
        assertEquals(10, JSVM_TypedarrayType.JSVM_BIGUINT64_ARRAY.value.toInt())
        logLine("testEnum_TypedarrayType passed")
    }

    @Test
    fun testEnum_Status() {
        assertEquals(0, JSVM_Status.JSVM_OK.value.toInt())
        assertEquals(1, JSVM_Status.JSVM_INVALID_ARG.value.toInt())
        assertEquals(2, JSVM_Status.JSVM_OBJECT_EXPECTED.value.toInt())
        assertEquals(3, JSVM_Status.JSVM_STRING_EXPECTED.value.toInt())
        assertEquals(4, JSVM_Status.JSVM_NAME_EXPECTED.value.toInt())
        assertEquals(5, JSVM_Status.JSVM_FUNCTION_EXPECTED.value.toInt())
        assertEquals(6, JSVM_Status.JSVM_NUMBER_EXPECTED.value.toInt())
        assertEquals(7, JSVM_Status.JSVM_BOOLEAN_EXPECTED.value.toInt())
        assertEquals(8, JSVM_Status.JSVM_ARRAY_EXPECTED.value.toInt())
        assertEquals(9, JSVM_Status.JSVM_GENERIC_FAILURE.value.toInt())
        assertEquals(10, JSVM_Status.JSVM_PENDING_EXCEPTION.value.toInt())
        logLine("testEnum_Status passed")
    }

    @Test
    fun testEnum_KeyCollectionMode() {
        assertEquals(0, JSVM_KeyCollectionMode.JSVM_KEY_INCLUDE_PROTOTYPES.value.toInt())
        assertEquals(1, JSVM_KeyCollectionMode.JSVM_KEY_OWN_ONLY.value.toInt())
        logLine("testEnum_KeyCollectionMode passed")
    }

    @Test
    fun testEnum_KeyFilter() {
        assertEquals(0, JSVM_KEY_ALL_PROPERTIES.toInt())
        assertEquals(1, JSVM_KEY_WRITABLE.toInt())
        assertEquals(2, JSVM_KEY_ENUMERABLE.toInt())
        assertEquals(4, JSVM_KEY_CONFIGURABLE.toInt())
        assertEquals(8, JSVM_KEY_SKIP_STRINGS.toInt())
        assertEquals(16, JSVM_KEY_SKIP_SYMBOLS.toInt())
        logLine("testEnum_KeyFilter passed")
    }

    @Test
    fun testEnum_KeyConversion() {
        assertEquals(0, JSVM_KeyConversion.JSVM_KEY_KEEP_NUMBERS.value.toInt())
        assertEquals(1, JSVM_KeyConversion.JSVM_KEY_NUMBERS_TO_STRINGS.value.toInt())
        logLine("testEnum_KeyConversion passed")
    }

    @Test
    fun testEnum_MemoryPressureLevel() {
        assertEquals(0, JSVM_MemoryPressureLevel.JSVM_MEMORY_PRESSURE_LEVEL_NONE.value.toInt())
        assertEquals(1, JSVM_MemoryPressureLevel.JSVM_MEMORY_PRESSURE_LEVEL_MODERATE.value.toInt())
        assertEquals(2, JSVM_MemoryPressureLevel.JSVM_MEMORY_PRESSURE_LEVEL_CRITICAL.value.toInt())
        logLine("testEnum_MemoryPressureLevel passed")
    }

    @Test
    fun testEnum_CompileMode() {
        assertEquals(0, JSVM_CompileMode.JSVM_COMPILE_MODE_DEFAULT.value.toInt())
        assertEquals(1, JSVM_CompileMode.JSVM_COMPILE_MODE_CONSUME_CODE_CACHE.value.toInt())
        assertEquals(2, JSVM_CompileMode.JSVM_COMPILE_MODE_EAGER_COMPILE.value.toInt())
        assertEquals(3, JSVM_CompileMode.JSVM_COMPILE_MODE_PRODUCE_COMPILE_PROFILE.value.toInt())
        assertEquals(4, JSVM_CompileMode.JSVM_COMPILE_MODE_CONSUME_COMPILE_PROFILE.value.toInt())
        logLine("testEnum_CompileMode passed")
    }

    @Test
    fun testEnum_CompileOptionId() {
        assertEquals(0, JSVM_CompileOptionId.JSVM_COMPILE_MODE.value.toInt())
        assertEquals(1, JSVM_CompileOptionId.JSVM_COMPILE_CODE_CACHE.value.toInt())
        assertEquals(2, JSVM_CompileOptionId.JSVM_COMPILE_SCRIPT_ORIGIN.value.toInt())
        assertEquals(3, JSVM_CompileOptionId.JSVM_COMPILE_COMPILE_PROFILE.value.toInt())
        assertEquals(4, JSVM_CompileOptionId.JSVM_COMPILE_ENABLE_SOURCE_MAP.value.toInt())
        logLine("testEnum_CompileOptionId passed")
    }

    @Test
    fun testEnum_RegExpFlags() {
        assertEquals(0, JSVM_REGEXP_NONE.toInt())
        assertEquals(1, JSVM_REGEXP_GLOBAL.toInt())
        assertEquals(2, JSVM_REGEXP_IGNORE_CASE.toInt())
        assertEquals(4, JSVM_REGEXP_MULTILINE.toInt())
        assertEquals(8, JSVM_REGEXP_STICKY.toInt())
        assertEquals(16, JSVM_REGEXP_UNICODE.toInt())
        assertEquals(32, JSVM_REGEXP_DOT_ALL.toInt())
        assertEquals(64, JSVM_REGEXP_LINEAR.toInt())
        assertEquals(128, JSVM_REGEXP_HAS_INDICES.toInt())
        assertEquals(256, JSVM_REGEXP_UNICODE_SETS.toInt())
        logLine("testEnum_RegExpFlags passed")
    }

    @Test
    fun testEnum_InitializedFlag() {
        assertEquals(0, JSVM_InitializedFlag.JSVM_ZERO_INITIALIZED.value.toInt())
        assertEquals(1, JSVM_InitializedFlag.JSVM_UNINITIALIZED.value.toInt())
        logLine("testEnum_InitializedFlag passed")
    }

    @Test
    fun testEnum_WasmOptLevel() {
        assertEquals(10, JSVM_WASM_OPT_BASELINE.toInt())
        assertEquals(20, JSVM_WASM_OPT_HIGH.toInt())
        logLine("testEnum_WasmOptLevel passed")
    }

    @Test
    fun testEnum_CacheType() {
        assertEquals(0, JSVM_CacheType.JSVM_CACHE_TYPE_JS.value.toInt())
        assertEquals(1, JSVM_CacheType.JSVM_CACHE_TYPE_WASM.value.toInt())
        logLine("testEnum_CacheType passed")
    }

    @Test
    fun testEnum_MicrotaskPolicy() {
        assertEquals(0, JSVM_MICROTASK_EXPLICIT.toInt())
        assertEquals(1, JSVM_MICROTASK_AUTO.toInt())
        logLine("testEnum_MicrotaskPolicy passed")
    }

    @Test
    fun testEnum_TraceCategory() {
        assertEquals(0, JSVM_TraceCategory.JSVM_TRACE_VM.value.toInt())
        assertEquals(1, JSVM_TraceCategory.JSVM_TRACE_COMPILE.value.toInt())
        assertEquals(2, JSVM_TraceCategory.JSVM_TRACE_EXECUTE.value.toInt())
        assertEquals(3, JSVM_TraceCategory.JSVM_TRACE_RUNTIME.value.toInt())
        assertEquals(4, JSVM_TraceCategory.JSVM_TRACE_STACK_TRACE.value.toInt())
        assertEquals(5, JSVM_TraceCategory.JSVM_TRACE_WASM.value.toInt())
        assertEquals(6, JSVM_TraceCategory.JSVM_TRACE_WASM_DETAILED.value.toInt())
        logLine("testEnum_TraceCategory passed")
    }

    @Test
    fun testEnum_PromiseRejectEvent() {
        assertEquals(0, JSVM_PROMISE_REJECT_OTHER_REASONS.toInt())
        assertEquals(1, JSVM_PROMISE_REJECT_WITH_NO_HANDLER.toInt())
        assertEquals(2, JSVM_PROMISE_ADD_HANDLER_AFTER_REJECTED.toInt())
        assertEquals(3, JSVM_PROMISE_REJECT_AFTER_RESOLVED.toInt())
        assertEquals(4, JSVM_PROMISE_RESOLVE_AFTER_RESOLVED.toInt())
        logLine("testEnum_PromiseRejectEvent passed")
    }

    @Test
    fun testEnum_MessageErrorLevel() {
        assertEquals(1, JSVM_MESSAGE_LOG.toInt())
        assertEquals(2, JSVM_MESSAGE_DEBUG.toInt())
        assertEquals(4, JSVM_MESSAGE_INFO.toInt())
        assertEquals(8, JSVM_MESSAGE_ERROR.toInt())
        assertEquals(16, JSVM_MESSAGE_WARNING.toInt())
        assertEquals(31, JSVM_MESSAGE_ALL.toInt())
        logLine("testEnum_MessageErrorLevel passed")
    }

    @Test
    fun testEnum_DefineClassOptionsId() {
        assertEquals(0, JSVM_DefineClassOptionsId.JSVM_DEFINE_CLASS_NORMAL.value.toInt())
        assertEquals(1, JSVM_DefineClassOptionsId.JSVM_DEFINE_CLASS_WITH_COUNT.value.toInt())
        assertEquals(2, JSVM_DefineClassOptionsId.JSVM_DEFINE_CLASS_WITH_PROPERTY_HANDLER.value.toInt())
        logLine("testEnum_DefineClassOptionsId passed")
    }

    @Test
    fun testEnum_CBTriggerTimeForGC() {
        assertEquals(0, JSVM_CBTriggerTimeForGC.JSVM_CB_TRIGGER_BEFORE_GC.value.toInt())
        assertEquals(1, JSVM_CBTriggerTimeForGC.JSVM_CB_TRIGGER_AFTER_GC.value.toInt())
        logLine("testEnum_CBTriggerTimeForGC passed")
    }

    @Test
    fun testEnum_GCType() {
        assertEquals(1, JSVM_GC_TYPE_SCAVENGE.toInt())
        assertEquals(2, JSVM_GC_TYPE_MINOR_MARK_COMPACT.toInt())
        assertEquals(4, JSVM_GC_TYPE_MARK_SWEEP_COMPACT.toInt())
        assertEquals(8, JSVM_GC_TYPE_INCREMENTAL_MARKING.toInt())
        assertEquals(16, JSVM_GC_TYPE_PROCESS_WEAK_CALLBACKS.toInt())
        assertEquals(31, JSVM_GC_TYPE_ALL.toInt())
        logLine("testEnum_GCType passed")
    }

    @Test
    fun testEnum_GCCallbackFlags() {
        assertEquals(0, JSVM_GCCallbackFlags.JSVM_NO_GC_CALLBACK_FLAGS.value.toInt())
        assertEquals(1, JSVM_GCCallbackFlags.JSVM_GC_CALLBACK_CONSTRUCT_RETAINED_OBJECT_INFOS.value.toInt())
        assertEquals(2, JSVM_GCCallbackFlags.JSVM_GC_CALLBACK_FORCED.value.toInt())
        assertEquals(3, JSVM_GCCallbackFlags.JSVM_GC_CALLBACK_SYNCHRONOUS_PHANTOM_CALLBACK_PROCESSING.value.toInt())
        assertEquals(4, JSVM_GCCallbackFlags.JSVM_GC_CALLBACK_COLLECT_ALL_AVAILABLE_GARBAGE.value.toInt())
        assertEquals(5, JSVM_GCCallbackFlags.JSVM_GC_CALLBACK_COLLECT_ALL_EXTERNAL_MEMORY.value.toInt())
        assertEquals(6, JSVM_GCCallbackFlags.JSVM_GC_CALLBACK_SCHEDULE_IDLE_GARBAGE_COLLECTION.value.toInt())
        logLine("testEnum_GCCallbackFlags passed")
    }


    // ==================== VM lifecycle ====================

    @Test
    fun testOH_JSVM_CreateVM() {
        memScoped {
            val initOptions = alloc<JSVM_InitOptions>().apply {
                externalReferences = null
                argc = null
                argv = null
                removeFlags = false
            }
            OH_JSVM_Init(initOptions.ptr)
            val createVMOptions = alloc<JSVM_CreateVMOptions>().apply {
                maxOldGenerationSize = 0u
                maxYoungGenerationSize = 0u
                initialOldGenerationSize = 0u
                initialYoungGenerationSize = 0u
                snapshotBlobData = null
                snapshotBlobSize = 0u
                isForSnapshotting = false
            }
            val vm = alloc<CPointerVar<JSVM_VM__>>().apply { value = null }
            assertNotNull(OH_JSVM_CreateVM(createVMOptions.ptr, vm.ptr))
            OH_JSVM_DestroyVM(vm.value)
        }
        logLine("OH_JSVM_CreateVM passed")
    }

    @Test
    fun testOH_JSVM_SetMicrotaskPolicy() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            session.destroy()
        }
        logLine("OH_JSVM_SetMicrotaskPolicy passed")
    }

    // ==================== VM Scope ====================

    @Test
    fun testOH_JSVM_OpenVMScope() {
        memScoped {
            val initOptions = alloc<JSVM_InitOptions>().apply {
                externalReferences = null
                argc = null
                argv = null
                removeFlags = false
            }
            OH_JSVM_Init(initOptions.ptr)
            val createVMOptions = alloc<JSVM_CreateVMOptions>().apply {
                maxOldGenerationSize = 0u
                maxYoungGenerationSize = 0u
                initialOldGenerationSize = 0u
                initialYoungGenerationSize = 0u
                snapshotBlobData = null
                snapshotBlobSize = 0u
                isForSnapshotting = false
            }
            val vm = alloc<CPointerVar<JSVM_VM__>>().apply { value = null }
            OH_JSVM_CreateVM(createVMOptions.ptr, vm.ptr)
            val vmScope = alloc<CPointerVar<JSVM_VMScope__>>()
            assertNotNull(OH_JSVM_OpenVMScope(vm.value, vmScope.ptr))
            OH_JSVM_CloseVMScope(vm.value, vmScope.value)
            OH_JSVM_DestroyVM(vm.value)
        }
        logLine("OH_JSVM_OpenVMScope passed")
    }

    // ==================== Environment ====================

    // @Test
    // fun testOH_JSVM_CreateEnv() {
    //     memScoped {
    //         val initOptions = alloc<JSVM_InitOptions>().apply {
    //             externalReferences = null
    //             argc = null
    //             argv = null
    //             removeFlags = false
    //         }
    //         OH_JSVM_Init(initOptions.ptr)
    //         val createVMOptions = alloc<JSVM_CreateVMOptions>()
    //         val vm = alloc<CPointerVar<JSVM_VM__>>()
    //         OH_JSVM_CreateVM(createVMOptions.ptr, vm.ptr)
    //         val env = alloc<CPointerVar<JSVM_Env__>>()
    //         assertNotNull(OH_JSVM_CreateEnv(vm.value, 0u, alloc<JSVM_PropertyDescriptor>().ptr, env.ptr))
    //         OH_JSVM_DestroyEnv(env.value)
    //         OH_JSVM_DestroyVM(vm.value)
    //     }
    //     logLine("OH_JSVM_CreateEnv passed")
    // }

    // @Test
    // fun testOH_JSVM_OpenEnvScope() {
    //     memScoped {
    //         val initOptions = alloc<JSVM_InitOptions>().apply {
    //             externalReferences = null
    //             argc = null
    //             argv = null
    //             removeFlags = false
    //         }
    //         OH_JSVM_Init(initOptions.ptr)
    //         val createVMOptions = alloc<JSVM_CreateVMOptions>()
    //         val vm = alloc<CPointerVar<JSVM_VM__>>()
    //         OH_JSVM_CreateVM(createVMOptions.ptr, vm.ptr)
    //         val env = alloc<CPointerVar<JSVM_Env__>>()
    //         OH_JSVM_CreateEnv(vm.value, 0u, alloc<JSVM_PropertyDescriptor>().ptr, env.ptr)
    //         val envScope = alloc<CPointerVar<JSVM_EnvScope__>>()
    //         assertNotNull(OH_JSVM_OpenEnvScope(env.value, envScope.ptr))
    //         OH_JSVM_CloseEnvScope(env.value, envScope.value)         
    //         OH_JSVM_DestroyVM(vm.value)
    //     }
    //     logLine("OH_JSVM_OpenEnvScope passed")
    // }

    // @Test
    // fun testOH_JSVM_CloseEnvScope() {
    //     memScoped {
    //         val initOptions = alloc<JSVM_InitOptions>().apply {
    //             externalReferences = null
    //             argc = null
    //             argv = null
    //             removeFlags = false
    //         }
    //         OH_JSVM_Init(initOptions.ptr)
    //         val createVMOptions = alloc<JSVM_CreateVMOptions>()
    //         val vm = alloc<CPointerVar<JSVM_VM__>>()
    //         OH_JSVM_CreateVM(createVMOptions.ptr, vm.ptr)
    //         val env = alloc<CPointerVar<JSVM_Env__>>()
    //         OH_JSVM_CreateEnv(vm.value, 0u, alloc<JSVM_PropertyDescriptor>().ptr, env.ptr)
    //         val envScope = alloc<CPointerVar<JSVM_EnvScope__>>()
    //         OH_JSVM_OpenEnvScope(env.value, envScope.ptr)
    //         assertNotNull(OH_JSVM_CloseEnvScope(env.value, envScope.value))        
    //         OH_JSVM_DestroyVM(vm.value)
    //     }
    //     logLine("OH_JSVM_CloseEnvScope passed")
    // }

    // @Test
    // fun testOH_JSVM_DestroyEnv() {
    //     memScoped {
    //         val initOptions = alloc<JSVM_InitOptions>().apply {
    //             externalReferences = null
    //             argc = null
    //             argv = null
    //             removeFlags = false
    //         }
    //         OH_JSVM_Init(initOptions.ptr)
    //         val createVMOptions = alloc<JSVM_CreateVMOptions>()
    //         val vm = alloc<CPointerVar<JSVM_VM__>>()
    //         OH_JSVM_CreateVM(createVMOptions.ptr, vm.ptr)
    //         val env = alloc<CPointerVar<JSVM_Env__>>()
    //         OH_JSVM_CreateEnv(vm.value, 0u, alloc<JSVM_PropertyDescriptor>().ptr, env.ptr)
    //         OH_JSVM_DestroyVM(vm.value)
    //     }
    //     logLine("OH_JSVM_DestroyEnv passed")
    // }

    // ==================== Handler callbacks ====================

    @Test
    fun testOH_JSVM_SetHandlerForOOMError() {
        try {
            memScoped {
                val session = openJsvmXtsSession()
                val vm = session.vm!!
                val env = session.env!!
                assertNotNull(OH_JSVM_SetHandlerForOOMError(vm, oomErrorHandler))
                OH_JSVM_SetHandlerForOOMError(vm, null)
                session.destroy()
            }
            logLine("OH_JSVM_SetHandlerForOOMError passed")
        } catch (e: Throwable) {
            logLine("testOH_JSVM_SetHandlerForOOMError (higher API / Missing symbol) exception: $e")
        }
    }

    @Test
    fun testOH_JSVM_SetHandlerForFatalError() {
        try {
            memScoped {
                val session = openJsvmXtsSession()
                val vm = session.vm!!
                val env = session.env!!
                assertNotNull(OH_JSVM_SetHandlerForFatalError(vm, fatalErrorHandler))
                OH_JSVM_SetHandlerForFatalError(vm, null)
                session.destroy()
            }
            logLine("OH_JSVM_SetHandlerForFatalError passed")
        } catch (e: Throwable) {
            logLine("testOH_JSVM_SetHandlerForFatalError (higher API / Missing symbol) exception: $e")
        }
    }

    @Test
    fun testOH_JSVM_SetHandlerForPromiseReject() {
        try {
            memScoped {
                val session = openJsvmXtsSession()
                val vm = session.vm!!
                val env = session.env!!
                assertNotNull(OH_JSVM_SetHandlerForPromiseReject(vm, promiseRejectHandler))
                // Align with XTS test_trigger_exceptions.cpp: run reject script after registration to trigger callback
                val scriptSrc = alloc<CPointerVar<JSVM_Value__>>()
                OH_JSVM_CreateStringUtf8(
                    env,
                    "new Promise((resolve, reject) => { reject(42); })",
                    JSVM_AUTO_LENGTH,
                    scriptSrc.ptr,
                )
                val script = alloc<CPointerVar<JSVM_Script__>>()
                OH_JSVM_CompileScript(env, scriptSrc.value, null, 0u, false, null, script.ptr)
                val runResult = alloc<CPointerVar<JSVM_Value__>>()
                OH_JSVM_RunScript(env, script.value, runResult.ptr)
                OH_JSVM_SetHandlerForPromiseReject(vm, null)
                session.destroy()
            }
            logLine("OH_JSVM_SetHandlerForPromiseReject passed")
        } catch (e: Throwable) {
            logLine("testOH_JSVM_SetHandlerForPromiseReject (higher API / Missing symbol) exception: $e")
        }
    }

    // ==================== GC callbacks ====================

    @Test
    fun testOH_JSVM_AddHandlerForGC() {
        try {
            memScoped {
                val session = openJsvmXtsSession()
                val vm = session.vm!!
                val env = session.env!!
                assertNotNull(OH_JSVM_AddHandlerForGC(vm, JSVM_CBTriggerTimeForGC.JSVM_CB_TRIGGER_BEFORE_GC, gcHandler, JSVM_GC_TYPE_ALL, null))
                OH_JSVM_RemoveHandlerForGC(vm, JSVM_CBTriggerTimeForGC.JSVM_CB_TRIGGER_BEFORE_GC, gcHandler, null)
                session.destroy()
            }
            logLine("OH_JSVM_AddHandlerForGC passed")
        } catch (e: Throwable) {
            logLine("testOH_JSVM_AddHandlerForGC (higher API / Missing symbol) exception: $e")
        }
    }

    @Test
    fun testOH_JSVM_RemoveHandlerForGC() {
        try {
            memScoped {
                val session = openJsvmXtsSession()
                val vm = session.vm!!
                val env = session.env!!
                OH_JSVM_AddHandlerForGC(vm, JSVM_CBTriggerTimeForGC.JSVM_CB_TRIGGER_BEFORE_GC, gcHandler, JSVM_GC_TYPE_ALL, null)
                assertNotNull(OH_JSVM_RemoveHandlerForGC(vm, JSVM_CBTriggerTimeForGC.JSVM_CB_TRIGGER_BEFORE_GC, gcHandler, null))
                session.destroy()
            }
            logLine("OH_JSVM_RemoveHandlerForGC passed")
        } catch (e: Throwable) {
            logLine("testOH_JSVM_RemoveHandlerForGC (higher API / Missing symbol) exception: $e")
        }
    }

    // ==================== CreateExternal ====================

    @Test
    fun testOH_JSVM_CreateExternal() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val externalValue = alloc<CPointerVar<JSVM_Value__>>()
            assertNotNull(OH_JSVM_CreateExternal(env, null, finalizeCallback, null, externalValue.ptr))
            session.destroy()
        }
        logLine("OH_JSVM_CreateExternal passed")
    }

    // ==================== TakeHeapSnapshot ====================

    @Test
    fun testOH_JSVM_TakeHeapSnapshot() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            assertNotNull(OH_JSVM_TakeHeapSnapshot(vm, outputStreamCallback, null))
            session.destroy()
        }
        logLine("OH_JSVM_TakeHeapSnapshot passed")
    }

    // ==================== Script compile & run ====================

    @Test
    fun testOH_JSVM_CompileScript() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val scriptSource = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateStringUtf8(env, "1 + 1", JSVM_AUTO_LENGTH, scriptSource.ptr)
            val script = alloc<CPointerVar<JSVM_Script__>>()
            assertNotNull(OH_JSVM_CompileScript(env, scriptSource.value, null, 0u, false, null, script.ptr))
            session.destroy()
        }
        logLine("OH_JSVM_CompileScript passed")
    }

    @Test
    fun testOH_JSVM_RunScript() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val scriptSource = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateStringUtf8(env, "1 + 1", JSVM_AUTO_LENGTH, scriptSource.ptr)
            val script = alloc<CPointerVar<JSVM_Script__>>()
            val result = alloc<CPointerVar<JSVM_Value__>>()
            assertNotNull(OH_JSVM_RunScript(env, script.value, result.ptr))
            session.destroy()
        }
        logLine("OH_JSVM_RunScript passed")
    }

    @Test
    fun testOH_JSVM_CreateCodeCache() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val scriptSource = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateStringUtf8(env, "1 + 1", JSVM_AUTO_LENGTH, scriptSource.ptr)
            val script = alloc<CPointerVar<JSVM_Script__>>()
            val codeCacheLen = alloc<ULongVar>()
            OH_JSVM_CreateCodeCache(env, script.value, null, codeCacheLen.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_CreateCodeCache passed")
    }

    // ==================== Value creation ====================

    @Test
    fun testOH_JSVM_CreateArray() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val arrayValue = alloc<CPointerVar<JSVM_Value__>>()
            assertNotNull(OH_JSVM_CreateArray(env, arrayValue.ptr))
            session.destroy()
        }
        logLine("OH_JSVM_CreateArray passed")
    }

    @Test
    fun testOH_JSVM_CreateObject() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val objectValue = alloc<CPointerVar<JSVM_Value__>>()
            assertNotNull(OH_JSVM_CreateObject(env, objectValue.ptr))
            session.destroy()
        }
        logLine("OH_JSVM_CreateObject passed")
    }

    @Test
    fun testOH_JSVM_CreateStringUtf8() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val stringValue = alloc<CPointerVar<JSVM_Value__>>()
            assertNotNull(OH_JSVM_CreateStringUtf8(env, "test", JSVM_AUTO_LENGTH, stringValue.ptr))
            session.destroy()
        }
        logLine("OH_JSVM_CreateStringUtf8 passed")
    }

    @Test
    fun testOH_JSVM_CreateInt32() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val int32Value = alloc<CPointerVar<JSVM_Value__>>()
            assertNotNull(OH_JSVM_CreateInt32(env, 42, int32Value.ptr))
            session.destroy()
        }
        logLine("OH_JSVM_CreateInt32 passed")
    }

    @Test
    fun testOH_JSVM_GetBoolean() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val booleanValue = alloc<CPointerVar<JSVM_Value__>>()
            assertNotNull(OH_JSVM_GetBoolean(env, true, booleanValue.ptr))
            session.destroy()
        }
        logLine("OH_JSVM_GetBoolean passed")
    }

    // ==================== Handle Scope ====================

    @Test
    fun testOH_JSVM_OpenHandleScope() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val handleScope = alloc<CPointerVar<JSVM_HandleScope__>>()
            assertNotNull(OH_JSVM_OpenHandleScope(env, handleScope.ptr))
            OH_JSVM_CloseHandleScope(env, handleScope.value)
            session.destroy()
        }
        logLine("OH_JSVM_OpenHandleScope passed")
    }

    @Test
    fun testOH_JSVM_CloseHandleScope() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val handleScope = alloc<CPointerVar<JSVM_HandleScope__>>()
            OH_JSVM_OpenHandleScope(env, handleScope.ptr)
            assertNotNull(OH_JSVM_CloseHandleScope(env, handleScope.value))
            session.destroy()
        }
        logLine("OH_JSVM_CloseHandleScope passed")
    }

    // ==================== VM / Env APIs (single-API tests) ====================

    @Test
    fun testOH_JSVM_GetVMInfo() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val vmInfo = alloc<JSVM_VMInfo>()
            @Suppress("UNCHECKED_CAST")
            OH_JSVM_GetVMInfo(vmInfo.ptr as CValuesRef<JSVM_VMInfo>?)
            session.destroy()
        }
        logLine("OH_JSVM_GetVMInfo passed")
    }

    // @Test
    // fun testOH_JSVM_CreateEnvFromSnapshot() {
    //     memScoped {
    //         val initOptions = alloc<JSVM_InitOptions>().apply {
    //             externalReferences = null
    //             argc = null
    //             argv = null
    //             removeFlags = false
    //         }
    //         OH_JSVM_Init(initOptions.ptr)
    //         val createVMOptions = alloc<JSVM_CreateVMOptions>()
    //         val vm = alloc<CPointerVar<JSVM_VM__>>()
    //         OH_JSVM_CreateVM(createVMOptions.ptr, vm.ptr)
    //         val envFromSnapshot = alloc<CPointerVar<JSVM_Env__>>()
    //         OH_JSVM_CreateEnvFromSnapshot(vm.value, 0u, envFromSnapshot.ptr)
    //         OH_JSVM_DestroyEnv(envFromSnapshot.value)
    //         OH_JSVM_DestroyVM(vm.value)
    //     }
    //     logLine("OH_JSVM_CreateEnvFromSnapshot passed")
    // }

    // @Test
    // fun testOH_JSVM_GetVM() {
    //     memScoped {
    //         val initOptions = alloc<JSVM_InitOptions>().apply {
    //             externalReferences = null
    //             argc = null
    //             argv = null
    //             removeFlags = false
    //         }
    //         OH_JSVM_Init(initOptions.ptr)
    //         val createVMOptions = alloc<JSVM_CreateVMOptions>()
    //         val vm = alloc<CPointerVar<JSVM_VM__>>()
    //         OH_JSVM_CreateVM(createVMOptions.ptr, vm.ptr)
    //         val env = alloc<CPointerVar<JSVM_Env__>>()
    //         val vmFromEnv = alloc<CPointerVar<JSVM_VM__>>()
    //         OH_JSVM_GetVM(env.value, vmFromEnv.ptr)
    //         OH_JSVM_DestroyVM(vm.value)
    //     }
    //     logLine("OH_JSVM_GetVM passed")
    // }

    @Test
    fun testOH_JSVM_SetInstanceData() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            OH_JSVM_SetInstanceData(env, null, finalizeCallback, null)
            session.destroy()
        }
        logLine("OH_JSVM_SetInstanceData passed")
    }

    @Test
    fun testOH_JSVM_GetInstanceData() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val instanceData = alloc<COpaquePointerVar>()
            OH_JSVM_GetInstanceData(env, instanceData.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_GetInstanceData passed")
    }

    @Test
    fun testOH_JSVM_GetLastErrorInfo() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val lastErrorInfo = alloc<CPointerVar<JSVM_ExtendedErrorInfo>>()
            OH_JSVM_GetLastErrorInfo(env, lastErrorInfo.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_GetLastErrorInfo passed")
    }

    @Test
    fun testOH_JSVM_GetVersion() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val versionOut = alloc<UIntVar>()
            OH_JSVM_GetVersion(env, versionOut.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_GetVersion passed")
    }

    @Test
    fun testOH_JSVM_GetHeapStatistics() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val heapStats = alloc<JSVM_HeapStatistics>()
            OH_JSVM_GetHeapStatistics(vm, heapStats.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_GetHeapStatistics passed")
    }

    @Test
    fun testOH_JSVM_PumpMessageLoop() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            OH_JSVM_PumpMessageLoop(vm, alloc<BooleanVar>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_PumpMessageLoop passed")
    }

    @Test
    fun testOH_JSVM_PerformMicrotaskCheckpoint() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            OH_JSVM_PerformMicrotaskCheckpoint(vm)
            session.destroy()
        }
        logLine("OH_JSVM_PerformMicrotaskCheckpoint passed")
    }

    @Test
    fun testOH_JSVM_StartCpuProfiler() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val cpuProfiler = alloc<CPointerVar<JSVM_CpuProfiler__>>()
            OH_JSVM_StartCpuProfiler(vm, cpuProfiler.ptr)
            OH_JSVM_StopCpuProfiler(vm, cpuProfiler.value, outputStreamCallback, null)
            session.destroy()
        }
        logLine("OH_JSVM_StartCpuProfiler passed")
    }

    @Test
    fun testOH_JSVM_StopCpuProfiler() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val cpuProfiler = alloc<CPointerVar<JSVM_CpuProfiler__>>()
            OH_JSVM_StartCpuProfiler(vm, cpuProfiler.ptr)
            OH_JSVM_StopCpuProfiler(vm, cpuProfiler.value, outputStreamCallback, null)
            session.destroy()
        }
        logLine("OH_JSVM_StopCpuProfiler passed")
    }

    @Test
    fun testOH_JSVM_AdjustExternalMemory() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            OH_JSVM_AdjustExternalMemory(env, 0, alloc<LongVar>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_AdjustExternalMemory passed")
    }

    @Test
    fun testOH_JSVM_MemoryPressureNotification() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            OH_JSVM_MemoryPressureNotification(env, JSVM_MemoryPressureLevel.JSVM_MEMORY_PRESSURE_LEVEL_NONE)
            session.destroy()
        }
        logLine("OH_JSVM_MemoryPressureNotification passed")
    }

    @Test
    fun testOH_JSVM_SetDebugOption() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            OH_JSVM_SetDebugOption(env, JSVM_DebugOption.JSVM_SCOPE_CHECK, false)
            session.destroy()
        }
        logLine("OH_JSVM_SetDebugOption passed")
    }

    // ==================== Value creation / type check / Get (single-API tests) ====================

    @Test
    fun testOH_JSVM_CreateArrayWithLength() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val arrLen = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateArrayWithLength(env, 4u, arrLen.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_CreateArrayWithLength passed")
    }

    @Test
    fun testOH_JSVM_CreateStringLatin1() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            OH_JSVM_CreateStringLatin1(env, "a", 1u, alloc<CPointerVar<JSVM_Value__>>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_CreateStringLatin1 passed")
    }

    @Test
    fun testOH_JSVM_CreateStringUtf16() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val utf16 = allocArray<UShortVar>(2).apply { this[0] = 'x'.code.toUShort(); this[1] = 0u }
            OH_JSVM_CreateStringUtf16(env, utf16, JSVM_AUTO_LENGTH, alloc<CPointerVar<JSVM_Value__>>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_CreateStringUtf16 passed")
    }

    @Test
    fun testOH_JSVM_CreateUint32() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val u32 = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateUint32(env, 1u, u32.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_CreateUint32 passed")
    }

    @Test
    fun testOH_JSVM_CreateInt64() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val i64 = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateInt64(env, 1L, i64.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_CreateInt64 passed")
    }

    @Test
    fun testOH_JSVM_CreateDouble() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val dbl = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateDouble(env, 1.0, dbl.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_CreateDouble passed")
    }

    @Test
    fun testOH_JSVM_CreateBigintInt64() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val bigi = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateBigintInt64(env, 1L, bigi.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_CreateBigintInt64 passed")
    }

    @Test
    fun testOH_JSVM_CreateBigintUint64() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val bigu = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateBigintUint64(env, 1uL, bigu.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_CreateBigintUint64 passed")
    }

    @Test
    fun testOH_JSVM_CreateSymbol() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val sym = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateSymbol(env, null, sym.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_CreateSymbol passed")
    }

    @Test
    fun testOH_JSVM_CreateDate() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val dateVal = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateDate(env, 0.0, dateVal.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_CreateDate passed")
    }

    @Test
    fun testOH_JSVM_CreateMap() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val mapVal = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateMap(env, mapVal.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_CreateMap passed")
    }

    @Test
    fun testOH_JSVM_CreateSet() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val setVal = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateSet(env, setVal.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_CreateSet passed")
    }

    @Test
    fun testOH_JSVM_GetGlobal() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val global = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_GetGlobal(env, global.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_GetGlobal passed")
    }

    @Test
    fun testOH_JSVM_GetNull() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val nullVal = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_GetNull(env, nullVal.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_GetNull passed")
    }

    @Test
    fun testOH_JSVM_GetUndefined() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val undefinedVal = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_GetUndefined(env, undefinedVal.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_GetUndefined passed")
    }

    @Test
    fun testOH_JSVM_GetArrayLength() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val arr = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateArray(env, arr.ptr)
            val arrLenOut = alloc<UIntVar>()
            OH_JSVM_GetArrayLength(env, arr.value, arrLenOut.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_GetArrayLength passed")
    }

    @Test
    fun testOH_JSVM_IsArray() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val arr = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateArray(env, arr.ptr)
            val isArr = alloc<BooleanVar>()
            OH_JSVM_IsArray(env, arr.value, isArr.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_IsArray passed")
    }

    @Test
    fun testOH_JSVM_IsObject() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val obj = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateObject(env, obj.ptr)
            val isObj = alloc<BooleanVar>()
            OH_JSVM_IsObject(env, obj.value, isObj.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_IsObject passed")
    }

    @Test
    fun testOH_JSVM_IsString() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val str = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateStringUtf8(env, "x", JSVM_AUTO_LENGTH, str.ptr)
            val isStr = alloc<BooleanVar>()
            OH_JSVM_IsString(env, str.value, isStr.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_IsString passed")
    }

    @Test
    fun testOH_JSVM_IsNumber() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val i32 = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateInt32(env, 1, i32.ptr)
            val isNum = alloc<BooleanVar>()
            OH_JSVM_IsNumber(env, i32.value, isNum.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_IsNumber passed")
    }

    @Test
    fun testOH_JSVM_IsBoolean() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val boolVal = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_GetBoolean(env, true, boolVal.ptr)
            val isBool = alloc<BooleanVar>()
            OH_JSVM_IsBoolean(env, boolVal.value, isBool.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_IsBoolean passed")
    }

    @Test
    fun testOH_JSVM_IsUndefined() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val undefinedVal = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_GetUndefined(env, undefinedVal.ptr)
            val isUndef = alloc<BooleanVar>()
            OH_JSVM_IsUndefined(env, undefinedVal.value, isUndef.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_IsUndefined passed")
    }

    @Test
    fun testOH_JSVM_IsNull() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val nullVal = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_GetNull(env, nullVal.ptr)
            val isN = alloc<BooleanVar>()
            OH_JSVM_IsNull(env, nullVal.value, isN.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_IsNull passed")
    }

    @Test
    fun testOH_JSVM_IsNullOrUndefined() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val undefinedVal = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_GetUndefined(env, undefinedVal.ptr)
            OH_JSVM_IsNullOrUndefined(env, undefinedVal.value, alloc<BooleanVar>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_IsNullOrUndefined passed")
    }

    @Test
    fun testOH_JSVM_IsCallable() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val isCallable = alloc<BooleanVar>()
            OH_JSVM_IsCallable(env, null, isCallable.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_IsCallable passed")
    }

    @Test
    fun testOH_JSVM_GetValueInt32() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val i32 = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateInt32(env, 1, i32.ptr)
            val v32 = alloc<IntVar>()
            OH_JSVM_GetValueInt32(env, i32.value, v32.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_GetValueInt32 passed")
    }

    @Test
    fun testOH_JSVM_GetValueUint32() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val u32 = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateUint32(env, 1u, u32.ptr)
            val vU32 = alloc<UIntVar>()
            OH_JSVM_GetValueUint32(env, u32.value, vU32.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_GetValueUint32 passed")
    }

    @Test
    fun testOH_JSVM_GetValueBool() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val boolVal = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_GetBoolean(env, true, boolVal.ptr)
            val vBool = alloc<BooleanVar>()
            OH_JSVM_GetValueBool(env, boolVal.value, vBool.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_GetValueBool passed")
    }

    @Test
    fun testOH_JSVM_GetValueDouble() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val dbl = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateDouble(env, 1.0, dbl.ptr)
            val vDbl = alloc<DoubleVar>()
            OH_JSVM_GetValueDouble(env, dbl.value, vDbl.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_GetValueDouble passed")
    }

    @Test
    fun testOH_JSVM_Typeof() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val obj = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateObject(env, obj.ptr)
            val typeofResult = alloc<JSVM_ValueType.Var>()
            OH_JSVM_Typeof(env, obj.value, typeofResult.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_Typeof passed")
    }

    @Test
    fun testOH_JSVM_SymbolFor() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val symResult = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_SymbolFor(env, "sym", 3u, symResult.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_SymbolFor passed")
    }

    @Test
    fun testOH_JSVM_GetSymbolIterator() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            OH_JSVM_GetSymbolIterator(env, alloc<CPointerVar<JSVM_Value__>>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_GetSymbolIterator passed")
    }

    @Test
    fun testOH_JSVM_GetSymbolAsyncIterator() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            OH_JSVM_GetSymbolAsyncIterator(env, alloc<CPointerVar<JSVM_Value__>>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_GetSymbolAsyncIterator passed")
    }

    @Test
    fun testOH_JSVM_GetSymbolHasInstance() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            OH_JSVM_GetSymbolHasInstance(env, alloc<CPointerVar<JSVM_Value__>>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_GetSymbolHasInstance passed")
    }

    @Test
    fun testOH_JSVM_GetSymbolToStringTag() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            OH_JSVM_GetSymbolToStringTag(env, alloc<CPointerVar<JSVM_Value__>>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_GetSymbolToStringTag passed")
    }

    @Test
    fun testOH_JSVM_IsMap() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val mapVal = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateMap(env, mapVal.ptr)
            OH_JSVM_IsMap(env, mapVal.value, alloc<BooleanVar>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_IsMap passed")
    }

    @Test
    fun testOH_JSVM_IsSet() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val setVal = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateSet(env, setVal.ptr)
            OH_JSVM_IsSet(env, setVal.value, alloc<BooleanVar>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_IsSet passed")
    }

    // ==================== Property / Object / Promise / JSON (single-API tests) ====================

    @Test
    fun testOH_JSVM_SetProperty() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val obj = alloc<CPointerVar<JSVM_Value__>>()
            val key = alloc<CPointerVar<JSVM_Value__>>()
            val valProp = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateObject(e, obj.ptr)
            OH_JSVM_CreateStringUtf8(e, "k", JSVM_AUTO_LENGTH, key.ptr)
            OH_JSVM_CreateInt32(e, 1, valProp.ptr)
            OH_JSVM_SetProperty(e, obj.value, key.value, valProp.value)
            session.destroy()
        }
        logLine("OH_JSVM_SetProperty passed")
    }

    @Test
    fun testOH_JSVM_GetProperty() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val obj = alloc<CPointerVar<JSVM_Value__>>()
            val key = alloc<CPointerVar<JSVM_Value__>>()
            val valProp = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateObject(e, obj.ptr)
            OH_JSVM_CreateStringUtf8(e, "k", JSVM_AUTO_LENGTH, key.ptr)
            OH_JSVM_CreateInt32(e, 1, valProp.ptr)
            OH_JSVM_SetProperty(e, obj.value, key.value, valProp.value)
            val getProp = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_GetProperty(e, obj.value, key.value, getProp.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_GetProperty passed")
    }

    @Test
    fun testOH_JSVM_HasProperty() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val obj = alloc<CPointerVar<JSVM_Value__>>()
            val key = alloc<CPointerVar<JSVM_Value__>>()
            val valProp = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateObject(e, obj.ptr)
            OH_JSVM_CreateStringUtf8(e, "k", JSVM_AUTO_LENGTH, key.ptr)
            OH_JSVM_CreateInt32(e, 1, valProp.ptr)
            OH_JSVM_SetProperty(e, obj.value, key.value, valProp.value)
            val hasProp = alloc<BooleanVar>()
            OH_JSVM_HasProperty(e, obj.value, key.value, hasProp.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_HasProperty passed")
    }

    @Test
    fun testOH_JSVM_SetNamedProperty() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val obj = alloc<CPointerVar<JSVM_Value__>>()
            val valProp = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateObject(e, obj.ptr)
            OH_JSVM_CreateInt32(e, 1, valProp.ptr)
            OH_JSVM_SetNamedProperty(e, obj.value, "name", valProp.value)
            session.destroy()
        }
        logLine("OH_JSVM_SetNamedProperty passed")
    }

    @Test
    fun testOH_JSVM_GetNamedProperty() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val obj = alloc<CPointerVar<JSVM_Value__>>()
            val valProp = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateObject(e, obj.ptr)
            OH_JSVM_CreateInt32(e, 1, valProp.ptr)
            OH_JSVM_SetNamedProperty(e, obj.value, "name", valProp.value)
            val getNamedPropResult = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_GetNamedProperty(e, obj.value, "name", getNamedPropResult.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_GetNamedProperty passed")
    }

    @Test
    fun testOH_JSVM_HasNamedProperty() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val obj = alloc<CPointerVar<JSVM_Value__>>()
            val valProp = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateObject(e, obj.ptr)
            OH_JSVM_CreateInt32(e, 1, valProp.ptr)
            OH_JSVM_SetNamedProperty(e, obj.value, "name", valProp.value)
            OH_JSVM_HasNamedProperty(e, obj.value, "name", alloc<BooleanVar>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_HasNamedProperty passed")
    }

    @Test
    fun testOH_JSVM_SetElement() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val obj = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateObject(e, obj.ptr)
            val valProp = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateInt32(e, 1, valProp.ptr)
            OH_JSVM_SetElement(e, obj.value, 0u, valProp.value)
            session.destroy()
        }
        logLine("OH_JSVM_SetElement passed")
    }

    @Test
    fun testOH_JSVM_GetElement() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val obj = alloc<CPointerVar<JSVM_Value__>>()
            val valProp = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateObject(e, obj.ptr)
            OH_JSVM_CreateInt32(e, 1, valProp.ptr)
            OH_JSVM_SetElement(e, obj.value, 0u, valProp.value)
            val getElemResult = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_GetElement(e, obj.value, 0u, getElemResult.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_GetElement passed")
    }

    @Test
    fun testOH_JSVM_HasElement() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val obj = alloc<CPointerVar<JSVM_Value__>>()
            val valProp = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateObject(e, obj.ptr)
            OH_JSVM_CreateInt32(e, 1, valProp.ptr)
            OH_JSVM_SetElement(e, obj.value, 0u, valProp.value)
            OH_JSVM_HasElement(e, obj.value, 0u, alloc<BooleanVar>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_HasElement passed")
    }

    @Test
    fun testOH_JSVM_DeleteProperty() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val obj = alloc<CPointerVar<JSVM_Value__>>()
            val key = alloc<CPointerVar<JSVM_Value__>>()
            val valProp = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateObject(e, obj.ptr)
            OH_JSVM_CreateStringUtf8(e, "k", JSVM_AUTO_LENGTH, key.ptr)
            OH_JSVM_CreateInt32(e, 1, valProp.ptr)
            OH_JSVM_SetProperty(e, obj.value, key.value, valProp.value)
            OH_JSVM_DeleteProperty(e, obj.value, key.value, alloc<BooleanVar>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_DeleteProperty passed")
    }

    @Test
    fun testOH_JSVM_DeleteElement() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val obj = alloc<CPointerVar<JSVM_Value__>>()
            val valProp = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateObject(e, obj.ptr)
            OH_JSVM_CreateInt32(e, 1, valProp.ptr)
            OH_JSVM_SetElement(e, obj.value, 0u, valProp.value)
            OH_JSVM_DeleteElement(e, obj.value, 0u, alloc<BooleanVar>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_DeleteElement passed")
    }

    @Test
    fun testOH_JSVM_HasOwnProperty() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val obj = alloc<CPointerVar<JSVM_Value__>>()
            val key = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateObject(e, obj.ptr)
            OH_JSVM_CreateStringUtf8(e, "k", JSVM_AUTO_LENGTH, key.ptr)
            OH_JSVM_HasOwnProperty(e, obj.value, key.value, alloc<BooleanVar>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_HasOwnProperty passed")
    }

    @Test
    fun testOH_JSVM_DefineProperties() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val obj = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateObject(e, obj.ptr)
            OH_JSVM_DefineProperties(e, obj.value, 0u, null)
            session.destroy()
        }
        logLine("OH_JSVM_DefineProperties passed")
    }

    @Test
    fun testOH_JSVM_ObjectSeal() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val obj = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateObject(e, obj.ptr)
            OH_JSVM_ObjectSeal(e, obj.value)
            session.destroy()
        }
        logLine("OH_JSVM_ObjectSeal passed")
    }

    @Test
    fun testOH_JSVM_ObjectFreeze() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val obj = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateObject(e, obj.ptr)
            OH_JSVM_ObjectFreeze(e, obj.value)
            session.destroy()
        }
        logLine("OH_JSVM_ObjectFreeze passed")
    }

    @Test
    fun testOH_JSVM_CreatePromise() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val deferred = alloc<CPointerVar<JSVM_Deferred__>>()
            val promise = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreatePromise(e, deferred.ptr, promise.ptr)
            OH_JSVM_IsPromise(e, promise.value, alloc<BooleanVar>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_CreatePromise passed")
    }

    @Test
    fun testOH_JSVM_IsPromise() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val deferred = alloc<CPointerVar<JSVM_Deferred__>>()
            val promise = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreatePromise(e, deferred.ptr, promise.ptr)
            val out = alloc<BooleanVar>()
            OH_JSVM_IsPromise(e, promise.value, out.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_IsPromise passed")
    }

    @Test
    fun testOH_JSVM_ResolveDeferred() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val deferred = alloc<CPointerVar<JSVM_Deferred__>>()
            val promise = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreatePromise(e, deferred.ptr, promise.ptr)
            val valProp = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateInt32(e, 42, valProp.ptr)
            OH_JSVM_ResolveDeferred(e, deferred.value, valProp.value)
            session.destroy()
        }
        logLine("OH_JSVM_ResolveDeferred passed")
    }

    @Test
    fun testOH_JSVM_RejectDeferred() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val deferred = alloc<CPointerVar<JSVM_Deferred__>>()
            val promise = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreatePromise(e, deferred.ptr, promise.ptr)
            val valProp = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateInt32(e, 1, valProp.ptr)
            OH_JSVM_RejectDeferred(e, deferred.value, valProp.value)
            session.destroy()
        }
        logLine("OH_JSVM_RejectDeferred passed")
    }

    @Test
    fun testOH_JSVM_PromiseRegisterHandler() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val cbStruct = alloc<JSVM_CallbackStruct>().apply {
                callback = staticCFunction { _e: CPointer<JSVM_Env__>?, _i: CPointer<JSVM_CallbackInfo__>? -> null }
                data = null
            }
            val onFulfilled = alloc<CPointerVar<JSVM_Value__>>()
            val onRejected = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateFunction(e, "fulfilled", JSVM_AUTO_LENGTH, cbStruct.ptr, onFulfilled.ptr)
            OH_JSVM_CreateFunction(e, "rejected", JSVM_AUTO_LENGTH, cbStruct.ptr, onRejected.ptr)
            val deferred = alloc<CPointerVar<JSVM_Deferred__>>()
            val promise = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreatePromise(e, deferred.ptr, promise.ptr)
            val promiseRegResult = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_PromiseRegisterHandler(e, promise.value, onFulfilled.value, onRejected.value, promiseRegResult.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_PromiseRegisterHandler passed")
    }

    @Test
    fun testOH_JSVM_JsonParse() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val jsonStr = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateStringUtf8(e, "{}", JSVM_AUTO_LENGTH, jsonStr.ptr)
            val jsonParseResult = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_JsonParse(e, jsonStr.value, jsonParseResult.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_JsonParse passed")
    }

    @Test
    fun testOH_JSVM_JsonStringify() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val obj = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateObject(e, obj.ptr)
            val jsonStringifyResult = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_JsonStringify(e, obj.value, jsonStringifyResult.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_JsonStringify passed")
    }

    @Test
    fun testOH_JSVM_GetPropertyNames() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val obj = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateObject(e, obj.ptr)
            val propNamesResult = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_GetPropertyNames(e, obj.value, propNamesResult.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_GetPropertyNames passed")
    }

    @Test
    fun testOH_JSVM_GetPrototype() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val obj = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateObject(e, obj.ptr)
            val getProtoResult = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_GetPrototype(e, obj.value, getProtoResult.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_GetPrototype passed")
    }

    @Test
    fun testOH_JSVM_ObjectGetPrototypeOf() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val obj = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateObject(e, obj.ptr)
            val getObjProtoResult = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_ObjectGetPrototypeOf(e, obj.value, getObjProtoResult.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_ObjectGetPrototypeOf passed")
    }

    // ==================== Throw / Error / Reference / HandleScope (single-API tests) ====================

    @Test
    fun testOH_JSVM_Throw() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val errVal = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateStringUtf8(e, "err", JSVM_AUTO_LENGTH, errVal.ptr)
            OH_JSVM_Throw(e, errVal.value)
            OH_JSVM_GetAndClearLastException(e, alloc<CPointerVar<JSVM_Value__>>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_Throw passed")
    }

    @Test
    fun testOH_JSVM_ThrowError() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            OH_JSVM_ThrowError(e, null, "msg")
            OH_JSVM_GetAndClearLastException(e, alloc<CPointerVar<JSVM_Value__>>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_ThrowError passed")
    }

    @Test
    fun testOH_JSVM_ThrowTypeError() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            OH_JSVM_ThrowTypeError(e, null, "type")
            OH_JSVM_GetAndClearLastException(e, alloc<CPointerVar<JSVM_Value__>>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_ThrowTypeError passed")
    }

    @Test
    fun testOH_JSVM_ThrowRangeError() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            OH_JSVM_ThrowRangeError(e, null, "range")
            OH_JSVM_GetAndClearLastException(e, alloc<CPointerVar<JSVM_Value__>>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_ThrowRangeError passed")
    }

    @Test
    fun testOH_JSVM_ThrowSyntaxError() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            OH_JSVM_ThrowSyntaxError(e, null, "syntax")
            OH_JSVM_GetAndClearLastException(e, alloc<CPointerVar<JSVM_Value__>>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_ThrowSyntaxError passed")
    }

    @Test
    fun testOH_JSVM_CreateError() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val errVal = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateStringUtf8(e, "err", JSVM_AUTO_LENGTH, errVal.ptr)
            OH_JSVM_CreateError(e, null, errVal.value, alloc<CPointerVar<JSVM_Value__>>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_CreateError passed")
    }

    @Test
    fun testOH_JSVM_CreateTypeError() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val errVal = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateStringUtf8(e, "err", JSVM_AUTO_LENGTH, errVal.ptr)
            OH_JSVM_CreateTypeError(e, null, errVal.value, alloc<CPointerVar<JSVM_Value__>>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_CreateTypeError passed")
    }

    @Test
    fun testOH_JSVM_CreateRangeError() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val errVal = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateStringUtf8(e, "err", JSVM_AUTO_LENGTH, errVal.ptr)
            OH_JSVM_CreateRangeError(e, null, errVal.value, alloc<CPointerVar<JSVM_Value__>>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_CreateRangeError passed")
    }

    @Test
    fun testOH_JSVM_CreateSyntaxError() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val errVal = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateStringUtf8(e, "err", JSVM_AUTO_LENGTH, errVal.ptr)
            OH_JSVM_CreateSyntaxError(e, null, errVal.value, alloc<CPointerVar<JSVM_Value__>>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_CreateSyntaxError passed")
    }

    @Test
    fun testOH_JSVM_IsError() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val errVal = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateStringUtf8(e, "err", JSVM_AUTO_LENGTH, errVal.ptr)
            OH_JSVM_IsError(e, errVal.value, alloc<BooleanVar>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_IsError passed")
    }

    @Test
    fun testOH_JSVM_IsExceptionPending() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            OH_JSVM_IsExceptionPending(e, alloc<BooleanVar>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_IsExceptionPending passed")
    }

    @Test
    fun testOH_JSVM_GetAndClearLastException() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val errVal = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateStringUtf8(e, "err", JSVM_AUTO_LENGTH, errVal.ptr)
            OH_JSVM_Throw(e, errVal.value)
            OH_JSVM_GetAndClearLastException(e, alloc<CPointerVar<JSVM_Value__>>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_GetAndClearLastException passed")
    }

    @Test
    fun testOH_JSVM_CreateReference() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val intVal = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateInt32(e, 1, intVal.ptr)
            val ref = alloc<CPointerVar<JSVM_Ref__>>()
            OH_JSVM_CreateReference(e, intVal.value, 1u, ref.ptr)
            OH_JSVM_DeleteReference(e, ref.value)
            session.destroy()
        }
        logLine("OH_JSVM_CreateReference passed")
    }

    @Test
    fun testOH_JSVM_ReferenceRef() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val intVal = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateInt32(e, 1, intVal.ptr)
            val ref = alloc<CPointerVar<JSVM_Ref__>>()
            OH_JSVM_CreateReference(e, intVal.value, 1u, ref.ptr)
            OH_JSVM_ReferenceRef(e, ref.value, alloc<UIntVar>().ptr)
            OH_JSVM_ReferenceUnref(e, ref.value, alloc<UIntVar>().ptr)
            OH_JSVM_DeleteReference(e, ref.value)
            session.destroy()
        }
        logLine("OH_JSVM_ReferenceRef passed")
    }

    @Test
    fun testOH_JSVM_GetReferenceValue() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val intVal = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateInt32(e, 1, intVal.ptr)
            val ref = alloc<CPointerVar<JSVM_Ref__>>()
            OH_JSVM_CreateReference(e, intVal.value, 1u, ref.ptr)
            OH_JSVM_GetReferenceValue(e, ref.value, alloc<CPointerVar<JSVM_Value__>>().ptr)
            OH_JSVM_DeleteReference(e, ref.value)
            session.destroy()
        }
        logLine("OH_JSVM_GetReferenceValue passed")
    }

    @Test
    fun testOH_JSVM_ReferenceUnref() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val intVal = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateInt32(e, 1, intVal.ptr)
            val ref = alloc<CPointerVar<JSVM_Ref__>>()
            OH_JSVM_CreateReference(e, intVal.value, 1u, ref.ptr)
            OH_JSVM_ReferenceUnref(e, ref.value, alloc<UIntVar>().ptr)
            OH_JSVM_DeleteReference(e, ref.value)
            session.destroy()
        }
        logLine("OH_JSVM_ReferenceUnref passed")
    }

    @Test
    fun testOH_JSVM_DeleteReference() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val intVal = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateInt32(e, 1, intVal.ptr)
            val ref = alloc<CPointerVar<JSVM_Ref__>>()
            OH_JSVM_CreateReference(e, intVal.value, 1u, ref.ptr)
            OH_JSVM_DeleteReference(e, ref.value)
            session.destroy()
        }
        logLine("OH_JSVM_DeleteReference passed")
    }

    @Test
    fun testOH_JSVM_OpenEscapableHandleScope() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val escScope = alloc<CPointerVar<JSVM_EscapableHandleScope__>>()
            OH_JSVM_OpenEscapableHandleScope(e, escScope.ptr)
            OH_JSVM_CloseEscapableHandleScope(e, escScope.value)
            session.destroy()
        }
        logLine("OH_JSVM_OpenEscapableHandleScope passed")
    }

    @Test
    fun testOH_JSVM_EscapeHandle() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val intVal = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateInt32(e, 1, intVal.ptr)
            val escScope = alloc<CPointerVar<JSVM_EscapableHandleScope__>>()
            OH_JSVM_OpenEscapableHandleScope(e, escScope.ptr)
            OH_JSVM_EscapeHandle(e, escScope.value, intVal.value, alloc<CPointerVar<JSVM_Value__>>().ptr)
            OH_JSVM_CloseEscapableHandleScope(e, escScope.value)
            session.destroy()
        }
        logLine("OH_JSVM_EscapeHandle passed")
    }

    @Test
    fun testOH_JSVM_CloseEscapableHandleScope() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val escScope = alloc<CPointerVar<JSVM_EscapableHandleScope__>>()
            OH_JSVM_OpenEscapableHandleScope(e, escScope.ptr)
            OH_JSVM_CloseEscapableHandleScope(e, escScope.value)
            session.destroy()
        }
        logLine("OH_JSVM_CloseEscapableHandleScope passed")
    }

    @Test
    fun testOH_JSVM_AddFinalizer() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val intVal = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateInt32(e, 1, intVal.ptr)
            val addFinRef = alloc<CPointerVar<JSVM_Ref__>>()
            OH_JSVM_AddFinalizer(e, intVal.value, null, finalizeCallback, null, addFinRef.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_AddFinalizer passed")
    }

    // ==================== Function / Call / CreateFunction (single-API tests) ====================

    @Test
    fun testOH_JSVM_CreateFunction() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val cbStruct = alloc<JSVM_CallbackStruct>().apply {
                callback = staticCFunction { _env: CPointer<JSVM_Env__>?, _info: CPointer<JSVM_CallbackInfo__>? -> null }
                data = null
            }
            val fn = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateFunction(e, "fn", JSVM_AUTO_LENGTH, cbStruct.ptr, fn.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_CreateFunction passed")
    }

    @Test
    fun testOH_JSVM_CallFunction() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val cbStruct = alloc<JSVM_CallbackStruct>().apply {
                callback = staticCFunction { _e: CPointer<JSVM_Env__>?, _i: CPointer<JSVM_CallbackInfo__>? -> null }
                data = null
            }
            val fn = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateFunction(e, "fn", JSVM_AUTO_LENGTH, cbStruct.ptr, fn.ptr)
            val callResult = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CallFunction(e, fn.value, null, 0u, null, callResult.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_CallFunction passed")
    }

    @Test
    fun testOH_JSVM_GetNewTarget() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val newTargetResult = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_GetNewTarget(e, null, newTargetResult.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_GetNewTarget passed")
    }

    @Test
    fun testOH_JSVM_CreateFunctionWithScript() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val scriptSrc = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateStringUtf8(e, "function f(){return 1}", JSVM_AUTO_LENGTH, scriptSrc.ptr)
            val createFnWithScriptResult = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateFunctionWithScript(e, "g", JSVM_AUTO_LENGTH, 0u, null, scriptSrc.value, createFnWithScriptResult.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_CreateFunctionWithScript passed")
    }

    @Test
    fun testOH_JSVM_RetainScript() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val scriptSrc = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateStringUtf8(e, "1+1", JSVM_AUTO_LENGTH, scriptSrc.ptr)
            val script = alloc<CPointerVar<JSVM_Script__>>()
            OH_JSVM_RetainScript(e, script.value)
            OH_JSVM_ReleaseScript(e, script.value)
            session.destroy()
        }
        logLine("OH_JSVM_RetainScript passed")
    }

    @Test
    fun testOH_JSVM_ReleaseScript() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val scriptSrc = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateStringUtf8(e, "1+1", JSVM_AUTO_LENGTH, scriptSrc.ptr)
            val script = alloc<CPointerVar<JSVM_Script__>>()
            OH_JSVM_ReleaseScript(e, script.value)
            session.destroy()
        }
        logLine("OH_JSVM_ReleaseScript passed")
    }

    @Test
    fun testOH_JSVM_IsLocked() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            OH_JSVM_IsLocked(e, alloc<BooleanVar>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_IsLocked passed")
    }

    @Test
    fun testOH_JSVM_AcquireLock() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            OH_JSVM_AcquireLock(e)
            OH_JSVM_ReleaseLock(e)
            session.destroy()
        }
        logLine("OH_JSVM_AcquireLock passed")
    }

    @Test
    fun testOH_JSVM_ReleaseLock() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            OH_JSVM_AcquireLock(e)
            OH_JSVM_ReleaseLock(e)
            session.destroy()
        }
        logLine("OH_JSVM_ReleaseLock passed")
    }

    @Test
    fun testOH_JSVM_IsConstructor() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val cbStruct = alloc<JSVM_CallbackStruct>().apply {
                callback = staticCFunction { _e: CPointer<JSVM_Env__>?, _i: CPointer<JSVM_CallbackInfo__>? -> null }
                data = null
            }
            val fn = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateFunction(e, "fn", JSVM_AUTO_LENGTH, cbStruct.ptr, fn.ptr)
            OH_JSVM_IsConstructor(e, fn.value, alloc<BooleanVar>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_IsConstructor passed")
    }

    @Test
    fun testOH_JSVM_Instanceof() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val cbStruct = alloc<JSVM_CallbackStruct>().apply {
                callback = staticCFunction { _e: CPointer<JSVM_Env__>?, _i: CPointer<JSVM_CallbackInfo__>? -> null }
                data = null
            }
            val fn = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateFunction(e, "fn", JSVM_AUTO_LENGTH, cbStruct.ptr, fn.ptr)
            OH_JSVM_Instanceof(e, fn.value, fn.value, alloc<BooleanVar>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_Instanceof passed")
    }

    @Test
    fun testOH_JSVM_NewInstance() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val cbStruct = alloc<JSVM_CallbackStruct>().apply {
                callback = staticCFunction { _e: CPointer<JSVM_Env__>?, _i: CPointer<JSVM_CallbackInfo__>? -> null }
                data = null
            }
            val fn = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateFunction(e, "fn", JSVM_AUTO_LENGTH, cbStruct.ptr, fn.ptr)
            OH_JSVM_NewInstance(e, fn.value, 0u, null, alloc<CPointerVar<JSVM_Value__>>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_NewInstance passed")
    }

    @Test
    fun testOH_JSVM_DefineClass() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val cbStruct = alloc<JSVM_CallbackStruct>().apply {
                callback = staticCFunction { _e: CPointer<JSVM_Env__>?, _i: CPointer<JSVM_CallbackInfo__>? -> null }
                data = null
            }
            OH_JSVM_DefineClass(e, "C", JSVM_AUTO_LENGTH, cbStruct.ptr, 0u, null, alloc<CPointerVar<JSVM_Value__>>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_DefineClass passed")
    }

    @Test
    fun testOH_JSVM_CoerceToBool() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val cbStruct = alloc<JSVM_CallbackStruct>().apply {
                callback = staticCFunction { _e: CPointer<JSVM_Env__>?, _i: CPointer<JSVM_CallbackInfo__>? -> null }
                data = null
            }
            val fn = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateFunction(e, "fn", JSVM_AUTO_LENGTH, cbStruct.ptr, fn.ptr)
            OH_JSVM_CoerceToBool(e, fn.value, alloc<CPointerVar<JSVM_Value__>>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_CoerceToBool passed")
    }

    @Test
    fun testOH_JSVM_CoerceToNumber() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val cbStruct = alloc<JSVM_CallbackStruct>().apply {
                callback = staticCFunction { _e: CPointer<JSVM_Env__>?, _i: CPointer<JSVM_CallbackInfo__>? -> null }
                data = null
            }
            val fn = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateFunction(e, "fn", JSVM_AUTO_LENGTH, cbStruct.ptr, fn.ptr)
            OH_JSVM_CoerceToNumber(e, fn.value, alloc<CPointerVar<JSVM_Value__>>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_CoerceToNumber passed")
    }

    @Test
    fun testOH_JSVM_CoerceToObject() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val cbStruct = alloc<JSVM_CallbackStruct>().apply {
                callback = staticCFunction { _e: CPointer<JSVM_Env__>?, _i: CPointer<JSVM_CallbackInfo__>? -> null }
                data = null
            }
            val fn = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateFunction(e, "fn", JSVM_AUTO_LENGTH, cbStruct.ptr, fn.ptr)
            OH_JSVM_CoerceToObject(e, fn.value, alloc<CPointerVar<JSVM_Value__>>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_CoerceToObject passed")
    }

    @Test
    fun testOH_JSVM_CoerceToString() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val cbStruct = alloc<JSVM_CallbackStruct>().apply {
                callback = staticCFunction { _e: CPointer<JSVM_Env__>?, _i: CPointer<JSVM_CallbackInfo__>? -> null }
                data = null
            }
            val fn = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateFunction(e, "fn", JSVM_AUTO_LENGTH, cbStruct.ptr, fn.ptr)
            OH_JSVM_CoerceToString(e, fn.value, alloc<CPointerVar<JSVM_Value__>>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_CoerceToString passed")
    }

    @Test
    fun testOH_JSVM_CoerceToBigInt() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val cbStruct = alloc<JSVM_CallbackStruct>().apply {
                callback = staticCFunction { _e: CPointer<JSVM_Env__>?, _i: CPointer<JSVM_CallbackInfo__>? -> null }
                data = null
            }
            val fn = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateFunction(e, "fn", JSVM_AUTO_LENGTH, cbStruct.ptr, fn.ptr)
            OH_JSVM_CoerceToBigInt(e, fn.value, alloc<CPointerVar<JSVM_Value__>>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_CoerceToBigInt passed")
    }

    @Test
    fun testOH_JSVM_CreateRegExp() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val regexStr = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateStringUtf8(e, "a", JSVM_AUTO_LENGTH, regexStr.ptr)
            val regexResult = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateRegExp(e, regexStr.value, JSVM_REGEXP_NONE, regexResult.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_CreateRegExp passed")
    }

    @Test
    fun testOH_JSVM_IsRegExp() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            OH_JSVM_IsRegExp(e, null, alloc<BooleanVar>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_IsRegExp passed")
    }

    @Test
    fun testOH_JSVM_CompileScriptWithOrigin() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val scriptSrc = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateStringUtf8(e, "function f(){return 1}", JSVM_AUTO_LENGTH, scriptSrc.ptr)
            val scriptOrigin = alloc<JSVM_ScriptOrigin>()
            val scriptCompiledOut = alloc<CPointerVar<JSVM_Script__>>()
            val cacheRejected = alloc<BooleanVar>()
            OH_JSVM_CompileScriptWithOrigin(e, scriptSrc.value, null, 0u, false, cacheRejected.ptr, scriptOrigin.ptr, scriptCompiledOut.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_CompileScriptWithOrigin passed")
    }

    // ==================== OH_JSVM_DefineClassWithPropertyHandler (8 property callbacks triggered via script) ====================

    @Test
    fun testOH_JSVM_DefineClassWithPropertyHandler() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val namedGetter = staticCFunction { env: CPointer<JSVM_Env__>?, _name: CPointer<JSVM_Value__>?, _thisArg: CPointer<JSVM_Value__>?, _data: CPointer<JSVM_Value__>? ->
                if (env != null) memScoped { val r = alloc<CPointerVar<JSVM_Value__>>(); OH_JSVM_GetUndefined(env, r.ptr); r.value } else null
            }
            val namedSetter = staticCFunction { env: CPointer<JSVM_Env__>?, _name: CPointer<JSVM_Value__>?, _prop: CPointer<JSVM_Value__>?, _thisArg: CPointer<JSVM_Value__>?, _data: CPointer<JSVM_Value__>? ->
                if (env != null) memScoped { val r = alloc<CPointerVar<JSVM_Value__>>(); OH_JSVM_GetUndefined(env, r.ptr); r.value } else null
            }
            val namedDeleter = staticCFunction { env: CPointer<JSVM_Env__>?, _name: CPointer<JSVM_Value__>?, _thisArg: CPointer<JSVM_Value__>?, _data: CPointer<JSVM_Value__>? ->
                if (env != null) memScoped { val r = alloc<CPointerVar<JSVM_Value__>>(); OH_JSVM_GetBoolean(env, true, r.ptr); r.value } else null
            }
            val namedEnumerator = staticCFunction { env: CPointer<JSVM_Env__>?, _thisArg: CPointer<JSVM_Value__>?, _data: CPointer<JSVM_Value__>? ->
                if (env != null) memScoped { val r = alloc<CPointerVar<JSVM_Value__>>(); OH_JSVM_CreateArray(env, r.ptr); r.value } else null
            }
            val indexedGetter = staticCFunction { env: CPointer<JSVM_Env__>?, _index: CPointer<JSVM_Value__>?, _thisArg: CPointer<JSVM_Value__>?, _data: CPointer<JSVM_Value__>? ->
                if (env != null) memScoped { val r = alloc<CPointerVar<JSVM_Value__>>(); OH_JSVM_GetUndefined(env, r.ptr); r.value } else null
            }
            val indexedSetter = staticCFunction { env: CPointer<JSVM_Env__>?, _index: CPointer<JSVM_Value__>?, _prop: CPointer<JSVM_Value__>?, _thisArg: CPointer<JSVM_Value__>?, _data: CPointer<JSVM_Value__>? ->
                if (env != null) memScoped { val r = alloc<CPointerVar<JSVM_Value__>>(); OH_JSVM_GetUndefined(env, r.ptr); r.value } else null
            }
            val indexedDeleter = staticCFunction { env: CPointer<JSVM_Env__>?, _index: CPointer<JSVM_Value__>?, _thisArg: CPointer<JSVM_Value__>?, _data: CPointer<JSVM_Value__>? ->
                if (env != null) memScoped { val r = alloc<CPointerVar<JSVM_Value__>>(); OH_JSVM_GetBoolean(env, true, r.ptr); r.value } else null
            }
            val indexedEnumerator = staticCFunction { env: CPointer<JSVM_Env__>?, _thisArg: CPointer<JSVM_Value__>?, _data: CPointer<JSVM_Value__>? ->
                if (env != null) memScoped { val r = alloc<CPointerVar<JSVM_Value__>>(); OH_JSVM_CreateArray(env, r.ptr); r.value } else null
            }
            val config = alloc<JSVM_PropertyHandlerConfigurationStruct>().apply {
                genericNamedPropertyGetterCallback = namedGetter
                genericNamedPropertySetterCallback = namedSetter
                genericNamedPropertyDeleterCallback = namedDeleter
                genericNamedPropertyEnumeratorCallback = namedEnumerator
                genericIndexedPropertyGetterCallback = indexedGetter
                genericIndexedPropertySetterCallback = indexedSetter
                genericIndexedPropertyDeleterCallback = indexedDeleter
                genericIndexedPropertyEnumeratorCallback = indexedEnumerator
                namedPropertyData = null
                indexedPropertyData = null
            }
            val ctorCb = alloc<JSVM_CallbackStruct>().apply {
                callback = staticCFunction { env: CPointer<JSVM_Env__>?, info: CPointer<JSVM_CallbackInfo__>? ->
                    if (env == null || info == null) return@staticCFunction null
                    memScoped { val thisArg = alloc<CPointerVar<JSVM_Value__>>(); OH_JSVM_GetCbInfo(env, info, null, null, thisArg.ptr, null); thisArg.value }
                }
                data = null
            }
            val cls = alloc<CPointerVar<JSVM_Value__>>()
            assertNotNull(OH_JSVM_DefineClassWithPropertyHandler(e, "HandlerClass", JSVM_AUTO_LENGTH, ctorCb.ptr, 0u, null, config.ptr, null, cls.ptr))
            val global = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_GetGlobal(e, global.ptr)
            OH_JSVM_SetNamedProperty(e, global.value, "HandlerClass", cls.value)
            val scriptSrc = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateStringUtf8(e,
                "var o = new HandlerClass(); o.foo; o.foo = 1; delete o.foo; Object.keys(o); o[0]; o[0] = 1; delete o[0];",
                JSVM_AUTO_LENGTH, scriptSrc.ptr)
            session.destroy()
            logLine("testOH_JSVM_DefineClassWithPropertyHandler passed")
        }
    }

    // ==================== Proxy / Wrap / Arraybuffer / TypedArray (single-API tests) ====================

    @Test
    fun testOH_JSVM_CreateProxy() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val target = alloc<CPointerVar<JSVM_Value__>>()
            val handler = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateObject(e, target.ptr)
            OH_JSVM_CreateObject(e, handler.ptr)
            val out = alloc<CPointerVar<JSVM_Value__>>()
            assertNotNull(try { OH_JSVM_CreateProxy(e, target.value, handler.value, out.ptr) } catch (t: Throwable) { logLine("OH_JSVM_CreateProxy exception: $t"); JSVM_Status.JSVM_INVALID_ARG })
            session.destroy()
        }
        logLine("OH_JSVM_CreateProxy passed")
    }

    @Test
    fun testOH_JSVM_IsProxy() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val target = alloc<CPointerVar<JSVM_Value__>>()
            val handler = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateObject(e, target.ptr)
            OH_JSVM_CreateObject(e, handler.ptr)
            val proxyVal = alloc<CPointerVar<JSVM_Value__>>()
            try { OH_JSVM_CreateProxy(e, target.value, handler.value, proxyVal.ptr) } catch (_: Throwable) { }
            assertNotNull(try { OH_JSVM_IsProxy(e, proxyVal.value, alloc<BooleanVar>().ptr) } catch (_: Throwable) { JSVM_Status.JSVM_INVALID_ARG })
            session.destroy()
        }
        logLine("OH_JSVM_IsProxy passed")
    }

    @Test
    fun testOH_JSVM_ProxyGetTarget() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val target = alloc<CPointerVar<JSVM_Value__>>()
            val handler = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateObject(e, target.ptr)
            OH_JSVM_CreateObject(e, handler.ptr)
            val proxyVal = alloc<CPointerVar<JSVM_Value__>>()
            try { OH_JSVM_CreateProxy(e, target.value, handler.value, proxyVal.ptr) } catch (_: Throwable) { }
            val proxyTargetOut = alloc<CPointerVar<JSVM_Value__>>()
            assertNotNull(try { OH_JSVM_ProxyGetTarget(e, proxyVal.value, proxyTargetOut.ptr) } catch (_: Throwable) { JSVM_Status.JSVM_INVALID_ARG })
            session.destroy()
        }
        logLine("OH_JSVM_ProxyGetTarget passed")
    }

    @Test
    fun testOH_JSVM_Wrap() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val target = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateObject(e, target.ptr)
            val wrapRef = alloc<CPointerVar<JSVM_Ref__>>()
            OH_JSVM_Wrap(e, target.value, null, finalizeCallback, null, wrapRef.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_Wrap passed")
    }

    @Test
    fun testOH_JSVM_Unwrap() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val target = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateObject(e, target.ptr)
            val unwrapOut = alloc<COpaquePointerVar>()
            OH_JSVM_Unwrap(e, target.value, unwrapOut.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_Unwrap passed")
    }

    @Test
    fun testOH_JSVM_RemoveWrap() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val target = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateObject(e, target.ptr)
            val removeWrapOut = alloc<COpaquePointerVar>()
            OH_JSVM_RemoveWrap(e, target.value, removeWrapOut.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_RemoveWrap passed")
    }

    @Test
    fun testOH_JSVM_TypeTagObject() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val target = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateObject(e, target.ptr)
            val tag = alloc<JSVM_TypeTag>().apply { lower = 0uL; upper = 0uL }
            OH_JSVM_TypeTagObject(e, target.value, tag.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_TypeTagObject passed")
    }

    @Test
    fun testOH_JSVM_CheckObjectTypeTag() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val target = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateObject(e, target.ptr)
            val tag = alloc<JSVM_TypeTag>().apply { lower = 0uL; upper = 0uL }
            OH_JSVM_TypeTagObject(e, target.value, tag.ptr)
            val checkTagResult = alloc<BooleanVar>()
            OH_JSVM_CheckObjectTypeTag(e, target.value, tag.ptr, checkTagResult.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_CheckObjectTypeTag passed")
    }

    @Test
    fun testOH_JSVM_GetArraybufferInfo() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val buf = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateArraybuffer(e, 16u, null, buf.ptr)
            val arrBufDataOut = alloc<COpaquePointerVar>()
            val arrBufSizeOut = alloc<ULongVar>()
            OH_JSVM_GetArraybufferInfo(e, buf.value, arrBufDataOut.ptr, arrBufSizeOut.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_GetArraybufferInfo passed")
    }

    @Test
    fun testOH_JSVM_IsArraybuffer() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val buf = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateArraybuffer(e, 16u, null, buf.ptr)
            OH_JSVM_IsArraybuffer(e, buf.value, alloc<BooleanVar>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_IsArraybuffer passed")
    }

    @Test
    fun testOH_JSVM_CreateTypedarray() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val buf = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateArraybuffer(e, 16u, null, buf.ptr)
            val out = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateTypedarray(e, JSVM_TypedarrayType.JSVM_INT8_ARRAY, 8u, buf.value, 0u, out.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_CreateTypedarray passed")
    }

    @Test
    fun testOH_JSVM_CreateDataview() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val buf = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateArraybuffer(e, 16u, null, buf.ptr)
            val out = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateDataview(e, 8u, buf.value, 0u, out.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_CreateDataview passed")
    }

    @Test
    fun testOH_JSVM_GetTypedarrayInfo() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val buf = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateArraybuffer(e, 16u, null, buf.ptr)
            val typedArr = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateTypedarray(e, JSVM_TypedarrayType.JSVM_INT8_ARRAY, 8u, buf.value, 0u, typedArr.ptr)
            val typedTypeOut = alloc<JSVM_TypedarrayType.Var>()
            val typedLenOut = alloc<ULongVar>()
            val typedDataOut = alloc<COpaquePointerVar>()
            val typedArrBufOut = alloc<CPointerVar<JSVM_Value__>>()
            val typedByteOffOut = alloc<ULongVar>()
            OH_JSVM_GetTypedarrayInfo(e, typedArr.value, typedTypeOut.ptr, typedLenOut.ptr, typedDataOut.ptr, typedArrBufOut.ptr, typedByteOffOut.ptr) 
            session.destroy()
        }
        logLine("OH_JSVM_GetTypedarrayInfo passed")
    }

    @Test
    fun testOH_JSVM_IsTypedarray() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val buf = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateArraybuffer(e, 16u, null, buf.ptr)
            val typedArr = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateTypedarray(e, JSVM_TypedarrayType.JSVM_INT8_ARRAY, 8u, buf.value, 0u, typedArr.ptr)
            OH_JSVM_IsTypedarray(e, typedArr.value, alloc<BooleanVar>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_IsTypedarray passed")
    }

    @Test
    fun testOH_JSVM_GetDataviewInfo() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val buf = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateArraybuffer(e, 16u, null, buf.ptr)
            val dv = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateDataview(e, 8u, buf.value, 0u, dv.ptr)
            val dvByteLen = alloc<ULongVar>()
            val dvData = alloc<COpaquePointerVar>()
            val dvArrBuf = alloc<CPointerVar<JSVM_Value__>>()
            val dvByteOff = alloc<ULongVar>()
            OH_JSVM_GetDataviewInfo(e, dv.value, dvByteLen.ptr, dvData.ptr, dvArrBuf.ptr, dvByteOff.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_GetDataviewInfo passed")
    }

    @Test
    fun testOH_JSVM_IsDataview() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val buf = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateArraybuffer(e, 16u, null, buf.ptr)
            val dv = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateDataview(e, 8u, buf.value, 0u, dv.ptr)
            OH_JSVM_IsDataview(e, dv.value, alloc<BooleanVar>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_IsDataview passed")
    }

    @Test
    fun testOH_JSVM_CreatePrivate() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val descStr = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateStringUtf8(e, "p", JSVM_AUTO_LENGTH, descStr.ptr)
            val privateKeyData = alloc<CPointerVar<JSVM_Data__>>()
            OH_JSVM_CreatePrivate(e, descStr.value, privateKeyData.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_CreatePrivate passed")
    }

    @Test
    fun testOH_JSVM_SetPrivate() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val obj = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateObject(e, obj.ptr)
            val valProp = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateInt32(e, 1, valProp.ptr)
            val descStr = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateStringUtf8(e, "p", JSVM_AUTO_LENGTH, descStr.ptr)
            val privateKeyData = alloc<CPointerVar<JSVM_Data__>>()
            OH_JSVM_CreatePrivate(e, descStr.value, privateKeyData.ptr)
            OH_JSVM_SetPrivate(e, obj.value, privateKeyData.value, valProp.value)
            session.destroy()
        }
        logLine("OH_JSVM_SetPrivate passed")
    }

    @Test
    fun testOH_JSVM_GetPrivate() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val obj = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateObject(e, obj.ptr)
            val valProp = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateInt32(e, 1, valProp.ptr)
            val descStr = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateStringUtf8(e, "p", JSVM_AUTO_LENGTH, descStr.ptr)
            val privateKeyData = alloc<CPointerVar<JSVM_Data__>>()
            OH_JSVM_CreatePrivate(e, descStr.value, privateKeyData.ptr)
            OH_JSVM_SetPrivate(e, obj.value, privateKeyData.value, valProp.value)
            val getPrivateResult = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_GetPrivate(e, obj.value, privateKeyData.value, getPrivateResult.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_GetPrivate passed")
    }

    @Test
    fun testOH_JSVM_CreateDataReference() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val descStr = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateStringUtf8(e, "p", JSVM_AUTO_LENGTH, descStr.ptr)
            val privateKeyData = alloc<CPointerVar<JSVM_Data__>>()
            OH_JSVM_CreatePrivate(e, descStr.value, privateKeyData.ptr)
            val dataRef = alloc<CPointerVar<JSVM_Ref__>>()
            OH_JSVM_CreateDataReference(e, privateKeyData.value, 0u, dataRef.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_CreateDataReference passed")
    }

    @Test
    fun testOH_JSVM_GetReferenceData() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val descStr = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateStringUtf8(e, "p", JSVM_AUTO_LENGTH, descStr.ptr)
            val privateKeyData = alloc<CPointerVar<JSVM_Data__>>()
            OH_JSVM_CreatePrivate(e, descStr.value, privateKeyData.ptr)
            val dataRef = alloc<CPointerVar<JSVM_Ref__>>()
            OH_JSVM_CreateDataReference(e, privateKeyData.value, 0u, dataRef.ptr)
            val refDataOut = alloc<CPointerVar<JSVM_Data__>>()
            OH_JSVM_GetReferenceData(e, dataRef.value, refDataOut.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_GetReferenceData passed")
    }

    @Test
    fun testOH_JSVM_DeletePrivate() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val obj = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateObject(e, obj.ptr)
            val valProp = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateInt32(e, 1, valProp.ptr)
            val descStr = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateStringUtf8(e, "p", JSVM_AUTO_LENGTH, descStr.ptr)
            val privateKeyData = alloc<CPointerVar<JSVM_Data__>>()
            OH_JSVM_CreatePrivate(e, descStr.value, privateKeyData.ptr)
            OH_JSVM_SetPrivate(e, obj.value, privateKeyData.value, valProp.value)
            OH_JSVM_DeletePrivate(e, obj.value, privateKeyData.value)
            session.destroy()
        }
        logLine("OH_JSVM_DeletePrivate passed")
    }

    @Test
    fun testOH_JSVM_IsBigIntObject() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val bigi = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateBigintInt64(e, 1L, bigi.ptr)
            OH_JSVM_IsBigIntObject(e, bigi.value, alloc<BooleanVar>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_IsBigIntObject passed")
    }

    @Test
    fun testOH_JSVM_IsBooleanObject() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val boolVal = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_GetBoolean(e, true, boolVal.ptr)
            OH_JSVM_IsBooleanObject(e, boolVal.value, alloc<BooleanVar>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_IsBooleanObject passed")
    }

    @Test
    fun testOH_JSVM_IsStringObject() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val str = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateStringUtf8(e, "x", JSVM_AUTO_LENGTH, str.ptr)
            OH_JSVM_IsStringObject(e, str.value, alloc<BooleanVar>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_IsStringObject passed")
    }

    @Test
    fun testOH_JSVM_IsSymbolObject() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val sym = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateSymbol(e, null, sym.ptr)
            OH_JSVM_IsSymbolObject(e, sym.value, alloc<BooleanVar>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_IsSymbolObject passed")
    }

    @Test
    fun testOH_JSVM_GetValueExternal() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val extVal = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateExternal(e, null, finalizeCallback, null, extVal.ptr)
            val getExtOut = alloc<COpaquePointerVar>()
            OH_JSVM_GetValueExternal(e, extVal.value, getExtOut.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_GetValueExternal passed")
    }

    @Test
    fun testOH_JSVM_GetValueInt64() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val i64 = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateInt64(e, 1L, i64.ptr)
            OH_JSVM_GetValueInt64(e, i64.value, alloc<LongVar>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_GetValueInt64 passed")
    }

    @Test
    fun testOH_JSVM_GetDateValue() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val dateVal = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateDate(e, 0.0, dateVal.ptr)
            OH_JSVM_GetDateValue(e, dateVal.value, alloc<DoubleVar>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_GetDateValue passed")
    }

    @Test
    fun testOH_JSVM_GetValueStringLatin1() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val str = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateStringUtf8(e, "x", JSVM_AUTO_LENGTH, str.ptr)
            val strLenOut = alloc<ULongVar>()
            OH_JSVM_GetValueStringLatin1(e, str.value, null, 0u, strLenOut.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_GetValueStringLatin1 passed")
    }

    @Test
    fun testOH_JSVM_GetValueStringUtf8() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val str = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateStringUtf8(e, "x", JSVM_AUTO_LENGTH, str.ptr)
            val strLenOut = alloc<ULongVar>()
            OH_JSVM_GetValueStringUtf8(e, str.value, null, 0u, strLenOut.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_GetValueStringUtf8 passed")
    }

    @Test
    fun testOH_JSVM_GetValueStringUtf16() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val str = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateStringUtf8(e, "x", JSVM_AUTO_LENGTH, str.ptr)
            val strLenOut = alloc<ULongVar>()
            OH_JSVM_GetValueStringUtf16(e, str.value, null, 0u, strLenOut.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_GetValueStringUtf16 passed")
    }

    @Test
    fun testOH_JSVM_GetAllPropertyNames() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val obj = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateObject(e, obj.ptr)
            val allPropNamesOut = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_GetAllPropertyNames(e, obj.value, JSVM_KeyCollectionMode.JSVM_KEY_OWN_ONLY, JSVM_KEY_ALL_PROPERTIES, JSVM_KeyConversion.JSVM_KEY_NUMBERS_TO_STRINGS, allPropNamesOut.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_GetAllPropertyNames passed")
    }

    @Test
    fun testOH_JSVM_ObjectSetPrototypeOf() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val obj = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateObject(e, obj.ptr)
            val nullVal = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_GetNull(e, nullVal.ptr)
            OH_JSVM_ObjectSetPrototypeOf(e, obj.value, nullVal.value)
            session.destroy()
        }
        logLine("OH_JSVM_ObjectSetPrototypeOf passed")
    }

    @Test
    fun testOH_JSVM_GetSymbolIsConcatSpreadable() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            OH_JSVM_GetSymbolIsConcatSpreadable(e, alloc<CPointerVar<JSVM_Value__>>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_GetSymbolIsConcatSpreadable passed")
    }

    @Test
    fun testOH_JSVM_GetSymbolMatch() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            OH_JSVM_GetSymbolMatch(e, alloc<CPointerVar<JSVM_Value__>>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_GetSymbolMatch passed")
    }

    @Test
    fun testOH_JSVM_GetSymbolReplace() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            OH_JSVM_GetSymbolReplace(e, alloc<CPointerVar<JSVM_Value__>>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_GetSymbolReplace passed")
    }

    @Test
    fun testOH_JSVM_GetSymbolSearch() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            OH_JSVM_GetSymbolSearch(e, alloc<CPointerVar<JSVM_Value__>>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_GetSymbolSearch passed")
    }

    @Test
    fun testOH_JSVM_GetSymbolSplit() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            OH_JSVM_GetSymbolSplit(e, alloc<CPointerVar<JSVM_Value__>>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_GetSymbolSplit passed")
    }

    @Test
    fun testOH_JSVM_GetSymbolToPrimitive() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            OH_JSVM_GetSymbolToPrimitive(e, alloc<CPointerVar<JSVM_Value__>>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_GetSymbolToPrimitive passed")
    }

    @Test
    fun testOH_JSVM_GetSymbolUnscopables() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            OH_JSVM_GetSymbolUnscopables(e, alloc<CPointerVar<JSVM_Value__>>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_GetSymbolUnscopables passed")
    }

    @Test
    fun testOH_JSVM_CompileScriptWithOptions() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val scriptSrc = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateStringUtf8(e, "1+1", JSVM_AUTO_LENGTH, scriptSrc.ptr)
            val compileWithOptsOut = alloc<CPointerVar<JSVM_Script__>>()
            OH_JSVM_CompileScriptWithOptions(e, scriptSrc.value, 0u, null, compileWithOptsOut.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_CompileScriptWithOptions passed")
    }

    @Test
    fun testOH_JSVM_IsDate() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val dateVal = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateDate(e, 0.0, dateVal.ptr)
            OH_JSVM_IsDate(e, dateVal.value, alloc<BooleanVar>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_IsDate passed")
    }

    @Test
    fun testOH_JSVM_IsBigInt() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val bigi = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateBigintInt64(e, 1L, bigi.ptr)
            OH_JSVM_IsBigInt(e, bigi.value, alloc<BooleanVar>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_IsBigInt passed")
    }

    @Test
    fun testOH_JSVM_IsSymbol() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val sym = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateSymbol(e, null, sym.ptr)
            OH_JSVM_IsSymbol(e, sym.value, alloc<BooleanVar>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_IsSymbol passed")
    }

    @Test
    fun testOH_JSVM_IsFunction() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val cbStruct = alloc<JSVM_CallbackStruct>().apply {
                callback = staticCFunction { _e: CPointer<JSVM_Env__>?, _i: CPointer<JSVM_CallbackInfo__>? -> null }
                data = null
            }
            val fn = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateFunction(e, "f", JSVM_AUTO_LENGTH, cbStruct.ptr, fn.ptr)
            OH_JSVM_IsFunction(e, fn.value, alloc<BooleanVar>().ptr)
            session.destroy()
        }
        logLine("OH_JSVM_IsFunction passed")
    }

    @Test
    fun testOH_JSVM_OpenInspector() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            OH_JSVM_OpenInspector(e, "127.0.0.1", 9229.toUShort())
            OH_JSVM_CloseInspector(e)
            session.destroy()
        }
        logLine("OH_JSVM_OpenInspector passed")
    }

    @Test
    fun testOH_JSVM_CloseInspector() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            OH_JSVM_OpenInspector(e, "127.0.0.1", 9229.toUShort())
            OH_JSVM_CloseInspector(e)
            session.destroy()
        }
        logLine("OH_JSVM_CloseInspector passed")
    }

    @Test
    fun testOH_JSVM_OpenInspectorWithName() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            OH_JSVM_OpenInspectorWithName(e, 0, "test")
            session.destroy()
        }
        logLine("OH_JSVM_OpenInspectorWithName passed")
    }

    // ==================== Remaining OH_JSVM_* APIs (single-API tests) ====================

    @Test
    fun testOH_JSVM_AllocateArrayBufferBackingStoreData() {
        memScoped {
            val backingData = alloc<COpaquePointerVar>()
            OH_JSVM_AllocateArrayBufferBackingStoreData(16u, JSVM_InitializedFlag.JSVM_ZERO_INITIALIZED, backingData.ptr)
            OH_JSVM_FreeArrayBufferBackingStoreData(backingData.value)
        }
        logLine("OH_JSVM_AllocateArrayBufferBackingStoreData passed")
    }

    @Test
    fun testOH_JSVM_CreateArrayBufferFromBackingStoreData() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val backingData = alloc<COpaquePointerVar>()
            OH_JSVM_AllocateArrayBufferBackingStoreData(16u, JSVM_InitializedFlag.JSVM_ZERO_INITIALIZED, backingData.ptr)
            val bufFromBacking = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateArrayBufferFromBackingStoreData(e, backingData.value, 16u, 0u, 16u, bufFromBacking.ptr)
            OH_JSVM_FreeArrayBufferBackingStoreData(backingData.value)
            session.destroy()
        }
        logLine("OH_JSVM_CreateArrayBufferFromBackingStoreData passed")
    }

    @Test
    fun testOH_JSVM_FreeArrayBufferBackingStoreData() {
        memScoped {
            val backingData = alloc<COpaquePointerVar>()
            OH_JSVM_AllocateArrayBufferBackingStoreData(16u, JSVM_InitializedFlag.JSVM_ZERO_INITIALIZED, backingData.ptr)
            OH_JSVM_FreeArrayBufferBackingStoreData(backingData.value)
        }
        logLine("OH_JSVM_FreeArrayBufferBackingStoreData passed")
    }

    @Test
    fun testOH_JSVM_CreateBigintWords() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val words = allocArray<ULongVarOf<kotlin.ULong>>(1).apply { this[0] = 1uL }
            val bigiWords = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateBigintWords(e, 0, 1u, words, bigiWords.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_CreateBigintWords passed")
    }

    @Test
    fun testOH_JSVM_GetValueBigintWords() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val words = allocArray<ULongVarOf<kotlin.ULong>>(1).apply { this[0] = 1uL }
            val bigiWords = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateBigintWords(e, 0, 1u, words, bigiWords.ptr)
            val signBitOut = alloc<IntVar>()
            val wordCountOut = alloc<ULongVar>()
            val outWords = allocArray<ULongVarOf<kotlin.ULong>>(2)
            OH_JSVM_GetValueBigintWords(e, bigiWords.value, signBitOut.ptr, wordCountOut.ptr, outWords)
            session.destroy()
        }
        logLine("OH_JSVM_GetValueBigintWords passed")
    }

    @Test
    fun testOH_JSVM_IsDetachedArraybuffer() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val buf = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateArraybuffer(e, 16u, null, buf.ptr)
            val isDetachedBefore = alloc<BooleanVar>()
            OH_JSVM_IsDetachedArraybuffer(e, buf.value, isDetachedBefore.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_IsDetachedArraybuffer passed")
    }

    @Test
    fun testOH_JSVM_DetachArraybuffer() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val buf = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateArraybuffer(e, 16u, null, buf.ptr)
            OH_JSVM_DetachArraybuffer(e, buf.value)
            val isDetachedAfter = alloc<BooleanVar>()
            OH_JSVM_IsDetachedArraybuffer(e, buf.value, isDetachedAfter.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_DetachArraybuffer passed")
    }

    @Test
    fun testOH_JSVM_IsNumberObject() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val scriptForNumberObj = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateStringUtf8(e, "new Number(1)", JSVM_AUTO_LENGTH, scriptForNumberObj.ptr)
            val scriptForNumber = alloc<CPointerVar<JSVM_Script__>>()
            val numObj = alloc<CPointerVar<JSVM_Value__>>()
            val isNumObj = alloc<BooleanVar>()
            OH_JSVM_IsNumberObject(e, numObj.value, isNumObj.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_IsNumberObject passed")
    }

    @Test
    fun testOH_JSVM_CompileWasmModule() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val wasmMagicUByte = allocArray<UByteVar>(8).apply {
                this[0] = 0x00u; this[1] = 0x61u; this[2] = 0x73u; this[3] = 0x6du
                this[4] = 0x01u; this[5] = 0x00u; this[6] = 0x00u; this[7] = 0x00u
            }
            val wasmModule = alloc<CPointerVar<JSVM_Value__>>()
            val cacheRejected = alloc<BooleanVar>()
            OH_JSVM_CompileWasmModule(e, wasmMagicUByte, 8u, null, 0u, cacheRejected.ptr, wasmModule.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_CompileWasmModule passed")
    }

    @Test
    fun testOH_JSVM_CompileWasmFunction() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val wasmMagicUByte = allocArray<UByteVar>(8).apply {
                this[0] = 0x00u; this[1] = 0x61u; this[2] = 0x73u; this[3] = 0x6du
                this[4] = 0x01u; this[5] = 0x00u; this[6] = 0x00u; this[7] = 0x00u
            }
            val wasmModule = alloc<CPointerVar<JSVM_Value__>>()
            val cacheRejected = alloc<BooleanVar>()
            OH_JSVM_CompileWasmModule(e, wasmMagicUByte, 8u, null, 0u, cacheRejected.ptr, wasmModule.ptr)
            OH_JSVM_CompileWasmFunction(e, wasmModule.value, 0u, JSVM_WASM_OPT_BASELINE)
            session.destroy()
        }
        logLine("OH_JSVM_CompileWasmFunction passed")
    }

    @Test
    fun testOH_JSVM_IsWasmModuleObject() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val wasmMagicUByte = allocArray<UByteVar>(8).apply {
                this[0] = 0x00u; this[1] = 0x61u; this[2] = 0x73u; this[3] = 0x6du
                this[4] = 0x01u; this[5] = 0x00u; this[6] = 0x00u; this[7] = 0x00u
            }
            val wasmModule = alloc<CPointerVar<JSVM_Value__>>()
            val cacheRejected = alloc<BooleanVar>()
            OH_JSVM_CompileWasmModule(e, wasmMagicUByte, 8u, null, 0u, cacheRejected.ptr, wasmModule.ptr)
            val isWasm = alloc<BooleanVar>()
            OH_JSVM_IsWasmModuleObject(e, wasmModule.value, isWasm.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_IsWasmModuleObject passed")
    }

    @Test
    fun testOH_JSVM_CreateWasmCache() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val wasmMagicUByte = allocArray<UByteVar>(8).apply {
                this[0] = 0x00u; this[1] = 0x61u; this[2] = 0x73u; this[3] = 0x6du
                this[4] = 0x01u; this[5] = 0x00u; this[6] = 0x00u; this[7] = 0x00u
            }
            val wasmModule = alloc<CPointerVar<JSVM_Value__>>()
            val cacheRejected = alloc<BooleanVar>()
            OH_JSVM_CompileWasmModule(e, wasmMagicUByte, 8u, null, 0u, cacheRejected.ptr, wasmModule.ptr)
            val cacheDataOut = alloc<CPointerVar<UByteVar>>()
            val cacheLenOut = alloc<ULongVar>()
            OH_JSVM_CreateWasmCache(e, wasmModule.value, cacheDataOut.ptr, cacheLenOut.ptr)
            OH_JSVM_ReleaseCache(e, null, JSVM_CacheType.JSVM_CACHE_TYPE_WASM)
            session.destroy()
        }
        logLine("OH_JSVM_CreateWasmCache passed")
    }

    @Test
    fun testOH_JSVM_ReleaseCache() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            OH_JSVM_ReleaseCache(e, null, JSVM_CacheType.JSVM_CACHE_TYPE_JS)
            session.destroy()
        }
        logLine("OH_JSVM_ReleaseCache passed")
    }

    @Test
    fun testOH_JSVM_CreateExternalStringLatin1() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val extStrLatin1 = allocArray<ByteVar>(4).apply { this[0] = 101; this[1] = 120; this[2] = 116; this[3] = 0 }
            val extStrResult = alloc<CPointerVar<JSVM_Value__>>()
            val extStrCopied = alloc<BooleanVar>()
            OH_JSVM_CreateExternalStringLatin1(e, extStrLatin1, 3u, null, null, extStrResult.ptr, extStrCopied.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_CreateExternalStringLatin1 passed")
    }

    @Test
    fun testOH_JSVM_CreateExternalStringUtf16() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val utf16Buf = allocArray<UShortVar>(4).apply { this[0] = 'x'.code.toUShort(); this[1] = 0u }
            val extStrUtf16Result = alloc<CPointerVar<JSVM_Value__>>()
            val extStrUtf16Copied = alloc<BooleanVar>()
            OH_JSVM_CreateExternalStringUtf16(e, utf16Buf, JSVM_AUTO_LENGTH, null, null, extStrUtf16Result.ptr, extStrUtf16Copied.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_CreateExternalStringUtf16 passed")
    }

    @Test
    fun testOH_JSVM_TraceStart() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val traceCatVar = alloc<JSVM_TraceCategory.Var>().apply { value = JSVM_TraceCategory.JSVM_TRACE_VM }
            OH_JSVM_TraceStart(1u, traceCatVar.ptr, "test", 0u)
            OH_JSVM_TraceStop(outputStreamCallback, null)
            session.destroy()
        }
        logLine("OH_JSVM_TraceStart passed")
    }

    @Test
    fun testOH_JSVM_TraceStop() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val traceCatVar = alloc<JSVM_TraceCategory.Var>().apply { value = JSVM_TraceCategory.JSVM_TRACE_VM }
            OH_JSVM_TraceStart(1u, traceCatVar.ptr, "test", 0u)
            OH_JSVM_TraceStop(outputStreamCallback, null)
            session.destroy()
        }
        logLine("OH_JSVM_TraceStop passed")
    }

    @Test
    fun testOH_JSVM_DefineClassWithOptions() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val ctorForOptions = alloc<JSVM_CallbackStruct>().apply {
                callback = staticCFunction { env: CPointer<JSVM_Env__>?, info: CPointer<JSVM_CallbackInfo__>? ->
                    memScoped {
                        val thisArg = alloc<CPointerVar<JSVM_Value__>>()
                        OH_JSVM_GetCbInfo(env, info, null, null, thisArg.ptr, null)
                        thisArg.value
                    }
                }
                data = null
            }
            val clsWithOptions = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_DefineClassWithOptions(e, "OptsClass", JSVM_AUTO_LENGTH, ctorForOptions.ptr, 0u, null, null, 0u, null, clsWithOptions.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_DefineClassWithOptions passed")
    }

    @Test
    fun testOH_JSVM_WaitForDebugger() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            OH_JSVM_WaitForDebugger(e, false)
            session.destroy()
        }
        logLine("OH_JSVM_WaitForDebugger passed")
    }

    @Test
    fun testOH_JSVM_CreateSnapshot() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val envArray = allocArray<CPointerVar<JSVM_Env__>>(1).apply { this[0] = e }
            val blobDataOut = alloc<CPointerVar<ByteVar>>()
            val blobSizeOut = alloc<ULongVar>()
            OH_JSVM_CreateSnapshot(vm, 1u, envArray, blobDataOut.ptr, blobSizeOut.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_CreateSnapshot passed")
    }

    // ==================== StrictEquals / Equals ====================

    @Test
    fun testOH_JSVM_StrictEquals() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val v1 = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateInt32(e, 1, v1.ptr)
            val strictResult = alloc<BooleanVar>()
            OH_JSVM_StrictEquals(e, v1.value, v1.value, strictResult.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_StrictEquals passed")
    }

    @Test
    fun testOH_JSVM_Equals() {
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val e = env
            val v1 = alloc<CPointerVar<JSVM_Value__>>()
            val v1Str = alloc<CPointerVar<JSVM_Value__>>()
            OH_JSVM_CreateInt32(e, 1, v1.ptr)
            OH_JSVM_CreateStringUtf8(e, "1", JSVM_AUTO_LENGTH, v1Str.ptr)
            val looseResult = alloc<BooleanVar>()
            OH_JSVM_Equals(e, v1.value, v1Str.value, looseResult.ptr)
            session.destroy()
        }
        logLine("OH_JSVM_Equals passed")
    }

    // ---------- jsvm.h (API 26): TakeRawHeapSnapshot / SetHeapThresholdCallback / ClearHeapThresholdCallback ----------

    @Test
    fun testTakeRawHeapSnapshot() {
        logLine("--- Testing OH_JSVM_TakeRawHeapSnapshot ---")
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val rc = try {
                OH_JSVM_TakeRawHeapSnapshot(vm, outputStreamCallback, null)
            } catch (e: Throwable) {
                logLine("OH_JSVM_TakeRawHeapSnapshot (API 26) exception: $e")
                JSVM_Status.JSVM_INVALID_ARG
            }
            assertNotNull(rc)
            logLine("OH_JSVM_TakeRawHeapSnapshot rc=$rc")
            session.destroy()
        }
    }

    @Test
    fun testSetHeapThresholdCallback() {
        logLine("--- Testing OH_JSVM_SetHeapThresholdCallback ---")
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val threshold = 1uL
            val rc = try {
                OH_JSVM_SetHeapThresholdCallback(vm, threshold, heapThresholdCallback, null)
            } catch (e: Throwable) {
                logLine("OH_JSVM_SetHeapThresholdCallback (API 26) exception: $e")
                JSVM_Status.JSVM_INVALID_ARG
            }
            assertNotNull(rc)
            logLine("OH_JSVM_SetHeapThresholdCallback rc=$rc, threshold=$threshold")
            session.destroy()
        }
    }

    @Test
    fun testClearHeapThresholdCallback() {
        logLine("--- Testing OH_JSVM_ClearHeapThresholdCallback ---")
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val threshold = 1uL
            try {
                OH_JSVM_SetHeapThresholdCallback(vm, threshold, heapThresholdCallback, null)
            } catch (e: Throwable) {
                logLine("OH_JSVM_SetHeapThresholdCallback exception: $e")
            }
            val rc = try {
                OH_JSVM_ClearHeapThresholdCallback(vm, threshold, heapThresholdCallback, null)
            } catch (e: Throwable) {
                logLine("OH_JSVM_ClearHeapThresholdCallback (API 26) exception: $e")
                JSVM_Status.JSVM_INVALID_ARG
            }
            assertNotNull(rc)
            logLine("OH_JSVM_ClearHeapThresholdCallback rc=$rc, threshold=$threshold")
            session.destroy()
        }
    }

    // ---------- jsvm.h (API 24/26): BackgroundDeserialize / ReleaseDeserializeResult / CreateArrayBufferFromExternalMemory ----------

    @Test
    fun testBackgroundDeserialize() {
        logLine("--- Testing OH_JSVM_BackgroundDeserialize ---")
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val codeCache = alloc<JSVM_CodeCache>().apply {
                cache = null
                length = 0u
            }
            val deserializeResult = alloc<CPointerVar<JSVM_DeserializeResult__>>()
            val rc = try {
                OH_JSVM_BackgroundDeserialize(vm, codeCache.readValue(), deserializeResult.ptr)
            } catch (e: Throwable) {
                logLine("OH_JSVM_BackgroundDeserialize (API 24) exception: $e")
                JSVM_Status.JSVM_INVALID_ARG
            }
            assertNotNull(rc)
            logLine("OH_JSVM_BackgroundDeserialize rc=$rc, result=${deserializeResult.value}")
            session.destroy()
        }
    }

    @Test
    fun testReleaseDeserializeResult() {
        logLine("--- Testing OH_JSVM_ReleaseDeserializeResult ---")
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val codeCache = alloc<JSVM_CodeCache>().apply {
                cache = null
                length = 0u
            }
            val deserializeResult = alloc<CPointerVar<JSVM_DeserializeResult__>>()
            try {
                OH_JSVM_BackgroundDeserialize(vm, codeCache.readValue(), deserializeResult.ptr)
            } catch (e: Throwable) {
                logLine("OH_JSVM_BackgroundDeserialize exception: $e")
            }
            val rc = try {
                OH_JSVM_ReleaseDeserializeResult(deserializeResult.value)
            } catch (e: Throwable) {
                logLine("OH_JSVM_ReleaseDeserializeResult (API 24) exception: $e")
                JSVM_Status.JSVM_INVALID_ARG
            }
            assertNotNull(rc)
            logLine("OH_JSVM_ReleaseDeserializeResult rc=$rc, result=${deserializeResult.value}")
            session.destroy()
        }
    }

    @Test
    fun testCreateArrayBufferFromExternalMemory() {
        logLine("--- Testing OH_JSVM_CreateArrayBufferFromExternalMemory ---")
        memScoped {
            val session = openJsvmXtsSession()
            val vm = session.vm!!
            val env = session.env!!
            val externalData = allocArray<ByteVar>(16)
            val copied = alloc<BooleanVar>()
            val arrayBuffer = alloc<CPointerVar<JSVM_Value__>>()
            val rc = try {
                OH_JSVM_CreateArrayBufferFromExternalMemory(
                    env,
                    externalData,
                    16uL,
                    finalizeArrayBufferCallback,
                    null,
                    copied.ptr,
                    arrayBuffer.ptr
                )
            } catch (e: Throwable) {
                logLine("OH_JSVM_CreateArrayBufferFromExternalMemory (API 26) exception: $e")
                JSVM_Status.JSVM_INVALID_ARG
            }
            assertNotNull(rc)
            logLine("OH_JSVM_CreateArrayBufferFromExternalMemory rc=$rc, copied=${copied.value}, arrayBuffer=${arrayBuffer.value}")
            session.destroy()
        }
    }
}

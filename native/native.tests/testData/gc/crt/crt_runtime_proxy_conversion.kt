// KIND: STANDALONE
// DISABLE_NATIVE: gcType=NOOP
// -opt in FREE_COMPILER_ARGS conflicts with the -g that DEBUG mode adds.
// DISABLE_NATIVE: optimizationMode=DEBUG
// DISABLE_NATIVE: optimizationMode=NO
// WITH_PLATFORM_LIBS
// REQUIRES_OHOS_API: 23
// FREE_COMPILER_ARGS: -opt -opt-in=kotlin.native.runtime.NativeRuntimeApi,kotlin.experimental.ExperimentalNativeApi,kotlin.native.internal.InternalForKotlinNative,kotlinx.cinterop.ExperimentalForeignApi -Xallocator=crt -Xbinary=gc=cmc -Xbinary=runtimeAssertionsMode=panic -Xllvm-lto-passes=internalize<preserve-gv=ThrowCharacterCodingException;preserve-gv=Kotlin_Debugging_isThreadStateRunnable>,globaldce,lto<O3>

// Preserve the two observer targets through LTO so linker wrapping sees real runtime calls.

// MODULE: cinterop
// FILE: proxyConversion.def
package = proxyconversion
language = C
headers = proxyConversion.h
linkerOpts = --wrap=ThrowCharacterCodingException --wrap=dlsym

// FILE: proxyConversion.h
int safeConversionExceptionCount();
int criticalScopeOpenCount();

// FILE: proxyConversion.cpp
#include <cstdlib>
#include <cstdio>
#include <cstring>

extern "C" bool Kotlin_Debugging_isThreadStateRunnable();
extern "C" void throwCharacterCodingException()
        __asm__("__real_ThrowCharacterCodingException");
extern "C" void* __real_dlsym(void*, const char*);

namespace {
using OpenScope = int (*)(void*, void**);
using CloseScope = int (*)(void*, void*);
OpenScope openScope = nullptr;
CloseScope closeScope = nullptr;
thread_local int criticalDepth = 0;
int openedScopes = 0;
int safeThrows = 0;

int observeOpenScope(void* env, void** scope) {
    int status = openScope(env, scope);
    if (status == 0) {
        ++criticalDepth;
        ++openedScopes;
    }
    return status;
}

int observeCloseScope(void* env, void* scope) {
    int status = closeScope(env, scope);
    if (status == 0) {
        --criticalDepth;
    }
    return status;
}
}

extern "C" void* __wrap_dlsym(void* library, const char* name) {
    void* symbol = __real_dlsym(library, name);
    if (symbol && std::strcmp(name, "napi_open_critical_scope") == 0) {
        openScope = reinterpret_cast<OpenScope>(symbol);
        return reinterpret_cast<void*>(&observeOpenScope);
    }
    if (symbol && std::strcmp(name, "napi_close_critical_scope") == 0) {
        closeScope = reinterpret_cast<CloseScope>(symbol);
        return reinterpret_cast<void*>(&observeCloseScope);
    }
    return symbol;
}

extern "C" int safeConversionExceptionCount() { return safeThrows; }
extern "C" int criticalScopeOpenCount() { return openedScopes; }

// The exception entry stub can restore Runnable while a critical scope is still open.
// Observe the real NAPI scope depth as well as the Kotlin thread state.
extern "C" [[noreturn]] void __wrap_ThrowCharacterCodingException() {
    if (criticalDepth != 0) {
        std::fputs("Checked conversion threw inside a NAPI critical scope\n", stderr);
        std::fflush(stderr);
        std::abort();
    }
    if (!Kotlin_Debugging_isThreadStateRunnable()) {
        std::fputs("Checked conversion threw while the Kotlin thread was Native\n", stderr);
        std::fflush(stderr);
        std::abort();
    }
    ++safeThrows;
    throwCharacterCodingException();
    __builtin_unreachable();
}

// MODULE: main(cinterop)
// FILE: main.kt

@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlin.native.runtime.NativeRuntimeApi::class)

package crt.runtime.proxyconversion

import kotlinx.cinterop.*
import proxyconversion.*
import platform.ArkTS.ArkTS_Napi_NativeModule.*
import platform.posix.dlopen
import platform.posix.dlsym
import platform.posix.dlerror
import platform.posix.RTLD_NOW
import kotlin.native.internal.GCUnsafeCall
import kotlin.native.runtime.GC
import kotlin.native.runtime.StringProxyConfig
import kotlin.test.*

@GCUnsafeCall("Kotlin_ArkTS_initialize")
private external fun initializeArkTS()

@GCUnsafeCall("Kotlin_ArkTS_isGetBufferStringApiAvailable")
private external fun proxyApiAvailable(): Boolean

@GCUnsafeCall("_ZN3hmm14IsKStringProxyEPK9ObjHeader")
private external fun isStringProxy(value: String): Boolean

@Test
fun checkedProxyConversionLeavesCriticalScopeBeforeThrowing() = memScoped {
    val library = checkNotNull(dlopen("libark_interop.z.so", RTLD_NOW)) {
        dlerror()?.toKString() ?: "Cannot load Ark engine"
    }
    val createEngine = checkNotNull(dlsym(library, "ARKTS_CreateEngine")).reinterpret<CFunction<() -> COpaquePointer?>>()
    val getEnvironment = checkNotNull(dlsym(library, "ARKTS_GetNAPIEnv")).reinterpret<CFunction<(COpaquePointer?) -> napi_env?>>()
    val engine = checkNotNull(createEngine()) { "Cannot create Ark engine" }
    val env = checkNotNull(getEnvironment(engine))
    val loop = alloc<COpaquePointerVar>().apply { value = null }
    assertEquals(napi_ok, napi_get_uv_event_loop(env, loop.ptr.reinterpret()), "get Ark event loop")
    val runLoop = checkNotNull(dlsym(library, "uv_run")).reinterpret<CFunction<(COpaquePointer?, Int) -> Int>>()
    fun drainTasks() { runLoop(loop.value, 2) } // UV_RUN_NOWAIT
    initializeArkTS()
    assertTrue(proxyApiAvailable())
    StringProxyConfig.isArkToKotlinEnabled = true
    StringProxyConfig.minArkStringLength = 1
    val scope = alloc<napi_handle_scopeVar>().apply { value = null }
    assertEquals(napi_ok, napi_open_handle_scope(env, scope.ptr), "open NAPI handle scope")
    fun proxy(text: String): String {
        val value = alloc<napi_valueVar>().apply { value = null }
        text.toCharArray().usePinned { chars ->
            assertEquals(napi_ok, napi_create_string_utf16(env, chars.addressOf(0).reinterpret(), text.length.convert(), value.ptr))
        }
        val result = getStringFromValue(env.rawValue, value.value!!.rawValue)
        assertTrue(isStringProxy(result), "Expected the ArkTS String proxy path")
        return result
    }
    repeat(32) {
        for (malformed in listOf("\u4E2D\uD800", "\u4E2D\uDC00", "\uD800\u4E2D")) {
            val value = proxy(malformed)
            assertFailsWith<CharacterCodingException> { value.encodeToByteArray(throwOnInvalidSequence = true) }
            // A subsequent collection and NAPI operation require the scope and Runnable state to be restored.
            GC.collect()
            val valid = proxy("\u4E2D\uD83D\uDE00")
            assertContentEquals("\u4E2D\uD83D\uDE00".encodeToByteArray(), valid.encodeToByteArray(throwOnInvalidSequence = true))
            assertTrue(valid.encodeToByteArray(3, 3, true).isEmpty())
            assertFailsWith<CharacterCodingException> { valid.encodeToByteArray(1, 2, true) }
        }
    }
    assertTrue(criticalScopeOpenCount() > 0, "Real NAPI critical scopes must be observed")
    assertEquals(192, safeConversionExceptionCount(), "Every checked conversion must leave the critical scope and restore Runnable state")
    assertEquals(napi_ok, napi_close_handle_scope(env, scope.value), "close NAPI handle scope")
}

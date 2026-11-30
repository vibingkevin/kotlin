/*
 * Copyright 2010-2022 JetBrains s.r.o. Use of this source code is governed by the Apache 2.0 license
 * that can be found in the LICENSE file.
 */

#ifndef RUNTIME_EXCEPTIONS_H
#define RUNTIME_EXCEPTIONS_H

#include "Types.h"
#include "KString.h"

#ifdef __cplusplus
extern "C" {
#endif

// Throws arbitrary exception.
void RUNTIME_NORETURN ThrowException(KRef exception);

void SetKonanTerminateHandler();

void RUNTIME_NORETURN HandleCurrentExceptionWhenLeavingKotlinCode();

RUNTIME_NOTHROW OBJ_GETTER(Kotlin_getExceptionObject, void* holder);

// The functions below are implemented in Kotlin (at package kotlin.native.internal).

// Throws null pointer exception. Context is evaluated from caller's address.
EXPORT_FOR_CPP_RUNTIME_DECL void RUNTIME_NORETURN ThrowNullPointerException();
// Throws array index out of bounds exception.
// Context is evaluated from caller's address.
EXPORT_FOR_CPP_RUNTIME_DECL void RUNTIME_NORETURN ThrowArrayIndexOutOfBoundsException();
// Throws class cast exception.
EXPORT_FOR_CPP_RUNTIME_DECL void RUNTIME_NORETURN ThrowClassCastException(
    const ObjHeader* instance, const TypeInfo* type_info);
// Throws arithmetic exception.
EXPORT_FOR_CPP_RUNTIME_DECL void RUNTIME_NORETURN ThrowArithmeticException();
// Throws number format exception.
EXPORT_FOR_CPP_RUNTIME_DECL void RUNTIME_NORETURN ThrowNumberFormatException();
// Throws out of memory error.
EXPORT_FOR_CPP_RUNTIME_DECL void RUNTIME_NORETURN ThrowOutOfMemoryError();
// Throws not implemented error.
EXPORT_FOR_CPP_RUNTIME_DECL void RUNTIME_NORETURN ThrowNotImplementedError();
// Throws character coding exception (used in UTF8/UTF16 conversions).
EXPORT_FOR_CPP_RUNTIME_DECL void RUNTIME_NORETURN ThrowCharacterCodingException();
EXPORT_FOR_CPP_RUNTIME_DECL void RUNTIME_NORETURN ThrowIllegalArgumentException();
EXPORT_FOR_CPP_RUNTIME_DECL void RUNTIME_NORETURN ThrowIllegalStateException();
EXPORT_FOR_CPP_RUNTIME_DECL void RUNTIME_NORETURN ThrowIllegalStateExceptionWithMessage(KConstRef message);
// Throws Kotlin IllegalStateException with message from C string (e.g. from cinterop weak fallback).
void RUNTIME_NORETURN ThrowIllegalStateExceptionFromCString(const char* message);
EXPORT_FOR_CPP_RUNTIME_DECL void RUNTIME_NORETURN ThrowFileFailedToInitializeException(KRef reason);
void RUNTIME_NORETURN ThrowInvalidMutabilityException(KConstRef where);
EXPORT_FOR_CPP_RUNTIME_DECL void RUNTIME_NORETURN ThrowRuntimeException(KConstRef message);
// Prints out message of Throwable.
EXPORT_FOR_CPP_RUNTIME_DECL void PrintThrowable(KRef);

OBJ_GETTER(CreateStringFromCString, const char* cstring);

#ifdef __cplusplus
} // extern "C"
#endif

namespace kotlin {

void ProcessUnhandledException(KRef exception) noexcept;
void RUNTIME_NORETURN TerminateWithUnhandledException(KRef exception) noexcept;

template<typename Fun>
void wrappingCppExceptions(Fun fun) {
    kotlin::AssertThreadState(ThreadState::kRunnable);
    try {
        fun();
    } catch (const std::exception& exception) {
        ObjHolder messageHoled;
        CreateStringFromCString(exception.what(), messageHoled.slot());
        ThrowRuntimeException(messageHoled.obj());
    } catch(...) {
        ThrowRuntimeException(nullptr);
    }
}

} // namespace kotlin

#endif // RUNTIME_NAMES_H

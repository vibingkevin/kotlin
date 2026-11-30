/*
 * Copyright 2010-2017 JetBrains s.r.o.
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
#include <cstdio>
#include <string>
#include <vector>

#include "Common.h"
#include "KAssert.h"
#include "Memory.h"
#include "Natives.h"
#include "KString.h"
#include "Porting.h"
#include "api/cpp/RuntimeDfxApi.h"
#include "Types.h"
#include "Exceptions.h"
#if defined(KONAN_ANDROID) || defined(KONAN_OHOS)
#include "CompilerConstants.hpp"
#endif
#ifdef KONAN_OHOS
#include "KStringProxyOHOS.h"
#endif

#include "utf8.h"

// Three-source capture: the semantic-layer exit for Kotlin print/println and System.err.*.
// The capture hooks live in api/cpp/RuntimeDfxApi.h (included above); this file only decides
// when to call them: reports happen while a Debug Agent is attached, isLineEnd carries println
// semantics, and after reporting the suppression window keeps the lower Porting.cpp hook from
// capturing the same write twice.

using namespace kotlin;

namespace {

HAS_SAFEPOINT_THROW
std::string kStringToUtf8(KConstRef message)
{
    if (message->type_info() != theStringTypeInfo) {
        ThrowClassCastException(message, theStringTypeInfo);
    }
#ifdef KONAN_OHOS
    if (hmm::IsKStringProxy(message)) {
        ArkTSStringRef *ref = hmm::KStringProxyGetArkTSStringRef(message);
        return ref->to_string<KStringConversionMode::REPLACE_INVALID>();
    }
#endif
    return kotlin::to_string<KStringConversionMode::REPLACE_INVALID>(message);
}

/**
 * Reports one chunk of console output to the capture layer.
 *
 * Skipped while the thread is already in the suppression window (the upper hook reported the same
 * content) and while no consumer is attached, so print keeps near-zero cost in Release. The
 * capture layer copies the chunk before returning; the caller keeps ownership of `utf8`.
 */
void DfxReportConsole(const char* utf8, size_t sizeBytes, bool isStderr, bool isLineEnd) noexcept
{
    if (utf8 == nullptr || (sizeBytes == 0 && !isLineEnd)) {
        return;
    }
    if (KotlinDfxIsConsoleSuppressed()) {
        return;
    }
    if (!KotlinDfxIsConsoleCaptured()) {
        return;
    }
    KotlinDfxOnConsoleChunk(utf8, static_cast<int32_t>(sizeBytes), isStderr, isLineEnd,
        static_cast<int64_t>(konan::currentThreadId()));
}

/**
 * println semantics: reports the text and its line end in one chunk, then enters the suppression
 * window so the delegated Kotlin_io_Console_print / println0 do not report the same content again;
 * the matching End is issued by the caller.
 */
void DfxReportConsoleLine(KConstRef message, bool isStderr) noexcept
{
    if (!KotlinDfxIsConsoleSuppressed() && KotlinDfxIsConsoleCaptured()) {
        try {
            auto utf8 = kStringToUtf8(message);
            DfxReportConsole(utf8.c_str(), utf8.size(), isStderr, true);
        } catch (...) {
            // kStringToUtf8 may throw on an exotic string; a capture failure must never
            // affect the original output path.
        }
    }
    KotlinDfxConsoleSuppressBegin();
}

} // namespace

extern "C" {
// io/Console.kt
HAS_SAFEPOINT
void Kotlin_io_Console_print(KConstRef message)
{
    // TODO: system stdout must be aware about UTF-8.
    auto utf8 = kStringToUtf8(message);
    kotlin::ThreadStateGuard guard(kotlin::ThreadState::kNative);
    // Print has no line end: let the line buffer aggregate the fragment.
    DfxReportConsole(utf8.c_str(), utf8.size(), false, false);
    KotlinDfxConsoleSuppressBegin();
    konan::consoleWriteUtf8(utf8.c_str(), utf8.size());
    KotlinDfxConsoleSuppressEnd();
}

HAS_SAFEPOINT
void Kotlin_io_Console_printToStdErr(KConstRef message)
{
    // TODO: system stderr must be aware about UTF-8.
    auto utf8 = kStringToUtf8(message);
    kotlin::ThreadStateGuard guard(kotlin::ThreadState::kNative);
    DfxReportConsole(utf8.c_str(), utf8.size(), true, false);
    KotlinDfxConsoleSuppressBegin();
    konan::consoleErrorUtf8(utf8.c_str(), utf8.size());
    KotlinDfxConsoleSuppressEnd();
}

HAS_SAFEPOINT
void Kotlin_io_Console_println(KConstRef message)
{
    // println reports the text and its line end at once.
    DfxReportConsoleLine(message, false);
    Kotlin_io_Console_print(message);
#if defined(KONAN_ANDROID)
    // On Android single print produces logcat entry, so no need in linefeed.
    if (!kotlin::compiler::printToAndroidLogcat()) {
        Kotlin_io_Console_println0();
    }
#elif defined(KONAN_OHOS)
    // HiLog adds the line ending to each log entry.
    if (!kotlin::compiler::printToOhosHiLog()) {
        Kotlin_io_Console_println0();
    }
#else
    Kotlin_io_Console_println0();
#endif
    // The window stays open until the line feed is written: closing it earlier let the porting
    // hook capture that single "\n" as a fragment, which ended the empty line as a second record.
    KotlinDfxConsoleSuppressEnd();
}

HAS_SAFEPOINT
void Kotlin_io_Console_printlnToStdErr(KConstRef message)
{
    DfxReportConsoleLine(message, true);
    Kotlin_io_Console_printToStdErr(message);
#if defined(KONAN_ANDROID)
    // On Android single print produces logcat entry, so no need in linefeed.
    if (!kotlin::compiler::printToAndroidLogcat()) {
        Kotlin_io_Console_println0ToStdErr();
    }
#elif defined(KONAN_OHOS)
    if (!kotlin::compiler::printToOhosHiLog()) {
        Kotlin_io_Console_println0ToStdErr();
    }
#else
    Kotlin_io_Console_println0ToStdErr();
#endif
    KotlinDfxConsoleSuppressEnd();
}

HAS_SAFEPOINT
void Kotlin_io_Console_println0()
{
    kotlin::ThreadStateGuard guard(kotlin::ThreadState::kNative);
    konan::consoleWriteUtf8("\n", 1);
}

HAS_SAFEPOINT
void Kotlin_io_Console_println0ToStdErr()
{
    kotlin::ThreadStateGuard guard(kotlin::ThreadState::kNative);
    konan::consoleErrorUtf8("\n", 1);
}

HAS_SAFEPOINT
OBJ_GETTER0(Kotlin_io_Console_readLine)
{
    char data[4096];
    int32_t result;
    {
        kotlin::ThreadStateGuard guard(kotlin::ThreadState::kNative);
        result = konan::consoleReadUtf8(data, sizeof(data));
    }
    if (result < 0) {
        RETURN_OBJ(nullptr);
    }
    RETURN_RESULT_OF(CreateStringFromCString, data);
}

HAS_SAFEPOINT
OBJ_GETTER0(Kotlin_io_Console_readlnOrNull)
{
    std::vector<char> data;
    data.reserve(16);
    bool isEOF = false;
    bool isError = false;
    {
        kotlin::ThreadStateGuard guard(kotlin::ThreadState::kNative);
        while (true) {
            int result = fgetc(stdin);

            if (result == EOF || result == '\n') {
                isEOF = (result == EOF);
                isError = (ferror(stdin) != 0);
                break;
            }

            data.push_back(result);
        }
    }
    if (isError) {
        ThrowIllegalStateException();
    }
    if (!isEOF && !data.empty() && data.back() == '\r') { // CRLF
        data.pop_back();
    }
    if (data.empty() && isEOF) {
        RETURN_OBJ(nullptr);
    }
    RETURN_RESULT_OF(CreateStringFromUtf8, data.data(), data.size());
}

} // extern "C"

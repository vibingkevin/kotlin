/*
 * Copyright 2010-2021 JetBrains s.r.o. Use of this source code is governed by the Apache 2.0 license
 * that can be found in the LICENSE file.
 */

#include "Logging.hpp"

#include <array>
#include <chrono>
#include <cinttypes>
#include <cstdio>
#include <map>
#include <optional>
#include <string>

#include "CallsChecker.hpp"
#include "Format.h"
#include "KAssert.h"
#include "Porting.h"
#include "Utf8Utils.h"

extern "C" void KotlinDfxOnRuntimeLogEntryWithTruncation(
    int level, const char* tag, const char* message, int64_t threadId, int64_t timestampNs, int64_t generatedAtNs,
    bool truncated);
// Whether a Debug Agent drains the ring: one atomic read that guards the per-log record copy.
extern "C" bool KotlinDfxIsLogConsumerActive();
// The runtime log writes a copy to stderr via StderrLogger;
// that copy must not be captured again as the stderr channel (the same content would appear twice).
// logger.Log is wrapped in the suppression window for this reason.
extern "C" void KotlinDfxConsoleSuppressBegin();
extern "C" void KotlinDfxConsoleSuppressEnd();

using namespace kotlin;

namespace {

// Buffer sizes: the message copy and the formatted log entry both fit the runtime log formatter.
constexpr size_t MESSAGE_CAPACITY = 1024;
constexpr size_t LOG_ENTRY_CAPACITY = 1024;
// Longest runtime tag is "gcScheduler"; "rt." plus that name fits well inside 40 bytes.
constexpr size_t TAG_CAPACITY = 40;
constexpr char TAG_PREFIX[] = "rt.";

/** Writes `prefix` + `suffix` into `out`, truncating instead of overflowing. */
void BuildTag(char* out, size_t capacity, const char* suffix) noexcept
{
    size_t pos = 0;
    for (const char* p = TAG_PREFIX; *p != '\0' && pos + 1 < capacity; ++p) {
        out[pos++] = *p;
    }
    for (const char* p = suffix; *p != '\0' && pos + 1 < capacity; ++p) {
        out[pos++] = *p;
    }
    out[pos] = '\0';
}

} // namespace

namespace {

class StderrLogger : public logging::internal::Logger {
public:
    void Log(logging::Level level, std_support::span<const logging::Tag> tags,
        std::string_view message) const noexcept override
    {
        konan::consoleErrorUtf8(message.data(), message.size());
    }
};

std_support::span<char> FormatLevel(std_support::span<char> buffer, logging::Level level) noexcept
{
    return FormatToSpan(buffer, "[%s]", logging::internal::name(level));
}

std_support::span<char> FormatTags(std_support::span<char> buffer, std_support::span<const logging::Tag> tags) noexcept
{
    // `tags` cannot be empty.
    auto firstTag = tags.front();
    buffer = FormatToSpan(buffer, "[%s", logging::internal::name(firstTag));
    for (auto tag : tags.subspan(1)) {
        buffer = FormatToSpan(buffer, ",%s", logging::internal::name(tag));
    }
    return FormatToSpan(buffer, "]");
}

std_support::span<char> FormatTimestamp(std_support::span<char> buffer, kotlin::nanoseconds timestamp) noexcept
{
    auto s = static_cast<double>(timestamp.count().value) / 1'000'000'000;
    return FormatToSpan(buffer, "[%.3fs]", s);
}

std_support::span<char> FormatThread(std_support::span<char> buffer, int threadId) noexcept
{
    return FormatToSpan(buffer, "[tid#%d]", threadId);
}

struct DefaultLogContext {
    StderrLogger logger;
    kotlin::steady_clock::time_point initialTimestamp = kotlin::steady_clock::now();
};

} // namespace

std::unique_ptr<logging::internal::Logger> logging::internal::CreateStderrLogger() noexcept
{
    return std::make_unique<StderrLogger>();
}

std_support::span<char> logging::internal::FormatLogEntry(
    std_support::span<char> buffer,
    logging::Level level,
    std_support::span<const logging::Tag> tags,
    int threadId,
    kotlin::nanoseconds timestamp,
    const char* format,
    std::va_list args) noexcept {
    auto subbuffer = buffer.subspan(0, buffer.size() - 1);
    subbuffer = FormatLevel(subbuffer, level);
    subbuffer = FormatTags(subbuffer, tags);
    subbuffer = FormatThread(subbuffer, threadId);
    subbuffer = FormatTimestamp(subbuffer, timestamp);
    subbuffer = FormatToSpan(subbuffer, " ");
    const auto messageBuffer = subbuffer;
    subbuffer = VFormatToSpan(subbuffer, format, args);
    const size_t messageLength = messageBuffer.size() - subbuffer.size();
    subbuffer = messageBuffer.subspan(utf8::CompleteUtf8PrefixLength(messageBuffer.data(), messageLength));
    buffer = buffer.subspan(subbuffer.data() - buffer.data());
    buffer = FormatToSpan(buffer, "\n");
    return buffer;
}

void logging::internal::Log(
    const Logger& logger,
    Level level,
    std_support::span<const logging::Tag> tags,
    int threadId,
    kotlin::nanoseconds timestamp,
    const char* format,
    std::va_list args) noexcept {
    RuntimeAssert(
        enabled(level, tags, compiler::runtimeLogs()),
        "Caller must ensure that the logging requested is enabled");
    // TODO: This might be suboptimal.
    std::array<char, MESSAGE_CAPACITY> message;
    std::va_list messageArgs;
    va_copy(messageArgs, args);
    std_support::span<char> messageSpan = message;
    const auto messageBuffer = messageSpan.subspan(0, messageSpan.size() - 1);
    bool messageTruncated = false;
    const auto messageRest = VFormatToSpan(messageBuffer, format, messageArgs, messageTruncated);
    va_end(messageArgs);
    const size_t messageLength = messageBuffer.size() - messageRest.size();
    const size_t completeMessageLength = utf8::CompleteUtf8PrefixLength(message.data(), messageLength);
    messageTruncated = messageTruncated || completeMessageLength != messageLength;
    message[completeMessageLength] = '\0';

    std::array<char, LOG_ENTRY_CAPACITY> logEntry;
    auto rest = FormatLogEntry(logEntry, level, tags, threadId, timestamp, format, args);
    KotlinDfxConsoleSuppressBegin();
    logger.Log(level, tags, std::string_view(logEntry.data(), rest.data() - logEntry.data()));
    KotlinDfxConsoleSuppressEnd();

    // No Debug Agent running (Release, or a Debug app that never started it): the ring would only
    // copy and evict records nobody can ever drain. Stop after one atomic read, the same contract
    // the console path and KotlinDebugAgentEmitRuntimeLogTag follow.
    if (!KotlinDfxIsLogConsumerActive()) {
        return;
    }

    // dfx_api is always linked; the Debug Agent reads logs only through this allocation-free
    // runtime entry point. generatedAtNs is the wall-clock stamp of when the log was produced:
    // the host panel uses it for end-to-end latency and for the console time column, so it is
    // also passed as timestampNs. Every DFX log record must carry ONE clock (epoch nanoseconds)
    // in `timestampNs`; the relative `timestamp` argument above stays a display-only value for
    // the stderr text copy ("[ 10.0s ]"), because forwarding it to the ring buffer made runtime
    // entries order and format inconsistently against stdout and business logs.
    const auto generatedAtNs = static_cast<int64_t>(
        std::chrono::duration_cast<std::chrono::nanoseconds>(
        std::chrono::system_clock::now().time_since_epoch()).count());
    // Runtime output is namespaced `rt.*` so the Host can tell framework logs from business ones by
    // tag alone (business stays as supplied, e.g. `biz`; raw console output is `stdout`/`stderr`).
    // The generic runtime channel is already named "rt" (Tag::kRT), so prefixing it mechanically
    // produced the doubled tag "rt.rt": it gets an explicit sub-channel instead, and the tag stays
    // inside the "rt.*" namespace the Host filters on (a bare "rt" would escape `exclude=rt.*`).
    char namespacedTag[TAG_CAPACITY];
    const char* subTag = tags.front() == Tag::kRT ? "core" : logging::internal::name(tags.front());
    BuildTag(namespacedTag, sizeof(namespacedTag), subTag);
    KotlinDfxOnRuntimeLogEntryWithTruncation(
        static_cast<int>(level),
        namespacedTag,
        message.data(),
        threadId,
        generatedAtNs,
        generatedAtNs,
        messageTruncated);
}

void logging::OnRuntimeInit() noexcept
{
    if (internal::enabled(Level::kInfo, {Tag::kLogging})) {
        std::array<char, 1024> buf;
        std_support::span<char> span = buf;
        bool printedFirstTag = false;
        for (size_t tagOrd = 0; tagOrd < static_cast<std::size_t>(Tag::kEnumSize); ++tagOrd) {
            auto tag = static_cast<Tag>(tagOrd);
            auto maxLevel = internal::maxLevel(tag, compiler::runtimeLogs());
            if (maxLevel > Level::kNone) {
                if (printedFirstTag) {
                    span = FormatToSpan(span, ", ");
                }
                printedFirstTag = true;
                span = FormatToSpan(span, "%s = %s", internal::name(tag), internal::name(maxLevel));
            }
        }
        RuntimeAssert(printedFirstTag, "At least logging=info must be enabled and printed");
        Log(Level::kInfo, {logging::Tag::kLogging}, "Logging enabled for: %s", buf.data());
    }
}

void logging::Log(Level level, std::initializer_list<logging::Tag> tags, const char* format, ...) noexcept
{
    std::va_list args;
    va_start(args, format);
    VLog(level, tags, format, args);
    va_end(args);
}

void logging::VLog(Level level, std::initializer_list<logging::Tag> tags, const char* format,
    std::va_list args) noexcept
{
    CallsCheckerIgnoreGuard guard;

    [[clang::no_destroy]] static DefaultLogContext ctx;
    RuntimeAssert(tags.size() > 0, "Cannot Log without tags");
    std_support::span<const logging::Tag> tagsSpan(std::data(tags), std::size(tags));
    auto threadId = konan::currentThreadId();
    auto timestamp = kotlin::steady_clock::now();
    internal::Log(ctx.logger, level, tagsSpan, threadId, timestamp - ctx.initialTimestamp, format, args);
}

/*
 * Copyright (C) 2026 Huawei Device Co., Ltd.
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

#include "domains/LogDomain.h"

#include <algorithm>
#include <iomanip>
#include <sstream>
#include <string_view>

#include "CdpSession.h"
#include "RuntimeDfxApi.h"
#include "JsonReader.h"

namespace kmp {
namespace debug_agent {
namespace {
// Fractions in epoch-millisecond timestamps; JSON control escapes use four hex digits.
constexpr int TIMESTAMP_FRACTION_DIGITS = 3;
constexpr int HEX_ESCAPE_DIGITS = 4;
constexpr size_t RESPONSE_RESERVE_BYTES = 160;

/** Builds the unified invalid-params response shared by the three Log.setFilter rejections. */
std::string InvalidParamsResponse(int id, const char* message, const std::string& detailJson)
{
    return DfxError(id, JsonRpcError::INVALID_PARAMS, message, DfxErrorCode::INVALID_PARAMS, detailJson);
}

std::string ReadStringParameter(int id, const dfx::JsonDocument& document, const char* name,
    std::optional<std::string>& out)
{
    const auto* value = document.Find(name);
    if (value == nullptr) {
        return {};
    }
    if (value->type != dfx::JsonType::STRING) {
        return InvalidParamsResponse(id, "Invalid parameter type",
            "{\"param\":\"" + std::string(name) + "\",\"expectedType\":\"string\"}");
    }
    out = value->text;
    return {};
}

/** Maps a CDP minLevel name to its runtime level; false when the name is unknown. */
bool ParseLevelName(const std::string& name, int& level)
{
    if (name == "ERROR") {
        level = LogDomain::LOG_LEVEL_ERROR;
        return true;
    }
    if (name == "WARNING") {
        level = LogDomain::LOG_LEVEL_WARNING;
        return true;
    }
    if (name == "INFO") {
        level = LogDomain::LOG_LEVEL_INFO;
        return true;
    }
    if (name == "DEBUG") {
        level = LogDomain::LOG_LEVEL_DEBUG;
        return true;
    }
    return false;
}

const char* CdpLevel(int level) noexcept
{
    switch (level) {
        case LogDomain::LOG_LEVEL_ERROR:
            return "error";
        case LogDomain::LOG_LEVEL_WARNING:
            return "warning";
        case LogDomain::LOG_LEVEL_INFO:
            return "info";
        case LogDomain::LOG_LEVEL_DEBUG:
            return "debug";
        default:
            return "verbose";
    }
}

std::string EscapeJson(const char* value)
{
    std::ostringstream escaped;
    for (const unsigned char* it = reinterpret_cast<const unsigned char*>(value); *it != '\0'; ++it) {
        switch (*it) {
            case '"':
                escaped << "\\\"";
                break;
            case '\\':
                escaped << "\\\\";
                break;
            case '\b':
                escaped << "\\b";
                break;
            case '\f':
                escaped << "\\f";
                break;
            case '\n':
                escaped << "\\n";
                break;
            case '\r':
                escaped << "\\r";
                break;
            case '\t':
                escaped << "\\t";
                break;
            default:
                if (*it < CONTROL_CHAR_LIMIT) {
                    escaped << "\\u" << std::hex << std::setw(HEX_ESCAPE_DIGITS) << std::setfill('0') <<
                        static_cast<int>(*it) << std::dec << std::setfill(' ');
                } else {
                    escaped << static_cast<char>(*it);
                }
        }
    }
    return escaped.str();
}

/**
 * Formats an epoch-nanosecond timestamp as "<milliseconds>.<3 fraction digits>": the same bytes the
 * historical "%.3f" conversion produced, without a varargs call on the event path.
 */
std::string FormatTimestamp(int64_t timestampNs)
{
    std::ostringstream text;
    text << std::fixed << std::setprecision(TIMESTAMP_FRACTION_DIGITS) <<
        static_cast<double>(timestampNs) / static_cast<double>(NS_PER_MS);
    return text.str();
}

/** Log.enable result: how much of the backlog came back, and how much was evicted overall. */
std::string BackfillResponse(int id, size_t returned, uint64_t dropped, uint64_t capacity)
{
    std::ostringstream stats;
    stats << "{\"id\":" << id << ",\"result\":{\"backfill\":{\"returned\":" << returned <<
        ",\"dropped\":" << dropped << ",\"capacity\":" << capacity << "}}}";
    return stats.str();
}

/** Parses '*' (all), exact names, and prefix wildcards ("gc*") into the given buckets. */
void ParseTagSelector(const std::string& source, bool& all,
    std::vector<std::string>& exact, std::vector<std::string>& prefix)
{
    all = false;
    exact.clear();
    prefix.clear();

    size_t startPos = 0;
    while (startPos <= source.size()) {
        const size_t comma = source.find(',', startPos);
        const size_t end = comma == std::string::npos ? source.size() : comma;
        const size_t b = source.find_first_not_of(" \t", startPos);
        const size_t e = source.find_last_not_of(" \t", end == 0 ? 0 : end - 1);
        if (b != std::string::npos && e != std::string::npos && b < end && e < end) {
            std::string item = source.substr(b, e - b + 1);
            if (item == "*") {
                all = true;
                return;
            }
            if (!item.empty() && item.back() == '*') {
                item.pop_back();
                prefix.push_back(std::move(item));
            } else {
                exact.push_back(std::move(item));
            }
        }
        if (comma == std::string::npos) {
            break;
        }
        startPos = comma + 1;
    }
}

} // namespace

LogDomain::LogDomain(CdpSession& session) noexcept : session_(session) {}

bool LogDomain::HandleMethod(const std::string& method, int id, const std::string& params, std::string& outResponse)
{
    if (method == "Log.setFilter") {
        return HandleSetFilter(id, params, outResponse);
    }
    if (method == "Log.disable") {
        return HandleDisable(id, outResponse);
    }
    if (method == "Log.clear") {
        return HandleClear(id, outResponse);
    }
    if (method == "Log.enable") {
        return HandleEnable(id, outResponse);
    }
    return false;
}

std::string LogDomain::ParseFilterParameters(int id, const std::string& params, FilterParameters& filter) const
{
    dfx::JsonDocument document;
    if (!dfx::ReadJsonDocument(params, document) || document.type != dfx::JsonType::OBJECT ||
        document.duplicateMembers) {
        return InvalidParamsResponse(id, "Invalid filter object",
            "{\"param\":\"params\",\"expectedType\":\"object\"}");
    }
    const std::pair<const char*, std::optional<std::string>*> strings[] = {
        {"tag", &filter.tag}, {"minLevel", &filter.minLevel},
        {"keyword", &filter.keyword}, {"exclude", &filter.exclude},
    };
    for (const auto& field : strings) {
        const auto error = ReadStringParameter(id, document, field.first, *field.second);
        if (!error.empty()) {
            return error;
        }
    }
    const auto* regex = document.Find("keywordRegex");
    if (regex != nullptr && regex->type != dfx::JsonType::BOOLEAN) {
        return InvalidParamsResponse(id, "Invalid keywordRegex type",
            "{\"param\":\"keywordRegex\",\"expectedType\":\"boolean\"}");
    }
    if (regex != nullptr) {
        filter.keywordRegex = regex->raw == "true";
    }
    return {};
}

bool LogDomain::HandleSetFilter(int id, const std::string& params, std::string& outResponse)
{
    FilterParameters filter;
    std::regex compiled;
    int nextMinLevel = minLevel_;
    std::string error = ParseFilterParameters(id, params, filter);
    const bool useRegex = filter.keywordRegex.value_or(false) && filter.keyword && !filter.keyword->empty();
    if (error.empty()) {
        error = ParseTagParam(id, filter.tag.has_value(), filter.tag.value_or(""));
    }
    if (error.empty()) {
        error = ParseMinLevelParam(id, filter.minLevel.has_value(), filter.minLevel.value_or(""), nextMinLevel);
    }
    if (error.empty()) {
        error = ParseRegexParam(id, useRegex, filter.keyword.value_or(""), compiled);
    }
    if (!error.empty()) {
        outResponse = error;
        return true;
    }
    CommitFilter(filter, nextMinLevel, useRegex, std::move(compiled));
    outResponse = DfxOkResponse(id, "{}");
    return true;
}

void LogDomain::CommitFilter(const FilterParameters& filter, int nextMinLevel, bool useRegex, std::regex compiled)
{
    if (filter.tag) {
        tagFilter_ = *filter.tag;
        ParseTagFilter();
    }
    if (filter.exclude) {
        excludeFilter_ = *filter.exclude;
        ParseExcludeFilter();
    }
    if (filter.minLevel) {
        minLevel_ = nextMinLevel;
    }
    if (filter.keyword) {
        keywordFilter_ = *filter.keyword;
        keywordRegex_ = useRegex;
        keywordRegexPattern_ = std::move(compiled);
        keywordRegexCompiled_ = useRegex;
    }
}

std::string LogDomain::ParseTagParam(int id, bool hasTag, const std::string& tag) const
{
    // Only an empty `tag` is rejected: it would silently match nothing, which is indistinguishable
    // from "the app produced no logs".
    if (hasTag && tag.empty()) {
        return InvalidParamsResponse(id, "Invalid tag: must not be empty", "{\"param\":\"tag\"}");
    }
    return std::string();
}

std::string LogDomain::ParseMinLevelParam(int id, bool hasMinLevel, const std::string& minLevel,
    int& nextMinLevel) const
{
    if (!hasMinLevel) {
        return std::string();
    }
    if (ParseLevelName(minLevel, nextMinLevel)) {
        return std::string();
    }
    const std::string detail = "{\"param\":\"minLevel\",\"value\":\"" +
        DfxEscapeJsonValue(minLevel) + "\"}";
    return InvalidParamsResponse(id, "Invalid minLevel", detail);
}

std::string LogDomain::ParseRegexParam(int id, bool useRegex, const std::string& keyword,
    std::regex& compiled) const
{
    if (!useRegex) {
        return std::string();
    }
    try {
        compiled = std::regex(keyword, std::regex::ECMAScript);
    } catch (const std::regex_error&) {
        const std::string detail = "{\"param\":\"keyword\",\"value\":\"" +
            DfxEscapeJsonValue(keyword) + "\"}";
        return InvalidParamsResponse(id, "Invalid keywordRegex", detail);
    }
    return std::string();
}

bool LogDomain::HandleDisable(int id, std::string& outResponse)
{
    enabled_ = false;
    outResponse = DfxOkResponse(id, "{}");
    return true;
}

bool LogDomain::HandleClear(int id, std::string& outResponse)
{
    // The Host cleared its view: drop the unconsumed backlog so a later enable cannot replay
    // anything the user just removed from the console.
    dfx::RuntimeDfxClearRuntimeLogs();
    outResponse = DfxOkResponse(id, "{}");
    return true;
}

bool LogDomain::HandleEnable(int id, std::string& outResponse)
{
    enabled_ = true;
    ++backfillWindow_;
    // The ring is a consumer queue, so the backfill is exactly the unconsumed backlog: taking it
    // removes those records, and a later reconnect can neither replay them nor resurrect lines the
    // Host already cleared.
    const uint64_t logCapacity = dfx::RuntimeDfxGetRuntimeLogCapacity();
    const uint64_t droppedBefore = dfx::RuntimeDfxGetRuntimeLogDroppedCount();
    // Evictions since the previous enable: the only entries this backfill can be missing.
    const uint64_t newlyLost = dfx::RuntimeDfxTakeRuntimeLogDroppedDelta();
    // Bound by the event queue as well: a Host that stopped reading must not overflow it here.
    const size_t take = std::min(static_cast<size_t>(logCapacity), session_.EventRoom());
    const auto records = dfx::RuntimeDfxTakeRuntimeLogEntries(take);
    size_t returned = 0;
    for (const auto& record : records) {
        if (Matches(record.level, record.tag, record.message)) {
            SendEntry(record.seq, record.timestampNs, record.generatedAtNs, record.level, record.tag,
                record.message, record.threadId, record.truncated);
            ++returned;
        }
    }
    // Backfill completeness is reported in result (returned / dropped / capacity); result.dropped is
    // the cumulative eviction count, while the 30005 notice below carries only the delta lost since
    // the previous enable.
    outResponse = BackfillResponse(id, returned, droppedBefore, logCapacity);
    // Emit 30005 only when this window actually lost records: a repeated enable stays silent.
    if (newlyLost > 0) {
        if (pendingBackfillDrops_ == 0) {
            pendingBackfillFirstWindow_ = backfillWindow_;
        }
        pendingBackfillLastWindow_ = backfillWindow_;
        pendingBackfillDrops_ += newlyLost;
        pendingBackfillReturned_ += returned;
    }
    ReportBackfillEvictions();
    return true;
}

bool LogDomain::SendEvictedNotice(size_t returned, uint64_t newlyLost, uint64_t capacity)
{
    const std::string detail =
        "{\"source\":\"log-backfill\",\"missing\":\"log-backfill\",\"reason\":\"capacity-eviction\",";
    const std::string counts = "\"dropped\":" + std::to_string(newlyLost) +
        ",\"droppedUnit\":\"records\",\"capacityUnit\":\"records\",\"capacity\":" + std::to_string(capacity) +
        ",\"firstWindowId\":" + std::to_string(pendingBackfillFirstWindow_) +
        ",\"windowId\":" + std::to_string(pendingBackfillLastWindow_) +
        ",\"countScope\":\"unfiltered-ring\",\"counts\":{\"expected\":null,\"actual\":" +
        std::to_string(returned) + ",\"actualScope\":\"matching-filters-in-window-range\",\"dropped\":" +
        std::to_string(newlyLost) + "}}";
    return session_.SendDfxNotice(DfxErrorCode::LOG_EVICTED, detail + counts,
        "Log buffer overflow: " + std::to_string(newlyLost) + " records evicted before backfill");
}

void LogDomain::ReportBackfillEvictions()
{
    if (pendingBackfillDrops_ == 0) {
        return;
    }
    if (SendEvictedNotice(pendingBackfillReturned_, pendingBackfillDrops_, dfx::RuntimeDfxGetRuntimeLogCapacity())) {
        pendingBackfillDrops_ = 0;
        pendingBackfillReturned_ = 0;
    }
}

void LogDomain::PublishPendingLogEvents(size_t maxTake)
{
    if (!enabled_) {
        return;
    }
    ReportBackfillEvictions();
    if (maxTake == 0) {
        return;
    }
    // Collected before the backlog check: a burst can overflow the ring and drain again before this
    // round runs, and an unread delta would hide that loss until the next traffic shows up.
    const auto newlyLost = dfx::RuntimeDfxTakeRuntimeLogDroppedDelta();
    if (newlyLost > 0) {
        if (evictedSinceNotice_ == 0) {
            streamFirstWindow_ = backfillWindow_;
        }
        streamLastWindow_ = backfillWindow_;
        evictedSinceNotice_ += newlyLost;
    }
    // Fast path for the common idle round: one counter read, then at most a report of what was lost.
    if (dfx::RuntimeDfxGetRuntimeLogPendingCount() == 0) {
        ReportStreamEvictions(maxTake, 0);
        return;
    }

    // Consumed on read: the records below leave the ring. Filtered-out records are consumed as well,
    // otherwise they would clog the backlog and reappear after a filter change.
    const auto records = dfx::RuntimeDfxTakeRuntimeLogEntries(maxTake);
    for (const auto& record : records) {
        if (Matches(record.level, record.tag, record.message)) {
            SendEntry(record.seq, record.timestampNs, record.generatedAtNs, record.level, record.tag,
                record.message, record.threadId, record.truncated);
        }
    }
    ReportStreamEvictions(maxTake, records.size());
}

void LogDomain::ReportStreamEvictions(size_t maxTake, size_t delivered)
{
    if (evictedSinceNotice_ == 0) {
        return;
    }
    // One notice per overflow episode: report once the stream caught up with the ring, or as soon as
    // a whole ring was lost. A notice per poll round would flood the Host exactly when it is already
    // behind, and it is the aggregated count that tells it how much is missing.
    const uint64_t capacity = static_cast<uint64_t>(dfx::RuntimeDfxGetRuntimeLogCapacity());
    if (delivered >= maxTake && evictedSinceNotice_ < capacity) {
        return;
    }
    if (SendStreamEvictedNotice(evictedSinceNotice_, capacity)) {
        evictedSinceNotice_ = 0;
    }
}

bool LogDomain::SendStreamEvictedNotice(uint64_t newlyLost, uint64_t capacity)
{
    const std::string detail = "{\"source\":\"log-stream\",\"missing\":\"log-stream\",\"dropped\":" +
        std::to_string(newlyLost) + ",\"droppedUnit\":\"records\",\"capacityUnit\":\"records\",\"capacity\":" +
        std::to_string(capacity) + ",\"countScope\":\"unfiltered-ring\",\"firstWindowId\":" +
        std::to_string(streamFirstWindow_) + ",\"windowId\":" + std::to_string(streamLastWindow_) + "}";
    const std::string text = "Log buffer overflow: " + std::to_string(newlyLost) +
        " entries were evicted before they could be streamed (capacity " + std::to_string(capacity) + ")";
    return session_.SendDfxNotice(DfxErrorCode::LOG_EVICTED, detail, text);
}

void LogDomain::ParseTagFilter()
{
    ParseTagSelector(tagFilter_, tagAll_, tagExact_, tagPrefix_);
}

void LogDomain::ParseExcludeFilter()
{
    ParseTagSelector(excludeFilter_, excludeAll_, excludeExact_, excludePrefix_);
}

bool LogDomain::TagAllowed(const char* tag) const
{
    // Parsed once by Log.setFilter, so the hot path allocates nothing per log entry.
    if (tagAll_) {
        return true;
    }
    const std::string_view actual(tag == nullptr ? "" : tag);
    for (const auto& item : tagExact_) {
        if (item == actual) {
            return true;
        }
    }
    for (const auto& prefix : tagPrefix_) {
        if (actual.size() >= prefix.size() && actual.compare(0, prefix.size(), prefix) == 0) {
            return true;
        }
    }
    return false;
}

bool LogDomain::TagExcluded(const char* tag) const
{
    // Hot path like TagAllowed(): parsed once by Log.setFilter, so no allocation per entry.
    if (excludeAll_) {
        return true;
    }
    if (excludeExact_.empty() && excludePrefix_.empty()) {
        return false;
    }
    const std::string_view actual(tag == nullptr ? "" : tag);
    for (const auto& item : excludeExact_) {
        if (item == actual) {
            return true;
        }
    }
    for (const auto& prefix : excludePrefix_) {
        if (actual.size() >= prefix.size() && actual.compare(0, prefix.size(), prefix) == 0) {
            return true;
        }
    }
    return false;
}

bool LogDomain::Matches(int level, const char* tag, const char* message) const
{
    if (level > minLevel_) {
        return false;
    }
    if (!TagAllowed(tag)) {
        return false;
    }
    if (TagExcluded(tag)) {
        return false;
    }
    if (!keywordFilter_.empty()) {
        const std::string_view text(message == nullptr ? "" : message);
        if (keywordRegex_ && keywordRegexCompiled_) {
            // A compiled pattern needs the iterator overload; plain search stays allocation-free.
            if (!std::regex_search(text.begin(), text.end(), keywordRegexPattern_)) {
                return false;
            }
        } else {
            if (text.find(keywordFilter_) == std::string_view::npos) {
                return false;
            }
        }
    }
    return true;
}

void LogDomain::SendEntry(uint64_t sequence, int64_t timestampNs, int64_t generatedAtNs, int level,
    const char* tag, const char* message, int64_t threadId, bool truncated)
{
    // Built by hand instead of via a single stream: at ~10k entries/s the stream machinery dominated
    // the cost of pushing a single log line. Only the timestamp is formatted with a stream, once per
    // emitted event.
    // `text` carries the message only — the tag travels in the `kmpTag` field, so copied/exported
    // log lines are not prefixed with a synthetic "[tag]" that the caller never wrote.
    const std::string tagEscaped = EscapeJson(tag == nullptr ? "" : tag);
    const std::string messageEscaped = EscapeJson(message == nullptr ? "" : message);
    const std::string timestamp = FormatTimestamp(timestampNs);

    std::string params;
    params.reserve(tagEscaped.size() + messageEscaped.size() + RESPONSE_RESERVE_BYTES);
    params += "{\"entry\":{\"source\":\"other\",\"level\":\"";
    params += CdpLevel(level);
    params += "\",\"text\":\"";
    params += messageEscaped;
    params += "\",\"timestamp\":";
    params += timestamp;
    params += ",\"kmpTag\":\"";
    params += tagEscaped;
    params += "\",\"kmpSeq\":\"";
    params += std::to_string(sequence);
    params += "\",\"kmpGeneratedAtNs\":\"";
    params += std::to_string(generatedAtNs);
    params += "\",\"kmpThreadId\":\"";
    params += std::to_string(threadId);
    // Truncation is reported so a clipped message never looks like a complete one.
    params += truncated ? "\",\"kmpTruncated\":true}}" : "\",\"kmpTruncated\":false}}";
    session_.SendEvent("Log.entryAdded", params);
}

} // namespace debug_agent
} // namespace kmp

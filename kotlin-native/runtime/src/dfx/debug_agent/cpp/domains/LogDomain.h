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

#ifndef DFX_DEBUG_AGENT_DOMAINS_LOG_DOMAIN_H
#define DFX_DEBUG_AGENT_DOMAINS_LOG_DOMAIN_H

#include <cstdint>
#include <regex>
#include <optional>
#include <string>
#include <vector>

#include "CdpDomain.h"

namespace kmp {
namespace debug_agent {
class CdpSession;

// CDP Log Domain: filtering, consuming the unconsumed ring backlog on Log.enable, and incremental push.
class LogDomain : public CdpDomain {
public:
    explicit LogDomain(CdpSession& session) noexcept;

    bool HandleMethod(const std::string& method, int id, const std::string& params, std::string& outResponse) override;
    /**
     * Consumes at most `maxTake` backlog records and pushes the matching ones. `maxTake` is bounded
     * by the outbound pipeline so a slow Host leaves records in the ring (where the backlog and its
     * drop accounting live) instead of piling them up in the session event queue.
     */
    void PublishPendingLogEvents(size_t maxTake);

    // CDP log levels: the same numbering as the runtime log levels (1 = Error .. 4 = Debug).
    // Named so that the level mapping and the default filter carry no bare numbers.
    static constexpr int LOG_LEVEL_ERROR = 1;
    static constexpr int LOG_LEVEL_WARNING = 2;
    static constexpr int LOG_LEVEL_INFO = 3;
    static constexpr int LOG_LEVEL_DEBUG = 4;

private:
    struct FilterParameters {
        std::optional<std::string> tag;
        std::optional<std::string> minLevel;
        std::optional<std::string> keyword;
        std::optional<std::string> exclude;
        std::optional<bool> keywordRegex;
    };

    std::string ParseFilterParameters(int id, const std::string& params, FilterParameters& filter) const;
    void CommitFilter(const FilterParameters& filter, int nextMinLevel, bool useRegex, std::regex compiled);
    /** Log.setFilter: validate the whole payload, then commit it; never leave a half-applied filter. */
    bool HandleSetFilter(int id, const std::string& params, std::string& outResponse);
    /** Log.enable: enable, backfill the unconsumed backlog, and report 30005 when records were lost. */
    bool HandleEnable(int id, std::string& outResponse);
    bool HandleDisable(int id, std::string& outResponse);
    bool HandleClear(int id, std::string& outResponse);
    /**
     * Rejects an empty `tag`; an absent tag is accepted.
     * @return an error response, or an empty string when the request may be committed.
     */
    std::string ParseTagParam(int id, bool hasTag, const std::string& tag) const;
    /**
     * Resolves the `minLevel` name into `nextMinLevel`; an absent value keeps the current level.
     * @return an error response, or an empty string when the request may be committed.
     */
    std::string ParseMinLevelParam(int id, bool hasMinLevel, const std::string& minLevel,
        int& nextMinLevel) const;
    /**
     * Compiles `keyword` once the request is known to be a regular-expression filter.
     * @return an error response, or an empty string when the request may be committed.
     */
    std::string ParseRegexParam(int id, bool useRegex, const std::string& keyword,
        std::regex& compiled) const;
    /** Pushes the 30005 notice describing the records this backfill lost. */
    bool SendEvictedNotice(size_t returned, uint64_t newlyLost, uint64_t capacity);
    void ReportBackfillEvictions();
    /** Pushes the 30005 notice for records the stream lost; one per overflow episode. */
    bool SendStreamEvictedNotice(uint64_t newlyLost, uint64_t capacity);
    /** Reports collected stream evictions once the stream caught up or a whole ring was lost. */
    void ReportStreamEvictions(size_t maxTake, size_t delivered);

    bool Matches(int level, const char* tag, const char* message) const;
    /** Tag filter: '*', an exact tag, a comma-separated list, or a prefix wildcard (gc*). */
    bool TagAllowed(const char* tag) const;
    /** Exclude filter: same syntax as tagFilter_, but any hit drops the record. */
    bool TagExcluded(const char* tag) const;
    void SendEntry(uint64_t sequence, int64_t timestampNs, int64_t generatedAtNs, int level,
        const char* tag, const char* message, int64_t threadId, bool truncated);

    /** Rebuilds the parsed view of tagFilter_ so matching needs no per-entry allocation. */
    void ParseTagFilter();
    /** Same for excludeFilter_. */
    void ParseExcludeFilter();

    CdpSession& session_;
    bool enabled_ = false;
    /** Ring evictions not yet announced while streaming, summed across rounds. */
    uint64_t evictedSinceNotice_ = 0;
    uint64_t backfillWindow_ = 0;
    uint64_t pendingBackfillDrops_ = 0;
    size_t pendingBackfillReturned_ = 0;
    uint64_t pendingBackfillFirstWindow_ = 0;
    uint64_t pendingBackfillLastWindow_ = 0;
    uint64_t streamFirstWindow_ = 0;
    uint64_t streamLastWindow_ = 0;
    std::string tagFilter_ = "*";
    // Parsed form of tagFilter_: exact names, prefix names (wildcard minus '*'), and "accept all".
    bool tagAll_ = true;
    std::vector<std::string> tagExact_;
    std::vector<std::string> tagPrefix_;
    // Exclude filter, applied on top of tagFilter_ so "hide the framework" needs no white list of
    // every business tag. Same syntax; empty (the default) excludes nothing.
    std::string excludeFilter_;
    bool excludeAll_ = false;
    std::vector<std::string> excludeExact_;
    std::vector<std::string> excludePrefix_;
    std::string keywordFilter_;
    bool keywordRegex_ = false;
    std::regex keywordRegexPattern_;
    bool keywordRegexCompiled_ = false;
    /** Default level filter: Debug (everything). Levels: Error .. Debug. */
    int minLevel_ = LOG_LEVEL_DEBUG;
};

} // namespace debug_agent
} // namespace kmp

#endif // DFX_DEBUG_AGENT_DOMAINS_LOG_DOMAIN_H

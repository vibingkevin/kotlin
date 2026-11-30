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

#pragma once

#include <array>
#include <cstdint>
#include <mutex>
#include <vector>

namespace dfx {
// Tag capacity of one log record, NUL terminator included.
constexpr size_t TAG_CAPACITY = 32;
// Body capacity of one log record: 1024 B (1 KB).
constexpr size_t MESSAGE_CAPACITY = 1024;

// Fixed-capacity snapshot of a RuntimeLog entry: log capture never allocates at runtime.
struct LogRecord {
    uint64_t seq = 0;
    int64_t timestampNs = 0;
    // Wall-clock time when the application log was produced (epoch ns), recorded by the RuntimeLog
    // exit point; the host tool uses it for end-to-end "produced -> shown in host" latency.
    int64_t generatedAtNs = 0;
    int64_t threadId = 0;
    int level = 0;
    char tag[TAG_CAPACITY] = {};
    char message[MESSAGE_CAPACITY] = {};
    bool truncated = false;
};

/**
 * Bounded single-consumer queue between log producers and the Debug Agent, not a history window.
 *
 * Producers append from any thread; the one agent that has log enabled drains it through
 * TakePending(): a record is removed when it is read, so a later Log.enable / reconnect cannot
 * replay what was already delivered. The queue therefore serves two purposes only:
 *   a) hold the recent logs produced before a consumer attached (backfill on connect);
 *   b) absorb a burst when the producer outruns the consumer (backpressure).
 *
 * When the backlog is full, eviction prefers the OLDEST non-Error record: an Error line is never
 * evicted to make room for a warning/info/debug line, and when every unconsumed record is an Error
 * an incoming non-Error record is dropped instead of evicting one of them.
 */
class LogRingBuffer {
public:
    static LogRingBuffer& Instance() noexcept;

    /** One captured console record on its way into the ring. Tag/message are borrowed. */
    struct LogEntry {
        int level;
        const char* tag;
        const char* message;
        int64_t threadId;
        int64_t timestampNs;
        int64_t generatedAtNs;
        bool truncated = false;
    };

    void Append(const LogEntry& entry) noexcept;

    /**
     * Removes and returns up to `max` oldest unconsumed records in ascending sequence order.
     * Taken records are gone: a later enable sees only records appended after this call.
     */
    std::vector<LogRecord> TakePending(size_t max);

    /** Number of unconsumed records waiting for the consumer (0 .. CAPACITY). */
    size_t PendingCount() const noexcept;

    /** Drops every unconsumed record (the Host cleared its view: nothing may be replayed). */
    void ClearPending() noexcept;

    /** Cumulative number of records evicted (or rejected) because the backlog was full. */
    uint64_t DroppedCount() const noexcept;

    /** Evictions since the previous call; reset on read (used to emit one 30005 per window). */
    uint64_t TakeDroppedDelta() noexcept;

    // The device buffers at most 1024 entries. At a worst-case 10k entries/s that covers about
    // 102 ms, far more than the IO thread poll period (5 ms), so entries are not overwritten
    // before the next read; it costs about 1.1 MB of static memory (1024 x ~1088 B).
    static constexpr size_t CAPACITY = 1024;
    /** Externally visible capacity: Log.enable backfill stats report it (one 30005 criterion). */
    static constexpr size_t Capacity() noexcept
    {
        return CAPACITY;
    }

private:

    LogRingBuffer() = default;
    ~LogRingBuffer() = default;

    LogRingBuffer(const LogRingBuffer&) = delete;
    LogRingBuffer& operator=(const LogRingBuffer&) = delete;

    /** A slot is live while its sequence is newer than the highest consumed one. */
    bool IsLiveLocked(const LogRecord& record) const noexcept
    {
        return record.seq > consumedSeq_;
    }

    size_t FindFreeSlotLocked() const noexcept;
    size_t FindOldestLiveLocked() const noexcept;
    size_t FindOldestNonErrorLocked() const noexcept;

    void WriteRecordLocked(size_t index, uint64_t sequence, const LogEntry& entry) noexcept;

    std::array<LogRecord, CAPACITY> records_{};
    mutable std::mutex mutex_;
    uint64_t nextSequence_ = 1;
    /** Highest sequence handed to the consumer; everything at or below it is free space. */
    uint64_t consumedSeq_ = 0;
    size_t pending_ = 0;
    /** Live records whose level is not Error, maintained so an Error-only backlog stays O(1). */
    size_t nonErrorCount_ = 0;
    /**
     * False while slot (seq-1)%CAPACITY still holds that sequence for every live record. An
     * error-protection eviction writes a newer record into an older slot, which breaks that
     * layout; the flag makes the common path O(1) and only the skewed path scan.
     */
    bool skewed_ = false;
    uint64_t droppedCount_ = 0;
    uint64_t droppedSinceTake_ = 0;
};

} // namespace dfx

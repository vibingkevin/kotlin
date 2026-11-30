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

#include "log/LogRingBuffer.h"

#include <algorithm>
#include <cstring>

namespace dfx {
namespace {
// Level numbering matches the DFX level mapping used by the log domains (1 = Error).
constexpr int ERROR_LEVEL = 1;
// A UTF-8 continuation byte carries 10xxxxxx: a 0xC0 mask with a 0x80 value.
constexpr unsigned char UTF8_CONTINUATION_MASK = 0xC0;
constexpr unsigned char UTF8_CONTINUATION_BITS = 0x80;

bool CopyString(char* destination, size_t destinationSize, const char* source) noexcept
{
    if (destinationSize == 0) {
        return source != nullptr && source[0] != '\0';
    }
    if (source == nullptr) {
        destination[0] = '\0';
        return false;
    }

    const size_t sourceLength = std::strlen(source);
    size_t copiedLength = sourceLength < destinationSize - 1 ? sourceLength : destinationSize - 1;
    if (copiedLength < sourceLength) {
        // Cutting inside a multi-byte UTF-8 sequence would store an invalid byte sequence, and the
        // JSON escaper passes those bytes through unchanged, so a record could break the Host's
        // text frame. Step back to the last complete sequence instead: the cut position is a
        // continuation byte only when its lead byte was copied.
        while (copiedLength > 0 && (static_cast<unsigned char>(source[copiedLength]) & UTF8_CONTINUATION_MASK) ==
            UTF8_CONTINUATION_BITS) {
            --copiedLength;
        }
    }
    std::copy_n(source, copiedLength, destination);
    destination[copiedLength] = '\0';
    return sourceLength > copiedLength;
}

} // namespace

LogRingBuffer& LogRingBuffer::Instance() noexcept
{
    static LogRingBuffer buffer;
    return buffer;
}

void LogRingBuffer::WriteRecordLocked(size_t index, uint64_t sequence, const LogEntry& entry) noexcept
{
    LogRecord& record = records_[index];
    // The slot either holds a consumed/empty record (free slot) or the live victim of an eviction.
    if (IsLiveLocked(record) && record.level != ERROR_LEVEL && nonErrorCount_ > 0) {
        --nonErrorCount_;
    }

    // Only the string payloads need clearing: CopyString always NUL-terminates what it writes,
    // so zeroing the whole 1 KB message buffer on every append is wasted work.
    record.tag[0] = '\0';
    record.message[0] = '\0';
    record.seq = sequence;
    record.timestampNs = entry.timestampNs;
    record.generatedAtNs = entry.generatedAtNs;
    record.threadId = entry.threadId;
    record.level = entry.level;
    const bool tagTruncated = CopyString(record.tag, sizeof(record.tag), entry.tag);
    const bool messageTruncated = CopyString(record.message, sizeof(record.message), entry.message);
    record.truncated = entry.truncated || tagTruncated || messageTruncated;
    if (entry.level != ERROR_LEVEL) {
        ++nonErrorCount_;
    }
}

void LogRingBuffer::Append(const LogEntry& entry) noexcept
{
    std::lock_guard lock(mutex_);

    // Only a written record consumes its sequence number. Every O(1) shortcut below rests on one
    // invariant: the natural slot of the next sequence holds the oldest live record. That holds
    // only while no sequence in between is missing, so a record that ends up not being written
    // must not take a number either - otherwise the natural slot holds the second-oldest record,
    // the eviction drops that one, and the oldest stays pinned until the next full drain.
    if (pending_ == CAPACITY && nonErrorCount_ == 0 && entry.level != ERROR_LEVEL) {
        // Every live record is an Error: protect them and drop this non-Error record instead.
        ++droppedCount_;
        ++droppedSinceTake_;
        return;
    }

    const uint64_t sequence = nextSequence_;
    const size_t natural = static_cast<size_t>((sequence - 1) % CAPACITY);

    // Fast path: the backlog still has room, so the record is queued without losing anything.
    if (pending_ < CAPACITY) {
        // Without skew the natural slot is the newest one and therefore free; an error-protection
        // eviction can leave the natural slot occupied while a consumed slot is free, so only that
        // (rare) layout needs the scan.
        const size_t index = (!skewed_ && !IsLiveLocked(records_[natural])) ? natural : FindFreeSlotLocked();
        WriteRecordLocked(index, sequence, entry);
        ++nextSequence_;
        ++pending_;
        return;
    }

    // Backlog full: evict the oldest non-Error record whenever one exists.
    size_t victim = CAPACITY;
    if (nonErrorCount_ > 0) {
        // In the unskewed layout the natural slot is the oldest live record, so it is also the
        // oldest non-Error whenever it is not an Error itself: keep that case O(1).
        if (!skewed_ && IsLiveLocked(records_[natural]) && records_[natural].level != ERROR_LEVEL) {
            victim = natural;
        } else {
            victim = FindOldestNonErrorLocked();
        }
    } else {
        // Every live record is an Error and so is this one: the oldest Error has to go.
        victim = (!skewed_ && IsLiveLocked(records_[natural])) ? natural : FindOldestLiveLocked();
    }
    if (victim == CAPACITY) {
        return;   // defensive: pending_ == CAPACITY guarantees one live slot, and no sequence is spent
    }

    if (victim != natural) {
        // The new record now lives outside its natural slot: the O(1) layout assumptions no longer
        // hold until the queue is drained completely.
        skewed_ = true;
    }
    WriteRecordLocked(victim, sequence, entry);
    ++nextSequence_;
    ++droppedCount_;
    ++droppedSinceTake_;
}

size_t LogRingBuffer::FindFreeSlotLocked() const noexcept
{
    for (size_t index = 0; index < CAPACITY; ++index) {
        if (!IsLiveLocked(records_[index])) {
            return index;
        }
    }
    return 0; // defensive: only reachable if pending_ under-counts the live records
}

size_t LogRingBuffer::FindOldestLiveLocked() const noexcept
{
    size_t victim = CAPACITY;
    uint64_t victimSeq = ~uint64_t{0};
    for (size_t index = 0; index < CAPACITY; ++index) {
        const LogRecord& candidate = records_[index];
        if (!IsLiveLocked(candidate)) {
            continue;
        }
        if (candidate.seq < victimSeq) {
            victim = index;
            victimSeq = candidate.seq;
        }
    }
    return victim;
}

size_t LogRingBuffer::FindOldestNonErrorLocked() const noexcept
{
    size_t victim = CAPACITY;
    uint64_t victimSeq = ~uint64_t{0};
    for (size_t index = 0; index < CAPACITY; ++index) {
        const LogRecord& candidate = records_[index];
        if (!IsLiveLocked(candidate) || candidate.level == ERROR_LEVEL) {
            continue;
        }
        if (candidate.seq < victimSeq) {
            victim = index;
            victimSeq = candidate.seq;
        }
    }
    return victim;
}

std::vector<LogRecord> LogRingBuffer::TakePending(size_t max)
{
    std::lock_guard lock(mutex_);

    std::vector<LogRecord> result;
    if (max == 0 || pending_ == 0) {
        return result;
    }

    // Slots are not sequence-ordered once an error-protection eviction wrote out of place, so
    // collect the live records and pick the oldest `max` instead of walking the modulo order.
    std::vector<const LogRecord*> live;
    live.reserve(pending_);
    for (const auto& record : records_) {
        if (IsLiveLocked(record)) {
            live.push_back(&record);
        }
    }

    const size_t count = std::min(max, live.size());
    std::partial_sort(live.begin(), live.begin() + count, live.end(),
        [](const LogRecord* lhs, const LogRecord* rhs) { return lhs->seq < rhs->seq; });

    result.reserve(count);
    for (size_t index = 0; index < count; ++index) {
        const LogRecord* record = live[index];
        result.push_back(*record);
        if (record->level != ERROR_LEVEL && nonErrorCount_ > 0) {
            --nonErrorCount_;
        }
    }
    consumedSeq_ = result.back().seq;
    pending_ -= std::min(count, pending_);
    if (pending_ == 0) {
        // Nothing live is left: the next append starts a fresh, unskewed layout.
        skewed_ = false;
        nonErrorCount_ = 0;
    }
    return result;
}

size_t LogRingBuffer::PendingCount() const noexcept
{
    std::lock_guard lock(mutex_);
    return pending_;
}

void LogRingBuffer::ClearPending() noexcept
{
    std::lock_guard lock(mutex_);
    // Everything written so far counts as consumed: the slots become free, and a later enable
    // starts from the records produced after this call.
    consumedSeq_ = nextSequence_ - 1;
    pending_ = 0;
    nonErrorCount_ = 0;
    skewed_ = false;
}

uint64_t LogRingBuffer::DroppedCount() const noexcept
{
    std::lock_guard lock(mutex_);
    return droppedCount_;
}

uint64_t LogRingBuffer::TakeDroppedDelta() noexcept
{
    std::lock_guard lock(mutex_);
    const uint64_t dropped = droppedSinceTake_;
    droppedSinceTake_ = 0;
    return dropped;
}

} // namespace dfx

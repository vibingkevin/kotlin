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

#ifndef DFX_DEBUG_AGENT_CDP_SESSION_H
#define DFX_DEBUG_AGENT_CDP_SESSION_H

#include <cstdint>
#include <memory>
#include <deque>
#include <mutex>
#include <string>
#include <unordered_map>
#include <vector>

#include "CdpDomain.h"

namespace kmp {
namespace debug_agent {
class LogDomain;
class KMPLockDomain;
bool extractJsonInt64Field(const std::string& json, const char* key, int64_t& out);

// L2 CDP session / dispatcher: JSON-RPC routing and the event-send extension point.
class CdpSession {
public:
    /** One CDP transport session: owns the domains and the pending-event queue. */
    CdpSession();
    ~CdpSession();

    CdpSession(const CdpSession&) = delete;
    CdpSession& operator=(const CdpSession&) = delete;

    /** Registers a domain under `prefix` ("Log." etc.); the session takes ownership of `domain`. */
    void RegisterDomain(const std::string& prefix, std::unique_ptr<CdpDomain> domain);

    /** Handle an inbound CDP JSON-RPC text frame and return the outbound response (empty means no
     * reply is needed). */
    std::string HandleMessage(const std::string& message);

    // Pending-event queue cap: one publish round enqueues at most the ring capacity (1024), and
    // 1024 < 8192, so the normal path never backs up; 8192 is only the fallback level for a Host
    // that stops reading for a long time (drops the oldest and counts it toward 30004).
    static constexpr size_t MAX_PENDING_EVENTS = 8192;

    /** Enqueue a CDP event; when the queue is full, the earliest event is dropped (counted in
     * droppedEvents_). */
    void SendEvent(const std::string& method, const std::string& paramsJson);
    /** Take and reset the number of events dropped because the queue was full (the IO thread
     * reports it as 30004). */
    uint64_t TakeDroppedEvents() noexcept;
    /** Report one event carrying a business code (Log.entryAdded plus params.code/detail). */
    bool SendDfxNotice(DfxErrorCode dfxCode, const std::string& detailJson, const std::string& text,
        uint64_t coroutineEpoch = 0);
    /** Notices use reserved capacity and stay pending until admitted to the protected WS window. */
    const std::string* PeekNotice() const noexcept;
    /** Zero denotes a notice unrelated to a coroutine collection epoch. */
    uint64_t PeekNoticeEpoch() const noexcept;
    void PopNotice() noexcept;
    std::vector<std::string> DrainEvents(size_t maxEvents);
    /** Whether events are still pending: the IO thread uses this to run another round at once
     * (without waiting for the poll timeout). */
    bool HasPendingEvents() const noexcept
    {
        std::lock_guard<std::mutex> guard(eventsMutex_);
        return !pendingEvents_.empty() || !pendingNotices_.empty();
    }
    /** Free slots in the event queue: bounds how many log records may leave the ring this round. */
    size_t EventRoom() const noexcept
    {
        std::lock_guard<std::mutex> guard(eventsMutex_);
        return MAX_PENDING_EVENTS - pendingEvents_.size();
    }
    /** Consumes at most `maxTake` backlog records and enqueues the matching events. */
    void PublishPendingLogEvents(size_t maxTake);
    void PublishPendingDomainEvents();

    /** Profiler-raw closed after post-stop drain (control session may still be connected). */
    void NotifyProfilerHostStreamDrained() noexcept;

private:
    // SendEvent may be called from a domain-owned worker thread (KMPMemory's poll or KMPHeap's dump
    // worker), while the IO thread drains the queue, so both sides of the hand-off are serialized by
    // eventsMutex_.
    mutable std::mutex eventsMutex_;
    std::deque<std::string> pendingEvents_;
    uint64_t droppedEvents_ = 0;
    static constexpr size_t maxPendingNotices = 32;
    struct PendingNotice {
        std::string payload;
        uint64_t coroutineEpoch = 0;
    };
    std::deque<PendingNotice> pendingNotices_;
    // Declared last on purpose: domains are destroyed first, which joins a domain worker thread
    // (and stops it from enqueueing events or notices) before the queues above are destroyed.
    std::vector<std::unique_ptr<CdpDomain>> domains_;
    std::unordered_map<std::string, CdpDomain*> domainByPrefix_;
    LogDomain* logDomain_ = nullptr;
    KMPLockDomain* lockDomain_ = nullptr;
};

} // namespace debug_agent
} // namespace kmp

#endif // DFX_DEBUG_AGENT_CDP_SESSION_H

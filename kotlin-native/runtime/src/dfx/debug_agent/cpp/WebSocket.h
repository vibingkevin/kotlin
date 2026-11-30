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

#ifndef DFX_DEBUG_AGENT_WEBSOCKET_H
#define DFX_DEBUG_AGENT_WEBSOCKET_H

#include <atomic>
#include <cstdint>
#include <cstddef>
#include <functional>
#include <string>
#include <vector>

#include "ProfilingTypes.h"

namespace kmp {
namespace debug_agent {
// Minimal RFC6455 WebSocket (text/close; the server does not mask outbound frames).
class WebSocket {
public:
    static constexpr size_t MAX_FRAME_SIZE = 1024 * 1024;

    /** Return values from writev gather helpers (SendBinaryGather / SendBinaryFromRawSpans). */
    static constexpr int kGatherWriteComplete = 1;
    static constexpr int kGatherWritePartial = 2;

    /** Close status codes exchanged with the Host (RFC 6455 7.4.1). */
    static constexpr uint16_t CLOSE_NORMAL = 1000;
    static constexpr uint16_t CLOSE_PROTOCOL_ERROR = 1002;

    /** What the caller should do after one ReadTextFrame call. */
    enum class ReadResult {
        /** A complete text message is in ReadOutcome::payload; dispatch it. */
        K_FRAME,
        /** A ping or pong was consumed and carried no message: go back to poll. */
        K_CONTROL_ONLY,
        /** The peer closed the session. */
        K_CLOSE,
        /** The frame stream is invalid, or the peer stopped sending. */
        K_ERROR,
    };

    /** One read: the verdict plus the bytes the caller still has to send. */
    struct ReadOutcome {
        ReadResult result = ReadResult::K_ERROR;
        /** Reassembled text payload, set when result == K_FRAME. */
        std::string payload;
        /** PONG reply produced while handling a ping; empty when there was none. */
        std::string reply;
        /** A PONG arrived, so the session is alive. */
        bool sawPong = false;
    };

    /** Completes the handshake and sends "101 Switching Protocols"; returns true on success. */
    static bool PerformHandshake(int fd, const std::string& clientKey);

    /** Delivers a reply produced between fragments; false means the caller's link is gone. */
    using ControlReplySink = std::function<bool(std::string&&)>;

    /**
     * Reads one text message, reassembling fragments up to MAX_FRAME_SIZE and answering keepalive
     * frames. A control frame that carries no message returns K_CONTROL_ONLY at once so the caller
     * can go back to poll: an idle session must neither time out nor keep the IO thread away from
     * the log queue while it waits for a frame that may never come. `abort`, when given, is polled
     * between read slices: once it turns true the read gives up immediately, so a half-sent frame
     * cannot hold the caller's lock through Stop().
     *
     * A ping that arrives between fragments is answered through `controlReply` immediately: the
     * peer may be waiting for that pong before it sends the next fragment, and holding the reply
     * back until the message ends would stall both sides until the read timeout fires. Without a
     * sink the reply is still reported in ReadOutcome::reply, for callers that prefer to send it
     * when the call returns.
     */
    static ReadOutcome ReadTextFrame(int fd, const std::atomic<bool>* abort = nullptr,
                                     const ControlReplySink* controlReply = nullptr,
                                     std::string* partialPayload = nullptr,
                                     bool* fragmented = nullptr);

    /** Appends an empty ping frame; used as the liveness probe for the Host session. */
    static void AppendPingFrame(std::string& out);

    /**
     * Appends a text frame (unmasked, server side) to out so several frames share one write.
     * Returns false and appends nothing when the payload exceeds MAX_FRAME_SIZE: such a response
     * cannot be framed, so the caller has to tell the Host instead of leaving it waiting.
     */
    [[nodiscard]] static bool AppendFrame(std::string& out, const std::string& payload);

    /**
     * Appends a close frame.
     *
     * Status codes: CLOSE_NORMAL for a normal closure and CLOSE_PROTOCOL_ERROR for a protocol
     * error; the agent additionally uses private codes for "session busy" (a second Host was
     * rejected) and for a deliberate shutdown. Previously an empty close frame made the client
     * see "no status code", the same as a bare TCP EOF once the process is killed, so the panel
     * showed "still connected".
     */
    static void AppendCloseFrame(std::string& out, uint16_t code = CLOSE_NORMAL);

    /**
     * Non-blocking write: bytes written, 0 on EAGAIN/EWOULDBLOCK, -1 on error.
     * A vanished peer cannot raise SIGPIPE here: this process also hosts the application being
     * debugged, so the default action of that signal would kill the app, not just the connection.
     */
    static ssize_t WriteSome(int fd, const char* data, size_t len);

    /** Writes every byte of one buffer (the HTTP discovery responses too); false when the peer
     *  is gone or the socket accepts no more right now. */
    static bool WriteAll(int fd, const char* data, size_t len);

    /** Sends a close frame (profiler-raw teardown and duplicate stream replacement). */
    static bool SendCloseFrame(int fd);

    /**
     * Zero-copy binary WS frame: header + up to two payload spans via writev.
     * Returns 1 = all bytes written; 0 = EAGAIN and nothing sent; -1 = error; 2 = partial (leftover).
     */
    static int SendBinaryGather(int fd, const void* span0, size_t bytes0, const void* span1, size_t bytes1,
        uint16_t sampleCount, std::string* leftover);

    /**
     * Host profiler-raw: writev wire samples from ring slots without an intermediate pack buffer.
     */
    static int SendBinaryFromRawSpans(int fd, const kotlin::dfx::profiling::RawStreamSpan& a,
        const kotlin::dfx::profiling::RawStreamSpan& b, size_t maxCount, std::string* leftover, size_t* outSent);

    /** Dual budget (1 MiB wire payload + writev iov cap): longest prefix that fits one binary frame. */
    static size_t PlanRawWireGatherSampleCount(
        const kotlin::dfx::profiling::RawStreamSpan& a,
        const kotlin::dfx::profiling::RawStreamSpan& b,
        size_t maxCount) noexcept;
};

} // namespace debug_agent
} // namespace kmp

#endif // DFX_DEBUG_AGENT_WEBSOCKET_H

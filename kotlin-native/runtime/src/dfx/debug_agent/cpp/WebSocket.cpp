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

#include "WebSocket.h"

#include <algorithm>
#include <array>
#include <atomic>
#include <chrono>
#include <cstddef>
#include <cstdio>
#include <cerrno>
#include <cstring>
#include <poll.h>
#include <sstream>
#include <sys/socket.h>
#include <sys/uio.h>
#include <unistd.h>

#include "ProfilingTypes.h"

namespace kmp {
namespace debug_agent {
namespace {
// Fixed RFC6455 GUID
constexpr const char* WEB_SOCKET_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";

// Bit width of the 32-bit rotate used by SHA-1.
constexpr uint32_t ROTATE_BITS = 32;

// SHA-1 consumes 64-byte blocks.
constexpr size_t SHA1_BLOCK_BYTES = 64;

// Upper bound for one frame-header read: a silent peer must not pin the IO thread.
constexpr int FRAME_READ_TIMEOUT_MS = 5000;

// Upper bound for one frame-payload read; a full-sized frame legitimately needs longer.
constexpr int PAYLOAD_READ_TIMEOUT_MS = 10000;

// Granularity of the wait inside a frame read: the IO thread holds the agent mutex while it
// parses, so it must be able to notice an abort request within this slice.
constexpr int POLL_SLICE_MS = 100;

// SHA-1 geometry: five state words fed by an 80-word schedule expanded from 16 32-bit words.
constexpr size_t STATE_WORDS = 5;
constexpr size_t SCHEDULE_WORDS = 80;
constexpr size_t BLOCK_WORDS = 16;
constexpr size_t WORD_BYTES = 4;
constexpr size_t BITS_PER_BYTE = 8;

// Positions of the five state words inside Sha1::h.
constexpr size_t STATE_A = 0;
constexpr size_t STATE_B = 1;
constexpr size_t STATE_C = 2;
constexpr size_t STATE_D = 3;
constexpr size_t STATE_E = 4;

// Message-schedule recurrence: w[i] = rol(w[i-3] ^ w[i-8] ^ w[i-14] ^ w[i-16], 1).
constexpr size_t SCHEDULE_LAG3 = 3;
constexpr size_t SCHEDULE_LAG8 = 8;
constexpr size_t SCHEDULE_LAG14 = 14;
constexpr size_t SCHEDULE_WINDOW = 16;

// SHA-1 runs 80 rounds as four 20-round blocks, each with its own mixing function.
constexpr int ROUND_COUNT = 80;
constexpr int ROUND_BLOCK = 20;
constexpr int ROUND_BLOCK2_END = 40;
constexpr int ROUND_BLOCK3_END = 60;
constexpr unsigned ROTATE_A = 5;
constexpr unsigned ROTATE_B = 30;

// Digest layout: 20 output bytes, a 56-byte tail, then the 8-byte big-endian bit length.
constexpr size_t DIGEST_BYTES = 20;
constexpr size_t BLOCK_TAIL_BYTES = 56;
constexpr size_t LENGTH_FIELD_BYTES = 8;
constexpr uint32_t BYTE_MASK = 0xFF;

// Base64: every 3-byte group becomes a quartet of 6-bit lanes selected by a 63 mask.
constexpr size_t BASE64_GROUP = 3;
constexpr size_t BASE64_QUARTET = 4;
constexpr size_t BASE64_BYTE1 = 1;
constexpr size_t BASE64_BYTE2 = 2;
constexpr uint32_t BASE64_MASK = 63;
constexpr unsigned BASE64_SHIFT18 = 18;
constexpr unsigned BASE64_SHIFT16 = 16;
constexpr unsigned BASE64_SHIFT12 = 12;
constexpr unsigned BASE64_SHIFT6 = 6;

// RFC6455 framing: fixed header sizes, the 7/16/64-bit length forms and their boundaries.
constexpr size_t HEADER_BYTES = 2;
constexpr size_t LEN_FIELD2_BYTES = 2;
constexpr size_t LEN_FIELD8_BYTES = 8;
constexpr size_t MASK_KEY_BYTES = 4;
constexpr size_t CLOSE_FRAME_FIXED_BYTES = 2;
constexpr size_t MAX7_BIT_PAYLOAD = 125;
constexpr uint8_t PAYLOAD_LEN7 = 126;
constexpr uint8_t PAYLOAD_LEN16 = 127;

// Opcodes and the header bit fields the agent inspects.
constexpr uint8_t OPCODE_CONTINUATION = 0x0;
constexpr uint8_t OPCODE_TEXT = 0x1;
constexpr uint8_t OPCODE_BINARY = 0x2;
constexpr uint8_t OPCODE_CLOSE = 0x8;
constexpr uint8_t OPCODE_PING = 0x9;
constexpr uint8_t OPCODE_PONG = 0xA;
constexpr uint8_t FIN_BIT = 0x80;
constexpr uint8_t MASK_BIT = 0x80;
constexpr uint8_t LENGTH64_RESERVED_BIT = 0x80;
constexpr uint8_t CONTROL_OPCODE_BIT = 0x08;
constexpr uint8_t RSV_BITS_MASK = 0x70;
constexpr uint8_t OPCODE_MASK = 0x0F;
constexpr uint8_t LEN7_MASK = 0x7F;
constexpr uint8_t TEXT_FRAME_HEADER = 0x81;  // FIN set, opcode 0x1 (text)
constexpr uint8_t BINARY_FRAME_HEADER = static_cast<uint8_t>(FIN_BIT | OPCODE_BINARY); // 0x82
constexpr uint8_t PING_FRAME_HEADER = 0x89;  // FIN set, opcode 0x9 (ping)
constexpr uint8_t PONG_FRAME_HEADER = 0x8A;  // FIN set, opcode 0xA (pong)
constexpr uint8_t CLOSE_FRAME_HEADER = 0x88;  // FIN set, opcode 0x8 (close)
constexpr uint16_t CLOSE_STATUS_MINIMUM = 1000;
constexpr uint16_t CLOSE_STATUS_RESERVED_1004 = 1004;
constexpr uint16_t CLOSE_STATUS_NO_STATUS_RECEIVED = 1005;
constexpr uint16_t CLOSE_STATUS_ABNORMAL_CLOSURE = 1006;
constexpr uint16_t CLOSE_STATUS_LAST_STANDARD = 1014;
constexpr uint16_t CLOSE_STATUS_FIRST_REGISTERED = 3000;
constexpr uint16_t CLOSE_STATUS_LAST_PRIVATE = 4999;
constexpr uint8_t ASCII_MAX_CODE_POINT = 0x7F;
constexpr uint8_t UTF8_TWO_BYTE_PREFIX_MASK = 0xE0;
constexpr uint8_t UTF8_TWO_BYTE_PREFIX = 0xC0;
constexpr uint8_t UTF8_THREE_BYTE_PREFIX_MASK = 0xF0;
constexpr uint8_t UTF8_THREE_BYTE_PREFIX = 0xE0;
constexpr uint8_t UTF8_FOUR_BYTE_PREFIX_MASK = 0xF8;
constexpr uint8_t UTF8_FOUR_BYTE_PREFIX = 0xF0;
constexpr uint8_t UTF8_CONTINUATION_PREFIX_MASK = 0xC0;
constexpr uint8_t UTF8_CONTINUATION_PREFIX = 0x80;
constexpr uint8_t UTF8_CONTINUATION_BITS_MASK = 0x3F;
constexpr uint8_t UTF8_TWO_BYTE_INITIAL_BITS_MASK = 0x1F;
constexpr uint8_t UTF8_THREE_BYTE_INITIAL_BITS_MASK = 0x0F;
constexpr uint8_t UTF8_FOUR_BYTE_INITIAL_BITS_MASK = 0x07;
constexpr unsigned UTF8_CONTINUATION_SHIFT_BITS = 6;
constexpr size_t TWO_BYTE_UTF8_CONTINUATION_COUNT = 1;
constexpr size_t THREE_BYTE_UTF8_CONTINUATION_COUNT = 2;
constexpr size_t FOUR_BYTE_UTF8_CONTINUATION_COUNT = 3;
constexpr uint32_t MIN_TWO_BYTE_UTF8_CODE_POINT = 0x80;
constexpr uint32_t MIN_THREE_BYTE_UTF8_CODE_POINT = 0x800;
constexpr uint32_t MIN_FOUR_BYTE_UTF8_CODE_POINT = 0x10000;
constexpr uint32_t UTF8_HIGH_SURROGATE_START = 0xD800;
constexpr uint32_t UTF8_LOW_SURROGATE_END = 0xDFFF;
constexpr uint32_t UTF8_MAX_CODE_POINT = 0x10FFFF;

// SHA-1 constants (RFC 3174): initial state, per-round K values and the padding byte.
constexpr uint32_t INIT_STATE_A = 0x67452301u;
constexpr uint32_t INIT_STATE_B = 0xEFCDAB89u;
constexpr uint32_t INIT_STATE_C = 0x98BADCFEu;
constexpr uint32_t INIT_STATE_D = 0x10325476u;
constexpr uint32_t INIT_STATE_E = 0xC3D2E1F0u;
constexpr uint32_t ROUND_K1 = 0x5A827999u;
constexpr uint32_t ROUND_K2 = 0x6ED9EBA1u;
constexpr uint32_t ROUND_K3 = 0x8F1BBCDCu;
constexpr uint32_t ROUND_K4 = 0xCA62C1D6u;
constexpr uint8_t SHA1_PADDING_BYTE = 0x80;
constexpr size_t MAX_MEDIUM_PAYLOAD = 0xFFFF;
constexpr size_t WS_PREFIX_LEN_7BIT = HEADER_BYTES;
constexpr size_t WS_PREFIX_LEN_16BIT = HEADER_BYTES + LEN_FIELD2_BYTES;
constexpr size_t WS_PREFIX_LEN_64BIT = HEADER_BYTES + LEN_FIELD8_BYTES;
constexpr size_t WS_PREFIX_OPCODE_INDEX = 0;
constexpr size_t WS_PREFIX_LEN_INDICATOR_INDEX = 1;
constexpr size_t WS_PREFIX_MEDIUM_LEN_HIGH_BYTE_INDEX = 2;
constexpr size_t WS_PREFIX_MEDIUM_LEN_LOW_BYTE_INDEX = 3;
constexpr size_t WS_PREFIX_EXT_LEN_PAYLOAD_START_INDEX = 2;
constexpr int K_WS_PAYLOAD_LEN64_BIT_BYTE_COUNT = static_cast<int>(LEN_FIELD8_BYTES);
constexpr int K_WS_PAYLOAD_LEN64_HIGH_BYTE_INDEX = K_WS_PAYLOAD_LEN64_BIT_BYTE_COUNT - 1;
constexpr size_t K_WS_PREFIX_CAPACITY = 26;
constexpr int K_MAX_RAW_SAMPLES_PER_WRITEV_GATHER = 511;
constexpr int K_IOVEC_RESERVED_HEADROOM = 1;
constexpr int K_IOVEC_ENTRIES_PER_SAMPLE = 2;

// Minimal SHA-1 (used for the WebSocket Accept value).
struct Sha1 {
    uint32_t h[STATE_WORDS]{
        INIT_STATE_A, INIT_STATE_B, INIT_STATE_C, INIT_STATE_D, INIT_STATE_E,
    };
    uint64_t totalBits = 0;
    std::array<uint8_t, SHA1_BLOCK_BYTES> block{};
    size_t blockLen = 0;

    static uint32_t Rol(uint32_t v, unsigned bits)
    {
        return (v << bits) | (v >> (ROTATE_BITS - bits));
    }

    void BuildSchedule(const uint8_t* data, uint32_t* w) const
    {
        for (size_t i = 0; i < BLOCK_WORDS; ++i) {
            uint32_t word = 0;
            for (size_t j = 0; j < WORD_BYTES; ++j) {
                word = (word << BITS_PER_BYTE) | data[i * WORD_BYTES + j];
            }
            w[i] = word;
        }
        for (size_t i = BLOCK_WORDS; i < SCHEDULE_WORDS; ++i) {
            const uint32_t mix = w[i - SCHEDULE_LAG3] ^ w[i - SCHEDULE_LAG8] ^
                                 w[i - SCHEDULE_LAG14] ^ w[i - SCHEDULE_WINDOW];
            w[i] = Rol(mix, 1);
        }
    }

    /** The per-round mixing term: the F function result and the addend K. */
    struct RoundTerm {
        uint32_t f;
        uint32_t k;
    };

    static RoundTerm ComputeRoundTerm(int round, uint32_t b, uint32_t c, uint32_t d)
    {
        if (round < ROUND_BLOCK) {
            return {(b & c) | ((~b) & d), ROUND_K1};
        }
        if (round < ROUND_BLOCK2_END) {
            return {b ^ c ^ d, ROUND_K2};
        }
        if (round < ROUND_BLOCK3_END) {
            return {(b & c) | (b & d) | (c & d), ROUND_K3};
        }
        return {b ^ c ^ d, ROUND_K4};
    }

    void ProcessBlock(const uint8_t* data)
    {
        uint32_t w[SCHEDULE_WORDS];
        BuildSchedule(data, w);

        uint32_t a = h[STATE_A];
        uint32_t b = h[STATE_B];
        uint32_t c = h[STATE_C];
        uint32_t d = h[STATE_D];
        uint32_t e = h[STATE_E];
        for (int i = 0; i < ROUND_COUNT; ++i) {
            const RoundTerm term = ComputeRoundTerm(i, b, c, d);
            const uint32_t f = term.f;
            const uint32_t k = term.k;
            const uint32_t temp = Rol(a, ROTATE_A) + f + e + k + w[i];
            e = d;
            d = c;
            c = Rol(b, ROTATE_B);
            b = a;
            a = temp;
        }
        h[STATE_A] += a;
        h[STATE_B] += b;
        h[STATE_C] += c;
        h[STATE_D] += d;
        h[STATE_E] += e;
    }

    void Update(const uint8_t* data, size_t len)
    {
        totalBits += len * BITS_PER_BYTE;
        while (len > 0) {
            const size_t toCopy = std::min(len, SHA1_BLOCK_BYTES - blockLen);
            std::copy_n(data, toCopy, block.begin() + static_cast<std::ptrdiff_t>(blockLen));
            blockLen += toCopy;
            data += toCopy;
            len -= toCopy;
            if (blockLen == SHA1_BLOCK_BYTES) {
                ProcessBlock(block.data());
                blockLen = 0;
            }
        }
    }

    void Update(const std::string& s)
    {
        Update(reinterpret_cast<const uint8_t*>(s.data()), s.size());
    }

    // Appends the 0x80 terminator and the 64-bit length field, zero padding in between.
    void PadTail()
    {
        block[blockLen++] = SHA1_PADDING_BYTE;
        if (blockLen > BLOCK_TAIL_BYTES) {
            while (blockLen < SHA1_BLOCK_BYTES) {
                block[blockLen++] = 0;
            }
            ProcessBlock(block.data());
            blockLen = 0;
        }
        while (blockLen < BLOCK_TAIL_BYTES) {
            block[blockLen++] = 0;
        }
        for (size_t i = 0; i < LENGTH_FIELD_BYTES; ++i) {
            const size_t shift = (LENGTH_FIELD_BYTES - 1 - i) * BITS_PER_BYTE;
            block[blockLen++] = static_cast<uint8_t>((totalBits >> shift) & BYTE_MASK);
        }
    }

    std::array<uint8_t, DIGEST_BYTES> Finalize()
    {
        PadTail();
        ProcessBlock(block.data());

        std::array<uint8_t, DIGEST_BYTES> digest{};
        for (size_t i = 0; i < STATE_WORDS; ++i) {
            for (size_t j = 0; j < WORD_BYTES; ++j) {
                const size_t shift = (WORD_BYTES - 1 - j) * BITS_PER_BYTE;
                digest[i * WORD_BYTES + j] = static_cast<uint8_t>((h[i] >> shift) & BYTE_MASK);
            }
        }
        return digest;
    }
};

std::string Base64Encode(const uint8_t* data, size_t len)
{
    static const char* BASE64_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    std::string out;
    out.reserve(((len + BASE64_GROUP - 1) / BASE64_GROUP) * BASE64_QUARTET);
    for (size_t i = 0; i < len; i += BASE64_GROUP) {
        const bool hasSecond = i + BASE64_BYTE1 < len;
        const bool hasThird = i + BASE64_BYTE2 < len;
        uint32_t n = static_cast<uint32_t>(data[i]) << BASE64_SHIFT16;
        if (hasSecond) {
            n |= static_cast<uint32_t>(data[i + BASE64_BYTE1]) << BITS_PER_BYTE;
        }
        if (hasThird) {
            n |= static_cast<uint32_t>(data[i + BASE64_BYTE2]);
        }
        out.push_back(BASE64_ALPHABET[(n >> BASE64_SHIFT18) & BASE64_MASK]);
        out.push_back(BASE64_ALPHABET[(n >> BASE64_SHIFT12) & BASE64_MASK]);
        out.push_back(hasSecond ? BASE64_ALPHABET[(n >> BASE64_SHIFT6) & BASE64_MASK] : '=');
        out.push_back(hasThird ? BASE64_ALPHABET[n & BASE64_MASK] : '=');
    }
    return out;
}

std::string ComputeWebSocketAccept(const std::string& clientKey)
{
    Sha1 sha1;
    sha1.Update(clientKey);
    sha1.Update(WEB_SOCKET_GUID);
    const auto digest = sha1.Finalize();
    return Base64Encode(digest.data(), digest.size());
}

// Non-blocking write: returns the number of bytes actually written; returns 0 on
// EAGAIN/EWOULDBLOCK and -1 on error. Callers (especially the log event dispatch path)
// must treat "cannot write everything" as backpressure, not as a disconnect.
// The write never raises SIGPIPE. The agent lives inside the application it debugs, where the
// default action of that signal would terminate the app after the Host simply closed the panel;
// MSG_NOSIGNAL reports that case as EPIPE instead. Platforms without the flag disable the signal
// per socket instead (SuppressSigPipe in TcpServer).
ssize_t WriteSomeNoSignal(int fd, const char* data, size_t len)
{
    while (true) {
#if defined(MSG_NOSIGNAL)
        const ssize_t n = ::send(fd, data, len, MSG_NOSIGNAL);
#else
        const ssize_t n = ::send(fd, data, len, 0);
#endif
        if (n >= 0) {
            return n;
        }
        if (errno == EINTR) {
            continue;
        }
        if (errno == EAGAIN || errno == EWOULDBLOCK) {
            return 0;
        }
        return -1;
    }
}

bool WriteAllNoSignal(int fd, const char* data, size_t len)
{
    while (len > 0) {
        const ssize_t n = WriteSomeNoSignal(fd, data, len);
        if (n <= 0) {
            return false;
        }
        data += n;
        len -= static_cast<size_t>(n);
    }
    return true;
}

// Encodes the payload as one RFC6455 text frame appended to out (the server does not mask), so
// that several frames can be coalesced into a single write.
void AppendTextFrame(std::string& out, const std::string& payload)
{
    out.push_back(static_cast<char>(TEXT_FRAME_HEADER));
    if (payload.size() < PAYLOAD_LEN7) {
        out.push_back(static_cast<char>(payload.size()));
        out.append(payload);
        return;
    }
    if (payload.size() <= MAX_MEDIUM_PAYLOAD) {
        out.push_back(static_cast<char>(PAYLOAD_LEN7));
        out.push_back(static_cast<char>((payload.size() >> BITS_PER_BYTE) & BYTE_MASK));
        out.push_back(static_cast<char>(payload.size() & BYTE_MASK));
        out.append(payload);
        return;
    }
    out.push_back(static_cast<char>(PAYLOAD_LEN16));
    for (size_t i = 0; i < LEN_FIELD8_BYTES; ++i) {
        const size_t shift = (LEN_FIELD8_BYTES - 1 - i) * BITS_PER_BYTE;
        out.push_back(static_cast<char>((payload.size() >> shift) & BYTE_MASK));
    }
    out.append(payload);
}

// Reads exactly len bytes. The wait is sliced so an abort request is noticed within
// POLL_SLICE_MS, and timeoutMs bounds the whole read rather than each poll: a peer that
// trickles bytes can neither hold the caller for len * timeoutMs nor outlive a shutdown.
bool ReadExact(int fd, uint8_t* buf, size_t len, int timeoutMs, const std::atomic<bool>* abort)
{
    size_t got = 0;
    const auto deadline = std::chrono::steady_clock::now() + std::chrono::milliseconds(timeoutMs);
    while (got < len) {
        if (abort != nullptr && abort->load(std::memory_order_acquire)) {
            return false;
        }
        const auto remainingMs = std::chrono::duration_cast<std::chrono::milliseconds>(
            deadline - std::chrono::steady_clock::now()).count();
        if (remainingMs <= 0) {
            return false;
        }
        const int sliceMs = remainingMs < POLL_SLICE_MS ? static_cast<int>(remainingMs) : POLL_SLICE_MS;
        pollfd pfd{};
        pfd.fd = fd;
        pfd.events = POLLIN;
        const int ready = ::poll(&pfd, 1, sliceMs);
        if (ready < 0) {
            if (errno == EINTR) {
                continue;
            }
            return false;
        }
        if (ready == 0) {
            continue; // slice elapsed: re-check the abort flag and the deadline
        }
        const ssize_t n = ::read(fd, buf + got, len - got);
        if (n < 0) {
            // A signal must not tear the session down; EAGAIN here just means retry the poll.
            if (errno == EINTR || errno == EAGAIN || errno == EWOULDBLOCK) {
                continue;
            }
            return false;
        }
        if (n == 0) {
            return false;
        }
        got += static_cast<size_t>(n);
    }
    return true;
}

// Decodes the 7-bit length and, when the 16/64-bit form is announced, its extension bytes.
bool ReadPayloadLength(int fd, uint8_t len7, uint64_t& payloadLen, const std::atomic<bool>* abort)
{
    payloadLen = len7;
    if (payloadLen == PAYLOAD_LEN7) {
        uint8_t ext[LEN_FIELD2_BYTES];
        if (!ReadExact(fd, ext, LEN_FIELD2_BYTES, FRAME_READ_TIMEOUT_MS, abort)) {
            return false;
        }
        payloadLen = (static_cast<uint64_t>(ext[0]) << BITS_PER_BYTE) | ext[1];
        return payloadLen >= PAYLOAD_LEN7;
    }
    if (payloadLen != PAYLOAD_LEN16) {
        return true;
    }
    uint8_t ext[LEN_FIELD8_BYTES];
    if (!ReadExact(fd, ext, LEN_FIELD8_BYTES, FRAME_READ_TIMEOUT_MS, abort)) {
        return false;
    }
    payloadLen = 0;
    for (size_t i = 0; i < LEN_FIELD8_BYTES; ++i) {
        payloadLen = (payloadLen << BITS_PER_BYTE) | ext[i];
    }
    return (ext[0] & LENGTH64_RESERVED_BIT) == 0 && payloadLen > MAX_MEDIUM_PAYLOAD;
}

// Applies the RFC6455 mask (payload[i] ^= maskKey[i % 4]) in place.
void UnmaskPayload(std::vector<uint8_t>& payload, const uint8_t* maskKey)
{
    for (size_t i = 0; i < payload.size(); ++i) {
        payload[i] ^= maskKey[i % MASK_KEY_BYTES];
    }
}

// Validates one complete UTF-8 string, rejecting overlong encodings, surrogates and values above U+10FFFF.
bool IsValidUtf8(const uint8_t* payload, size_t payloadSize)
{
    size_t index = 0;
    while (index < payloadSize) {
        const uint8_t first = payload[index];
        if (first <= ASCII_MAX_CODE_POINT) {
            ++index;
            continue;
        }

        size_t continuationCount = 0;
        uint32_t codePoint = 0;
        uint32_t minimumCodePoint = 0;
        if ((first & UTF8_TWO_BYTE_PREFIX_MASK) == UTF8_TWO_BYTE_PREFIX) {
            continuationCount = TWO_BYTE_UTF8_CONTINUATION_COUNT;
            codePoint = first & UTF8_TWO_BYTE_INITIAL_BITS_MASK;
            minimumCodePoint = MIN_TWO_BYTE_UTF8_CODE_POINT;
        } else if ((first & UTF8_THREE_BYTE_PREFIX_MASK) == UTF8_THREE_BYTE_PREFIX) {
            continuationCount = THREE_BYTE_UTF8_CONTINUATION_COUNT;
            codePoint = first & UTF8_THREE_BYTE_INITIAL_BITS_MASK;
            minimumCodePoint = MIN_THREE_BYTE_UTF8_CODE_POINT;
        } else if ((first & UTF8_FOUR_BYTE_PREFIX_MASK) == UTF8_FOUR_BYTE_PREFIX) {
            continuationCount = FOUR_BYTE_UTF8_CONTINUATION_COUNT;
            codePoint = first & UTF8_FOUR_BYTE_INITIAL_BITS_MASK;
            minimumCodePoint = MIN_FOUR_BYTE_UTF8_CODE_POINT;
        } else {
            return false;
        }
        if (continuationCount > payloadSize - index - 1) {
            return false;
        }
        for (size_t offset = 0; offset < continuationCount; ++offset) {
            const uint8_t continuation = payload[index + offset + 1];
            if ((continuation & UTF8_CONTINUATION_PREFIX_MASK) != UTF8_CONTINUATION_PREFIX) {
                return false;
            }
            codePoint = (codePoint << UTF8_CONTINUATION_SHIFT_BITS) |
                        (continuation & UTF8_CONTINUATION_BITS_MASK);
        }
        if (codePoint < minimumCodePoint || codePoint > UTF8_MAX_CODE_POINT ||
            (codePoint >= UTF8_HIGH_SURROGATE_START && codePoint <= UTF8_LOW_SURROGATE_END)) {
            return false;
        }
        index += continuationCount + 1;
    }
    return true;
}

bool IsValidCloseCode(uint16_t closeCode)
{
    const bool isStandardCode = closeCode >= CLOSE_STATUS_MINIMUM && closeCode <= CLOSE_STATUS_LAST_STANDARD &&
        closeCode != CLOSE_STATUS_RESERVED_1004 && closeCode != CLOSE_STATUS_NO_STATUS_RECEIVED &&
        closeCode != CLOSE_STATUS_ABNORMAL_CLOSURE;
    const bool isApplicationCode = closeCode >= CLOSE_STATUS_FIRST_REGISTERED &&
        closeCode <= CLOSE_STATUS_LAST_PRIVATE;
    return isStandardCode || isApplicationCode;
}

// Reads the mask key and the payload of one frame, then unmasks it when the mask bit was set.
bool ReadFrameBody(int fd, bool masked, uint64_t payloadLen, uint8_t opcode, bool isFinal,
    std::vector<uint8_t>& payload, const std::atomic<bool>* abort)
{
    const bool isControlFrame = (opcode & CONTROL_OPCODE_BIT) != 0;
    if (!masked || payloadLen > WebSocket::MAX_FRAME_SIZE ||
        (isControlFrame && (!isFinal || payloadLen > MAX7_BIT_PAYLOAD ||
                            (opcode == OPCODE_CLOSE && payloadLen == 1)))) {
        return false;
    }
    uint8_t maskKey[MASK_KEY_BYTES]{};
    if (masked && !ReadExact(fd, maskKey, MASK_KEY_BYTES, FRAME_READ_TIMEOUT_MS, abort)) {
        return false;
    }
    payload.assign(static_cast<size_t>(payloadLen), 0);
    if (!payload.empty() && !ReadExact(fd, payload.data(), payload.size(), PAYLOAD_READ_TIMEOUT_MS, abort)) {
        return false;
    }
    if (masked) {
        UnmaskPayload(payload, maskKey);
    }
    if (opcode == OPCODE_CLOSE && payload.size() >= CLOSE_FRAME_FIXED_BYTES) {
        const uint16_t closeCode = static_cast<uint16_t>(
            (static_cast<uint16_t>(payload[0]) << BITS_PER_BYTE) | payload[1]);
        if (!IsValidCloseCode(closeCode) ||
            !IsValidUtf8(payload.data() + CLOSE_FRAME_FIXED_BYTES, payload.size() - CLOSE_FRAME_FIXED_BYTES)) {
            return false;
        }
    }
    return true;
}

// One wire frame as it arrived: opcode, FIN flag and the (already unmasked) payload.
struct Frame {
    uint8_t opcode = 0;
    bool isFinal = false;
    std::vector<uint8_t> payload;
};

// Reads one whole frame: fixed header, extended length, mask key and payload.
bool ReadOneFrame(int fd, Frame& frame, const std::atomic<bool>* abort)
{
    uint8_t header[HEADER_BYTES];
    if (!ReadExact(fd, header, HEADER_BYTES, FRAME_READ_TIMEOUT_MS, abort)) {
        return false;
    }
    if ((header[0] & RSV_BITS_MASK) != 0) {
        return false;
    }
    frame.opcode = static_cast<uint8_t>(header[0] & OPCODE_MASK);
    if (frame.opcode != OPCODE_CONTINUATION && frame.opcode != OPCODE_TEXT &&
        frame.opcode != OPCODE_CLOSE && frame.opcode != OPCODE_PING && frame.opcode != OPCODE_PONG) {
        return false;
    }
    frame.isFinal = (header[0] & FIN_BIT) != 0;
    if ((frame.opcode & CONTROL_OPCODE_BIT) != 0 && !frame.isFinal) {
        return false;
    }
    uint64_t payloadLen = 0;
    if (!ReadPayloadLength(fd, static_cast<uint8_t>(header[1] & LEN7_MASK), payloadLen, abort)) {
        return false;
    }
    const bool masked = (header[1] & MASK_BIT) != 0;
    return ReadFrameBody(fd, masked, payloadLen, frame.opcode, frame.isFinal, frame.payload, abort);
}

// Appends the PONG that answers a ping, so a Host keepalive probe does not tear the session down.
// The reply is queued by the caller with the other outbound frames instead of being written here:
// a direct write would land inside a frame the socket has not finished accepting yet.
void AppendPong(std::string& out, const std::vector<uint8_t>& payload)
{
    if (payload.size() > MAX7_BIT_PAYLOAD) {
        return;
    }
    out.push_back(static_cast<char>(PONG_FRAME_HEADER));
    out.push_back(static_cast<char>(payload.size()));
    if (!payload.empty()) {
        out.append(reinterpret_cast<const char*>(payload.data()), payload.size());
    }
}

// Consumes a control frame in place; returns false when the frame carries message data (5.4).
bool ConsumeControlFrame(uint8_t opcode, const std::vector<uint8_t>& payload,
    WebSocket::ReadOutcome& outcome)
{
    if (opcode == OPCODE_PING) {
        AppendPong(outcome.reply, payload);
        return true;
    }
    if (opcode != OPCODE_PONG) {
        return false;
    }
    outcome.sawPong = true;
    return true;
}

// Enforces data-frame sequencing: a text frame must not start inside an open fragmented
// message, and a continuation frame needs one.
bool AcceptDataFrame(uint8_t opcode, bool& inMessage)
{
    if (opcode == OPCODE_TEXT) {
        if (inMessage) {
            return false;
        }
        inMessage = true;
        return true;
    }
    if (opcode == OPCODE_CONTINUATION) {
        return inMessage;
    }
    return false;
}

void CompleteTextMessage(WebSocket::ReadOutcome& outcome, std::string* partialPayload, bool* fragmented)
{
    if (partialPayload != nullptr) {
        partialPayload->clear();
    }
    if (fragmented != nullptr) {
        *fragmented = false;
    }
    outcome.result = WebSocket::ReadResult::K_FRAME;
}

// Returns to poll with the partial message intact when a control reply cannot be sent yet.
bool PauseForControlReply(WebSocket::ReadOutcome& outcome, const WebSocket::ControlReplySink* sink,
    std::string* partialPayload, bool* fragmented)
{
    if (sink == nullptr || outcome.reply.empty()) {
        return false;
    }
    std::string reply = std::move(outcome.reply);
    outcome.reply.clear();
    if ((*sink)(std::move(reply))) {
        return false;
    }
    if (partialPayload != nullptr) {
        *partialPayload = std::move(outcome.payload);
    }
    if (fragmented != nullptr) {
        *fragmented = true;
    }
    outcome.result = WebSocket::ReadResult::K_CONTROL_ONLY;
    return true;
}

} // namespace

bool WebSocket::PerformHandshake(int fd, const std::string& clientKey)
{
    const std::string accept = ComputeWebSocketAccept(clientKey);
    std::ostringstream resp;
    resp << "HTTP/1.1 101 Switching Protocols\r\n";
    resp << "Upgrade: websocket\r\n";
    resp << "Connection: Upgrade\r\n";
    resp << "Sec-WebSocket-Accept: " << accept << "\r\n";
    resp << "Sec-WebSocket-Protocol: kmp-cdp\r\n";
    resp << "\r\n";
    const auto s = resp.str();
    return WriteAllNoSignal(fd, s.data(), s.size());
}

void WebSocket::AppendPingFrame(std::string& out)
{
    out.push_back(static_cast<char>(PING_FRAME_HEADER));
    out.push_back(static_cast<char>(0x00));
}

WebSocket::ReadOutcome WebSocket::ReadTextFrame(int fd, const std::atomic<bool>* abort,
    const ControlReplySink* controlReply, std::string* partialPayload, bool* fragmented)
{
    ReadOutcome outcome;
    bool inMessage = fragmented != nullptr && *fragmented;
    if (partialPayload != nullptr) {
        outcome.payload = std::move(*partialPayload);
    }

    // Loop until FIN so a fragmented text message is reassembled into a single payload. A control
    // frame between fragments is consumed here and reading continues, because the peer is already
    // mid-message; one that arrives while no fragment is open ends the call instead (RFC 6455 5.4).
    for (;;) {
        Frame frame;
        if (!ReadOneFrame(fd, frame, abort)) {
            return outcome;
        }
        if (frame.opcode == OPCODE_CLOSE) {
            outcome.result = ReadResult::K_CLOSE;
            return outcome;
        }
        if (ConsumeControlFrame(frame.opcode, frame.payload, outcome)) {
            if (!inMessage) {
                outcome.result = ReadResult::K_CONTROL_ONLY;
                return outcome;
            }
            // Mid-message: answer through the sink so the peer is not left waiting for a pong that
            // would otherwise only leave once the last fragment arrives.
            if (PauseForControlReply(outcome, controlReply, partialPayload, fragmented)) {
                return outcome;
            }
            continue;
        }
        if (!AcceptDataFrame(frame.opcode, inMessage) ||
            outcome.payload.size() + frame.payload.size() > MAX_FRAME_SIZE) {
            return outcome;
        }
        if (!frame.payload.empty()) {
            outcome.payload.append(reinterpret_cast<const char*>(frame.payload.data()), frame.payload.size());
        }
        if (frame.isFinal) {
            if (!IsValidUtf8(reinterpret_cast<const uint8_t*>(outcome.payload.data()), outcome.payload.size())) {
                return outcome;
            }
            CompleteTextMessage(outcome, partialPayload, fragmented);
            return outcome;
        }
        inMessage = true;
    }
}

bool WebSocket::AppendFrame(std::string& out, const std::string& payload)
{
    if (payload.size() > MAX_FRAME_SIZE) {
        return false;
    }
    AppendTextFrame(out, payload);
    return true;
}

void WebSocket::AppendCloseFrame(std::string& out, uint16_t code)
{
    // FIN + opcode 0x8 with a fixed 2-byte status code payload (RFC 6455 5.5.1).
    out.push_back(static_cast<char>(CLOSE_FRAME_HEADER));
    out.push_back(static_cast<char>(CLOSE_FRAME_FIXED_BYTES));
    out.push_back(static_cast<char>((code >> BITS_PER_BYTE) & BYTE_MASK));
    out.push_back(static_cast<char>(code & BYTE_MASK));
}

ssize_t WebSocket::WriteSome(int fd, const char* data, size_t len)
{
    return WriteSomeNoSignal(fd, data, len);
}

bool WebSocket::WriteAll(int fd, const char* data, size_t len)
{
    return WriteAllNoSignal(fd, data, len);
}

namespace {

bool gatherWriteErrnoIsBackpressure(int err) noexcept
{
    return err == EAGAIN || err == EWOULDBLOCK;
}

int WritevWithLeftover(int fd, iovec* iov, int nvec, std::string* leftover)
{
    leftover->clear();
    size_t total = 0;
    for (int i = 0; i < nvec; ++i) {
        total += iov[i].iov_len;
    }
    msghdr msg{};
    msg.msg_iov = iov;
    msg.msg_iovlen = static_cast<decltype(msg.msg_iovlen)>(nvec);
    ssize_t n = -1;
    while (true) {
#if defined(MSG_NOSIGNAL)
        n = ::sendmsg(fd, &msg, MSG_NOSIGNAL);
#else
        n = ::sendmsg(fd, &msg, 0);
#endif
        if (n >= 0) {
            break;
        }
        const int sendErr = errno;
        if (sendErr == EINTR) {
            continue;
        }
        if (gatherWriteErrnoIsBackpressure(sendErr)) {
            return 0;
        }
        return -1;
    }
    if (static_cast<size_t>(n) == total) {
        return WebSocket::kGatherWriteComplete;
    }
    if (n == 0) {
        return 0;
    }
    size_t skip = static_cast<size_t>(n);
    leftover->reserve(total - skip);
    for (int i = 0; i < nvec; ++i) {
        const auto* p = static_cast<const char*>(iov[i].iov_base);
        const size_t len = iov[i].iov_len;
        if (skip >= len) {
            skip -= len;
            continue;
        }
        leftover->append(p + skip, len - skip);
        skip = 0;
    }
    return WebSocket::kGatherWritePartial;
}

size_t fillWsBinaryPrefix(uint8_t* prefix, size_t cap, size_t payload, uint16_t sampleCount)
{
    using kotlin::dfx::profiling::K_RAW_WIRE_CHUNK_HEADER_BYTES;
    const size_t minCap = WS_PREFIX_LEN_64BIT + K_RAW_WIRE_CHUNK_HEADER_BYTES;
    if (cap < minCap) {
        return 0;
    }
    size_t prefixLen = 0;
    prefix[WS_PREFIX_OPCODE_INDEX] = BINARY_FRAME_HEADER;
    if (payload <= MAX7_BIT_PAYLOAD) {
        prefix[WS_PREFIX_LEN_INDICATOR_INDEX] = static_cast<uint8_t>(payload);
        prefixLen = WS_PREFIX_LEN_7BIT;
    } else if (payload <= MAX_MEDIUM_PAYLOAD) {
        prefix[WS_PREFIX_LEN_INDICATOR_INDEX] = PAYLOAD_LEN7;
        prefix[WS_PREFIX_MEDIUM_LEN_HIGH_BYTE_INDEX] =
                static_cast<uint8_t>((payload >> BITS_PER_BYTE) & BYTE_MASK);
        prefix[WS_PREFIX_MEDIUM_LEN_LOW_BYTE_INDEX] = static_cast<uint8_t>(payload & BYTE_MASK);
        prefixLen = WS_PREFIX_LEN_16BIT;
    } else {
        prefix[WS_PREFIX_LEN_INDICATOR_INDEX] = PAYLOAD_LEN16;
        for (int i = 0; i < K_WS_PAYLOAD_LEN64_BIT_BYTE_COUNT; ++i) {
            prefix[WS_PREFIX_EXT_LEN_PAYLOAD_START_INDEX + static_cast<size_t>(i)] = static_cast<uint8_t>(
                    (payload >> ((K_WS_PAYLOAD_LEN64_HIGH_BYTE_INDEX - i) * static_cast<int>(BITS_PER_BYTE))) &
                    BYTE_MASK);
        }
        prefixLen = WS_PREFIX_LEN_64BIT;
    }
    kotlin::dfx::profiling::WriteRawWireChunkHeader(
        prefix + prefixLen, kotlin::dfx::profiling::K_RAW_WIRE_VERSION, sampleCount);
    return prefixLen + K_RAW_WIRE_CHUNK_HEADER_BYTES;
}

int MaxRawSamplesPerGather() noexcept {
#ifdef IOV_MAX
    const int iovMax = IOV_MAX;
#else
    constexpr int kFallbackIovMax = 1024;
    const int iovMax = kFallbackIovMax;
#endif
    int maxSamples = (iovMax - K_IOVEC_RESERVED_HEADROOM) / K_IOVEC_ENTRIES_PER_SAMPLE;
    if (maxSamples > K_MAX_RAW_SAMPLES_PER_WRITEV_GATHER) {
        maxSamples = K_MAX_RAW_SAMPLES_PER_WRITEV_GATHER;
    }
    return maxSamples < 1 ? 1 : maxSamples;
}

size_t ClampRawGatherCount(size_t maxCount, size_t totalAvail, int maxSamples) noexcept {
    size_t n = maxCount < totalAvail ? maxCount : totalAvail;
    if (n > static_cast<size_t>(maxSamples)) {
        n = static_cast<size_t>(maxSamples);
    }
    return n;
}

const kotlin::dfx::profiling::RawSample* rawSampleAt(
    const kotlin::dfx::profiling::RawStreamSpan& a,
    const kotlin::dfx::profiling::RawStreamSpan& b,
    size_t index) noexcept
{
    const auto* sa = static_cast<const kotlin::dfx::profiling::RawSample*>(a.data);
    const auto* sb = static_cast<const kotlin::dfx::profiling::RawSample*>(b.data);
    if (index < a.sampleCount) {
        return sa + index;
    }
    return sb + (index - a.sampleCount);
}

size_t PlanRawWireGatherSampleCountInternal(
    const kotlin::dfx::profiling::RawStreamSpan& a,
    const kotlin::dfx::profiling::RawStreamSpan& b,
    size_t maxCount) noexcept
{
    const size_t totalAvail = a.sampleCount + b.sampleCount;
    if (totalAvail == 0 || maxCount == 0) {
        return 0;
    }
    const size_t nCap = ClampRawGatherCount(maxCount, totalAvail, MaxRawSamplesPerGather());
    size_t payload = kotlin::dfx::profiling::K_RAW_WIRE_CHUNK_HEADER_BYTES;
    size_t n = 0;
    for (size_t i = 0; i < nCap; ++i) {
        const size_t sampleBytes =
            kotlin::dfx::profiling::PackedWireSampleBytes(rawSampleAt(a, b, i)->depth);
        if (payload > WebSocket::MAX_FRAME_SIZE ||
            sampleBytes > WebSocket::MAX_FRAME_SIZE - payload) {
            break;
        }
        payload += sampleBytes;
        n = i + 1;
    }
    return n;
}

/** sendmsg(2) iov_base is void* (POSIX); kernel does not mutate profiler wire buffers (read-only gather). */
void* iovBaseForSend(const void* readOnly) noexcept { return const_cast<void*>(readOnly); }

void appendRawSampleIovecs(std::vector<iovec>& iov, const kotlin::dfx::profiling::RawSample& sample) {
    const uint16_t depth = kotlin::dfx::profiling::ClampSampleDepth(sample.depth);
    iov.push_back({iovBaseForSend(&sample), kotlin::dfx::profiling::K_RAW_WIRE_SAMPLE_HEADER_BYTES});
    if (depth > 0) {
        iov.push_back({iovBaseForSend(sample.pcs), static_cast<size_t>(depth) * sizeof(uintptr_t)});
    }
}

} // namespace

bool WebSocket::SendCloseFrame(int fd)
{
    std::string frame;
    AppendCloseFrame(frame, CLOSE_NORMAL);
    return WriteAll(fd, frame.data(), frame.size());
}

int WebSocket::SendBinaryGather(int fd, const void* span0, size_t bytes0, const void* span1, size_t bytes1,
    uint16_t sampleCount, std::string* leftover)
{
    const size_t payload = kotlin::dfx::profiling::K_RAW_WIRE_CHUNK_HEADER_BYTES + bytes0 + bytes1;
    if (payload > MAX_FRAME_SIZE || leftover == nullptr) {
        return -1;
    }
    leftover->clear();
    uint8_t prefix[K_WS_PREFIX_CAPACITY];
    const size_t prefixLen = fillWsBinaryPrefix(prefix, sizeof(prefix), payload, sampleCount);
    iovec iov[3];
    int nvec = 1;
    iov[0].iov_base = prefix;
    iov[0].iov_len = prefixLen;
    if (span0 != nullptr && bytes0 > 0) {
        iov[nvec].iov_base = iovBaseForSend(span0);
        iov[nvec].iov_len = bytes0;
        ++nvec;
    }
    if (span1 != nullptr && bytes1 > 0) {
        iov[nvec].iov_base = iovBaseForSend(span1);
        iov[nvec].iov_len = bytes1;
        ++nvec;
    }
    return WritevWithLeftover(fd, iov, nvec, leftover);
}

size_t WebSocket::PlanRawWireGatherSampleCount(
    const kotlin::dfx::profiling::RawStreamSpan& a,
    const kotlin::dfx::profiling::RawStreamSpan& b,
    size_t maxCount) noexcept
{
    return PlanRawWireGatherSampleCountInternal(a, b, maxCount);
}

int WebSocket::SendBinaryFromRawSpans(int fd, const kotlin::dfx::profiling::RawStreamSpan& a,
    const kotlin::dfx::profiling::RawStreamSpan& b, size_t maxCount, std::string* leftover, size_t* outSent)
{
    if (leftover == nullptr || outSent == nullptr) {
        return -1;
    }
    *outSent = 0;
    leftover->clear();
    const size_t n = PlanRawWireGatherSampleCountInternal(a, b, maxCount);
    if (n == 0) {
        return 0;
    }

    const auto sampleAt = [&](size_t i) -> const kotlin::dfx::profiling::RawSample* {
        return rawSampleAt(a, b, i);
    };

    std::vector<iovec> iov;
    iov.reserve(static_cast<size_t>(K_IOVEC_RESERVED_HEADROOM) + static_cast<size_t>(K_IOVEC_ENTRIES_PER_SAMPLE) * n);
    uint8_t prefix[K_WS_PREFIX_CAPACITY];
    const uint16_t n16 = static_cast<uint16_t>(n);
    size_t payload = kotlin::dfx::profiling::K_RAW_WIRE_CHUNK_HEADER_BYTES;
    for (size_t i = 0; i < n; ++i) {
        payload += kotlin::dfx::profiling::PackedWireSampleBytes(sampleAt(i)->depth);
    }
    const size_t prefixLen = fillWsBinaryPrefix(prefix, sizeof(prefix), payload, n16);
    iov.push_back({prefix, static_cast<size_t>(prefixLen)});
    for (size_t i = 0; i < n; ++i) {
        appendRawSampleIovecs(iov, *sampleAt(i));
    }
    const int rc = WritevWithLeftover(fd, iov.data(), static_cast<int>(iov.size()), leftover);
    if (rc == WebSocket::kGatherWriteComplete || rc == WebSocket::kGatherWritePartial) {
        *outSent = n;
    }
    return rc;
}

} // namespace debug_agent
} // namespace kmp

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

#include "ProfilingSession.h"

#include <cstdio>
#include <cstring>
#include <sstream>
#include <string>
#include <vector>

#include "BuildIdUtils.h"
#include "CompilerConstants.hpp"
#include "CpuSampler.h"
#include "Logging.hpp"

#if __has_include(<dlfcn.h>)
#include <dlfcn.h>
#endif

namespace kotlin {
namespace dfx {
namespace profiling {

namespace {

bool IsProfilingEnabled() noexcept {
    return kotlin::compiler::shouldContainDebugInfo();
}

uintptr_t ResolveLibknFbase() noexcept {
#if __has_include(<dlfcn.h>)
    Dl_info info{};
    if (dladdr(reinterpret_cast<void*>(&ResolveLibknFbase), &info) != 0 && info.dli_fbase != nullptr) {
        return reinterpret_cast<uintptr_t>(info.dli_fbase);
    }
#endif
    return 0;
}

constexpr size_t K_JSON_ESCAPE_RESERVE_SLACK = 8;
/** JSON / JSON-like escaping: C0 control chars below SPACE need \\u00XX. */
constexpr unsigned char K_JSON_CONTROL_CHAR_LIMIT = 0x20;
constexpr char K_JSON_HEX_DIGITS[] = "0123456789abcdef";
constexpr int K_HEX_NIBBLE_SHIFT_BITS = 4;
constexpr unsigned char K_HEX_NIBBLE_MASK = 0x0f;

[[nodiscard]] char JsonHexDigit(unsigned char nibble) noexcept {
    return K_JSON_HEX_DIGITS[nibble & K_HEX_NIBBLE_MASK];
}

void AppendJsonUnicodeControl(FILE* fp, unsigned char c) noexcept {
    std::fputc('\\', fp);
    std::fputc('u', fp);
    std::fputc('0', fp);
    std::fputc('0', fp);
    std::fputc(JsonHexDigit(static_cast<unsigned char>(c >> K_HEX_NIBBLE_SHIFT_BITS)), fp);
    std::fputc(JsonHexDigit(c), fp);
}

void AppendJsonUnicodeControl(std::string& out, unsigned char c) {
    out += "\\u00";
    out += JsonHexDigit(static_cast<unsigned char>(c >> K_HEX_NIBBLE_SHIFT_BITS));
    out += JsonHexDigit(c);
}

void WriteJsonEscaped(FILE* fp, const std::string& s) noexcept {
    for (unsigned char c : s) {
        switch (c) {
            case '"':
                std::fputs("\\\"", fp);
                break;
            case '\\':
                std::fputs("\\\\", fp);
                break;
            case '\n':
                std::fputs("\\n", fp);
                break;
            case '\r':
                std::fputs("\\r", fp);
                break;
            case '\t':
                std::fputs("\\t", fp);
                break;
            default:
                if (c < K_JSON_CONTROL_CHAR_LIMIT) {
                    AppendJsonUnicodeControl(fp, c);
                } else {
                    std::fputc(static_cast<char>(c), fp);
                }
                break;
        }
    }
}

void WriteJsonEscaped(FILE* fp, const char* s) noexcept {
    if (s == nullptr) {
        return;
    }
    for (const char* p = s; *p != '\0'; ++p) {
        const unsigned char c = static_cast<unsigned char>(*p);
        switch (c) {
            case '"':
                std::fputs("\\\"", fp);
                break;
            case '\\':
                std::fputs("\\\\", fp);
                break;
            case '\n':
                std::fputs("\\n", fp);
                break;
            case '\r':
                std::fputs("\\r", fp);
                break;
            case '\t':
                std::fputs("\\t", fp);
                break;
            default:
                if (c < K_JSON_CONTROL_CHAR_LIMIT) {
                    std::fprintf(fp, "\\u%04x", c);
                } else {
                    std::fputc(static_cast<char>(c), fp);
                }
                break;
        }
    }
}

#if __has_include(<dlfcn.h>)
const char* ResolveLibknPath() noexcept {
    static const char* path = []() -> const char* {
        Dl_info info{};
        if (dladdr(reinterpret_cast<void*>(&ResolveLibknFbase), &info) != 0 && info.dli_fname != nullptr) {
            return info.dli_fname;
        }
        return "";
    }();
    return path;
}
#else
const char* ResolveLibknPath() noexcept {
    return "";
}
#endif

const std::string& ResolveLibknBuildIdString() noexcept {
    static const std::string buildId = []() -> std::string {
        const char* path = ResolveLibknPath();
        if (path == nullptr || path[0] == '\0') {
            return std::string();
        }
        std::vector<uint8_t> raw;
        return BuildIdUtils::getSoBuildId(path, raw);
    }();
    return buildId;
}

std::string EscapeJsonString(const char* s) noexcept {
    if (s == nullptr) {
        return std::string();
    }
    std::string out;
    out.reserve(std::strlen(s) + K_JSON_ESCAPE_RESERVE_SLACK);
    for (const char* p = s; *p != '\0'; ++p) {
        const unsigned char c = static_cast<unsigned char>(*p);
        switch (c) {
            case '"':
                out += "\\\"";
                break;
            case '\\':
                out += "\\\\";
                break;
            case '\n':
                out += "\\n";
                break;
            case '\r':
                out += "\\r";
                break;
            case '\t':
                out += "\\t";
                break;
            default:
                if (c < K_JSON_CONTROL_CHAR_LIMIT) {
                    AppendJsonUnicodeControl(out, c);
                } else {
                    out += static_cast<char>(c);
                }
                break;
        }
    }
    return out;
}

std::string EscapeJsonString(const std::string& s) noexcept {
    return EscapeJsonString(s.c_str());
}

bool WriteExportSessionHeader(
    FILE* fp,
    int intervalUs,
    size_t pushed,
    size_t dropped,
    uintptr_t fbase,
    const char* libknPath,
    const std::string& buildIdHex) noexcept {
    if (fp == nullptr) {
        return false;
    }
    if (std::fprintf(
        fp,
        "{\n"
        "  \"format\": \"%s\",\n"
        "  \"intervalUs\": %d,\n"
        "  \"sampleCount\": %zu,\n"
        "  \"droppedCount\": %zu,\n"
        "  \"libkn\": {\n"
        "    \"path\": \"",
        K_PROFILING_SESSION_JSON_FORMAT,
        intervalUs,
        pushed,
        dropped) < 0) {
        return false;
    }
    WriteJsonEscaped(fp, libknPath);
    if (std::fprintf(fp, "\",\n    \"buildId\": \"") < 0) {
        return false;
    }
    WriteJsonEscaped(fp, buildIdHex);
    return std::fprintf(
        fp,
        "\",\n"
        "    \"fbase\": \"0x%llx\"\n"
        "  },\n"
        "  \"samples\": [\n",
        static_cast<unsigned long long>(fbase)) >= 0;
}

bool WriteExportSampleJson(FILE* fp, const RawSample& sample, bool* first) noexcept {
    if (fp == nullptr || first == nullptr) {
        return false;
    }
    if (!*first) {
        if (std::fputs(",\n", fp) < 0) {
            return false;
        }
    }
    *first = false;
    const int sampleHdr = std::fprintf(
        fp,
        "    {\"ts\":%llu,\"tid\":%llu,\"flags\":%u,\"pcs\":[",
        static_cast<unsigned long long>(sample.timestampNs),
        static_cast<unsigned long long>(sample.threadId),
        static_cast<unsigned>(sample.flags));
    if (sampleHdr < 0) {
        return false;
    }
    for (uint16_t i = 0; i < sample.depth; ++i) {
        if (i > 0 && std::fputc(',', fp) == EOF) {
            return false;
        }
        if (std::fprintf(fp, "\"0x%llx\"", static_cast<unsigned long long>(sample.pcs[i])) < 0) {
            return false;
        }
    }
    return std::fputs("]}", fp) >= 0;
}

} // namespace

ProfilingSession& ProfilingSession::Instance() noexcept {
    static ProfilingSession instance;
    return instance;
}

const char* ProfilingSession::LibknPath() const noexcept {
    return ResolveLibknPath();
}

const std::string& ProfilingSession::LibknBuildId() const noexcept {
    return ResolveLibknBuildIdString();
}

uintptr_t ProfilingSession::LibknFbase() const noexcept {
    return ResolveLibknFbase();
}

std::string ProfilingSession::BuildHostMetaJson(int intervalUs) const noexcept {
    const char* path = LibknPath();
    if (path == nullptr) {
        path = "";
    }
    std::ostringstream oss;
    oss << "{\"format\":\"" << K_PROFILING_SESSION_JSON_FORMAT << "\"" << ",\"intervalUs\":" << intervalUs
        << ",\"libkn\":{\"path\":\"" << EscapeJsonString(path) << "\"" << ",\"buildId\":\""
        << EscapeJsonString(LibknBuildId()) << "\"" << ",\"fbase\":\"0x"
        << std::hex << static_cast<unsigned long long>(LibknFbase()) << std::dec << "\"}";
    const size_t ringSlots = SampleRingSlotCount();
    if (ringSlots > 0) {
        oss << ",\"sampleRing\":{\"slotCount\":" << ringSlots << ",\"allocatedBytes\":"
            << SampleRingAllocatedBytes() << ",\"targetCaptureSeconds\":" << K_RING_TARGET_CAPTURE_SECONDS
            << ",\"headroom\":" << K_RING_HEADROOM << "}";
    }
    oss << "}";
    return oss.str();
}

ProfilingError ProfilingSession::Start(int intervalUs, ThreadScope scope) noexcept {
    if (!IsProfilingEnabled()) {
        RuntimeLogInfo(
            {logging::Tag::kRT},
            "DFX Profiling.start skipped: Release binary (Profiling API no-op)");
        return ProfilingError::K_NOT_SUPPORTED;
    }
    hostProfilerRawCloseAfterDrain_.store(false, std::memory_order_release);
    const ProfilingError rc = CpuSampler::Instance().Start(intervalUs, scope);
    if (rc == ProfilingError::K_OK) {
        RuntimeLogInfo(
            {logging::Tag::kRT},
            "DFX Profiling.start meta libkn path=%s buildId=%s fbase=0x%llx IntervalUs=%d",
            LibknPath(),
            LibknBuildId().c_str(),
            static_cast<unsigned long long>(LibknFbase()),
            intervalUs);
    }
    return rc;
}

ProfilingError ProfilingSession::Stop() noexcept {
    const auto rc = CpuSampler::Instance().Stop();
    if (rc == ProfilingError::K_OK || rc == ProfilingError::K_NOT_RUNNING) {
        hostProfilerRawCloseAfterDrain_.store(true, std::memory_order_release);
    }
    return rc;
}

bool ProfilingSession::HostProfilerRawCloseAfterDrain() const noexcept {
    return hostProfilerRawCloseAfterDrain_.load(std::memory_order_acquire);
}

void ProfilingSession::ClearHostProfilerRawCloseAfterDrain() noexcept {
    hostProfilerRawCloseAfterDrain_.store(false, std::memory_order_release);
}

bool ProfilingSession::IsRunning() const noexcept {
    return CpuSampler::Instance().IsRunning();
}

ProfilingError ProfilingSession::Clear() noexcept {
    if (!IsProfilingEnabled()) {
        return ProfilingError::K_NOT_SUPPORTED;
    }
    if (CpuSampler::Instance().IsRunning()) {
        return ProfilingError::K_INVALID_ARGUMENT;
    }
    // Logical clear only; physical ring shrink / retired-slot free happens on next Start.
    CpuSampler::Instance().Buffer().Reset();
    ClearHostProfilerRawCloseAfterDrain();
    RuntimeLogInfo({logging::Tag::kRT}, "DFX Profiling.clear: ring reset (deferred footprint)");
    return ProfilingError::K_OK;
}

size_t ProfilingSession::SampleCount() const noexcept {
    return CpuSampler::Instance().Buffer().PushedCountApprox();
}

size_t ProfilingSession::DroppedSampleCount() const noexcept {
    // Ring wrap claims (head advanced); includes slots already drained by HOST — not “true loss”.
    return CpuSampler::Instance().Buffer().DroppedCount();
}

size_t ProfilingSession::DropLockSampleCount() const noexcept {
    return CpuSampler::Instance().Buffer().DropLockCount();
}

size_t ProfilingSession::OverwrittenSampleCount() const noexcept {
    // Legacy alias of DroppedSampleCount() for Kotlin Profiling.OverwrittenSampleCount().
    // True HOST loss is UnreadOverwrittenSampleCount().
    return CpuSampler::Instance().Buffer().DroppedCount();
}

size_t ProfilingSession::UnreadOverwrittenSampleCount() const noexcept {
    return CpuSampler::Instance().Buffer().UnreadOverwrittenCount();
}

size_t ProfilingSession::HostStreamConsumedSampleCount() const noexcept {
    return CpuSampler::Instance().Buffer().HostStreamConsumedCount();
}

size_t ProfilingSession::SampleRingSlotCount() const noexcept {
    return CpuSampler::Instance().Buffer().Capacity();
}

size_t ProfilingSession::SampleRingAllocatedBytes() const noexcept {
    const size_t slots = SampleRingSlotCount();
    return slots > 0 ? RingAllocatedBytes(slots) : 0;
}

bool ProfilingSession::PeekHostStream(RawStreamSpan* a, RawStreamSpan* b, size_t* sampleCount) const noexcept {
    if (a == nullptr || b == nullptr || sampleCount == nullptr) {
        return false;
    }
    *a = {};
    *b = {};
    *sampleCount = 0;
    if (!IsProfilingEnabled()) {
        return false;
    }
    constexpr size_t kMaxBatch = 16384;
    RawSampleBuffer::ZeroCopySpan s0{};
    RawSampleBuffer::ZeroCopySpan s1{};
    size_t total = 0;
    if (!CpuSampler::Instance().Buffer().PeekStream(kMaxBatch, &s0, &s1, &total) || total == 0) {
        return false;
    }
    if (s0.count > 0 && s0.ptr != nullptr) {
        a->data = s0.ptr;
        a->sampleCount = s0.count;
        a->bytes = s0.count * sizeof(RawSample);
    }
    if (s1.count > 0 && s1.ptr != nullptr) {
        b->data = s1.ptr;
        b->sampleCount = s1.count;
        b->bytes = s1.count * sizeof(RawSample);
    }
    *sampleCount = total;
    return true;
}

void ProfilingSession::ConsumeHostStream(size_t sampleCount) noexcept {
    CpuSampler::Instance().Buffer().ConsumeStream(sampleCount);
}

bool ProfilingSession::HasHostStreamData() const noexcept {
    RawStreamSpan a{};
    RawStreamSpan b{};
    size_t n = 0;
    return PeekHostStream(&a, &b, &n) || HasPauseStream();
}

bool ProfilingSession::HasPauseStream() const noexcept {
    return CpuSampler::Instance().HasPauseStream();
}

size_t ProfilingSession::PeekPauseStream(PauseMarker* out, size_t max) const noexcept {
    return CpuSampler::Instance().PeekPauseStream(out, max);
}

void ProfilingSession::ConsumePauseStream(size_t n) noexcept {
    CpuSampler::Instance().ConsumePauseStream(n);
}

uint64_t ProfilingSession::StwDroppedSampleCount() const noexcept {
    return CpuSampler::Instance().StwDroppedCount();
}
uint64_t ProfilingSession::DiagHandlerEnter() const noexcept {
    return CpuSampler::Instance().DiagHandlerEnter();
}
uint64_t ProfilingSession::DiagCpuFilterKeep() const noexcept {
    return CpuSampler::Instance().DiagCpuFilterKeep();
}
uint64_t ProfilingSession::DiagCpuFilterSkip() const noexcept {
    return CpuSampler::Instance().DiagCpuFilterSkip();
}
uint64_t ProfilingSession::DiagTimerOverruns() const noexcept {
    return CpuSampler::Instance().DiagTimerOverruns();
}

size_t ProfilingSession::PullRawSamples(uint8_t* out, size_t maxBytes) noexcept {
    if (!IsProfilingEnabled() || out == nullptr || maxBytes < K_RAW_WIRE_CHUNK_HEADER_BYTES) {
        return 0;
    }
    RawStreamSpan a{};
    RawStreamSpan b{};
    size_t count = 0;
    const bool hasSamples = PeekHostStream(&a, &b, &count) && count > 0;
    size_t used = 0;
    if (hasSamples) {
        size_t packedCount = 0;
        const size_t payloadCap = maxBytes - K_RAW_WIRE_CHUNK_HEADER_BYTES;
        size_t payload = PackWireFromSpans(
            a,
            b,
            count,
            out + K_RAW_WIRE_PAYLOAD_OFFSET,
            payloadCap,
            &packedCount);
        if (packedCount > 0 && payload > 0) {
            const uint16_t n16 = static_cast<uint16_t>(packedCount);
            WriteRawWireChunkHeader(out, K_RAW_WIRE_VERSION, n16);
            ConsumeHostStream(packedCount);
            used = K_RAW_WIRE_CHUNK_HEADER_BYTES + payload;
        }
    }
    PauseMarker pauses[K_MAX_PAUSE_MARKERS_PER_PEEK];
    const size_t pn = PeekPauseStream(pauses, K_MAX_PAUSE_MARKERS_PER_PEEK);
    if (pn > 0 && used < maxBytes) {
        const size_t extra = PackWirePauseChunk(out + used, maxBytes - used, pauses, pn);
        if (extra >= PackedPauseChunkBytes(1)) {
            const size_t sent = PauseMarkerCountFromChunkBytes(extra);
            ConsumePauseStream(sent);
            used += extra;
        }
    }
    return used;
}

int ProfilingSession::TargetThreadCount() const noexcept {
    return CpuSampler::Instance().TargetThreadCount();
}

int ProfilingSession::DiscoveredThreadCount() const noexcept {
    return CpuSampler::Instance().DiscoveredThreadCount();
}

bool ProfilingSession::IsTargetListCapped() const noexcept {
    return CpuSampler::Instance().IsTargetListCapped();
}

int ProfilingSession::OnCpuBusySetLive() const noexcept {
    return CpuSampler::Instance().OnCpuBusySetLive();
}

uint64_t ProfilingSession::OnCpuBusySetAvg() const noexcept {
    return CpuSampler::Instance().OnCpuBusySetAvg();
}

int ProfilingSession::OnCpuBusySetCap() const noexcept {
    return CpuSampler::Instance().OnCpuBusySetCap();
}

ProfilingError ProfilingSession::DumpRawSamples(const char* path) noexcept {
    if (!IsProfilingEnabled()) {
        return ProfilingError::K_NOT_SUPPORTED;
    }
    if (path == nullptr || path[0] == '\0') {
        return ProfilingError::K_INVALID_ARGUMENT;
    }
    if (CpuSampler::Instance().IsRunning()) {
        return ProfilingError::K_INVALID_ARGUMENT;
    }

    FILE* fp = std::fopen(path, "w");
    if (fp == nullptr) {
        RuntimeLogWarning({logging::Tag::kRT}, "DFX DumpRawSamples fopen failed path=%s", path);
        return ProfilingError::K_EXPORT_FAILED;
    }

    auto& sampler = CpuSampler::Instance();
    const auto stats = sampler.Buffer().Stats();
    std::fprintf(
        fp,
        "# raw samples (no symbolization)\n"
        "# intervalUs=%d (~%.2fms) sampleCount=%zu droppedCount=%zu\n"
        "ts_ns,tid,depth,flags,pcs...\n",
        sampler.IntervalUs(),
        sampler.IntervalUs() / K_MICROSECONDS_PER_MILLISECOND,
        stats.pushedCount,
        stats.droppedCount);

    sampler.Buffer().ForEach([&](const RawSample& sample) {
        std::fprintf(
            fp,
            "%llu,0x%llx,%u,%u",
            static_cast<unsigned long long>(sample.timestampNs),
            static_cast<unsigned long long>(sample.threadId),
            static_cast<unsigned>(sample.depth),
            static_cast<unsigned>(sample.flags));
        for (uint16_t i = 0; i < sample.depth; ++i) {
            std::fprintf(fp, ",0x%llx", static_cast<unsigned long long>(sample.pcs[i]));
        }
        std::fputc('\n', fp);
    });

    if (std::fclose(fp) != 0) {
        return ProfilingError::K_EXPORT_FAILED;
    }

    RuntimeLogInfo(
        {logging::Tag::kRT},
        "DFX DumpRawSamples ok path=%s samples=%zu dropped=%zu",
        path,
        stats.pushedCount,
        stats.droppedCount);
    return ProfilingError::K_OK;
}

ProfilingError ProfilingSession::ExportSession(const char* path) noexcept {
    if (!IsProfilingEnabled()) {
        return ProfilingError::K_NOT_SUPPORTED;
    }
    if (path == nullptr || path[0] == '\0') {
        return ProfilingError::K_INVALID_ARGUMENT;
    }
    if (CpuSampler::Instance().IsRunning()) {
        return ProfilingError::K_INVALID_ARGUMENT;
    }
    if (SampleCount() == 0) {
        return ProfilingError::K_INVALID_ARGUMENT;
    }

    FILE* fp = std::fopen(path, "w");
    if (fp == nullptr) {
        RuntimeLogWarning({logging::Tag::kRT}, "DFX ExportSession fopen failed path=%s", path);
        return ProfilingError::K_EXPORT_FAILED;
    }

    auto& sampler = CpuSampler::Instance();
    const auto stats = sampler.Buffer().Stats();
    const uintptr_t fbase = ResolveLibknFbase();
    const char* libknPath = ResolveLibknPath();
    const std::string& buildIdHex = LibknBuildId();

    if (!WriteExportSessionHeader(
        fp,
        sampler.IntervalUs(),
        stats.pushedCount,
        stats.droppedCount,
        fbase,
        libknPath,
        buildIdHex)) {
        std::fclose(fp);
        return ProfilingError::K_EXPORT_FAILED;
    }

    bool first = true;
    bool writeOk = true;
    sampler.Buffer().ForEach([&](const RawSample& sample) {
        if (!writeOk) {
            return;
        }
        writeOk = WriteExportSampleJson(fp, sample, &first);
    });

    const bool tailOk = std::fputs("\n  ]\n}\n", fp) >= 0;
    const bool closeOk = std::fclose(fp) == 0;
    if (!writeOk || !tailOk || !closeOk) {
        return ProfilingError::K_EXPORT_FAILED;
    }

    RuntimeLogInfo(
        {logging::Tag::kRT},
        "DFX ExportSession ok path=%s samples=%zu dropped=%zu fbase=0x%llx buildId='%.48s'",
        path,
        stats.pushedCount,
        stats.droppedCount,
        static_cast<unsigned long long>(fbase),
        buildIdHex.c_str());
    return ProfilingError::K_OK;
}

} // namespace profiling
} // namespace dfx
} // namespace kotlin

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

#include "domains/KMPMemoryDomain.h"

#include <chrono>
#include <cstdint>
#include <string>
#include <utility>
#include <vector>

#include "BuildIdUtils.h"
#include "CdpSession.h"
#include "dfx/heap/DfxHeapSampler.h"
#include "JsonReader.h"
#include "Memory.h"

namespace kmp {
namespace debug_agent {
namespace {

using kotlin::dfx::heap::AllocationSample;
using kotlin::dfx::heap::DfxHeapSampler;
using kotlin::dfx::heap::HeapEvent;

std::string Quoted(const std::string& value)
{
    return "\"" + DfxEscapeJsonValue(value) + "\"";
}

uint64_t NowWallMs() noexcept
{
    return static_cast<uint64_t>(
        std::chrono::duration_cast<std::chrono::milliseconds>(
            std::chrono::system_clock::now().time_since_epoch()).count());
}

uint64_t NowMonotonicUs() noexcept
{
    return static_cast<uint64_t>(
        std::chrono::duration_cast<std::chrono::microseconds>(
            std::chrono::steady_clock::now().time_since_epoch()).count());
}

// Parameter access goes through the shared JsonReader (dfx/api/cpp/JsonReader.cpp): it validates the
// whole document, decodes escapes and only exposes top-level members, so this domain does not scan the
// request text by itself.
bool ReadParamsObject(const std::string& params, dfx::JsonDocument& out)
{
    return dfx::ReadJsonDocument(params, out) && out.type == dfx::JsonType::OBJECT;
}

bool ReadInt64Param(const dfx::JsonDocument& document, const char* key, int64_t& out) noexcept
{
    const dfx::JsonValue* value = document.Find(key);
    return value != nullptr && value->ReadInt64(out);
}

bool ReadStringParam(const dfx::JsonDocument& document, const char* key, std::string& out)
{
    const dfx::JsonValue* value = document.Find(key);
    if (value == nullptr || value->type != dfx::JsonType::STRING) {
        return false;
    }
    out = value->text;
    return true;
}

std::string JoinRecords(const std::deque<std::string>& records)
{
    std::string out;
    for (const auto& record : records) {
        if (!out.empty()) {
            out += ',';
        }
        out += record;
    }
    return out;
}

std::string BaseName(const std::string& path)
{
    const auto slash = path.find_last_of('/');
    return slash == std::string::npos ? path : path.substr(slash + 1);
}

// Build id of the Kotlin/Native image this runtime is linked into; the Host pairs it with the matching
// symbol file. Resolved once per process: the .so path comes from the maps entry covering this translation
// unit, so no dlsym/dladdr support is needed. Empty when it cannot be resolved (non-ELF target, or an image
// without a readable build-id note).
const std::string& RuntimeImageBuildId()
{
    static const std::string buildId = []() -> std::string {
        // target_pid = 0: the current process.
        const auto entries = BuildIdUtils::parseMapsFile(0);
        if (entries.empty()) {
            return std::string();
        }
        const auto address = reinterpret_cast<uintptr_t>(&RuntimeImageBuildId);
        const std::string imagePath = BuildIdUtils::findSoPathFromMaps(address, entries);
        if (imagePath.empty()) {
            return std::string();
        }
        std::vector<uint8_t> bytes;
        return BuildIdUtils::getSoBuildId(imagePath, bytes);
    }();
    return buildId;
}

void ResolveFrameImage(uintptr_t pc, const std::vector<MapsEntry>& maps, std::string& image, uint64_t& imageOffset)
{
    for (const auto& entry : maps) {
        if (pc >= entry.startAddr && pc < entry.endAddr) {
            image = BaseName(entry.soPath);
            // Module-relative, not segment-relative: symbol files are indexed by the address the
            // loader assigned inside the image (see BuildIdUtils::ModuleRelativeAddress).
            imageOffset = BuildIdUtils::ModuleRelativeAddress(pc, entry);
            return;
        }
    }
    // Not mapped (or maps unreadable, e.g. on the host): keep the raw pc so the Host can still symbolize by
    // module + offset once it knows the image.
    image.clear();
    imageOffset = static_cast<uint64_t>(pc);
}

} // namespace

KMPMemoryDomain::KMPMemoryDomain(CdpSession& session) noexcept : session_(session) {}

KMPMemoryDomain::~KMPMemoryDomain()
{
    StopPollThread();
    if (refreshThread_.joinable()) {
        refreshThread_.join();
    }
    // enable/disable has process scope: dropping the session also turns the hooks off.
    DfxHeapSampler::instance().setEnabled(false);
}

void KMPMemoryDomain::StartPollThread()
{
    {
        std::lock_guard<std::mutex> lock(batchMutex_);
        const uint64_t wall = NowWallMs();
        lastHeapFlushMs_ = wall;
        lastTimelineFlushMs_ = wall;
        haveTick_ = false;
        pendingWallJump_ = false;
        pendingWallJumpMs_ = 0;
    }
    pollStop_.store(false, std::memory_order_release);
    pollThread_ = std::thread([this]() { PollLoop(); });
}

void KMPMemoryDomain::StopPollThread()
{
    pollStop_.store(true, std::memory_order_release);
    if (pollThread_.joinable()) {
        pollThread_.join();
    }
}

void KMPMemoryDomain::SendEvent(const std::string& method, const std::string& paramsJson)
{
    session_.SendEvent(method, paramsJson);
}

void KMPMemoryDomain::AppendBounded(std::deque<std::string>& buffer, size_t cap, std::string entry,
    uint64_t& dropped) noexcept
{
    try {
        if (buffer.size() >= cap) {
            // Backpressure keeps the newest records: the panel should follow the current moment, and the drop
            // counter lets it draw the gap instead of silently connecting both ends of the curve.
            buffer.pop_front();
            ++dropped;
        }
        buffer.push_back(std::move(entry));
    } catch (...) {
        // Diagnostic path: an allocation failure here must not escape into the runtime.
    }
}

void KMPMemoryDomain::AppendHeapPoint(uint64_t allocatedBytes, uint64_t liveBytes, uint64_t monoUs,
    uint64_t wallMs) noexcept
{
    try {
        std::lock_guard<std::mutex> lock(batchMutex_);
        std::string point = "{\"allocatedBytes\":" + std::to_string(allocatedBytes) +
            ",\"liveBytes\":" + std::to_string(liveBytes) +
            ",\"tUs\":" + std::to_string(monoUs) +
            ",\"wallMs\":" + std::to_string(wallMs) +
            ",\"wallJump\":" + (pendingWallJump_ ? "true" : "false");
        if (pendingWallJump_) {
            point += ",\"wallJumpMs\":" + std::to_string(pendingWallJumpMs_);
        }
        point += "}";
        pendingWallJump_ = false;
        pendingWallJumpMs_ = 0;
        AppendBounded(heapPoints_, kMaxBufferedRecords, std::move(point), droppedHeapPoints_);
    } catch (...) {
        // Diagnostic path: an allocation failure here must not escape into the runtime.
    }
}

void KMPMemoryDomain::AppendTimelineEntry(std::string entry) noexcept
{
    try {
        std::lock_guard<std::mutex> lock(batchMutex_);
        if (pendingWallJump_) {
            // {...,"epoch":N} -> add the jump marker before the closing brace.
            if (!entry.empty() && entry.back() == '}') {
                entry.pop_back();
                entry += ",\"wallJump\":true,\"wallJumpMs\":" + std::to_string(pendingWallJumpMs_) + "}";
            }
            pendingWallJump_ = false;
            pendingWallJumpMs_ = 0;
        } else if (!entry.empty() && entry.back() == '}') {
            entry.pop_back();
            entry += ",\"wallJump\":false}";
        }
        AppendBounded(timelineEntries_, kMaxBufferedRecords, std::move(entry), droppedTimelineEntries_);
    } catch (...) {
        // Diagnostic path: an allocation failure here must not escape into the runtime.
    }
}

void KMPMemoryDomain::AppendSamplerEvent(const HeapEvent& event, uint64_t monoNowUs, uint64_t wallNowMs)
{
    switch (event.kind) {
        case HeapEvent::Kind::kAllocSample: {
            // Allocation samples are not a CDP timeline entry: they go to the bounded sample store
            // that getAllocationSamples answers from.
            const auto span = event.frames.data();
            DfxHeapSampler::instance().storeSample(event.tUs, event.weight, span.data(), span.size());
            break;
        }
        case HeapEvent::Kind::kGcStart:
        case HeapEvent::Kind::kGcEnd:
        case HeapEvent::Kind::kStwEnter:
        case HeapEvent::Kind::kStwExit: {
            const char* type = event.kind == HeapEvent::Kind::kGcStart      ? "gcStart"
                : event.kind == HeapEvent::Kind::kGcEnd                     ? "gcEnd"
                : event.kind == HeapEvent::Kind::kStwEnter                  ? "stwEnter"
                                                                           : "stwExit";
            // The event carries a monotonic timestamp only; shift it onto the wall clock at the moment
            // it is drained so the timeline can be aligned with a Performance recording.
            const uint64_t eventWallMs =
                monoNowUs >= event.tUs ? wallNowMs - (monoNowUs - event.tUs) / 1000 : wallNowMs;
            std::string entry = "{\"type\":\"" + std::string(type) +
                "\",\"startUs\":" + std::to_string(event.tUs) +
                ",\"wallMs\":" + std::to_string(eventWallMs) +
                ",\"epoch\":" + std::to_string(event.epoch);
            if (event.kind == HeapEvent::Kind::kGcEnd) {
                entry += ",\"liveBytes\":" + std::to_string(event.liveBytes);
            }
            entry += "}";
            AppendTimelineEntry(std::move(entry));
            break;
        }
    }
}

void KMPMemoryDomain::DrainSamplerEvents(uint64_t monoNowUs, uint64_t wallNowMs) noexcept
{
    auto& sampler = DfxHeapSampler::instance();
    try {
        HeapEvent event;
        while (sampler.popEvent(event)) {
            AppendSamplerEvent(event, monoNowUs, wallNowMs);
        }
        const uint64_t droppedInSampler = sampler.takeDroppedEvents();
        if (droppedInSampler != 0) {
            std::lock_guard<std::mutex> lock(batchMutex_);
            droppedTimelineEntries_ += droppedInSampler;
        }
    } catch (...) {
        // Diagnostic path: an allocation failure here must not escape into the runtime.
    }
}

std::string KMPMemoryDomain::TakeHeapUsagePayloadLocked(uint64_t wallNowMs)
{
    if (heapPoints_.empty()) {
        return std::string();
    }
    std::string payload = "{\"points\":[" + JoinRecords(heapPoints_) +
        "],\"dropped\":" + std::to_string(droppedHeapPoints_) + "}";
    heapPoints_.clear();
    droppedHeapPoints_ = 0;
    lastHeapFlushMs_ = wallNowMs;
    return payload;
}

std::string KMPMemoryDomain::TakeTimelinePayloadLocked(uint64_t wallNowMs)
{
    if (timelineEntries_.empty()) {
        return std::string();
    }
    std::string payload = "{\"events\":[" + JoinRecords(timelineEntries_) +
        "],\"dropped\":" + std::to_string(droppedTimelineEntries_) + "}";
    timelineEntries_.clear();
    droppedTimelineEntries_ = 0;
    lastTimelineFlushMs_ = wallNowMs;
    return payload;
}

void KMPMemoryDomain::FlushBatches(uint64_t wallNowMs) noexcept
{
    try {
        std::string heapPayload;
        std::string timelinePayload;
        {
            std::lock_guard<std::mutex> lock(batchMutex_);
            // A wall-clock rollback leaves the baselines in the future, which would freeze the interval
            // flush until the clock catches up; rebase them (DetectWallJump already flagged the jump).
            if (wallNowMs < lastHeapFlushMs_) {
                lastHeapFlushMs_ = wallNowMs;
            }
            if (wallNowMs < lastTimelineFlushMs_) {
                lastTimelineFlushMs_ = wallNowMs;
            }
            const bool heapByCount = heapPoints_.size() >= kHeapFlushPoints;
            const bool heapByTime = !heapPoints_.empty() && wallNowMs - lastHeapFlushMs_ >= kFlushIntervalMs;
            if (heapByCount || heapByTime) {
                heapPayload = TakeHeapUsagePayloadLocked(wallNowMs);
            }
            // A GC storm is bounded on the timeline by wall time only: 500 ms already is as dense as the panel
            // can show, and unlike heap points there is no "message size" reason to flush sooner.
            if (!timelineEntries_.empty() && wallNowMs - lastTimelineFlushMs_ >= kFlushIntervalMs) {
                timelinePayload = TakeTimelinePayloadLocked(wallNowMs);
            }
        }
        // Inside the guard as well: SendEvent builds a frame string and can throw on allocation failure.
        if (!heapPayload.empty()) {
            SendEvent("KMPMemory.heapUsage", heapPayload);
        }
        if (!timelinePayload.empty()) {
            SendEvent("KMPMemory.gcTimeline", timelinePayload);
        }
    } catch (...) {
        // Diagnostic path: an allocation failure here must not escape into the runtime.
    }
}

void KMPMemoryDomain::ClearBatches() noexcept
{
    try {
        std::lock_guard<std::mutex> lock(batchMutex_);
        heapPoints_.clear();
        timelineEntries_.clear();
        droppedHeapPoints_ = 0;
        droppedTimelineEntries_ = 0;
        lastHeapFlushMs_ = NowWallMs();
        lastTimelineFlushMs_ = lastHeapFlushMs_;
        // A refreshed chart starts without a pending wall-clock jump marker.
        pendingWallJump_ = false;
        pendingWallJumpMs_ = 0;
    } catch (...) {
        // Diagnostic path: an allocation failure here must not escape into the runtime.
    }
}

void KMPMemoryDomain::Refresh() noexcept
{
    // Reset the chart before the GC, not after: the poll thread may drain the sampler queue while the
    // GC runs, and clearing afterwards would drop the gcStart/gcEnd/stwEnter/stwExit events that the
    // refresh was asked to produce.
    try {
        ClearBatches();
    } catch (...) {
        // Diagnostic path: an allocation failure here must not escape into the runtime.
    }
    try {
        // The GC entry needs the runtime context installed on the calling thread, like every other
        // C++ -> Kotlin boundary; run it on this worker so the CDP IO thread stays responsive.
        // Reentrant: the refresh worker may already hold the runtime lock.
        kotlin::CalledFromNativeGuard guard(true);
        Kotlin_native_internal_GC_collect(nullptr);
    } catch (...) {
        // A diagnostic refresh must not take the session down: the Host still gets the completion event.
    }
    try {
        SendEvent("KMPMemory.refreshed", "{\"gc\":true}");
    } catch (...) {
        // The worker is noexcept: a failed refresh event must not call std::terminate.
    }
    refreshRunning_.store(false, std::memory_order_release);
}

void KMPMemoryDomain::PollLoop() noexcept
{
    auto& sampler = DfxHeapSampler::instance();
    while (!pollStop_.load(std::memory_order_acquire)) {
        std::this_thread::sleep_for(std::chrono::milliseconds(kPollIntervalMs));
        if (pollStop_.load(std::memory_order_acquire)) {
            break;
        }
        try {
            const uint64_t monoUs = NowMonotonicUs();
            const uint64_t wallMs = NowWallMs();

            // Wall clock jump detection runs on every tick, not only when a record is produced: a jump that
            // happens while nothing is emitted still has to be attached to the next record (§4.2.7).
            DetectWallJump(monoUs, wallMs);

            // 1) Heap usage data point: allocated bytes moved by at least the threshold, in either direction.
            //    A reading of 0 means the platform has no allocator accounting (CMC/CRT): emitting a flat zero
            //    curve would read as "the heap never grew", which is the opposite of the truth.
            const uint64_t allocated = sampler.allocatedBytes();
            const uint64_t lastReported = sampler.lastReported();
            const uint64_t threshold = sampler.threshold();
            if (allocated != 0 && (allocated >= lastReported + threshold || allocated < lastReported)) {
                sampler.setLastReported(allocated);
                AppendHeapPoint(allocated, sampler.liveBytes(), monoUs, wallMs);
            }

            // 2) GC / STW events and allocation samples produced since the previous tick.
            DrainSamplerEvents(monoUs, wallMs);

            // 3) Batched flush.
            FlushBatches(wallMs);
        } catch (...) {
            // The poll thread is a diagnostic helper: it must not die on an allocation failure.
        }
    }
}

void KMPMemoryDomain::DetectWallJump(uint64_t monoUs, uint64_t wallMs) noexcept
{
    if (!haveTick_) {
        lastTickMonoUs_ = monoUs;
        lastTickWallMs_ = wallMs;
        haveTick_ = true;
        return;
    }
    const int64_t wallDelta = static_cast<int64_t>(wallMs - lastTickWallMs_);
    const int64_t monotonicDelta = static_cast<int64_t>((monoUs - lastTickMonoUs_) / 1000);
    const int64_t skew = wallDelta - monotonicDelta;
    if (skew > static_cast<int64_t>(kWallJumpToleranceMs) || skew < -static_cast<int64_t>(kWallJumpToleranceMs)) {
        // The refresh thread also resets these fields (ClearBatches), so every access takes batchMutex_;
        // the poll thread no longer writes them lock-free.
        std::lock_guard<std::mutex> lock(batchMutex_);
        pendingWallJump_ = true;
        pendingWallJumpMs_ = skew;
    }
    lastTickMonoUs_ = monoUs;
    lastTickWallMs_ = wallMs;
}

bool KMPMemoryDomain::HandleMethod(const std::string& method, int id, const std::string& params,
    std::string& outResponse)
{
    if (method == "KMPMemory.refresh") {
        return HandleRefresh(id, outResponse);
    }

    if (method == "KMPMemory.enable") {
        return HandleEnable(id, outResponse);
    }

    if (method == "KMPMemory.disable") {
        return HandleDisable(id, outResponse);
    }

    if (method == "KMPMemory.setSamplingSize") {
        return HandleSetSamplingSize(id, params, outResponse);
    }

    if (method == "KMPMemory.getSamplingSize") {
        return HandleGetSamplingSize(id, outResponse);
    }

    if (method == "KMPMemory.getAllocationSamples") {
        return HandleGetAllocationSamples(id, params, outResponse);
    }

    return false;
}

bool KMPMemoryDomain::HandleRefresh(int id, std::string& outResponse)
{
    // The Host Refresh action: run a full GC and clear the chart. The GC blocks its worker, never the
    // IO thread; KMPMemory.refreshed tells the Host to redraw once the collection has finished.
    bool expected = false;
    if (refreshRunning_.compare_exchange_strong(expected, true)) {
        try {
            if (refreshThread_.joinable()) {
                refreshThread_.join();
            }
            refreshThread_ = std::thread([this] { Refresh(); });
        } catch (...) {
            refreshRunning_.store(false, std::memory_order_release);
        }
    }
    outResponse = DfxOkResponse(id, "{\"accepted\":true}");
    return true;
}

bool KMPMemoryDomain::HandleEnable(int id, std::string& outResponse)
{
    const bool alreadyEnabled = enabled_.exchange(true, std::memory_order_acq_rel);
    if (!alreadyEnabled) {
        ClearBatches();
        DfxHeapSampler::instance().setLastReported(0);
        StartPollThread();
        DfxHeapSampler::instance().setEnabled(true);
    }
    const std::string metrics = "{\"allocatedBytes\":" +
        std::string(DfxHeapSampler::supportsAllocatedBytes() ? "true" : "false") +
        ",\"liveBytes\":" + (DfxHeapSampler::supportsLiveBytes() ? "true" : "false") +
        ",\"gcTimeline\":" + (DfxHeapSampler::supportsGcTimeline() ? "true" : "false") +
        ",\"allocationSamples\":true}";
    outResponse = DfxOkResponse(id, "{\"availableMetrics\":" + metrics +
        ",\"samplingSize\":" + std::to_string(DfxHeapSampler::instance().threshold()) +
        ",\"defaultSize\":" + std::to_string(DfxHeapSampler::kDefaultThresholdBytes) +
        ",\"minSize\":" + std::to_string(DfxHeapSampler::kMinThresholdBytes) +
        ",\"maxSize\":" + std::to_string(DfxHeapSampler::kMaxThresholdBytes) +
        ",\"pollIntervalMs\":" + std::to_string(kPollIntervalMs) + "}");
    return true;
}

bool KMPMemoryDomain::HandleDisable(int id, std::string& outResponse)
{
    if (enabled_.exchange(false, std::memory_order_acq_rel)) {
        DfxHeapSampler::instance().setEnabled(false);
        StopPollThread();
        ClearBatches();
        // Discard the queue-side drop counters as well: the next enable starts from a clean pipeline.
        static_cast<void>(DfxHeapSampler::instance().takeDroppedEvents());
    }
    outResponse = DfxOkResponse(id, "{}");
    return true;
}

bool KMPMemoryDomain::HandleSetSamplingSize(int id, const std::string& params, std::string& outResponse)
{
    dfx::JsonDocument document;
    if (!ReadParamsObject(params, document)) {
        outResponse = DfxError(id, JsonRpcError::INVALID_PARAMS, "params must be a JSON object",
            DfxErrorCode::INVALID_PARAMS, "{}");
        return true;
    }
    int64_t size = 0;
    if (!ReadInt64Param(document, "samplingSize", size)) {
        outResponse = DfxError(id, JsonRpcError::INVALID_PARAMS, "params.samplingSize is required",
            DfxErrorCode::INVALID_PARAMS, "{}");
        return true;
    }
    if (size < static_cast<int64_t>(DfxHeapSampler::kMinThresholdBytes) ||
        size > static_cast<int64_t>(DfxHeapSampler::kMaxThresholdBytes)) {
        outResponse = DfxError(id, JsonRpcError::INVALID_PARAMS,
            "samplingSize out of range [1024, 1048576]", DfxErrorCode::INVALID_PARAMS,
            "{\"minSize\":" + std::to_string(DfxHeapSampler::kMinThresholdBytes) +
                ",\"maxSize\":" + std::to_string(DfxHeapSampler::kMaxThresholdBytes) +
                ",\"requestedSize\":" + std::to_string(size) + "}");
        return true;
    }

    auto& sampler = DfxHeapSampler::instance();
    const uint64_t previous = sampler.threshold();
    const uint64_t applied = static_cast<uint64_t>(size);
    sampler.setThreshold(applied);
    // The threshold is process state: the baseline of the last emitted point no longer compares against
    // the new value, so restart it; otherwise the next point might jump by up to one old threshold.
    sampler.setLastReported(0);

    std::string scope = "session"; // echoed only: both scopes share the process-wide value
    static_cast<void>(ReadStringParam(document, "scope", scope));

    const uint64_t changedAt = NowWallMs();
    // Broadcast: a value changed by the app side (or by another session) must refresh the panel's input.
    SendEvent("KMPMemory.samplingSizeChanged", "{\"previousSize\":" + std::to_string(previous) +
        ",\"currentSize\":" + std::to_string(applied) +
        ",\"changedBy\":\"cdp\",\"timestamp\":" + std::to_string(changedAt) + "}");
    outResponse = DfxOkResponse(id, "{\"appliedSize\":" + std::to_string(applied) +
        ",\"previousSize\":" + std::to_string(previous) +
        ",\"appliedAt\":" + std::to_string(changedAt) +
        ",\"scope\":" + Quoted(scope) + "}");
    return true;
}

bool KMPMemoryDomain::HandleGetSamplingSize(int id, std::string& outResponse)
{
    const bool supported = DfxHeapSampler::supportsAllocatedBytes();
    std::string result = "{\"samplingSize\":" + std::to_string(DfxHeapSampler::instance().threshold()) +
        ",\"defaultSize\":" + std::to_string(DfxHeapSampler::kDefaultThresholdBytes) +
        ",\"minSize\":" + std::to_string(DfxHeapSampler::kMinThresholdBytes) +
        ",\"maxSize\":" + std::to_string(DfxHeapSampler::kMaxThresholdBytes) +
        ",\"supported\":" + (supported ? "true" : "false");
    if (!supported) {
        // Degraded run (CMC/CRT): tell the panel why the threshold box is disabled instead of letting it
        // set a number that no heap curve can ever use.
        result += ",\"unsupportedReason\":" + Quoted(
            "current collector does not expose heap accounting (CMC/CRT); allocation sampling is still "
            "available via KMPMemory.getAllocationSamples");
    }
    result += "}";
    outResponse = DfxOkResponse(id, result);
    return true;
}

namespace {

// One sample's frames as JSON. Kept out of the handler: the code check limits a function to 50 logical lines
// (G.FUD.05) and the handler also owns the window filtering and the payload envelope.
std::string FramesJson(const AllocationSample& sample, const std::vector<MapsEntry>& maps)
{
    std::string frames;
    for (const uintptr_t pc : sample.pcs) {
        std::string image;
        uint64_t imageOffset = 0;
        ResolveFrameImage(pc, maps, image, imageOffset);
        if (!frames.empty()) {
            frames += ',';
        }
        frames += "{\"pc\":" + std::to_string(pc) + ",\"image\":" + Quoted(image) +
            ",\"imageOffset\":" + std::to_string(imageOffset) + "}";
    }
    return frames;
}

} // namespace

bool KMPMemoryDomain::HandleGetAllocationSamples(int id, const std::string& params, std::string& outResponse)
{
    int64_t fromUs = 0;
    int64_t toUs = 0;
    // A negative bound is treated as "not given": the window is a monotonic-clock interval, so a negative
    // value is meaningless and must not silently filter every sample out.
    dfx::JsonDocument document;
    const bool parsed = ReadParamsObject(params, document);
    const bool hasFrom = parsed && ReadInt64Param(document, "fromUs", fromUs) && fromUs >= 0;
    const bool hasTo = parsed && ReadInt64Param(document, "toUs", toUs) && toUs >= 0;

    auto& sampler = DfxHeapSampler::instance();
    const auto snapshot = sampler.snapshotSamples();
    // target_pid = 0: the current process.
    const auto maps = BuildIdUtils::parseMapsFile(0);

    std::string samples;
    size_t sampleCount = 0;
    bool truncated = false;
    for (const auto& sample : snapshot) {
        if (hasFrom && sample.tUs < static_cast<uint64_t>(fromUs)) {
            continue;
        }
        if (hasTo && sample.tUs > static_cast<uint64_t>(toUs)) {
            continue;
        }
        if (sampleCount >= kMaxSamplesPerResponse) {
            truncated = true;
            break;
        }
        const std::string frames = FramesJson(sample, maps);
        if (!samples.empty()) {
            samples += ',';
        }
        samples += "{\"tUs\":" + std::to_string(sample.tUs) +
            ",\"weight\":" + std::to_string(sample.weight) +
            ",\"frames\":[" + frames + "]}";
        ++sampleCount;
    }

    const std::string result = "{\"samples\":[" + samples + "]" +
        ",\"sampleCount\":" + std::to_string(sampleCount) +
        ",\"truncated\":" + (truncated ? "true" : "false") +
        ",\"droppedSamples\":" + std::to_string(sampler.takeDroppedSamples()) +
        ",\"buildId\":" + Quoted(RuntimeImageBuildId()) + "}";
    outResponse = DfxOkResponse(id, result);
    return true;
}

} // namespace debug_agent
} // namespace kmp

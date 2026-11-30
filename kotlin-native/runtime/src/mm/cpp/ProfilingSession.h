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

#ifndef RUNTIME_MM_PROFILING_SESSION_H
#define RUNTIME_MM_PROFILING_SESSION_H

#include <atomic>
#include <cstddef>
#include <cstdint>
#include <string>

#include "ProfilingTypes.h"

namespace kotlin {
namespace dfx {
namespace profiling {

class ProfilingSession {
public:
    static ProfilingSession& Instance() noexcept;

    ProfilingError Start(int intervalUs, ThreadScope scope = ThreadScope::K_ALL_KOTLIN_WORKERS) noexcept;
    ProfilingError Stop() noexcept;
    bool IsRunning() const noexcept;

    /** Drop ring samples. Only when not running (after stop). */
    ProfilingError Clear() noexcept;

    ProfilingError DumpRawSamples(const char* path) noexcept;
    /** Session JSON: meta + raw PC samples only (no device symbolization). */
    ProfilingError ExportSession(const char* path) noexcept;

    /**
     * Loaded libkn identity (from dladdr + ELF build-id). Valid before/during sampling;
     * does not require ring data. Use on start for Host/CDP meta.
     */
    const char* LibknPath() const noexcept;
    const std::string& LibknBuildId() const noexcept;
    uintptr_t LibknFbase() const noexcept;

    /** JSON meta for start/stop (intervalUs, libkn path/buildId/fbase). Host symbolizes offline. */
    std::string BuildHostMetaJson(int intervalUs) const noexcept;

    size_t SampleCount() const noexcept;
    size_t DroppedSampleCount() const noexcept;
    size_t DropLockSampleCount() const noexcept;
    size_t OverwrittenSampleCount() const noexcept;
    size_t UnreadOverwrittenSampleCount() const noexcept;
    size_t HostStreamConsumedSampleCount() const noexcept;
    /** Raw-sample ring slot count after last successful start (0 when never started / after clear). */
    size_t SampleRingSlotCount() const noexcept;
    /** Resident ring bytes (slots × bytes-per-slot); scales with IntervalUs at start. */
    size_t SampleRingAllocatedBytes() const noexcept;
    int TargetThreadCount() const noexcept;
    int DiscoveredThreadCount() const noexcept;
    bool IsTargetListCapped() const noexcept;
    int OnCpuBusySetLive() const noexcept;
    uint64_t OnCpuBusySetAvg() const noexcept;
    int OnCpuBusySetCap() const noexcept;

    bool PeekHostStream(RawStreamSpan* a, RawStreamSpan* b, size_t* sampleCount) const noexcept;
    void ConsumeHostStream(size_t sampleCount) noexcept;
    bool HasHostStreamData() const noexcept;
    bool HasPauseStream() const noexcept;
    size_t PeekPauseStream(PauseMarker* out, size_t max) const noexcept;
    void ConsumePauseStream(size_t n) noexcept;
    uint64_t StwDroppedSampleCount() const noexcept;
    uint64_t DiagHandlerEnter() const noexcept;
    uint64_t DiagCpuFilterKeep() const noexcept;
    uint64_t DiagCpuFilterSkip() const noexcept;
    uint64_t DiagTimerOverruns() const noexcept;

    size_t PullRawSamples(uint8_t* out, size_t maxBytes) noexcept;

    bool HostProfilerRawCloseAfterDrain() const noexcept;
    void ClearHostProfilerRawCloseAfterDrain() noexcept;

private:
    ProfilingSession() noexcept = default;
    ProfilingSession(const ProfilingSession&) = delete;
    ProfilingSession& operator=(const ProfilingSession&) = delete;

    std::atomic<bool> hostProfilerRawCloseAfterDrain_{false};
};

} // namespace profiling
} // namespace dfx
} // namespace kotlin

#endif // RUNTIME_MM_PROFILING_SESSION_H

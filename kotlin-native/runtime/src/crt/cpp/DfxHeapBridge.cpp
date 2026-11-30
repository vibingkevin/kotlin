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

#include "DfxHeapBridge.h"

#include "dfx/heap/DfxHeapSampler.h"
#include "heap/base_gc_snapshot.h"

namespace kotlin {

namespace {

using kotlin::dfx::heap::DfxHeapSampler;

constexpr uint64_t kNsPerUs = 1000;

void NotePause(uint64_t epoch, uint64_t startNs, uint64_t endNs) noexcept {
    if (startNs != 0 && endNs > startNs) {
        DfxHeapSampler::instance().noteStwPhase(epoch, startNs / kNsPerUs, endNs / kNsPerUs);
    }
}

// CMC bridge: one snapshot per GC cycle, published before the mutators resume.
class CmcHeapSnapshotBridge final : public common::BaseGCSnapshotInterface {
public:
    void onGCSnapshot(const common::GCSnapshot& snapshot) noexcept override {
        auto& sampler = DfxHeapSampler::instance();
        // Queue in timeline order (gcStart -> STW phases -> gcEnd): the consumer appends events in
        // queue order, so a gcEnd pushed before the pauses would render as GC end before the STW.
        sampler.noteGcCycleStart(snapshot.epoch, snapshot.startTimeNs / kNsPerUs);
        NotePause(snapshot.epoch, snapshot.initMarkPauseStartNs, snapshot.initMarkPauseEndNs);
        NotePause(snapshot.epoch, snapshot.finalMarkPauseStartNs, snapshot.finalMarkPauseEndNs);
        // STW-only cycle: keep the total pause visible when there are no separate mark phases.
        if (snapshot.initMarkPauseEndNs == 0 && snapshot.finalMarkPauseEndNs == 0 &&
            snapshot.totalStwNs > 0) {
            sampler.noteStwPhase(snapshot.epoch, snapshot.startTimeNs / kNsPerUs,
                                 (snapshot.startTimeNs + snapshot.totalStwNs) / kNsPerUs);
        }
        sampler.noteGcCycleEnd(snapshot.epoch, snapshot.endTimeNs / kNsPerUs,
                               static_cast<uint64_t>(snapshot.heapBytesAfter));
    }
};

CmcHeapSnapshotBridge g_bridge;

} // namespace

void InstallDfxHeapSnapshotBridge() noexcept {
    common::BaseGCSnapshotPublisher::RegisterGCSnapshotInterface(&g_bridge);
}

} // namespace kotlin

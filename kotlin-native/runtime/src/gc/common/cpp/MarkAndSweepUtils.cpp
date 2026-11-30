/*
 * Copyright 2010-2021 JetBrains s.r.o. Use of this source code is governed by the Apache 2.0 license
 * that can be found in the LICENSE file.
 */

#include "MarkAndSweepUtils.hpp"

#ifdef KONAN_OHOS
#include "dfx/heap/DfxHeapSampler.h"
#endif

void kotlin::gc::stopTheWorld(GCHandle gcHandle, const char* reason) noexcept {
#ifdef KONAN_OHOS
    // SR003: STW enter (KMPMemory.gcTimeline). The timestamp is taken before the suspension request, so the
    // reported interval also covers waiting for every thread to reach a safepoint. Recording it after
    // WaitForThreadsSuspension would be tighter, but this path runs while the world is stopping and the
    // sampler takes a lock to enqueue - the design deliberately keeps the hook ahead of the request.
    kotlin::dfx::heap::DfxHeapSampler::instance().noteStwEnter(gcHandle.getEpoch());
#endif
    mm::RequestThreadsSuspension(reason);
    gcHandle.suspensionRequested();

    mm::WaitForThreadsSuspension();
    gcHandle.threadsAreSuspended();
}

void kotlin::gc::resumeTheWorld(kotlin::gc::GCHandle gcHandle) noexcept {
    mm::ResumeThreads();
    gcHandle.threadsAreResumed();
#ifdef KONAN_OHOS
    // SR003: STW exit, paired with stopTheWorld; the same epoch identifies the GC that owns both events.
    kotlin::dfx::heap::DfxHeapSampler::instance().noteStwExit(gcHandle.getEpoch());
#endif
}

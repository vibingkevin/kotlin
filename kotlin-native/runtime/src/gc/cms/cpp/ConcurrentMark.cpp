/*
 * Copyright 2010-2024 JetBrains s.r.o. Use of this source code is governed by the Apache 2.0 license
 * that can be found in the LICENSE file.
 */

#include "ConcurrentMark.hpp"

#include "MarkAndSweepUtils.hpp"
#include "GCStatistics.hpp"
#include "GCImpl.hpp"
#include "CompressedStackMap.hpp"
#include "FpUnwind.h"
#include "GlobalData.hpp"
#include "Memory.h"
#include "StackMap.hpp"
#include "TypeInfo.h"

#include <iostream>
#include <sstream>
#include <unordered_map>
#include <vector>
#ifdef KONAN_OHOS
#include <hilog/log.h>
#endif

#define DUMP_DEBUG_INFO 0

// Unified stackmap-format switch — see MainGCThread.hpp for the full contract.
// ON (1) lazy compressed per-function lookup; OFF (0) eager standard pc2CallSiteInfo().
// Driven by runtime/build.gradle.kts (-DENABLE_COMPRESSED_BITMAP_STACKMAP).
#ifndef ENABLE_COMPRESSED_BITMAP_STACKMAP
#define ENABLE_COMPRESSED_BITMAP_STACKMAP 1
#endif

using namespace kotlin;

namespace {

class FlushActionActivator final : public mm::ExtraSafePointActionActivator<FlushActionActivator> {};

} // namespace

void gc::mark::ConcurrentMark::ThreadData::onSuspendForGC() noexcept {}

bool gc::mark::ConcurrentMark::ThreadData::tryLockRootSet() noexcept {
    bool expected = false;
    bool locked = rootSetLocked_.compare_exchange_strong(expected, true, std::memory_order_acq_rel);
    if (locked) {
        RuntimeLogDebug(
                {kTagGC}, "Thread %" PRIuPTR " have exclusively acquired thread %" PRIuPTR "'s root set", konan::currentThreadId(),
                threadData_.threadId());
    }
    return locked;
}

void gc::mark::ConcurrentMark::ThreadData::publish() noexcept {
    threadData_.Publish();
}

void gc::mark::ConcurrentMark::ThreadData::clearMarkFlags() noexcept {
    rootSetLocked_.store(false, std::memory_order_release);
}

void gc::mark::ConcurrentMark::ThreadData::ensureFlushActionExecuted() noexcept {
    flushAction_->ensureExecuted([this] { markQueue()->forceFlush(); });
}

void gc::mark::ConcurrentMark::ThreadData::onSafePoint() noexcept {
    FlushActionActivator::doIfActive([this] { ensureFlushActionExecuted(); });
}

void gc::mark::ConcurrentMark::setupBeforeSTW(GCHandle gcHandle) {
    gcHandle_ = gcHandle;

    lockedMutatorsList_ = mm::ThreadRegistry::Instance().LockForIter();

    parallelProcessor_.construct();
}

void gc::mark::ConcurrentMark::endMarkingEpoch() {
    parallelProcessor_.destroy();
    resetMutatorFlags();
    lockedMutatorsList_ = std::nullopt;
}

void gc::mark::ConcurrentMark::markInSTW() {
    std::unique_lock markLock(markMutex_);
    ParallelProcessor::Worker mainWorker(*parallelProcessor_);
    GCLogDebug(gcHandle().getEpoch(), "Creating main (#0) mark worker");

    // create mutator mark queues
    for (auto& thread : *lockedMutatorsList_) {
        thread.gc().impl().mark_.markQueue().construct(*parallelProcessor_);
    }

    completeMutatorsRootSet(mainWorker);

    barriers::enableBarriers(gcHandle().getEpoch());
#if DUMP_DEBUG_INFO
    std::cout << "stw1 end" << std::endl;
#endif
    resumeTheWorld(gcHandle());

    // global root set must be collected after all the mutator's global data have been published
    collectRootSetGlobals<MarkTraits>(gcHandle(), mainWorker);

    // Mutator threads might release their internal batch at a pretty arbitrary moment (during a barrier execution with overflow).
    // So there are not so many reliable ways to track releases of new work.
    // The number of batches shared inside a parallel processor may only grow,
    // we use this number to decide when to finish the mark.
    auto everSharedBatches = parallelProcessor_->batchesEverShared();

    bool terminateInSTW = true;
    for (uint32_t iter = 0; iter < compiler::concurrentMarkMaxIterations(); ++iter) {
        GCLogDebug(gcHandle().getEpoch(), "Building mark closure (attempt #%u)", iter);
        Mark<MarkTraits>(gcHandle(), mainWorker);
        if (tryTerminateMark(everSharedBatches)) {
            terminateInSTW = false; // successfully terminated mark phase concurrently
            break;
        }
    }
    if (terminateInSTW) {
        GCLogWarning(gcHandle().getEpoch(), "Finishing mark closure in STW after %u concurrent attempts",
            compiler::concurrentMarkMaxIterations());
        stopTheWorld(gcHandle(), "GC stop the world: concurrent mark took too long");
        while (true) {
            // A full shared batch queue can make forceFlush() leave work in a
            // mutator queue. Drain what was published and retry until every
            // mutator queue is empty before advancing to weak processing.
            flushMutatorQueues(); // No need for mark termination lock: STW is stronger than it
            Mark<MarkTraits>(gcHandle(), mainWorker);

            bool mutatorQueuesEmpty = true;
            for (auto& thread : *lockedMutatorsList_) {
                if (!thread.gc().impl().mark_.markQueue()->retainsNoWork()) {
                    mutatorQueuesEmpty = false;
                    break;
                }
            }
            if (mutatorQueuesEmpty) break;
            // The previous Mark round has finished; start a new one before draining the retried flush.
            parallelProcessor_->resetForNewWork();
        }
        // Weak processing expects barriers in the correct state even in STW
        barriers::switchToWeakProcessingBarriers();
    }

    // By this point mutator mark queues cannot be populated anymore.
    // However, some threads may still try to enqueue a marked object before they observe the barriers were disabled.
    // Thus, mark queue destruction takes place only later below (in STW).

    gc::processWeaks<DefaultProcessWeaksTraits>(gcHandle(), mm::ExternalRCRefRegistry::instance());

    if (!terminateInSTW) {
        stopTheWorld(gcHandle(), "GC stop the world: prepare to sweep");
    }
#if DUMP_DEBUG_INFO
    std::cout << "stw2 start" << std::endl;
#endif

    barriers::disableBarriers();

    for (auto& thread : *lockedMutatorsList_) {
        thread.gc().impl().mark_.markQueue().destroy();
    }
    endMarkingEpoch();
}

gc::GCHandle& gc::mark::ConcurrentMark::gcHandle() {
    RuntimeAssert(gcHandle_.isValid(), "GCHandle must be initialized");
    return gcHandle_;
}

void gc::mark::ConcurrentMark::completeMutatorsRootSet(MarkTraits::MarkQueue& markQueue) {
    // workers compete for mutators to collect their root set
    for (auto& thread : *lockedMutatorsList_) {
        tryCollectRootSet(thread, markQueue);
    }
}

#if defined(ENABLE_STACKMAP) && ENABLE_COMPRESSED_BITMAP_STACKMAP
static uint64_t *GetStackMapAddress(uint64_t *framePointer)
{
    // The function prologue (AArch64AsmPrinter ADRP hijack) now stores the
    // absolute address of .Lstackmap_start.<func> directly into *(framePointer - 2) using
    // ADRP + ADD (R_AARCH64_ADR_PREL_PG_HI21 + R_AARCH64_ADD_ABS_LO12_NC, both
    // PC-relative and link-time-resolved). This is correct regardless of how
    // many concatenated stackmap blobs end up in the merged .llvm_stackmaps
    // section (the per-module/per-blob index + offsets-table indirection used
    // previously was broken under multi-blob debug builds: indices were
    // per-module-local, so module M>0 frames indexed module 0's offsets).
    // Top 16 bits are reserved for tag bits, mask off before deref.
    uint64_t addr = *(framePointer - 2);
    constexpr uint64_t payloadMask = (1ULL << 48) - 1;
    return reinterpret_cast<uint64_t*>(addr & payloadMask);
}

#endif

#ifdef ENABLE_STACKMAP
// Helper used only by the precise-stackmap frame walking in
// `tryCollectRootSet` above. OFF path doesn't compile this function.
static void CollectStackMapBaseRoot(
    uint64_t* framePointer,
    const uint32_t* programCounter, std::vector<int32_t> &baseRoots)
{
#if ENABLE_COMPRESSED_BITMAP_STACKMAP
    // *(framePointer-1) carries the 0xCAFE DFX sentinel in bits[48:63] (AArch64AsmPrinter ADR
    // hijack); mask it off to recover the function-begin address.
    uint32_t *functionStart = reinterpret_cast<uint32_t*>(*(framePointer - 1) & ((1ULL << 48) - 1));
    uint64_t *stackMapAddress = GetStackMapAddress(framePointer);
    std::unordered_map<int32_t, std::vector<int32_t>> baseToDerivedOffsets;
    stackMap::StackMapBuilder builder(reinterpret_cast<uintptr_t>(functionStart),
        reinterpret_cast<uintptr_t>(programCounter), stackMapAddress);
    builder.collectHeapReferenceMap(baseToDerivedOffsets);
    for (const auto& [baseOffset, derivedOffsets] : baseToDerivedOffsets) {
        (void)derivedOffsets;
        baseRoots.push_back(baseOffset);
    }
#else // else of ENABLE_COMPRESSED_BITMAP_STACKMAP
    // OFF (eager standard): the full pc->callsite table lives on the single global
    // MainGCThread (GC::Impl::gcThread_), not on the per-thread ThreadData. Reach it
    // via the global GC instance: GlobalData -> GC -> GC::Impl -> MainGCThread -> stackMap().
    auto& callSites = mm::GlobalData::Instance().gc().impl().gc().stackMap().pc2CallSiteInfo();
    auto callSite = callSites.find(reinterpret_cast<uintptr_t>(programCounter));
    if (callSite != callSites.end()) {
        for (const auto& [dwarfRegister, offset] : callSite->second) {
            (void)dwarfRegister;
            baseRoots.push_back(offset);
        }
    }
#endif // end of ENABLE_COMPRESSED_BITMAP_STACKMAP
}
#endif // ENABLE_STACKMAP (CollectStackMapBaseRoot)

#define DUMP_UNWIND_FRAME_INFO 0

#ifdef ENABLE_STACKMAP
// Only called from precise-stackmap frame walking in tryCollectRootSet.
static void UnwindLog(uint64_t* fp, const uint32_t* pc)
{
#if DUMP_UNWIND_FRAME_INFO
#ifdef KONAN_OHOS
    std::stringstream ss;
    ss << "      -- unwind log fp: " << std::hex << reinterpret_cast<uintptr_t>(fp)
        << ", pc: " << reinterpret_cast<uintptr_t>(pc) << std::dec;
    OH_LOG_Print(LOG_APP, LOG_INFO, LOG_DOMAIN, "Konan_main", "%{public}s", ss.str().c_str());
#else // ~KONAN_OHOS
    std::cout << "      fp: " << std::hex << reinterpret_cast<uintptr_t>(fp)
                << ", pc: " << reinterpret_cast<uintptr_t>(pc) << std::dec << std::endl;
#endif // ~KONAN_OHOS
#endif // ~DUMP_UNWIND_FRAME_INFO
}
#endif // ENABLE_STACKMAP (UnwindLog)

void gc::mark::ConcurrentMark::tryCollectRootSet(mm::ThreadData& thread, MarkTraits::MarkQueue& markQueue) {
    auto& gcData = thread.gc().impl().mark_;
    if (!gcData.tryLockRootSet()) return;

    GCLogDebug(gcHandle().getEpoch(), "Root set collection on thread %" PRIuPTR " for thread %" PRIuPTR, konan::currentThreadId(), thread.threadId());
    gcData.publish();
    collectRootSetForThread<MarkTraits>(gcHandle(), markQueue, thread);
#ifdef ENABLE_STACKMAP
    // Keep the 2.4 concurrent-mark termination and fallback-STW ordering unchanged.
    // Precise-stackmap frame walking + StackMapBuilder collection.
    // OFF path skips this whole block — `collectRootSetForThread` above
    // already performs the baseline root collection (shadow-stack / TLS /
    // GC roots), which is the only mechanism the baseline relies on. The
    // frame-walking + stackmap base-root extraction here requires
    // `stackMap::StackMapBuilder`, `FpUnwind`, and `KNStateWord` types
    // that exist only on the ON path.
    std::vector<FrameInfo> frameInfos = GetStackFrame(thread);
    if (frameInfos.empty()) {
        return;
    }
#if DUMP_UNWIND_FRAME_INFO
#ifdef KONAN_OHOS
    std::stringstream ss;
    ss  << "----- unwind log start scanning stack";
    OH_LOG_Print(LOG_APP, LOG_INFO, LOG_DOMAIN, "Konan_main", "%{public}s", ss.str().c_str());
#else // ~KONAN_OHOS
    std::cout << "----- start scanning stack" << std::endl;
#endif // ~KONAN_OHOS
#endif // DUMP_UNWIND_FRAME_INFO
    for (const auto& frame : frameInfos) {
        if (frame.fa == nullptr || frame.ip == nullptr) continue;

        auto* framePointer = reinterpret_cast<uint64_t*>(frame.fa);
        UnwindLog(framePointer, frame.ip);
        std::vector<int32_t> baseRoots;
        CollectStackMapBaseRoot(framePointer, frame.ip, baseRoots);
        for (int32_t baseRootOffset : baseRoots) {
            auto* slot = reinterpret_cast<ObjHeader**>(
                    reinterpret_cast<uintptr_t>(framePointer) + baseRootOffset);
            ObjHeader* object = *slot;
            if (object == nullptr) continue;

            auto* state = reinterpret_cast<KNStateWord*>(object);
            if (!state->IsValid()) continue;
            internal::collectRoot<MarkTraits>(markQueue, object);
        }
    }
#endif // ENABLE_STACKMAP
}

/** Terminates the mark loop if possible, otherwise returns `false`. */
bool gc::mark::ConcurrentMark::tryTerminateMark(std::size_t& everSharedBatches) noexcept {
    // prevent unwanted mutations (such as weak-reachable resurrection) during termination detection
    std::unique_lock markTerminationGuard(markTerminationMutex_);

    // has to happen under the termination lock guard
    flushMutatorQueues();

    // After the mutators have been forced to flush their local queues,
    // there is only one possibility for this counter to remain the same as on a previous iteration:
    // 1. Mutator local queues are empty,
    // 2. AND were empty before the flush request was made,
    // 3. AND the last attempt at completing mark closure encountered 0 new objects // FIXME this is actually redundant
    const auto nowSharedBatches = parallelProcessor_->batchesEverShared();
    if (nowSharedBatches > everSharedBatches) {
        everSharedBatches = nowSharedBatches;
        parallelProcessor_->resetForNewWork();
        return false;
    }
    RuntimeAssert(nowSharedBatches == everSharedBatches, "This number must never decrease");

    barriers::switchToWeakProcessingBarriers();
    return true;
}

void gc::mark::ConcurrentMark::flushMutatorQueues() noexcept {
    for (auto& mutator : *lockedMutatorsList_) {
        mutator.gc().impl().mark_.flushAction_.construct();
    }

    {
        FlushActionActivator flushActivator{};

        // wait all mutators flushed
        while (true) {
            bool allDone = true;
            for (auto& mutator : *lockedMutatorsList_) {
                auto& markData = mutator.gc().impl().mark_;
                if (mutator.suspensionData().suspendedOrNative()) {
                    markData.ensureFlushActionExecuted();
                } else if (!markData.flushAction_->executed()) {
                    allDone = false;
                }
            }
            if (allDone) break;
            std::this_thread::yield();
        }
    }

    // It's guaranteed by the activator that no mutator thread would access somethingFlushed_ at this point.
    for (auto& mutator : *lockedMutatorsList_) {
        mutator.gc().impl().mark_.flushAction_.destroy();
    }
}

void gc::mark::ConcurrentMark::resetMutatorFlags() {
    for (auto& mut : *lockedMutatorsList_) {
        mut.gc().impl().mark_.clearMarkFlags();
    }
}

bool gc::mark::test_support::flushActionRequested() {
    return FlushActionActivator::isActive();
}

/*
 * Copyright 2022 JetBrains s.r.o. Use of this source code is governed by the Apache 2.0 license
 * that can be found in the LICENSE file.
 */

#ifndef CUSTOM_ALLOC_CPP_CUSTOMFINALIZERPROCESSOR_HPP_
#define CUSTOM_ALLOC_CPP_CUSTOMFINALIZERPROCESSOR_HPP_

#include <cinttypes>

#include "Allocator.hpp"
#include "AtomicStack.hpp"
#include "CustomLogging.hpp"
#include "ExtraObjectCell.hpp"
#include "FinalizerHooks.hpp"
#include "SegregatedFinalizerQueue.hpp"

namespace kotlin::alloc {

using FinalizerQueueSingle = AtomicStack<ExtraObjectCell>;
using FinalizerQueue = SegregatedFinalizerQueue<FinalizerQueueSingle>;

struct FinalizerQueueTraits {
    static bool isEmpty(const FinalizerQueueSingle& queue) noexcept { return queue.isEmpty(); }

    static void add(FinalizerQueueSingle& into, FinalizerQueueSingle from) noexcept { into.TransferAllFrom(std::move(from)); }

    static void process(FinalizerQueueSingle queue) noexcept {
        while (processSingle(queue)) {
        }
    }

    static bool processSingle(FinalizerQueueSingle& queue) noexcept {
        if (auto* cell = queue.Pop()) {
            auto* extraObject = cell->Data();
            if (auto* baseObject = extraObject->GetBaseObject()) {
#ifdef KONAN_OHOS
                // RunFinalizers may clear typeInfo_ during GC sweep, so read the size first.
                bool restraceEnabled = OH_GetSdkApiVersion() >= OHOS_RESTRACE_MIN_API && restrace;
                uint64_t size = restraceEnabled ? allocatedHeapSize(baseObject) : 0;
#endif
                RunFinalizers(baseObject);
#ifdef KONAN_OHOS
                if (restraceEnabled) {
                    CustomAllocInfo("restrace free object: addr=%p size=%" PRIu64, (void*)baseObject, size);
                    restrace(RES_KMP_HEAP_MASK, (void*)baseObject, size, TAG_RES_KMP_HEAP_MASK, false);
                }
#endif
            } else {
                // This `ExtraObjectData` does not have an object attached. This means
                // that the only finalization step is destroying it.
                destroyExtraObjectData(*extraObject);
            }
            return true;
        }
        return false;
    }
};

} // namespace kotlin::alloc

#endif // CUSTOM_ALLOC_CPP_CUSTOMFINALIZERPROCESSOR_HPP_

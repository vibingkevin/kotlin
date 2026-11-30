/*
 * Copyright (c) 2025 Huawei Device Co., Ltd.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
#pragma once

// KNRootVisitor implements the precise CRT root visitor path and
// unconditionally references stackmap types. CRT is only used when
// stackmap=on (cmc + crt allocator); stackmap=off does not link this TU.
// Wrapping the file with ENABLE_STACKMAP keeps the OFF build healthy.
#ifdef ENABLE_STACKMAP

#include <cstddef>
#include <map>
#include "RootSet.hpp"
#include "KNBaseObject.hpp"

#include "Memory.h"
#include "Utils.hpp"
#include "ThreadData.hpp"

#include "HeapInterface.hpp"


namespace common {

class KNRootsVisitor : public common::RootsRegistryInterface, private kotlin::Pinned {
public:
    // During STW, publish each thread's pending registrations and visit Kotlin globals and strong ExternalRCRef slots.
    void VisitGlobalRoots(const RefFieldVisitor& visitor);

    void VisitConcurrentRoots(const RefFieldVisitor& visitor);

    void VisitMutatorRoots(const RefFieldVisitor& visitor, ThreadHolder* th);

    void VisitGlobalWeakRoots(const WeakRefFieldVisitor& visitor, bool isYoung)
    {
        // TODO:
    }

    void VisitMutatorWeakRoots(const WeakRefFieldVisitor& visitor, ThreadHolder* th, bool isYoung)
    {
        // TODO:
    }

    // Clean up disposed ExternalRCRefs during STW preforward.
    void VisitGlobalPreforwardRoots(const RefFieldVisitor& visitor);

    void VisitMutatorPreforwardRoots(const RefFieldVisitor& visitor, ThreadHolder* th)
    {
        // TODO:
    }

    static KNRootsVisitor& Instance()
    {
        static KNRootsVisitor instance;
        return instance;
    }

private:
    // Pass the original slots by reference so the remark visitor can write back forwarded object addresses.
    template <typename Visitor>
    static void TraverseGlobalRoots(const Visitor& visitorFunc)
    {
        for (auto globalField : kotlin::mm::GlobalData::Instance().globalsRegistry().LockForIter()) {
            visitorFunc(*globalField);
        }
        for (auto& specialRef : kotlin::mm::GlobalData::Instance().externalRCRefRegistry().roots()) {
            visitorFunc(specialRef);
        }
    }
};

} // namespace common

namespace kotlin {

// Walks a single thread's Kotlin frames using v3 fp-unwind (`GetStackFrame`) plus
// the LLVM stackmaps to enumerate base object references and derived pointers at
// every Kotlin call site live on that thread's stack. Replaces the prior
// conservative shadow-stack scan (which has been broken since LLVM 19.1.4 stopped
// emitting shadow-stack pushes).
class StackMapHelper {
public:
    using RootVisitor = void (*)(void* closure, ObjHeader**);
    using DerivedPtrVisitor = void (*)(void* closure, uintptr_t*, ObjHeader*, ptrdiff_t);
    explicit StackMapHelper(mm::ThreadData& thread) : currentThread(thread) {}

    void traverseBaseRoots(const common::RefFieldVisitor* visitor);
    void TraverseBaseAndDerived(RootVisitor v1, DerivedPtrVisitor v2, void* colsure);

private:
    bool SkipHandleDerivedPointer() { return visitDerived == nullptr; }
    void collectRoots(ObjHeader** address);
    void handleDerivedPointer(uintptr_t* address, ObjHeader* base, ptrdiff_t offset);
    std::pair<void*, void*> GetStackMapInfo();

    void resolveBase2DerivedOffset(const std::pair<const int32_t, std::vector<int32_t>>& pair);
    void CollectStackMapBaseRoot();
    // thread data must be published
    void TryCollectRootSet();

    mm::ThreadData& currentThread;
    void* visitorClosure;
    RootVisitor visitRoot;
    DerivedPtrVisitor visitDerived;
    void* currentFP;
    void* currentPC;
};
} // namespace kotlin

#endif // ENABLE_STACKMAP

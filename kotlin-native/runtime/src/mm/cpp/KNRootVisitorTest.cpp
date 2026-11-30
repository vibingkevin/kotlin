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

#if defined(ENABLE_CRT) && defined(ENABLE_STACKMAP)
#include <iterator>

#include "ExternalRCRef.hpp"
#include "GlobalsRegistry.hpp"
#include "TestSupport.hpp"
#include "Types.h"
#include "crt/cpp/KNRootVisitor.hpp"
#include "gtest/gtest.h"

namespace {

class KNRootVisitorTest : public testing::Test {
protected:
    void SetUp() override {
        // MmTest uses the native allocator. Supply just the address interval used by
        // the CRT visitor's IsHeapAddress filter; no CMC allocation or collection runs here.
        ASSERT_EQ(common::Heap::heapStartAddr_, 0u);
        ASSERT_EQ(common::Heap::heapCurrentEnd_, 0u);
        common::Heap::OnHeapCreated(reinterpret_cast<common::HeapAddress>(objects_));
        common::Heap::OnHeapExtended(reinterpret_cast<common::HeapAddress>(std::end(objects_)));
        installedRange_ = true;

        kotlin::mm::GlobalsRegistry::Instance().RegisterStorageForGlobal(
            memory_.memoryState()->GetThreadData(), &globalSlot_);
        strongRef_.reset(&objects_[0]);
    }

    void TearDown() override {
        if (!installedRange_) return;
        memory_.memoryState()->GetThreadData()->Publish();
        {
            auto globals = kotlin::mm::GlobalsRegistry::Instance().LockForIter();
            for (auto it = globals.begin(); it != globals.end(); ++it) {
                if (*it == &globalSlot_) {
                    it.EraseAndAdvance();
                    break;
                }
            }
        }
        strongRef_.reset();
        auto& registry = kotlin::mm::ExternalRCRefRegistry::instance();
        // Iterating roots() unlinks the disposed node so lockForIter() can erase it from the registry.
        for ([[maybe_unused]] auto* root : registry.roots()) {}
        for ([[maybe_unused]] auto slot : registry.lockForIter()) {}
        common::Heap::OnHeapCreated(0);
    }

    kotlin::ScopedMemoryInit memory_;
    ObjHeader objects_[2]{{const_cast<TypeInfo*>(theAnyTypeInfo)}, {const_cast<TypeInfo*>(theAnyTypeInfo)}};
    ObjHeader* globalSlot_ = &objects_[0];
    kotlin::mm::OwningExternalRCRef strongRef_;
    common::KNRootsVisitor roots_;

private:
    bool installedRange_ = false;
};

TEST_F(KNRootVisitorTest, GlobalRootsPublishAndVisitWritableKotlinSlots) {
    // The fixture registers one global slot and one strong ExternalRCRef.
    constexpr int kExpectedRootVisits = 2;
    int visits = 0;
    roots_.VisitGlobalRoots([&](common::RefField<>& slot) {
        ASSERT_EQ(slot.GetFieldValue(), reinterpret_cast<common::MAddress>(&objects_[0]));
        ++visits;
        slot.SetFieldValue(reinterpret_cast<common::MAddress>(&objects_[1]));
    });

    EXPECT_EQ(visits, kExpectedRootVisits);
    EXPECT_EQ(globalSlot_, &objects_[1]);
    EXPECT_EQ(strongRef_.ref(), &objects_[1]);
}

TEST_F(KNRootVisitorTest, ConcurrentAndPreforwardDoNotVisitKotlinSlots) {
    memory_.memoryState()->GetThreadData()->Publish();
    roots_.VisitConcurrentRoots([](common::RefField<>&) { ADD_FAILURE() << "Concurrent visit of a Kotlin root"; });
    roots_.VisitGlobalPreforwardRoots([](common::RefField<>&) {
        ADD_FAILURE() << "Preforward visit of a Kotlin root";
    });
}

} // namespace

#endif

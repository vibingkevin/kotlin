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

#include "HeapInterface.hpp"
#include "FinalizerHooks.hpp"
#include "Runtime.h"
#include "Utils.hpp"
#include "ThreadRegistry.hpp"
#include "CRTFastpathUtils.hpp"
#include "ExternalRCRefRegistry.hpp"
#include <atomic>

namespace common {

class KNFinalizationInterface : public common::BaseFinalizationInterface, private kotlin::Pinned {
public:
    void attachCurrentThread() override
    {
        CallToFFixedX28 guard{};
        RuntimeAssert(!finalizerThreadIsRunning_, "Finalizer thread is already running");
        // K/N GCs detect that finalizer thread is running by whether the thread is joinable,
        // which happens-before its corresponding runtime is inited, therefore the flag is set first and never dropped.
        finalizerThreadIsRunning_ = true; // atomic store is seq_cst with atomic increment of aliveRuntimesCount in init
        Kotlin_initRuntimeIfNeeded(); // must be below the atomic store to match the checks order during termination
        threadData_ = kotlin::mm::ThreadRegistry::Instance().CurrentThreadData();
    }
    void invokeFinalizer(BaseObject* obj) const override
    {
        // This function is invoked from CRT code after switching to kRunnable state.
        // However, since CRT is currently compiled without -ffixed-x28, we need to forcibly restore
        // its value here, taking care not to overwrite any value which might reside in x28 in CRT code.
        CallToFFixedX28 guard{};
        RestoreThreadLocalDataReg(threadData_);
        kotlin::RunFinalizers(reinterpret_cast<ObjHeader*>(obj));
    }

    void onHeapGarbageReclamation() const override
    {
        // Intentionally does not touch ExternalRCRefRegistry. Removing disposed refs here (on the
        // finalizer thread) raced with the GC thread's lock-free roots traversal and freed nodes
        // that nextRoot() was still reading (heap-use-after-free). The cleanup now runs on the GC
        // thread, see KNRootsVisitor::VisitGlobalPreforwardRoots.
    }

    static KNFinalizationInterface& Instance()
    {
        static KNFinalizationInterface instance;
        return instance;
    }

    static bool FinalizerThreadIsRunning() { return Instance().finalizerThreadIsRunning_.load(); }

private:
    std::atomic<bool> finalizerThreadIsRunning_ = false;
    kotlin::mm::ThreadData* threadData_ = nullptr;
};

}; // namespace common

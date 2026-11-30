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

#include "CRTRuntime.hpp"
#include "DfxHeapBridge.h"

#include "KAssert.h"
#include "Memory.h"
#include "Runtime.h"
#include "KNRootVisitor.hpp"
#include "KNBaseObject.hpp"
#include "KNFinalizer.hpp"
#include "HeapInterface.hpp"
#include <map>

#ifndef _WIN32
#include <dlfcn.h>
#ifdef __APPLE__
#include <mach-o/getsect.h>
#endif
#endif

namespace kotlin {

// TODO: remove after stack map ready
#if defined(__linux__) or defined(__unix__)
extern "C" char end;
#endif

void InitAddressScope()
{
#ifndef _WIN32
    Dl_info info;
    int succ = ::dladdr(reinterpret_cast<void*>(&InitAddressScope), &info);
    LOGF_CHECK(succ) << "dladdr fail";
    g_kexeAddrStart = reinterpret_cast<uintptr_t>(info.dli_fbase);

#ifdef __APPLE__
    size_t size = 0;
    auto start = reinterpret_cast<uintptr_t>(::getsegmentdata((mach_header_64*)info.dli_fbase, SEG_DATA, &size));
    g_kexeAddrEnd = start + size;
#else
    g_kexeAddrEnd = reinterpret_cast<uintptr_t>(&end);
#endif

#else
#warning "not implement to find section address on Windows"
    g_kexeAddrStart = 0;
    g_kexeAddrEnd = 0;
#endif
}

bool InitCRTRuntime()
{
    static bool initialized = false;
    if (initialized) {
        __builtin_unreachable();
    }
    initialized = true;

    InitAddressScope();
    common::RuntimeParam param = common::DefaultRuntimeParam();
    // param.gcParam.enableGC = false;
    // param.gcParam.enableStwGC = true;
    // heapSize unit is KB (heuristic_gc_policy.cpp multiplies by KB), so 8*MB = 8GB actual.
    // Bumped from 4GB to 8GB: with the CMC semi-space split, only half the reservation
    // is available to the mutator. The previous 4GB → 2GB cap was tripping ForceThrowOOM
    // during COPY phase on burst-allocating benchmarks (3d_raytrace, TestAllocIntArrays).
    param.heapParam.heapSize = 8ULL * common::MB;
    // KMP lacks foreground/background awareness, so ChangeGCParams() is never called.
    // Set multiplier to foreground value (3.0) at init time.
    param.gcParam.multiplier = 3.0;
    // param.gcParam.gcInterval = 100000;
    // param.gcParam.garbageThreshold = 0.1;
    // param.gcParam.gcThreads = 1;
    // param.gcParam.gcThreshold = 1;
    common::BaseRuntime::GetInstance()->InitFromDynamic(param);
    common::BaseObject::RegisterKotlin(&common::KNBaseObjectOperator::Instance());
#ifdef ENABLE_STACKMAP
    // KNRootsVisitor is only declared when stackmap=on (see KNRootVisitor.hpp guard).
    // stackmap=off implies CRT/CMC unused; skip registering the Kotlin root visitor.
    common::BaseRoots::Register<common::LanguageType::KOTLIN>(&common::KNRootsVisitor::Instance());
#endif
    common::RegisterFinalizationInterface(&common::KNFinalizationInterface::Instance());
    InstallDfxHeapSnapshotBridge();
    return true;
}

void StopCRTGCWork()
{
    common::Heap::GetHeap().StopGCWork();
}

void BlockCRTGCBeforeExit()
{
    // std::exit() runs static destructors, which free common-rt objects that a running CMC cycle
    // still uses (the Taskpool its helper tasks are posted to, the language registry mutexes, ...).
    // Wait for an in-flight cycle to finish and claim GC ownership for good, so no new cycle starts
    // while they are destroyed. The GC threads are parked rather than joined: this also works when
    // exitProcess() runs on the CRT finalizer thread (cleaner actions), and does not wait for a
    // cleaner that is still running there.
    common::BaseRuntime::EnterGCCriticalSection();
    // A cycle signals its end (MarkGCFinish) before it has unwound: RunGarbageCollection() still
    // releases the language registry read lock afterwards. Its STW lock is released last, so taking
    // it as well waits until the GC thread has left the cycle. Both locks stay held until the process
    // ends; they live in the heap-allocated runtime, which static destructors do not free.
    common::MutatorManager::Instance().LockStopTheWorld();
}

void DestroyCRTRuntime()
{
    common::BaseRuntime::GetInstance()->FiniFromDynamic();
    common::BaseRuntime::DestroyInstance();
}

} // namespace kotlin

// Declared weak in Memory.h: this module is not linked into CMS binaries.
void CRT_Pin(const void* obj)
{
    if (common::IsHeapAddress(obj)) {
        common::BaseObjectPinned(reinterpret_cast<common::BaseObject*>(const_cast<void*>(obj)));
    }
}

void CRT_UnPin(const void* obj)
{
    if (common::IsHeapAddress(obj)) {
        common::BaseObjectUnPinned(reinterpret_cast<common::BaseObject*>(const_cast<void*>(obj)));
    }
}

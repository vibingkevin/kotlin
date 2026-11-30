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

#pragma once

#include <cstddef>
#include <cstdint>
#include <string>
#include <vector>

#include "Memory.h"

struct TypeInfo;

namespace kotlin::mm {

/** Result status for one target (mirrors Host leak-path + design fallback). */
enum class RetainingPathStatus : int32_t {
    kOk = 1,
    kLockBusy = 0,
    kNoPath = 2,
    kTruncated = 3,
    kFallback = 4,
    kFailed = -1,
};

enum class RetainingEdgeKind : uint8_t {
    kGcRoot = 0,
    kInstanceField = 1,
    kArrayElement = 2,
    kStableRef = 3,
    kExtraObject = 4,
    kUnknown = 5,
};

/** Algorithm selection (config-switchable). */
enum class RetainingPathMode : int32_t {
    /** Forward BFS from Global + ThreadRegistry roots (no ExtraObject seed). Lighter. */
    kRootsBfs = 0,
    /**
     * Design two-pass: field reverse + canReach + top-down from Global/Thread;
     * then ExtraObject->base only for targets still without a path.
     */
    kFullHeapTwoPass = 1,
};

struct RetainingPathNode {
    ObjHeader* object = nullptr;
    /** Immortal RTTI captured under STW; resolve [className] only after ResumeThreads. */
    const TypeInfo* typeInfo = nullptr;
    std::string className;
    RetainingEdgeKind edgeKind = RetainingEdgeKind::kUnknown;
    std::string edgeName;
};

struct RetainingPathForTarget {
    RetainingPathStatus status = RetainingPathStatus::kFailed;
    std::vector<RetainingPathNode> nodes;
    // Degradation content (SR007 port): when no full path is available, still name one direct
    // holder plus how many holders the bounded scan saw, so the panel never shows an empty
    // answer. [referrerCount] is a lower bound unless [referrerScanComplete].
    ObjHeader* firstReferrer = nullptr;
    int32_t referrerCount = 0;
    bool referrerScanComplete = false;
    // Diagnostics: which limit stopped the walk.
    bool timeBudgetHit = false;
};

/**
 * STW + tryGcLock: find Root->target retaining paths.
 *
 * @param mode [RetainingPathMode] algorithm
 * @param maxHops max nodes kept on a path
 * @param maxVisited visit/edge budget; exceed -> kFallback
 * @param timeBudgetUs wall-clock budget for the walk (SR007 port). 0 disables it. Exceeding it
 *        makes the unfinished targets [RetainingPathStatus::kFallback] as well, so the freeze
 *        stays bounded even when the heap is large; the caller keeps its own hop/visit limits.
 */
RetainingPathStatus FindRetainingPaths(
    const std::vector<ObjHeader*>& targets,
    RetainingPathMode mode,
    int maxHops,
    size_t maxVisited,
    int64_t timeBudgetUs,
    std::vector<RetainingPathForTarget>& out);

const char* RetainingEdgeKindName(RetainingEdgeKind kind) noexcept;
const char* RetainingPathStatusName(RetainingPathStatus status) noexcept;
const char* RetainingPathModeName(RetainingPathMode mode) noexcept;

} // namespace kotlin::mm

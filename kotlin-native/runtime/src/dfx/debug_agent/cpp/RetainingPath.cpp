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

#include "RetainingPath.hpp"

#include <algorithm>
#include <cstdio>
#include <chrono>
#include <queue>
#include <unordered_map>
#include <unordered_set>
#include <vector>

#include "Allocator.hpp"
#include "CallsChecker.hpp"
#include "ExtraObjectData.hpp"
#include "GC.hpp"
#include "GlobalData.hpp"
#include "KString.h"
#include "Memory.h"
#include "Natives.h"
#include "ReferenceOps.hpp"
#include "RootSet.hpp"
#include "ThreadData.hpp"
#include "ThreadRegistry.hpp"
#include "ThreadSuspension.hpp"
#include "TypeInfo.h"

namespace kotlin::mm {
namespace {

// Bounds of the metadata walkers (reject corrupt / meta headers before field walks).
constexpr int kMaxTypeFields = 4096;
// A verified path needs at least one object and one edge.
constexpr size_t kMinPathNodes = 2;
// Reserve caps: never pre-allocate maxVisited entries up front.
constexpr size_t kReserveEntriesCap = static_cast<size_t>(1) << 16;
// canReach reserve cap (2^15 entries): bounds the initial map allocation.
constexpr size_t kCanReachReserveCap = static_cast<size_t>(1) << 15;
constexpr size_t kReserveSlack = 64;
// Result array layout: [status, referrerCount, firstReferrerHex, then 4 fields per node].
constexpr KInt kPathHeaderSlots = 3;
constexpr KInt kPathNodeSlots = 4;
constexpr KInt kPathStatusSlot = 0;
constexpr KInt kPathReferrerCountSlot = 1;
constexpr KInt kPathFirstReferrerSlot = 2;
constexpr KInt kPathNodeObjectSlot = 0;
constexpr KInt kPathNodeClassSlot = 1;
constexpr KInt kPathNodeKindSlot = 2;
constexpr KInt kPathNodeEdgeSlot = 3;

/**
 * Edge recorded under STW - no std::string (malloc under STW while other threads may be
 * mid-native is a SEGV source). Names are formatted after ResumeThreads.
 */
struct ParentEdge {
    ObjHeader* parent = nullptr;
    RetainingEdgeKind kind = RetainingEdgeKind::kUnknown;
    uint32_t edgeIndex = 0;
    int32_t fieldOffset = -1; // instance-field byte offset; -1 for array / roots
    const char* staticLabel = nullptr; // GC roots / ExtraObject only
};

/** Immortal TypeInfo + sane layout; rejects meta/corrupt headers before field walk. */
bool IsWalkableObject(ObjHeader* obj) noexcept {
    if (isNullOrMarker(obj)) {
        return false;
    }
    if ((reinterpret_cast<uintptr_t>(obj) & (alignof(void*) - 1)) != 0) {
        return false;
    }
    const TypeInfo* type = obj->type_info();
    if (type == nullptr || type->typeInfo_ != type) {
        return false;
    }
    if (type == theArrayTypeInfo) {
        // Huge/corrupt count_ walks off the object -> SEGV_ACCERR (seen in tryFindRetainingPaths).
        constexpr uint32_t kMaxArrayElems = 1u << 20;
        return obj->array()->count_ <= kMaxArrayElems;
    }
    const int offsets = type->objOffsetsCount_;
    if (offsets < 0 || offsets > kMaxTypeFields) {
        return false;
    }
    if (offsets > 0 && type->objOffsets_ == nullptr) {
        return false;
    }
    if (type->instanceSize_ < static_cast<int32_t>(sizeof(TypeInfo*))) {
        return false;
    }
    return true;
}

/**
 * Look up field display name from ExtendedTypeInfo (const char* RTTI - safe anytime).
 * Falls back to ref#%u / [%u].
 */
std::string EdgeNameFromParent(const ParentEdge& pe) {
    if (pe.staticLabel != nullptr) {
        return pe.staticLabel;
    }
    if (pe.kind == RetainingEdgeKind::kArrayElement) {
        char buf[24];
        std::snprintf(buf, sizeof(buf), "[%u]", pe.edgeIndex);
        return buf;
    }
    if (pe.kind == RetainingEdgeKind::kInstanceField && pe.parent != nullptr && pe.fieldOffset >= 0) {
        const TypeInfo* pt = pe.parent->type_info();
        if (pt != nullptr && pt->typeInfo_ == pt) {
            const ExtendedTypeInfo* ext = pt->extendedInfo_;
            if (ext != nullptr && ext->fieldsCount_ > 0 && ext->fieldsCount_ <= kMaxTypeFields
                && ext->fieldOffsets_ != nullptr && ext->fieldNames_ != nullptr
                && ext->fieldTypes_ != nullptr) {
                for (int32_t i = 0; i < ext->fieldsCount_; ++i) {
                    if (ext->fieldOffsets_[i] != pe.fieldOffset) {
                        continue;
                    }
                    if (ext->fieldTypes_[i] != static_cast<uint8_t>(RT_OBJECT)) {
                        continue;
                    }
                    if (ext->fieldNames_[i] != nullptr && ext->fieldNames_[i][0] != '\0') {
                        return ext->fieldNames_[i];
                    }
                }
            }
        }
    }
    char buf[24];
    std::snprintf(buf, sizeof(buf), "ref#%u", pe.edgeIndex);
    return buf;
}

/**
 * Same load path as MemoryDump (RefFieldAccessor::direct), with layout caps MemoryDump lacks.
 * process(child, kind, edgeIndex, fieldOffset) - no heap strings in the hot BFS path.
 */
template <typename F>
void ForEachOutgoing(ObjHeader* obj, F&& process) {
    if (!IsWalkableObject(obj)) {
        return;
    }
    const TypeInfo* type = obj->type_info();

    if (type == theArrayTypeInfo) {
        ArrayHeader* array = obj->array();
        const uint32_t count = array->count_;
        for (uint32_t index = 0; index < count; ++index) {
            ObjHeader* ref = RefFieldAccessor(ArrayAddressOfElementAt(array, index), obj).direct();
            if (isNullOrMarker(ref)) {
                continue;
            }
            process(ref, RetainingEdgeKind::kArrayElement, index, /*fieldOffset=*/-1);
        }
        return;
    }

    const int offsetCount = type->objOffsetsCount_;
    for (int index = 0; index < offsetCount; ++index) {
        const int32_t offset = type->objOffsets_[index];
        if (offset < static_cast<int32_t>(sizeof(TypeInfo*))) {
            continue;
        }
        if (offset >= type->instanceSize_) {
            continue;
        }
        auto* fieldPtr = reinterpret_cast<ObjHeader**>(reinterpret_cast<uintptr_t>(obj) + offset);
        ObjHeader* ref = RefFieldAccessor(fieldPtr, obj).direct();
        if (isNullOrMarker(ref)) {
            continue;
        }
        process(ref, RetainingEdgeKind::kInstanceField, static_cast<uint32_t>(index), offset);
    }
}

const char* RootLabel(GlobalRootSet::Source source) {
    switch (source) {
        case GlobalRootSet::Source::kGlobal:
            return "GC_ROOT(GLOBAL)";
        case GlobalRootSet::Source::kStableRef:
            return "GC_ROOT(STABLE_REF)";
    }
    return "GC_ROOT(GLOBAL)";
}

const char* RootLabel(ThreadRootSet::Source source) {
    switch (source) {
        case ThreadRootSet::Source::kStack:
            return "GC_ROOT(THREAD_STACK)";
        case ThreadRootSet::Source::kTLS:
            return "GC_ROOT(THREAD_TLS)";
        case ThreadRootSet::Source::kHandle:
            return "GC_ROOT(THREAD_HANDLE)";
    }
    return "GC_ROOT(THREAD)";
}

void EnqueueRoot(
        ObjHeader* obj,
        RetainingEdgeKind kind,
        const char* label,
        std::queue<ObjHeader*>& queue,
        std::unordered_map<ObjHeader*, ParentEdge>& parent) {
    if (!IsWalkableObject(obj)) {
        return;
    }
    if (parent.find(obj) != parent.end()) {
        return;
    }
    parent.emplace(obj, ParentEdge{nullptr, kind, 0, -1, label});
    queue.push(obj);
}

void EnqueueExtraObjectBases(
        std::queue<ObjHeader*>& queue,
        std::unordered_map<ObjHeader*, ParentEdge>& parent) {
    // Same seed as MemoryDump DumpTransitively(ExtraObject).
    // GetBaseObject may dangle after free - only enqueue walkable bases.
    GlobalData::Instance().allocator().TraverseAllocatedExtraObjects([&](ExtraObjectData* extra) {
        if (extra == nullptr) {
            return;
        }
        ObjHeader* base = extra->GetBaseObject();
        if (!IsWalkableObject(base)) {
            return;
        }
        EnqueueRoot(base, RetainingEdgeKind::kExtraObject, "EXTRA_OBJECT(base)", queue, parent);
    });
}

void SeedGcRoots(
        std::queue<ObjHeader*>& queue,
        std::unordered_map<ObjHeader*, ParentEdge>& parent,
        bool includeThreadRoots,
        bool includeExtraObjectRoots) {
    // Match MemoryDump::Dump() root phases (globals -> threads -> extras).
    for (auto value : GlobalRootSet()) {
        EnqueueRoot(value.object, RetainingEdgeKind::kGcRoot, RootLabel(value.source), queue, parent);
    }
    if (includeThreadRoots) {
        for (auto& thread : GlobalData::Instance().threadRegistry().LockForIter()) {
            for (auto value : ThreadRootSet(thread)) {
                EnqueueRoot(value.object, RetainingEdgeKind::kGcRoot, RootLabel(value.source), queue, parent);
            }
        }
    }
    if (includeExtraObjectRoots) {
        EnqueueExtraObjectBases(queue, parent);
    }
}

RetainingPathForTarget RebuildPath(
        ObjHeader* target,
        const std::unordered_map<ObjHeader*, ParentEdge>& parent,
        bool hitBudget,
        int maxHops) {
    RetainingPathForTarget result;
    auto it = parent.find(target);
    if (it == parent.end()) {
        result.status = hitBudget ? RetainingPathStatus::kFallback : RetainingPathStatus::kNoPath;
        return result;
    }
    std::vector<RetainingPathNode> rev;
    ObjHeader* cur = target;
    while (true) {
        auto pit = parent.find(cur);
        if (pit == parent.end()) {
            break;
        }
        RetainingPathNode node;
        node.object = cur;
        // Capture immortal TypeInfo under STW; do NOT call fqName() here (Kotlin string decode SEGV).
        if (!isNullOrMarker(cur)) {
            const TypeInfo* type = cur->type_info();
            if (type != nullptr && type->typeInfo_ == type) {
                node.typeInfo = type;
            }
        }
        node.edgeKind = pit->second.kind;
        // ExtendedTypeInfo.fieldNames_ are immortal C strings - OK under STW (unlike fqName).
        node.edgeName = EdgeNameFromParent(pit->second);
        rev.push_back(std::move(node));
        if (pit->second.parent == nullptr) {
            break;
        }
        cur = pit->second.parent;
    }
    std::reverse(rev.begin(), rev.end());
    const bool truncated = maxHops > 0 && static_cast<int>(rev.size()) > maxHops;
    if (truncated) {
        rev.resize(static_cast<size_t>(maxHops));
        result.status = RetainingPathStatus::kTruncated;
    } else {
        result.status = RetainingPathStatus::kOk;
    }
    result.nodes = std::move(rev);
    return result;
}

/** After ResumeThreads: resolve readable class names (fqName is safe outside STW). */
void ResolveClassNamesAfterStw(std::vector<RetainingPathForTarget>& out) noexcept {
    for (auto& path : out) {
        for (auto& node : path.nodes) {
            if (node.typeInfo != nullptr && node.typeInfo->typeInfo_ == node.typeInfo) {
                // Immortal RTTI; package/relative name Strings OK after ResumeThreads.
                node.className = node.typeInfo->fqName();
                if (node.className.empty()) {
                    char buf[40];
                    std::snprintf(buf, sizeof(buf), "TypeInfo@%p", static_cast<const void*>(node.typeInfo));
                    node.className = buf;
                }
            } else if (node.className.empty() && node.object != nullptr) {
                char buf[32];
                std::snprintf(
                        buf, sizeof(buf), "0x%llx",
                        static_cast<unsigned long long>(reinterpret_cast<uintptr_t>(node.object)));
                node.className = buf;
            }
        }
    }
}

void InitOutNoPath(const std::vector<ObjHeader*>& targets, std::vector<RetainingPathForTarget>& out) {
    out.assign(targets.size(), RetainingPathForTarget{});
    for (size_t i = 0; i < targets.size(); ++i) {
        out[i].status = RetainingPathStatus::kNoPath;
    }
}

bool NeedsExtraOnlyFallback(const RetainingPathForTarget& path) {
    if (path.status == RetainingPathStatus::kOk || path.status == RetainingPathStatus::kTruncated) {
        return false;
    }
    // NO_PATH or FALLBACK with no nodes - field/thread graph missed the target.
    return path.nodes.empty();
}

/**
 * FULL-only second chance: if field BFS missed a target, accept ExtraObject->base as a
 * 1-hop path. Never run this before field paths (would hide Store/list chains).
 * ROOTS_BFS intentionally skips this - Host kdump remains its Extra fallback.
 */
void TryFillExtraOnlyPaths(
        const std::vector<ObjHeader*>& targets,
        std::vector<RetainingPathForTarget>& out) {
    std::unordered_set<ObjHeader*> need;
    need.reserve(targets.size());
    for (size_t i = 0; i < targets.size(); ++i) {
        if (!NeedsExtraOnlyFallback(out[i])) {
            continue;
        }
        if (!IsWalkableObject(targets[i])) {
            continue;
        }
        need.insert(targets[i]);
    }
    if (need.empty()) {
        return;
    }

    GlobalData::Instance().allocator().TraverseAllocatedExtraObjects([&](ExtraObjectData* extra) {
        if (extra == nullptr || need.empty()) {
            return;
        }
        ObjHeader* base = extra->GetBaseObject();
        if (!IsWalkableObject(base)) {
            return;
        }
        if (need.find(base) == need.end()) {
            return;
        }

        for (size_t i = 0; i < targets.size(); ++i) {
            if (targets[i] != base) {
                continue;
            }
            if (!NeedsExtraOnlyFallback(out[i])) {
                continue;
            }

            RetainingPathForTarget path;
            RetainingPathNode node;
            node.object = base;
            if (!isNullOrMarker(base)) {
                const TypeInfo* type = base->type_info();
                if (type != nullptr && type->typeInfo_ == type) {
                    node.typeInfo = type;
                }
            }
            node.edgeKind = RetainingEdgeKind::kExtraObject;
            node.edgeName = "EXTRA_OBJECT(base)";
            path.nodes.push_back(std::move(node));
            path.status = RetainingPathStatus::kOk;
            out[i] = std::move(path);
        }
        need.erase(base);
    });
}

/**
 * Mode ROOTS_BFS: forward BFS from GlobalRootSet + ThreadRegistry.
 *
 * ExtraObject->base is NOT seeded: almost every live object with associated data is an
 * Extra base, so BFS would report a 1-node path "EXTRA_OBJECT(base) -> self" and hide the
 * real StableRef/field chain (seen as OK + single hop in Demo). Host kdump still covers extras.
 */
/**
 * SR007 port: wall-clock budget for the walk. The clock is read every 256 calls, so the check
 * costs nothing measurable compared to the traversal itself; 0 disables the budget.
 */
class TimeBudget {
public:
    explicit TimeBudget(int64_t budgetUs) noexcept
        : startedAt_(std::chrono::steady_clock::now()), budgetUs_(budgetUs) {}

    bool exceeded() noexcept {
        if (budgetUs_ <= 0) {
            return false;
        }
        if (((ticks_++) & 0xFF) != 0) {
            return false;
        }
        return std::chrono::duration_cast<std::chrono::microseconds>(
                       std::chrono::steady_clock::now() - startedAt_).count() >= budgetUs_;
    }

private:
    std::chrono::steady_clock::time_point startedAt_;
    int64_t budgetUs_;
    int32_t ticks_ = 0;
};

/** Budget for the "who holds it" scan (SR007 port). */
constexpr int64_t kReferrerScanBudgetUs = 10 * 1000;

/** Re-reads one recorded edge. Returns nullptr for edges without a re-readable slot. */
ObjHeader* ReadEdgeChild(const ParentEdge& edge) noexcept {
    if (edge.parent == nullptr) {
        return nullptr;
    }
    if (edge.kind == RetainingEdgeKind::kInstanceField) {
        if (edge.fieldOffset < 0) {
            return nullptr;
        }
        return *reinterpret_cast<ObjHeader**>(
                reinterpret_cast<uintptr_t>(edge.parent) + static_cast<uintptr_t>(edge.fieldOffset));
    }
    if (edge.kind == RetainingEdgeKind::kArrayElement) {
        if (edge.parent->type_info() != theArrayTypeInfo) {
            return nullptr;
        }
        return *ArrayAddressOfElementAt(edge.parent->array(), static_cast<KInt>(edge.edgeIndex));
    }
    return nullptr; // GC roots / ExtraObject carry no slot of their own
}

/**
 * SR007 port: re-reads every edge of a rebuilt path against the recorded parent edges.
 * Runs before ResumeThreads, so it validates the reconstruction itself (bad offsets / stale
 * map entries) rather than post-resume heap drift; a mismatch degrades to kFailed instead of
 * reporting a path that cannot be walked.
 */
bool VerifyPath(const RetainingPathForTarget& path,
                const std::unordered_map<ObjHeader*, ParentEdge>& parent) noexcept {
    if (path.nodes.size() < kMinPathNodes) {
        return true;
    }
    for (size_t i = 1; i < path.nodes.size(); i++) {
        auto it = parent.find(path.nodes[i].object);
        if (it == parent.end()) {
            return false;
        }
        if (it->second.parent != path.nodes[i - 1].object) {
            return false;
        }
        ObjHeader* child = ReadEdgeChild(it->second);
        if (child != nullptr && child != path.nodes[i].object) {
            return false;
        }
    }
    return true;
}

/**
 * SR007 port: bounded "who holds it" scan over the objects the walk already visited.
 * This is what keeps a degraded answer useful: [referrerCount] plus one holder address are
 * reported even when the path itself could not be produced.
 */
void ScanReferrers(ObjHeader* target,
                   const std::unordered_map<ObjHeader*, ParentEdge>& parent,
                   int64_t budgetUs,
                   RetainingPathForTarget& out) {
    TimeBudget budget(budgetUs);
    for (const auto& entry : parent) {
        if (budget.exceeded()) return; // complete stays false: the count is a lower bound
        ObjHeader* holder = entry.first;
        if (holder == target || !IsWalkableObject(holder)) {
            continue;
        }
        bool found = false;
        ForEachOutgoing(holder, [&](ObjHeader* child, RetainingEdgeKind, uint32_t, int32_t) {
            if (child == target) {
                found = true;
            }
        });
        if (found) {
            if (out.referrerCount == 0) {
                out.firstReferrer = holder;
            }
            out.referrerCount++;
        }
    }
    out.referrerScanComplete = true;
}

/** Self-check the rebuilt paths, then fill degradation content for the rest (SR007 port). */
void PostProcessTargets(const std::vector<ObjHeader*>& targets,
                        const std::unordered_map<ObjHeader*, ParentEdge>& parent,
                        std::vector<RetainingPathForTarget>& out) {
    for (size_t i = 0; i < targets.size() && i < out.size(); ++i) {
        if (out[i].status == RetainingPathStatus::kOk) {
            if (!VerifyPath(out[i], parent)) {
                out[i].status = RetainingPathStatus::kFailed;
                out[i].nodes.clear();
            }
        } else if (!isNullOrMarker(targets[i])) {
            ScanReferrers(targets[i], parent, kReferrerScanBudgetUs, out[i]);
        }
    }
}

void FindPathsRootsBfs(
        const std::vector<ObjHeader*>& targets,
        int maxHops,
        size_t maxVisited,
        int64_t timeBudgetUs,
        std::vector<RetainingPathForTarget>& out) {
    InitOutNoPath(targets, out);
    if (targets.empty()) {
        return;
    }

    std::unordered_set<ObjHeader*> targetSet;
    targetSet.reserve(targets.size());
    for (ObjHeader* t : targets) {
        if (!IsWalkableObject(t)) {
            continue;
        }
        targetSet.insert(t);
    }
    if (targetSet.empty()) {
        return;
    }

    std::queue<ObjHeader*> queue;
    std::unordered_map<ObjHeader*, ParentEdge> parent;
    parent.reserve(std::min(maxVisited, kReserveEntriesCap));
    SeedGcRoots(queue, parent, /*includeThreadRoots=*/true, /*includeExtraObjectRoots=*/false);

    bool hitBudget = false;
    bool hitTime = false;
    TimeBudget timeBudget(timeBudgetUs);
    while (!queue.empty()) {
        bool allFound = true;
        for (ObjHeader* t : targetSet) {
            if (parent.find(t) == parent.end()) {
                allFound = false;
                break;
            }
        }
        if (allFound) {
            break;
        }
        if (parent.size() > maxVisited) {
            hitBudget = true;
            break;
        }
        ObjHeader* cur = queue.front();
        queue.pop();
        if (timeBudget.exceeded()) {
            // Same degradation as the visit budget: unfinished targets become kFallback.
            hitTime = true;
            hitBudget = true;
            break;
        }
        if (!IsWalkableObject(cur)) {
            continue;
        }
        ForEachOutgoing(cur, [&](ObjHeader* child, RetainingEdgeKind kind, uint32_t edgeIndex, int32_t fieldOffset) {
            if (parent.find(child) != parent.end()) {
                return;
            }
            if (parent.size() >= maxVisited) {
                hitBudget = true;
                return;
            }
            parent.emplace(child, ParentEdge{cur, kind, edgeIndex, fieldOffset, nullptr});
            queue.push(child);
        });
        if (hitBudget) {
            break;
        }
    }

    for (size_t i = 0; i < targets.size(); ++i) {
        ObjHeader* t = targets[i];
        if (isNullOrMarker(t) || targetSet.find(t) == targetSet.end()) {
            out[i].status = RetainingPathStatus::kNoPath;
            continue;
        }
        out[i] = RebuildPath(t, parent, hitBudget, maxHops);
        out[i].timeBudgetHit = hitTime;
    }

    PostProcessTargets(targets, parent, out);
}

/**
 * Mode FULL_HEAP_TWO_PASS: two sweeps over the heap - Phase 1 inverts every reference, Phase 2
 * marks what can reach a target; Phases 3/4 then walk forward from the real roots. (The old labels
 * "Pass 1a/1b" only meant "inverse graph" and "reverse BFS", not a nesting level.)
 * 1) TraverseAllocatedObjects -> reverse field/array edges
 * 2) Reverse BFS from targets -> canReach
 * 3) Forward BFS from Global+Thread through canReach
 * 4) Extra-only fill for remaining empty NO_PATH/FALLBACK (does not override OK field chains)
 */
void FindPathsFullHeapTwoPass(
        const std::vector<ObjHeader*>& targets,
        int maxHops,
        size_t maxVisited,
        int64_t timeBudgetUs,
        std::vector<RetainingPathForTarget>& out) {
    InitOutNoPath(targets, out);
    if (targets.empty()) {
        return;
    }

    std::unordered_set<ObjHeader*> targetSet;
    targetSet.reserve(targets.size());
    for (ObjHeader* t : targets) {
        if (IsWalkableObject(t)) {
            targetSet.insert(t);
        }
    }
    if (targetSet.empty()) {
        return;
    }

    // Phase 1: invert the heap - one entry per reference, child -> parents.
    std::unordered_map<ObjHeader*, std::vector<ParentEdge>> reverse;
    reverse.reserve(std::min(maxVisited, kReserveEntriesCap));
    size_t objectsSeen = 0;
    size_t edgesSeen = 0;
    bool hitBudget = false;
    bool hitTime = false;
    TimeBudget timeBudget(timeBudgetUs);

    GlobalData::Instance().allocator().TraverseAllocatedObjects([&](ObjHeader* obj) {
        if (hitBudget || hitTime || isNullOrMarker(obj)) {
            return;
        }
        // The budget has to cover the whole paused window, not just the forward BFS at the end: the
        // reverse graph of a large heap otherwise runs past the requested 300 ms and keeps the mutators
        // stopped.
        if (timeBudget.exceeded()) {
            hitTime = true;
            return;
        }
        ++objectsSeen;
        if (objectsSeen > maxVisited) {
            hitBudget = true;
            return;
        }
        ForEachOutgoing(obj, [&](ObjHeader* child, RetainingEdgeKind kind, uint32_t edgeIndex, int32_t fieldOffset) {
            if (hitBudget || hitTime) {
                return;
            }
            ++edgesSeen;
            if (edgesSeen > maxVisited) {
                hitBudget = true;
                return;
            }
            reverse[child].push_back(ParentEdge{obj, kind, edgeIndex, fieldOffset, nullptr});
        });
    });

    if (hitBudget || hitTime) {
        for (size_t i = 0; i < targets.size(); ++i) {
            if (!isNullOrMarker(targets[i])) {
                out[i].status = RetainingPathStatus::kFallback;
                out[i].timeBudgetHit = hitTime;
            }
        }
        // Timeout means the walk did not finish: the Extra-only shortcut would report OK with a single
        // "EXTRA_OBJECT(base)" hop and hide that the real chain was never searched. Only the visit
        // budget (a deterministic bounded walk) keeps that fallback.
        if (!hitTime) {
            TryFillExtraOnlyPaths(targets, out);
        }
        return;
    }

    // Phase 2: mark the objects that can reach a target (reverse BFS over the inverse graph).
    std::unordered_set<ObjHeader*> canReach;
    canReach.reserve(std::min(maxVisited, kCanReachReserveCap));
    std::queue<ObjHeader*> revQ;
    for (ObjHeader* t : targetSet) {
        if (canReach.insert(t).second) {
            revQ.push(t);
        }
    }
    while (!revQ.empty()) {
        if (canReach.size() > maxVisited) {
            hitBudget = true;
            break;
        }
        if (timeBudget.exceeded()) {
            hitTime = true;
            break;
        }
        ObjHeader* cur = revQ.front();
        revQ.pop();
        auto rit = reverse.find(cur);
        if (rit == reverse.end()) {
            continue;
        }
        for (const ParentEdge& pe : rit->second) {
            if (pe.parent == nullptr) {
                continue;
            }
            if (canReach.insert(pe.parent).second) {
                revQ.push(pe.parent);
            }
        }
    }

    if (hitBudget || hitTime) {
        for (size_t i = 0; i < targets.size(); ++i) {
            if (!isNullOrMarker(targets[i])) {
                out[i].status = RetainingPathStatus::kFallback;
                out[i].timeBudgetHit = hitTime;
            }
        }
        // Timeout means the walk did not finish: the Extra-only shortcut would report OK with a single
        // "EXTRA_OBJECT(base)" hop and hide that the real chain was never searched. Only the visit
        // budget (a deterministic bounded walk) keeps that fallback.
        if (!hitTime) {
            TryFillExtraOnlyPaths(targets, out);
        }
        return;
    }

    // Phase 3: forward BFS from the real roots, restricted to the marked set (extra objects are
    // only the Phase 4 fallback root, never a competing root).
    std::queue<ObjHeader*> queue;
    std::unordered_map<ObjHeader*, ParentEdge> parent;
    parent.reserve(canReach.size() + kReserveSlack);
    SeedGcRoots(queue, parent, /*includeThreadRoots=*/true, /*includeExtraObjectRoots=*/false);

    while (!queue.empty()) {
        bool allFound = true;
        for (ObjHeader* t : targetSet) {
            if (parent.find(t) == parent.end()) {
                allFound = false;
                break;
            }
        }
        if (allFound) {
            break;
        }
        if (parent.size() > maxVisited) {
            hitBudget = true;
            break;
        }
        ObjHeader* cur = queue.front();
        queue.pop();
        if (timeBudget.exceeded()) {
            // Same degradation as the visit budget: unfinished targets become kFallback.
            hitTime = true;
            hitBudget = true;
            break;
        }
        if (!IsWalkableObject(cur)) {
            continue;
        }
        ForEachOutgoing(cur, [&](ObjHeader* child, RetainingEdgeKind kind, uint32_t edgeIndex, int32_t fieldOffset) {
            if (parent.find(child) != parent.end()) {
                return;
            }
            if (canReach.find(child) == canReach.end()) {
                return;
            }
            if (parent.size() >= maxVisited) {
                hitBudget = true;
                return;
            }
            parent.emplace(child, ParentEdge{cur, kind, edgeIndex, fieldOffset, nullptr});
            queue.push(child);
        });
        if (hitBudget) {
            break;
        }
    }

    for (size_t i = 0; i < targets.size(); ++i) {
        ObjHeader* t = targets[i];
        if (isNullOrMarker(t)) {
            out[i].status = RetainingPathStatus::kNoPath;
            continue;
        }
        out[i] = RebuildPath(t, parent, hitBudget, maxHops);
        out[i].timeBudgetHit = hitTime;
    }

    PostProcessTargets(targets, parent, out);

    // Phase 4: extra-object fallback for targets the field graph could not reach. Skipped after a
    // timeout for the same reason as above: an incomplete search must stay FALLBACK.
    if (!hitTime) {
        TryFillExtraOnlyPaths(targets, out);
    }
}

} // namespace

const char* RetainingEdgeKindName(RetainingEdgeKind kind) noexcept {
    switch (kind) {
        case RetainingEdgeKind::kGcRoot:
            return "GC_ROOT";
        case RetainingEdgeKind::kInstanceField:
            return "INSTANCE_FIELD";
        case RetainingEdgeKind::kArrayElement:
            return "ARRAY_ELEMENT";
        case RetainingEdgeKind::kStableRef:
            return "STABLE_REF";
        case RetainingEdgeKind::kExtraObject:
            return "EXTRA_OBJECT";
        case RetainingEdgeKind::kUnknown:
            return "UNKNOWN";
    }
    return "UNKNOWN";
}

const char* RetainingPathStatusName(RetainingPathStatus status) noexcept {
    switch (status) {
        case RetainingPathStatus::kOk:
            return "OK";
        case RetainingPathStatus::kLockBusy:
            return "LOCK_BUSY";
        case RetainingPathStatus::kNoPath:
            return "NO_PATH";
        case RetainingPathStatus::kTruncated:
            return "TRUNCATED";
        case RetainingPathStatus::kFallback:
            return "FALLBACK";
        case RetainingPathStatus::kFailed:
            return "FAILED";
    }
    return "FAILED";
}

const char* RetainingPathModeName(RetainingPathMode mode) noexcept {
    switch (mode) {
        case RetainingPathMode::kRootsBfs:
            return "ROOTS_BFS";
        case RetainingPathMode::kFullHeapTwoPass:
            return "FULL_HEAP_TWO_PASS";
    }
    return "ROOTS_BFS";
}

RetainingPathStatus FindRetainingPaths(
    const std::vector<ObjHeader*>& targets,
    RetainingPathMode mode,
    int maxHops,
    size_t maxVisited,
    int64_t timeBudgetUs,
    std::vector<RetainingPathForTarget>& out) {
#ifdef ENABLE_CRT
    // Same as resolveRefChain: requestThreadsSuspension() asserts not-CRT, so the in-app walk cannot
    // run on CMC/CRT. Report failure; the caller requests a dump and the Host builds the chain.
    out.clear();
    return RetainingPathStatus::kFailed;
#endif
    // Match Debugging.tryDumpMemory / DumpMemoryWithSTW lock + STW order.
    auto lock = GlobalData::Instance().gc().tryGcLock();
    if (!lock) {
        out.clear();
        return RetainingPathStatus::kLockBusy;
    }

    auto* threadData = ThreadRegistry::Instance().CurrentThreadData();
    threadData->suspensionData().requestThreadsSuspension("Retaining path");
    CallsCheckerIgnoreGuard guard;
    WaitForThreadsSuspension();

    // Same as MemoryDump PrepareForMemoryDump - publish thread locals before root walk.
    GlobalData::Instance().threadRegistry().PublishAll();

    // No RuntimeLogInfo under STW: device crash stacks show HiLogPrintArgsInner next to
    // tryFindRetainingPathsRaw with PC=bad (SEGV_ACCERR execute). MemoryDump can log; our
    // Worker+tryGcLock path cannot safely.

    switch (mode) {
        case RetainingPathMode::kFullHeapTwoPass:
            FindPathsFullHeapTwoPass(targets, maxHops, maxVisited, timeBudgetUs, out);
            break;
        case RetainingPathMode::kRootsBfs:
        default:
            FindPathsRootsBfs(targets, maxHops, maxVisited, timeBudgetUs, out);
            break;
    }

    ResumeThreads();
    ResolveClassNamesAfterStw(out);
    return RetainingPathStatus::kOk;
}

} // namespace kotlin::mm

namespace {

using kotlin::mm::RetainingEdgeKindName;
using kotlin::mm::RetainingPathForTarget;
using kotlin::mm::RetainingPathMode;
using kotlin::mm::RetainingPathStatus;
using kotlin::mm::RetainingPathStatusName;

void FillFlatPathStrings(const RetainingPathForTarget& path, ObjHeader** outArraySlot) {
    const size_t nodeCount = path.nodes.size();
    // Layout (SR007 port): [status, referrerCount, firstReferrerHex, then 4 fields per node].
    const KInt length = static_cast<KInt>(kotlin::mm::kPathHeaderSlots + nodeCount * kotlin::mm::kPathNodeSlots);
    ObjHeader* array = AllocArrayInstance(theArrayTypeInfo, length, outArraySlot);
    ArrayHeader* arr = array->array();

    char addrBuf[32];
    ObjHolder statusHolder;
    CreateStringFromCString(RetainingPathStatusName(path.status), statusHolder.slot());
    UpdateHeapRef(ArrayAddressOfElementAt(arr, kotlin::mm::kPathStatusSlot), statusHolder.obj(), array);

    ObjHolder countHolder;
    CreateStringFromCString(std::to_string(path.referrerCount).c_str(), countHolder.slot());
    UpdateHeapRef(ArrayAddressOfElementAt(arr, kotlin::mm::kPathReferrerCountSlot), countHolder.obj(), array);

    std::snprintf(
            addrBuf, sizeof(addrBuf), "0x%llx",
            static_cast<unsigned long long>(reinterpret_cast<uintptr_t>(path.firstReferrer)));
    ObjHolder referrerHolder;
    CreateStringFromCString(addrBuf, referrerHolder.slot());
    UpdateHeapRef(ArrayAddressOfElementAt(arr, kotlin::mm::kPathFirstReferrerSlot), referrerHolder.obj(), array);

    for (size_t i = 0; i < nodeCount; ++i) {
        const auto& node = path.nodes[i];
        const KInt base = static_cast<KInt>(kotlin::mm::kPathHeaderSlots + i * kotlin::mm::kPathNodeSlots);
        std::snprintf(
                addrBuf, sizeof(addrBuf), "0x%llx",
                static_cast<unsigned long long>(reinterpret_cast<uintptr_t>(node.object)));

        ObjHolder a;
        ObjHolder c;
        ObjHolder k;
        ObjHolder n;
        CreateStringFromCString(addrBuf, a.slot());
        CreateStringFromCString(node.className.c_str(), c.slot());
        CreateStringFromCString(RetainingEdgeKindName(node.edgeKind), k.slot());
        CreateStringFromCString(node.edgeName.c_str(), n.slot());
        UpdateHeapRef(ArrayAddressOfElementAt(arr, base + kotlin::mm::kPathNodeObjectSlot), a.obj(), array);
        UpdateHeapRef(ArrayAddressOfElementAt(arr, base + kotlin::mm::kPathNodeClassSlot), c.obj(), array);
        UpdateHeapRef(ArrayAddressOfElementAt(arr, base + kotlin::mm::kPathNodeKindSlot), k.obj(), array);
        UpdateHeapRef(ArrayAddressOfElementAt(arr, base + kotlin::mm::kPathNodeEdgeSlot), n.obj(), array);
    }
}

} // namespace

extern "C" {

/**
 * Batch in-app retaining paths.
 * @param mode 0 = ROOTS_BFS, 1 = FULL_HEAP_TWO_PASS
 * @return null if LOCK_BUSY; else Array of flat path Array<String>
 *
 * First arg is Debugging receiver (same as tryDumpMemory's ObjHeader*) - without it,
 * Kotlin passes thiz/objects/.../mode/result and C reads mode as OBJ_RESULT -> NULL SEGV.
 */
HAS_SAFEPOINT
RUNTIME_EXPORT OBJ_GETTER(
        Kotlin_native_runtime_Debugging_tryFindRetainingPaths,
        ObjHeader* /*thiz*/,
        KRef objectsArray,
        KInt maxHops,
        KInt maxVisited,
        KInt mode,
        KInt timeBudgetMs) {
    if (objectsArray == nullptr || objectsArray->type_info() != theArrayTypeInfo) {
        ObjHolder emptyHolder;
        ObjHeader* empty = AllocArrayInstance(theArrayTypeInfo, 0, emptyHolder.slot());
        RETURN_OBJ(empty);
    }

    ArrayHeader* inArr = objectsArray->array();
    const KInt count = inArr->count_;
    std::vector<ObjHeader*> targets;
    targets.reserve(static_cast<size_t>(count));
    for (KInt i = 0; i < count; ++i) {
        targets.push_back(*ArrayAddressOfElementAt(inArr, i));
    }

    const size_t visitBudget = maxVisited > 0 ? static_cast<size_t>(maxVisited) : static_cast<size_t>(500000);
    const int hops = maxHops > 0 ? maxHops : 64;
    const RetainingPathMode pathMode =
            (mode == static_cast<KInt>(RetainingPathMode::kFullHeapTwoPass)) ? RetainingPathMode::kFullHeapTwoPass
                                                                              : RetainingPathMode::kRootsBfs;
    // SR007 port: wall-clock budget keeps one freeze bounded even on a large heap.
    const int64_t timeBudgetUs = timeBudgetMs > 0 ? static_cast<int64_t>(timeBudgetMs) * 1000 : 0;

    std::vector<RetainingPathForTarget> paths;
    RetainingPathStatus batch = RetainingPathStatus::kFailed;
    try {
        batch = kotlin::mm::FindRetainingPaths(targets, pathMode, hops, visitBudget, timeBudgetUs, paths);
    } catch (...) {
        // The walk builds maps and vectors; out of memory degrades to FAILED instead of terminating
        // this noexcept entry point.
        batch = RetainingPathStatus::kFailed;
    }
    if (batch == RetainingPathStatus::kLockBusy) {
        RETURN_OBJ(nullptr);
    }

    ObjHolder outHolder;
    ObjHeader* outArray = AllocArrayInstance(theArrayTypeInfo, count, outHolder.slot());
    ArrayHeader* outArr = outArray->array();
    for (KInt i = 0; i < count; ++i) {
        ObjHolder pathHolder;
        const RetainingPathForTarget& path =
                (static_cast<size_t>(i) < paths.size()) ? paths[static_cast<size_t>(i)] : RetainingPathForTarget{};
        FillFlatPathStrings(path, pathHolder.slot());
        UpdateHeapRef(ArrayAddressOfElementAt(outArr, i), pathHolder.obj(), outArray);
    }
    RETURN_OBJ(outHolder.obj());
}

} // extern "C"

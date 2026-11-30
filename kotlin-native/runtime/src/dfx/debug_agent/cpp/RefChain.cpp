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

#include "RefChain.hpp"

#include <algorithm>
#include <chrono>
#include <cstdio>
#include <cstring>
#include <string>
#include <vector>

// POSIX file I/O for the footprint probe below (residentSetBytes). These headers
// are pulled in transitively on OHOS but not on Android, where the module is also
// compiled; include them explicitly.
#if __has_include(<fcntl.h>)
#include <fcntl.h>
#endif
#if __has_include(<unistd.h>)
#include <unistd.h>
#endif

#include "Allocator.hpp"
#include "CallsChecker.hpp"
#include "Common.h"
#include "GC.hpp"
#include "GlobalData.hpp"
#include "KString.h"
#include "Logging.hpp"
#include "Memory.h"
#include "Natives.h"
#include "ObjectOps.hpp"
#include "RootSet.hpp"
#include "ThreadData.hpp"
#include "ThreadRegistry.hpp"
#include "ThreadSuspension.hpp"
#include "TypeInfo.h"
#include "Types.h"

namespace kotlin {
namespace mm {

namespace {

using Clock = std::chrono::steady_clock;

// 4 KiB pages: the /proc maps parser reports page counts.
constexpr uint64_t kPageSizeBytes = 4096uLL;
// The /proc maps parser reads decimal page counts.
constexpr uint64_t kDecimalRadix = 10;
// Index growth factor and the hard cap it doubles up to.
constexpr size_t kEntriesGrowthFactor = 2;
constexpr size_t kMaxIndexCapacity = 1u << 21;

int64_t elapsedUsSince(Clock::time_point start) noexcept {
    return static_cast<int64_t>(
            std::chrono::duration_cast<std::chrono::microseconds>(Clock::now() - start).count());
}

const char* statusName(int32_t status) noexcept {
    switch (status) {
        case kRefChainOk: return "OK";
        case kRefChainTruncated: return "TRUNCATED";
        case kRefChainBudgetExceeded: return "BUDGET_EXCEEDED";
        case kRefChainHeapTooLarge: return "HEAP_TOO_LARGE";
        case kRefChainNotReachable: return "NOT_REACHABLE";
        case kRefChainNotSupported: return "NOT_SUPPORTED";
        case kRefChainLockBusy: return "LOCK_BUSY";
        case kRefChainInvalidArgument: return "INVALID_ARGUMENT";
        case kRefChainVerificationFailed: return "VERIFICATION_FAILED";
        default: return "UNKNOWN";
    }
}

// Holding-root kinds as reported to the panel.
enum RootKind : int32_t {
    kRootGlobal = 0,
    kRootThread = 1,
    kRootStableRef = 2,
};

int32_t rootKindOf(GlobalRootSet::Source source) noexcept {
    return source == GlobalRootSet::Source::kStableRef ? kRootStableRef : kRootGlobal;
}

int32_t rootKindOf(ThreadRootSet::Source) noexcept {
    return kRootThread;
}

// Reference slot of one object: fields of a class instance or elements of an object array.
struct HopInfo {
    int32_t kind = 0;          // 0 = object field, 1 = array element
    int32_t fieldIndex = -1;   // index within the owner's reference slots
    int32_t arrayIndex = -1;   // element index for arrays
    int32_t offset = -1;       // byte offset from the owner's start
};

int32_t referenceSlotCount(ObjHeader* object) noexcept {
    const TypeInfo* type = object->type_info();
    if (type == theArrayTypeInfo) {
        return static_cast<int32_t>(object->array()->count_);
    }
    return type->objOffsetsCount_;
}

// Reads one reference slot. Safe because the caller holds the GC lock and all other
// threads are suspended: this mirrors MemoryDump's traversal, which reads slots through
// RefFieldAccessor::direct() and does not run load barriers either.
ObjHeader* referenceSlotAt(ObjHeader* object, int32_t index, HopInfo& info) noexcept {
    const TypeInfo* type = object->type_info();
    if (type == theArrayTypeInfo) {
        ArrayHeader* array = object->array();
        info.kind = 1;
        info.fieldIndex = -1;
        info.arrayIndex = index;
        info.offset = -1;
        return *ArrayAddressOfElementAt(array, index);
    }
    const int32_t offset = type->objOffsets_[index];
    info.kind = 0;
    info.fieldIndex = index;
    info.arrayIndex = -1;
    info.offset = offset;
    return *reinterpret_cast<ObjHeader**>(reinterpret_cast<uintptr_t>(object) + offset);
}

// Best-effort field name from the debug info written by the compiler. Empty when the
// build carries no field names (Release) or when the slot belongs to a super type.
const char* fieldNameAt(const TypeInfo* type, int32_t offset) noexcept {
    const ExtendedTypeInfo* extended = type->extendedInfo_;
    if (extended == nullptr || extended->fieldsCount_ <= 0) {
        return "";
    }
    for (int32_t i = 0; i < extended->fieldsCount_; i++) {
        if (extended->fieldOffsets_[i] == offset) {
            return extended->fieldNames_[i] != nullptr ? extended->fieldNames_[i] : "";
        }
    }
    return "";
}

// Open-addressing set of visited objects. A node-based set would allocate per object,
// which is not acceptable inside a stop-the-world window; one flat buffer is.
class VisitedSet {
public:
    // Not noexcept: slots_.assign() allocates, and std::terminate inside the STW window would take the
    // process down instead of letting resolveRefChain return its degraded status.
    void Reset(size_t maxEntries) {
        size_t capacity = 1024;
        while (capacity < maxEntries * kEntriesGrowthFactor && capacity < kMaxIndexCapacity) {
            capacity <<= 1;
        }
        slots_.assign(capacity, nullptr);
        mask_ = capacity - 1;
        size_ = 0;
        overflowed_ = false;
    }

    // Returns true when the object was not present yet.
    //
    // The probe is bounded by the table size: a full table without a free slot used to spin
    // here forever, which the system watchdog reports as an app freeze. Treating the object as
    // "already visited" instead keeps the walk bounded (some subtrees are then not explored,
    // which is the same degradation the visit budget asks for anyway).
    bool insert(ObjHeader* object) noexcept {
        size_t index = (reinterpret_cast<uintptr_t>(object) >> 3) & mask_;
        for (size_t probe = 0; probe <= mask_; probe++) {
            ObjHeader* slot = slots_[index];
            if (slot == object) {
                return false;
            }
            if (slot == nullptr) {
                slots_[index] = object;
                size_++;
                return true;
            }
            index = (index + 1) & mask_;
        }
        overflowed_ = true;
        return false;
    }

    bool overflowed() const noexcept { return overflowed_; }

    size_t capacity() const noexcept { return mask_ + 1; }

    size_t size() const noexcept { return size_; }

    // Iterates the objects that were actually visited. Used by the referrer scan, which
    // must not allocate a second container while the world is stopped.
    template <typename F>
    void forEach(F f) const {
        for (ObjHeader* slot : slots_) {
            if (slot != nullptr) {
                f(slot);
            }
        }
    }

private:
    std::vector<ObjHeader*> slots_;
    size_t mask_ = 0;
    size_t size_ = 0;
    bool overflowed_ = false;
};

struct Frame {
    ObjHeader* object = nullptr;
    int32_t references = 0;
    int32_t next = 0;
    HopInfo hop;             // edge parent -> object; unused for the first frame
    int32_t slotIndex = -1;  // slot of that edge inside the parent; unused for the first frame
    int32_t rootKind = -1;   // only set for the first frame
};

// One resolved chain, kept as the frames of the successful DFS path.
struct ResolvedPath {
    std::vector<Frame> frames;
    HopInfo targetHop;            // edge frames.back() -> target
    ObjHeader* target = nullptr;
    int32_t targetSlotIndex = -1;
    int32_t rootKind = -1;        // holding-root kind; valid even when the chain is empty
};

// Sample limits for the bounded "who holds the target" scan.
constexpr int32_t kMaxReferrerSample = 8;
constexpr int32_t kMaxReferrerCount = 4096;

// Holding objects found by [scanReferrers]. [complete] is false when the scan stopped at
// a limit, in which case [count] is a lower bound rather than the exact total.
struct ReferrerScan {
    ObjHeader* first = nullptr;
    int32_t count = 0;
    bool complete = true;
    int64_t elapsedUs = 0;
    std::vector<ObjHeader*> sample;
};

struct RenderStats {
    uint64_t visited = 0;
    int64_t setupUs = 0;
    int64_t walkUs = 0;
    int64_t refScanUs = 0;
};

std::string typeNameOf(ObjHeader* object) {
    if (object == nullptr) {
        return "?";
    }
    const TypeInfo* type = object->type_info();
    return type != nullptr ? type->fqName() : std::string("?");
}

void appendAddress(std::string& out, ObjHeader* object) {
    char buffer[32];
    std::snprintf(buffer, sizeof(buffer), "0x%llx",
                  static_cast<unsigned long long>(reinterpret_cast<uintptr_t>(object)));
    out += buffer;
}

// Renders the header line plus one line per hop. Hop lines describe the edge into the
// next object and name the owner type, so the panel can render "Owner.field -> object".
void appendChain(std::string& out, const ResolvedPath& path, int32_t status, int32_t level,
                 const RenderStats& stats, const ReferrerScan& referrers) {
    out.clear();
    out += statusName(status);
    out += '\t';
    out += std::to_string(level);
    out += '\t';
    out += std::to_string(static_cast<int32_t>(path.frames.size()));
    out += '\t';
    out += std::to_string(path.rootKind);
    out += '\t';
    out += std::to_string(stats.visited);
    out += '\t';
    out += std::to_string(stats.setupUs);
    out += '\t';
    out += std::to_string(stats.walkUs);
    out += '\t';
    out += std::to_string(stats.refScanUs);
    out += '\t';
    appendAddress(out, referrers.count > 0 ? referrers.first : nullptr);
    out += '\t';
    out += std::to_string(referrers.count);
    out += '\t';
    out += referrers.complete ? '1' : '0';
    out += '\t';
    for (size_t i = 0; i < referrers.sample.size(); i++) {
        if (i > 0) {
            out += ',';
        }
        appendAddress(out, referrers.sample[i]);
    }
    out += '\n';

    for (size_t i = 1; i < path.frames.size(); i++) {
        const Frame& parent = path.frames[i - 1];
        const Frame& child = path.frames[i];
        out += std::to_string(child.hop.kind);
        out += '\t';
        out += typeNameOf(parent.object);
        out += '\t';
        out += fieldNameAt(parent.object->type_info(), child.hop.offset);
        out += '\t';
        out += std::to_string(child.hop.fieldIndex);
        out += '\t';
        out += std::to_string(child.hop.arrayIndex);
        out += '\t';
        appendAddress(out, child.object);
        out += '\n';
    }
    if (path.target != nullptr && !path.frames.empty()) {
        const Frame& parent = path.frames.back();
        out += std::to_string(path.targetHop.kind);
        out += '\t';
        out += typeNameOf(parent.object);
        out += '\t';
        out += fieldNameAt(parent.object->type_info(), path.targetHop.offset);
        out += '\t';
        out += std::to_string(path.targetHop.fieldIndex);
        out += '\t';
        out += std::to_string(path.targetHop.arrayIndex);
        out += '\t';
        appendAddress(out, path.target);
        out += '\n';
    }
}

// Re-reads every edge of the resolved chain. The report is rendered after the world has
// been resumed, so a collector may have moved or dropped a reference in between; reporting
// a chain that no longer exists would be worse than reporting a degraded result.
bool verifyChain(const ResolvedPath& path) noexcept {
    for (size_t i = 1; i < path.frames.size(); i++) {
        const Frame& parent = path.frames[i - 1];
        const Frame& child = path.frames[i];
        if (child.slotIndex < 0) {
            return false;
        }
        HopInfo info;
        if (referenceSlotAt(parent.object, child.slotIndex, info) != child.object) {
            return false;
        }
    }
    if (path.target != nullptr) {
        if (path.frames.empty() || path.targetSlotIndex < 0) {
            return false;
        }
        HopInfo info;
        if (referenceSlotAt(path.frames.back().object, path.targetSlotIndex, info) != path.target) {
            return false;
        }
    }
    return true;
}

struct SearchResult {
    int32_t status = kRefChainNotReachable;
    int32_t level = 0;
    uint64_t visited = 0;
    bool truncated = false;
    // Both are diagnostics only; they say which backstop stopped the walk.
    bool iterationCapHit = false;
    bool visitedOverflow = false;
    ResolvedPath path;
};

// Depth-first search from the holding roots. Stops as soon as [target] is reached, which
// keeps the cost proportional to the number of objects visited before the hit.
SearchResult search(int32_t level, int32_t maxHops, int32_t maxVisited, int64_t timeBudgetUs,
                    ObjHeader* target, VisitedSet& visited) noexcept {
    SearchResult result;
    result.level = level;

    const Clock::time_point start = Clock::now();
    std::vector<Frame> stack;
    stack.reserve(static_cast<size_t>(maxHops) + 1);

    auto budgetExceeded = [&]() noexcept {
        return static_cast<int32_t>(visited.size()) >= maxVisited
                || elapsedUsSince(start) >= timeBudgetUs;
    };

    // The lambda pushes one root and runs the nested walk; using a lambda keeps the root
    // enumeration (global roots, thread roots) independent from the search itself.
    auto walk = [&](ObjHeader* root, int32_t rootKind) noexcept -> bool {
        if (root == nullptr) {
            return false;
        }
        if (root == target) {
            // The target is itself a holding root: there is no edge to report.
            result.status = kRefChainOk;
            result.path.target = nullptr;
            result.path.rootKind = rootKind;
            return true;
        }
        if (!visited.insert(root)) {
            return false;
        }
        Frame rootFrame;
        rootFrame.object = root;
        rootFrame.references = referenceSlotCount(root);
        rootFrame.rootKind = rootKind;
        stack.clear();
        stack.push_back(rootFrame);

        // Reading the clock on every slot would cost more than the walk itself; checking
        // every 256 slots bounds the overshoot to a few microseconds.
        int32_t sinceBudgetCheck = 0;
        // Backstop for a walk that neither finds the target nor trips a budget: without it the
        // thread would spin until the system watchdog kills the app.
        constexpr int64_t kMaxWalkIterations = 400LL * 1000LL * 1000LL;
        int64_t iterations = 0;
        while (!stack.empty()) {
            if (++iterations > kMaxWalkIterations) {
                result.status = kRefChainBudgetExceeded;
                result.iterationCapHit = true;
                return false;
            }
            if (((sinceBudgetCheck++) & 0xFF) == 0 && budgetExceeded()) {
                result.status = kRefChainBudgetExceeded;
                return false;
            }
            Frame& frame = stack.back();
            if (frame.next >= frame.references) {
                stack.pop_back();
                continue;
            }
            const int32_t slot = frame.next;
            HopInfo info;
            ObjHeader* child = referenceSlotAt(frame.object, slot, info);
            frame.next++;
            if (child == nullptr) {
                continue;
            }
            if (child == target) {
                result.status = kRefChainOk;
                result.path.frames = stack;
                result.path.targetHop = info;
                result.path.target = target;
                result.path.targetSlotIndex = slot;
                result.path.rootKind = stack.front().rootKind;
                result.visited = visited.size();
                return true;
            }
            if (static_cast<int32_t>(stack.size()) >= maxHops) {
                result.truncated = true;
                continue;
            }
            if (!visited.insert(child)) {
                continue;
            }
            Frame childFrame;
            childFrame.object = child;
            childFrame.references = referenceSlotCount(child);
            childFrame.hop = info;
            childFrame.slotIndex = slot;
            stack.push_back(childFrame);
        }
        return false;
    };

    for (auto value : GlobalRootSet()) {
        if (walk(value.object, rootKindOf(value.source))) {
            break;
        }
    }
    if (result.status != kRefChainOk) {
        for (auto& thread : GlobalData::Instance().threadRegistry().LockForIter()) {
            for (auto value : ThreadRootSet(thread)) {
                if (walk(value.object, rootKindOf(value.source))) {
                    break;
                }
            }
            if (result.status == kRefChainOk) {
                break;
            }
        }
    }

    result.visited = visited.size();
    result.visitedOverflow = visited.overflowed();
    if (result.status == kRefChainNotReachable && result.truncated) {
        result.status = kRefChainTruncated;
    }
    return result;
}

// Finds the objects that hold [target] directly. The walk stops at the first hit, so this
// pass answers the remaining question ("how many places hold it") from the objects the
// walk already visited: their slots are re-read instead of walking the heap again, and the
// scan is bounded by its own budget. It also runs when the walk failed, which is what
// turns a budget overflow into a usable one-hop holder instead of an empty result.
ReferrerScan scanReferrers(ObjHeader* target, const VisitedSet& visited, int64_t budgetUs) {
    ReferrerScan scan;
    const Clock::time_point start = Clock::now();
    int64_t objects = 0;
    bool stopped = false;
    visited.forEach([&](ObjHeader* object) {
        if (stopped || object == target) {
            return;
        }
        if (((objects++) & 0x3F) == 0 && elapsedUsSince(start) >= budgetUs) {
            stopped = true;
            return;
        }
        const int32_t references = referenceSlotCount(object);
        for (int32_t i = 0; i < references; i++) {
            HopInfo info;
            if (referenceSlotAt(object, i, info) != target) {
                continue;
            }
            if (scan.count == 0) {
                scan.first = object;
            }
            scan.count++;
            if (static_cast<int32_t>(scan.sample.size()) < kMaxReferrerSample) {
                scan.sample.push_back(object);
            }
            if (scan.count >= kMaxReferrerCount) {
                stopped = true;
                break;
            }
        }
    });
    scan.elapsedUs = elapsedUsSince(start);
    // [complete] only claims that the scan covered the visited set; the visited set itself
    // is exhaustive only when the walk neither hit a hop limit nor a budget limit.
    scan.complete = !stopped;
    return scan;
}

// Resumes the suspended mutators on every exit path, including an allocation failure
// while the world is stopped: leaving the threads suspended would hang the process.
class SuspensionGuard {
public:
    void resume() noexcept {
        if (active_) {
            ResumeThreads();
            active_ = false;
        }
    }

    ~SuspensionGuard() { resume(); }

private:
    bool active_ = true;
};

// Footprint of the most recent call, for the diagnostic log. 0 when unmeasurable.
uint64_t lastMeasuredFootprintBytes = 0;

// This process's footprint in bytes, or 0 when the platform cannot report it.
//
// OHOS runs the CRT allocator, which cannot report a heap total (alloc::allocatedBytes() is
// NOT_SUPPORTED_BY_CRT there), so the resolver gates on what the platform does expose: the
// process PSS from Hidebug. dlsym keeps the runtime loadable on images that predate the
// symbol; a 0 reading simply disables the gate.
uint64_t residentSetBytes() noexcept {
    // /proc/self/statm: size resident shared text lib data dt, in pages.
    const int fd = open("/proc/self/statm", O_RDONLY);
    if (fd < 0) {
        return 0;
    }
    char buffer[128];
    const ssize_t readBytes = read(fd, buffer, sizeof(buffer) - 1);
    close(fd);
    if (readBytes <= 0) {
        return 0;
    }
    buffer[readBytes] = 0;
    // Skip the first field (virtual size) and parse the resident page count.
    const char* cursor = buffer;
    while (*cursor != 0 && *cursor != ' ') {
        cursor++;
    }
    while (*cursor == ' ') {
        cursor++;
    }
    uint64_t pages = 0;
    while (*cursor >= '0' && *cursor <= '9') {
        pages = pages * kDecimalRadix + static_cast<uint64_t>(*cursor - '0');
        cursor++;
    }
    return pages * kPageSizeBytes;
}

uint64_t platformFootprintBytes() noexcept {
    // Resident set size from /proc/self/statm: always available and it is the signal the gate
    // cares about (a heap that has grown past the limit also grows the resident set). The
    // Hidebug PSS probe of the original implementation is not linked here, so this is the only
    // reading; a missing /proc entry simply disables the gate.
    return residentSetBytes();
}

// Gates the whole walk. Two independent signals, because no single one exists everywhere:
// the allocator total (precise, non-CRT builds) and the process footprint (OHOS/CRT).
// Returns kRefChainOk when the resolver may run.
int32_t heapGateStatus(const RefChainBudget& budget) noexcept {
    if (budget.heapSizeLimitBytes > 0) {
#ifndef ENABLE_CRT
        if (static_cast<uint64_t>(alloc::allocatedBytes()) > budget.heapSizeLimitBytes) {
            return kRefChainHeapTooLarge;
        }
#endif
    }
    if (budget.footprintLimitBytes > 0) {
        const uint64_t footprint = platformFootprintBytes();
        lastMeasuredFootprintBytes = footprint;
        if (footprint > 0 && footprint > budget.footprintLimitBytes) {
            return kRefChainHeapTooLarge;
        }
    }
    return kRefChainOk;
}

} // namespace

std::string renderStatusOnly(int32_t status) {
    return statusOnlyRecord(statusName(status));
}

std::string resolveRefChain(ObjHeader* target, const RefChainBudget& budget) {
    if (target == nullptr) {
        return renderStatusOnly(kRefChainInvalidArgument);
    }
#ifdef ENABLE_CRT
    // CMC/CRT builds have no CMS thread suspension: requestThreadsSuspension() calls assertNotCRT()
    // and aborts. Report NOT_SUPPORTED instead, so the caller dumps the heap and the Host resolves
    // the chain from the kdump.
    return renderStatusOnly(kRefChainNotSupported);
#endif
    const int32_t gate = heapGateStatus(budget);
    if (gate != kRefChainOk) {
        return renderStatusOnly(gate);
    }

    // The GC lock plus the suspension request below are the serialization against dumps: this
    // branch has no separate thread-dump exclusive gate.
    auto gcLock = GlobalData::Instance().gc().gcLock();

    auto* threadData = ThreadRegistry::Instance().CurrentThreadData();
    threadData->suspensionData().requestThreadsSuspension("Reference chain");
    CallsCheckerIgnoreGuard callsCheckerGuard;
    WaitForThreadsSuspension();
    // Everything below runs with the mutators stopped; the guard resumes them on every
    // exit path, including an allocation failure.
    SuspensionGuard suspensionGuard;

    VisitedSet visited;

    const Clock::time_point setupStart = Clock::now();
    visited.Reset(static_cast<size_t>(budget.shallowMaxVisited));
    int64_t setupUs = elapsedUsSince(setupStart);

    const Clock::time_point walkStart = Clock::now();
    SearchResult result = search(kRefChainLevelShallow, budget.shallowMaxHops,
                                budget.shallowMaxVisited, budget.shallowTimeBudgetUs,
                                target, visited);
    int64_t walkUs = elapsedUsSince(walkStart);

    // The shallow probe misses when the object is buried deeper than [shallowMaxHops] or
    // behind a wide container; fall back to the full search with the hard budget.
    if (result.status != kRefChainOk) {
        const Clock::time_point fullSetupStart = Clock::now();
        visited.Reset(static_cast<size_t>(budget.maxVisited));
        setupUs += elapsedUsSince(fullSetupStart);

        const Clock::time_point fullWalkStart = Clock::now();
        result = search(kRefChainLevelFull, budget.maxHops, budget.maxVisited,
                        budget.timeBudgetUs, target, visited);
        walkUs += elapsedUsSince(fullWalkStart);
    }

    // Diagnostics are only emitted once the mutators run again: HiLog under STW has been seen
    // to fault on OHOS (see Porting.cpp: console output is suppressed while threads are stopped).
    const bool backstopIterationCap = result.iterationCapHit;
    const bool backstopVisitedOverflow = result.visitedOverflow;
    const uint64_t backstopVisited = result.visited;
    const size_t backstopCapacity = visited.capacity();

    // A quarter of the level budget at most: the referrer scan is an addition to the
    // resolving cost, never a second full search.
    const int64_t levelBudgetUs = result.level == kRefChainLevelShallow
            ? budget.shallowTimeBudgetUs : budget.timeBudgetUs;
    const int64_t refScanBudgetUs = std::min<int64_t>(budget.referrerScanBudgetUs, levelBudgetUs / 4);
    ReferrerScan referrers = scanReferrers(target, visited, refScanBudgetUs);

    suspensionGuard.resume();

    if (backstopIterationCap || backstopVisitedOverflow) {
        RuntimeLogWarning({logging::Tag::kRT},
                          "DFX RefChain backstop status=%s visitedOverflow=%d iterationCap=%d visited=%llu capacitySlots=%llu",
                          statusName(result.status), backstopVisitedOverflow ? 1 : 0,
                          backstopIterationCap ? 1 : 0,
                          static_cast<unsigned long long>(backstopVisited),
                          static_cast<unsigned long long>(backstopCapacity));
    }

    RenderStats stats;
    stats.visited = result.visited;
    stats.setupUs = setupUs;
    stats.walkUs = walkUs;
    stats.refScanUs = referrers.elapsedUs;

    const Clock::time_point renderStart = Clock::now();
    int32_t status = result.status;
    if (status == kRefChainOk && !verifyChain(result.path)) {
        status = kRefChainVerificationFailed;
    }
    std::string out;
    appendChain(out, result.path, status, result.level, stats, referrers);
    const int64_t totalUs = setupUs + walkUs + stats.refScanUs + elapsedUsSince(renderStart);
    RuntimeLogInfo({logging::Tag::kRT},
                   "DFX RefChain status=%s level=%d hops=%zu visited=%llu setupUs=%lld walkUs=%lld refScanUs=%lld referrers=%d complete=%d totalUs=%lld",
                   statusName(status), result.level, result.path.frames.size(),
                   static_cast<unsigned long long>(stats.visited),
                   static_cast<long long>(setupUs), static_cast<long long>(walkUs),
                   static_cast<long long>(stats.refScanUs), referrers.count,
                   referrers.complete ? 1 : 0,
                   static_cast<long long>(totalUs));
    return out;
}

} // namespace mm
} // namespace kotlin

// Kotlin entry point (kotlin.native.runtime.Debugging.resolveRefChainRaw).
// Debug binaries link this module; Release binaries link noop_debugAgent, whose entry point of
// the same name answers NOT_SUPPORTED, so the Kotlin API shape stays the same while the
// resolver code and symbols are stripped from Release.
// Safe to call when no leak is being analysed; every failure mode is reported as a status.
// Every budget argument is optional: a non-positive value keeps the default.
// A @GCUnsafeCall member receives its receiver as the first C argument (compare
// Kotlin_native_runtime_Debugging_dumpThreadStack(KRef, KLong)); the OBJ_GETTER macro then
// appends the return slot last. So the C signature is (thiz, args..., returnSlot).
// The budget arguments are all KInt on purpose: less ABI surface to get wrong, and the two
// size gates travel as mebibytes instead of bytes.
extern "C" OBJ_GETTER(Kotlin_native_runtime_Debugging_resolveRefChainRaw,
                      KConstRef /*thiz*/, KConstRef target, KInt maxHops, KInt shallowMaxHops,
                      KInt timeBudgetMs, KInt maxVisited, KInt heapLimitMb,
                      KInt referrerScanBudgetMs, KInt footprintLimitMb) {
    kotlin::mm::RefChainBudget budget;
    if (maxHops > 0) {
        budget.maxHops = maxHops;
    }
    if (shallowMaxHops > 0) {
        budget.shallowMaxHops = shallowMaxHops;
    }
    if (timeBudgetMs > 0) {
        budget.timeBudgetUs = static_cast<int64_t>(timeBudgetMs) * 1000;
        budget.shallowTimeBudgetUs = std::min<int64_t>(budget.shallowTimeBudgetUs, budget.timeBudgetUs);
    }
    if (maxVisited > 0) {
        budget.maxVisited = maxVisited;
        budget.shallowMaxVisited = std::min(budget.shallowMaxVisited, maxVisited);
    }
    if (heapLimitMb > 0) {
        budget.heapSizeLimitBytes = static_cast<uint64_t>(heapLimitMb) * 1024ull * 1024ull;
    }
    if (referrerScanBudgetMs > 0) {
        budget.referrerScanBudgetUs = static_cast<int64_t>(referrerScanBudgetMs) * 1000;
    }
    if (footprintLimitMb > 0) {
        budget.footprintLimitBytes = static_cast<uint64_t>(footprintLimitMb) * 1024ull * 1024ull;
    }
    std::string text;
    try {
        text = kotlin::mm::resolveRefChain(const_cast<ObjHeader*>(target), budget);
        // Why the walk stopped is only diagnosable if the effective budgets are visible.
        if (text.compare(0, 2, "OK") != 0) {
            RuntimeLogInfo({kotlin::logging::Tag::kRT},
                           "DFX RefChain budgets maxHops=%d shallowMaxHops=%d maxVisited=%d shallowMaxVisited=%d timeBudgetUs=%lld shallowTimeBudgetUs=%lld refScanUs=%lld heapLimit=%llu footprintLimit=%llu footprintMeasured=%llu",
                           budget.maxHops, budget.shallowMaxHops, budget.maxVisited,
                           budget.shallowMaxVisited,
                           static_cast<long long>(budget.timeBudgetUs),
                           static_cast<long long>(budget.shallowTimeBudgetUs),
                           static_cast<long long>(budget.referrerScanBudgetUs),
                           static_cast<unsigned long long>(budget.heapSizeLimitBytes),
                           static_cast<unsigned long long>(budget.footprintLimitBytes),
                           static_cast<unsigned long long>(kotlin::mm::lastMeasuredFootprintBytes));
        }
    } catch (...) {
        // The walk allocates its visited set; a leak diagnosis is exactly the situation
        // where that can fail. Report it instead of taking the process down.
        RuntimeLogWarning({kotlin::logging::Tag::kRT}, "DFX RefChain failed to allocate its working set");
        text = kotlin::mm::renderStatusOnly(kotlin::mm::kRefChainNotSupported);
    }
    RETURN_RESULT_OF(CreateStringFromCString, text.c_str());
}

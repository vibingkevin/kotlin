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

#ifndef RUNTIME_DEBUG_AGENT_REFCHAIN_H
#define RUNTIME_DEBUG_AGENT_REFCHAIN_H

#include <cstdint>
#include <string>

#include "Types.h"

namespace kotlin {
namespace mm {

// Status codes shared with the Kotlin-side parser and the CDP field contract.
// kRefChainNotSupported also covers "the resolver could not run at all", e.g. when the
// working set cannot be allocated on an exhausted heap.
enum RefChainStatus : int32_t {
    kRefChainOk = 0,
    kRefChainTruncated = 1,
    kRefChainBudgetExceeded = 2,
    kRefChainHeapTooLarge = 3,
    kRefChainNotReachable = 4,
    kRefChainNotSupported = 5,
    kRefChainLockBusy = 6,
    kRefChainInvalidArgument = 7,
    kRefChainVerificationFailed = 8,
};

// Search levels: L1 is a cheap shallow probe that covers the common boundary-leak
// shapes; L2 is the full search bounded by the hard time budget.
enum RefChainLevel : int32_t {
    kRefChainLevelShallow = 1,
    kRefChainLevelFull = 2,
};

struct RefChainBudget {
    // L1: shallow probe.
    int32_t shallowMaxHops = 16;
    int32_t shallowMaxVisited = 50 * 1000;
    int64_t shallowTimeBudgetUs = 20 * 1000;
    // L2: full search.
    int32_t maxHops = 64;
    int32_t maxVisited = 500 * 1000;
    int64_t timeBudgetUs = 300 * 1000;
    // Upper bound for the bounded "who holds the target" scan. The effective budget is
    // additionally capped at a quarter of the level budget that produced the result.
    int64_t referrerScanBudgetUs = 20 * 1000;
    // Heap-size gate; 0 disables it. Only enforced where the allocator can report a total,
    // i.e. outside CRT builds: on OHOS the allocator is CRT, so this gate stays inert there
    // and footprintLimitBytes below takes over.
    uint64_t heapSizeLimitBytes = 128uLL * 1024 * 1024;
    // Process-footprint gate, used where the allocator cannot report a total: this process's
    // PSS is read from OHOS Hidebug and compared instead. 0 disables it; it is inert on
    // platforms that do not provide the reading.
    uint64_t footprintLimitBytes = 512uLL * 1024 * 1024;
};

/**
 * Renders a status-only record: the 12 header fields and no hop lines. It lives in the header
 * so that the noop module (linked instead of this one in Release builds) renders exactly the
 * same shape as the real implementation.
 */
inline std::string statusOnlyRecord(const char* statusName) {
    std::string out;
    out += statusName;
    out += "\t0\t0\t-1\t0\t0\t0\t0\t0x0\t0\t1\t\n";
    return out;
}

/**
 * Resolves a "holding root -> target" path and renders it as a compact text record.
 *
 * Format (tab-separated, '\n'-terminated lines; the Kotlin side parses this):
 *   line 0: status, level, hops, rootKind, visited, setupUs, walkUs, refScanUs,
 *           firstReferrerHex, referrerCount, referrerScanComplete, referrersHex
 *
 * This module (debug_agent) is linked only into Debug binaries; Release binaries link
 * noop_debugAgent, whose entry point returns the same shape with status NOT_SUPPORTED.
 *   line i: kind, ownerTypeName, fieldName, fieldIndex, arrayIndex, addressHex
 *
 * - status is a symbolic name ("OK", "BUDGET_EXCEEDED", ...), level is 1 (shallow) or 2
 *   (full), rootKind is 0 global / 1 thread / 2 stable ref (-1 when unknown).
 * - firstReferrerHex is the holding object as a hex address, "0x0" when unknown; it is the
 *   degraded answer when the chain itself could not be produced.
 * - referrerCount counts the holding objects found by the bounded scan. It is an exact
 *   total only when status is NOT_REACHABLE and referrerScanComplete is 1; otherwise it is
 *   a lower bound (the walk stops at the first hit, so the visited set is partial).
 * - referrersHex is a comma-separated sample of at most 8 holding addresses, possibly empty.
 *
 * Returns status-only output when the chain cannot be produced. Allocates its result and
 * the visited set, so it can fail on an exhausted heap; callers report that as a status.
 */
std::string resolveRefChain(ObjHeader* target, const RefChainBudget& budget);

/** Renders a status-only record (no chain). Used for early failures and OOM fallbacks. */
std::string renderStatusOnly(int32_t status);

} // namespace mm
} // namespace kotlin

#endif // RUNTIME_DEBUG_AGENT_REFCHAIN_H

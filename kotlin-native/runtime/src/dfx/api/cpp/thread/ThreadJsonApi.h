/*
 * Copyright (C) 2026 Huawei Device Co., Ltd.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the LICENSE file.
 */

#ifndef DFX_API_CPP_THREAD_THREAD_JSON_API_H
#define DFX_API_CPP_THREAD_THREAD_JSON_API_H

#include <cstdint>
#include <string>

namespace dfx {

// Data source for CDP KMPThread: ThreadDump capture/symbolization, JSON emitted directly.
// dumpAll holds the dump-exclusive lock and calls mm::safePoint() between threads.

/** {"threads":[{"tid":..,"name":..,"domain":"Kotlin"|"Native","osState":..}...]} */
std::string threadListJson();

// How a thread query finished. RESULT carries a result object; the other kinds carry error detail.
enum class StackQueryKind {
    RESULT,
    BUSY,
    NOT_FOUND,
    TIMEOUT,
    FAILED,
};

struct StackQuery {
    StackQueryKind kind = StackQueryKind::FAILED;
    std::string body;
};

/** One thread. NOT_FOUND, BUSY, and TIMEOUT are separate from a captured empty stack. */
StackQuery queryThreadStack(int64_t tid);

/**
 * Up to 100 threads within one 2s budget. A partial walk stays RESULT and records 30005.
 * No captured thread after the budget is TIMEOUT. Exclusive dump contention is BUSY.
 */
StackQuery queryAllStacks();

} // namespace dfx

#endif // DFX_API_CPP_THREAD_THREAD_JSON_API_H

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

#include "Common.h"
#include "KString.h"
#include "Memory.h"
#include "RefChain.hpp"

// Kept in sync with src/dfx/debug_agent/cpp/RefChain.hpp: statusOnlyRecord() renders the
// 12 header fields with no hop lines.
using kotlin::mm::statusOnlyRecord;

// See RefChain.cpp: the receiver comes first, the OBJ_GETTER return slot comes last.
extern "C" OBJ_GETTER(Kotlin_native_runtime_Debugging_resolveRefChainRaw,
                      KConstRef /*thiz*/, KConstRef /*target*/, KInt /*maxHops*/,
                      KInt /*shallowMaxHops*/, KInt /*timeBudgetMs*/, KInt /*maxVisited*/,
                      KInt /*heapLimitMb*/, KInt /*referrerScanBudgetMs*/,
                      KInt /*footprintLimitMb*/) {
    std::string text = statusOnlyRecord("NOT_SUPPORTED");
    RETURN_RESULT_OF(CreateStringFromCString, text.c_str());
}

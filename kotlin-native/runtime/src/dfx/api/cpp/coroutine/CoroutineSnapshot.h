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

#ifndef KOTLIN_NATIVE_DFX_COROUTINE_SNAPSHOT_H
#define KOTLIN_NATIVE_DFX_COROUTINE_SNAPSHOT_H

#include <cstdint>
#include <string>

namespace dfx {

enum class CoroutineQueryStatus { OK, DISABLED, NOT_FOUND };

struct CoroutineQueryResult {
    CoroutineQueryStatus status = CoroutineQueryStatus::OK;
    std::string json;
    uint64_t sessionEpoch = 0;
    uint64_t snapshotId = 0;
};

struct CoroutineCollectionState {
    bool enabled = false;
    uint64_t sessionEpoch = 0;
    uint64_t evicted = 0;
};

} // namespace dfx

#endif // KOTLIN_NATIVE_DFX_COROUTINE_SNAPSHOT_H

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

#ifndef CRT_CPP_DFX_HEAP_BRIDGE_HPP_
#define CRT_CPP_DFX_HEAP_BRIDGE_HPP_

namespace kotlin {

// Subscribes the SR003 heap sampler to the per-cycle GC snapshot published by common-rt CMC.
void InstallDfxHeapSnapshotBridge() noexcept;

} // namespace kotlin

#endif // CRT_CPP_DFX_HEAP_BRIDGE_HPP_

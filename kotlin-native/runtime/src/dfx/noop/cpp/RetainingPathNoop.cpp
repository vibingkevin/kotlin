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
#include "Memory.h"
#include "Types.h"

// Release binaries link noop_debugAgent instead of debug_agent (see KonanConfig.
// runtimeNativeLibraries), so the retaining-path engine is stripped together with the rest of
// the debug agent. The entry point keeps its name and answers null, which the Kotlin side
// reports as TryRetainingPathsResult.LockBusy: no path is produced and no STW is taken.
extern "C" RUNTIME_EXPORT OBJ_GETTER(
        Kotlin_native_runtime_Debugging_tryFindRetainingPaths,
        ObjHeader* /*thiz*/,
        KRef /*objectsArray*/,
        KInt /*maxHops*/,
        KInt /*maxVisited*/,
        KInt /*mode*/,
        KInt /*timeBudgetMs*/) {
    RETURN_OBJ(nullptr);
}

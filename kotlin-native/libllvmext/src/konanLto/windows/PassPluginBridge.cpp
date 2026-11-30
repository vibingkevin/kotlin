// Copyright (C) 2026 Eazytec Co., Ltd. All rights reserved.
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
// http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.

#include "llvm/Passes/PassPlugin.h"

// Keep LLVM and the passes in the linker process image. The DLL only exposes
// the standard pass plugin entry point to LLVM's dynamic loader.
extern "C" __declspec(dllimport) llvm::PassPluginLibraryInfo konanGetThinLtoPassPluginInfo();

extern "C" llvm::PassPluginLibraryInfo llvmGetPassPluginInfo() {
    return konanGetThinLtoPassPluginInfo();
}

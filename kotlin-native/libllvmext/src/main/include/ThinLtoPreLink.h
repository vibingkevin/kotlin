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

#ifndef LIBLLVMEXT_THIN_LTO_PRE_LINK_H
#define LIBLLVMEXT_THIN_LTO_PRE_LINK_H

#include "llvm/ADT/STLFunctionalExtras.h"
#include "llvm/IR/PassManager.h"
#include <memory>
#include <utility>

namespace llvm {
class Module;
class PassBuilder;

namespace kotlin {
void internalizeThinLtoModule(Module &M, bool PreserveExports);
void addThinLtoSafepointAlias(Module &M);
ModulePassManager buildThinLtoReadPreparation(PassBuilder &PB);
std::pair<unsigned, unsigned> specializeThinLtoReads(Module &M);
void markThinLtoPostLink(Module &M, bool Inline, bool Stackmap, unsigned Expansion);
bool splitThinLtoModule(
    std::unique_ptr<Module> M, unsigned Parts, bool PreserveExports,
    function_ref<void(std::unique_ptr<Module>)> HandlePartition);
}
}

#endif

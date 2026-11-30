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

#pragma once

#include "RemoveRedundantSafepoints.h"
#include "llvm/IR/Constants.h"
#include "llvm/IR/GlobalAlias.h"
#include "llvm/IR/Instructions.h"
#include "llvm/IR/Module.h"
#include "llvm/Passes/PassBuilder.h"
#include "llvm/Passes/PassPlugin.h"
#include "llvm/Transforms/Interop/KotlinStubGenerator.h"

using namespace llvm;

inline constexpr StringLiteral NativeSafepointAction = "__konan_thinlto_safePointAction";
inline constexpr StringLiteral NativeSafepointActionFlag = "kotlin.thinlto.direct-safepoint-action";

inline constexpr unsigned LoadUserBatch = 8;

// Expansion introduces this constant load after ThinLTO importing and
// optimization. Use the initializer captured before splitting instead of
// loading the address through an external declaration in every backend.
inline void replaceSafepointActionLoads(Module &M) {
  auto *Address = M.getNamedGlobal("Kotlin_mm_safePointActionAddr");
  if (!Address) {
    return;
  }
  Constant *Action = M.getNamedValue(NativeSafepointAction);
  if (!Action) {
    Action = M.getOrInsertGlobal(NativeSafepointAction, PointerType::get(M.getContext(), 0));
  }
  cast<GlobalValue>(Action)->setVisibility(GlobalValue::HiddenVisibility);
  SmallVector<LoadInst *, LoadUserBatch> Loads;
  for (User *U : Address->users()) {
    auto *Load = dyn_cast<LoadInst>(U);
    if (Load && Load->isSimple() && Load->getType() == Action->getType()) {
      Loads.push_back(Load);
    }
  }
  for (LoadInst *Load : Loads) {
    Load->replaceAllUsesWith(Action);
    Load->eraseFromParent();
  }
}

// Run after importing/inlining, before CPF's final RewriteStatepointsForGC.
struct KotlinSafepoints : PassInfoMixin<KotlinSafepoints> {
  PreservedAnalyses run(Module &M, ModuleAnalysisManager &) {
    auto Flag = [&](StringRef Name) {
      return mdconst::extract<ConstantInt>(M.getModuleFlag(Name))->getZExtValue();
    };
    if (!M.getModuleFlag("kotlin.thinlto.postlink")) {
      return PreservedAnalyses::all();
    }
    LLVMKotlinRemoveRedundantSafepoints(
        wrap(&M), Flag("kotlin.thinlto.inline"), Flag("kotlin.thinlto.stackmap"),
        static_cast<SafepointExpansionMode>(Flag("kotlin.thinlto.expansion")), false);
    if (M.getModuleFlag(NativeSafepointActionFlag)) {
      replaceSafepointActionLoads(M);
    }
    return PreservedAnalyses::none();
  }
};

struct ThinLtoStubs : PassInfoMixin<ThinLtoStubs> {
  PreservedAnalyses run(Module &M, ModuleAnalysisManager &AM) {
    return M.getModuleFlag("kotlin.thinlto.postlink")
        ? KotlinStubGenerator().run(M, AM)
        : PreservedAnalyses::all();
  }
  // Preserve the pass name used by LLVM's pipeline tracing.
  static StringRef name() { return "KotlinStubGenerator"; }
};

inline void addKotlinThinLtoLastPasses(ModulePassManager &passManager) {
  passManager.addPass(KotlinSafepoints());
  // Full LTO reaches this pass through clang's backend setup;
  // lld's ThinLTO pipeline does not. Recreate stub globals after
  // importing/optimization, including for cross-partition callees.
  // Otherwise native callbacks bypass N2K thread initialization.
  // The existing enable-kotlin-stub-generator option gates the pass.
  passManager.addPass(ThinLtoStubs());
}

inline void registerKotlinThinLtoPasses(PassBuilder &passBuilder) {
#if LLVM_VERSION_MAJOR >= 21
  passBuilder.registerOptimizerLastEPCallback(
      [](ModulePassManager &passManager, OptimizationLevel, ThinOrFullLTOPhase phase) {
        if (phase == ThinOrFullLTOPhase::ThinLTOPostLink) {
          addKotlinThinLtoLastPasses(passManager);
        }
      });
#else
  passBuilder.registerOptimizerLastEPCallback(
      [](ModulePassManager &passManager, OptimizationLevel) { addKotlinThinLtoLastPasses(passManager); });
#endif
}

// Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language
// contributors. Use of this source code is governed by the Apache 2.0 license
// that can be found in the license/LICENSE.txt file.

#ifndef LIBLLVMEXT_C_API_EXTENSIONS_H
#define LIBLLVMEXT_C_API_EXTENSIONS_H

#include "PassesProfile.h"

#include "llvm-c/Error.h"
#include "llvm-c/ExternC.h"
#include "llvm-c/TargetMachine.h"
#include "llvm-c/Types.h"

LLVM_C_EXTERN_C_BEGIN

void LLVMKotlinInitializeTargets(void);

void LLVMKotlinSetNoTailCall(LLVMValueRef Call);

int LLVMKotlinInlineCall(LLVMValueRef Call);

/// Run `Passes` on module `M`.
/// When `Profile` is not `NULL` also collect profiling data and store the
/// result in it.
///
/// When `PGOAction` is non-NULL it must be `"IRInstr"`, `"IRUse"`, or `"IRFinalize"`.
/// IRInstr/IRUse configure PassBuilder [llvm::PGOOptions]. `IRFinalize` runs after
/// llvm-lto with `PGOProfilePath == NULL` and only roots instrprof sections:
/// IRInstr → llvm.compiler.used, IRFinalize → llvm.used (split-BC / `--gc-sections`).
/// `IRUse` sets `CallGraphProfile=false` on the module pipeline.
/// `PGOProfilePath` is the on-device pattern (generate IRInstr) or host `.profdata` (use).
///
/// Concurrent calls must use independent LLVM contexts and target machines.
/// `SaveIRAfterPasses` and `SaveIRDirectory` take an exclusive lock because they
/// change process-wide LLVM options. Calls that do not dump IR share that lock.
LLVMErrorRef LLVMKotlinRunPasses(LLVMModuleRef M, const char *Passes,
                                 LLVMTargetMachineRef TM, int InlinerThreshold,
                                 LLVMKotlinPassesProfileRef *Profile,
                                 const char *SaveIRAfterPasses,
                                 const char *SaveIRDirectory,
                                 const char *PGOAction,
                                 const char *PGOProfilePath);

/// Consume the input module and split it into the caller-owned contexts.
/// Initialize the output array to null and dispose any populated entries.
LLVMErrorRef LLVMKotlinSplitModuleForThinLto(
    LLVMModuleRef Module, unsigned Parts, int PreserveExports,
    LLVMContextRef *Contexts, LLVMModuleRef *Partitions, int *UsedSinglePartition);

LLVMErrorRef LLVMKotlinWriteThinLtoBitcode(LLVMModuleRef Module, LLVMTargetMachineRef Machine, const char *Path);

LLVM_C_EXTERN_C_END

#endif

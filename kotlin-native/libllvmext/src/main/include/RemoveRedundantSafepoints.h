// Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language
// contributors. Use of this source code is governed by the Apache 2.0 license
// that can be found in the license/LICENSE.txt file.

#ifndef LIBLLVMEXT_REMOVE_REDUNDANT_SAFEPOINTS_H
#define LIBLLVMEXT_REMOVE_REDUNDANT_SAFEPOINTS_H

#include "llvm-c/ExternC.h"
#include "llvm-c/Types.h"

LLVM_C_EXTERN_C_BEGIN

enum SafepointExpansionMode {
    SAFEPOINT_EXPANSION_NONE = 0,
    SAFEPOINT_EXPANSION_NATIVE = 1,
    SAFEPOINT_EXPANSION_CRT_FASTPATH = 2,
    SAFEPOINT_EXPANSION_CRT_NO_FASTPATH = 3,
};

void LLVMKotlinRemoveRedundantSafepoints(
    LLVMModuleRef module,
    int isSafePointInliningAllowed,
    int enableStackmap,
    enum SafepointExpansionMode safepointExpansionMode,
    int isHWAsanEnabled);

LLVM_C_EXTERN_C_END

#endif // LIBLLVMEXT_REMOVE_REDUNDANT_SAFEPOINTS_H

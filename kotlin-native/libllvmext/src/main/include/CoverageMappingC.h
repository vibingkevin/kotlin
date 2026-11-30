/*
 * Copyright 2010-2026 JetBrains s.r.o. Use of this source code is governed by the Apache 2.0 license
 * that can be found in the LICENSE file.
 */

#ifndef __COVERAGE_MAPPING_C_H__
# define __COVERAGE_MAPPING_C_H__

#include <llvm-c/Core.h>
#include <llvm-c/Target.h>


# ifdef __cplusplus
extern "C" {
# endif

/**
 * See org.jetbrains.kotlin.backend.konan.llvm.coverage.RegionKind.
 */
enum LLVMCoverageRegionKind {
    CODE,
    GAP,
    EXPANSION,
    BRANCH,
    SKIPPED
};

/**
 * See org.jetbrains.kotlin.backend.konan.llvm.coverage.Region.
 */
struct LLVMCoverageRegion {
    int fileId;
    int lineStart;
    int columnStart;
    int lineEnd;
    int columnEnd;
    int counterId;
    int falseCounterId;
    int expandedFileId;
    enum LLVMCoverageRegionKind kind;
};

struct LLVMFunctionCoverage;

/**
 * Add record in the following format: https://llvm.org/docs/CoverageMappingFormat.html#function-record.
 */
LLVMValueRef LLVMAddFunctionMappingRecord(
    LLVMContextRef context, LLVMValueRef pgoFunctionName, uint64_t hash,
    struct LLVMFunctionCoverage *coverageMapping);

/**
 * Wraps creation of coverage::CoverageMappingWriter and call to coverage::CoverageMappingWriter::write.
 */
struct LLVMFunctionCoverage* LLVMWriteCoverageRegionMapping(
    unsigned int *fileIdMapping, size_t fileIdMappingSize,
    struct LLVMCoverageRegion **mappingRegions, size_t mappingRegionsSize);

void LLVMFunctionCoverageDispose(struct LLVMFunctionCoverage* functionCoverage);

/**
 * Create __llvm_coverage_mapping global.
 */
LLVMValueRef LLVMCoverageEmit(
    LLVMModuleRef moduleRef, LLVMValueRef *records, size_t recordsSize,
    const char **filenames, int *filenamesIndices, size_t filenamesSize,
    struct LLVMFunctionCoverage **functionCoverages, size_t functionCoveragesSize);

/**
 * Wrapper for `llvm.instrprof.increment` declaration.
 */
LLVMValueRef LLVMInstrProfIncrement(LLVMModuleRef moduleRef);

LLVMValueRef LLVMCreateCoverageProfileAnchor(
    LLVMModuleRef moduleRef, const char *profileName, uint64_t hash, unsigned int counterCount);

void LLVMApplyInstrProfForModule(LLVMModuleRef moduleRef, const char *outputFileName);


# ifdef __cplusplus
}

namespace llvm {
class Module;
namespace kotlin {
// Internal C++ hook: retain the pending anchors before any optimizing pipeline.
void retainCoverageProfileAnchors(Module &module);
// Shorten local instrumentation symbols without changing profile identities or COMDAT keys.
void compactCoverageProfileSymbols(Module &module);
}
}
# endif
#endif

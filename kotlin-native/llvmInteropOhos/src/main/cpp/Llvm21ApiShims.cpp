/*
 * Link stubs for LLVM C APIs present in community LLVM 21 headers (used to generate
 * llvmstubs.c / compiler JNI ordinals) but absent from cpf-llvm-19.
 *
 * libllvmstubs-ohos reuses the community kniBridge layout and links against cpf-19.
 * OHOS codegen is not expected to call these APIs; any hit is a hard failure so bugs
 * cannot be masked by silent fallbacks.
 */

#include <cstdio>
#include <cstdlib>

#include <llvm-c/Core.h>
#include <llvm-c/DebugInfo.h>
#include <llvm-c/Error.h>
#include <llvm-c/Types.h>
#include <llvm-c/TargetMachine.h>
#include <llvm-c/Transforms/PassBuilder.h>

[[noreturn]] static void llvm21ApiUnavailable(const char *name) {
    std::fprintf(stderr,
        "libllvmstubs-ohos: unexpected call to LLVM 21 API '%s' (not available in cpf-llvm-19)\n", name);
    std::abort();
}

extern "C" {
LLVMValueRef LLVMGetNamedFunctionWithLength(LLVMModuleRef, const char *, size_t) {
    llvm21ApiUnavailable("LLVMGetNamedFunctionWithLength");
}

LLVMValueRef LLVMGetNamedGlobalWithLength(LLVMModuleRef, const char *, size_t) {
    llvm21ApiUnavailable("LLVMGetNamedGlobalWithLength");
}

LLVMContextRef LLVMGetBuilderContext(LLVMBuilderRef) {
    llvm21ApiUnavailable("LLVMGetBuilderContext");
}

LLVMContextRef LLVMGetValueContext(LLVMValueRef) {
    llvm21ApiUnavailable("LLVMGetValueContext");
}

void LLVMCantFail(LLVMErrorRef) {
    llvm21ApiUnavailable("LLVMCantFail");
}

LLVMValueRef LLVMConstDataArray(LLVMTypeRef, const char *, size_t) {
    llvm21ApiUnavailable("LLVMConstDataArray");
}

const char *LLVMGetRawDataValues(LLVMValueRef, size_t *) {
    llvm21ApiUnavailable("LLVMGetRawDataValues");
}

unsigned LLVMGetSyncScopeID(LLVMContextRef, const char *, size_t) {
    llvm21ApiUnavailable("LLVMGetSyncScopeID");
}

LLVMValueRef LLVMBuildFenceSyncScope(LLVMBuilderRef, LLVMAtomicOrdering, unsigned, const char *) {
    llvm21ApiUnavailable("LLVMBuildFenceSyncScope");
}

LLVMValueRef LLVMBuildAtomicRMWSyncScope(LLVMBuilderRef, LLVMAtomicRMWBinOp, LLVMValueRef, LLVMValueRef,
    LLVMAtomicOrdering, unsigned) {
    llvm21ApiUnavailable("LLVMBuildAtomicRMWSyncScope");
}

LLVMValueRef LLVMBuildAtomicCmpXchgSyncScope(LLVMBuilderRef, LLVMValueRef, LLVMValueRef, LLVMValueRef,
    LLVMAtomicOrdering, LLVMAtomicOrdering, unsigned) {
    llvm21ApiUnavailable("LLVMBuildAtomicCmpXchgSyncScope");
}

LLVMBool LLVMIsAtomic(LLVMValueRef) {
    llvm21ApiUnavailable("LLVMIsAtomic");
}

unsigned LLVMGetAtomicSyncScopeID(LLVMValueRef) {
    llvm21ApiUnavailable("LLVMGetAtomicSyncScopeID");
}

void LLVMSetAtomicSyncScopeID(LLVMValueRef, unsigned) {
    llvm21ApiUnavailable("LLVMSetAtomicSyncScopeID");
}

LLVMBool LLVMGetICmpSameSign(LLVMValueRef) {
    llvm21ApiUnavailable("LLVMGetICmpSameSign");
}

void LLVMSetICmpSameSign(LLVMValueRef, LLVMBool) {
    llvm21ApiUnavailable("LLVMSetICmpSameSign");
}

LLVMDbgRecordRef LLVMGetFirstDbgRecord(LLVMValueRef) {
    llvm21ApiUnavailable("LLVMGetFirstDbgRecord");
}

LLVMDbgRecordRef LLVMGetLastDbgRecord(LLVMValueRef) {
    llvm21ApiUnavailable("LLVMGetLastDbgRecord");
}

LLVMDbgRecordRef LLVMGetNextDbgRecord(LLVMDbgRecordRef) {
    llvm21ApiUnavailable("LLVMGetNextDbgRecord");
}

LLVMDbgRecordRef LLVMGetPreviousDbgRecord(LLVMDbgRecordRef) {
    llvm21ApiUnavailable("LLVMGetPreviousDbgRecord");
}

LLVMMetadataRef LLVMDIBuilderCreateEnumeratorOfArbitraryPrecision(LLVMDIBuilderRef,
    const char *, size_t, uint64_t, const uint64_t[], LLVMBool) {
    llvm21ApiUnavailable("LLVMDIBuilderCreateEnumeratorOfArbitraryPrecision");
}

LLVMMetadataRef LLVMDIBuilderCreateSetType(LLVMDIBuilderRef, LLVMMetadataRef,
    const char *, size_t, LLVMMetadataRef, unsigned, uint64_t, uint32_t, LLVMMetadataRef) {
    llvm21ApiUnavailable("LLVMDIBuilderCreateSetType");
}

LLVMMetadataRef LLVMDIBuilderCreateSubrangeType(LLVMDIBuilderRef, LLVMMetadataRef,
    const char *, size_t, unsigned, LLVMMetadataRef, uint64_t, uint32_t, LLVMDIFlags, LLVMMetadataRef,
    LLVMMetadataRef, LLVMMetadataRef, LLVMMetadataRef, LLVMMetadataRef) {
    llvm21ApiUnavailable("LLVMDIBuilderCreateSubrangeType");
}

LLVMMetadataRef LLVMDIBuilderCreateDynamicArrayType(LLVMDIBuilderRef, LLVMMetadataRef,
    const char *, size_t, unsigned, LLVMMetadataRef, uint64_t, uint32_t, LLVMMetadataRef, LLVMMetadataRef *,
    unsigned, LLVMMetadataRef, LLVMMetadataRef, LLVMMetadataRef, LLVMMetadataRef, LLVMMetadataRef) {
    llvm21ApiUnavailable("LLVMDIBuilderCreateDynamicArrayType");
}

void LLVMReplaceArrays(LLVMDIBuilderRef, LLVMMetadataRef *, LLVMMetadataRef *, unsigned) {
    llvm21ApiUnavailable("LLVMReplaceArrays");
}

void LLVMDISubprogramReplaceType(LLVMMetadataRef, LLVMMetadataRef) {
    llvm21ApiUnavailable("LLVMDISubprogramReplaceType");
}

LLVMMetadataRef LLVMDIBuilderCreateLabel(LLVMDIBuilderRef, LLVMMetadataRef,
    const char *, size_t, LLVMMetadataRef, unsigned, LLVMBool) {
    llvm21ApiUnavailable("LLVMDIBuilderCreateLabel");
}

LLVMDbgRecordRef LLVMDIBuilderInsertLabelBefore(LLVMDIBuilderRef, LLVMMetadataRef, LLVMMetadataRef,
    LLVMValueRef) {
    llvm21ApiUnavailable("LLVMDIBuilderInsertLabelBefore");
}

LLVMDbgRecordRef LLVMDIBuilderInsertLabelAtEnd(LLVMDIBuilderRef, LLVMMetadataRef, LLVMMetadataRef,
    LLVMBasicBlockRef) {
    llvm21ApiUnavailable("LLVMDIBuilderInsertLabelAtEnd");
}

void LLVMPassBuilderOptionsSetAAPipeline(LLVMPassBuilderOptionsRef, const char *) {
    llvm21ApiUnavailable("LLVMPassBuilderOptionsSetAAPipeline");
}

LLVMErrorRef LLVMRunPassesOnFunction(LLVMValueRef, const char *, LLVMTargetMachineRef, LLVMPassBuilderOptionsRef) {
    llvm21ApiUnavailable("LLVMRunPassesOnFunction");
}

} // extern "C"

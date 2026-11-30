/*
 * Copyright 2010-2026 JetBrains s.r.o. Use of this source code is governed by the Apache 2.0 license
 * that can be found in the LICENSE file.
 */

#include "CoverageMappingC.h"

#include <llvm/Config/llvm-config.h>
#include <llvm/ProfileData/Coverage/CoverageMapping.h>
#include <llvm/ProfileData/Coverage/CoverageMappingWriter.h>
#include <llvm/IR/GlobalVariable.h>
#include <llvm/Support/raw_ostream.h>
#include <llvm/TargetParser/Triple.h>
#include <llvm/IR/LLVMContext.h>
#include <llvm/IR/Module.h>
#include <llvm/IR/Metadata.h>
#include <llvm/IR/Type.h>
#include <llvm/IR/DerivedTypes.h>
#include <llvm/IR/Constants.h>
#include <llvm/IR/Intrinsics.h>
#include <llvm/IR/Instructions.h>
#include <llvm/IR/IRBuilder.h>
#include <llvm/ProfileData/InstrProf.h>
#include <llvm/Transforms/Instrumentation/InstrProfiling.h>
#include <llvm/IR/PassManager.h>
#include <llvm/Passes/PassBuilder.h>
#include <llvm/Transforms/Utils/ModuleUtils.h>
#include <llvm/ADT/ArrayRef.h>
#include <llvm/ADT/StringExtras.h>
#include <llvm/Support/FileSystem.h>
#include <llvm/Support/Path.h>

#include <utility>
#include <string>
#include <vector>

namespace coverage = llvm::coverage;

static constexpr const char *COVERAGE_PROFILE_ANCHORS_METADATA = "kotlin.coverage.profile.anchors";
static constexpr unsigned INLINE_ANCHOR_CAPACITY = 16;
static constexpr unsigned INLINE_FILENAME_CAPACITY = 16;
static constexpr unsigned INLINE_PATH_CAPACITY = 256;
// Both LLVM coverage record sections require 8-byte alignment.
static constexpr unsigned COVERAGE_SECTION_ALIGNMENT = 8;

void llvm::kotlin::retainCoverageProfileAnchors(llvm::Module &module) {
    auto *pending = module.getNamedMetadata(COVERAGE_PROFILE_ANCHORS_METADATA);
    if (pending == nullptr) return;
    llvm::SmallVector<llvm::GlobalValue *, INLINE_ANCHOR_CAPACITY> anchors;
    for (auto *entry : pending->operands()) {
        auto *metadata = llvm::cast<llvm::ValueAsMetadata>(entry->getOperand(0));
        anchors.push_back(llvm::cast<llvm::Function>(metadata->getValue()));
    }
    llvm::appendToUsed(module, anchors);
    pending->eraseFromParent();
}

namespace llvm {
    DEFINE_SIMPLE_CONVERSION_FUNCTIONS(TargetLibraryInfoImpl, LLVMTargetLibraryInfoRef)
}

struct LLVMFunctionCoverage {
    explicit LLVMFunctionCoverage(std::string coverageData) : coverageData(std::move(coverageData)) {}

    std::string coverageData;
};

static coverage::CounterMappingRegion::RegionKind determineRegionKind(const struct LLVMCoverageRegion& region) {
    switch (region.kind) {
        case LLVMCoverageRegionKind::CODE:
            return coverage::CounterMappingRegion::RegionKind::CodeRegion;
        case LLVMCoverageRegionKind::GAP:
            return coverage::CounterMappingRegion::RegionKind::GapRegion;
        case LLVMCoverageRegionKind::EXPANSION:
            return coverage::CounterMappingRegion::RegionKind::ExpansionRegion;
        case LLVMCoverageRegionKind::BRANCH:
            return coverage::CounterMappingRegion::RegionKind::BranchRegion;
        case LLVMCoverageRegionKind::SKIPPED:
            return coverage::CounterMappingRegion::RegionKind::SkippedRegion;
    }
}

static coverage::CounterMappingRegion createCounterMappingRegion(struct LLVMCoverageRegion& region) {
    auto regionKind = determineRegionKind(region);
    if (regionKind == coverage::CounterMappingRegion::RegionKind::SkippedRegion) {
        return coverage::CounterMappingRegion(
            coverage::Counter::getZero(), region.fileId, 0, region.lineStart,
            region.columnStart, region.lineEnd, region.columnEnd, regionKind);
    }
    int expandedFileId = 0;
    if (regionKind == coverage::CounterMappingRegion::RegionKind::ExpansionRegion) {
        expandedFileId = region.expandedFileId;
    }
    if (regionKind == coverage::CounterMappingRegion::RegionKind::BranchRegion) {
        return coverage::CounterMappingRegion(
            coverage::Counter::getCounter(region.counterId),
            coverage::Counter::getCounter(region.falseCounterId),
            region.fileId, 0, region.lineStart, region.columnStart,
            region.lineEnd, region.columnEnd, regionKind);
    }
    const coverage::Counter &counter = coverage::Counter::getCounter(region.counterId);
    return coverage::CounterMappingRegion(
        counter, region.fileId, expandedFileId, region.lineStart,
        region.columnStart, region.lineEnd, region.columnEnd, regionKind);
}

LLVMFunctionCoverage* LLVMWriteCoverageRegionMapping(
    unsigned int *fileIdMapping, size_t fileIdMappingSize,
    struct LLVMCoverageRegion **mappingRegions, size_t mappingRegionsSize) {
    std::vector<coverage::CounterMappingRegion> counterMappingRegions;
    for (size_t i = 0; i < mappingRegionsSize; ++i) {
        struct LLVMCoverageRegion region = *mappingRegions[i];
        counterMappingRegions.emplace_back(createCounterMappingRegion(region));
    }
    coverage::CoverageMappingWriter writer(
            llvm::ArrayRef<unsigned int>(fileIdMapping, fileIdMappingSize),
            llvm::ArrayRef<coverage::CounterExpression>(),
            llvm::MutableArrayRef<coverage::CounterMappingRegion>(counterMappingRegions));
    std::string coverageMapping;
    llvm::raw_string_ostream OS(coverageMapping);
    writer.write(OS);
    OS.flush();
    // Should be disposed with `LLVMFunctionCoverageDispose`.
    return new LLVMFunctionCoverage(coverageMapping);
}

void LLVMFunctionCoverageDispose(struct LLVMFunctionCoverage* functionCoverage) {
    delete functionCoverage;
}

static llvm::Constant *addFunctionMappingRecord(llvm::LLVMContext &Ctx, llvm::StringRef NameValue, uint64_t FuncHash,
                                                const std::string &CoverageMapping) {
    auto *Int64Ty = llvm::Type::getInt64Ty(Ctx);
    auto *mapping = llvm::ConstantDataArray::getString(Ctx, CoverageMapping, false);
    llvm::Type *recordTypes[] = {Int64Ty, Int64Ty, mapping->getType()};
    auto *recordType = llvm::StructType::get(Ctx, llvm::ArrayRef(recordTypes), true);
    llvm::Constant *recordValues[] = {
        llvm::ConstantInt::get(Int64Ty, llvm::IndexedInstrProf::ComputeHash(NameValue)),
        llvm::ConstantInt::get(Int64Ty, FuncHash),
        mapping,
    };
    return llvm::ConstantStruct::get(recordType, llvm::ArrayRef(recordValues));
}

// See https://github.com/llvm/llvm-project/blob/fa8fa044ec46b94e64971efa8852df0d58114062/clang/lib/CodeGen/CoverageMappingGen.cpp#L1284.
LLVMValueRef LLVMAddFunctionMappingRecord(
    LLVMContextRef context, LLVMValueRef pgoFunctionName, uint64_t hash,
    struct LLVMFunctionCoverage *coverageMapping) {
    auto *nameGlobal = llvm::cast<llvm::GlobalVariable>(llvm::unwrap(pgoFunctionName));
    auto *nameData = llvm::cast<llvm::ConstantDataSequential>(nameGlobal->getInitializer());
    const auto name = nameData->getAsString();
    return llvm::wrap(addFunctionMappingRecord(*llvm::unwrap(context), name, hash,
                                               coverageMapping->coverageData));
}

// See https://github.com/llvm/llvm-project/blob/fa8fa044ec46b94e64971efa8852df0d58114062/clang/lib/CodeGen/CoverageMappingGen.cpp#L1335.
// InstrProfData.inc references local names when expanding its record and header initializers.
static llvm::GlobalVariable* emitCoverageGlobal(
    llvm::LLVMContext &Ctx,
    llvm::Module &module,
    const std::vector<llvm::Constant *> &functionRecords,
    llvm::ArrayRef<llvm::StringRef> filenameRefs) {
    auto *Int32Ty = llvm::Type::getInt32Ty(Ctx);

    std::string filenamesAndCoverageMappings;
    llvm::raw_string_ostream outputStream(filenamesAndCoverageMappings);
    std::vector<std::string> filenameStrings(filenameRefs.begin(), filenameRefs.end());
    coverage::CoverageFilenamesSectionWriter(llvm::ArrayRef(filenameStrings)).write(outputStream);
    const size_t FilenamesSize = outputStream.str().size();
    const size_t CoverageMappingSize = 0;
    const unsigned NRecords = 0;

    // LLVM 19 keeps function records in __llvm_covfun. Emit one V3 record per
    // function, with the hash of this translation unit's encoded filename table.
    const uint64_t FilenamesRef = llvm::IndexedInstrProf::ComputeHash(outputStream.str());
    std::vector<llvm::GlobalValue *> functionRecordGlobals;
    for (const auto *metadata : functionRecords) {
        auto *metadataStruct = llvm::cast<llvm::ConstantStruct>(metadata);
        const uint64_t NameHash = llvm::cast<llvm::ConstantInt>(metadataStruct->getOperand(0))->getZExtValue();
        const uint64_t FuncHash = llvm::cast<llvm::ConstantInt>(metadataStruct->getOperand(1))->getZExtValue();
        auto *mapping = llvm::cast<llvm::ConstantDataSequential>(metadataStruct->getOperand(2));
        const std::string CoverageMapping = mapping->getAsString().str();

#define COVMAP_V3
#define COVMAP_FUNC_RECORD(Type, LLVMType, Name, Init) (LLVMType),
        llvm::Type *recordTypes[] = {
#include "llvm/ProfileData/InstrProfData.inc"
        };
#undef COVMAP_FUNC_RECORD
        auto *recordType = llvm::StructType::get(Ctx, llvm::ArrayRef(recordTypes), true);

#define COVMAP_FUNC_RECORD(Type, LLVMType, Name, Init) (Init),
        llvm::Constant *recordValues[] = {
#include "llvm/ProfileData/InstrProfData.inc"
        };
#undef COVMAP_FUNC_RECORD
#undef COVMAP_V3
        auto *recordValue = llvm::ConstantStruct::get(recordType, llvm::ArrayRef(recordValues));
        auto *record = new llvm::GlobalVariable(module, recordType, true,
                llvm::GlobalValue::LinkOnceODRLinkage, recordValue,
                "__covrec_" + llvm::utohexstr(NameHash) + "u");
        record->setVisibility(llvm::GlobalValue::HiddenVisibility);
        record->setSection(llvm::getInstrProfSectionName(
            llvm::IPSK_covfun, llvm::Triple(module.getTargetTriple()).getObjectFormat()));
        record->setAlignment(llvm::Align(COVERAGE_SECTION_ALIGNMENT));
        functionRecordGlobals.push_back(record);
    }
    llvm::appendToUsed(module, functionRecordGlobals);

    llvm::Type *CovDataHeaderTypes[] = {
#define COVMAP_HEADER(Type, LLVMType, Name, Init) (LLVMType),

#include "llvm/ProfileData/InstrProfData.inc"
    };
    auto CovDataHeaderTy = llvm::StructType::get(Ctx, llvm::ArrayRef(CovDataHeaderTypes));
    using coverage::CovMapVersion;
    llvm::Constant *CovDataHeaderVals[] = {
#define COVMAP_HEADER(Type, LLVMType, Name, Init) (Init),

#include "llvm/ProfileData/InstrProfData.inc"
    };
    auto covDataHeaderVal = llvm::ConstantStruct::get(CovDataHeaderTy, llvm::ArrayRef(CovDataHeaderVals));

    auto *filenamesAndMappingsVal = llvm::ConstantDataArray::getString(Ctx, outputStream.str(), false);
    // Create the coverage data record
    llvm::Type *covDataTypes[] = {CovDataHeaderTy, filenamesAndMappingsVal->getType()};
    auto covDataTy = llvm::StructType::get(Ctx, llvm::ArrayRef(covDataTypes));

    llvm::Constant *TUDataVals[] = {covDataHeaderVal, filenamesAndMappingsVal};
    auto covDataVal = llvm::ConstantStruct::get(covDataTy, llvm::ArrayRef(TUDataVals));
    // Will be deleted when module is disposed.
    return new llvm::GlobalVariable(module, covDataTy, true, llvm::GlobalValue::InternalLinkage,
            covDataVal, llvm::getCoverageMappingVarName());
}

LLVMValueRef LLVMCoverageEmit(
    LLVMModuleRef moduleRef, LLVMValueRef *records, size_t recordsSize,
    const char **filenames, int *filenamesIndices, size_t filenamesSize,
    struct LLVMFunctionCoverage **functionCoverages, size_t functionCoveragesSize) {
    llvm::LLVMContext &ctx = *llvm::unwrap(LLVMGetModuleContext(moduleRef));
    llvm::Module &module = *llvm::unwrap(moduleRef);

    std::vector<llvm::Constant *> functionRecords;
    for (size_t i = 0; i < recordsSize; ++i) {
        functionRecords.push_back(llvm::dyn_cast<llvm::Constant>(llvm::unwrap(records[i])));
    }
    llvm::SmallVector<llvm::StringRef, INLINE_FILENAME_CAPACITY> filenameRefs;
    filenameRefs.resize(filenamesSize);
    for (size_t i = 0; i < filenamesSize; ++i) {
        if (llvm::sys::path::is_absolute(filenames[i])) {
            filenameRefs[filenamesIndices[i]] = filenames[i];
        } else {
            llvm::SmallString<INLINE_PATH_CAPACITY> path(filenames[i]);
            llvm::sys::fs::make_absolute(path);
            llvm::sys::path::remove_dots(path, true);
            filenameRefs[filenamesIndices[i]] = path;
        }
    }
    if (recordsSize != functionCoveragesSize) {
        return nullptr;
    }
    llvm::GlobalVariable *coverageGlobal = emitCoverageGlobal(ctx, module, functionRecords, filenameRefs);

    const std::string &section = llvm::getInstrProfSectionName(
        llvm::IPSK_covmap, llvm::Triple(module.getTargetTriple()).getObjectFormat());
    coverageGlobal->setSection(section);
    coverageGlobal->setAlignment(llvm::Align(COVERAGE_SECTION_ALIGNMENT));
    llvm::appendToUsed(module, {coverageGlobal});
    return llvm::wrap(coverageGlobal);
}

LLVMValueRef LLVMInstrProfIncrement(LLVMModuleRef moduleRef) {
    llvm::Module &module = *llvm::unwrap(moduleRef);
#if LLVM_VERSION_MAJOR >= 21
    return llvm::wrap(llvm::Intrinsic::getOrInsertDeclaration(&module, llvm::Intrinsic::instrprof_increment, {}));
#else
    return llvm::wrap(llvm::Intrinsic::getDeclaration(&module, llvm::Intrinsic::instrprof_increment, {}));
#endif
}

LLVMValueRef LLVMCreateCoverageProfileAnchor(
    LLVMModuleRef moduleRef, const char *profileName, uint64_t hash, unsigned int counterCount) {
    llvm::Module &module = *llvm::unwrap(moduleRef);
    std::string anchorName = "__coverage_anchor_" + llvm::utohexstr(llvm::IndexedInstrProf::ComputeHash(profileName));
    if (auto *existing = module.getFunction(anchorName)) {
        auto *increment = llvm::cast<llvm::CallInst>(&existing->getEntryBlock().front());
        return llvm::wrap(increment->getArgOperand(0)->stripPointerCasts());
    }
    llvm::LLVMContext &context = module.getContext();
    auto *anchor = llvm::Function::Create(llvm::FunctionType::get(llvm::Type::getVoidTy(context), false),
        llvm::GlobalValue::InternalLinkage, anchorName, module);
    auto *nameGlobal = llvm::createPGOFuncNameVar(*anchor, profileName);
    llvm::IRBuilder<> builder(llvm::BasicBlock::Create(context, "entry", anchor));
    builder.CreateCall(llvm::cast<llvm::Function>(llvm::unwrap(LLVMInstrProfIncrement(moduleRef))), {
            builder.CreatePointerCast(nameGlobal, llvm::PointerType::getUnqual(context)),
            builder.getInt64(hash), builder.getInt32(counterCount), builder.getInt32(0)});
    builder.CreateRetVoid();
    // The anchor's increment keeps the name alive until InstrProfiling consumes it.
    // Do not retain nameGlobal in llvm.used: emitNameData deletes these temporary
    // name variables, which would leave a dangling operand in llvm.used and crash
    // bitcode serialization. InstrProfiling retains the final name table itself.
    // Rebuilding llvm.used for each function retains successively larger LLVM
    // constant arrays in the context, consuming quadratic memory on large apps.
    // Named metadata collects roots cheaply; the pass entry point retains them
    // in one batch before optimization can eliminate these uncalled functions.
    module.getOrInsertNamedMetadata(COVERAGE_PROFILE_ANCHORS_METADATA)->addOperand(
        llvm::MDNode::get(context, {llvm::ValueAsMetadata::get(anchor)}));
    return llvm::wrap(nameGlobal);
}

void llvm::kotlin::compactCoverageProfileSymbols(llvm::Module &module) {
    // ELF COMDAT signatures are independent of the names of local members.
    // In particular, do not change COFF's name-based COMDAT leader conventions.
    if (!llvm::Triple(module.getTargetTriple()).isOSBinFormatELF()) return;
    // These local implementation symbols are not profile identities. Keep the
    // original COMDAT keys and all initializers (NameRef/hash/counters) unchanged.
    // Long duplicated names can otherwise make STRTAB exceed the LLVM 19
    // reader's 512 MiB blob limit. Public and externally referenced names stay intact.
    for (auto &global : module.globals()) {
        if (!global.hasLocalLinkage()) continue;
        llvm::StringRef name = global.getName();
        if (!name.starts_with("__profc_") && !name.starts_with("__profd_") &&
                !name.starts_with("__profvp_")) continue;
        std::string shortName = "__kn_prf_" + llvm::utohexstr(llvm::IndexedInstrProf::ComputeHash(name));
        // A collision must never merge or silently change a profile record.
        if (!module.getNamedValue(shortName)) global.setName(shortName);
    }
}

void LLVMApplyInstrProfForModule(LLVMModuleRef moduleRef, const char *outputFileName) {
    llvm::Module &module = *llvm::unwrap(moduleRef);
    // Also support callers that run profiling without an optimizing pipeline.
    llvm::kotlin::retainCoverageProfileAnchors(module);
    llvm::InstrProfOptions options;
    options.InstrProfileOutput = outputFileName;
    llvm::createProfileFileNameVar(module, outputFileName);
    llvm::InstrProfilingLoweringPass pass(options);
    llvm::PassBuilder PB;
    llvm::LoopAnalysisManager LAM;
    llvm::FunctionAnalysisManager FAM;
    llvm::CGSCCAnalysisManager CGAM;
    llvm::ModuleAnalysisManager MAM;
    PB.registerModuleAnalyses(MAM);
    PB.registerFunctionAnalyses(FAM);
    PB.registerLoopAnalyses(LAM);
    PB.registerCGSCCAnalyses(CGAM);
    PB.crossRegisterProxies(LAM, FAM, CGAM, MAM);
    pass.run(module, MAM);

    llvm::kotlin::compactCoverageProfileSymbols(module);
}

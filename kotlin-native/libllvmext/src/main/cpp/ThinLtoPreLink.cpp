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

#include "CAPIExtensions.h"
#include "llvm-c/Core.h"

#ifdef KONAN_CPF_OHOS
#include "ThinLtoPreLink.h"
#include "RemoveRedundantSafepoints.h"
#include "llvm/IR/Constants.h"
#include "llvm/IR/GlobalAlias.h"
#include "llvm/IR/Instructions.h"
#include "llvm/IR/IRBuilder.h"
#include "llvm/Transforms/Utils/Cloning.h"
#include "llvm/IR/Module.h"
#include "llvm/Passes/PassBuilder.h"
#include "llvm/Transforms/Utils/ModuleUtils.h"
#include "llvm/ADT/StringSet.h"
#include <algorithm>
#include <iterator>
#include "llvm/Bitcode/BitcodeReader.h"
#include "llvm/Bitcode/BitcodeWriter.h"
#include "llvm/Support/ToolOutputFile.h"
#include "llvm/Target/TargetMachine.h"
#include "llvm/Transforms/IPO/GlobalDCE.h"
#include "llvm/Transforms/IPO/GlobalOpt.h"
#include "llvm/Transforms/IPO/Internalize.h"
#include "llvm/Transforms/IPO/SCCP.h"
#include "llvm/Transforms/IPO/ThinLTOBitcodeWriter.h"
#include "llvm/Transforms/Utils/SplitModule.h"


using namespace llvm;
using namespace llvm::kotlin;

namespace {
static constexpr StringLiteral NativeSafepointAction = "__konan_thinlto_safePointAction";
static constexpr StringLiteral NativeSafepointActionFlag = "kotlin.thinlto.direct-safepoint-action";
static constexpr unsigned MaxInlineRounds = 8;
static constexpr unsigned MaxReadInstructions = 256;
static constexpr unsigned CallBatch = 8;
static constexpr unsigned MaxInlineCandidateInstructions = 128;
static constexpr unsigned MaxSuccessfulInlines = 8;
static constexpr unsigned RuntimeReadArity = 2;
static constexpr unsigned PlainReadInstructionCount = 2;
static constexpr unsigned AtomicIntegerReadInstructionCount = 3;
static constexpr unsigned ExpectedCallBatch = 32;
static constexpr unsigned ExportRootBatch = 32;

static bool hasUnsupportedReadAttributes(const Function &F) {
  return F.hasFnAttribute(Attribute::OptimizeNone) ||
      F.hasFnAttribute(Attribute::SanitizeAddress) || F.hasFnAttribute(Attribute::SanitizeThread) ||
      F.hasFnAttribute(Attribute::SanitizeMemory) || F.hasFnAttribute(Attribute::SanitizeHWAddress) ||
      F.hasFnAttribute(Attribute::SanitizeMemTag) ||
      F.hasFnAttribute(Attribute::SanitizeNumericalStability) ||
      F.hasFnAttribute("instrument-function-entry") ||
      F.hasFnAttribute("instrument-function-exit") ||
      F.hasFnAttribute("instrument-function-entry-inlined") ||
      F.hasFnAttribute("patchable-function-entry") ||
      F.hasFnAttribute("patchable-function-prefix");
}

// A callee may be folded into the read wrapper only when it is a small, explicitly alwaysinline definition.
static bool canInlineIntoRead(const CallInst &Call, const Function &Read) {
  const Function *Callee = Call.getCalledFunction();
  if (!Callee || Callee == &Read || Callee->isIntrinsic() || Callee->isDeclaration() ||
      Callee->isInterposable() || Callee->hasGC() || hasUnsupportedReadAttributes(*Callee)) {
    return false;
  }
  return Callee->hasFnAttribute(Attribute::AlwaysInline) && !Callee->hasFnAttribute(Attribute::NoInline) &&
      Callee->getInstructionCount() <= MaxInlineCandidateInstructions && !Call.isMustTailCall() &&
      !Call.hasOperandBundles();
}

static void collectReadInlineCalls(Function &Read, SmallVectorImpl<CallInst *> &Calls) {
  for (BasicBlock &BB : Read) {
    for (Instruction &I : BB) {
      auto *Call = dyn_cast<CallInst>(&I);
      if (Call && canInlineIntoRead(*Call, Read)) {
        Calls.push_back(Call);
      }
    }
  }
}

// Returns whether any call was inlined. Inlined counts successful inlines across rounds.
static bool inlineReadCalls(ArrayRef<CallInst *> Calls, unsigned &Inlined) {
  bool Changed = false;
  for (CallInst *Call : Calls) {
    if (Inlined == MaxSuccessfulInlines) {
      break;
    }
    InlineFunctionInfo IFI;
    if (InlineFunction(*Call, IFI).isSuccess()) {
      ++Inlined;
      Changed = true;
    }
  }
  return Changed;
}

static bool isSimplifiableRead(const Function *Read) {
  return Read && !Read->isDeclaration() && !Read->isInterposable() && !Read->hasGC() &&
      Read->isStrongDefinitionForLinker() && !hasUnsupportedReadAttributes(*Read) &&
      !Read->hasFnAttribute(Attribute::NoInline);
}

// Simplify only the two runtime read wrappers and their explicit alwaysinline callees.
// Keep the rest of the module on the existing ThinLTO pipeline.
struct PrepareNativeRead : PassInfoMixin<PrepareNativeRead> {
  FunctionPassManager Simplify;
  StringRef RuntimeName;
  PrepareNativeRead(FunctionPassManager PM, StringRef Name) : Simplify(std::move(PM)), RuntimeName(Name) {}
  PreservedAnalyses run(Module &M, ModuleAnalysisManager &AM) {
    Function *Read = M.getFunction(RuntimeName);
    if (!isSimplifiableRead(Read)) {
      return PreservedAnalyses::all();
    }
    auto &FAM = AM.getResult<FunctionAnalysisManagerModuleProxy>(M).getManager();
    unsigned Inlined = 0;
    for (unsigned Round = 0; Round != MaxInlineRounds; ++Round) {
      auto PA = Simplify.run(*Read, FAM);
      FAM.invalidate(*Read, PA);
      if (Read->getInstructionCount() > MaxReadInstructions) {
        break;
      }
      SmallVector<CallInst *, CallBatch> Calls;
      collectReadInlineCalls(*Read, Calls);
      bool Changed = inlineReadCalls(Calls, Inlined);
      FAM.invalidate(*Read, PreservedAnalyses::none());
      if (!Changed) {
        break;
      }
    }
    auto PA = Simplify.run(*Read, FAM);
    FAM.invalidate(*Read, PA);
    return PreservedAnalyses::none();
  }
};

// The read definition and its compiler-reserved stub must have the expected signatures.
static bool isReadTrampolinePair(const Function *Read, const Function *Stub, PointerType *RawPtr) {
  if (!Read || !Stub || hasUnsupportedReadAttributes(*Read) || Read->hasFnAttribute(Attribute::NoInline) ||
      Read->isDeclaration() || !Stub->isDeclaration() || Read->isInterposable() ||
      !Read->isStrongDefinitionForLinker()) {
    return false;
  }
  if (Read->size() != 1 || Read->arg_size() != RuntimeReadArity || Stub->arg_size() != RuntimeReadArity ||
      Read->isVarArg() || Stub->isVarArg() || Read->hasGC()) {
    return false;
  }
  if (Stub->getLinkage() != GlobalValue::ExternalLinkage || Read->getCallingConv() != CallingConv::C ||
      Stub->getCallingConv() != CallingConv::C) {
    return false;
  }
  return Read->getReturnType() == RawPtr && Read->getArg(0)->getType() == RawPtr &&
      Read->getArg(1)->getType() == RawPtr;
}

// Volatile reads are a system-scope seq_cst load, optionally followed by inttoptr.
static bool isAtomicReadBody(const Module &M, const BasicBlock &BB, const LoadInst &Load, const ReturnInst &Ret,
                             PointerType *RawPtr) {
  if (!Load.isAtomic() || Load.getSyncScopeID() != SyncScope::System ||
      Load.getOrdering() != AtomicOrdering::SequentiallyConsistent) {
    return false;
  }
  if (BB.size() == PlainReadInstructionCount) {
    return Load.getType()->isPointerTy() && Ret.getReturnValue() == &Load;
  }
  auto *Cast = dyn_cast<IntToPtrInst>(&*std::next(BB.begin()));
  return Cast && Cast->getOperand(0) == &Load && Cast->getType() == RawPtr && Ret.getReturnValue() == Cast &&
      Load.getType()->isIntegerTy(M.getDataLayout().getPointerSizeInBits(0));
}

// Returns the single load that implements the read, or nullptr when the body is not the proven shape.
static LoadInst *matchReadBody(const Module &M, Function &Read, bool Atomic, PointerType *RawPtr) {
  auto &BB = Read.getEntryBlock();
  if (BB.size() != PlainReadInstructionCount && !(Atomic && BB.size() == AtomicIntegerReadInstructionCount)) {
    return nullptr;
  }
  auto *Load = dyn_cast<LoadInst>(&BB.front());
  auto *Ret = dyn_cast<ReturnInst>(BB.getTerminator());
  if (!Load || !Ret || Load->getPointerOperand() != Read.getArg(0)) {
    return nullptr;
  }
  if (Atomic) {
    return isAtomicReadBody(M, BB, *Load, *Ret, RawPtr) ? Load : nullptr;
  }
  bool IsPlainRead = BB.size() == PlainReadInstructionCount && Ret->getReturnValue() == Load &&
      Load->isSimple() && Load->getType()->isPointerTy();
  return IsPlainRead ? Load : nullptr;
}

// The stub signature must use pointers in the managed address space with the same width as raw pointers.
static bool hasManagedPointerTypes(const Module &M, const Function &Stub) {
  auto *ResultTy = dyn_cast<PointerType>(Stub.getReturnType());
  auto *AddressTy = dyn_cast<PointerType>(Stub.getArg(0)->getType());
  auto *OwnerTy = dyn_cast<PointerType>(Stub.getArg(1)->getType());
  if (!ResultTy || !AddressTy || !OwnerTy) {
    return false;
  }
  return ResultTy->getAddressSpace() == 1 && AddressTy->getAddressSpace() == 1 && OwnerTy->getAddressSpace() == 1 &&
      M.getDataLayout().getPointerSizeInBits(0) == M.getDataLayout().getPointerSizeInBits(1);
}

static bool isSpecializableStubCall(const CallInst &Call, const Function &Stub) {
  const Function *Caller = Call.getFunction();
  return Call.getCalledFunction() == &Stub && !Call.isMustTailCall() &&
      Call.getFunctionType() == Stub.getFunctionType() && Call.getCallingConv() == CallingConv::C &&
      !hasUnsupportedReadAttributes(*Caller) && Caller->hasGC() && Caller->getGC() == "kotlin-native" &&
      !Call.hasOperandBundles();
}

static void replaceStubCall(CallInst *Call, const LoadInst &Load, bool Atomic) {
  IRBuilder<> B(Call);
  auto *Value = B.CreateAlignedLoad(Call->getType(), Call->getArgOperand(0), Load.getAlign());
  if (Atomic) {
    Value->setAtomic(Load.getOrdering(), Load.getSyncScopeID());
    Value->setVolatile(Load.isVolatile());
  }
  Value->setMetadata(LLVMContext::MD_tbaa, Load.getMetadata(LLVMContext::MD_tbaa));
  Value->setDebugLoc(Call->getDebugLoc());
  Call->replaceAllUsesWith(Value);
  Call->eraseFromParent();
}

// Specialize compiler-reserved read trampolines only from a proven body.
// Ordinary reads require a plain load; volatile reads require a system-scope
// seq_cst load. Preserve volatile flags and reject extra synchronization.
static unsigned specializeRuntimeRead(Module &M, bool Atomic = false) {
  if (M.getSemanticInterposition()) {
    return 0;
  }
  Function *Read = M.getFunction(Atomic ? "ReadVolatileHeapRef" : "ReadHeapRef");
  Function *Stub = M.getFunction(Atomic ? "ReadVolatileHeapRefStub" : "ReadHeapRefStub");
  auto *RawPtr = PointerType::get(M.getContext(), 0);
  if (!isReadTrampolinePair(Read, Stub, RawPtr)) {
    return 0;
  }
  LoadInst *Load = matchReadBody(M, *Read, Atomic, RawPtr);
  if (!Load || !hasManagedPointerTypes(M, *Stub)) {
    return 0;
  }
  SmallVector<CallInst *, ExpectedCallBatch> Calls;
  for (User *U : Stub->users()) {
    auto *Call = dyn_cast<CallInst>(U);
    if (Call && isSpecializableStubCall(*Call, *Stub)) {
      Calls.push_back(Call);
    }
  }
  for (CallInst *Call : Calls) {
    replaceStubCall(Call, *Load, Atomic);
  }
  return Calls.size();
}

} // namespace

void llvm::kotlin::internalizeThinLtoModule(Module &M, bool PreserveExports) {
  if (PreserveExports) {
    SmallVector<GlobalValue *, ExportRootBatch> Roots;
    for (GlobalValue &GV : M.global_values())
      if (!GV.isDeclaration() && !GV.hasLocalLinkage() && !GV.hasAppendingLinkage() &&
          GV.getVisibility() == GlobalValue::DefaultVisibility)
        Roots.push_back(&GV);
    appendToUsed(M, Roots);
  }
  internalizeModule(M, [PreserveExports](const GlobalValue &GV) {
    return GV.getName() == "main" ||
        (PreserveExports && !GV.hasLocalLinkage() && GV.getVisibility() == GlobalValue::DefaultVisibility);
  });
}

void llvm::kotlin::addThinLtoSafepointAlias(Module &M) {
  auto *Address = M.getNamedGlobal("Kotlin_mm_safePointActionAddr");
  if (!Address || !Address->isConstant() || !Address->hasDefinitiveInitializer() ||
      Address->isExternallyInitialized()) {
    return;
  }
  auto *Action = dyn_cast<GlobalVariable>(Address->getInitializer());
  if (!Action || !Action->hasLocalLinkage() || Action->isThreadLocal() || Action->getAddressSpace() != 0) {
    return;
  }
  if (M.getNamedValue(NativeSafepointAction)) {
    report_fatal_error("reserved ThinLTO safepoint symbol already exists", false);
  }
  // llvm.used keeps this hidden alias visible to late backend references.
  // LLVM places the alias and its storage in the same partition.
  auto *Alias = GlobalAlias::create(Action->getValueType(), Action->getAddressSpace(), GlobalValue::ExternalLinkage,
                                    NativeSafepointAction, Action, &M);
  Alias->setVisibility(GlobalValue::HiddenVisibility);
  appendToUsed(M, {Alias});
  M.addModuleFlag(Module::Error, NativeSafepointActionFlag, 1);
}

ModulePassManager llvm::kotlin::buildThinLtoReadPreparation(PassBuilder &PB) {
  ModulePassManager PM;
  for (StringRef Name : {StringRef("ReadHeapRef"), StringRef("ReadVolatileHeapRef")}) {
    FunctionPassManager FPM;
    if (auto Err = PB.parsePassPipeline(FPM, "sroa,instcombine,simplifycfg"))
      report_fatal_error(Twine(toString(std::move(Err))), false);
    PM.addPass(PrepareNativeRead(std::move(FPM), Name));
  }
  return PM;
}

std::pair<unsigned, unsigned> llvm::kotlin::specializeThinLtoReads(Module &M) {
  return {specializeRuntimeRead(M), specializeRuntimeRead(M, true)};
}

void llvm::kotlin::markThinLtoPostLink(Module &M, bool Inline, bool Stackmap, unsigned Expansion) {
  M.addModuleFlag(Module::Error, "kotlin.thinlto.postlink", 1);
  M.addModuleFlag(Module::Error, "kotlin.thinlto.inline", Inline);
  M.addModuleFlag(Module::Error, "kotlin.thinlto.stackmap", Stackmap);
  M.addModuleFlag(Module::Error, "kotlin.thinlto.expansion", Expansion);
}

namespace {

// ThinLTO may promote locals. '@' has a symbol-version meaning in ELF.
void renamePromotedLocals(Module &M) {
  for (GlobalValue &GV : M.global_values()) {
    if (GV.hasLocalLinkage() && GV.getName().contains('@')) {
      std::string Name = GV.getName().str();
      std::replace(Name.begin(), Name.end(), '@', '.');
      GV.setName(Name);
    }
  }
}

bool hasBlockAddressUsedOutsideFunction(Module &M) {
  bool Used = false;
  for (Function &F : M) {
    for (BasicBlock &BB : F) {
      if (!BB.hasAddressTaken()) {
        continue;
      }
      for (User *U : BlockAddress::get(&BB)->users()) {
        auto *I = dyn_cast<Instruction>(U);
        Used |= !I || I->getFunction() != &F;
      }
    }
  }
  return Used;
}

} // namespace

bool llvm::kotlin::splitThinLtoModule(std::unique_ptr<Module> M, unsigned Parts, bool PreserveExports,
                                      function_ref<void(std::unique_ptr<Module>)> HandlePartition) {
  auto &OriginalContext = M->getContext();
  StringSet<> Exports;
  for (GlobalValue &GV : M->global_values()) {
    if (!GV.hasLocalLinkage() && !GV.isDeclaration() && GV.getVisibility() == GlobalValue::DefaultVisibility) {
      Exports.insert(GV.getName());
    }
  }
  renamePromotedLocals(*M);
  bool PreserveLocals = hasBlockAddressUsedOutsideFunction(*M);
  auto Emit = [&Exports, &HandlePartition](std::unique_ptr<Module> Part) {
    // SplitModule externalizes locals. Do not let -export-dynamic turn these
    // implementation details into new ABI roots and keep dead runtime modes.
    for (GlobalValue &GV : Part->global_values()) {
      if (!GV.hasLocalLinkage() && !GV.isDeclaration() && !Exports.contains(GV.getName())) {
        GV.setVisibility(GlobalValue::HiddenVisibility);
      }
    }
    removeFromUsedLists(*Part, [](Constant *Entry) {
      auto *GV = dyn_cast<GlobalValue>(Entry->stripPointerCasts());
      return GV && GV->isDeclaration();
    });
    HandlePartition(std::move(Part));
  };
  if (PreserveLocals) {
    // LLVM 19 SplitModule cannot clone blockaddress constants reliably. Keep
    // this uncommon module whole rather than implementing another partitioner.
    auto Layout = M->getDataLayout();
    auto Triple = M->getTargetTriple();
    Emit(std::move(M));
    for (unsigned I = 1; I < Parts; ++I) {
      auto Empty = std::make_unique<Module>("empty", OriginalContext);
      Empty->setDataLayout(Layout);
      Empty->setTargetTriple(Triple);
      Emit(std::move(Empty));
    }
  } else {
    // SplitModule keeps locals local only when exports must be preserved.
    const bool KeepLocals = PreserveExports;
    const bool RoundRobin = true;
    SplitModule(*M, Parts, Emit, KeepLocals, RoundRobin);
  }
  return PreserveLocals;
}

#endif

LLVMErrorRef LLVMKotlinSplitModuleForThinLto(
    LLVMModuleRef ModuleRef, unsigned Parts, int PreserveExports,
    LLVMContextRef *Contexts, LLVMModuleRef *Partitions, int *UsedSinglePartition) {
#ifdef KONAN_CPF_OHOS
  std::unique_ptr<Module> M(unwrap(ModuleRef));
  if (Parts == 0)
    return LLVMCreateStringError("Invalid partition count");
  unsigned Index = 0;
  Error ParseError = Error::success();
  bool Failed = false;
  *UsedSinglePartition = splitThinLtoModule(
      std::move(M), Parts, PreserveExports != 0, [&](std::unique_ptr<Module> Part) {
        if (Failed)
          return;
        SmallVector<char, 0> Bytes;
        raw_svector_ostream Buffer(Bytes);
        WriteBitcodeToFile(*Part, Buffer);
        auto Loaded = parseBitcodeFile(MemoryBufferRef(Buffer.str(), Part->getModuleIdentifier()),
                                       *unwrap(Contexts[Index]));
        if (!Loaded) {
          ParseError = Loaded.takeError();
          Failed = true;
          return;
        }
        Partitions[Index++] = wrap(Loaded->release());
      });
  return wrap(std::move(ParseError));
#else
  LLVMDisposeModule(ModuleRef);
  return LLVMCreateStringError("ThinLTO partition preparation requires the OHOS LLVM toolchain");
#endif
}

LLVMErrorRef LLVMKotlinWriteThinLtoBitcode(LLVMModuleRef ModuleRef, LLVMTargetMachineRef Machine, const char *Path) {
#ifdef KONAN_CPF_OHOS
  std::error_code EC;
  ToolOutputFile Output(Path, EC, sys::fs::OF_None);
  if (EC)
    return wrap(errorCodeToError(EC));
  auto &M = *unwrap(ModuleRef);
  PassBuilder PB(reinterpret_cast<TargetMachine *>(Machine));
  LoopAnalysisManager LAM;
  FunctionAnalysisManager FAM;
  CGSCCAnalysisManager CGAM;
  ModuleAnalysisManager MAM;
  PB.registerLoopAnalyses(LAM);
  PB.registerFunctionAnalyses(FAM);
  PB.registerCGSCCAnalyses(CGAM);
  PB.registerModuleAnalyses(MAM);
  PB.crossRegisterProxies(LAM, FAM, CGAM, MAM);
  ThinLTOBitcodeWriterPass(Output.os(), nullptr).run(M, MAM);
  Output.os().close();
  if (Output.os().has_error()) {
    EC = Output.os().error();
    Output.os().clear_error();
    return wrap(errorCodeToError(EC));
  }
  Output.keep();
  return LLVMErrorSuccess;
#else
  return LLVMCreateStringError("ThinLTO bitcode emission requires the OHOS LLVM toolchain");
#endif
}

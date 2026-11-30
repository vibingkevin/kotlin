// Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language
// contributors. Use of this source code is governed by the Apache 2.0 license
// that can be found in the license/LICENSE.txt file.

#include "CAPIExtensions.h"
#include "CoverageMappingC.h"

#include "KotlinPlugin.h"
#include "PassesProfileHandler.h"

#include "llvm/IR/GlobalObject.h"
#include "llvm/IR/Instructions.h"
#include "llvm/IR/Module.h"
#include "llvm/Passes/PassBuilder.h"
#include "llvm/Passes/StandardInstrumentations.h"
#include "llvm/Support/CommandLine.h"
#include "llvm/Support/Error.h"
#include "llvm/Support/PGOOptions.h"
#include "llvm/Transforms/Utils/Cloning.h"
#include "llvm/Transforms/Utils/ModuleUtils.h"
#ifdef KONAN_CPF_OHOS
#include "llvm/Support/VirtualFileSystem.h"
#endif

#include <optional>
#include <string>

#include <mutex>
#include <shared_mutex>

using namespace llvm;
using namespace llvm::kotlin;

static TargetMachine *unwrap(LLVMTargetMachineRef P) {
  return reinterpret_cast<TargetMachine *>(P);
}

void LLVMKotlinInitializeTargets() {
#define INIT_LLVM_TARGET(TargetName)                                           \
  LLVMInitialize##TargetName##TargetInfo();                                    \
  LLVMInitialize##TargetName##Target();                                        \
  LLVMInitialize##TargetName##TargetMC();

  INIT_LLVM_TARGET(AArch64)
  INIT_LLVM_TARGET(ARM)
  INIT_LLVM_TARGET(X86)

#ifdef KONAN_CPF_OHOS
  // ThinLTO summaries need to discover symbols defined in module-level assembly.
  LLVMInitializeAArch64AsmParser();
  LLVMInitializeAArch64AsmPrinter();
  LLVMInitializeX86AsmParser();
  LLVMInitializeX86AsmPrinter();
#endif

#undef INIT_LLVM_TARGET
}

void LLVMKotlinSetNoTailCall(LLVMValueRef Call) {
  unwrap<CallInst>(Call)->setTailCallKind(CallInst::TCK_NoTail);
}

int LLVMKotlinInlineCall(LLVMValueRef Call) {
  InlineFunctionInfo IFI;
  return InlineFunction(*unwrap<CallBase>(Call), IFI).isSuccess();
}

namespace {

std::shared_mutex RunPassesCommandLineMutex;

class KotlinRunPassesCommandLineHolder {
public:
  // Callers hold the exclusive lock when overriding these LLVM options.
  Error Parse(const char *SaveIRAfterPasses, const char *SaveIRDirectory) {
    unsigned OptPos = 0;
    if (SaveIRAfterPasses != nullptr) {
      if (auto Err = SetOption(OptPos++, cl::getRegisteredOptions().lookup("print-after"), SaveIRAfterPasses)) {
        return Err;
      }
    }
    if (SaveIRDirectory != nullptr) {
      if (auto Err = SetOption(OptPos++, cl::getRegisteredOptions().lookup("ir-dump-directory"), SaveIRDirectory)) {
        return Err;
      }
    }
    return Error::success();
  }

  ~KotlinRunPassesCommandLineHolder() {
    for (auto *Opt : ModifiedOptions) {
      Opt->setDefault();
    }
  }

private:
  Error SetOption(unsigned OptPos, cl::Option *Opt, StringRef Val) {
    if (Opt == nullptr) {
      return createStringError("LLVM IR dumping option is unavailable");
    }
    ModifiedOptions.push_back(Opt);
    if (Opt->getMiscFlags() & cl::MiscFlags::CommaSeparated) {
      StringRef::size_type Pos = Val.find(',');
      while (Pos != StringRef::npos) {
        auto SingleVal = Val.substr(0, Pos);
        if (Opt->addOccurrence(OptPos, Opt->ArgStr, SingleVal)) {
          return createStringError(Twine("Failed to parse value of ") +
                                   Opt->ArgStr + " :" + SingleVal);
        }
        // Erase the portion before the comma, AND the comma.
        Val = Val.substr(Pos + 1);
        // Check for another comma.
        Pos = Val.find(',');
      }
    }
    if (Opt->addOccurrence(OptPos, Opt->ArgStr, Val)) {
      return createStringError(Twine("Failed to parse value of ") +
                               Opt->ArgStr + " :" + Val);
    }
    return Error::success();
  }

  SmallVector<cl::Option *> ModifiedOptions;
};

} // namespace

static bool isProfileRoot(const GlobalObject &GO) {
  return !GO.isDeclaration() && GO.hasSection() &&
         GO.getSection().starts_with("__llvm_prf");
}

/// IRInstr → llvm.compiler.used (split-BC restores only llvm.used before LTO).
/// IRFinalize → llvm.used (ld.lld --gc-sections keeps __llvm_prf_names).
static void rootProfileGlobals(Module &M, bool ForCompilerUsed) {
  SmallVector<GlobalValue *> Roots;
  for (GlobalVariable &GV : M.globals())
    if (isProfileRoot(GV))
      Roots.push_back(&GV);
  if (Roots.empty())
    return;
  if (ForCompilerUsed)
    appendToCompilerUsed(M, Roots);
  else
    appendToUsed(M, Roots);
}

namespace {

/// Mirrors `PgoPassAction` on the Kotlin side.
enum class KotlinPGOAction { None, IRInstr, IRUse, IRFinalize };

} // namespace

static Expected<KotlinPGOAction> parsePGOAction(const char *PGOAction) {
  if (PGOAction == nullptr)
    return KotlinPGOAction::None;
  StringRef Action(PGOAction);
  if (Action == "IRInstr")
    return KotlinPGOAction::IRInstr;
  if (Action == "IRUse")
    return KotlinPGOAction::IRUse;
  if (Action == "IRFinalize")
    return KotlinPGOAction::IRFinalize;
  return createStringError(Twine("Unknown PGOAction: ") + Action +
                           " (expected IRInstr, IRUse, or IRFinalize)");
}

static Expected<std::optional<PGOOptions>> makePGOOptions(KotlinPGOAction Action,
  const char *PGOProfilePath) {
  PGOOptions::PGOAction LLVMAction;
  switch (Action) {
    case KotlinPGOAction::None:
    // IRFinalize only promotes already-instrumented globals; no PGO instrumentation.
    case KotlinPGOAction::IRFinalize:
      return std::nullopt;
    case KotlinPGOAction::IRInstr:
      LLVMAction = PGOOptions::IRInstr;
      break;
    case KotlinPGOAction::IRUse:
      LLVMAction = PGOOptions::IRUse;
      break;
  }

  std::string ProfilePath = PGOProfilePath ? PGOProfilePath : "";
  if (ProfilePath.empty())
    return createStringError("PGOProfilePath must be set when PGOAction is set");

#ifdef KONAN_CPF_OHOS
  // CPF LLVM 19 PGOOptions require a VFS; community LLVM 21 does not.
  return std::optional<PGOOptions>(PGOOptions(
      ProfilePath, "", "", "", vfs::getRealFileSystem(), LLVMAction));
#else
  return std::optional<PGOOptions>(
      PGOOptions(ProfilePath, "", "", "", LLVMAction));
#endif
}

LLVMErrorRef LLVMKotlinRunPasses(LLVMModuleRef M, const char *Passes,
                                 LLVMTargetMachineRef TM, int InlinerThreshold,
                                 LLVMKotlinPassesProfileRef *Profile,
                                 const char *SaveIRAfterPasses,
                                 const char *SaveIRDirectory,
                                 const char *PGOAction,
                                 const char *PGOProfilePath) {
  // Implementation is taken from
  // https://github.com/Kotlin/llvm-project/blob/0fa53d5183ec3c0654631d719dd6dfa7a270ca98/llvm/lib/Passes/PassBuilderBindings.cpp#L47
  TargetMachine *Machine = unwrap(TM);
  Module *Mod = unwrap(M);

  // The anchors must be live before GlobalDCE and other optimizing passes.
  retainCoverageProfileAnchors(*Mod);

  std::unique_lock Exclusive(RunPassesCommandLineMutex, std::defer_lock);
  std::shared_lock Shared(RunPassesCommandLineMutex, std::defer_lock);
  if (SaveIRAfterPasses || SaveIRDirectory)
    Exclusive.lock();
  else
    Shared.lock();
  KotlinRunPassesCommandLineHolder CommandLineHolder;
  if (auto Err = CommandLineHolder.Parse(SaveIRAfterPasses, SaveIRDirectory)) {
    return wrap(std::move(Err));
  }

  auto ActionOrErr = parsePGOAction(PGOAction);
  if (!ActionOrErr)
    return wrap(ActionOrErr.takeError());
  const KotlinPGOAction Action = *ActionOrErr;

  auto PGOOrErr = makePGOOptions(Action, PGOProfilePath);
  if (!PGOOrErr)
    return wrap(PGOOrErr.takeError());
  std::optional<PGOOptions> PGOOpt = std::move(*PGOOrErr);

  PipelineTuningOptions PTO;
  PTO.InlinerThreshold = InlinerThreshold;
  PTO.MaxDevirtIterations = 0;
#ifdef KONAN_CPF_OHOS
  // CPF LLVM adds RunRewriteStatepointsForGC to PipelineTuningOptions; upstream
  // community LLVM has no such field. This define is set only for the OHOS
  // (cpf-llvm) flavor (see libllvmext/build.gradle.kts), so the community flavor
  // built against the default host LLVM compiles without referencing it.
  PTO.RunRewriteStatepointsForGC = false;
#endif
  // PGO instrument-use attaches entry counts. Emitting the call-graph profile in
  // both the module and the LTO pipeline duplicates the "CG Profile" module flag,
  // which the verifier rejects; let the LTO pipeline emit the final one.
  if (Action == KotlinPGOAction::IRUse)
    PTO.CallGraphProfile = false;
  PassInstrumentationCallbacks PIC;
  PassBuilder PB(Machine, PTO, PGOOpt, &PIC);

  // Register all Kotlin passes.
  getKotlinPluginInfo().RegisterPassBuilderCallbacks(PB);

  LoopAnalysisManager LAM;
  FunctionAnalysisManager FAM;
  CGSCCAnalysisManager CGAM;
  ModuleAnalysisManager MAM;
  PB.registerLoopAnalyses(LAM);
  PB.registerFunctionAnalyses(FAM);
  PB.registerCGSCCAnalyses(CGAM);
  PB.registerModuleAnalyses(MAM);
  PB.crossRegisterProxies(LAM, FAM, CGAM, MAM);

  StandardInstrumentations SI(Mod->getContext(), false, false);
  SI.registerCallbacks(PIC, &MAM);

  PassesProfileHandler PPH(Profile != nullptr);
  // Putting last to make this the last callback for before* events;
  // the handler will additionally make sure its after* events are handled
  // before anything else. This makes it so the profile tracks phases only,
  // ignoring other callbacks.
  PPH.registerCallbacks(PIC);

  ModulePassManager MPM;
  if (auto Err = PB.parsePassPipeline(MPM, Passes))
    return wrap(std::move(Err));
  MPM.run(*Mod, MAM);

  if (Action == KotlinPGOAction::IRInstr ||
      Action == KotlinPGOAction::IRFinalize)
    rootProfileGlobals(*Mod, Action == KotlinPGOAction::IRInstr);

  if (Profile != nullptr) {
    *Profile = wrap(new PassesProfile(PPH.serialize()));
  }

  return LLVMErrorSuccess;
}

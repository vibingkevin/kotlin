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

#include "RemoveRedundantSafepoints.h"
#include "ThinLtoPreLink.h"
#include "../cpp/ThinLtoBackend.h"
#include "llvm/IR/Constants.h"
#include "llvm/IR/GlobalAlias.h"
#include "llvm/IR/Instructions.h"
#include "llvm/IR/IRBuilder.h"
#include "llvm/Transforms/Utils/Cloning.h"
#include "llvm/IR/Module.h"
#include "llvm/IR/Verifier.h"
#include "llvm/Passes/PassBuilder.h"
#include "llvm/Passes/PassPlugin.h"
#include "llvm/Transforms/Utils/ModuleUtils.h"
#include "llvm/Transforms/Interop/KotlinStubGenerator.h"
#include "llvm/ADT/StringSet.h"
#include <iterator>
#include "llvm/IRReader/IRReader.h"
#include "llvm/LTO/LTOBackend.h"
#include "llvm/Bitcode/BitcodeReader.h"
#include "llvm/Bitcode/BitcodeWriter.h"
#include "llvm/Support/ThreadPool.h"
#include "llvm/MC/TargetRegistry.h"
#include "llvm/Support/CommandLine.h"
#include "llvm/Support/InitLLVM.h"
#include "llvm/Support/SourceMgr.h"
#include "llvm/Support/TargetSelect.h"
#include "llvm/Support/ToolOutputFile.h"
#include "llvm/Target/TargetMachine.h"
#include "llvm/Transforms/IPO/GlobalDCE.h"
#include "llvm/Transforms/IPO/GlobalOpt.h"
#include "llvm/Transforms/IPO/Internalize.h"
#include "llvm/Transforms/IPO/SCCP.h"
#include "llvm/Transforms/IPO/ThinLTOBitcodeWriter.h"
#include "llvm/Transforms/Utils/NameAnonGlobals.h"

using namespace llvm;

static constexpr unsigned DEFAULT_LOOP_ALIGNMENT = 64;
static constexpr unsigned DEFAULT_PARTITION_COUNT = 8;

static cl::opt<std::string> Input(cl::Positional, cl::Required);
static cl::opt<std::string> Prefix("o", cl::Required);
static cl::opt<unsigned> LoopAlignment("align-loops", cl::init(DEFAULT_LOOP_ALIGNMENT));
static cl::opt<unsigned> Parts("j", cl::init(DEFAULT_PARTITION_COUNT));
static cl::opt<bool> PreserveExports("preserve-exports");
static cl::opt<std::string> CPU("cpu", cl::init("generic"));
static cl::opt<std::string> Features("features", cl::init(""));
static cl::opt<std::string> Opt("opt", cl::init("O3"));
static cl::opt<int> InlineThreshold("kotlin-inline-threshold", cl::init(-1));
static cl::opt<bool> InlineSafepoints("safepoint-inlining");
static cl::opt<bool> Stackmap("stackmap");
static cl::opt<unsigned> Expansion("safepoint-expansion", cl::init(0));
static cl::opt<std::string> ThinIndex("thinlto-index", cl::init(""));
static cl::opt<std::string> BackendPlugin("pass-plugin", cl::init(""));

template <typename Build>
static void runPipeline(Module &M, Build BuildPasses) {
  std::string Error;
  auto *Target = TargetRegistry::lookupTarget(M.getTargetTriple(), Error);
  if (!Target)
    report_fatal_error(Twine(Error), false);
  std::unique_ptr<TargetMachine> TM(Target->createTargetMachine(
      M.getTargetTriple(), CPU, Features, TargetOptions(), Reloc::PIC_));
  PipelineTuningOptions PTO;
  PTO.InlinerThreshold = InlineThreshold;
  PTO.MaxDevirtIterations = 0;
  PTO.RunRewriteStatepointsForGC = false;
  PassBuilder PB(TM.get(), PTO);
  LoopAnalysisManager LAM;
  FunctionAnalysisManager FAM;
  CGSCCAnalysisManager CGAM;
  ModuleAnalysisManager MAM;
  PB.registerModuleAnalyses(MAM);
  PB.registerCGSCCAnalyses(CGAM);
  PB.registerFunctionAnalyses(FAM);
  PB.registerLoopAnalyses(LAM);
  PB.crossRegisterProxies(LAM, FAM, CGAM, MAM);
  auto PM = BuildPasses(PB);
  PM.run(M, MAM);
}

static void initializeTargets() {
  LLVMInitializeAArch64TargetInfo();
  LLVMInitializeAArch64Target();
  LLVMInitializeAArch64TargetMC();
  LLVMInitializeAArch64AsmPrinter();
  LLVMInitializeAArch64AsmParser();
  LLVMInitializeX86TargetInfo();
  LLVMInitializeX86Target();
  LLVMInitializeX86TargetMC();
  LLVMInitializeX86AsmPrinter();
  LLVMInitializeX86AsmParser();
}

// Each worker needs its own context; LLVM IR in one context cannot be
// optimized concurrently.
static void optimizePartition(ArrayRef<char> bytes, StringRef identifier, unsigned task, OptimizationLevel level) {
  LLVMContext workerContext;
  auto loaded = parseBitcodeFile(MemoryBufferRef(StringRef(bytes.data(), bytes.size()), identifier), workerContext);
  if (!loaded) {
    report_fatal_error(Twine(toString(loaded.takeError())), false);
  }
  Module &part = **loaded;
  std::error_code EC;
  ToolOutputFile out(Prefix + std::to_string(task) + ".bc", EC, sys::fs::OF_None);
  if (EC) {
    report_fatal_error(Twine(EC.message()), false);
  }
  runPipeline(part, [&out, level](PassBuilder &PB) {
    auto PM = PB.buildThinLTOPreLinkDefaultPipeline(level);
    PM.addPass(NameAnonGlobalPass());
    PM.addPass(VerifierPass());
    PM.addPass(ThinLTOBitcodeWriterPass(out.os(), nullptr));
    return PM;
  });
  out.keep();
}

// Prepare the whole module before it is split into partitions.
static void prepareModule(Module &M) {
  if (PreserveExports) {
    runPipeline(M, [](PassBuilder &PB) { return PB.buildThinLTOPreLinkDefaultPipeline(OptimizationLevel::O3); });
  }
  llvm::kotlin::internalizeThinLtoModule(M, PreserveExports);
  runPipeline(M, [](PassBuilder &PB) {
    ModulePassManager PM;
    if (auto Err = PB.parsePassPipeline(PM, "ipsccp,globalopt,globaldce")) {
      report_fatal_error(Twine(toString(std::move(Err))), false);
    }
    return PM;
  });
  if (Stackmap && InlineSafepoints && Expansion == SAFEPOINT_EXPANSION_NATIVE) {
    llvm::kotlin::addThinLtoSafepointAlias(M);
  }
  if (Stackmap && Expansion == SAFEPOINT_EXPANSION_NATIVE) {
    runPipeline(M, llvm::kotlin::buildThinLtoReadPreparation);
    auto [Pure, Atomic] = llvm::kotlin::specializeThinLtoReads(M);
    errs() << "PURE_READ_HEAP_REF_REPLACED " << Pure << "\n";
    errs() << "ATOMIC_READ_HEAP_REF_REPLACED " << Atomic << "\n";
  }
}

static void optimizePartitions(std::unique_ptr<Module> M, OptimizationLevel level) {
  StdThreadPool pool(hardware_concurrency(Parts));
  unsigned index = 0;
  // LLVM owns the pool, scheduling and synchronization.
  auto emit = [&pool, &index, level](std::unique_ptr<Module> part) {
    SmallVector<char, 0> bytes;
    raw_svector_ostream buffer(bytes);
    WriteBitcodeToFile(*part, buffer);
    std::string identifier = part->getModuleIdentifier();
    unsigned task = index++;
    pool.async([bytes = std::move(bytes), identifier, task, level] {
      optimizePartition(bytes, identifier, task, level);
    });
  };
  llvm::kotlin::splitThinLtoModule(std::move(M), Parts, PreserveExports, [emit](std::unique_ptr<Module> part) {
    llvm::kotlin::markThinLtoPostLink(*part, InlineSafepoints, Stackmap, Expansion);
    emit(std::move(part));
  });
  pool.wait();
}

int main(int argc, char **argv) {
  InitLLVM Init(argc, argv);
  cl::ParseCommandLineOptions(argc, argv);
  if (!Parts || Expansion > SAFEPOINT_EXPANSION_CRT_NO_FASTPATH) {
    report_fatal_error("invalid partition count or safepoint expansion", false);
  }
  initializeTargets();
  LLVMContext Context;
  SMDiagnostic Diagnostic;
  auto M = parseIRFile(Input, Diagnostic, Context);
  if (!M) {
    Diagnostic.print(argv[0], errs());
    return 1;
  }
  if (!ThinIndex.empty()) {
    std::string pipeline = Opt == "O3" ? "" : "thinlto<" + Opt.getValue() + ">";
    runThinLtoBackend(*M, ThinIndex.getValue(), CPU.getValue(), Features.getValue(), LoopAlignment,
                      BackendPlugin.getValue(), pipeline, Prefix.getValue());
    return 0;
  }
  OptimizationLevel level =
      Opt == "Os" ? OptimizationLevel::Os : Opt == "Oz" ? OptimizationLevel::Oz : OptimizationLevel::O3;
  prepareModule(*M);
  optimizePartitions(std::move(M), level);
  return 0;
}

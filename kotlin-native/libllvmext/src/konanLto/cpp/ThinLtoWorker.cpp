// Copyright (C) 2026 Eazytec Co., Ltd. All rights reserved.
// SPDX-License-Identifier: Apache-2.0

#include "ThinLtoBackend.h"
#include "llvm/IRReader/IRReader.h"
#include "llvm/Support/CommandLine.h"
#include "llvm/Support/InitLLVM.h"
#include "llvm/Support/SourceMgr.h"
#include "llvm/Support/TargetSelect.h"

using namespace llvm;

static constexpr unsigned DEFAULT_LOOP_ALIGNMENT = 64;

static cl::opt<std::string> Input(cl::Positional, cl::Required);
static cl::opt<std::string> Output("o", cl::Required);
static cl::opt<std::string> Index("thinlto-index", cl::Required);
static cl::opt<std::string> Plugin("pass-plugin", cl::Required);
static cl::opt<std::string> CPU("cpu", cl::init("generic"));
static cl::opt<std::string> Features("features", cl::init(""));
static cl::opt<std::string> BackendPipeline("backend-pipeline", cl::init(""));
static cl::opt<unsigned> LoopAlignment("align-loops", cl::init(DEFAULT_LOOP_ALIGNMENT));

int main(int argc, char **argv) {
  InitLLVM Init(argc, argv);
  cl::ParseCommandLineOptions(argc, argv);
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
  LLVMContext Context;
  SMDiagnostic Diagnostic;
  auto M = parseIRFile(Input, Diagnostic, Context);
  if (!M) {
    Diagnostic.print(argv[0], errs());
    return 1;
  }
  runThinLtoBackend(*M, Index.getValue(), CPU.getValue(), Features.getValue(), LoopAlignment, Plugin.getValue(),
                    BackendPipeline.getValue(), Output.getValue());
}

// Copyright (C) 2026 Eazytec Co., Ltd. All rights reserved.
// SPDX-License-Identifier: Apache-2.0

#pragma once

#include "llvm/Bitcode/BitcodeReader.h"
#include "llvm/IR/Module.h"
#include "llvm/LTO/LTOBackend.h"

using namespace llvm;

// Inline capacity for the target feature list; typical CPU feature strings are shorter.
inline constexpr unsigned TARGET_FEATURE_BATCH = 8;
// Same backend optimization level as lld's ThinLTO pipeline (-O3).
inline constexpr unsigned BACKEND_OPT_LEVEL = 3;

// The same LLVM backend as lld, with lld's per-module import/export decisions.
// An empty pipeline keeps lld's default -O3 ThinLTO pipeline; size builds pass e.g. "thinlto<Oz>".
inline void runThinLtoBackend(Module &module, StringRef indexFile, StringRef cpu, StringRef features,
                              unsigned loopAlignment, StringRef plugin, StringRef pipeline, StringRef output) {
  ExitOnError Exit;
  auto Index = Exit(getModuleSummaryIndexForFile(indexFile));
  FunctionImporter::ImportMapTy Imports;
  if (!lto::initImportList(module, *Index, Imports))
    report_fatal_error("cannot initialize ThinLTO imports", false);
  StringMap<GVSummaryMapTy> Defined;
  Index->collectDefinedGVSummariesPerModule(Defined);
  lto::Config Config;
  Config.CPU = cpu.str();
  SmallVector<StringRef, TARGET_FEATURE_BATCH> TargetFeatures;
  features.split(TargetFeatures, ',', -1, false);
  for (StringRef Feature : TargetFeatures)
    Config.MAttrs.push_back(Feature.str());
  Config.OptLevel = BACKEND_OPT_LEVEL;
  // Same as lld's --lto-newpm-passes.
  Config.OptPipeline = pipeline.str();
  Config.CGOptLevel = CodeGenOptLevel::Aggressive;
  Config.VisibilityScheme = lto::Config::ELF;
  Config.RelocModel = Reloc::PIC_;
  // Match lld: OHOS runtime initializers must use ELF init arrays.
  Config.Options.UseInitArray = true;
  Config.Options.LoopAlignment = loopAlignment;
  if (!plugin.empty())
    Config.PassPlugins.push_back(plugin.str());
  std::error_code EC;
  auto Stream = std::make_unique<raw_fd_ostream>(output, EC, sys::fs::OF_None);
  if (EC)
    report_fatal_error(Twine(EC.message()), false);
  auto AddStream = [&](unsigned, const Twine &) -> Expected<std::unique_ptr<CachedFileStream>> {
    return std::make_unique<CachedFileStream>(std::move(Stream));
  };
  Exit(lto::thinBackend(Config, 0, AddStream, module, *Index, Imports, Defined[module.getModuleIdentifier()],
                        nullptr));
}

// Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language
// contributors. Use of this source code is governed by the Apache 2.0 license
// that can be found in the license/LICENSE.txt file.

#include "KotlinPlugin.h"

#ifdef KOTLIN_THINLTO_BACKEND_PLUGIN
#include "Passes/ThinLtoBackendPasses.h"

llvm::PassPluginLibraryInfo getKotlinPluginInfo() {
  return {LLVM_PLUGIN_API_VERSION, "KotlinThinLTO", LLVM_VERSION_STRING,
          registerKotlinThinLtoPasses};
}

#else
#ifdef KONAN_CPF_OHOS
#include "ThinLtoPreLink.h"
#endif

#include "Passes/HideSymbols.h"
#include "Passes/PrepareStackProtector.h"
#include "Passes/PrepareThreadSanitizer.h"

#include "llvm/Passes/PassBuilder.h"
#include "llvm/Support/Error.h"
#include "llvm/Support/ErrorHandling.h"
#include "llvm/Support/FormatVariadic.h"

#include <optional>

using namespace llvm;
using namespace llvm::kotlin;

static Expected<SspMode> ParseSspModePassOptions(StringRef Params) {
  if (Params.empty()) {
    return SspMode::Default;
  }
  if (Params == "strong") {
    return SspMode::Strong;
  }
  if (Params == "req") {
    return SspMode::Req;
  }
  return make_error<StringError>(
      formatv("invalid kotlin-ssp pass parameter '{0}'", Params).str(),
      inconvertibleErrorCode());
}

static bool parsePass(StringRef Name, StringRef PassName) {
  return Name == PassName;
}

template <typename F>
static auto parsePass(StringRef Name, StringRef PassName, F &&Parser)
    -> std::optional<typename decltype(Parser(StringRef{}))::value_type> {
  if (!PassBuilder::checkParametrizedPassName(Name, PassName)) {
    return std::nullopt;
  }
  auto Param =
      PassBuilder::parsePassParameters(std::forward<F>(Parser), Name, PassName);
  if (auto E = Param.takeError()) {
#if LLVM_VERSION_MAJOR < 21
    // Invalid pass options are usage errors, not internal compiler crashes.
    report_fatal_error(std::move(E), /*gen_crash_diag=*/false);
#else
    reportFatalUsageError(std::move(E));
#endif
  }
  return std::make_optional(std::move(*Param));
}

#ifdef KONAN_CPF_OHOS
namespace {
struct ThinLtoInternalizePass : PassInfoMixin<ThinLtoInternalizePass> {
  bool PreserveExports;
  PreservedAnalyses run(Module &M, ModuleAnalysisManager &) {
    internalizeThinLtoModule(M, PreserveExports);
    return PreservedAnalyses::none();
  }
};
struct ThinLtoSafepointAliasPass : PassInfoMixin<ThinLtoSafepointAliasPass> {
  PreservedAnalyses run(Module &M, ModuleAnalysisManager &) {
    addThinLtoSafepointAlias(M);
    return PreservedAnalyses::none();
  }
};
struct ThinLtoSpecializeReadsPass : PassInfoMixin<ThinLtoSpecializeReadsPass> {
  PreservedAnalyses run(Module &M, ModuleAnalysisManager &) {
    const auto [Reads, AtomicReads] = specializeThinLtoReads(M);
    return Reads || AtomicReads ? PreservedAnalyses::none() : PreservedAnalyses::all();
  }
};
struct ThinLtoPostLinkFlagPass : PassInfoMixin<ThinLtoPostLinkFlagPass> {
  unsigned Expansion;
  bool Inline;
  bool Stackmap;
  PreservedAnalyses run(Module &M, ModuleAnalysisManager &) {
    markThinLtoPostLink(M, Inline, Stackmap, Expansion);
    return PreservedAnalyses::none();
  }
};

constexpr unsigned MaxSafepointExpansionMode = 3;
constexpr unsigned DecimalRadix = 10;
// Two flag digits: inline and stackmap.
constexpr size_t PostLinkFlagCount = 2;

// Parses the `<expansion;<inline><stackmap>>` parameters of kotlin-thinlto-postlink-flags.
bool parseThinLtoPostLinkFlags(StringRef Name, ThinLtoPostLinkFlagPass &Pass) {
  auto Params = Name.drop_front(StringRef("kotlin-thinlto-postlink-flags<").size()).drop_back();
  auto [ExpansionText, Flags] = Params.split(';');
  if (ExpansionText.getAsInteger(DecimalRadix, Pass.Expansion) || Pass.Expansion > MaxSafepointExpansionMode ||
      Flags.size() != PostLinkFlagCount || Flags.find_first_not_of("01") != StringRef::npos) {
    return false;
  }
  Pass.Inline = Flags[0] == '1';
  Pass.Stackmap = Flags[1] == '1';
  return true;
}

bool parseThinLtoPipeline(PassBuilder &PB, StringRef Name, ModulePassManager &PM) {
  if (Name == "kotlin-thinlto-internalize" || Name == "kotlin-thinlto-internalize<preserve-exports>") {
    ThinLtoInternalizePass Pass;
    Pass.PreserveExports = Name.ends_with("<preserve-exports>");
    PM.addPass(std::move(Pass));
    return true;
  }
  if (Name == "kotlin-thinlto-safepoint-alias") {
    PM.addPass(ThinLtoSafepointAliasPass());
    return true;
  }
  if (Name == "kotlin-thinlto-prepare-reads") {
    PM.addPass(buildThinLtoReadPreparation(PB));
    PM.addPass(ThinLtoSpecializeReadsPass());
    return true;
  }
  if (!PassBuilder::checkParametrizedPassName(Name, "kotlin-thinlto-postlink-flags")) {
    return false;
  }
  ThinLtoPostLinkFlagPass Pass;
  if (!parseThinLtoPostLinkFlags(Name, Pass)) {
    return false;
  }
  PM.addPass(std::move(Pass));
  return true;
}

void registerThinLtoPipelineParsing(PassBuilder &PB) {
  PB.registerPipelineParsingCallback(
      [&PB](StringRef Name, ModulePassManager &PM, ArrayRef<PassBuilder::PipelineElement>) {
        return parseThinLtoPipeline(PB, Name, PM);
      });
}
} // namespace
#endif

PassPluginLibraryInfo getKotlinPluginInfo() {
  return {LLVM_PLUGIN_API_VERSION, "Kotlin", LLVM_VERSION_STRING,
          [](PassBuilder &PB) {
#ifdef KONAN_CPF_OHOS
            registerThinLtoPipelineParsing(PB);
#endif
            PB.registerPipelineParsingCallback(
                [](StringRef Name, ModulePassManager &PM,
                   ArrayRef<PassBuilder::PipelineElement>) {
                  if (parsePass(Name, "kotlin-hide-symbols")) {
                    PM.addPass(HideSymbolsPass());
                    return true;
                  }
                  return false;
                });
            PB.registerPipelineParsingCallback(
                [](StringRef Name, FunctionPassManager &PM,
                   ArrayRef<PassBuilder::PipelineElement>) {
                  if (parsePass(Name, "kotlin-tsan")) {
                    PM.addPass(PrepareThreadSanitizerPass());
                    return true;
                  }
                  if (auto Param = parsePass(Name, "kotlin-ssp",
                                             ParseSspModePassOptions)) {
                    PM.addPass(PrepareStackProtectorPass(*Param));
                    return true;
                  }
                  return false;
                });
          }};
}

#endif // KOTLIN_THINLTO_BACKEND_PLUGIN

#ifdef KOTLIN_THINLTO_LINKER
extern "C" __declspec(dllexport) llvm::PassPluginLibraryInfo konanGetThinLtoPassPluginInfo() {
  return getKotlinPluginInfo();
}
#elif defined(KOTLIN_THINLTO_BACKEND_PLUGIN) || !defined(LLVM_KOTLIN_LINK_INTO_TOOLS)
extern "C" LLVM_ATTRIBUTE_WEAK llvm::PassPluginLibraryInfo llvmGetPassPluginInfo() {
  return getKotlinPluginInfo();
}
#endif

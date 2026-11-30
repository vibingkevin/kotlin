#!/bin/bash
# Copyright (C) 2026 Eazytec Co., Ltd. All rights reserved.
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
# http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.
#
# Builds the ThinLTO backend worker and late pass plugin against OHOS LLVM.
# Usage: build.sh <llvm-home> <output-dir> [Linux host sysroot | --plugin-only]
# --plugin-only skips the worker. A Linux host sysroot is accepted and ignored:
# the worker links libLLVM.so instead of the mismatched static archives.
set -euo pipefail
L=${1:?llvm home}
OUT=${2:?output dir}
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
S=$ROOT/src
mkdir -p "$OUT/obj"
SDK=()
if [[ "$(uname)" == Darwin ]]; then
  SDK=(-isysroot "$(xcrun --show-sdk-path)")
fi
CXX=("$L/bin/clang++" ${SDK[@]+"${SDK[@]}"} $("$L/bin/llvm-config" --cxxflags) -O2 -DNDEBUG -DKONAN_CPF_OHOS=1 -Wall -Werror -fPIC -DLLVM_KOTLIN_LINK_INTO_TOOLS=1 \
  -I"$S/main/include" -I"$S/konanLto/cpp" -I"$S/main/cpp")
LINK=("$L/bin/clang++" ${SDK[@]+"${SDK[@]}"} -stdlib=libc++)
if [[ "$(uname)" == Darwin ]]; then
  LINK+=(-Wl,-dead_strip -Wl,-export_dynamic "-Wl,-rpath,$L/lib")
else
  HOST_TRIPLE=$("$L/bin/clang++" -print-target-triple)
  # cpf-llvm dev-24 static archives contain members the system GNU ld rejects
  # with "file format not recognized". Link with the lld shipped beside clang.
  LINK+=(--ld-path="$L/bin/ld.lld" -Wl,--gc-sections -Wl,--export-dynamic "-Wl,-rpath,$L/lib" "-Wl,-rpath,$L/lib/$HOST_TRIPLE")
fi

if [[ "${3:-}" != --plugin-only ]]; then
  "${CXX[@]}" -c "$S/konanLto/cpp/ThinLtoWorker.cpp" -o "$OUT/obj/worker.o"
  if [[ "$(uname)" == Darwin ]]; then
    SYSTEM_LIBS=()
    for lib in $("$L/bin/llvm-config" --link-static --system-libs); do
      SYSTEM_LIBS+=("$lib")
    done
    "${LINK[@]}" "$OUT/obj/worker.o" -o "$OUT/konan-lto" -L"$L/lib" \
      $("$L/bin/llvm-config" --link-static --libs core irreader lto passes aarch64codegen aarch64asmparser x86codegen x86asmparser) \
      ${SYSTEM_LIBS[@]+"${SYSTEM_LIBS[@]}"}
  else
    # cpf-llvm's libLLVM*.a are still built by clang 15.0.4 (libc++ ABI v15004).
    # This script compiles the worker with the package clang 19.1.4 headers
    # (nn190104). Statically linking those archives corrupts the heap inside
    # lto::thinBackend. libLLVM.so is the matching 19.1.4 library.
    "${LINK[@]}" "$OUT/obj/worker.o" -o "$OUT/konan-lto" -L"$L/lib" -lLLVM \
      $("$L/bin/llvm-config" --system-libs)
  fi
fi

"${CXX[@]}" -c "$S/main/cpp/RemoveRedundantSafepoints.cpp" -o "$OUT/obj/safepoints.o"
"${CXX[@]}" -DKOTLIN_THINLTO_BACKEND_PLUGIN=1 -c "$S/main/cpp/KotlinPlugin.cpp" -o "$OUT/plugin.o"
# The late passes use the LLVM instance already loaded by lld.
PLUGIN_OBJECTS=("$OUT/plugin.o" "$OUT/obj/safepoints.o")
if [[ "$(uname)" == Darwin ]]; then
  # Prefer lld's symbols and use the matching LLVM dylib for symbols omitted
  # by the static link of lld itself.
  "${LINK[@]}" -dynamiclib -Wl,-flat_namespace,-undefined,dynamic_lookup \
    "${PLUGIN_OBJECTS[@]}" -L"$L/lib" -lLLVM -o "$OUT/libKotlinThinLTO.dylib"
else
  "${LINK[@]}" -shared "${PLUGIN_OBJECTS[@]}" -o "$OUT/libKotlinThinLTO.so"
fi

#!/usr/bin/env bash
# Copyright (C) 2026 Eazytec Co., Ltd. All rights reserved.
# SPDX-License-Identifier: Apache-2.0

# Build the IR fixture driver next to the pass plugin for the Python regression tests.
set -euo pipefail
llvm=${1:?OHOS LLVM home}
output=${2:?output directory}
source_dir=$(cd "$(dirname "$0")/../.." && pwd)
mkdir -p "$output"

if [[ "$(uname)" == Darwin ]]; then
  set -- -isysroot "$(xcrun --show-sdk-path)"
  llvm_libs=$("$llvm/bin/llvm-config" --link-static --libs core irreader lto passes aarch64codegen aarch64asmparser x86codegen x86asmparser --system-libs)
else
  # The driver also needs the host libc++ from the compiler's target directory.
  runtime=$("$llvm/bin/clang++" -print-file-name=libc++.so)
  set -- --ld-path="$llvm/bin/ld.lld" "-Wl,-rpath,$(dirname "$runtime")"
  # CPF LLVM ships the monolithic shared library on Linux.
  llvm_libs=-lLLVM
fi

"$llvm/bin/clang++" "$@" $("$llvm/bin/llvm-config" --cxxflags) \
  -O2 -DNDEBUG -DKONAN_CPF_OHOS=1 -I"$source_dir/main/include" \
  "$source_dir/konanLto/test/ThinLtoTestDriver.cpp" "$source_dir/main/cpp/ThinLtoPreLink.cpp" \
  -L"$llvm/lib" "-Wl,-rpath,$llvm/lib" \
  $llvm_libs \
  -o "$output/thinlto-test-driver"

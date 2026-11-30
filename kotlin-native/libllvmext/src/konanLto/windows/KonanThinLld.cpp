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

#include "lld/Common/Driver.h"
#include "llvm/Support/InitLLVM.h"

LLD_HAS_DRIVER(elf)

int main(int argc, char **argv) {
    llvm::InitLLVM llvmRuntime(argc, argv);
    // Exit immediately and keep the normal diagnostic streams.
    const bool linked = lld::elf::link(
        llvm::ArrayRef<const char *>(argv, argc),
        llvm::outs(), llvm::errs(), true, false);
    if (linked) {
        return 0;
    }
    return 1;
}

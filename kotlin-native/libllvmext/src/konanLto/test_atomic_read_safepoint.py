#!/usr/bin/env python3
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
from pathlib import Path
import re
import subprocess
import tempfile
import unittest
import sys
tool = Path(sys.argv[1]).resolve()
L = Path(sys.argv[2]).resolve() / 'bin'
plugin = tool.parent / ('libKotlinThinLTO.dylib' if sys.platform == 'darwin' else 'libKotlinThinLTO.so')
del sys.argv[1:3]

class SafepointTest(unittest.TestCase):

    def test_loop_poll_survives_plain_read_specialization(self):
        with tempfile.TemporaryDirectory() as folder:
            p = Path(folder)
            (p / 'input.ll').write_text('''target triple = "aarch64-unknown-linux-ohos"
target datalayout = "e-m:e-i8:8:32-i16:16:32-i64:64-i128:128-n32:64-S128-Fn32"
@action = internal global ptr null
@Kotlin_mm_safePointActionAddr = constant ptr @action
@llvm.used = appending global [4 x ptr] [ptr @ReadVolatileHeapRef, ptr @action, ptr @Kotlin_mm_safePointActionAddr, ptr @set_action], section "llvm.metadata"
define void @set_action(ptr %v) {
 store atomic ptr %v, ptr @action monotonic, align 8
 ret void
}
define ptr @ReadVolatileHeapRef(ptr %address, ptr %owner) {
 %v = load atomic ptr, ptr %address seq_cst, align 8
 ret ptr %v
}
declare ptr addrspace(1) @ReadVolatileHeapRefStub(ptr addrspace(1), ptr addrspace(1))
declare void @Kotlin_mm_safePointWhileLoopBodyStub()
define ptr addrspace(1) @main(ptr addrspace(1) %address, ptr addrspace(1) %owner, i32 %n) gc "kotlin-native" {
entry:
 br label %loop
loop:
 %i = phi i32 [0, %entry], [%next, %loop]
 %v = call ptr addrspace(1) @ReadVolatileHeapRefStub(ptr addrspace(1) %address, ptr addrspace(1) %owner)
 call void @Kotlin_mm_safePointWhileLoopBodyStub()
 %next = add i32 %i, 1
 %done = icmp eq i32 %next, %n
 br i1 %done, label %exit, label %loop
exit:
 ret ptr addrspace(1) %v
}
''')
            result = subprocess.run([str(tool), str(p / 'input.ll'), '-o=' + str(p / 'part.'), '-j=1', '-stackmap', '-safepoint-inlining', '-safepoint-expansion=1'], text=True, capture_output=True)
            self.assertEqual(result.returncode, 0, result.stderr)
            self.assertRegex(result.stderr, 'ATOMIC_READ_HEAP_REF_REPLACED [1-9]')
            result = subprocess.run([str(L / 'opt'), '-load-pass-plugin=' + str(plugin), '-passes=thinlto<O3>', '-S', str(p / 'part.0.bc'), '-o', str(p / 'final.ll')], text=True, capture_output=True)
            self.assertEqual(result.returncode, 0, result.stderr)
            text = (p / 'final.ll').read_text()
            body = re.search('^define[^\\n]*@main\\([^\\n]*\\{\\n.*?^}', text, re.M | re.S)
            self.assertIsNotNone(body, text)
            body = body[0]
            self.assertNotIn('@ReadVolatileHeapRefStub(', body)
            self.assertRegex(body, r'load atomic ptr addrspace\(1\).*seq_cst')
            self.assertIn('@slowPathStub', body)
            self.assertIn('llvm.experimental.gc.statepoint', body)
if __name__ == '__main__':
    unittest.main()

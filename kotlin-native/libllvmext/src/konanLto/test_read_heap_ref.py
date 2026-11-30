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
del sys.argv[1:3]

class TargetedReadTests(unittest.TestCase):

    def run_case(self, body='  %v = load ptr, ptr %address, align 8\n  ret ptr %v', linkage='', flags='', stackmap=True, tail='', bundle='', pointer_space=1, expected=True, raw_space=0, gc_caller=True, expansion=1, weak_stub=False, runtime_cc="", stub_cc="", runtime_gc="", extra_defs="", runtime_attrs="", caller_attrs=""):
        with tempfile.TemporaryDirectory() as tmp:
            p = Path(tmp)
            ty = f'ptr addrspace({pointer_space})' if pointer_space else 'ptr'
            used = '@llvm.used = appending global [1 x ptr] [ptr @ReadHeapRef], section "llvm.metadata"'
            raw = 'ptr' if raw_space == 0 else f'ptr addrspace({raw_space})'
            body = body.replace('load ptr, ptr %address', f'load {raw}, {raw} %address').replace('ret ptr %v', f'ret {raw} %v')
            gc = ' gc "kotlin-native"' if gc_caller else ''
            stub_linkage = 'extern_weak ' if weak_stub else ''
            text = f'''target triple = "aarch64-unknown-linux-ohos"
target datalayout = "e-m:e-i8:8:32-i16:16:32-i64:64-i128:128-n32:64-S128-Fn32"
{used}
define {linkage}{runtime_cc}{raw} @ReadHeapRef({raw} %address, {raw} %owner) {runtime_attrs}{runtime_gc} {{
{body}
}}
declare {stub_linkage}{stub_cc}{ty} @ReadHeapRefStub({ty}, {ty})
declare void @barrier()
define {ty} @main({ty} %address, {ty} %owner){caller_attrs}{gc} {{
  %result = {tail}call {stub_cc}{ty} @ReadHeapRefStub({ty} %address, {ty} %owner){bundle}
  ret {ty} %result
}}
{flags}
{extra_defs}
'''
            (p / 'input.ll').write_text(text)
            cmd = [str(tool), str(p / 'input.ll'), '-o=' + str(p / 'part.'), '-j=2', '-opt=O3', '-safepoint-expansion=' + str(expansion)] + (['-stackmap'] if stackmap else [])
            result = subprocess.run(cmd, text=True, capture_output=True)
            self.assertEqual(result.returncode, 0, result.stderr)
            m = re.search('PURE_READ_HEAP_REF_REPLACED (\\d+)', result.stderr)
            self.assertEqual(bool(m and int(m[1]) > 0), expected, result.stderr)
            parts = '\n'.join((subprocess.check_output([str(L / 'llvm-dis'), str(p / f'part.{i}.bc'), '-o', '-'], text=True) for i in range(2)))
            calls = re.findall('(?:tail )?call .*?@ReadHeapRefStub\\(', parts)
            self.assertEqual(not calls, expected, parts)

    def test_plain_load(self):
        self.run_case()

    def test_volatile_load_keeps_trampoline(self):
        self.run_case(body='  %v = load volatile ptr, ptr %address, align 8\n  ret ptr %v', expected=False)

    def test_atomic_load_keeps_trampoline(self):
        self.run_case(body='  %v = load atomic ptr, ptr %address monotonic, align 8\n  ret ptr %v', expected=False)

    def test_barrier_call_keeps_trampoline(self):
        self.run_case(body='  call void @barrier()\n  %v = load ptr, ptr %address, align 8\n  ret ptr %v', expected=False)

    def test_weak_runtime_keeps_trampoline(self):
        self.run_case(linkage='weak ', expected=False)

    def test_semantic_interposition_keeps_trampoline(self):
        self.run_case(flags='!llvm.module.flags = !{!0}\n!0 = !{i32 1, !"SemanticInterposition", i32 1}', expected=False)

    def test_no_stackmap_keeps_trampoline(self):
        self.run_case(stackmap=False, expected=False)

    def test_other_address_space_keeps_trampoline(self):
        self.run_case(pointer_space=0, expected=False)

    def test_musttail_keeps_trampoline(self):
        self.run_case(tail='musttail ', expected=False)

    def test_operand_bundle_keeps_trampoline(self):
        self.run_case(bundle=' [ "deopt"(i32 1) ]', expected=False)

    def test_other_raw_address_space_keeps_trampoline(self):
        self.run_case(raw_space=2, expected=False)

    def test_non_managed_caller_keeps_trampoline(self):
        self.run_case(gc_caller=False, expected=False)

    def test_crt_mode_keeps_trampoline(self):
        self.run_case(expansion=2, expected=False)

    def test_runtime_switch_keeps_trampoline(self):
        self.run_case(expansion=0, expected=False)

    def test_weak_stub_keeps_trampoline(self):
        self.run_case(weak_stub=True, expected=False)

    def test_default_applies_targeted_read(self):
        self.run_case()
    def test_other_load_address_keeps_trampoline(self):
        self.run_case(body='  %v = load ptr, ptr %owner, align 8\n  ret ptr %v', expected=False)

    def test_runtime_calling_convention_keeps_trampoline(self):
        self.run_case(runtime_cc='fastcc ', expected=False)

    def test_stub_calling_convention_keeps_trampoline(self):
        self.run_case(stub_cc='fastcc ', expected=False)

    def test_managed_runtime_keeps_trampoline(self):
        self.run_case(runtime_gc=' gc "kotlin-native"', expected=False)

    def test_alwaysinline_wrapper_is_simplified(self):
        self.run_case(body='  %v = call ptr @read_impl(ptr %address)\n  ret ptr %v',
                      extra_defs='define internal ptr @read_impl(ptr %a) alwaysinline { %v = load ptr, ptr %a\n ret ptr %v }')

    def test_non_alwaysinline_helper_is_not_expanded(self):
        self.run_case(body='  %v = call ptr @read_impl(ptr %address)\n  ret ptr %v',
                      extra_defs='define internal ptr @read_impl(ptr %a) { %v = load ptr, ptr %a\n ret ptr %v }', expected=False)

    def test_noinline_helper_is_not_expanded(self):
        self.run_case(body='  %v = call ptr @read_impl(ptr %address)\n  ret ptr %v',
                      extra_defs='define internal ptr @read_impl(ptr %a) noinline { %v = load ptr, ptr %a\n ret ptr %v }', expected=False)

    def test_atomic_wrapper_keeps_trampoline(self):
        self.run_case(body='  %v = call ptr @read_impl(ptr %address)\n  ret ptr %v',
                      extra_defs='define internal ptr @read_impl(ptr %a) alwaysinline { %v = load atomic ptr, ptr %a monotonic, align 8\n ret ptr %v }', expected=False)

    def test_read_noinline_is_preserved(self):
        self.run_case(runtime_attrs='noinline', expected=False)

    def test_read_instrumentation_is_preserved(self):
        self.run_case(runtime_attrs='"instrument-function-entry"="mcount"', expected=False)

    def test_read_sanitizer_is_preserved(self):
        for attr in ['sanitize_address', 'sanitize_thread', 'sanitize_memory', 'sanitize_hwaddress', 'sanitize_memtag', 'sanitize_numerical_stability']:
            with self.subTest(attr=attr):
                self.run_case(runtime_attrs=attr, expected=False)

    def test_caller_sanitizer_keeps_trampoline(self):
        self.run_case(caller_attrs=' sanitize_address', expected=False)

    def test_noinline_caller_can_still_use_plain_read(self):
        self.run_case(caller_attrs=' noinline')

    def test_inline_budget_is_bounded(self):
        definitions = []
        for i in range(10):
            body = f'%v = call ptr @impl{i+1}(ptr %a)\n ret ptr %v' if i < 9 else '%v = load ptr, ptr %a\n ret ptr %v'
            definitions.append(f'define internal ptr @impl{i}(ptr %a) alwaysinline {{ {body} }}')
        self.run_case(body='  %v = call ptr @impl0(ptr %address)\n  ret ptr %v', extra_defs='\n'.join(definitions), expected=False)

    def test_untargeted_module_matches_baseline(self):
        with tempfile.TemporaryDirectory() as tmp:
            p = Path(tmp)
            (p / 'input.ll').write_text('''target triple = "aarch64-unknown-linux-ohos"
define i32 @leaf(i32 %x) { %v = mul i32 %x, 7
 ret i32 %v }
define i32 @main(i32 %x) { %v = call i32 @leaf(i32 %x)
 ret i32 %v }
''')
            result = subprocess.run([str(tool), str(p / 'input.ll'), '-o='+str(p / 'part.'), '-j=1', '-stackmap', '-safepoint-expansion=1'], text=True, capture_output=True)
            self.assertEqual(result.returncode, 0, result.stderr)
            text = subprocess.check_output([str(L/'llvm-dis'), str(p/'part.0.bc'), '-o', '-'], text=True)
            import os
            baseline = os.environ.get('BASELINE_KONAN_LTO')
            if not baseline:
                self.skipTest('Set BASELINE_KONAN_LTO to check untouched-module compatibility')
            result = subprocess.run([baseline, str(p/'input.ll'), '-o='+str(p/'baseline.'), '-j=1', '-stackmap', '-safepoint-expansion=1'], text=True, capture_output=True)
            self.assertEqual(result.returncode, 0, result.stderr)
            self.assertEqual((p/'part.0.bc').read_bytes(), (p/'baseline.0.bc').read_bytes())

if __name__ == '__main__':
    unittest.main()

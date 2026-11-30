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
"""Real LLVM tests: test_pipeline.py <thinlto-test-driver> <llvm-home>.

Build the fixture with test/build-driver.sh in the linker plugin directory.
"""
import pathlib
import subprocess
import sys
import tempfile
import unittest

TOOL = pathlib.Path(sys.argv[1]).resolve()
LLVM = pathlib.Path(sys.argv[2]).resolve() / 'bin'
if sys.platform == 'win32':
    PLUGIN = TOOL.with_name('KotlinThinLTO.dll')
    LLD = TOOL.with_name('konan-thin-lld.exe')
else:
    PLUGIN = TOOL.with_name('libKotlinThinLTO.dylib' if sys.platform == 'darwin' else 'libKotlinThinLTO.so')
    LLD = LLVM / 'ld.lld'
del sys.argv[1:3]
HEADER = '''target datalayout = "e-m:e-i8:8:32-i16:16:32-i64:64-i128:128-n32:64-S128"
target triple = "aarch64-unknown-linux-ohos"
'''


class PipelineTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(prefix='thin lto ')
        self.addCleanup(self.temp.cleanup)
        self.root = pathlib.Path(self.temp.name)

    def tool(self, *args):
        result = subprocess.run([str(a) for a in args], cwd=self.root, text=True,
                                stdout=subprocess.PIPE, stderr=subprocess.PIPE)
        self.assertEqual(result.returncode, 0, f'{args}\n{result.stderr}')
        self.last_output = result.stderr + result.stdout
        return result.stdout

    def prepare(self, ir, parts=4, extra_flags=()):
        (self.root / 'input.ll').write_text(HEADER + ir)
        self.tool(TOOL, 'input.ll', '-o=part_', f'-j={parts}', '-stackmap', *extra_flags)
        objects = [f'part_{i}.bc' for i in range(parts)]
        for obj in objects:
            self.tool(LLVM / 'opt', '-passes=verify', '-disable-output', obj)
        return objects

    def link(self, objects, plugin=True, extra_flags=()):
        out = 'with.so' if plugin else 'without.so'
        flags = [f'--load-pass-plugin={PLUGIN}'] if plugin else []
        self.tool(LLD, '-shared', '--thinlto-jobs=2', *flags, *extra_flags, *objects, '-o', out)
        return out

    def test_x64_prelink_and_backend(self):
        (self.root / 'input.ll').write_text(
            'target datalayout = "e-m:e-p270:32:32-p271:32:32-p272:64:64-i64:64-i128:128-f80:128-n8:16:32:64-S128"\n'
            'target triple = "x86_64-unknown-linux-ohos"\n'
            '@llvm.used = appending global [1 x ptr] [ptr @entry], section "llvm.metadata"\n'
            'define i32 @entry() { ret i32 42 }\n'
        )
        self.tool(TOOL, 'input.ll', '-cpu=x86-64', '-o=part_', '-j=2')
        flags = ['--plugin-opt=mcpu=x86-64', '--mllvm=-align-loops=64']
        objects = ['part_0.bc', 'part_1.bc']
        if sys.platform == 'win32':
            response = self.root / 'objects.rsp'
            response.write_text('\n'.join(f'"{self.root / obj}"' for obj in objects), encoding='utf-8')
            objects = ['@objects.rsp']
            flags += ['--rsp-quoting=windows']
        output = self.link(objects, extra_flags=flags)
        self.assertIn('EM_X86_64', self.tool(LLVM / 'llvm-readobj', '--file-headers', output))
        self.assertIn(' entry', self.tool(LLVM / 'llvm-nm', '--dynamic', '--defined-only', output))

    def test_x64_splits_into_requested_partitions(self):
        # The same in-process split serves every OHOS target, so x86_64 honors a partition count too.
        functions = ''.join(f'define i32 @f{i}(i32 %x) {{ %r = add i32 %x, {i}\n ret i32 %r }}\n' for i in range(8))
        (self.root / 'input.ll').write_text(
            'target datalayout = "e-m:e-p270:32:32-p271:32:32-p272:64:64-i64:64-i128:128-f80:128-n8:16:32:64-S128"\n'
            'target triple = "x86_64-unknown-linux-ohos"\n'
            '@llvm.used = appending global [8 x ptr] [ptr @f0, ptr @f1, ptr @f2, ptr @f3, ptr @f4, ptr @f5, ptr @f6, ptr @f7], section "llvm.metadata"\n'
            + functions)
        self.tool(TOOL, 'input.ll', '-cpu=x86-64', '-o=part_', '-j=4')
        objects = [f'part_{i}.bc' for i in range(4)]
        for obj in objects:
            self.tool(LLVM / 'opt', '-passes=verify', '-disable-output', obj)
        output = self.link(objects, extra_flags=['--plugin-opt=mcpu=x86-64'])
        self.assertIn('EM_X86_64', self.tool(LLVM / 'llvm-readobj', '--file-headers', output))
        symbols = self.tool(LLVM / 'llvm-nm', '--dynamic', '--defined-only', output)
        for i in range(8):
            self.assertIn(f' f{i}', symbols)

    def test_backend_reserves_x28_without_function_features(self):
        # Keep enough values live across a call to make allocation use x28
        # unless the target machine explicitly reserves it.
        body = ['declare void @effect()', 'define i64 @entry(ptr %p) {']
        for i in range(30):
            body += [f'%p{i} = getelementptr i64, ptr %p, i64 {i}',
                     f'%v{i} = load volatile i64, ptr %p{i}']
        body += ['call void @effect()']
        total = '%v0'
        for i in range(1, 30):
            body += [f'%s{i} = add i64 {total}, %v{i}']
            total = f'%s{i}'
        body += [f'ret i64 {total}', '}']
        (self.root / 'input.ll').write_text(HEADER + '\n'.join(body))
        self.tool(LLVM / 'opt', '-thinlto-bc', 'input.ll', '-o', 'input.bc')
        objects = ['input.bc']
        unreserved = self.tool(LLVM / 'llvm-objdump', '-d', self.link(objects))
        self.assertRegex(unreserved, r'\b[wx]28\b')
        reserved = self.tool(LLVM / 'llvm-objdump', '-d', self.link(
            objects, extra_flags=['--mllvm=-mattr=+neon,+reserve-x28']))
        self.assertNotRegex(reserved, r'\b[wx]28\b')

        # Exercise the standalone backend even when no distributor is enabled.
        self.tool(LLVM / 'ld.lld', '-shared', 'input.bc', '--thinlto-index-only', '-o', 'index.so')
        self.tool(TOOL, 'input.bc', '-thinlto-index=input.bc.thinlto.bc',
                  '-features=+neon,+reserve-x28', '-o=backend.o')
        self.assertNotRegex(self.tool(LLVM / 'llvm-objdump', '-d', 'backend.o'), r'\b[wx]28\b')

    def test_size_pipeline_reaches_lld_and_worker_backends(self):
        # O3 inlines a large helper into every caller; Os/Oz keep a single copy.
        helper = ['define internal void @helper(ptr %p, i64 %x) {']
        value = '%x'
        for i in range(24):
            helper += [f'%a{i} = mul i64 {value}, {i + 3}', f'%b{i} = xor i64 %a{i}, {i + 11}',
                       f'store volatile i64 %b{i}, ptr %p']
            value = f'%b{i}'
        helper += ['ret void', '}', 'define void @entry(ptr %p) {']
        for i in range(6):
            helper += [f'%x{i} = load volatile i64, ptr %p', f'call void @helper(ptr %p, i64 %x{i})']
        (self.root / 'input.ll').write_text(HEADER + '\n'.join(helper + ['ret void', '}']))
        self.tool(LLVM / 'opt', '-thinlto-bc', 'input.ll', '-o', 'input.bc')

        def text_size(path):
            return int(self.tool(LLVM / 'llvm-size', '--format=sysv', path).split('.text')[1].split()[0])

        speed = text_size(self.link(['input.bc']))
        self.tool(LLVM / 'ld.lld', '-shared', 'input.bc', '--thinlto-index-only', '-o', 'index.so')
        for level in ('Os', 'Oz'):
            pipeline = f'thinlto<{level}>'
            output = self.link(['input.bc'], extra_flags=[f'--lto-newpm-passes={pipeline}'])
            self.assertLess(text_size(output), speed, f'lld {level}')
            self.tool(TOOL, 'input.bc', '-thinlto-index=input.bc.thinlto.bc', f'-opt={level}', '-o=driver.o')
            self.assertLess(text_size('driver.o'), speed, f'driver {level}')
            worker = TOOL.with_name('konan-lto')
            if worker.exists():
                self.tool(worker, 'input.bc', '-thinlto-index=input.bc.thinlto.bc', '-pass-plugin=' + str(PLUGIN),
                          f'-backend-pipeline={pipeline}', '-o=worker.o')
                self.assertLess(text_size('worker.o'), speed, f'worker {level}')

    def test_debug_info_survives_partitioned_backends(self):
        # -g with optimization: partitions carry DWARF through pre-link and lld's ThinLTO backends.
        (self.root / 'input.ll').write_text(HEADER + '''@llvm.used = appending global [1 x ptr] [ptr @entry], section "llvm.metadata"
define i32 @entry(i32 %x) !dbg !4 {
  %r = add i32 %x, 1
  ret i32 %r
}
!llvm.dbg.cu = !{!0}
!llvm.module.flags = !{!3}
!0 = distinct !DICompileUnit(language: DW_LANG_C99, file: !1, producer: "kotlin", isOptimized: true, runtimeVersion: 0, emissionKind: FullDebug)
!1 = !DIFile(filename: "a.kt", directory: "/tmp")
!2 = !DISubroutineType(types: !{})
!3 = !{i32 2, !"Debug Info Version", i32 3}
!4 = distinct !DISubprogram(name: "entry", scope: !1, file: !1, line: 1, type: !2, scopeLine: 1, spFlags: DISPFlagDefinition, unit: !0)
''')
        self.tool(TOOL, 'input.ll', '-o=part_', '-j=2', '-stackmap')
        objects = ['part_0.bc', 'part_1.bc']
        for obj in objects:
            self.tool(LLVM / 'opt', '-passes=verify', '-disable-output', obj)
        output = self.link(objects)
        sections = self.tool(LLVM / 'llvm-readobj', '--sections', output)
        self.assertIn('.debug_info', sections)
        self.assertIn('entry', self.tool(LLVM / 'llvm-dwarfdump', '--name=entry', output))

    def test_native_callback_uses_n2k_stub_across_partitions(self):
        objects = self.prepare('''@callback = global ptr @native_callback
@llvm.used = appending global [1 x ptr] [ptr @callback], section "llvm.metadata"
define internal void @native_callback(ptr %p) {
 call void @kotlin_body(ptr %p)
 ret void
}
define internal void @kotlin_body(ptr %p) #0 gc "kotlin-native" {
 call void @effect(ptr %p)
 ret void
}
declare void @effect(ptr)
attributes #0 = { noinline "functype"="kfunc" "stubtype"="export_for_cpp_runtime_k" }
''')
        flags = ['--mllvm=-enable-compressed-bitmap-stackmap=true']
        output = self.link(objects, extra_flags=[*flags, '--mllvm=-enable-kotlin-stub-generator=true'])
        assembly = self.tool(LLVM / 'llvm-objdump', '-d', output)
        self.assertRegex(assembly, r'b\s+[^\n]*<Kotlin_N2KStub@plt>')
        disabled = self.tool(LLVM / 'llvm-objdump', '-d', self.link(objects, extra_flags=flags))
        self.assertNotIn('Kotlin_N2KStub', disabled)

    def test_explicit_interop_boundaries_survive_thin_backend(self):
        for caller_attrs, callee_attrs, stub in [
            ('"ktstub"', '"n2k" "functype"="kfunc"', 'Kotlin_N2KStub'),
            ('"functype"="kfunc"', '"k2n"', 'Kotlin_K2NStub'),
        ]:
            with self.subTest(stub=stub):
                gc = ' gc "kotlin-native"' if stub == 'Kotlin_K2NStub' else ''
                objects = self.prepare('''@llvm.used = appending global [1 x ptr] [ptr @entry], section "llvm.metadata"
define hidden void @entry(ptr %p) #0''' + gc + ''' {
 call void @boundary(ptr %p)
 ret void
}
declare void @boundary(ptr) #1
attributes #0 = { ''' + caller_attrs + ''' }
attributes #1 = { noinline ''' + callee_attrs + ''' }
''')
                output = self.link(objects, extra_flags=['--mllvm=-enable-kotlin-stub-generator=true',
                                                        '--mllvm=-enable-compressed-bitmap-stackmap=true'])
                assembly = self.tool(LLVM / 'llvm-objdump', '-d', output)
                self.assertRegex(assembly, rf'b[l]?\s+[^\n]*<{stub}@plt>')

    def test_retained_exports_aliases_and_native_tls(self):
        objects = self.prepare('''@tls = thread_local global i32 0
@llvm.used = appending global [3 x ptr] [ptr @entry, ptr @alias, ptr @tls], section "llvm.metadata"
@alias = alias i32 (), ptr @entry
define internal i32 @"helper@signature"() { ret i32 42 }
define i32 @entry() { %r = call i32 @"helper@signature"()
 ret i32 %r }
define i32 @dead() { ret i32 7 }
''')
        out = self.link(objects)
        symbols = self.tool(LLVM / 'llvm-nm', '--dynamic', '--defined-only', out)
        for name in ('entry', 'alias', 'tls'):
            self.assertIn(name, symbols)
        self.assertNotIn('dead', symbols)
        self.assertNotIn('__emutls_', symbols)
        self.assertIn('.tbss', self.tool(LLVM / 'llvm-readelf', '--sections', out))

    def test_executable_main_alias_survives_early_dce(self):
        objects = self.prepare('''@main = alias i32 (), ptr @kotlin_main
define i32 @kotlin_main() { ret i32 0 }
''')
        symbols = self.tool(LLVM / 'llvm-nm', '--dynamic', '--defined-only', self.link(objects))
        self.assertIn(' main', symbols)

    def test_standalone_runtime_preserves_exports_without_local_callers(self):
        objects = self.prepare('''@runtime_state = global i32 42
@llvm.global_ctors = appending global [1 x { i32, ptr, ptr }] [{ i32, ptr, ptr } { i32 65535, ptr @initialize_runtime, ptr @runtime_state }]
@runtime_alias = alias i32 (), ptr @runtime_entry
$runtime_inline_api = comdat any
define weak_odr i32 @runtime_inline_api() comdat { ret i32 7 }
define linkonce_odr void @unused_mode_bridge() { call void @optional_runtime()
 ret void }
declare void @optional_runtime()
define internal void @initialize_runtime() { store volatile i32 43, ptr @runtime_state
 ret void }
define i32 @runtime_entry() { %r = load i32, ptr @runtime_state
 ret i32 %r }
define hidden i32 @unused_implementation() { ret i32 0 }
''', extra_flags=['-preserve-exports'])
        symbols = self.tool(LLVM / 'llvm-nm', '--dynamic', '--defined-only', self.link(objects))
        for name in ('runtime_entry', 'runtime_alias', 'runtime_state', 'runtime_inline_api'):
            self.assertIn(' ' + name + '\n', symbols)
        self.assertNotIn('unused_implementation', symbols)
        self.assertIn('.init_array', self.tool(LLVM / 'llvm-readelf', '--sections', 'with.so'))
        self.assertNotIn('optional_runtime', self.tool(LLVM / 'llvm-nm', '--dynamic', 'with.so'))

    def test_blockaddress_stays_with_its_function(self):
        objects = self.prepare('''@address = global ptr blockaddress(@target, %destination)
@llvm.used = appending global [1 x ptr] [ptr @address], section "llvm.metadata"
define void @target() { br label %destination
destination: ret void }
define void @unrelated() { ret void }
''')
        self.link(objects)

    def test_coroutine_local_blockaddress_keeps_parallel_partitions(self):
        objects = self.prepare('''@slot = global ptr null
@llvm.used = appending global [4 x ptr] [ptr @entry, ptr @f1, ptr @f2, ptr @f3], section "llvm.metadata"
define i32 @entry(i1 %resume) {
 br i1 %resume, label %dispatch, label %save
save:
 store ptr blockaddress(@entry, %destination), ptr @slot
 ret i32 0
dispatch:
 %address = load ptr, ptr @slot
 indirectbr ptr %address, [label %destination]
destination:
 ret i32 42
}
define i32 @f1() { ret i32 1 }
define i32 @f2() { ret i32 2 }
define i32 @f3() { ret i32 3 }
''')
        nonempty = sum(any(' T ' in line for line in
                          self.tool(LLVM / 'llvm-nm', '--defined-only', obj).splitlines())
                       for obj in objects)
        self.assertEqual(nonempty, 4)
        self.link(objects)

    def test_empty_partitions(self):
        self.link(self.prepare('', parts=8))

    def test_inline_assembly(self):
        objects = self.prepare('''@llvm.used = appending global [1 x ptr] [ptr @entry], section "llvm.metadata"
define void @entry() { call void asm sideeffect "nop", ""()
 ret void }
''')
        output = self.link(objects)
        self.assertIn('nop', self.tool(LLVM / 'llvm-objdump', '-d', output))

    def test_plugin_removes_duplicate_safepoints(self):
        objects = self.prepare('''@llvm.used = appending global [1 x ptr] [ptr @entry], section "llvm.metadata"
declare void @Kotlin_mm_safePointFunctionPrologueStub()
define i32 @entry() {
 call void @Kotlin_mm_safePointFunctionPrologueStub()
 call void @Kotlin_mm_safePointFunctionPrologueStub()
 ret i32 1
}
''')
        without = self.tool(LLVM / 'llvm-objdump', '-d', self.link(objects, plugin=False))
        with_plugin = self.tool(LLVM / 'llvm-objdump', '-d', self.link(objects))
        count = lambda text: sum('bl\t' in line and 'Kotlin_mm_safePointFunctionPrologueStub' in line for line in text.splitlines())
        self.assertEqual(count(without), 2, without)
        self.assertEqual(count(with_plugin), 1, with_plugin)

    def test_native_safepoint_uses_direct_action_across_partitions(self):
        for address_kind, action_linkage, direct in [('constant', 'internal', True), ('global', 'internal', False),
                                                     ('weak constant', 'internal', False),
                                                     ('externally_initialized constant', 'internal', False),
                                                     ('constant', 'weak', False)]:
            with self.subTest(address_kind=address_kind, action_linkage=action_linkage):
                entries = ', '.join(f'ptr @entry{i}' for i in range(4))
                functions = '\n'.join(f'''define void @entry{i}() {{
 call void @Kotlin_mm_safePointFunctionPrologueStub()
 ret void
}}''' for i in range(4))
                objects = self.prepare(f'''@action = {action_linkage} global ptr null
@Kotlin_mm_safePointActionAddr = {address_kind} ptr @action
@llvm.used = appending global [7 x ptr] [ptr @action, ptr @Kotlin_mm_safePointActionAddr, ptr @set_action, {entries}], section "llvm.metadata"
declare void @Kotlin_mm_safePointFunctionPrologueStub()
define void @set_action(ptr %value) {{
 store atomic ptr %value, ptr @action monotonic, align 8
 ret void
}}
{functions}
''', extra_flags=['-safepoint-inlining', '-safepoint-expansion=1'])
                # Distributed workers do not retain lld's diagnostic IR files.
                self.tool(LLD, '-shared', '--thinlto-jobs=2',
                          f'--load-pass-plugin={PLUGIN}', '--save-temps', *objects, '-o', 'saved.so')
                optimized = '\n'.join(self.tool(LLVM / 'llvm-dis', path, '-o', '-')
                                      for path in sorted(self.root.glob('part_*.bc.4.opt.bc')))
                self.assertIn('load atomic ptr', optimized)
                self.assertIn('monotonic, align 8', optimized)
                if direct:
                    self.assertIn('ptr @__konan_thinlto_safePointAction monotonic', optimized)
                    self.assertNotRegex(optimized, r'load ptr, ptr @Kotlin_mm_safePointActionAddr')
                    symbols = self.tool(LLVM / 'llvm-nm', '--dynamic', '--defined-only', 'saved.so')
                    self.assertNotIn('__konan_thinlto_safePointAction', symbols)
                else:
                    self.assertNotIn('__konan_thinlto_safePointAction', optimized)
                    self.assertRegex(optimized, r'load ptr, ptr @Kotlin_mm_safePointActionAddr')
                self.link(objects)

    def test_externalized_locals_do_not_become_exports(self):
        objects = self.prepare('''@callback = global ptr @implementation
@llvm.used = appending global [1 x ptr] [ptr @callback], section "llvm.metadata"
define internal i32 @implementation() { ret i32 42 }
''')
        symbols = self.tool(LLVM / 'llvm-nm', '--dynamic', '--defined-only', '--format=posix', self.link(objects))
        self.assertEqual({line.split()[0] for line in symbols.splitlines() if line.strip()}, {'callback'})

    def test_fixed_runtime_mode_is_folded_before_partitioning(self):
        objects = self.prepare('''@mode = internal constant i32 0
@llvm.used = appending global [1 x ptr] [ptr @entry], section "llvm.metadata"
declare i32 @unavailable_other_runtime()
define i32 @entry() {
 %mode = load i32, ptr @mode
 %other = icmp eq i32 %mode, 1
 br i1 %other, label %yes, label %no
yes:
 %value = call i32 @unavailable_other_runtime()
 ret i32 %value
no:
 ret i32 42
}
''')
        out = self.link(objects)
        self.assertNotIn('unavailable_other_runtime', self.tool(LLVM / 'llvm-nm', '--dynamic', out))

    @unittest.skipIf(sys.platform == 'win32', 'Windows plugin is loaded by the ThinLTO linker')
    def test_cleanup_precedes_statepoint_rewriting(self):
        objects = self.prepare('''@llvm.used = appending global [1 x ptr] [ptr @entry], section "llvm.metadata"
define void @entry() gc "kotlin-native" { ret void }
''')
        result = subprocess.run([str(LLVM / 'opt'), f'-load-pass-plugin={PLUGIN}',
                                 '-passes=thinlto<O3>', '-debug-pass-manager',
                                 '-disable-output', objects[0]], cwd=self.root,
                                text=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
        self.assertEqual(result.returncode, 0, result.stderr)
        cleanup = result.stderr.find('Running pass: KotlinSafepoints')
        interop = result.stderr.find('Running pass: KotlinStubGenerator')
        rewrite = result.stderr.find('Running pass: RewriteStatepointsForGC')
        self.assertGreaterEqual(cleanup, 0, result.stderr)
        self.assertGreater(interop, cleanup, result.stderr)
        self.assertGreater(rewrite, interop, result.stderr)


if __name__ == '__main__':
    unittest.main()

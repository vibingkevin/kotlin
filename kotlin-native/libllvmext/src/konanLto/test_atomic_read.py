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
import subprocess,tempfile,re,sys,unittest
tool=Path(sys.argv[1]).resolve();L=Path(sys.argv[2]).resolve()/'bin';del sys.argv[1:3]
class AtomicReadTests(unittest.TestCase):
 def case(self,body=' %v = load atomic ptr, ptr %address seq_cst, align 8\n ret ptr %v',expected=True,ordering='seq_cst',loadvolatile=False,runtime_attrs='',linkage='',caller_attrs='',extra='',tail='',bundle='',stackmap=True,expansion=1,gc=True):
  with tempfile.TemporaryDirectory() as tmp:
   p=Path(tmp);g=' gc "kotlin-native"' if gc else ''
   (p/'in.ll').write_text('''target triple = "aarch64-unknown-linux-ohos"
target datalayout = "e-m:e-i8:8:32-i16:16:32-i64:64-i128:128-n32:64-S128-Fn32"
@llvm.used = appending global [1 x ptr] [ptr @ReadVolatileHeapRef], section "llvm.metadata"
define '''+linkage+'''ptr @ReadVolatileHeapRef(ptr %address, ptr %owner) '''+runtime_attrs+''' {
'''+body+'''
}
declare ptr addrspace(1) @ReadVolatileHeapRefStub(ptr addrspace(1),ptr addrspace(1))
define ptr addrspace(1) @main(ptr addrspace(1) %address,ptr addrspace(1) %owner) '''+caller_attrs+g+''' {
 %value = '''+tail+'''call ptr addrspace(1) @ReadVolatileHeapRefStub(ptr addrspace(1) %address,ptr addrspace(1) %owner)'''+bundle+'''
 ret ptr addrspace(1) %value
}
'''+extra)
   cmd=[str(tool),str(p/'in.ll'),'-o='+str(p/'part.'),'-j=2','-safepoint-expansion='+str(expansion)]+(['-stackmap'] if stackmap else [])
   result=subprocess.run(cmd,text=True,capture_output=True);self.assertEqual(result.returncode,0,result.stderr);match=re.search(r'ATOMIC_READ_HEAP_REF_REPLACED (\d+)',result.stderr);self.assertEqual(bool(match and int(match[1])),expected,result.stderr)
   ir='\n'.join(subprocess.check_output([L/'llvm-dis',p/f'part.{i}.bc','-o','-'],text=True) for i in range(2));calls=re.findall(r'call .*@ReadVolatileHeapRefStub\(',ir);self.assertEqual(not calls,expected,ir)
   if expected:
    self.assertRegex(ir,r'load atomic '+('volatile ' if loadvolatile else '')+r'ptr addrspace\(1\), ptr addrspace\(1\) %address '+ordering)
 def test_seq_cst_pointer(self):self.case()
 def test_acquire_pointer_rejected(self):self.case(body=' %v = load atomic ptr, ptr %address acquire, align 8\n ret ptr %v',expected=False)
 def test_seq_cst_integer_bits(self):self.case(body=' %v = load atomic i64, ptr %address seq_cst, align 8\n %p = inttoptr i64 %v to ptr\n ret ptr %p')
 def test_acquire_integer_bits_rejected(self):self.case(body=' %v = load atomic i64, ptr %address acquire, align 8\n %p = inttoptr i64 %v to ptr\n ret ptr %p',expected=False)
 def test_atomic_volatile_preserved(self):self.case(body=' %v = load atomic volatile ptr, ptr %address seq_cst, align 8\n ret ptr %v',loadvolatile=True)
 def test_nonatomic_rejected(self):self.case(body=' %v = load ptr, ptr %address, align 8\n ret ptr %v',expected=False)
 def test_plain_volatile_rejected(self):self.case(body=' %v = load volatile ptr, ptr %address, align 8\n ret ptr %v',expected=False)
 def test_relaxed_rejected(self):self.case(body=' %v = load atomic ptr, ptr %address monotonic, align 8\n ret ptr %v',expected=False)
 def test_single_thread_scope_rejected(self):self.case(body=' %v = load atomic ptr, ptr %address syncscope("singlethread") seq_cst, align 8\n ret ptr %v',expected=False)
 def test_wrong_integer_width_rejected(self):self.case(body=' %v = load atomic i32, ptr %address seq_cst, align 4\n %p = inttoptr i32 %v to ptr\n ret ptr %p',expected=False)
 def test_offset_address_rejected(self):self.case(body=' %a = getelementptr i8, ptr %address,i64 8\n %v = load atomic ptr, ptr %a seq_cst, align 8\n ret ptr %v',expected=False)
 def test_extra_fence_rejected(self):self.case(body=' %v = load atomic ptr, ptr %address seq_cst, align 8\n fence seq_cst\n ret ptr %v',expected=False)
 def test_barrier_rejected(self):self.case(body=' call void @barrier()\n %v = load atomic ptr, ptr %address seq_cst, align 8\n ret ptr %v',extra='declare void @barrier()',expected=False)
 def test_weak_rejected(self):self.case(linkage='weak ',expected=False)
 def test_noinline_runtime_rejected(self):self.case(runtime_attrs='noinline',expected=False)
 def test_instrumented_caller_rejected(self):self.case(caller_attrs='"instrument-function-entry"="mcount"',extra='declare void @mcount()',expected=False)
 def test_musttail_rejected(self):self.case(tail='musttail ',expected=False)
 def test_bundle_rejected(self):self.case(bundle=' [ "deopt"(i32 1) ]',expected=False)
 def test_no_gc_rejected(self):self.case(gc=False,expected=False)
 def test_crt_rejected(self):self.case(expansion=2,expected=False)
 def test_no_stackmap_rejected(self):self.case(stackmap=False,expected=False)
if __name__=='__main__':unittest.main()

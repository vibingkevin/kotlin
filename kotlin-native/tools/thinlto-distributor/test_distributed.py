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
import errno
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import threading
import unittest
from unittest.mock import patch

import konan_thinlto as driver


class DistributedTest(unittest.TestCase):
    def manifest(self):
        root = '/tmp/konan-thinlto-test'
        return {'version': 1, 'cwd': root, 'jobs': 2, 'toolchain': 'CPF LLVM version 19',
                'tasks': [{'cmd': ['/master/konan-lto', root + '/module.bc',
                                   '-pass-plugin=/master/plugin.so', '-o=' + root + '/module.o'],
                           'inputs': [root + '/module.bc', root + '/module.bc.thinlto.bc'],
                           'outputs': [root + '/module.o']}]}

    def test_ssh_transfer_rewrites_only_tool_and_plugin_and_cleans_workspace(self):
        calls = []
        def execute(command, **kwargs):
            calls.append(command)
            return 'CPF LLVM version 19\n' if '--version' in command[-1] else None
        config = {'local_jobs': 0, 'nodes': [{'host': 'slave01', 'llvm_home': '/tools/LLVM 19',
                                            'tool': '/tools/native home/konan-lto',
                                            'plugin': '/tools/native home/plugin.so'}]}
        with patch.object(driver, 'run', side_effect=execute):
            driver.ssh_scheduler(config, self.manifest())
        remote = next(c[-1] for c in calls if c[0] == 'ssh' and '-pass-plugin=' in c[-1])
        self.assertIn("'/tools/native home/konan-lto'", remote)
        self.assertIn("'-pass-plugin=/tools/native home/plugin.so'", remote)
        self.assertTrue(any(c[0] == 'scp' and c[-1].startswith('slave01:') for c in calls))
        self.assertTrue(any(c[0] == 'scp' and c[-2].endswith('module.o') for c in calls))
        self.assertEqual(calls[-1][-1], 'rm -rf -- /tmp/konan-thinlto-test')

    def test_remote_failure_still_cleans_created_workspace(self):
        calls = []
        def execute(command, **kwargs):
            calls.append(command)
            if command[0] == 'scp':
                raise RuntimeError('network failure')
            return 'CPF LLVM version 19\n'
        config = {'local_jobs': 0, 'nodes': [{'host': 'slave01', 'llvm_home': '/llvm',
                                            'tool': '/tool', 'plugin': '/plugin'}]}
        with patch.object(driver, 'run', side_effect=execute):
            with self.assertRaisesRegex(RuntimeError, 'network failure'):
                driver.ssh_scheduler(config, self.manifest())
        self.assertEqual(calls[-1][-1], 'rm -rf -- /tmp/konan-thinlto-test')

    def test_mismatched_toolchain_is_rejected_before_upload(self):
        with patch.object(driver, 'run', return_value='LLVM version 21\n') as execute:
            with self.assertRaisesRegex(ValueError, 'different LLVM'):
                driver.ssh_scheduler({'local_jobs': 0, 'nodes': [{'host': 'slave01',
                                     'llvm_home': '/llvm'}]}, self.manifest())
        self.assertEqual(execute.call_count, 1)

    def test_unsafe_alias_and_paths_are_rejected(self):
        for alias in ('-oProxyCommand=bad', 'host;command', 'user@host'):
            with self.subTest(alias=alias), patch.object(driver, 'run') as execute:
                with self.assertRaises(ValueError):
                    driver.ssh_scheduler({'local_jobs': 0, 'nodes': [{'host': alias}]}, self.manifest())
                execute.assert_not_called()
        manifest = self.manifest()
        manifest['tasks'][0]['outputs'] = ['/tmp/unrelated']
        with self.assertRaises(ValueError):
            driver.ssh_scheduler({'local_jobs': 1}, manifest)

    def test_master_workers_run_every_task_once(self):
        manifest = self.manifest()
        manifest['tasks'] *= 8
        with patch.object(driver, 'run') as execute:
            driver.ssh_scheduler({'local_jobs': 2, 'nodes': []}, manifest)
        self.assertEqual(execute.call_count, 8)

    def test_timeout_terminates_child_process(self):
        with self.assertRaises(subprocess.TimeoutExpired):
            driver.run([sys.executable, '-c', 'import time; time.sleep(60)'], timeout=0.05)

    def test_allocation_diagnostics_are_fatal(self):
        for message in ('LLVM ERROR: out of memory', 'std::bad_alloc', 'Cannot allocate memory',
                        'LLVM ERROR: Buffer allocation failed'):
            with self.subTest(message=message):
                with self.assertRaisesRegex(driver.MemoryFailure, 'memory allocation failed'):
                    driver.run([sys.executable, '-c',
                                f'import sys; print({message!r}, file=sys.stderr); sys.exit(1)'])

    def test_killed_process_is_only_suspected_oom(self):
        with self.assertRaisesRegex(driver.MemoryFailure, 'possible OOM'):
            driver.run([sys.executable, '-c', 'import os,signal; os.kill(os.getpid(), signal.SIGKILL)'])
        self.assertIsNone(driver.memory_diagnostic(1, 'ordinary linker failure'))
        self.assertIsNone(driver.memory_diagnostic(134, 'assertion failed'))
        self.assertIn('possible OOM', driver.memory_diagnostic(137, 'Killed'))

    def test_remote_memory_failure_includes_host_and_survives_cleanup_failure(self):
        def execute(command, **kwargs):
            if '-pass-plugin=' in command[-1]:
                raise driver.MemoryFailure('memory allocation failed')
            if command[-1].startswith('rm '):
                raise RuntimeError('cleanup connection lost')
            return 'CPF LLVM version 19\n'
        config = {'local_jobs': 0, 'nodes': [{'host': 'slave01', 'llvm_home': '/llvm',
                                            'tool': '/tool', 'plugin': '/plugin'}]}
        with patch.object(driver, 'run', side_effect=execute):
            with self.assertRaisesRegex(driver.MemoryFailure, 'worker slave01, module .*module.bc'):
                driver.ssh_scheduler(config, self.manifest())

    def test_master_memory_failure_includes_module(self):
        with patch.object(driver, 'run', side_effect=driver.MemoryFailure('memory allocation failed')):
            with self.assertRaisesRegex(driver.MemoryFailure, 'master, module .*module.bc'):
                driver.ssh_scheduler({'local_jobs': 1}, self.manifest())

    def test_memory_failure_takes_priority_over_other_worker_failure(self):
        manifest = self.manifest()
        manifest['tasks'] *= 2
        barrier = threading.Barrier(2)
        def execute(command, **kwargs):
            slot = barrier.wait(timeout=5)
            if slot == 0:
                raise RuntimeError('ordinary failure')
            raise driver.MemoryFailure('out of memory')
        with patch.object(driver, 'run', side_effect=execute):
            with self.assertRaises(driver.MemoryFailure):
                driver.ssh_scheduler({'local_jobs': 2}, manifest)

    def test_scheduler_cli_reports_memory_failure_without_traceback(self):
        manifest = self.manifest()
        manifest['tasks'][0]['cmd'] = [sys.executable, '-c',
                                      'import sys; print("out of memory", file=sys.stderr); sys.exit(1)']
        with tempfile.TemporaryDirectory() as directory:
            config = Path(directory) / 'nodes.json'
            config.write_text(json.dumps({'local_jobs': 1}))
            result = subprocess.run([sys.executable, driver.__file__, '--config', str(config)],
                                    input=json.dumps(manifest), capture_output=True, text=True)
        self.assertEqual(result.returncode, driver.MEMORY_EXIT)
        self.assertIn(driver.MEMORY_MARKER, result.stderr)
        self.assertIn('master, module', result.stderr)
        self.assertNotIn('Traceback', result.stderr)

    def test_launch_enomem_is_a_memory_failure(self):
        with patch.object(driver.subprocess, 'Popen', side_effect=OSError(errno.ENOMEM, 'Cannot allocate memory')):
            with self.assertRaisesRegex(driver.MemoryFailure, 'cannot allocate memory'):
                driver.run(['konan-lto'])

    def test_memory_failure_stops_new_tasks(self):
        manifest = self.manifest()
        manifest['tasks'] *= 8
        with patch.object(driver, 'run', side_effect=driver.MemoryFailure('out of memory')) as execute:
            with self.assertRaises(driver.MemoryFailure):
                driver.ssh_scheduler({'local_jobs': 1}, manifest)
        self.assertEqual(execute.call_count, 1)

    def test_memory_failure_before_large_diagnostic_tail_is_detected(self):
        with patch.object(sys, 'stderr'), self.assertRaises(driver.MemoryFailure):
            driver.run([sys.executable, '-c',
                        'import sys; sys.stderr.write("out of memory\\n" + "x" * 100000); sys.exit(1)'])

    def test_distributor_memory_marker_crosses_process_boundary(self):
        with self.assertRaisesRegex(driver.MemoryFailure, 'worker reported'):
            driver.run([sys.executable, '-c',
                        f'import sys; print({driver.MEMORY_MARKER!r}, file=sys.stderr); sys.exit(86)'])


class SchedulerValidationTest(unittest.TestCase):
    manifest = DistributedTest.manifest
    def test_invalid_protocol_workspace_and_worker_limits_do_not_launch_tools(self):
        cases = [({'local_jobs': -1}, {}), ({'local_jobs': 257}, {}),
                 ({'local_jobs': '2'}, {}), ({'local_jobs': 0}, {}),
                 ({}, {'version': 2}), ({}, {'cwd': '/tmp/shared'}),
                 ({}, {'jobs': 0}), ({}, {'jobs': 257}), ({}, {'jobs': '2'})]
        for config, update in cases:
            with self.subTest(config=config, update=update), patch.object(driver, 'run') as execute:
                manifest = self.manifest()
                manifest.update(update)
                with self.assertRaises(ValueError):
                    driver.ssh_scheduler(config, manifest)
                execute.assert_not_called()


if __name__ == '__main__':
    unittest.main()

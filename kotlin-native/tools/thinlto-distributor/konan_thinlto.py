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
"""Reference SSH batch scheduler for distributed ThinLTO (Python 3.9+).

The compiler runs the configured distributor executable directly, with the JSON batch on stdin.
To use this scheduler, configure a distributor that runs `konan_thinlto.py --config <nodes.json>`.
Its exit status and memory-failure marker follow the distributor protocol.
"""
import argparse
import concurrent.futures
import errno
import json
import os
from pathlib import Path
import queue
import re
import shlex
import signal
import subprocess
import sys
import tempfile
import threading

MEMORY_EXIT = 86
MEMORY_MARKER = 'KONAN_THINLTO_MEMORY_FAILURE'


class ToolFailure(RuntimeError):
    def __init__(self, tool, status):
        super().__init__(f'{tool} exited with status {status}')
        self.status = status


class MemoryFailure(RuntimeError):
    """An allocation failure, or a killed process requiring operator attention."""


def memory_diagnostic(status, diagnostics):
    if MEMORY_MARKER in diagnostics:
        return 'worker reported an allocation failure or possible OOM (see diagnostics)'
    if re.search(
            r'out of memory|cannot allocate memory|std::bad_alloc|LLVM ERROR:.*allocation failed',
            diagnostics, re.IGNORECASE):
        return 'memory allocation failed'
    if status in (-signal.SIGKILL, 128 + signal.SIGKILL):
        return 'process was killed (possible OOM; SIGKILL alone does not prove memory exhaustion)'
    return None


def run(cmd, **kwargs):
    try:
        return _run(cmd, **kwargs)
    except OSError as error:
        if error.errno == errno.ENOMEM:
            raise MemoryFailure(f'{Path(cmd[0]).name}: cannot allocate memory: {error}') from error
        raise


def _kill_process(process, owns_group):
    try:
        if owns_group:
            os.killpg(process.pid, signal.SIGKILL)
        else:
            process.kill()
    except ProcessLookupError:
        pass


def _replay_diagnostics(diagnostics, stderr):
    """Forward spooled stderr and return the memory-failure reason it shows, if any."""
    diagnostics.seek(0)
    reason = None
    tail = ''
    while True:
        chunk = diagnostics.read(65536)
        if not chunk:
            break
        detail = chunk.decode('utf-8', errors='replace')
        sys.stderr.write(detail)
        reason = memory_diagnostic(0, tail + detail) or reason
        tail = detail[-1024:]
    if stderr:
        detail = stderr if isinstance(stderr, str) else stderr.decode('utf-8', errors='replace')
        reason = memory_diagnostic(0, detail) or reason
    return reason


def _check_exit_status(cmd, returncode, reason):
    if not returncode:
        return
    reason = reason or memory_diagnostic(returncode, '')
    if reason:
        raise MemoryFailure(
                f'{Path(cmd[0]).name}: {reason} (status {returncode}). '
                'Increase memory available to the host, container or WSL worker, or lower concurrency '
                'with -Xbinary=thinLtoJobs=<N> (Gradle: kotlin.native.binary.thinLtoJobs=<N>); '
                'with a distributor, also lower local_jobs=<N> in the scheduler JSON. '
                'To disable this path, set -Xbinary=enableThinLTO=false.')
    raise ToolFailure(Path(cmd[0]).name, returncode)


def _run(cmd, *, timeout=None, **kwargs):
    """Bound a batch, including local child processes started by a distributor."""
    owns_group = os.environ.get('KONAN_THINLTO_BATCH') != '1'
    # Spool stderr to disk: piping unlimited compiler diagnostics into memory can
    # itself exacerbate the condition being diagnosed. Keep only a bounded tail.
    with tempfile.TemporaryFile(mode='w+b') as diagnostics:
        kwargs.setdefault('stderr', diagnostics)
        with subprocess.Popen([str(x) for x in cmd], start_new_session=owns_group, **kwargs) as process:
            try:
                stdout, stderr = process.communicate(timeout=timeout)
            except BaseException:
                _kill_process(process, owns_group)
                process.wait()
                raise
            _check_exit_status(cmd, process.returncode, _replay_diagnostics(diagnostics, stderr))
            return stdout


def ssh_scheduler(config, manifest):
    if manifest.get('version') != 1:
        raise ValueError('unsupported ThinLTO task protocol')
    root = Path(manifest['cwd'])
    if root.parent != Path('/tmp') or not root.name.startswith('konan-thinlto-'):
        raise ValueError('expected a private /tmp/konan-thinlto-* workspace')
    tasks = manifest['tasks']
    for task in tasks:
        for path in task['inputs'] + task['outputs']:
            if Path(path).parent != root:
                raise ValueError('task paths must stay within the batch workspace')
    pending = queue.Queue()
    for task in tasks:
        pending.put(task)
    local_jobs = config.get('local_jobs', 1)
    nodes = config.get('nodes', [])
    if not isinstance(local_jobs, int) or not 0 <= local_jobs <= 256:
        raise ValueError('local_jobs must be in 0..256')
    if not local_jobs and not nodes:
        raise ValueError('no backend workers configured')
    jobs = manifest['jobs']
    if not isinstance(jobs, int) or not 1 <= jobs <= 256:
        raise ValueError('jobs must be in 1..256')
    nodes = nodes[:jobs]
    local_jobs = min(local_jobs, jobs - len(nodes))

    stopped = threading.Event()

    def execute_worker(node=None):
        ssh = None
        if node:
            host = node['host']
            if not re.fullmatch(r'[A-Za-z0-9][A-Za-z0-9_.-]*', host):
                raise ValueError('host must be an SSH config alias')
            ssh = ['ssh', '-oBatchMode=yes', '-oConnectTimeout=10', '--', host]
            remote_clang = str(Path(node['llvm_home']) / 'bin/clang')
            version = run(ssh + [shlex.join([remote_clang, '--version'])],
                          stdout=subprocess.PIPE, text=True).splitlines()[0]
            if version != manifest['toolchain']:
                raise ValueError(f'worker {host} has a different LLVM version')
            run(ssh + [shlex.join(['mkdir', '-m', '700', str(root)])])
        try:
            if node:
                inputs = sorted({p for task in tasks for p in task['inputs']})
                run(['scp', '-q', '-oBatchMode=yes', '-oConnectTimeout=10', '--',
                     *inputs, f'{host}:{root}/'])
            while not stopped.is_set():
                try:
                    task = pending.get_nowait()
                except queue.Empty:
                    return
                cmd = task['cmd']
                if node:
                    cmd = [node['tool']] + [f'-pass-plugin={node["plugin"]}'
                                            if a.startswith('-pass-plugin=') else a for a in cmd[1:]]
                    try:
                        run(ssh + [shlex.join(cmd)])
                    except MemoryFailure as error:
                        stopped.set()
                        raise MemoryFailure(f'worker {host}, module {task["inputs"][0]}: {error}') from error
                    for output in task['outputs']:
                        run(['scp', '-q', '-oBatchMode=yes', '-oConnectTimeout=10', '--',
                             f'{host}:{output}', output])
                else:
                    try:
                        run(cmd)
                    except MemoryFailure as error:
                        stopped.set()
                        raise MemoryFailure(f'master, module {task["inputs"][0]}: {error}') from error
                print(f'ThinLTO: backend completed on {node["host"] if node else "master"}',
                      flush=True)
        finally:
            if ssh:
                # Cleanup failures must not replace the original backend error.
                failing = sys.exc_info()[0] is not None
                try:
                    run(ssh + [shlex.join(['rm', '-rf', '--', str(root)])])
                except Exception as error:
                    if not failing:
                        raise
                    print(f'ThinLTO: worker cleanup failed: {error}', file=sys.stderr)

    def worker(node=None):
        try:
            execute_worker(node)
        except (MemoryFailure, MemoryError):
            stopped.set()
            raise

    # One queue lets the master and slaves consume work according to their speed.
    with concurrent.futures.ThreadPoolExecutor(max_workers=local_jobs + len(nodes)) as pool:
        futures = [pool.submit(worker) for _ in range(local_jobs)]
        futures += [pool.submit(worker, node) for node in nodes]
        failures = []
        for future in concurrent.futures.as_completed(futures):
            try:
                future.result()
            except Exception as error:
                failures.append(error)
        # An unrelated earlier failure must not cause local fallback when any
        # worker encountered memory pressure.
        for error in failures:
            if isinstance(error, (MemoryFailure, MemoryError)):
                raise error
        if failures:
            raise failures[0]



def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--config', type=Path, required=True)
    options = parser.parse_args()
    ssh_scheduler(json.loads(options.config.read_text()), json.load(sys.stdin))
    return 0


def cli():
    try:
        return main()
    except (MemoryFailure, MemoryError) as error:
        print(f'ThinLTO: {MEMORY_MARKER}: {str(error) or "Python memory allocation failed"}', file=sys.stderr)
        return MEMORY_EXIT


if __name__ == '__main__':
    sys.exit(cli())

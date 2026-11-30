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
"""Test build orchestration without requiring the OHOS LLVM distribution."""
import json
import os
import pathlib
import shutil
import subprocess
import tempfile
import unittest


_FIXTURE_SOURCES = (
    "main/cpp/KotlinPlugin.cpp",
    "konanLto/cpp/ThinLtoWorker.cpp",
    "main/cpp/RemoveRedundantSafepoints.cpp",
)

_CLANG_STUB = """#!/usr/bin/env python3
import json
import pathlib
import sys
args = sys.argv[1:]
if args == ['-print-target-triple']:
    print('x86_64-unknown-linux-gnu')
else:
    output = pathlib.Path(args[args.index('-o') + 1])
    if '-c' not in args:
        for arg in args:
            if arg.endswith('.o'):
                assert pathlib.Path(arg).is_file(), arg
    output.write_text(json.dumps(args))
"""


def _mock_tools(system_name):
    return {
        "uname": f"#!/bin/sh\necho {system_name}\n",
        "xcrun": "#!/bin/sh\necho /mock-sdk\n",
        "llvm-config": "#!/bin/sh\ncase \"$*\" in *--system-libs*) echo '-lm -lz -lxml2' ;; esac\n",
        "clang++": _CLANG_STUB,
    }


def _write_executables(directory, tools):
    directory.mkdir(parents=True)
    for name, contents in tools.items():
        path = directory / name
        path.write_text(contents)
        path.chmod(0o755)


def _touch_sources(source):
    for relative in _FIXTURE_SOURCES:
        path = source / relative
        path.parent.mkdir(parents=True, exist_ok=True)
        path.touch()


class BuildTest(unittest.TestCase):
    def test_darwin_builds_worker_and_pass_plugin(self):
        plugin, _ = self._check_orchestrated_build("Darwin", "libKotlinThinLTO.dylib")
        self.assertIn("-Wl,-flat_namespace,-undefined,dynamic_lookup", plugin)
        self.assertIn("-lLLVM", plugin)

    def test_linux_plugin_uses_bundled_lld(self):
        plugin, llvm = self._check_orchestrated_build("Linux", "libKotlinThinLTO.so")
        self.assertIn(f"--ld-path={llvm}/bin/ld.lld", plugin)
        self.assertNotIn("-lLLVM", plugin)

    def test_plugin_only_omits_the_worker(self):
        self._check_orchestrated_build("Darwin", "libKotlinThinLTO.dylib", plugin_only=True)

    def test_windows_selects_only_the_safepoint_pass_source(self):
        script_source = pathlib.Path(__file__).with_name("windows") / "build.ps1"
        script_text = script_source.read_text()
        self.assertNotIn("ThinLtoWorker.cpp", script_text)
        self.assertNotIn("$($file.BaseName).o", script_text)
        self.assertNotIn("$file.Name -eq 'KonanLto.cpp'", script_text)
        powershell = shutil.which("pwsh") or shutil.which("powershell")
        if powershell is None:
            return
        with tempfile.TemporaryDirectory(prefix="konan lto windows ") as temporary:
            root = pathlib.Path(temporary)
            source = root / "src"
            script = source / "konanLto/windows/build.ps1"
            script.parent.mkdir(parents=True)
            shutil.copyfile(script_source, script)
            sources = [
                "konanLto/cpp/KonanLto.cpp",
                "konanLto/cpp/Utils.cpp",
                "main/cpp/RemoveRedundantSafepoints.cpp",
                "main/cpp/Utils.cpp",
                "main/cpp/Passes/KonanLto.cpp",
                "main/cpp/Passes/Utils.cpp",
            ]
            for relative in sources:
                path = source / relative
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text("// fixture\n")
            output = root / "output files"
            result = subprocess.run(
                [powershell, "-NoProfile", "-NonInteractive", "-File", str(script),
                 "-LlvmHome", str(root / "llvm"), "-MingwHome", str(root / "mingw"),
                 "-OutputDir", str(output), "-PlanOnly"],
                capture_output=True, text=True)
            self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
            planned = {}
            for line in result.stdout.splitlines():
                if not line.strip():
                    continue
                src, obj = line.split("\t", 1)
                planned[_relative_to(src, "src")] = _relative_to(obj, "obj")
            self.assertEqual(planned, {
                "main/cpp/RemoveRedundantSafepoints.cpp": "main/cpp/RemoveRedundantSafepoints.o",
            })

    def _check_orchestrated_build(self, system_name, plugin_name, plugin_only=False):
        with tempfile.TemporaryDirectory(prefix="konan lto build ") as temporary:
            root = pathlib.Path(temporary)
            source = root / "src"
            script = source / "konanLto/build.sh"
            script.parent.mkdir(parents=True)
            shutil.copyfile(pathlib.Path(__file__).with_name("build.sh"), script)
            script.chmod(0o755)
            _touch_sources(source)
            binaries = root / "llvm/bin"
            _write_executables(binaries, _mock_tools(system_name))
            output = root / "output files"
            stale = output / "obj/removed/Stale.o"
            stale.parent.mkdir(parents=True)
            stale.touch()
            environment = dict(os.environ, PATH=str(binaries) + os.pathsep + os.environ["PATH"])
            args = [str(script), str(binaries.parent), str(output)]
            if plugin_only:
                args.append("--plugin-only")
            result = subprocess.run(
                args,
                env=environment, capture_output=True, text=True)
            self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
            expected = {"plugin.o", plugin_name}
            if not plugin_only:
                expected.add("konan-lto")
            self.assertEqual({path.name for path in output.iterdir() if path.is_file()}, expected)
            plugin = json.loads((output / plugin_name).read_text())
            self.assertEqual([arg for arg in plugin if arg.endswith(".o")],
                             [str(output / "plugin.o"), str(output / "obj/safepoints.o")])
            if not plugin_only:
                worker = json.loads((output / "konan-lto").read_text())
                self.assertEqual([arg for arg in worker if arg.endswith(".o")],
                                 [str(output / "obj/worker.o")])
            return plugin, str(binaries.parent)


def _relative_to(path, marker):
    parts = pathlib.PurePosixPath(path.replace("\\", "/")).parts
    index = len(parts) - 1 - parts[::-1].index(marker)
    return "/".join(parts[index + 1:])


if __name__ == '__main__':
    unittest.main()

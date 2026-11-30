#!/usr/bin/env python3
# Copyright (C) 2026 Eazytec. All rights reserved.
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

"""
Scan OHOS platform .def modules for NetConnection-like posix dependencies.

NetConnection pattern (verified via klib dump-metadata):
  1. SDK header directly #includes a header listed in posix.def.
  2. Public API exposes a POSIX *struct / aggregate* type (e.g. struct addrinfo).
     With depends=posix the klib references platform.posix.addrinfo.

NOT flagged (cinterop generates a per-module local typealias, same as ~51 modules
do for size_t — underlying ULong/Long, no posix klib required):
  size_t, off_t, pid_t, ssize_t, and other primitive typedefs.

Usage:
  ./scan_posix_depends.sh
  python3 scan_posix_depends.py --ohos-sysroot ~/.konan/dependencies/sysroot-ohos-.../usr/include
"""

from __future__ import annotations

import argparse
import fnmatch
import re
import sys
from collections import defaultdict
from dataclasses import dataclass, field
from pathlib import Path
from typing import Iterable

INCLUDE_RE = re.compile(r'#include\s+[<"]([^">]+)[">]')
STRUCT_RE = re.compile(r'^\s*struct\s+(\w+)\s*[{;]', re.M)
TYPEDEF_STRUCT_RE = re.compile(r'typedef\s+struct\s*\{.*?\}\s*(\w+)\s*;', re.S)

SKIP_MODULES = frozenset({
    'posix', 'linux', 'builtin', 'zlib', 'iconv', 'uv', 'vulkan',
    'glesCommon', 'gles3', 'gles31', 'gles32', 'egl',
    'direct_render', 'mtd', 'sles', 'sound', 'video', 'MuslMalloc',
})

COMPILE_ONLY_POSIX = frozenset({
    'stdint.h', 'stdbool.h', 'stddef.h', 'stdio.h', 'stdlib.h', 'string.h', 'strings.h',
    'assert.h', 'limits.h', 'float.h', 'errno.h', 'stdarg.h', 'setjmp.h', 'signal.h',
    'math.h', 'time.h', 'ctype.h', 'locale.h', 'complex.h', 'fenv.h', 'inttypes.h',
    'stdatomic.h', 'wchar.h', 'wctype.h', 'memory.h', 'alloca.h', 'sysexits.h', 'paths.h',
    'getopt.h', 'err.h', 'fnmatch.h', 'ftw.h', 'libgen.h', 'search.h', 'utime.h', 'utmp.h',
    'ucontext.h', 'threads.h', 'sched.h', 'grp.h', 'pwd.h', 'termios.h', 'syslog.h',
    'regex.h', 'dlfcn.h', 'dirent.h', 'fcntl.h', 'unistd.h', 'poll.h', 'resolv.h', 'ar.h',
})

LOCAL_TYPEDEF_NAMES = frozenset({
    'size_t', 'off_t', 'ssize_t', 'pid_t', 'uid_t', 'gid_t', 'mode_t', 'useconds_t',
    'socklen_t', 'time_t', 'intptr_t', 'uintptr_t', 'ptrdiff_t', 'dev_t', 'ino_t',
    'nlink_t', 'blksize_t', 'blkcnt_t', 'suseconds_t', 'clock_t', 'timer_t', 'pthread_t',
})

KNOWN_STRUCT_TYPES: dict[str, set[str]] = {
    'netdb.h': {'addrinfo', 'hostent', 'servent', 'protoent'},
    'sys/socket.h': {
        'sockaddr', 'sockaddr_storage', 'sockaddr_in', 'sockaddr_in6',
        'sockaddr_un', 'msghdr', 'cmsghdr', 'iovec',
    },
    'poll.h': {'pollfd'},
    'sys/select.h': {'fd_set', 'timeval'},
    'sys/time.h': {'timeval', 'timezone', 'itimerval'},
    'time.h': {'timespec', 'tm'},
    'sys/stat.h': {'stat'},
    'dirent.h': {'dirent'},
    'semaphore.h': {'sem_t'},
    'pthread.h': {
        'pthread_attr_t', 'pthread_mutex_t', 'pthread_cond_t', 'pthread_rwlock_t',
    },
}


@dataclass
class DefModule:
    name: str
    def_path: Path
    headers: list[str] = field(default_factory=list)
    header_filter: list[str] = field(default_factory=list)
    depends: list[str] = field(default_factory=list)

    @property
    def has_posix(self) -> bool:
        return 'posix' in self.depends


@dataclass
class Finding:
    module: str
    module_header: str
    include: str
    posix_header: str
    exposed_types: list[str]
    has_posix: bool


def strip_comments(text: str) -> str:
    text = re.sub(r'/\*.*?\*/', '', text, flags=re.S)
    text = re.sub(r'//[^\n]*', '', text)
    return text


def parse_posix_headers(posix_def: Path) -> set[str]:
    content = posix_def.read_text(encoding='utf-8', errors='ignore')
    block = content.split('headers =', 1)[1].split('linkerOpts', 1)[0]
    headers: set[str] = set()
    normalized = re.sub(r'\\\s*\n\s*', ' ', block)
    for token in normalized.split():
        token = token.strip()
        if token and not token.startswith('#'):
            headers.add(token)
    return headers


def parse_def_file(path: Path) -> DefModule:
    text = path.read_text(encoding='utf-8', errors='ignore')
    module = DefModule(name=path.stem, def_path=path)
    for field_name, attr in (
        ('headers', 'headers'),
        ('headerFilter', 'header_filter'),
        ('depends', 'depends'),
    ):
        match = re.search(rf'^{field_name}\s*=\s*(.+?)(?:\n(?![ \t])|\Z)', text, re.M | re.S)
        if not match:
            continue
        value = re.sub(r'\\\n\s*', ' ', match.group(1)).strip()
        setattr(module, attr, value.split())
    return module


def load_header_index(include_roots: Iterable[Path]) -> dict[str, str]:
    index: dict[str, str] = {}
    for root in include_roots:
        if not root.is_dir():
            continue
        for path in root.rglob('*.h'):
            rel = path.relative_to(root).as_posix()
            if rel not in index:
                index[rel] = path.read_text(encoding='utf-8', errors='ignore')
    return index


def resolve_posix_include(include: str, posix_headers: set[str]) -> str | None:
    if include in posix_headers:
        return include
    base = include.rsplit('/', 1)[-1]
    matches = [p for p in posix_headers if p == base or p.endswith('/' + base)]
    if len(matches) == 1:
        return matches[0]
    for candidate in (base, include):
        if candidate in posix_headers:
            return candidate
    return None


def match_header_filter(path: str, patterns: list[str]) -> bool:
    for pattern in patterns:
        if pattern.endswith('/**'):
            prefix = pattern[:-3]
            if path == prefix or path.startswith(prefix + '/'):
                return True
        elif fnmatch.fnmatch(path, pattern):
            return True
    return False


def read_posix_header(
    posix_header: str,
    header_index: dict[str, str],
    include_roots: list[Path],
) -> str:
    if posix_header in header_index:
        return header_index[posix_header]
    for root in include_roots:
        candidate = root / posix_header
        if candidate.is_file():
            return candidate.read_text(encoding='utf-8', errors='ignore')
    return ''


def extract_struct_types_from_header(
    posix_header: str,
    header_index: dict[str, str],
    posix_headers: set[str],
    include_roots: list[Path],
    depth: int = 0,
    seen: set[str] | None = None,
) -> set[str]:
    if seen is None:
        seen = set()
    if posix_header in seen or depth > 1:
        return set()
    seen.add(posix_header)

    content = read_posix_header(posix_header, header_index, include_roots)
    if not content:
        return set()

    types: set[str] = set()
    types.update(STRUCT_RE.findall(content))
    types.update(m.group(1) for m in TYPEDEF_STRUCT_RE.finditer(content))

    base = posix_header.rsplit('/', 1)[-1]
    types.update(KNOWN_STRUCT_TYPES.get(base, set()))
    types.update(KNOWN_STRUCT_TYPES.get(posix_header, set()))
    types -= LOCAL_TYPEDEF_NAMES

    if depth == 0:
        for inc in INCLUDE_RE.findall(content):
            resolved = resolve_posix_include(inc, posix_headers)
            if resolved:
                types.update(
                    extract_struct_types_from_header(
                        resolved, header_index, posix_headers, include_roots,
                        depth + 1, seen,
                    )
                )
    return types


def is_compile_only_posix(posix_header: str) -> bool:
    return posix_header.rsplit('/', 1)[-1] in COMPILE_ONLY_POSIX


def module_headers(module: DefModule, header_index: dict[str, str]) -> list[str]:
    patterns = module.header_filter or module.headers
    matched = [path for path in header_index if match_header_filter(path, patterns)]
    if matched:
        return sorted(matched)
    return [h for h in module.headers if h in header_index]


def scan_modules(
    def_dir: Path,
    posix_def: Path,
    include_roots: list[Path],
    include_review: bool,
    include_basic_review: bool,
) -> list[Finding]:
    posix_headers = parse_posix_headers(posix_def)
    header_index = load_header_index(include_roots)
    findings: list[Finding] = []

    for def_path in sorted(def_dir.glob('*.def')):
        module = parse_def_file(def_path)
        if module.name in SKIP_MODULES:
            continue

        mhs = module_headers(module, header_index)
        module_api_text = strip_comments('\n'.join(header_index[h] for h in mhs))
        seen_pairs: set[tuple[str, str, str]] = set()

        for mh in mhs:
            for include in INCLUDE_RE.findall(header_index[mh]):
                posix_header = resolve_posix_include(include, posix_headers)
                if not posix_header:
                    continue

                key = (mh, include, posix_header)
                if key in seen_pairs:
                    continue
                seen_pairs.add(key)

                candidate_types = extract_struct_types_from_header(
                    posix_header, header_index, posix_headers, include_roots,
                )
                exposed = sorted(
                    t for t in candidate_types
                    if re.search(rf'\bstruct\s+{re.escape(t)}\b|\b{re.escape(t)}\b', module_api_text)
                    and t not in LOCAL_TYPEDEF_NAMES
                )

                show_review = (
                    include_review
                    and not exposed
                    and (include_basic_review or not is_compile_only_posix(posix_header))
                )
                if exposed or show_review:
                    findings.append(Finding(
                        module=module.name,
                        module_header=mh,
                        include=include,
                        posix_header=posix_header,
                        exposed_types=exposed,
                        has_posix=module.has_posix,
                    ))

    return findings


def print_report(findings: list[Finding], include_review: bool, verbose_review: bool = False) -> int:
    by_module: dict[str, list[Finding]] = defaultdict(list)
    for finding in findings:
        by_module[finding.module].append(finding)

    missing: list[Finding] = []
    ok: list[Finding] = []
    review: list[Finding] = []

    for module in sorted(by_module):
        items = by_module[module]
        exposed_items = [f for f in items if f.exposed_types]
        if exposed_items:
            if items[0].has_posix:
                ok.extend(exposed_items)
            else:
                missing.extend(exposed_items)
        elif include_review:
            review.extend(items)

    print('=' * 72)
    print('NetConnection-like scan (struct types from posix.def in public API)')
    print('Excluded: size_t, off_t, and other local primitive typedefs')
    print('=' * 72)

    if missing:
        print('\n[ACTION] Missing depends=posix (API exposes POSIX struct types):')
        for f in missing:
            types = ', '.join(f.exposed_types)
            print(f'  {f.module}')
            print(f'    {f.module_header}: #{f.include}  types: {types}')
    else:
        print('\n[ACTION] None — no modules missing depends=posix with exposed POSIX struct types.')

    if ok:
        print('\n[OK] Already has depends=posix:')
        for f in ok:
            types = ', '.join(f.exposed_types)
            print(f'  {f.module}: #{f.include}  types: {types}')

    if include_review and review:
        print('\n[REVIEW] Direct non-basic posix #include, no struct type in API:')
        review_lines = [f for f in review if not f.exposed_types]
        cap = len(review_lines) if verbose_review else 30
        for f in review_lines[:cap]:
            print(f'  {f.module}: {f.module_header} -> #{f.include} ({f.posix_header})')
        if not verbose_review and len(review_lines) > cap:
            print(f'  ... and {len(review_lines) - cap} more (use --verbose-review)')

    print('\n' + '=' * 72)
    print(f'Summary: missing={len(missing)}, ok={len(ok)}, review={len(review)}')
    print('=' * 72)
    return 1 if missing else 0


def main() -> int:
    script_dir = Path(__file__).resolve().parent
    default_def_dir = script_dir / '../../platformLibs/src/platform/ohos'
    default_posix_def = default_def_dir / 'posix.def'

    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--def-dir', type=Path, default=default_def_dir.resolve())
    parser.add_argument('--posix-def', type=Path, default=default_posix_def.resolve())
    parser.add_argument('--ohos-sysroot', type=Path, action='append', default=[])
    parser.add_argument('--review', action='store_true')
    parser.add_argument('--include-basic', action='store_true')
    parser.add_argument('--verbose-review', action='store_true')
    args = parser.parse_args()

    include_roots = [p.resolve() for p in args.ohos_sysroot if p]
    if not include_roots:
        print('Error: provide at least one --ohos-sysroot (or use scan_posix_depends.sh)', file=sys.stderr)
        return 2
    if not args.posix_def.is_file() or not args.def_dir.is_dir():
        print('Error: def-dir or posix.def not found', file=sys.stderr)
        return 2

    include_review = args.review or args.verbose_review
    findings = scan_modules(
        args.def_dir, args.posix_def, include_roots,
        include_review, args.include_basic,
    )
    return print_report(findings, include_review, args.verbose_review)


if __name__ == '__main__':
    sys.exit(main())

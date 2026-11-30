#!/usr/bin/env python3
# Copyright (C) 2026 Huawei Device Co., Ltd.
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
#     http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.

"""Host-side stream symbolizer (product HOST path).

Assembles Raw samples from:
  - WebSocket binary opcode-2 payloads ( concatenated chunks OK)
  - optional JSONL of legacy KMPProfiler.rawSamples (base64)
 plus meta from KMPProfiler.start/stop (kmp-native-cpu-session-v1 with libkn.fbase).

Outputs CDP CPU Profile JSON (.cpuprofile) for Speedscope / DevTools with structured
callFrame.url / lineNumber / columnNumber (requirement §3.1.1.2, design §4.5.2).

Usage:
  python3 dfx-symbolize-session.py --meta meta.json --raw payloads.bin --libkn libkn.so -o out.cpuprofile

  # One capture directory (meta.json + payloads.bin or payloads.part-*.bin / payloads.parts.txt):
  python3 dfx-symbolize-session.py --dir ./cpu_host_long --libkn /path/libkn.so
"""

from __future__ import annotations

import argparse
import base64
import glob
import json
import os
import re
import struct
import subprocess
import sys
from dataclasses import dataclass

DEFAULT_LLVM = "/Applications/DevEco-Studio.app/Contents/sdk/default/openharmony/native/llvm/bin"
DEFAULT_INTERVAL_US = 1000
MAGIC = 0x33523033
MAX_DEPTH = 256
WIRE_HDR = struct.Struct("<QQHH")  # ts, tid, depth, flags — 20B, no pad
PAUSE_REC = struct.Struct("<QQII")  # startNs, endNs, reason, flags — 24B
SAMPLE_V1 = struct.Struct("<QQHH4x" + "Q" * 128)
assert WIRE_HDR.size == 20
assert PAUSE_REC.size == 24
assert SAMPLE_V1.size == 8 + 8 + 2 + 2 + 4 + 128 * 8

# Same RA window as dfx-symbolize.py / runtime PC adjustment.
CANDIDATE_DELTAS = (-1, 0, 1, 2, 4, 8, 12, 16, 24, 32, 48, 64)
BOGUS_FILES = {"", "??", "out"}

EXIT_USAGE = 2
EXIT_BUILD_ID_READ = 3
EXIT_BUILD_ID_MISMATCH = 4
EXIT_SYMBOLIZER = 5


@dataclass(frozen=True)
class ResolvedFrame:
    function_name: str
    url: str
    line_number: int
    column_number: int
    resolved: bool
    node_key: int


def resolve_raw_paths(capture_dir: str) -> list[str]:
    """payloads.bin, or sorted payloads.part-*.bin, or payloads.parts.txt manifest."""
    base = os.path.abspath(capture_dir)
    manifest = os.path.join(base, "payloads.parts.txt")
    if os.path.isfile(manifest):
        paths: list[str] = []
        with open(manifest, "r", encoding="utf-8") as f:
            for line in f:
                p = line.strip()
                if not p:
                    continue
                if os.path.isfile(p):
                    paths.append(p)
                elif os.path.isfile(os.path.join(base, p)):
                    paths.append(os.path.join(base, p))
                else:
                    print("WARN: skip missing part %s" % p, file=sys.stderr)
        if paths:
            return paths
    parts = sorted(glob.glob(os.path.join(base, "payloads.part-*.bin")))
    if parts:
        return parts
    single = os.path.join(base, "payloads.bin")
    if os.path.isfile(single):
        return [single]
    return []


def parse_args():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument(
        "--dir",
        default="",
        help="capture out-dir (sets --meta/--raw/--out when omitted): meta.json + payloads*",
    )
    ap.add_argument("--meta", default="", help="JSON with libkn.fbase / intervalUs (start/stop result.meta)")
    ap.add_argument("--events", default="", help="JSONL of KMPProfiler.rawSamples params objects")
    ap.add_argument("--raw", nargs="*", default=[], help="binary sr003-raw-v2 (or v1) chunk files")
    ap.add_argument("--libkn", required=True, help="unstripped or .debug libkn.so matching buildId")
    ap.add_argument("--out", "-o", default="", help="default: <dir>/profile.cpuprofile or sr003_host.cpuprofile")
    ap.add_argument("--llvm-bin", default=os.environ.get("DFX_LLVM_BIN", DEFAULT_LLVM))
    ap.add_argument(
        "--skip-build-id-check",
        action="store_true",
        help="do not compare meta libkn.buildId with ELF GNU build-id (tests only)",
    )
    ap.add_argument(
        "--allow-partial-symbolize",
        action="store_true",
        help="emit cpuprofile with hex fallbacks when llvm-symbolizer fails",
    )
    return ap.parse_args()


def load_meta(path: str) -> dict:
    with open(path, "r", encoding="utf-8") as f:
        meta = json.load(f)
    # Allow wrapping { "meta": {...} } from stop result
    if "libkn" not in meta and isinstance(meta.get("meta"), dict):
        meta = meta["meta"]
    return meta


def parse_interval_us(meta: dict) -> int:
    """Canonical key intervalUs; accept legacy IntervalUs from older device builds."""
    for key in ("intervalUs", "IntervalUs", "samplingIntervalUs"):
        if key in meta and meta[key] is not None:
            return int(meta[key])
    return DEFAULT_INTERVAL_US


def parse_fbase(meta: dict) -> int:
    libkn = meta.get("libkn") or {}
    fb = libkn.get("fbase") or meta.get("fbase") or "0"
    if isinstance(fb, int):
        return fb
    s = str(fb).strip().lower()
    return int(s, 16) if s.startswith("0x") else int(s, 0)


def normalize_build_id(value: str) -> str:
    s = str(value or "").strip().lower()
    if s.startswith("0x"):
        s = s[2:]
    return s.replace("-", "")


def image_kind(path: str) -> str:
    """elf, macho, or unknown. Mach-O includes universal (fat) binaries."""
    try:
        with open(path, "rb") as handle:
            magic = handle.read(4)
    except OSError:
        return "unknown"
    if magic == b"\x7fELF":
        return "elf"
    if magic in (b"\xcf\xfa\xed\xfe", b"\xfe\xed\xfa\xcf", b"\xca\xfe\xba\xbe", b"\xbe\xba\xfe\xca"):
        return "macho"
    return "unknown"


def _macho_slice(data: bytes) -> bytes:
    """Thin the file to one Mach-O. Prefer arm64, then the first slice."""
    if len(data) < 8:
        return data
    if struct.unpack_from("<I", data, 0)[0] == 0xFEEDFACF:
        return data
    if data[:4] not in (b"\xca\xfe\xba\xbe", b"\xbe\xba\xfe\xca"):
        return data
    nfat = struct.unpack_from(">I", data, 4)[0]
    first = b""
    for index in range(nfat):
        cursor = 8 + index * 20
        if cursor + 20 > len(data):
            break
        cputype, _, slice_off, slice_size, _ = struct.unpack_from(">IIIII", data, cursor)
        end = slice_off + slice_size
        if end > len(data):
            continue
        blob = data[slice_off:end]
        if not first:
            first = blob
        if cputype == 0x0100000C:  # CPU_TYPE_ARM64
            return blob
    return first or data


def macho_text_vmaddr_and_uuid(path: str) -> tuple[int, str]:
    """Preferred __TEXT vmaddr and LC_UUID hex (no dashes). (0, "") when absent."""
    try:
        with open(path, "rb") as handle:
            data = handle.read()
    except OSError:
        return 0, ""
    blob = _macho_slice(data)
    if len(blob) < 32 or struct.unpack_from("<I", blob, 0)[0] != 0xFEEDFACF:
        return 0, ""
    ncmds = struct.unpack_from("<I", blob, 16)[0]
    cursor = 32
    vmaddr = 0
    uuid = ""
    for _ in range(ncmds):
        if cursor + 8 > len(blob):
            break
        cmd, cmdsize = struct.unpack_from("<II", blob, cursor)
        if cmdsize < 8 or cursor + cmdsize > len(blob):
            break
        if cmd == 0x19 and cmdsize >= 72:  # LC_SEGMENT_64
            segname = blob[cursor + 8:cursor + 24].split(b"\x00", 1)[0]
            if segname == b"__TEXT":
                vmaddr = struct.unpack_from("<Q", blob, cursor + 24)[0]
        elif cmd == 0x1B and cmdsize >= 24:  # LC_UUID
            uuid = blob[cursor + 8:cursor + 24].hex()
        cursor += cmdsize
    return vmaddr, uuid


def symbolizer_bias(path: str) -> int:
    """Address added to a file offset before llvm-symbolizer.

    ELF ET_DYN images are linked at 0, so pc - fbase is already the query address.
    Mach-O executables keep __TEXT at a non-zero preferred vmaddr (arm64 kexe: 0x100000000).
    """
    if image_kind(path) != "macho":
        return 0
    vmaddr, _ = macho_text_vmaddr_and_uuid(path)
    return vmaddr


def read_elf_build_id(elf_path: str, llvm_bin: str) -> str:
    """Return lowercase hex GNU build-id without 0x prefix, or \"\"."""
    readobj = os.path.join(llvm_bin, "llvm-readobj")
    if os.path.isfile(readobj):
        proc = subprocess.run([readobj, "-n", elf_path], capture_output=True, text=True)
        if proc.returncode == 0:
            for line in proc.stdout.splitlines():
                mobj = re.search(r"Build ID:\s*([0-9a-fA-F]+)", line)
                if mobj:
                    return normalize_build_id(mobj.group(1))
                mobj = re.search(r"GNU\s+0x([0-9a-fA-F]+)", line)
                if mobj:
                    return normalize_build_id(mobj.group(1))
    for tool in ("readelf", "llvm-readelf"):
        binary = os.path.join(llvm_bin, tool)
        if not os.path.isfile(binary):
            continue
        proc = subprocess.run([binary, "-n", elf_path], capture_output=True, text=True)
        if proc.returncode != 0:
            continue
        for line in proc.stdout.splitlines():
            mobj = re.search(r"Build ID:\s*([0-9a-fA-F]+)", line)
            if mobj:
                return normalize_build_id(mobj.group(1))
    return ""


def verify_build_id(meta: dict, libkn_path: str, llvm_bin: str, skip: bool) -> None:
    if skip:
        return
    libkn = meta.get("libkn") or {}
    expected = normalize_build_id(libkn.get("buildId") or meta.get("buildId") or "")
    if not expected:
        print("WARN: meta has no libkn.buildId — skipping build-id verification", file=sys.stderr)
        return
    kind = image_kind(libkn_path)
    if kind == "macho":
        _, actual = macho_text_vmaddr_and_uuid(libkn_path)
        if not actual:
            print(
                "WARN: Mach-O has no LC_UUID in %s — skipping build-id verification" % libkn_path,
                file=sys.stderr,
            )
            return
        label = "mach-o"
    elif kind == "elf":
        actual = read_elf_build_id(libkn_path, llvm_bin)
        if not actual:
            print("ERROR: could not read GNU build-id from %s" % libkn_path, file=sys.stderr)
            sys.exit(EXIT_BUILD_ID_READ)
        label = "elf"
    else:
        print("WARN: unrecognized image %s — skipping build-id verification" % libkn_path, file=sys.stderr)
        return
    if actual != expected:
        print(
            "ERROR: build-id mismatch: meta=%s %s=%s (wrong libkn or stale meta.json)"
            % (expected, label, actual),
            file=sys.stderr,
        )
        sys.exit(EXIT_BUILD_ID_MISMATCH)


def libkn_offset(pc: int, fbase: int) -> int | None:
    """Return offset in libkn only when pc is at or above the recorded load base."""
    if pc < fbase:
        return None
    return pc - fbase


def pick_inline_chain(candidates: list[int], resolved: dict[int, list[dict]]) -> tuple[int, list[dict]] | None:
    """Best inline chain for one stack PC (score: line+file > file > name-only)."""
    best = None
    for candidate in candidates:
        chain = resolved.get(candidate)
        if not chain:
            continue
        head = chain[0]
        file_name = head.get("FileName") or ""
        line = int(head.get("Line") or 0)
        if line > 0 and file_name not in BOGUS_FILES:
            score = 2
        elif file_name not in BOGUS_FILES:
            score = 1
        elif head.get("FunctionName"):
            score = 0
        else:
            continue
        if best is None or score > best[0]:
            best = (score, candidate, chain)
        if score == 2:
            break
    if best is None:
        return None
    return best[1], best[2]


def symbolize_addresses(
    libkn: str, addresses: list[int], llvm_bin: str, bias: int = 0
) -> tuple[dict[int, list[dict]], str | None]:
    """File-offset -> inline symbol chain. `bias` is the Mach-O __TEXT vmaddr (0 for ELF)."""
    if not addresses:
        return {}, None
    if not os.path.isfile(libkn):
        return {}, "image missing: %s" % libkn
    binary = os.path.join(llvm_bin, "llvm-symbolizer")
    if not os.path.isfile(binary):
        return {}, "llvm-symbolizer missing at %s" % binary
    uniq = sorted(set(addresses))
    proc = subprocess.run(
        [binary, "--obj=" + libkn, "--output-style=JSON", "--functions=linkage", "--inlines"],
        input="\n".join("0x%x" % (a + bias) for a in uniq) + "\n",
        capture_output=True,
        text=True,
    )
    if proc.returncode != 0:
        err = (proc.stderr or proc.stdout or "").strip()
        return {}, "llvm-symbolizer exit %d: %s" % (proc.returncode, err or "no output")
    resolved: dict[int, list[dict]] = {}
    for line in proc.stdout.splitlines():
        line = line.strip()
        if not line.startswith("{"):
            continue
        try:
            payload = json.loads(line)
        except ValueError:
            continue
        try:
            address = int(str(payload.get("Address", "0")), 0)
        except (TypeError, ValueError):
            continue
        if address >= bias:
            address -= bias
        chain = payload.get("Symbol") or []
        if chain:
            resolved[address] = chain
    return resolved, None


def materialize_frame(query_off: int, resolved: dict[int, list[dict]]) -> ResolvedFrame:
    candidates = [query_off + delta for delta in CANDIDATE_DELTAS if query_off + delta >= 0]
    picked = pick_inline_chain(candidates, resolved)
    if not picked:
        return ResolvedFrame(
            "libkn.so+0x%x" % query_off, "", -1, -1, False, query_off
        )
    _, chain = picked
    head = chain[0]
    fn = (head.get("FunctionName") or "").strip()
    if not fn or fn == "??":
        return ResolvedFrame(
            "libkn.so+0x%x" % query_off, "", -1, -1, False, query_off
        )
    file_name = head.get("FileName") or ""
    line = int(head.get("Line") or 0)
    column = int(head.get("Column") or 0)
    if file_name in BOGUS_FILES or line <= 0:
        return ResolvedFrame(fn, "", -1, -1, True, query_off)
    col = column if column > 0 else -1
    return ResolvedFrame(fn, file_name, line, col, True, query_off)


def symbolize_query_offsets(
    libkn: str, query_offsets: list[int], llvm_bin: str, bias: int = 0
) -> tuple[dict[int, ResolvedFrame], str | None]:
    """Map each sample offset (before RA adjust) to a ResolvedFrame."""
    if not query_offsets:
        return {}, None
    all_addrs: list[int] = []
    for off in query_offsets:
        all_addrs.extend(off + delta for delta in CANDIDATE_DELTAS if off + delta >= 0)
    resolved, err = symbolize_addresses(libkn, sorted(set(all_addrs)), llvm_bin, bias)
    if err:
        return {}, err
    out: dict[int, ResolvedFrame] = {}
    for off in sorted(set(query_offsets)):
        out[off] = materialize_frame(off, resolved)
    return out, None


def frame_for_pc(pc: int, fbase: int, sym: dict[int, ResolvedFrame]) -> ResolvedFrame:
    off = libkn_offset(pc, fbase)
    if off is None:
        return ResolvedFrame("0x%x" % pc, "", -1, -1, False, pc)
    if off in sym:
        return sym[off]
    return ResolvedFrame("libkn.so+0x%x" % off, "", -1, -1, False, off)


def decode_wire_chunk(blob: bytes) -> tuple[list[dict], list[dict]]:
    """Concatenated sr003-raw-v2 samples and v3 pause chunks."""
    samples = []
    pauses = []
    off = 0
    while off + 8 <= len(blob):
        magic, ver, count = struct.unpack_from("<IHH", blob, off)
        if magic != MAGIC:
            if off == 0:
                print("WARN: bad magic 0x%x (want 0x%x)" % (magic, MAGIC), file=sys.stderr)
            break
        off += 8
        if ver == 3:
            for _ in range(count):
                if off + PAUSE_REC.size > len(blob):
                    return samples, pauses
                start, end, reason, flags = PAUSE_REC.unpack_from(blob, off)
                off += PAUSE_REC.size
                pauses.append(
                    {
                        "startNs": start,
                        "endNs": end,
                        "reason": reason,
                        "reasonName": "GC_STW" if reason == 1 else str(reason),
                        "flags": flags,
                    }
                )
        elif ver == 2:
            for _ in range(count):
                if off + WIRE_HDR.size > len(blob):
                    return samples, pauses
                ts, tid, depth, flags = WIRE_HDR.unpack_from(blob, off)
                off += WIRE_HDR.size
                if depth > MAX_DEPTH:
                    print("WARN: bad depth %d" % depth, file=sys.stderr)
                    return samples, pauses
                need = depth * 8
                if off + need > len(blob):
                    return samples, pauses
                pcs = list(struct.unpack_from("<%dQ" % depth, blob, off)) if depth else []
                off += need
                samples.append({"ts": ts, "tid": tid, "flags": flags, "pcs": pcs})
        elif ver == 1:
            for _ in range(count):
                if off + SAMPLE_V1.size > len(blob):
                    return samples, pauses
                fields = SAMPLE_V1.unpack_from(blob, off)
                off += SAMPLE_V1.size
                ts, tid, depth, flags = fields[0], fields[1], fields[2], fields[3]
                pcs = list(fields[4 : 4 + min(depth, 128)])
                samples.append({"ts": ts, "tid": tid, "flags": flags, "pcs": pcs})
        else:
            print("WARN: unsupported wire version %d" % ver, file=sys.stderr)
            break
    return samples, pauses


def load_samples(events_path: str, raw_paths: list[str]) -> tuple[list[dict], list[dict]]:
    samples: list[dict] = []
    pauses: list[dict] = []
    if events_path:
        with open(events_path, "r", encoding="utf-8") as f:
            for line in f:
                line = line.strip()
                if not line:
                    continue
                obj = json.loads(line)
                params = obj.get("params", obj)
                data_b64 = params.get("data")
                if not data_b64:
                    continue
                blob = base64.b64decode(data_b64)
                s, p = decode_wire_chunk(blob)
                samples.extend(s)
                pauses.extend(p)
    for path in raw_paths:
        with open(path, "rb") as f:
            s, p = decode_wire_chunk(f.read())
            samples.extend(s)
            pauses.extend(p)
    samples.sort(key=lambda s: s["ts"])
    pauses.sort(key=lambda m: m["startNs"])
    return samples, pauses


class SymbolCache:
    """Incremental offset → ResolvedFrame map (persisted across stream-symbolize chunks)."""

    def __init__(self) -> None:
        self._m: dict[int, ResolvedFrame] = {}

    def load(self, path: str) -> None:
        if not path or not os.path.isfile(path):
            return
        with open(path, "r", encoding="utf-8") as f:
            data = json.load(f)
        if not isinstance(data, dict):
            return
        for k, v in data.items():
            if isinstance(v, dict):
                self._m[int(k, 0)] = ResolvedFrame(
                    v.get("functionName", ""),
                    v.get("url", ""),
                    int(v.get("lineNumber", -1)),
                    int(v.get("columnNumber", -1)),
                    bool(v.get("resolved", False)),
                    int(v.get("nodeKey", int(k, 0))),
                )

    def save(self, path: str) -> None:
        if not path:
            return
        os.makedirs(os.path.dirname(os.path.abspath(path)) or ".", exist_ok=True)
        payload = {
            str(k): {
                "functionName": v.function_name,
                "url": v.url,
                "lineNumber": v.line_number,
                "columnNumber": v.column_number,
                "resolved": v.resolved,
                "nodeKey": v.node_key,
            }
            for k, v in sorted(self._m.items())
        }
        with open(path, "w", encoding="utf-8") as f:
            json.dump(payload, f)

    def update(self, mapping: dict[int, ResolvedFrame]) -> None:
        self._m.update(mapping)

    def as_dict(self) -> dict[int, ResolvedFrame]:
        return self._m

    def resolve_missing(
        self, libkn: str, offsets: list[int], llvm_bin: str, bias: int = 0
    ) -> tuple[int, str | None]:
        need = sorted(set(o for o in offsets if o >= 0 and o not in self._m))
        if not need:
            return 0, None
        mapping, err = symbolize_query_offsets(libkn, need, llvm_bin, bias)
        if err:
            return len(need), err
        self.update(mapping)
        return len(need), None


class ProfileAccumulator:
    """Merge sample streams into one CDP CPUProfile (stream-symbolize / chunked ingest)."""

    def __init__(self, interval_us: int, fbase: int, sym: dict[int, ResolvedFrame]) -> None:
        self.interval_us = interval_us
        self.fbase = fbase
        self.sym = sym
        self.nodes: list[dict] = [
            {
                "id": 1,
                "callFrame": {
                    "functionName": "(root)",
                    "scriptId": "0",
                    "url": "",
                    "lineNumber": -1,
                    "columnNumber": -1,
                },
                "children": [],
            }
        ]
        self.node_by_key: dict[tuple, int] = {}
        self.sample_ids: list[int] = []
        self.time_deltas: list[int] = []
        self.pauses: list[dict] = []
        self.first_ts: int | None = None
        self.last_ts: int | None = None
        self.sample_count = 0
        self.kmp_thread_ids: list[int] = []
        self.resolved_frames = 0
        self.fallback_frames = 0

    def _ensure_stack(self, pcs_desc: list[int]) -> int:
        parent = 1
        for pc in reversed(pcs_desc):
            fr = frame_for_pc(pc, self.fbase, self.sym)
            if fr.resolved:
                self.resolved_frames += 1
            else:
                self.fallback_frames += 1
            key = (parent, fr.function_name, fr.url, fr.line_number, fr.node_key)
            nid = self.node_by_key.get(key)
            if nid is None:
                nid = len(self.nodes) + 1
                self.nodes.append(
                    {
                        "id": nid,
                        "callFrame": {
                            "functionName": fr.function_name,
                            "scriptId": "0",
                            "url": fr.url,
                            "lineNumber": fr.line_number,
                            "columnNumber": fr.column_number,
                        },
                        "children": [],
                        "parent": parent,
                    }
                )
                self.nodes[parent - 1].setdefault("children", []).append(nid)
                self.node_by_key[key] = nid
            parent = nid
        return parent

    def ingest_pauses(self, pauses: list[dict]) -> None:
        self.pauses.extend(pauses)

    def ingest_samples(self, samples: list[dict]) -> None:
        for s in samples:
            pcs = [p for p in s["pcs"] if p]
            leaf = self._ensure_stack(pcs) if pcs else 1
            self.sample_ids.append(leaf)
            ts = s["ts"]
            if self.first_ts is None:
                self.first_ts = ts
            if self.last_ts is None:
                self.time_deltas.append(0)
            else:
                delta = int(max((ts - self.last_ts) // 1000, 1))
                self.time_deltas.append(delta)
            self.last_ts = ts
            self.sample_count += 1
            self.kmp_thread_ids.append(int(s.get("tid") or 0))

    def to_cpuprofile(self) -> dict:
        if not self.sample_ids:
            self.sample_ids = [1]
            self.time_deltas = [0]
            self.kmp_thread_ids = [0]
        start_us = self.first_ts // 1000 if self.first_ts is not None else 0
        return {
            "nodes": self.nodes,
            "startTime": start_us,
            "endTime": start_us + sum(self.time_deltas),
            "samples": self.sample_ids,
            "timeDeltas": self.time_deltas,
            "kmpThreadIds": self.kmp_thread_ids,
            "_dfx": {
                "format": "kmp-host-cpuprofile-v1",
                "intervalUs": self.interval_us,
                "fbase": hex(self.fbase),
                "sampleCount": self.sample_count,
                "pauseMarkers": self.pauses,
                "kmpThreadIds": self.kmp_thread_ids,
                "symbolizeResolvedFrames": self.resolved_frames,
                "symbolizeFallbackFrames": self.fallback_frames,
            },
        }


def collect_offsets(samples: list[dict], fbase: int) -> list[int]:
    offsets: list[int] = []
    for s in samples:
        for pc in s["pcs"]:
            if not pc:
                continue
            off = libkn_offset(pc, fbase)
            if off is not None:
                offsets.append(off)
    return offsets


def ingest_raw_bytes(
    blob: bytes,
    acc: ProfileAccumulator,
    cache: SymbolCache,
    libkn: str,
    llvm_bin: str,
    fbase: int,
    bias: int = 0,
) -> tuple[int, int, str | None]:
    samples, pauses = decode_wire_chunk(blob)
    if pauses:
        acc.ingest_pauses(pauses)
    if not samples:
        return 0, 0, None
    offsets = collect_offsets(samples, fbase)
    newly, err = cache.resolve_missing(libkn, offsets, llvm_bin, bias)
    acc.sym = cache.as_dict()
    acc.ingest_samples(samples)
    return len(samples), newly, err


def ingest_raw_path(
    path: str,
    acc: ProfileAccumulator,
    cache: SymbolCache,
    libkn: str,
    llvm_bin: str,
    fbase: int,
    bias: int = 0,
) -> tuple[int, int, str | None]:
    with open(path, "rb") as f:
        return ingest_raw_bytes(f.read(), acc, cache, libkn, llvm_bin, fbase, bias)


def build_cpuprofile(
    samples: list[dict],
    interval_us: int,
    fbase: int,
    sym: dict[int, ResolvedFrame],
    pauses: list[dict] | None = None,
) -> dict:
    acc = ProfileAccumulator(interval_us, fbase, sym)
    if pauses:
        acc.ingest_pauses(pauses)
    acc.ingest_samples(samples)
    return acc.to_cpuprofile()


def main() -> int:
    args = parse_args()
    meta_path = args.meta
    raw_paths = list(args.raw)
    out_path = args.out

    if args.dir:
        base = os.path.abspath(args.dir)
        if not meta_path:
            meta_path = os.path.join(base, "meta.json")
        if not raw_paths:
            raw_paths = resolve_raw_paths(base)
        if not out_path:
            out_path = os.path.join(base, "profile.cpuprofile")
    if not meta_path:
        print("ERROR: need --meta or --dir", file=sys.stderr)
        return EXIT_USAGE
    if not os.path.isfile(meta_path):
        print("ERROR: missing meta %s" % meta_path, file=sys.stderr)
        return EXIT_USAGE
    if not raw_paths:
        print("ERROR: need --raw files or --dir with payloads.bin / payloads.part-*.bin", file=sys.stderr)
        return EXIT_USAGE
    if not out_path:
        out_path = "sr003_host.cpuprofile"
    if not os.path.isfile(args.libkn):
        print("ERROR: libkn image not found: %s" % args.libkn, file=sys.stderr)
        return EXIT_USAGE

    meta = load_meta(meta_path)
    fbase = parse_fbase(meta)
    interval_us = parse_interval_us(meta)
    bias = symbolizer_bias(args.libkn)
    verify_build_id(meta, args.libkn, args.llvm_bin, args.skip_build_id_check)
    samples, pauses = load_samples(args.events, raw_paths)
    if not samples and not pauses:
        print("ERROR: no samples or pause markers decoded", file=sys.stderr)
        return EXIT_USAGE
    sym: dict[int, ResolvedFrame] = {}
    sym_err: str | None = None
    if samples:
        offsets = collect_offsets(samples, fbase)
        sym, sym_err = symbolize_query_offsets(args.libkn, sorted(set(offsets)), args.llvm_bin, bias)
        if sym_err and not args.allow_partial_symbolize:
            print("ERROR: %s" % sym_err, file=sys.stderr)
            return EXIT_SYMBOLIZER
        if sym_err:
            print("WARN: %s — using address fallbacks" % sym_err, file=sys.stderr)
            sym = {}
    profile = build_cpuprofile(samples, interval_us, fbase, sym, pauses)
    with open(out_path, "w", encoding="utf-8") as f:
        json.dump(profile, f)
    pause_path = os.path.join(os.path.dirname(os.path.abspath(out_path)) or ".", "pause_markers.json")
    with open(pause_path, "w", encoding="utf-8") as f:
        json.dump(pauses, f, indent=2)
    resolved = sum(1 for v in sym.values() if v.resolved)
    print(
        "wrote %s (raw_files=%d) samples=%d resolved=%d/%d intervalUs=%d pauses=%d → %s"
        % (
            out_path,
            len(raw_paths),
            len(samples),
            resolved,
            len(set(collect_offsets(samples, fbase))) if samples else 0,
            interval_us,
            len(pauses),
            pause_path,
        )
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
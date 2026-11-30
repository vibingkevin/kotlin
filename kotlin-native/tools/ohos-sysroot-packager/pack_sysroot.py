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

"""Copy OHOS/HMS sysroots, apply CInterop patches, and pack archives."""

from __future__ import annotations

import argparse
import json
import re
import shutil
import sys
import tarfile
import zipfile
from dataclasses import dataclass
from pathlib import Path
from typing import Callable, Dict, List, Optional


@dataclass
class PatchResult:
    rel_path: str
    applied: bool
    message: str
    # True when a patch listed for this sysroot could not be applied: the header is
    # absent, or its format changed so the pattern no longer matches.
    failed: bool = False


DEFAULT_ARCHIVE_FORMATS = ("tar.gz", "zip")


@dataclass
class SysrootSpec:
    name: str
    source: Path
    bundle_name: str
    archive_formats: tuple[str, ...]
    patch_set: str


def patch_native_node(content: str) -> tuple[str, bool]:
    if "ArkUI_StatesChangeHandler" in content:
        return content, False

    pattern = re.compile(
        r"ArkUI_ErrorCode OH_ArkUI_AddSupportedUIStates\(ArkUI_NodeHandle node, int32_t uiStates,\s*"
        r"void \(statesChangeHandler\)\(int32_t currentStates, void\* userData\), bool excludeInner, void\* userData\)\s*"
        r"__attribute__\(\(__availability__\(ohos, introduced=20\.0\.0\)\)\);",
        re.MULTILINE,
    )
    replacement = (
        "typedef void (*ArkUI_StatesChangeHandler)(int32_t currentStates, void* userData);\n\n"
        "ArkUI_ErrorCode OH_ArkUI_AddSupportedUIStates(ArkUI_NodeHandle node, int32_t uiStates,\n"
        "  ArkUI_StatesChangeHandler statesChangeHandler, bool excludeInner, void* userData)\n"
        "    __attribute__((__availability__(ohos, introduced=20.0.0)));"
    )
    new_content, count = pattern.subn(replacement, content, count=1)
    if count == 0:
        raise RuntimeError("native_node.h: unpatched OH_ArkUI_AddSupportedUIStates signature not found")
    return new_content, True


def patch_hitrace_trace(content: str) -> tuple[str, bool]:
    if re.search(r"typedef struct HiTraceId\s*\{\s*uint64_t part0;", content, re.MULTILINE):
        return content, False

    pattern = re.compile(
        r"typedef struct HiTraceId \{.*?#else\s*"
        r"#error \"ERROR: No BIG_LITTLE_ENDIAN defines\.\"\s*"
        r"#endif\s*"
        r"\} HiTraceId;",
        re.DOTALL,
    )
    replacement = (
        "typedef struct HiTraceId {\n"
        "        uint64_t part0;\n"
        "        uint64_t part1;\n"
        "} HiTraceId;"
    )
    new_content, count = pattern.subn(replacement, content, count=1)
    if count == 0:
        # Fallback: simpler bit-field struct without preprocessor branches
        fallback = re.compile(r"typedef struct HiTraceId \{[^}]*:\s*\d+;[^}]*\} HiTraceId;", re.DOTALL)
        new_content, count = fallback.subn(replacement, content, count=1)
    if count == 0:
        raise RuntimeError("hitrace/trace.h: HiTraceId bit-field struct not found")
    return new_content, True


def patch_malloc_h(content: str) -> tuple[str, bool]:
    if re.search(r"struct mallinfo \{\s*size_t arena;", content, re.MULTILINE):
        return content, False

    pattern = re.compile(
        r"struct mallinfo \{\s*"
        r"int arena;\s*"
        r"int ordblks;\s*"
        r"int smblks;\s*"
        r"int hblks;\s*"
        r"int hblkhd;\s*"
        r"int usmblks;\s*"
        r"int fsmblks;\s*"
        r"int uordblks;\s*"
        r"int fordblks;\s*"
        r"int keepcost;\s*"
        r"\};",
        re.MULTILINE,
    )
    replacement = (
        "struct mallinfo {\n"
        "  size_t arena;\n"
        "  size_t ordblks;\n"
        "  size_t smblks;\n"
        "  size_t hblks;\n"
        "  size_t hblkhd;\n"
        "  size_t usmblks;\n"
        "  size_t fsmblks;\n"
        "  size_t uordblks;\n"
        "  size_t fordblks;\n"
        "  size_t keepcost;\n"
        "};"
    )
    new_content, count = pattern.subn(replacement, content, count=1)
    if count == 0:
        raise RuntimeError("malloc.h: struct mallinfo with int fields not found")
    return new_content, True


PatchList = List[tuple[str, Callable[[str], tuple[str, bool]]]]

# Patches are scoped per sysroot: the HMS sysroot ships only its own Kit headers and none
# of the OHOS base headers, so a missing file can be treated as a failure rather than a skip.
PATCH_SETS: Dict[str, PatchList] = {
    "ohos": [
        ("usr/include/arkui/native_node.h", patch_native_node),
        ("usr/include/hitrace/trace.h", patch_hitrace_trace),
        ("usr/include/malloc.h", patch_malloc_h),
    ],
    "hms": [],
}


def apply_patches(bundle_root: Path, patches: PatchList) -> List[PatchResult]:
    results: List[PatchResult] = []
    for rel_path, patch_fn in patches:
        file_path = bundle_root / rel_path
        if not file_path.is_file():
            results.append(PatchResult(rel_path, False, "error: file not found in sysroot", failed=True))
            continue
        original = file_path.read_text(encoding="utf-8", errors="replace")
        try:
            updated, applied = patch_fn(original)
        except RuntimeError as exc:
            results.append(PatchResult(rel_path, False, f"error: {exc}", failed=True))
            continue
        if applied:
            file_path.write_text(updated, encoding="utf-8")
            results.append(PatchResult(rel_path, True, "patched"))
        else:
            results.append(PatchResult(rel_path, False, "already patched"))
    return results


def resolve_source_root(source: Path, bundle_name: str) -> Path:
    if not source.exists():
        raise FileNotFoundError(f"Source not found: {source}")

    if not source.is_dir():
        raise ValueError(
            f"Source must be an unpacked sysroot directory, not an archive: {source}\n"
            f"Extract the archive first, then point sysroots[].source at the directory."
        )

    if (source / bundle_name / "usr").is_dir():
        return source / bundle_name
    if (source / "usr").is_dir():
        return source
    raise RuntimeError(
        f"Cannot locate usr/ under {source} (expected {source}/usr or {source}/{bundle_name}/usr)"
    )


def stage_bundle(source_root: Path, staging_parent: Path, bundle_name: str) -> Path:
    bundle_dest = staging_parent / bundle_name
    if bundle_dest.exists():
        shutil.rmtree(bundle_dest)
    shutil.copytree(source_root, bundle_dest)
    return bundle_dest


def create_tar_gz(source_dir: Path, bundle_name: Path, output_file: Path) -> None:
    output_file.parent.mkdir(parents=True, exist_ok=True)
    with tarfile.open(output_file, "w:gz") as tar:
        tar.add(source_dir, arcname=bundle_name.name)


def create_zip(source_dir: Path, bundle_name: Path, output_file: Path) -> None:
    output_file.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(output_file, "w", compression=zipfile.ZIP_DEFLATED) as zf:
        for path in sorted(source_dir.rglob("*")):
            if path.is_file():
                arcname = Path(bundle_name.name) / path.relative_to(source_dir)
                zf.write(path, arcname.as_posix())


def output_name_for(bundle_name: str, archive_format: str) -> str:
    fmt = archive_format.lower()
    if fmt in ("tar.gz", "tgz"):
        return f"{bundle_name}.tar.gz"
    if fmt == "zip":
        return f"{bundle_name}.zip"
    raise ValueError(f"Unsupported archive format: {archive_format}")


def write_archive(
    bundle_staging: Path,
    output_dir: Path,
    bundle_name: str,
    archive_format: str,
) -> Path:
    output_file = output_dir / output_name_for(bundle_name, archive_format)
    fmt = archive_format.lower()
    if fmt in ("tar.gz", "tgz"):
        create_tar_gz(bundle_staging, bundle_staging, output_file)
    elif fmt == "zip":
        create_zip(bundle_staging, bundle_staging, output_file)
    else:
        raise ValueError(f"Unsupported archive format: {archive_format}")
    return output_file


def pack_one(
    spec: SysrootSpec,
    output_dir: Path,
    work_dir: Path,
    keep_work: bool,
) -> List[Path]:
    print(f"\n=== {spec.name}: {spec.bundle_name} ===")
    source_root = resolve_source_root(spec.source, spec.bundle_name)
    print(f"  source root: {source_root}")

    staging_parent = work_dir / spec.name
    staging_parent.mkdir(parents=True, exist_ok=True)
    bundle_staging = stage_bundle(source_root, staging_parent, spec.bundle_name)

    patches = PATCH_SETS[spec.patch_set]
    if not patches:
        print(f"  no patches defined for patch set '{spec.patch_set}'")
    patch_results = apply_patches(bundle_staging, patches)
    for result in patch_results:
        if result.applied:
            status = "APPLY"
        elif result.failed:
            status = "FAIL "
        else:
            status = "SKIP "
        print(f"  [{status}] {result.rel_path}: {result.message}")

    failures = [result for result in patch_results if result.failed]
    if failures:
        # Archiving an unpatched sysroot only moves the breakage downstream into cinterop,
        # where the root cause is much harder to see. Keep the staging dir for inspection.
        raise RuntimeError(
            f"{spec.name}: {len(failures)} patch(es) failed, no archive produced. "
            f"The SDK headers likely moved or changed format; update "
            f"PATCH_SETS['{spec.patch_set}'] in {Path(__file__).name}. "
            f"Staging dir kept at {bundle_staging}"
        )

    outputs: List[Path] = []
    for archive_format in spec.archive_formats:
        output_file = write_archive(bundle_staging, output_dir, spec.bundle_name, archive_format)
        size_mb = output_file.stat().st_size / (1024 * 1024)
        print(f"  output: {output_file} ({size_mb:.1f} MiB)")
        outputs.append(output_file)

    if not keep_work:
        shutil.rmtree(staging_parent, ignore_errors=True)

    return outputs


def load_config(config_path: Path) -> tuple[Path, Path, List[SysrootSpec], bool]:
    data = json.loads(config_path.read_text(encoding="utf-8"))
    base = config_path.parent
    output_dir = (base / data.get("outputDir", "output")).resolve()
    work_dir = (base / data.get("workDir", "work")).resolve()
    keep_work = bool(data.get("keepWork", False))

    specs: List[SysrootSpec] = []
    for item in data["sysroots"]:
        name = item["name"]
        # An empty source would resolve to the current directory and fail much later
        # with a confusing "cannot locate usr/" pointing at the script directory.
        source = str(item["source"]).strip()
        bundle_name = str(item["bundleName"]).strip()
        for key, value in (("source", source), ("bundleName", bundle_name)):
            if not value:
                raise ValueError(f"sysroots[{name}].{key} is empty in {config_path}")
        # Defaults to the sysroot label, so existing "ohos" / "hms" configs need no change.
        patch_set = str(item.get("patchSet", name)).strip()
        if patch_set not in PATCH_SETS:
            raise ValueError(
                f"sysroots[{name}]: unknown patch set '{patch_set}'; "
                f"set \"patchSet\" to one of {sorted(PATCH_SETS)}"
            )
        archive_formats = tuple(normalize_archive_formats(item))
        specs.append(
            SysrootSpec(
                name=name,
                source=Path(source).expanduser().resolve(),
                bundle_name=bundle_name,
                archive_formats=archive_formats,
                patch_set=patch_set,
            )
        )
    return output_dir, work_dir, specs, keep_work


def normalize_archive_formats(item: dict) -> List[str]:
    if "archiveFormats" in item:
        formats = item["archiveFormats"]
        if not isinstance(formats, list) or not formats:
            raise ValueError(f"archiveFormats must be a non-empty list for {item.get('name', '?')}")
        return [str(fmt) for fmt in formats]

    # Backward compatibility with single-format configs.
    if "archiveFormat" in item:
        return [str(item["archiveFormat"])]

    return list(DEFAULT_ARCHIVE_FORMATS)


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="Pack patched OHOS/HMS sysroots for Kotlin/Native")
    parser.add_argument(
        "--config",
        type=Path,
        default=Path(__file__).with_name("sysroot-packager.config.json"),
        help="Path to JSON config (default: sysroot-packager.config.json next to this script)",
    )
    parser.add_argument("--keep-work", action="store_true", help="Keep staging directory after success")
    return parser.parse_args()


def main() -> int:
    args = parse_args()
    if not args.config.is_file():
        example = args.config.with_name("sysroot-packager.config.example.json")
        print(f"Config not found: {args.config}", file=sys.stderr)
        print(f"Copy and edit: {example}", file=sys.stderr)
        return 1

    try:
        output_dir, work_dir, specs, keep_work = load_config(args.config)
    except (KeyError, ValueError) as exc:
        print(f"Invalid config {args.config}: {exc}", file=sys.stderr)
        return 1
    keep_work = keep_work or args.keep_work
    output_dir.mkdir(parents=True, exist_ok=True)
    work_dir.mkdir(parents=True, exist_ok=True)

    print(f"Config: {args.config}")
    print(f"Output: {output_dir}")

    outputs: List[Path] = []
    for spec in specs:
        try:
            outputs.extend(pack_one(spec, output_dir, work_dir, keep_work=keep_work))
        except (RuntimeError, FileNotFoundError, ValueError) as exc:
            print(f"\nERROR: {exc}", file=sys.stderr)
            return 1

    print("\nDone.")
    for path in outputs:
        print(f"  {path}")
    return 0


if __name__ == "__main__":
    sys.exit(main())

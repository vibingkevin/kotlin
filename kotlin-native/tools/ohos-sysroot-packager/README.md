# OHOS Sysroot Packager

Prepares Konan-compatible OHOS/HMS sysroot archives from upstream SDK sysroots by applying
CInterop workarounds and repackaging as both `tar.gz` and `zip`.

## Problem

Raw OpenHarmony SDK sysroots contain C constructs that Kotlin/Native `cinterop` cannot bind:

| File | Issue | Fix |
|------|-------|-----|
| `arkui/native_node.h` | Inline function-pointer parameter | `ArkUI_StatesChangeHandler` typedef |
| `hitrace/trace.h` | `HiTraceId` bit-fields | Two `uint64_t` fields (`part0`, `part1`) |
| `malloc.h` | `struct mallinfo` uses `int` | Use `size_t` fields |

This tool copies a source sysroot, applies patches idempotently, and writes archives under `output/`.

## Pipeline

```mermaid
flowchart TD
  CFG[sysroot-packager.config.json] --> MAIN[pack_sysroot.py]
  SRC_OHOS[OHOS source directory] --> MAIN
  SRC_HMS[HMS source directory] --> MAIN

  MAIN --> COPY[Copy tree to work/]
  COPY --> STAGE[Staging: bundleName/]

  STAGE --> P1[sysroot patch]
  P1 --> ARCHIVE[Create tar.gz + zip]

  ARCHIVE --> OUT_OHOS_TGZ["output/sysroot-ohos-*.tar.gz"]
  ARCHIVE --> OUT_OHOS_ZIP["output/sysroot-ohos-*.zip"]
  ARCHIVE --> OUT_HMS_TGZ["output/sysroot-hms-*.tar.gz"]
  ARCHIVE --> OUT_HMS_ZIP["output/sysroot-hms-*.zip"]
```

## Quick start

```bash
cd kotlin-native/tools/ohos-sysroot-packager

# Edit paths / output names
cp sysroot-packager.config.example.json sysroot-packager.config.json

./build_sysroot.sh
```

## Configuration (`sysroot-packager.config.json`)

| Field | Description |
|-------|-------------|
| `outputDir` | Directory for produced archives (default: `output`) |
| `workDir` | Staging directory, removed after success (default: `work`) |
| `sysroots[].name` | Label (`ohos`, `hms`) |
| `sysroots[].source` | Path to **unpacked** sysroot directory (not `.tar.gz` / `.zip`) |
| `sysroots[].bundleName` | Top-level folder name inside the archive (e.g. `sysroot-ohos-26.0.0.38-01`) |
| `sysroots[].archiveFormats` | List of formats to emit: `tar.gz`, `zip` (default: both) |
| `sysroots[].patchSet` | Which `PATCH_SETS` entry to apply: `ohos`, `hms` (default: `name`) |

Output file names are derived from `bundleName`: `{bundleName}.tar.gz`, `{bundleName}.zip`.

Source must be a directory. Supported layouts:

- `source/usr/include/...` (unpacked SDK root)
- `source/<bundleName>/usr/include/...` (directory already named like the bundle)

If you only have an archive, extract it first, then set `sysroots[].source` to the extracted folder.

## Output layout

Archives match Konan dependency layout:

```
sysroot-ohos-26.0.0.38-01.tar.gz
sysroot-ohos-26.0.0.38-01.zip
  └── sysroot-ohos-26.0.0.38-01/
        └── usr/...

sysroot-hms-26.0.0.38-01.tar.gz
sysroot-hms-26.0.0.38-01.zip
  └── sysroot-hms-26.0.0.38-01/
        └── usr/...
```

Install to `~/.konan/dependencies/` or reference from `ohos-def-generator` / Gradle.

## Patches (idempotent)

Each patch runs only when the **unpatched** pattern is still present. Re-running on an already patched tree is a no-op.

Patches are grouped per sysroot in `pack_sysroot.py` → `PATCH_SETS`. The three fixes above belong to
the `ohos` set; the `hms` set is empty because the HMS sysroot ships only its own Kit headers. A
sysroot picks its set via `sysroots[].patchSet`, defaulting to `sysroots[].name`.

Because the set is scoped, every patch in it is expected to apply: a header that is missing, or whose
format changed so the pattern no longer matches, is reported as `[FAIL ]` and aborts packaging with a
non-zero exit code instead of silently producing an unpatched archive.

## Requirements

- Python 3.8+
- `tar`, `gzip` (for `tar.gz`)
- `zip` / Python `zipfile` (for `zip`)

# OHOS toolchain klib ABI guard

**Toolchain dist-level** guard: dump / check / merge via Gradle and upstream `abi-tools`.

Paths below are **relative to the repository root**, unless noted as module-local.

| Kind | Location |
|------|----------|
| Toolchain klib input (`-PklibRoot`) | `kotlin-native/dist/klib/` (default) |
| Guard module sources | `libraries/tools/ohos-abi-guard/` |
| Gradle task outputs (dump / report) | `libraries/tools/ohos-abi-guard/build/ohos-abi/` — created when you run a guard task; not present in a clean checkout |
| Checked-in baselines | `libraries/tools/ohos-abi-guard/baselines/` |

## 1. What is guarded

Input is always a built toolchain klib root (default `kotlin-native/dist/klib`):

| Artifact | Path under `klibRoot` | Has IR | Guard approach |
|----------|----------------------|--------|----------------|
| stdlib | `common/` (payload in `common/default/`; see `OhosAbiGuardConfig.stdlibKlib`) | yes | abi-tools extracts public API → `.klib.api` |
| platformLib | `platform/ohos_arm64/*`, `platform/ohos_x64/*` | **no** (manifest has `ir_provider`) | metadata→IR→ABI (`LibraryAbiReader` cinterop branch) → `.klib.api` |

KGP `kotlin { abiValidation() }` only guards klibs built by the module with IR. Toolchain dist and cinterop platformLib are not in that model, so `:libraries:tools:ohos-abi-guard` was added separately.

## 2. Three dimensions

```
kotlin-native/dist/klib
        │
        ▼
     dump ──► libraries/tools/ohos-abi-guard/build/ohos-abi/current/{ohosArm64,ohosX64}/
        │
        ├─ check ──► libraries/tools/ohos-abi-guard/baselines/              (changes vs last baseline)
        │
        └─ merge ──► ohosArm64 vs ohosX64             (reports under .../build/ohos-abi/report/merge/)
```

1. **dump**: Turn the current dist into diffable text.
   - stdlib: `AbiTools.extractKlibAbi(stdlib, ohosArm64|ohosX64)` writes signature dumps.
   - platformLib: `AbiTools.extractKlibAbi` (cinterop metadata path) writes `.klib.api`.
2. **check**: `filesDiff` each file in `current/` vs `libraries/tools/ohos-abi-guard/baselines/` by relative path. `.klib.api` files are filtered with `libraries/tools/ohos-abi-guard/baselines/whitelist.txt` to drop non-guaranteed public symbols before compare. Extra, missing, or changed content fails; diffs go to `libraries/tools/ohos-abi-guard/build/ohos-abi/report/`.
3. **merge (cross-target)**: Aligns with `merge-cross-target-abi.sh` on `origin/future/abi`.
   - **stdlib (`.klib.api`)**: abi-tools merges two dumps, then scans declarations with `// Targets: [<single target>]` (public API only on arm64 or only on x64). That is a fork; details go to `report/merge/stdlib-fork.txt`.
   - **platformLib (`.klib.api`)**: verify library name sets on both sides, then merge same-named libraries like stdlib and scan single-target public API. Forks go to `report/merge/platform-fork.txt`.
   Run merge alone via `checkOhosCrossTargetAbi`; `checkOhosToolchainAbi` also runs this step.

## 3. Code layout

| Path | Role |
|------|------|
| `libraries/tools/ohos-abi-guard/` | Guard module (not published); Gradle tasks in `build.gradle.kts` |
| `libraries/tools/ohos-abi-guard/src/main/kotlin/.../OhosAbiGuardConfig.kt` | Paths, targets, `platformLibsMode`, whitelists |
| `.../OhosAbiWhitelist.kt` | Whitelist parsing; filter dumps during check / merge |
| `.../OhosToolchainAbiDumper.kt` | Dump stdlib / platform `.klib.api` (full public surface, including whitelisted symbols) |
| `.../OhosToolchainAbiChecker.kt` | Baseline compare + fork detection |
| `.../OhosAbiGuardMain.kt` | CLI: `dump` / `check` / `update` / `check-cross-target` (merge) |
| `compiler/util-klib-abi/` | cinterop metadata → `.klib.api` in `LibraryAbiReader` |
| `libraries/tools/ohos-abi-guard/baselines/` | **Git baselines** + `whitelist.txt` (check) + `merge-whitelist.txt` (cross-arch merge only) |
| `libraries/tools/ohos-abi-guard/docs/ohos-abi-guard.md` | This document |

## 4. Command overview

Entry points are Gradle tasks (group `ohosAbi`). There is no task literally named **merge** in the diagram; it maps to `checkOhosCrossTargetAbi` (CLI `check-cross-target`).

| Concept | Gradle task | CLI | Behavior |
|---------|-------------|-----|----------|
| dump | `dumpOhosToolchainAbi` | `dump` | Dump current dist to `libraries/tools/ohos-abi-guard/build/ohos-abi/current/` only; no compare, no baseline write |
| check | `checkOhosToolchainAbi` | `check` | dump + compare `libraries/tools/ohos-abi-guard/baselines/` + cross-target merge (daily gate) |
| merge | `checkOhosCrossTargetAbi` | `check-cross-target` | dump + cross-target: signature merge for stdlib and platformLib; no baseline compare |
| update | `updateOhosToolchainAbi` | `update` | After dump, overwrite `libraries/tools/ohos-abi-guard/baselines/` (**generate/update baselines**) |

**All `-P` properties have defaults; you usually do not pass them every time.** When the toolchain is at the default repo location `kotlin-native/dist/klib`, the shortest invocations are:

```bash
./gradlew :libraries:tools:ohos-abi-guard:dumpOhosToolchainAbi
./gradlew :libraries:tools:ohos-abi-guard:checkOhosToolchainAbi
./gradlew :libraries:tools:ohos-abi-guard:checkOhosCrossTargetAbi
./gradlew :libraries:tools:ohos-abi-guard:updateOhosToolchainAbi
```

These four are equivalent to passing all defaults explicitly:

```bash
./gradlew :libraries:tools:ohos-abi-guard:dumpOhosToolchainAbi \
  -PklibRoot=kotlin-native/dist/klib \
  -PplatformLibsMode=all

./gradlew :libraries:tools:ohos-abi-guard:checkOhosToolchainAbi \
  -PklibRoot=kotlin-native/dist/klib \
  -PplatformLibsMode=all \
  -PskipIfNoBaseline=false \
  -PfailOnStdlibFork=true \
  -PfailOnPlatformFork=true

./gradlew :libraries:tools:ohos-abi-guard:checkOhosCrossTargetAbi \
  -PklibRoot=kotlin-native/dist/klib \
  -PplatformLibsMode=all \
  -PfailOnStdlibFork=true \
  -PfailOnPlatformFork=true

./gradlew :libraries:tools:ohos-abi-guard:updateOhosToolchainAbi \
  -PklibRoot=kotlin-native/dist/klib \
  -PplatformLibsMode=all
```

Output directories (fixed inside tasks, no `-P`):

| Path | Meaning |
|------|---------|
| `libraries/tools/ohos-abi-guard/build/ohos-abi/current/` | Current dump |
| `libraries/tools/ohos-abi-guard/build/ohos-abi/report/` | `check-report.txt` from check; `merge-report.txt` and `merge/` from merge |
| `libraries/tools/ohos-abi-guard/baselines/` | Checked-in baselines; only `update` rewrites them |

## 5. Parameter reference

All four tasks share the same Gradle `-P` props. **Omitted means default** — not required. Add only when defaults do not match your scenario. Whitelist files follow the baseline directory by default.

| `-P` property | Default | Values | Read by | Meaning |
|---------------|---------|--------|---------|---------|
| `klibRoot` | `kotlin-native/dist/klib` | Path relative to **repo root**, or absolute | all (dump phase) | Built toolchain klib root; must expose stdlib via `common/default/` (or legacy `common/stdlib/default/`) and `platform/ohos_arm64`, `platform/ohos_x64`. |
| `platformLibsMode` | `all` | `all` / `sample` / `skip` | all (dump phase) | How many platformLibs to dump per target. check / merge / update all dump first, so all are affected. |
| `skipIfNoBaseline` | `false` | `true` / `false` | **check** only | If `libraries/tools/ohos-abi-guard/baselines/` is missing: `false` fails; `true` skips compare (`skipped=true`, `result=SKIPPED`). |
| `failOnStdlibFork` | `true` | `true` / `false` | **check**, **merge** | Single-target public stdlib API: `true` fails task; `false` reports only. |
| `failOnPlatformFork` | `true` | `true` / `false` | **check**, **merge** | Same-named platformLib single-target public API: `true` fails; `false` reports only. Library name/count mismatch **always** fails. |
| `whitelist` | `libraries/tools/ohos-abi-guard/baselines/whitelist.txt` | File path | **check** (baseline compare); also when filtering dumps before merge | Non-guaranteed public symbols to ignore. Missing file means no extra exclusions. `dump` / `update` do not alter dump content. |
| `mergeWhitelist` | `libraries/tools/ohos-abi-guard/baselines/merge-whitelist.txt` | File path | **merge** only (arm64 vs x64) | Known cross-arch forks to ignore. **Not used in baseline check** — those entries are still compared file-by-file against the baseline. |

`dump` / `update` do not read `skipIfNoBaseline`, `failOnStdlibFork`, `failOnPlatformFork` (they may be forwarded to the process but are unused).

### 5.1 `klibRoot`

- **Usually omit.** When dist is at `kotlin-native/dist/klib`, defaults are enough.
- Relative paths resolve from **repo root**, not `libraries/tools/ohos-abi-guard/`.
- Absolute paths work, e.g. dist on another machine: `-PklibRoot=/data/kotlin-native/dist/klib`.
- Missing directory, or no loadable stdlib under `common/` / `common/stdlib`, fails the task.

### 5.2 `platformLibsMode`

Affects dump: how many platform `*.klib.api` files per target. stdlib `.klib.api` is always dumped regardless.

| Value | Dump behavior | When to use | Notes |
|-------|---------------|-------------|-------|
| `all` (default) | All platformLibs per target (~180 each) | Daily check, CI, baseline generate/update | Matches checked-in baseline file count. |
| `sample` | Prefer posix / zlib / ohos, at most 5 | Local smoke to verify tasks run | **Do not use for `update`** — baseline would shrink. Full baseline check reports `missingCurrent` for undumped libs. |
| `skip` | No platformLib dumps, stdlib only | stdlib public API only | Full baseline check also gets `missingCurrent`. Cross-target platform inspection is explicitly disabled. |

Invalid values (not `all|sample|skip`) fail.

### 5.3 `skipIfNoBaseline`

Only meaningful for **check**.

| Value | When baseline dir empty/missing | When baseline exists |
|-------|--------------------------------|----------------------|
| `false` (default) | check fails; run `updateOhosToolchainAbi` first | Normal file-by-file compare |
| `true` | No compare; writes `check-skipped.txt`, `result=SKIPPED`, exit 0 | Still compares normally (only affects “no baseline”) |

Do not leave enabled once baselines exist. For first merge before baseline is committed.

### 5.4 `failOnStdlibFork`

Only for **check**, **merge**.

| Value | When stdlib has single-target declarations | When platformLib count/names differ |
|-------|--------------------------------------------|-------------------------------------|
| `true` (default) | Task fails (`result=FAILED`) | Still fails |
| `false` | Summary still prints `stdlibForks` but **does not** fail for that | **Still fails** (count check ignores this flag) |

Use `false` to read stdlib fork reports without gating.

### 5.5 `failOnPlatformFork`

Only for **check**, **merge**. Symmetric to `failOnStdlibFork` for **same-named platformLib API forks**.

| Value | When same-named library API forks | When library names/counts differ |
|-------|-----------------------------------|----------------------------------|
| `true` (default) | Task fails | Still fails |
| `false` | Summary still prints `platformForks` but does not fail on API fork | **Still fails** |

### 5.6 `whitelist` (validation boundary)

abi-tools already trims dumps by visibility:

| Source | In `.klib.api`? | Gate |
|--------|-----------------|------|
| `public fun` | yes | Delete/change signature → fail |
| Plain `internal` / `private` | no | Ignored |
| `@PublishedApi internal` | yes | Must block (leaks to callers via inline) |

Whitelist handles different noise: **package names containing `internal` but `public` and not stability-promised to apps** (e.g. `kotlin.native.internal.GC`). Rules live in `libraries/tools/ohos-abi-guard/baselines/whitelist.txt`:

```
exclude-package kotlinx.cinterop.internal
exclude-class kotlin.native.internal.GC
ignore-signature kotlin.native.internal/GC.collect|collect(){}[0]
keep-class kotlin.native.internal.NativePtr
```

`ignore-signature` applies to top-level and member declarations. Ignoring a class
or property removes its children as well; ignoring an accessor leaves its property
and other accessors in place. Filtering normalizes blank lines so excluded members
do not create formatting-only differences. Native layout is still checked from
unfiltered dumps.

`keep-*` overrides exclusion to still enforce `@PublishedApi` or a few external symbols after excluding a package.

Do not use `exclude-package kotlin.native.internal.**`: that package has `NativePtr`, boxing, and other `@PublishedApi` contracts. Default list excludes GC/Debugging/tests/compiler annotations only.

For check, baseline and current dump are **each filtered once** (only `whitelist.txt`) before compare, so full checked-in baselines need not change. `update` still writes full dumps and keeps `whitelist.txt` / `merge-whitelist.txt` / `README.md`. Filtered text is under `libraries/tools/ohos-abi-guard/build/ohos-abi/report/filtered/`.

### 5.7 `mergeWhitelist` (cross-architecture only)

`merge-whitelist.txt` filters **after** arm64 vs x64 merge fork scan; same syntax as `whitelist.txt` (`ignore-signature` / `exclude-class`, etc.).

Current list covers known arch ABI differences on posix / linux / HiLog / zlib (wchar_t, va_list, register fields, etc.). For those symbols:

- **Baseline check still compares**: arm64 baseline vs arm64 dump, x64 vs x64; delete/change still fails.
- **Merge no longer fails for them**: known forks go to `report/merge/platform-fork-ignored.txt`; new single-target declarations still count in `forks`.

## 6. Parameter combinations per command

Each row is what you pass **beyond defaults**. Omitted = default.

### 6.1 dump (`dumpOhosToolchainAbi`)

Only `klibRoot` and `platformLibsMode` matter.

| Combo | Command | Effect |
|-------|---------|--------|
| Default | `./gradlew :libraries:tools:ohos-abi-guard:dumpOhosToolchainAbi` | Dump all stdlib + all platformLib `.klib.api` from default dist to `.../build/ohos-abi/current/` |
| Other dist | `...dumpOhosToolchainAbi -PklibRoot=/abs/path/klib` | Same dump for another toolchain dist |
| Smoke | `...dumpOhosToolchainAbi -PplatformLibsMode=sample` | Dump few platformLibs, faster |
| stdlib only | `...dumpOhosToolchainAbi -PplatformLibsMode=skip` | Only two `stdlib.klib.api` files |
| Other dist + smoke | `...dumpOhosToolchainAbi -PklibRoot=... -PplatformLibsMode=sample` | Small dump for specified dist |

### 6.2 check (`checkOhosToolchainAbi`)

Dump, then file compare with `libraries/tools/ohos-abi-guard/baselines/`, then merge (stdlib + same-named platformLib signatures). Default is enough for daily gate.

| Combo | Command | Effect |
|-------|---------|--------|
| Default (gate) | `./gradlew :libraries:tools:ohos-abi-guard:checkOhosToolchainAbi` | Full dump + baseline compare + fail on stdlib/platform API fork + library names must match |
| Other dist | `...checkOhosToolchainAbi -PklibRoot=/abs/path/klib` | Same gate on another dist |
| CI without baseline yet | `...checkOhosToolchainAbi -PskipIfNoBaseline=true` | Skip when no baseline; compare when baseline exists |
| Report forks, don’t gate | `...checkOhosToolchainAbi -PfailOnStdlibFork=false -PfailOnPlatformFork=false` | Baseline diff and platform names still fail; single-target API declarations do not fail |
| Smoke (not a gate) | `...checkOhosToolchainAbi -PplatformLibsMode=sample` | Small dump; mismatches full baseline (`missingCurrent`) |
| stdlib baseline only | `...checkOhosToolchainAbi -PplatformLibsMode=skip` | No platform dump; missing platform `.klib.api` in baseline → `missingCurrent` |

`skipIfNoBaseline` and `failOnStdlibFork` are independent.

### 6.3 merge (`checkOhosCrossTargetAbi`)

No baseline compare. stdlib and same-named platformLibs use abi-tools merge for single-target declarations; library name set mismatch always fails.

| Combo | Command | Effect |
|-------|---------|--------|
| Default | `./gradlew :libraries:tools:ohos-abi-guard:checkOhosCrossTargetAbi` | stdlib and same-named platformLib public signatures must match; library names must match |
| Other dist | `...checkOhosCrossTargetAbi -PklibRoot=/abs/path/klib` | Same cross-target check on another dist |
| Report only | `...checkOhosCrossTargetAbi -PfailOnStdlibFork=false -PfailOnPlatformFork=false` | API forks printed only; name mismatch still fails |
| Smoke | `...checkOhosCrossTargetAbi -PplatformLibsMode=sample` | Few libs per side; merge on sample set |
| stdlib merge only | `...checkOhosCrossTargetAbi -PplatformLibsMode=skip` | No platform dump; stdlib signatures only |

### 6.4 update (`updateOhosToolchainAbi`)

Dump then overwrite `libraries/tools/ohos-abi-guard/baselines/` (keeps `README.md` in that dir). Same effective params as dump.

| Combo | Command | Effect |
|-------|---------|--------|
| Default (refresh baseline) | `./gradlew :libraries:tools:ohos-abi-guard:updateOhosToolchainAbi` | Overwrite baselines with full dump, then **commit** |
| Other dist | `...updateOhosToolchainAbi -PklibRoot=/abs/path/klib` | Write another dist as baseline |
| `sample` / `skip` | Not recommended | Truncates or removes platform `.klib.api`; default check will not align |

## 7. Result fields

Tasks print a banner at the **bottom** of output. Process exit code matches this document:

| Exit code | Meaning | Typical case |
|-----------|---------|----------------|
| `0` | Pass | dump/check/update success; no baseline and `skipIfNoBaseline=true` (`SKIPPED`) |
| `1` | Breakage or blocking issue | Baseline extra/missing/changed; stdlib or platformLib single-target public API; platform library name mismatch |
| `2` | Environment or config error | Missing `klibRoot`/`stdlib`, invalid args, unknown command, no checked-in baseline (and skip not set) |

Banner `exit=` matches process exit code. Environment errors also print `OHOS ABI ERROR` / `result=ENV`.

### 7.1 dump → `OHOS ABI DUMP`

```text
dump ok=2  skipped=0  platform=360
result=OK
exit=0
```

| Field | Meaning |
|-------|---------|
| `dump ok` | Successfully written **stdlib `.klib.api` count**. Normally 2 (ohosArm64 + ohosX64). |
| `skipped` | Reserved for output compatibility; always 0. Missing or empty platform directories fail with exit 2 unless `skip` is explicit. |
| `platform` | **platformLib `.klib.api` count**. ~180×2=360 for `all`; less for `sample`; 0 for `skip`. |
| `result` | `OK` on successful dump. |
| `exit` | `0` on success. `2` for missing `klibRoot` / stdlib, with `OHOS ABI ERROR`. |

### 7.2 check → `OHOS ABI CHECK`

On failure, `DIFF` / `FORK` lines appear before the banner:

```text
compared=342  missingBaseline=0  missingCurrent=0
diffs=1  forks=0  skipped=false  whitelistRules=21  mergeWhitelistRules=781  mergeIgnored=811
result=FAILED
exit=1
report=.../ohos-abi-guard/build/ohos-abi/report
```

| Field | Meaning |
|-------|---------|
| `compared` | Files present in both baseline and current dump and **filesDiff’d** (stdlib + platform `.klib.api`). |
| `missingBaseline` | Files only in current dump (**new libraries**). Counts toward `diffs` (`NEW ...`). |
| `missingCurrent` | Files only in baseline (**removed**, or narrower `platformLibsMode` than baseline). Counts toward `diffs` (`MISSING_CURRENT ...`). |
| `diffs` | Total baseline mismatches: content + extra + missing. `>0` → `result=FAILED`. |
| `forks` | Cross-target items that fail the task. By default includes stdlib/platform single-target declarations; with `failOn*=false`, that API fork type is excluded. Platform name mismatch always included. |
| `skipped` | Whole check skipped due to no baseline + `skipIfNoBaseline=true`. When `true`, counts above are 0. |
| `whitelistRules` | Whitelist rule count for baseline check (exclude + keep). |
| `mergeWhitelistRules` | Cross-arch whitelist rule count (merge only). |
| `mergeIgnored` | Forks matching merge whitelist, excluded from failing `forks`. |
| `result` | `OK` all pass; `FAILED` diffs / missingCurrent / counted forks; `SKIPPED` as above. |
| `exit` | `OK`/`SKIPPED` → `0`; `FAILED` → `1`; no baseline without skip, missing dist → `2`. |
| `report` | Directory for detailed diff, `check-report.txt`, `merge/`. |

Above the banner, `DIFF path` is the specific file vs baseline; `FORK ...` is merge-discovered fork.

### 7.3 merge → `OHOS ABI MERGE`

No `compared` / `diffs` (baseline fields).

```text
stdlibTargets=2  stdlibCompared=1  stdlibForks=0
platformLibs=ohosArm64=180,ohosX64=180  platformCompared=180  platformForks=0
forks=0  mergeIgnored=811
result=OK
exit=0
report=.../ohos-abi-guard/build/ohos-abi/report
```

| Field | Meaning |
|-------|---------|
| `stdlibTargets` | `stdlib.klib.api` files found. Normally 2. `<2` → cannot merge, `result=SKIPPED`. |
| `stdlibCompared` | Merge pairs (2 files → 1 pair). 0 when `stdlibTargets<2`. |
| `stdlibForks` | Declarations with `// Targets: [<single target>]` after merge — public API only on arm64 or x64. 0 means matching signatures. Details in `report/merge/stdlib-fork.txt`. |
| `platformLibs` | Platform `.klib.api` count per side, e.g. `ohosArm64=180,ohosX64=180`. |
| `platformCompared` | Same-named platform libraries API-merged on both sides. |
| `platformForks` | Name mismatch (`MISSING ...`) plus same-named single-target public API (minus merge whitelist). API fork details in `report/merge/platform-fork.txt`. |
| `forks` | Items that fail the task. Default = stdlib API fork + platform name mismatch + platform API fork. |
| `mergeIgnored` | Known cross-arch forks in `merge-whitelist.txt`, excluded from failure. List in `report/merge/platform-fork-ignored.txt`. |
| `result` | `OK`; `FAILED` (counted forks); `SKIPPED` (cannot find two stdlib dumps). |
| `exit` | `OK`/`SKIPPED` → `0`; `FAILED` → `1`. |
| `report` | `merge-report.txt`, `merge/stdlib.merged.klib.api`; `merge/platform/` when platform forks exist. |

### 7.4 update → `OHOS ABI UPDATE`

```text
baseline=/.../libraries/tools/ohos-abi-guard/baselines
result=OK
exit=0
```

| Field | Meaning |
|-------|---------|
| `baseline` | Baseline directory overwritten. Everything except `README.md`, `whitelist.txt`, `merge-whitelist.txt` rewritten from dump. |
| `result` | `OK` after write. |
| `exit` | `0` on success; `2` if dump phase environment error. |

## 8. SOP: from successful release build to baselines

Release build **does not** create baselines. Baselines are written to git after the guard module dumps `dist/klib`.

### Step 0: Confirm dist exists

```bash
ls kotlin-native/dist/bin/konanc
ls kotlin-native/dist/klib/common/default/manifest    # or common/stdlib/default/manifest (legacy)
ls kotlin-native/dist/klib/platform/ohos_arm64 | wc -l
ls kotlin-native/dist/klib/platform/ohos_x64 | wc -l
```

Without `dist/klib`, build the toolchain first (`./scripts/build-kotlin-ohos.sh --mode=local --stage=native`, or local `:kotlin-native:bundle`).

### Step 1: Generate baselines (first time or intentional update)

```bash
# Defaults are klibRoot=kotlin-native/dist/klib, platformLibsMode=all; -P optional
./gradlew :libraries:tools:ohos-abi-guard:updateOhosToolchainAbi
```

Expect:

```
libraries/tools/ohos-abi-guard/baselines/ohosArm64/stdlib.klib.api
libraries/tools/ohos-abi-guard/baselines/ohosX64/stdlib.klib.api
libraries/tools/ohos-abi-guard/baselines/ohosArm64/*.klib.api   # stdlib + ~180 platform
libraries/tools/ohos-abi-guard/baselines/ohosX64/*.klib.api
```

**Commit** these files. Then OHOS stdlib / platform def changes can be caught by check.

### Step 2: Daily validation (before merge)

```bash
./gradlew :libraries:tools:ohos-abi-guard:checkOhosToolchainAbi
```

- Pass: current dist matches baseline; no single-target public API on stdlib or same-named platformLib across OHOS targets; platform library names match.
- Fail: inspect `libraries/tools/ohos-abi-guard/build/ohos-abi/report/`.
  - Signature change → confirm intentional ABI change; if so, run `updateOhosToolchainAbi` and commit baselines.
  - `merge/stdlib-fork.txt` → stdlib public API only on arm64 or x64.
  - `merge/platform-fork.txt` → platformLib public API on one target only.
  - `platformLib count ...` / `MISSING ...` → platformLib name sets differ.

Dump only, no compare:

```bash
./gradlew :libraries:tools:ohos-abi-guard:dumpOhosToolchainAbi
```

Output: `libraries/tools/ohos-abi-guard/build/ohos-abi/current/`.

### Step 3 (optional): Cross-target only (merge)

No baseline compare. stdlib and same-named platformLibs use abi-tools merge for single-target declarations:

```bash
./gradlew :libraries:tools:ohos-abi-guard:checkOhosCrossTargetAbi
```

See §7.3 for banner fields.

## 9. Relation to future/abi and standard KGP

| | future/abi | This approach | Standard `abiValidation()` |
|--|------------|---------------|---------------------------|
| Engine | abi-tools | Same abi-tools | Same |
| Entry | Shell | Gradle tasks | Module `kotlin {}` |
| Baseline dir | `scripts/abi-snapshot/baselines/` | `libraries/tools/ohos-abi-guard/baselines/` | Module’s own `api/` |
| platformLib | check compares fingerprints; merge **does not** compare cross-target hashes | check compares `.klib.api`; merge compares names + same-library public API | Not supported (no IR; cinterop path added in reader in this repo) |
| Applies to | Toolchain dist | Toolchain dist | Business/ecosystem libs with ohos targets |

Ecosystem libraries (KMP modules with `ohosArm64()` / `ohosX64()`) should use KGP `abiValidation()` directly, not this dist guard.

### Native layout in platform API dumps

C interop layout is rendered directly on its owning declaration, after the IR
signature. For example:

```text
final object Companion : kotlinx.cinterop/CStructVar.Type // platform.test/Record.Companion|null[100] /* native-layout: CStruct.VarType(align=8, size=24) */
final fun <get-field>(): kotlin/Int // platform.test/Record.field.<get-field>|<get-field>(){}[100] /* native-layout: CStruct.MemberAt(offset=8) */
```

The suffix includes structure size/alignment, field and array-member offsets,
bit-field offset/width, and enum storage size. Arguments and attributes are sorted;
duplicate annotations are collapsed and Int/Long values are normalized. Unknown
layout argument kinds fail explicitly. Stdlib dumps are unchanged. No separate
layout fingerprint files are generated.

The ABI model keeps these arguments internally without adding public interfaces
or changing existing constructor signatures. Existing dumps without layout remain
readable. The repository's dump loader preserves layout through print, copy,
merge, retain, and replace. Other consumers that discard signature comments must
be updated to preserve the suffix before relying on layout checking.

Baseline checks compare layout within each target. API whitelist exclusions do
not suppress layout changes: when exclusions are enabled, an additional readable
layout-only comparison is performed from the unfiltered dumps. Cross-target fork
checking strips only the native-layout suffix before merging, because architecture
layout differences are expected. General abi-tools merging preserves those values
as target-specific declarations.

Generate the initial layout baselines from the approved reference toolchain. This
migration used the local dist after verifying that removing only layout suffixes
reproduced all 362 previous API dumps byte-for-byte. Historical layout equivalence
cannot be inferred from the old signature-only dumps.

In `all` and `sample` modes, missing or empty platform library directories are
environment errors for dump, check, and update. The cross-target checker also
rejects empty platform inventories. Use `platformLibsMode=skip` explicitly for
stdlib-only inspection.

### Regression tests

Run the guard tests with:

```bash
./gradlew :libraries:tools:ohos-abi-guard:test -q
```

The tests cover layout changes, ordering and duplicate annotation stability,
packed and unpacked KLIB metadata in both legacy and common annotation formats,
missing and new dumps, whitelist isolation, per-target comparisons, baseline
updates, inventory validation, and all/sample/skip dumping. Fixtures are generated
in temporary folders and do not require an installed OHOS SDK or a prebuilt dist.
Dumper tests substitute stdlib IR extraction; platform layout uses real serialized
KLIB metadata and the production ABI reader. Both normal and embeddable abi-tools
test suites exercise layout preservation through textual dump operations.

The converter's per-instance fake override policy has a separate regression test:

```bash
./gradlew :kotlin-util-klib-abi:test --tests org.jetbrains.kotlin.library.abi.InteropIrToAbiConverterTest -q
```

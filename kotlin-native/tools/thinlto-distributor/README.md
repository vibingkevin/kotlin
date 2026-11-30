# Optional distributed ThinLTO for OHOS

Kotlin/Native prepares the ThinLTO partitions in process. The `konan-lto`
executable built by the POSIX tool build is a backend worker and keeps the
existing `tool` path and command-line protocol for CI configurations.

Without a distributor, supported release links use lld's native parallel
ThinLTO backends on macOS Arm64, Linux x64, and Windows x64. On Windows the
compiler uses the bundled `konan-thin-lld.exe` and `KotlinThinLTO.dll` together
for local links. macOS Arm64 and Linux x64 distributions include the
`konan-lto` backend worker; the reference SSH scheduler is not packaged into
dist. On Windows, setting `thinLtoDistributor` warns and continues with local
ThinLTO. Distribution requires a macOS or Linux master. Each worker needs matching
CPF LLVM, konan-lto, and pass plugin builds. Windows workers can run the POSIX
tools inside WSL2.

The compiler runs lld's index-only mode, stages bitcode and indexes in a private
`/tmp/konan-thinlto-*` workspace, and runs the configured `thinLtoDistributor`
executable directly. The distributor receives a JSON batch on stdin and must
return ELF objects for the requested OHOS architecture. The compiler validates
those objects and performs the final link. Distribution failures print a
diagnostic and retry the original local lld command, except for allocation
failures and suspected OOM kills, which fail the build without a local retry.
Custom LTO options and archive bitcode modules that cannot be distributed also
use the local path.

The reference SSH scheduler (`konan_thinlto.py`) is an optional distributor
implementation kept in this repository for reference. Production builds do not
ship it in the Kotlin/Native distribution; point `thinLtoDistributor` at your
own wrapper (or at a checkout of this tree). See
https://gitcode.com/CPF-KMP-CMP/kotlin/tree/develop-2.4.21-OH/kotlin-native/tools/thinlto-distributor.
It needs Python 3.9+ and OpenSSH on the master; the compiler itself does not
run Python.

## Memory failure diagnostics

Local Native tool invocations (including ThinLTO splitting and local lld) report
allocation errors such as `out of memory`, `Cannot allocate memory`, and
`std::bad_alloc` with a memory-specific diagnostic. Exit status 137 is reported
as a possible OOM kill: SIGKILL alone is not proof of memory exhaustion.

The reference distributor reports the worker alias (or `master`) and module for
backend memory failures. It stops taking new tasks, waits for in-flight tasks
and attempts workspace cleanup. A cleanup failure does not hide the original
backend error. The scheduler emits `KONAN_THINLTO_MEMORY_FAILURE` on stderr and
exits with status 86. Custom distributor wrappers must forward stderr and exit
status for this diagnostic to reach the master. This marker also carries
suspected OOM kills without claiming a confirmed allocation failure.

The compiler checks memory diagnostics during indexing, backend execution,
final linking and the local fallback path. These failures do not trigger another
local link. Ordinary unsupported inputs or distribution failures retain the
existing fallback. Increase memory available to the build host, container or
WSL worker, or lower concurrency with `-Xbinary=thinLtoJobs=<N>` (Gradle:
`kotlin.native.binary.thinLtoJobs=<N>`); with a distributor, also lower
`local_jobs=<N>` in the scheduler JSON. To disable this path, set
`-Xbinary=enableThinLTO=false`.

Detection is reactive, not a free-memory preflight or automatic concurrency
adjustment. A lost SSH connection (255) alone is not treated as OOM; if the OS
kills the entire worker/SSH session without a diagnostic, check the worker's OS
or container OOM logs. The process running the diagnostic must itself survive.

## Worker setup

Build the tool and plugin with the same LLVM development package revision as
the master. On Ubuntu/WSL, install `build-essential zlib1g-dev libtinfo-dev
libxml2-dev`, then run:

```sh
bash kotlin-native/libllvmext/src/konanLto/build.sh /absolute/llvm-home /absolute/output
```

Keep the LLVM package at that location: the Linux outputs retain runtime search
paths to its host libc++ libraries. The worker needs no Kotlin project, JDK,
Gradle or OHOS sysroot. Configure an SSH alias with working public-key login
and a verified host key; the scheduler uses BatchMode and does not disable host
key checking.

## Configuration

Create a node file using absolute paths:

```json
{
  "local_jobs": 1,
  "nodes": [{
    "host": "slave01",
    "llvm_home": "/opt/cpf-llvm-19",
    "tool": "/opt/thinlto/konan-lto",
    "plugin": "/opt/thinlto/libKotlinThinLTO.so"
  }]
}
```

Use `.dylib` for a macOS worker. Each node has one execution slot; master slots
and remote nodes together are capped by `thinLtoJobs`. Short tasks may all be
consumed by the master; `local_jobs=0` forces remote execution for validation.
LLVM version strings must match, but matching strings alone do not establish
identical build provenance. Use matching tool/plugin sources on both hosts.

To use the reference SSH scheduler, create an executable wrapper and set it as
`thinLtoDistributor`. Any other distributor must accept the same JSON batch on
stdin and follow the same exit-status and memory-marker protocol:

```sh
#!/bin/sh
exec python3 /absolute/kotlin-checkout/kotlin-native/tools/thinlto-distributor/konan_thinlto.py \
  --config /absolute/nodes.json
```

Set these binary options in the application's `gradle.properties`:

```properties
kotlin.native.binary.enableThinLTO=true
kotlin.native.binary.thinLtoJobs=8
kotlin.native.binary.thinLtoDistributor=/absolute/distributor
```

Unset `thinLtoDistributor` to restore local ThinLTO. No SSH or Python is needed
when it is unset. All original ThinLTO eligibility restrictions still apply.

For local lld backend caching, optionally set
`kotlin.native.binary.thinLTOCacheDir=/absolute/cache-directory` (CLI:
`-Xbinary=thinLTOCacheDir=/absolute/cache-directory`). Caching stays off unless
this option is set to a non-blank path. Setting it with a distributor selects
the existing local lld fallback, which uses the cache.

## Validation and limits

The SDK-free Python build and scheduler tests also run through
`:kotlin-native:libllvmext:check` on POSIX hosts. Run them directly with:

```sh
./gradlew -Pkotlin.native.enabled=true \
  :kotlin-native:libllvmext:testKonanLtoBuild \
  :kotlin-native:libllvmext:testThinLtoDistributor
```

The compiler configuration regressions cover eligibility fallbacks, backend
jobs, plugin/cache paths and stackmap option filtering:

```sh
./gradlew -Pkotlin.native.enabled=true :kotlin-native:backend.native:test \
  --tests '*ThinLtoOptInTest'
```

Run `python3 kotlin-native/tools/thinlto-distributor/test_distributed.py` for
reference scheduler, timeout and memory-failure tests. These tests inject tool
diagnostics and SIGKILL without exhausting host memory. The compiler-side
distributed link (index, batch, validation, final link and fallback) is covered by
`DistributedThinLtoLinkTest`:

```sh
./gradlew -Pkotlin.native.enabled=true :kotlin-native:backend.native:test \
  --tests '*DistributedThinLtoLinkTest'
```

Real LLVM cross-module import is covered by `DistributedThinLtoRealLlvmTest`,
which runs when `KONAN_THINLTO_TEST_LLVM`, `KONAN_THINLTO_TEST_PLUGIN` and
`KONAN_THINLTO_TEST_DISTRIBUTOR` are set. The test fails if the compiler falls
back to the local link.

Validated with a macOS arm64 master and a Windows 11 / WSL2 Ubuntu x86_64 worker:
12 LLVM regressions passed; an eight-part Animeko link used both machines and
preserved all 6,495 dynamic export names. A test library compiled on the worker
passed 20 runtime samples in a debug-signed App on a HarmonyOS 7 phone. These
checks establish functionality, not a performance improvement or full business
App coverage.

Distributor batches default to 1800 seconds. Set
`KONAN_THINLTO_BATCH_TIMEOUT_SECONDS` in the compiler environment to a positive
integer to override it. ThinLink, the final link, and local fallback do not
inherit the batch timeout. The reference scheduler uploads the union of
required inputs once per worker; it provides no remote cache or persistent
service. Interrupted connections can leave temporary directories on workers;
use the build machine's normal temporary-directory aging policy.


## Runtime defaults for the single ThinLTO switch

An eligible optimized OHOS arm64 or x64 build still only needs
`-Xbinary=enableThinLTO=true`. No additional runtime mode is required. Update
both the compiler distribution and its matching `konan-lto`/plugin; replacing
only the tools does not update compiler linker defaults.

Before partitioning, bounded simplification is limited to `ReadHeapRef` and
`ReadVolatileHeapRef` plus a few explicit alwaysinline helpers. The ordinary
trampoline is specialized only from a proven single plain pointer load. The
volatile trampoline requires a proven single system-scope seq_cst load, with
ordering, scope and volatile flags preserved. Extra barriers/fences, weak or
interposable definitions, instrumentation, unsupported calling forms/GC modes
and unproven bodies keep their original calls. Loop polls and GC rewriting
remain enabled. This does not add a full whole-module O3/LTO pipeline.

The existing local lld backend and external backend both use the 64-byte loop
alignment preference. This is a layout preference, not a guarantee that every
loop is aligned or every individual benchmark becomes faster.

`smallBinary` (Oz) and `llvmOptimizationLevel=Os` are supported. The compiler
then runs `thinlto-pre-link<Os|Oz>` and passes `--lto-newpm-passes=thinlto<Os|Oz>`
to lld; the distributed adapter forwards it to `konan-lto` as
`-backend-pipeline=`. Without it the backend keeps the default O3 pipeline.
Other ineligible configurations retain the existing Full LTO fallback.

Run the read checks against the same CPF LLVM build:

```bash
python3 kotlin-native/libllvmext/src/konanLto/test_read_heap_ref.py "$TOOL" "$LLVM_HOME"
python3 kotlin-native/libllvmext/src/konanLto/test_atomic_read.py "$TOOL" "$LLVM_HOME"
python3 kotlin-native/libllvmext/src/konanLto/test_read_heap_ref_safepoint.py "$TOOL" "$LLVM_HOME"
python3 kotlin-native/libllvmext/src/konanLto/test_atomic_read_safepoint.py "$TOOL" "$LLVM_HOME"
```

The optional `BASELINE_KONAN_LTO` enables an exact unchanged-module comparison.
Local measurements improved the 224-case runtime geometric mean while
retaining build acceleration and reducing stripped library size. Significant
individual regressions and uncertainty in the Image scenario remain. Results
are for the tested device/workloads, not a universal 2% performance guarantee.

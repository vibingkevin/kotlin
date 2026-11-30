<!--
Copyright (C) 2026 Huawei Device Co., Ltd.

Licensed under the Apache License, Version 2.0 (the "License");
you may not use this file except in compliance with the License.
You may obtain a copy of the License at

http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing, software
distributed under the License is distributed on an "AS IS" BASIS,
WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
See the License for the specific language governing permissions and
limitations under the License.
-->

# DFX runtime tests

SR001 and SR006 use the existing Native DFX test workflow. Test data lives in
`native/native.tests/testData/dfx`; `OhosDFXTestGenerated` discovers the files and
`:native:native.tests:dfxTest` compiles and runs them on an OHOS device.

Use the existing repository entry point:

```sh
./scripts/test-dfx.sh OhosConsoleLogTest
./scripts/test-dfx.sh OhosCoroutineRegistryTest
./scripts/test-dfx.sh OhosCpuProfilingTest
./scripts/test-dfx.sh all
```

The equivalent Gradle command for the coroutine suite is:

```sh
./gradlew :native:native.tests:dfxTest \
  --tests '*OhosDFXTestGenerated.testOhosCoroutineRegistryTest' \
  -Pkotlin.native.enabled=true -Pkn.target=ohos_arm64 -Pkn.cacheMode=NO
```

The tests link the production runtime and DebugProbes. Build with the matching
SR006 stdlib and DFX runtime. The SDK's completion observer must be paired with
that stdlib. There is no separate host runner or substitute runtime-header path.

`OhosCpuProfilingTest.kt` exercises `Profiling.start/stop` on the **current** test thread (M1),
invalid sampling intervals, double-start, `dumpRawSamples` while running (rejected), and
`pullRawSamples` / file dump after stop. Requires Debug libkn (`shouldContainDebugInfo`).

`OhosCoroutineRegistryTest.kt` covers live states, names and suspension sites,
parent edges, terminal removal, released capacity, FIFO eviction, late events,
completion observers, disabled/missing queries, strict top-level integer parameters,
bounded frame aliases and registration-sequence validation. `OhosCoroutineFallbackTest.kt`
runs in a separate test binary without SDK resolvers and checks identity across state-machine
frames. Terminal events remove records
immediately and do not count as capacity eviction. A parent awaiting children
remains registered until its actual Job terminates.

Without SDK resolvers, probes use negative synthetic continuation ids, independent
of heap addresses and retained across GC; these are not kotlinx Job identities.
The fallback tests force collection between suspension points and verify terminal
removal and distinct ids across collection sessions.

Disabled creation returns before invoking SDK hooks. Unregistered continuation
events return before pointer FFI; registered events use a cross-thread atomic gate.
Native string conversion and registry locking also check that gate first. Locked
state checks still protect transitions racing with disable. The gate is a bounded
fast path, not a claim that disabled instrumentation has zero overhead.

Each resume invocation captures an execution ticket before running the state
machine. Its thread-local scope is restored after invokeSuspend returns or throws.
The registry rejects suspension events from older tickets under the same lock that
publishes RUNNING. Registration sequences separately reject events from older Job
lifetimes. Legacy native event entry points remain available for existing callers.

The SDK installs one completion bridge per real Job. Re-registration replaces only
its numeric callback, even after table eviction or a new collection session; an
older registration cannot replace a newer callback. A completed bridge reports
completion synchronously. Weak identity entries distinguish equal hash codes
without retaining Jobs. Diagnostic allocation failures disable collection instead
of escaping noexcept; the next enable clears partially updated diagnostic state.

Only adding or renaming test data files requires regeneration through
`:native:native.tests:generateTests`. Updating cases inside an existing file uses
the same generated runner. Device execution results must be distinguished from
successful compilation and linking.

## Coroutine eviction diagnostics

Capacity evictions emit `CoroutineRegistry eviction` followed by JSON through
`RuntimeLogInfo` with the `rt` tag, like the memory dump's Info-level diagnostics.
Enable them in the consuming sample's Kotlin/Native shared-library configuration:

```kotlin
freeCompilerArgs += "-Xruntime-logs=memoryDump=info,rt=info"
```

Apply this to each target binary used by the sample and rebuild the application
with a Runtime artifact containing this implementation. No compiler-distribution
rebuild is required just to enable these existing log sites; this is an application
build setting, not a switch that can enable logs in an already-built application.

Filter the device log by `CoroutineRegistry eviction`. Each record includes the
collection-local `seq`, victim `id`/`name`, `registeredAt`, capacity and detached-child
count. Records are emitted under the registry lock before removal, so their sequence
follows the actual FIFO eviction order. Normal completion removes a Job without an
eviction log. Keep framework records in the capture and use unique test Job names
during analysis; framework Jobs participate in the same FIFO order. Sequence gaps
make that capture incomplete and must not be interpreted as an eviction-policy failure.
The message is not constructed when Info logging for `rt` is disabled.

## Delivery contract

The Host reads only the paths returned by discovery, using `hdc file recv`.
The Runtime writes the hexadecimal credential as plain text in `cdp.txt`.
The filename extension does not provide access control; sandbox isolation and
mode 0600 remain required. Upgrade the Host before deploying this filename change;
the updated Host also accepts `cdp.token` paths advertised by older runtimes.
The token is passed separately from URLs and is sent in
`Sec-WebSocket-Protocol: kmp-cdp, kmp-token.<credential>`.
The Agent responds with `Sec-WebSocket-Protocol: kmp-cdp` only.
Credential-bearing URLs and legacy fallback are intentionally unsupported.
Agent and Host must therefore be upgraded together.

An explicit empty directory now returns `ERR_DISABLED`; it does not trigger
default-path derivation. Failure to create a credential returns `ERR_INTERNAL`.
The default sandbox path is derived only when the application has not supplied
a directory and the environment has not explicitly disabled it.

## Server error reporting

CDP errors preserve `error.code` and include `error.data.dfxCode` and `detail`.
Malformed JSON and invalid request id/method use -32700 with business code
20001. Unsupported methods use 20002, and invalid domain parameters use 20004.
Disabled coroutine queries use 20003, and queries for Jobs that are no longer
registered use 30006. Parameter validation precedes collection state checks.
Internal runtime queries retain their empty/null result contracts.

An enabled coroutine tree adds `sessionEpoch`, `snapshotId`, `complete` and
`warnings`. Capacity eviction marks that collection session incomplete with a
30005 warning. Normal termination and unregistered Scope parents do not indicate
loss. A new enable session clears the session loss count; repeated enable does not.
No expected Job count is inferred from incomplete observations.

30004 notices identify CDP event, WebSocket frame and coroutine-table drops.
Log-ring loss notices and incomplete coroutine snapshots use 30005. Sources and
count units distinguish these cases. Notices use a bounded
reserved queue and retain pending counts when it is full. Coroutine notices still in the reserved
queue are discarded when their collection epoch becomes stale. Log notices label backfill windows
and report an unknown expected count when filters prevent an exact count.
Responses that exceed the WebSocket frame limit return 30004 instead of silently
failing to send. A disconnected peer cannot receive pending notices.

Discovery advertises protocol, domain and authentication capabilities without
changing the token-file handshake. No 4003 application-freeze event is inferred
from a slow peer: the runtime has no authoritative application-freeze hook.

## Remaining self-review findings

These are existing issues, not claims that the implementation is defect-free:

1. **Bounded IO-loop blocking remains a design limitation.**
   HTTP headers are read on the single IO thread (200 ms deadline), and incomplete
   WebSocket frame reads can wait for the frame timeout. Memory and time are
   bounded, but a slow local peer can delay dispatch. A nonblocking incremental
   connection parser requires a separate state-machine change.

2. **Host reachability is not build-type evidence.**
   The Host currently treats persistent discovery unreachability as a Release
   build. Disabled configuration, credential-write failure and forwarding failure
   can also make discovery unreachable. These states should be distinguished
   before claiming a build is Release.

The CDP envelope and parameter readers validate complete JSON, duplicate fields
and integer ranges. Connection state-machine changes remain outside this fix.

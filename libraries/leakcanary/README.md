# leakcanary

OHOS KMP DFX **LeakCanary** boundary-monitoring library (OHOS-only).

- **Package**: `kotlin.dfx.leakcanary`
- **Targets**: `ohosArm64` / `ohosX64`
- **Gradle**: referenced from `cpf-sample` via `include(":leakcanary")` + `projectDir`
- **Runtime**: `Profiling.captureStackPcs`, `Debugging.dumpMemory`

The implementation approach follows the Apache-2.0-licensed `KMPLeakCanary-main/core`;
this module is the independently evolved OHOS KMP DFX variant.

## Build

```bash
export JAVA_HOME=$(/usr/libexec/java_home -v 21)
cd cpf-sample
./gradlew :leakcanary:compileKotlinOhosArm64
```

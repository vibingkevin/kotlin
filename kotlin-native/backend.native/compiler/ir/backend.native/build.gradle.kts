import org.gradle.api.tasks.testing.Test
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile

plugins {
    id("common-configuration")
    id("test-federation-convention")
    id("com.autonomousapps.dependency-analysis")
    kotlin("jvm")
    id("project-tests-convention")
    id("test-inputs-check-v2")
}

dependencies {
    api(project(":compiler:ir.tree"))

    compileOnly(jpsModel())
    compileOnly(commonDependency("org.jetbrains.intellij.deps:log4j")) { isTransitive = false }

    implementation(libs.kotlinx.coroutines.core)
    implementation(commonDependency("com.fasterxml:aalto-xml")) { isTransitive = false }
    implementation(commonDependency("org.codehaus.woodstox:stax2-api")) { isTransitive = false }
    implementation(libs.guava)
    implementation(libs.intellij.fastutil) { isTransitive = false }
    implementation(intellijJDom())
    implementation(intellijCore())
    implementation(project(":compiler:cli"))
    implementation(project(":compiler:container"))
    implementation(project(":compiler:frontend"))
    implementation(project(":compiler:fir:fir-serialization"))
    implementation(project(":compiler:fir:fir-native"))
    implementation(project(":compiler:ir.backend.common"))
    implementation(project(":compiler:ir.backend.native"))
    implementation(project(":compiler:ir.inline"))
    implementation(project(":compiler:ir.objcinterop"))
    implementation(project(":compiler:ir.serialization.common"))
    implementation(project(":compiler:ir.serialization.native"))
    implementation(project(":compiler:resolution"))
    implementation(project(":native:unsafe-mem"))
    implementation(project(":core:compiler.common.native"))
    implementation(project(":core:descriptors"))
    implementation(project(":core:descriptors.jvm"))
    implementation(project(":core:deserialization"))
    implementation(project(":kotlin-native:llvmInterop"))
    implementation(project(":kotlin-util-klib"))
    implementation(project(":kotlin-util-klib-metadata"))
    implementation(project(":native:base"))
    implementation(project(":native:frontend.native"))
    implementation(project(":native:kotlin-native-utils"))
    implementation(project(":native:objcexport-header-generator"))
    implementation(project(":native:objcexport-header-generator-k1"))
    implementation(project(":native:binary-options"))
    implementation(project(":compiler:cli:cli-native-klib"))
    implementation(project(":native:native.config"))
    implementation(project(":native:cinterop.deserialization"))
    implementation(project(":kotlinx-metadata-klib"))
    compileOnly(project(":kotlin-metadata")) // Only to fix IDE reporting unresolved references (KTI-3323).

    testImplementation(kotlinTest("junit"))
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter.api)
    testRuntimeOnly(libs.junit.jupiter.engine)
    testRuntimeOnly(libs.junit.vintage.engine)
    testRuntimeOnly(libs.junit.platform.launcher)
    testImplementation(testFixtures(project(":native:kotlin-native-utils")))
}

tasks.withType<KotlinJvmCompile>().configureEach {
    compilerOptions.optIn.addAll(
            listOf(
                    "kotlinx.cinterop.ExperimentalForeignApi",
                    "org.jetbrains.kotlin.backend.konan.InternalKotlinNativeApi",
                    "org.jetbrains.kotlin.ir.symbols.UnsafeDuringIrConstructionAPI"
            )
    )
}

sourceSets {
    "main" { projectDefault() }
    "test" {
        projectDefault()
        resources.srcDir("test/resources")
    }
}

// Keep the K2R helper manifest in sync with both AArch64 assembly providers.
// The macOS provider contains the common names; the OHOS provider also contains
// the OHOS-only names. The hand-written slow-path calls are checked separately.
val verifyK2RStubFunctions by tasks.registering {
    val ohosStubs = rootProject.file("kotlin-native/runtime/src/main/cpp/aarch64_linux_ohos_stubs/K2RStub.s")
    val macosStubs = rootProject.file("kotlin-native/runtime/src/main/cpp/aarch64_macos_stubs/K2RStub.s")
    val k2rStubFunctionsKt = file("src/org/jetbrains/kotlin/backend/konan/llvm/K2RStubFunctions.kt")

    inputs.file(ohosStubs).withPropertyName("ohosStubs")
    inputs.file(macosStubs).withPropertyName("macosStubs")
    inputs.file(k2rStubFunctionsKt).withPropertyName("k2rStubFunctionsKt")
    outputs.file(layout.buildDirectory.file("verifyK2RStubFunctions.ok"))

    doLast {
        val macroRe = Regex("""^\s*CalleeSavedRegistersStub\s+(\w+)\s*$""", RegexOption.MULTILINE)
        fun parseStubsFile(file: java.io.File, stripUnderscore: Boolean): Set<String> =
            macroRe.findAll(file.readText()).map {
                val name = it.groupValues[1]
                if (stripUnderscore) name.removePrefix("_") else name
            }.toSortedSet()

        val ohosNames = parseStubsFile(ohosStubs, stripUnderscore = false)
        val macosNames = parseStubsFile(macosStubs, stripUnderscore = true)

        val ktText = k2rStubFunctionsKt.readText()
        fun parseSetOfBlock(marker: String): Set<String> {
            val start = ktText.indexOf(marker)
            if (start < 0) {
                throw GradleException("verifyK2RStubFunctions: missing `$marker` in K2RStubFunctions.kt")
            }
            val end = ktText.indexOf(')', startIndex = start)
            if (end < 0) {
                throw GradleException("verifyK2RStubFunctions: unterminated `$marker` in K2RStubFunctions.kt")
            }
            return Regex(""""([A-Za-z_][A-Za-z0-9_]*)"""").findAll(ktText.substring(start, end))
                .map { it.groupValues[1] }
                .toSortedSet()
        }
        val commonNames = parseSetOfBlock("val names: Set<String> = setOf(")
        val ohosOnlyNames = parseSetOfBlock("val ohosOnlyNames: Set<String> = setOf(")

        if (macosNames != commonNames) {
            throw GradleException(
                "verifyK2RStubFunctions: macOS assembly/manifest drift. " +
                    "missing=${commonNames - macosNames}, extra=${macosNames - commonNames}"
            )
        }
        val expectedOhos = commonNames + ohosOnlyNames
        if (ohosNames != expectedOhos) {
            throw GradleException(
                "verifyK2RStubFunctions: OHOS assembly/manifest drift. " +
                    "missing=${expectedOhos - ohosNames}, extra=${ohosNames - expectedOhos}"
            )
        }

        fun checkSlowPathCalls(file: java.io.File, symbolPrefix: String) {
            val assembly = file.readText()
            for (name in listOf("CSafePointSlowPath", "CslowPath")) {
                val symbol = symbolPrefix + name
                val call = Regex("""(?m)^[ \t]*bl[ \t]+${Regex.escape(symbol)}[ \t]*$""")
                if (!call.containsMatchIn(assembly)) {
                    throw GradleException("verifyK2RStubFunctions: missing `bl $symbol` in ${file.path}")
                }
            }
        }
        checkSlowPathCalls(ohosStubs, symbolPrefix = "")
        checkSlowPathCalls(macosStubs, symbolPrefix = "_")

        outputs.files.singleFile.writeText("OK ${ohosNames.size} OHOS K2R helpers verified\n")
    }
}

tasks.named("compileKotlin") {
    dependsOn(verifyK2RStubFunctions)
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}

sourcesJar()
javadocJar()

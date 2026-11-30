import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.JavaExec
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.process.CommandLineArgumentProvider
import java.io.File

plugins {
    id("common-configuration")
    kotlin("jvm")
    application
    id("project-tests-convention")
    id("test-inputs-check-v2")
}

dependencies {
    implementation(project(":libraries:tools:abi-validation:abi-tools"))
    testImplementation(project(":kotlin-util-klib"))
    // KlibWriter needs the complete IO implementation, including methods stripped from the ABI reader.
    testImplementation(project(":kotlin-util-io"))
    testImplementation(project(":kotlinx-metadata-klib"))
    testImplementation(kotlinTest("junit"))
}

// Test fixtures write KLIB metadata with the standalone KLIB metadata library.
// Its internals conflict with the JVM metadata provider when the latter is shrunk.
// JVM metadata is not used by these KLIB-only tests; production dependencies remain unchanged.
configurations.named("testRuntimeClasspath") {
    exclude(group = "org.jetbrains.kotlin", module = "kotlin-metadata-jvm")
}

application {
    mainClass.set("org.jetbrains.kotlin.abiguard.OhosAbiGuardMain")
}

abstract class OhosAbiGuardArgumentProvider : CommandLineArgumentProvider {
    @get:Input
    abstract val command: Property<String>

    @get:Internal
    abstract val klibRoot: DirectoryProperty

    @get:Internal
    abstract val baselineDir: DirectoryProperty

    @get:Internal
    abstract val currentDir: DirectoryProperty

    @get:Internal
    abstract val reportDir: DirectoryProperty

    @get:Input
    abstract val platformLibsMode: Property<String>

    @get:Input
    abstract val skipIfNoBaseline: Property<String>

    @get:Input
    abstract val failOnStdlibFork: Property<String>

    @get:Input
    abstract val failOnPlatformFork: Property<String>

    @get:Optional
    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val whitelist: RegularFileProperty

    @get:Optional
    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val mergeWhitelist: RegularFileProperty

    override fun asArguments(): Iterable<String> = listOf(
        command.get(),
        "--klibRoot=${klibRoot.get().asFile.absolutePath}",
        "--baselineDir=${baselineDir.get().asFile.absolutePath}",
        "--currentDir=${currentDir.get().asFile.absolutePath}",
        "--reportDir=${reportDir.get().asFile.absolutePath}",
        "--platformLibsMode=${platformLibsMode.get()}",
        "--skipIfNoBaseline=${skipIfNoBaseline.get()}",
        "--failOnStdlibFork=${failOnStdlibFork.get()}",
        "--failOnPlatformFork=${failOnPlatformFork.get()}",
        "--whitelist=${whitelist.orNull?.asFile?.absolutePath ?: ""}",
        "--mergeWhitelist=${mergeWhitelist.orNull?.asFile?.absolutePath ?: ""}",
    )
}

val klibRootDir = rootProject.layout.projectDirectory.dir(
    providers.gradleProperty("klibRoot").orElse("kotlin-native/dist/klib")
)
val platformLibsMode = providers.gradleProperty("platformLibsMode").orElse("all")
val skipIfNoBaseline = providers.gradleProperty("skipIfNoBaseline").orElse("false")
val failOnStdlibFork = providers.gradleProperty("failOnStdlibFork").orElse("true")
val failOnPlatformFork = providers.gradleProperty("failOnPlatformFork").orElse("true")

val baselineDir = layout.projectDirectory.dir("baselines")
val currentDir = layout.buildDirectory.dir("ohos-abi/current")
val reportDir = layout.buildDirectory.dir("ohos-abi/report")
val defaultWhitelist = layout.projectDirectory.file("baselines/whitelist.txt")
val defaultMergeWhitelist = layout.projectDirectory.file("baselines/merge-whitelist.txt")
val whitelistFile = providers.gradleProperty("whitelist").map { path ->
    val file = File(path)
    if (file.isAbsolute) file else rootProject.layout.projectDirectory.file(path).asFile
}
val mergeWhitelistFile = providers.gradleProperty("mergeWhitelist").map { path ->
    val file = File(path)
    if (file.isAbsolute) file else rootProject.layout.projectDirectory.file(path).asFile
}

fun JavaExec.configureOhosAbi(command: String) {
    group = "ohosAbi"
    workingDir = rootProject.layout.projectDirectory.asFile
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("org.jetbrains.kotlin.abiguard.OhosAbiGuardMain")
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(17)) })

    val args = objects.newInstance<OhosAbiGuardArgumentProvider>()
    args.command.set(command)
    args.klibRoot.set(klibRootDir)
    args.baselineDir.set(baselineDir)
    args.currentDir.set(currentDir)
    args.reportDir.set(reportDir)
    args.platformLibsMode.set(platformLibsMode)
    args.skipIfNoBaseline.set(skipIfNoBaseline)
    args.failOnStdlibFork.set(failOnStdlibFork)
    args.failOnPlatformFork.set(failOnPlatformFork)
    if (providers.gradleProperty("whitelist").isPresent) {
        args.whitelist.set(whitelistFile.get())
    } else {
        args.whitelist.set(defaultWhitelist)
    }
    if (providers.gradleProperty("mergeWhitelist").isPresent) {
        args.mergeWhitelist.set(mergeWhitelistFile.get())
    } else {
        args.mergeWhitelist.set(defaultMergeWhitelist)
    }
    argumentProviders.add(args)
}

tasks.register<JavaExec>("dumpOhosToolchainAbi") {
    description = "Dump current OHOS stdlib and platformLib ABI"
    configureOhosAbi("dump")
}

tasks.register<JavaExec>("checkOhosToolchainAbi") {
    description = "Dump, compare against baselines/, and merge stdlib plus platformLib ABI"
    configureOhosAbi("check")
}

tasks.register<JavaExec>("updateOhosToolchainAbi") {
    description = "Dump current ABI and write it into baselines/"
    configureOhosAbi("update")
}

tasks.register<JavaExec>("checkOhosCrossTargetAbi") {
    description = "Dump and merge-check ohosArm64 vs ohosX64 stdlib and platformLib ABI"
    configureOhosAbi("check-cross-target")
}

projectTests {
    testTask(jUnitMode = JUnitMode.JUnit4) {
        useJUnit()
    }
}

/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.gradle.targets.native.tasks

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.options.Option
import org.gradle.process.ExecOperations
import org.gradle.work.DisableCachingByDefault
import org.jetbrains.kotlin.konan.target.Distribution
import org.jetbrains.kotlin.konan.target.KonanTarget
import org.jetbrains.kotlin.konan.target.loadConfigurables
import java.io.ByteArrayOutputStream
import java.io.File
import javax.inject.Inject

internal const val OHOS_COVERAGE_PROFILE_PATH = "/data/storage/el2/base/haps/entry/files/coverage/coverage.profraw"

/** Consumes an existing instrumented binary and an explicitly flushed device profile. */
@DisableCachingByDefault(because = "Coverage profiles are collected from an external device")
internal abstract class OhosCoverageReport @Inject constructor(private val execOperations: ExecOperations) : DefaultTask() {
    @get:Internal
    abstract val nativeHome: DirectoryProperty

    @get:Internal
    abstract val konanDataDirectory: Property<String>

    @get:Internal
    abstract val konanTargetName: Property<String>

    // Paths deliberately do not carry link-task dependencies: reporting must use the tested binary,
    // rather than rebuild it after its matching profile has already been collected.
    @get:Internal
    abstract val binaryPaths: ListProperty<String>

    @get:Internal
    abstract val binaryPath: Property<String>

    @get:Internal
    abstract val reportDirectory: DirectoryProperty

    @get:Internal
    abstract val sourceDirectory: DirectoryProperty

    @get:Internal
    abstract val bundleName: Property<String>

    @get:Internal
    abstract val deviceId: Property<String>

    @get:Internal
    abstract val hdcExecutable: Property<String>

    @get:Internal
    var pull: Boolean = false
        @Option(option = "pull", description = "Retrieve the flushed profile from the OHOS application sandbox.")
        set

    init {
        outputs.upToDateWhen { false }
    }

    @TaskAction
    fun generateReport() {
        val bundle = bundleName.orNull?.trim().orEmpty()
        if (pull && bundle.isEmpty()) {
            throw GradleException("Missing OHOS coverage bundle name. Specify -PohosCoverage.bundleName=<bundle-name> when using --pull.")
        }
        val distribution = Distribution(nativeHome.get().asFile.absolutePath,
            konanDataDir = konanDataDirectory.orNull?.takeIf { it.isNotBlank() })
        val target = KonanTarget.predefinedTargets.getValue(konanTargetName.get())
        val llvmDirectory = File(loadConfigurables(target, distribution.properties, distribution.dependenciesDir).absoluteLlvmHome, "bin")
        val executableSuffix = if (System.getProperty("os.name").startsWith("Windows")) ".exe" else ""
        fun tool(name: String): File = requireLlvmCoverageTool(File(llvmDirectory, name + executableSuffix), name)
        val profdataTool = tool("llvm-profdata")
        val covTool = tool("llvm-cov")
        val output = reportDirectory.get().asFile
        if (!output.isDirectory && !output.mkdirs()) throw GradleException("Cannot create coverage report directory '$output'.")
        val raw = output.resolve("coverage.profraw")
        if (pull) {
            val hdc = hdcExecutable.get()
            val targets = command(listOf(hdc, "list", "targets"), checkHdcFailure = true).lineSequence().map { it.trim() }
                .filter { it.isNotEmpty() && !it.startsWith("[") && !it.contains("Empty", ignoreCase = true) }.toList()
            val selected = selectOhosCoverageDevice(targets, deviceId.orNull)
            if (raw.exists() && !raw.delete()) throw GradleException("Cannot remove previous coverage profile '$raw'.")
            logger.lifecycle("Retrieving coverage profile from device {} (bundle {}). Flush the application before reporting.", selected, bundle)
            retrieveOhosCoverageProfile(OHOS_COVERAGE_PROFILE_PATH) {
                command(listOf(hdc, "-t", selected, "file", "recv", "-b", bundle, OHOS_COVERAGE_PROFILE_PATH, raw.absolutePath),
                    checkHdcFailure = true)
            }
        }
        requireOhosCoverageProfile(raw)
        val indexed = output.resolve("coverage.profdata")
        // Keep zero execution records so llvm-cov can show unentered inline bodies.
        command(listOf(profdataTool.absolutePath, "merge", raw.absolutePath, "-o", indexed.absolutePath))
        val profileIds = ohosProfileBinaryIds(command(listOf(profdataTool.absolutePath, "show", "--binary-ids", indexed.absolutePath)))
        val binaries = selectOhosCoverageBinaries(binaryPaths.get().map(::File), binaryPath.orNull, profileIds)
        // Clear stale report pages without deleting the profile used by this invocation.
        output.resolve("index.html").delete()
        output.resolve("coverage").deleteRecursively()
        command(listOf(covTool.absolutePath, "show", binaries.first().absolutePath) +
            binaries.drop(1).map { "-object=${it.absolutePath}" } + listOf(
            "-instr-profile=${indexed.absolutePath}", "-format=html", "-output-dir=${output.absolutePath}",
            "-compilation-dir=${sourceDirectory.get().asFile.absolutePath}", "-show-line-counts", "-show-branches=count"))
        val index = output.resolve("index.html")
        if (!index.isFile) throw GradleException("llvm-cov did not produce the expected HTML report: '$index'.")
        logger.lifecycle("See the coverage report at: {}", index.toPath().toUri())
    }

    private fun command(arguments: List<String>, checkHdcFailure: Boolean = false): String {
        val output = ByteArrayOutputStream()
        val result = try {
            execOperations.exec {
                it.commandLine(arguments)
                it.standardOutput = output
                it.errorOutput = output
                it.isIgnoreExitValue = true
            }
        } catch (e: Exception) {
            throw GradleException("Could not execute '${arguments.first()}'. Check that the tool is installed and available. ${e.message}", e)
        }
        val diagnostic = output.toString(Charsets.UTF_8.name())
        val hdcFailed = checkHdcFailure && diagnostic.lineSequence().any { it.trimStart().startsWith("[Fail]", ignoreCase = true) }
        if (result.exitValue != 0 || hdcFailed) {
            throw GradleException("Coverage command failed (exit ${result.exitValue}): ${arguments.joinToString(" ")}\n$diagnostic")
        }
        if (diagnostic.contains("warning:", ignoreCase = true)) logger.warn(diagnostic)
        else if (diagnostic.isNotBlank()) logger.info(diagnostic)
        return diagnostic
    }

}

internal fun selectOhosCoverageDevice(targets: List<String>, configuredDeviceId: String?): String {
    val configured = configuredDeviceId?.trim()?.takeIf { it.isNotEmpty() }
    if (configured != null) {
        if (configured !in targets) throw GradleException("OHOS device '$configured' is not connected. Connected devices: $targets")
        return configured
    }
    if (targets.size > 1) {
        throw GradleException("Multiple OHOS devices are connected. Specify a device ID with '-PohosCoverage.deviceId=<device-id>'.")
    }
    return targets.singleOrNull()
        ?: throw GradleException("No OHOS device is connected. Connect a device and verify it with 'hdc list targets'.")
}

internal fun requireLlvmCoverageTool(file: File, tool: String): File {
    if (!file.isFile) {
        throw GradleException("Required LLVM coverage tool '$tool' was not found. Configure the LLVM tool path or install a compatible LLVM toolchain.",
            IllegalStateException("Expected tool path: '${file.absolutePath}'"))
    }
    return file
}

internal fun requireOhosCoverageProfile(file: File) {
    if (!file.isFile || file.length() == 0L) {
        throw GradleException("The retrieved coverage profile is missing or empty: '$file'. Run the test and flush coverage data before generating the report.")
    }
}

internal fun retrieveOhosCoverageProfile(devicePath: String, transfer: () -> Unit) {
    try {
        transfer()
    } catch (failure: GradleException) {
        // Keep the HDC command, exit code and original diagnostics in the cause.
        throw GradleException("Failed to retrieve the coverage profile from '$devicePath'. " +
                "Verify that the app has completed testing and flushed the profile, and that the device path is accessible.", failure)
    }
}

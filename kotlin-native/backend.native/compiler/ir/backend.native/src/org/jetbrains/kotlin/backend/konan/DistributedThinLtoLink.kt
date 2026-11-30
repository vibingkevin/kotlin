/*
 * Copyright 2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan

import org.jetbrains.kotlin.konan.KonanExternalToolFailure
import org.jetbrains.kotlin.konan.exec.Command
import org.jetbrains.kotlin.konan.target.KonanTarget
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Paths
import java.util.concurrent.TimeUnit

/**
 * Distributed ThinLTO settings. [distributor] is a user-provided executable: it receives a JSON batch on stdin,
 * must run every backend task, and must leave the ELF objects next to the staged bitcode.
 */
internal class DistributedThinLtoSettings(
        val llvmHome: File,
        val plugin: File,
        val worker: File,
        val jobs: Int,
        val distributor: String,
        val target: KonanTarget,
)

/**
 * Runs ThinLink, the distributed backend batch and the final link from the compiler.
 *
 * Ordinary failures (unsupported inputs, distributor errors, invalid objects) fall back to the original local lld
 * command. Allocation failures are fatal: a local retry would repeat the same memory pressure.
 */
internal class DistributedThinLtoLink(
        lldCommand: List<String>,
        redirectInputFile: File?,
        workingDirectory: File?,
        private val settings: DistributedThinLtoSettings,
) : Command(lldCommand, redirectInputFile, workingDirectory) {

    override fun execute() {
        val lld = argsWithExecutable
        try {
            DistributedThinLtoRun(lld, workingDirectory, settings, ::report).run()
        } catch (failure: DistributionFailure) {
            report("ThinLTO: distributed execution failed (${failure.message}); using local lld")
            Command(lld, redirectInputFile, workingDirectory).execute()
        } catch (failure: IOException) {
            report("ThinLTO: distributed execution failed (${failure.message}); using local lld")
            Command(lld, redirectInputFile, workingDirectory).execute()
        }
    }

    private fun report(message: String) {
        logger?.invoke { message } ?: println(message)
    }
}

/** An ordinary distributed-link failure. The caller falls back to the local linker. */
internal class DistributionFailure(message: String) : RuntimeException(message)

private const val MEMORY_MARKER = "KONAN_THINLTO_MEMORY_FAILURE"
private val MEMORY_PATTERN = Regex(
        "out of memory|cannot allocate memory|std::bad_alloc|LLVM ERROR:.*allocation failed",
        RegexOption.IGNORE_CASE,
)
private const val SIGKILL_STATUS = 128 + 9
private const val DEFAULT_BATCH_TIMEOUT_SECONDS = 1800L
private const val MEMORY_TAIL_CHARS = 1024
internal val SIZE_PIPELINE = Regex("--lto-newpm-passes=thinlto<(Os|Oz)>")

private class BackendTask(val cmd: List<String>, val inputs: List<String>, val outputs: List<String>)

private class DistributedThinLtoRun(
        private val lld: List<String>,
        private val cwd: File?,
        private val settings: DistributedThinLtoSettings,
        private val report: (String) -> Unit,
) {
    fun run() {
        // K/N puts native libraries in GNU response files. Expand them before replacing bitcode inputs.
        val args = expandResponseFiles(lld, cwd)
        rejectUnsupportedLtoArgs(args, settings.plugin)
        val batchTimeout = batchTimeoutSeconds()
        val modules = standaloneModules(args)
        val workspace = Files.createTempDirectory(Paths.get("/tmp"), "konan-thinlto-").toFile()
        try {
            link(args, modules, workspace, batchTimeout)
        } finally {
            workspace.deleteRecursively()
        }
    }

    private fun link(args: List<String>, modules: List<String>, root: File, batchTimeout: Long) {
        val replacements = LinkedHashMap<String, String>()
        modules.forEachIndexed { index, module ->
            val staged = File(root, "module-$index.bc")
            resolveFile(cwd, module).copyTo(staged)
            replacements[module] = staged.path
        }
        val objectsList = File(root, "objects.txt")
        val indexArgs = args.drop(1).map { replacements[it] ?: it }
        runLinker(args[0], File(root, "index.rsp"),
                indexArgs + listOf("--thinlto-index-only=${objectsList.path}", "--thinlto-emit-imports-files"))
        val selected = readLines(objectsList)
        if (selected.toSet() != replacements.values.toSet()) {
            throw DistributionFailure("ThinLink selected archive or unexpected modules")
        }
        val tasks = selected.map { backendTask(it, args, selected) }
        val clang = File(settings.llvmHome, "bin/clang").path
        val toolchain = runTool(listOf(clang, "--version"), cwd, captureStdout = true)
                .lines().firstOrNull() ?: throw DistributionFailure("clang --version produced no output")
        report("ThinLTO: distributing ${tasks.size} backend tasks")
        val manifest = Files.createTempFile("konan-thinlto-manifest", ".json").toFile()
        try {
            manifest.writeText(manifestJson(root, settings.jobs, tasks, toolchain))
            runTool(listOf(settings.distributor), cwd, stdin = manifest,
                    env = mapOf("KONAN_THINLTO_BATCH" to "1"), timeoutSeconds = batchTimeout)
        } finally {
            manifest.delete()
        }
        validateObjects(tasks)
        val finalArgs = args.drop(1).map { replacements[it]?.let { staged -> "${staged}.o" } ?: it }
        runLinker(args[0], File(root, "final.rsp"), finalArgs)
        report("ThinLTO: distributed backend tasks and final link completed")
    }

    private fun backendTask(module: String, args: List<String>, selected: List<String>): BackendTask {
        val imports = readLines(File("$module.imports"))
        if (!selected.containsAll(imports)) throw DistributionFailure("unexpected ThinLTO imports")
        val index = "$module.thinlto.bc"
        val output = "$module.o"
        return BackendTask(
                cmd = listOf(settings.worker.path, module, "-thinlto-index=$index",
                        "-pass-plugin=${settings.plugin.path}") + backendFlags(args) + "-o=$output",
                inputs = (listOf(module, index) + imports).distinct(),
                outputs = listOf(output),
        )
    }

    private fun validateObjects(tasks: List<BackendTask>) {
        val machine = elfMachine(settings.target)
        for (task in tasks) {
            val output = File(task.outputs.single())
            val header = if (output.isFile) readHeader(output) else ByteArray(0)
            if (!isElf64Relocatable(header, machine)) {
                throw DistributionFailure("distributor returned an invalid ${settings.target.name} object")
            }
        }
    }

    /** lld reads these response files with GNU tokenization, so every argument is quoted. */
    private fun runLinker(executable: String, response: File, args: List<String>) {
        response.writeText(args.joinToString("") { "\"" + it.replace("\\", "\\\\").replace("\"", "\\\"") + "\"\n" })
        runTool(listOf(executable, "@${response.path}"), cwd)
    }

    private fun batchTimeoutSeconds(): Long {
        val text = System.getenv("KONAN_THINLTO_BATCH_TIMEOUT_SECONDS") ?: return DEFAULT_BATCH_TIMEOUT_SECONDS
        val seconds = text.toLongOrNull()
                ?: throw DistributionFailure("KONAN_THINLTO_BATCH_TIMEOUT_SECONDS must be an integer")
        if (seconds <= 0) throw DistributionFailure("KONAN_THINLTO_BATCH_TIMEOUT_SECONDS must be positive")
        return seconds
    }
}

/** Runs a tool and returns its stdout. Non-zero exits throw [DistributionFailure], or a fatal memory failure. */
private fun runTool(
        command: List<String>,
        workingDirectory: File?,
        stdin: File? = null,
        env: Map<String, String> = emptyMap(),
        timeoutSeconds: Long? = null,
        captureStdout: Boolean = false,
): String {
    val stdout = Files.createTempFile("konan-thinlto-out", ".txt").toFile()
    val stderr = Files.createTempFile("konan-thinlto-err", ".txt").toFile()
    try {
        val builder = ProcessBuilder(command)
        workingDirectory?.let { builder.directory(it) }
        builder.environment().putAll(env)
        builder.redirectOutput(stdout)
        builder.redirectError(stderr)
        builder.redirectInput(stdin?.let { ProcessBuilder.Redirect.from(it) } ?: ProcessBuilder.Redirect.INHERIT)
        val process = builder.start()
        if (timeoutSeconds == null) {
            process.waitFor()
        } else if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
            killProcess(process)
            throw DistributionFailure("${File(command[0]).name} timed out after $timeoutSeconds seconds")
        }
        val status = process.exitValue()
        val stderrReason = forwardStderr(stderr)
        val text = stdout.readText()
        if (!captureStdout) print(text)
        if (status == 0) return text
        val name = File(command[0]).name
        val reason = stderrReason ?: memoryDiagnostic(status, "")
        if (reason != null) {
            throw KonanExternalToolFailure(
                    "ThinLTO: $name failed: $reason (status $status). " +
                            "Increase memory available to the host, container or WSL worker, or lower concurrency " +
                            "with -Xbinary=thinLtoJobs=<N> (Gradle: kotlin.native.binary.thinLtoJobs=<N>); " +
                            "with a distributor, also lower local_jobs=<N> in the scheduler JSON. " +
                            "To disable this path, set -Xbinary=enableThinLTO=false.",
                    name)
        }
        throw DistributionFailure("$name exited with status $status")
    } finally {
        stdout.delete()
        stderr.delete()
    }
}

/** Forwards stderr to the console and returns the memory-failure reason it contains, if any. */
private fun forwardStderr(file: File): String? {
    var reason: String? = null
    var tail = ""
    file.inputStream().use { input ->
        val buffer = ByteArray(65536)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            val detail = String(buffer, 0, read, StandardCharsets.UTF_8)
            System.err.print(detail)
            reason = memoryDiagnostic(null, tail + detail) ?: reason
            tail = detail.takeLast(MEMORY_TAIL_CHARS)
        }
    }
    return reason
}

/** Like the reference scheduler, a timed-out distributor is killed without its process group. */
private fun killProcess(process: Process) {
    process.destroyForcibly()
    process.waitFor()
}

private fun readHeader(file: File): ByteArray = RandomAccessFile(file, "r").use { input ->
    val buffer = ByteArray(20)
    val read = input.read(buffer)
    buffer.copyOf(maxOf(read, 0))
}

internal fun memoryDiagnostic(status: Int?, text: String): String? = when {
    text.contains(MEMORY_MARKER) -> "worker reported an allocation failure or possible OOM (see diagnostics)"
    MEMORY_PATTERN.containsMatchIn(text) -> "memory allocation failed"
    status == SIGKILL_STATUS -> "process was killed (possible OOM; SIGKILL alone does not prove memory exhaustion)"
    else -> null
}

private fun resolveFile(base: File?, path: String): File {
    val file = File(path)
    return if (file.isAbsolute || base == null) file else File(base, path)
}

private fun readLines(file: File): List<String> =
        file.readText().lines().filter { it.isNotEmpty() }

/** Expands `@file` arguments recursively, rejecting cycles and nesting deeper than 16 levels. */
internal fun expandResponseFiles(args: List<String>, base: File?, active: List<File> = emptyList()): List<String> {
    val result = ArrayList<String>()
    for (arg in args) {
        if (arg.startsWith("@")) {
            val path = resolveFile(base, arg.substring(1)).canonicalFile
            if (path in active || active.size >= 16) throw DistributionFailure("recursive linker response file")
            result += expandResponseFiles(shellSplit(path.readText()), base, active + path)
        } else {
            result += arg
        }
    }
    return result
}

/** POSIX-shell-like splitting for response files: quotes group, backslash escapes. */
internal fun shellSplit(text: String): List<String> {
    val tokens = ArrayList<String>()
    val current = StringBuilder()
    var inToken = false
    var i = 0
    while (i < text.length) {
        val c = text[i]
        when {
            c == '\'' -> {
                val end = text.indexOf('\'', i + 1)
                if (end < 0) throw DistributionFailure("no closing quotation in response file")
                current.append(text, i + 1, end)
                inToken = true
                i = end + 1
            }
            c == '"' -> {
                inToken = true
                i++
                while (true) {
                    if (i >= text.length) throw DistributionFailure("no closing quotation in response file")
                    val d = text[i]
                    if (d == '"') break
                    if (d == '\\' && i + 1 < text.length && (text[i + 1] == '\\' || text[i + 1] == '"')) {
                        current.append(text[i + 1])
                        i += 2
                    } else {
                        current.append(d)
                        i++
                    }
                }
                i++
            }
            c == '\\' -> {
                if (i + 1 >= text.length) throw DistributionFailure("no escaped character in response file")
                current.append(text[i + 1])
                inToken = true
                i += 2
            }
            c.isWhitespace() -> {
                if (inToken) {
                    tokens += current.toString()
                    current.clear()
                    inToken = false
                }
                i++
            }
            else -> {
                current.append(c)
                inToken = true
                i++
            }
        }
    }
    if (inToken) tokens += current.toString()
    return tokens
}

private fun isCustomLtoOption(arg: String): Boolean = when {
    arg.startsWith("--lto-") -> arg != "--lto-O3" && arg != "--lto-CGO3" && !SIZE_PIPELINE.matches(arg)
    arg.startsWith("--thinlto-") -> !arg.startsWith("--thinlto-jobs=")
    arg.startsWith("--plugin-opt=") -> !arg.startsWith("--plugin-opt=mcpu=")
    else -> false
}

internal fun rejectUnsupportedLtoArgs(args: List<String>, plugin: File) {
    for (arg in args) {
        if (isCustomLtoOption(arg)) throw DistributionFailure("custom LTO options require local ThinLTO")
        if (arg.startsWith("--load-pass-plugin=") &&
                File(arg.substringAfter("=")).canonicalFile != plugin.canonicalFile) {
            throw DistributionFailure("additional pass plugins require local ThinLTO")
        }
    }
}

private fun standaloneModules(args: List<String>): List<String> {
    val modules = args.drop(1).filter { it.endsWith(".bc") && resolveFile(null, it).isFile }.distinct()
    if (modules.isEmpty()) throw DistributionFailure("no standalone ThinLTO modules")
    return modules
}

/** Maps lld's CPU and feature options to the flags the konan-lto worker accepts. */
internal fun backendFlags(args: List<String>): List<String> {
    val flags = ArrayList<String>()
    val features = ArrayList<String>()
    for (arg in args) {
        val size = SIZE_PIPELINE.matchEntire(arg)
        when {
            // The worker defaults to O3; size builds select lld's equivalent pipeline.
            size != null -> flags += "-backend-pipeline=thinlto<${size.groupValues[1]}>"
            arg.startsWith("--plugin-opt=mcpu=") -> flags += "-cpu=" + arg.split("=", limit = 3)[2]
            arg.startsWith("--mllvm=-mattr=") -> features += arg.split("=", limit = 3)[2]
            arg.startsWith("--mllvm=") -> flags += arg.substringAfter("=")
        }
    }
    if (features.isNotEmpty()) flags += "-features=" + features.joinToString(",")
    return flags
}

internal fun elfMachine(target: KonanTarget): Int = when (target) {
    KonanTarget.OHOS_ARM64 -> 183
    KonanTarget.OHOS_X64 -> 62
    else -> throw IllegalStateException("distributed ThinLTO does not support ${target.name}")
}

/** Checks for an ELF64 little-endian relocatable object for [machine]. */
internal fun isElf64Relocatable(header: ByteArray, machine: Int): Boolean {
    if (header.size != 20) return false
    if (!header.copyOfRange(0, 6).contentEquals(byteArrayOf(0x7f, 0x45, 0x4c, 0x46, 2, 1))) return false
    if (header[16].toInt() != 1 || header[17].toInt() != 0) return false
    val found = (header[18].toInt() and 0xff) or ((header[19].toInt() and 0xff) shl 8)
    return found == machine
}

private fun manifestJson(root: File, jobs: Int, tasks: List<BackendTask>, toolchain: String): String = buildString {
    append("{\"version\":1,\"cwd\":").append(jsonString(root.path))
    append(",\"jobs\":").append(jobs)
    append(",\"tasks\":[")
    tasks.forEachIndexed { index, task ->
        if (index > 0) append(',')
        append("{\"cmd\":").append(jsonArray(task.cmd))
        append(",\"inputs\":").append(jsonArray(task.inputs))
        append(",\"outputs\":").append(jsonArray(task.outputs)).append('}')
    }
    append("],\"toolchain\":").append(jsonString(toolchain)).append('}')
}

private fun jsonArray(values: List<String>): String = values.joinToString(",", "[", "]") { jsonString(it) }

internal fun jsonString(value: String): String = buildString {
    append('"')
    for (c in value) {
        when {
            c == '"' -> append("\\\"")
            c == '\\' -> append("\\\\")
            c == '\n' -> append("\\n")
            c == '\r' -> append("\\r")
            c == '\t' -> append("\\t")
            c < ' ' -> append("\\u").append(c.code.toString(16).padStart(4, '0'))
            else -> append(c)
        }
    }
    append('"')
}

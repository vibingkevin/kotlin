/*
 * Copyright 2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan

import org.jetbrains.kotlin.konan.KonanExternalToolFailure
import org.jetbrains.kotlin.konan.exec.Command
import org.jetbrains.kotlin.konan.target.HostManager
import org.jetbrains.kotlin.konan.target.KonanTarget
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.nio.file.Files

class DistributedThinLtoLinkTest {
    @Test
    fun `response files keep quoted spaces and reject cycles`() {
        assertEquals(listOf("a b", "c d", "e\"f", "plain.a"), shellSplit("'a b' c\\ d \"e\\\"f\" plain.a"))
        val root = Files.createTempDirectory("thinlto-rsp").toFile()
        try {
            val response = File(root, "libraries.rsp")
            response.writeText("'library with spaces.a' plain.a")
            assertEquals(listOf("ld.lld", "library with spaces.a", "plain.a"),
                    expandResponseFiles(listOf("ld.lld", "@${response.path}"), root))
            response.writeText("@${response.path}")
            assertThrows(DistributionFailure::class.java) {
                expandResponseFiles(listOf("@${response.path}"), root)
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `response file tokenizer handles empty arguments and rejects unfinished tokens`() {
        assertEquals(listOf("", "plain", "a\\q", "b\\c"), shellSplit("""  "" plain "a\q" "b\\c"  """))
        for (malformed in listOf("'unclosed", "\"unclosed", "trailing\\", "\"trailing\\")) {
            assertThrows(DistributionFailure::class.java, { shellSplit(malformed) }, malformed)
        }
    }

    @Test
    fun `response file expansion limits nested includes`() {
        val root = Files.createTempDirectory("thinlto-rsp-depth").toFile()
        try {
            for (index in 0..16) {
                File(root, "$index.rsp").writeText(if (index == 16) "input.a" else "@${index + 1}.rsp")
            }
            assertEquals(listOf("input.a"), expandResponseFiles(listOf("@1.rsp"), root))
            assertThrows(DistributionFailure::class.java) {
                expandResponseFiles(listOf("@0.rsp"), root)
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `backend flags forward size pipeline cpu and target features`() {
        assertEquals(
                listOf("-backend-pipeline=thinlto<Oz>", "-cpu=generic", "-enable-kotlin-stub-generator=true",
                        "-features=+neon,-outline-atomics"),
                backendFlags(listOf("--lto-newpm-passes=thinlto<Oz>", "--plugin-opt=mcpu=generic",
                        "--mllvm=-mattr=+neon", "--mllvm=-enable-kotlin-stub-generator=true",
                        "--mllvm=-mattr=-outline-atomics", "--lto-O3")))
    }

    @Test
    fun `custom LTO options and foreign pass plugins require local link`() {
        val plugin = File("/tools/libKotlinThinLTO.so")
        for (option in listOf("--lto-O1", "--plugin-opt=O1", "--thinlto-cache-dir=/tmp/cache",
                "--lto-newpm-passes=default<O3>", "--lto-newpm-passes=thinlto<O1>",
                "--load-pass-plugin=/extra/plugin.so")) {
            assertThrows(DistributionFailure::class.java, { rejectUnsupportedLtoArgs(listOf("ld.lld", option), plugin) }, option)
        }
        rejectUnsupportedLtoArgs(listOf("ld.lld", "--lto-newpm-passes=thinlto<Os>", "--lto-CGO3",
                "--load-pass-plugin=${plugin.path}", "--thinlto-jobs=2"), plugin)
    }

    @Test
    fun `ELF validation checks class, byte order, type and machine`() {
        fun header(machine: Int, cls: Int = 2, type: Int = 1) = byteArrayOf(
                0x7f, 0x45, 0x4c, 0x46, cls.toByte(), 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
                type.toByte(), 0, machine.toByte(), 0)
        assertTrue(isElf64Relocatable(header(183), 183))
        assertTrue(isElf64Relocatable(header(62), 62))
        assertEquals(false, isElf64Relocatable(header(62), 183))
        assertEquals(false, isElf64Relocatable(header(183, cls = 1), 183))
        assertEquals(false, isElf64Relocatable(header(183, type = 2), 183))
        assertEquals(false, isElf64Relocatable(ByteArray(3), 183))
    }

    @Test
    fun `manifest strings are JSON escaped`() {
        assertEquals("\"a\\\"b\\\\c\\n\\u0001\"", jsonString("a\"b\\c\n\u0001"))
    }

    @Test
    fun `distributed link runs index, backends and final link`() = withFixture("ok") { fixture ->
        val command = fixture.link()
        val messages = command.captureLog()
        command.execute()
        assertTrue(messages.contains("ThinLTO: distributed backend tasks and final link completed"), messages.toString())
        val calls = fixture.log.readLines()
        assertEquals(2, calls.size, calls.joinToString("\n"))
        assertTrue(calls[1].contains("module-0.bc.o"), calls[1])
        assertTrue(File(fixture.root, "result.so").exists())
        val manifest = fixture.manifest.readText()
        assertEquals(2, Regex("-thinlto-index=").findAll(manifest).count(), manifest)
        assertTrue(manifest.contains("\"jobs\":2"), manifest)
    }

    @Test
    fun `distributor failure falls back to the original local link`() = withFixture("fail") { fixture ->
        val command = fixture.link()
        val messages = command.captureLog()
        command.execute()
        assertFallback(fixture, messages)
    }

    @Test
    fun `invalid distributed objects fall back to the original local link`() = withFixture("invalid") { fixture ->
        val command = fixture.link()
        val messages = command.captureLog()
        command.execute()
        assertFallback(fixture, messages)
    }

    @Test
    fun `missing bitcode inputs fall back before running ThinLink`() = withFixture("ok") { fixture ->
        fixture.modules.forEach { assertTrue(it.delete()) }
        val command = fixture.link()
        val messages = command.captureLog()
        command.execute()
        assertTrue(messages.any { it.contains("no standalone ThinLTO modules") }, messages.toString())
        assertEquals(1, fixture.log.readLines().size)
        assertFalse(fixture.manifest.exists())
    }

    @Test
    fun `memory failure is fatal and does not fall back`() = withFixture("oom") { fixture ->
        assertThrows(KonanExternalToolFailure::class.java) { fixture.link().execute() }
        assertEquals(1, fixture.log.readLines().size, "only the ThinLink index run may have executed")
    }

    private fun assertFallback(fixture: Fixture, messages: List<String>) {
        assertTrue(messages.any { it.contains("using local lld") }, messages.toString())
        val calls = fixture.log.readLines()
        assertEquals(2, calls.size, calls.joinToString("\n"))
        assertTrue(calls.last().contains(fixture.modules[0].path), calls.last())
        assertTrue(File(fixture.root, "result.so").exists())
    }

    private class Fixture(val root: File, mode: String) {
        val log = File(root, "calls.log")
        val manifest = File(root, "manifest.json")
        val modules = listOf(File(root, "src/first.bc"), File(root, "src/second.bc"))
        private val llvmHome = File(root, "llvm")
        private val lld = executable(File(llvmHome, "bin/ld.lld"), LLD_SCRIPT.replace("PLACEHOLDER_LOG", log.path))
        private val distributor = executable(File(root, "distributor"), DISTRIBUTOR_SCRIPT
                .replace("PLACEHOLDER_MANIFEST", manifest.path)
                .replace("PLACEHOLDER_MODE", mode))
        private val settings = DistributedThinLtoSettings(
                llvmHome = llvmHome,
                plugin = File(root, "libKotlinThinLTO.so"),
                worker = File(root, "konan-lto"),
                jobs = 2,
                distributor = distributor.path,
                target = KonanTarget.OHOS_ARM64,
        )

        init {
            executable(File(llvmHome, "bin/clang"), "#!/bin/sh\necho 'CPF LLVM version 19'\n")
            modules.forEach { it.parentFile.mkdirs(); it.writeText("bitcode") }
        }

        fun link(): DistributedThinLtoLink = DistributedThinLtoLink(
                listOf(lld.path, "-shared", modules[0].path, modules[1].path, "-o", File(root, "result.so").path),
                null, root, settings)
    }

    private fun withFixture(mode: String, body: (Fixture) -> Unit) {
        assumeFalse(HostManager.hostIsMingw)
        val root = Files.createTempDirectory("thinlto-distributed").toFile()
        try {
            body(Fixture(root, mode))
        } finally {
            root.deleteRecursively()
        }
    }
}

private fun Command.captureLog(): MutableList<String> {
    val messages = mutableListOf<String>()
    logWith { messages += it() }
    return messages
}

private const val HEADER = """target datalayout = "e-m:e-i8:8:32-i16:16:32-i64:64-i128:128-n32:64-S128"
target triple = "aarch64-unknown-linux-ohos"
"""

/** Runs a real tool and returns its stdout; fails the test on a non-zero exit. */
private fun exec(vararg command: String): String {
    val process = ProcessBuilder(*command).redirectErrorStream(true).start()
    val output = process.inputStream.bufferedReader().readText()
    assertEquals(0, process.waitFor(), "${command.joinToString(" ")}\n$output")
    return output
}

/**
 * Cross-module import with the real LLVM tools. Enabled with KONAN_THINLTO_TEST_LLVM (LLVM home),
 * KONAN_THINLTO_TEST_PLUGIN (libKotlinThinLTO) and KONAN_THINLTO_TEST_DISTRIBUTOR (distributor executable).
 * The `konan-lto` worker is expected next to the plugin.
 */
class DistributedThinLtoRealLlvmTest {
    @Test
    fun `distributed cross-module import uses the real backend`() {
        val llvm = System.getenv("KONAN_THINLTO_TEST_LLVM")?.let(::File)
        val plugin = System.getenv("KONAN_THINLTO_TEST_PLUGIN")?.let(::File)
        val distributor = System.getenv("KONAN_THINLTO_TEST_DISTRIBUTOR")
        assumeTrue(llvm != null && plugin != null && distributor != null && !HostManager.hostIsMingw)
        val root = Files.createTempDirectory("thinlto-real").toFile()
        try {
            // Keep caller and callee in separate modules until ThinLink, so the import is what makes this pass.
            val sources = listOf(
                    "declare i32 @helper(i32)\ndefine i32 @entry() { %r = call i32 @helper(i32 41)\n ret i32 %r }",
                    "define hidden i32 @helper(i32 %x) { %r = add i32 %x, 1\n ret i32 %r }",
            )
            val modules = sources.mapIndexed { index, ir ->
                val ll = File(root, "module$index.ll").apply { writeText(HEADER + ir) }
                val bc = File(root, "module$index.bc")
                exec(File(llvm, "bin/opt").path, "-module-summary", ll.path, "-o", bc.path)
                bc
            }
            val output = File(root, "with.so")
            val command = DistributedThinLtoLink(
                    listOf(File(llvm, "bin/ld.lld").path, "-shared", "--thinlto-jobs=2",
                            "--load-pass-plugin=${plugin!!.path}", modules[0].path, modules[1].path,
                            "-o", output.path),
                    null, root,
                    DistributedThinLtoSettings(llvm!!, plugin, File(plugin.parentFile, "konan-lto"), 2,
                            distributor!!, KonanTarget.OHOS_ARM64))
            val messages = command.captureLog()
            command.execute()
            assertTrue(messages.contains("ThinLTO: distributed backend tasks and final link completed"), messages.toString())
            val disassembly = exec(File(llvm, "bin/llvm-objdump").path, "-d", output.path)
            assertTrue(disassembly.contains("#0x2a"), disassembly)
            assertFalse(disassembly.contains("bl\t"), disassembly)
        } finally {
            root.deleteRecursively()
        }
    }
}

private fun executable(file: File, text: String): File {
    file.parentFile.mkdirs()
    file.writeText(text.replace('¤', '$'))
    file.setExecutable(true)
    return file
}

/**
 * Fake ld.lld: logs the fully expanded arguments of every invocation (response files are deleted by the compiler).
 * The ThinLink run (`--thinlto-index-only`) lists the staged modules and creates their `.thinlto.bc` and `.imports`
 * side files; a final link creates its `-o` output.
 */
private val LLD_SCRIPT = """
#!/bin/sh
all=
index=
out=
prev=
bcs=
handle() {
  a=¤1
  a=¤{a#\"}
  a=¤{a%\"}
  all="¤all ¤a"
  if [ "¤prev" = "-o" ]; then out=¤a; prev=; return; fi
  case "¤a" in
    -o) prev=-o ;;
    --thinlto-index-only=*) index=¤{a#--thinlto-index-only=} ;;
    *.bc) bcs="¤bcs ¤a" ;;
  esac
}
for arg in "¤@"; do
  case "¤arg" in
    @*) while IFS= read -r line; do handle "¤line"; done < "¤{arg#@}" ;;
    *) handle "¤arg" ;;
  esac
done
if [ -n "¤index" ]; then
  : > "¤index"
  for bc in ¤bcs; do
    echo "¤bc" >> "¤index"
    : > "¤bc.thinlto.bc"
    : > "¤bc.imports"
  done
elif [ -n "¤out" ]; then
  : > "¤out"
fi
echo "ld.lld¤all" >> 'PLACEHOLDER_LOG'
exit 0
""".trimIndent()

/**
 * Fake distributor: stores the manifest, then writes an object for each task. `mode` selects the failure.
 * The success object is a minimal ELF64 little-endian relocatable for AArch64 (machine 183).
 */
private val DISTRIBUTOR_SCRIPT = """
#!/bin/sh
cat > 'PLACEHOLDER_MANIFEST'
case 'PLACEHOLDER_MODE' in
  fail) exit 1 ;;
  oom) echo 'KONAN_THINLTO_MEMORY_FAILURE: worker reported' >&2; exit 86 ;;
esac
grep -o -- '-o=[^"]*' 'PLACEHOLDER_MANIFEST' | while IFS= read -r p; do
  out=¤{p#-o=}
  if [ 'PLACEHOLDER_MODE' = invalid ]; then
    printf 'bad object' > "¤out"
  else
    printf '\177ELF\002\001\000\000\000\000\000\000\000\000\000\000\001\000\267\000' > "¤out"
  fi
done
exit 0
""".trimIndent()

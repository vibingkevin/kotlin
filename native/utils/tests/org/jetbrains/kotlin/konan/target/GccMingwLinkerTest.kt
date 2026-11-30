/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.konan.target

import org.jetbrains.kotlin.konan.properties.TargetableExternalStorage
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Path

/**
 * [GccBasedLinker.finalLinkCommands], [MingwLinker.finalLinkCommands] and the profile runtime lookup of every linker
 * that supports `needsProfileLibrary`. The configurables are backed by an in-memory property map, so nothing is
 * executed and no Native distribution is required.
 */
class GccMingwLinkerTest {
    private class MapStorage(
        private val base: File,
        private val strings: Map<String, String>,
        private val lists: Map<String, List<String>>,
    ) : TargetableExternalStorage {
        override fun targetString(key: String) = strings[key]
        override fun targetList(key: String) = lists[key].orEmpty()
        override fun hostString(key: String) = strings[key]
        override fun hostList(key: String) = lists[key].orEmpty()
        override fun hostTargetString(key: String) = strings[key]
        override fun hostTargetList(key: String) = lists[key].orEmpty()
        override fun absolute(value: String?): String = File(base, value!!).absolutePath
        override fun downloadDependencies() {}
    }

    private class StubGcc(override val target: KonanTarget, storage: TargetableExternalStorage) :
        GccConfigurables, TargetableExternalStorage by storage

    private class StubMingw(override val target: KonanTarget, storage: TargetableExternalStorage) :
        MingwConfigurables, TargetableExternalStorage by storage {
        override val windowsKit: WindowsKit get() = error("not used by the linker commands")
        override val msvc: Msvc get() = error("not used by the linker commands")
    }

    private fun gcc(base: Path) = StubGcc(
        KonanTarget.LINUX_X64,
        MapStorage(
            base.toFile(),
            mapOf(
                "targetSysRoot" to "sysroot", "llvmHome" to "llvm", "linker" to "bin/ld", "crtFilesLocation" to "usr/lib",
                "libGcc" to "lib/gcc", "dynamicLinker" to "/lib64/ld.so",
            ),
            mapOf(
                "abiSpecificLibraries" to listOf("usr/lib64"), "linkerGccFlags" to listOf("-lgcc"),
                "linkerKonanFlags" to listOf("-lc"), "linkerDynamicFlags" to listOf("-shared"),
                "linkerOptimizationFlags" to listOf("-O1"), "linkerNoDebugFlags" to listOf("-S"),
                "linkerHostSpecificFlags" to listOf("--host-flag"),
            ),
        ),
    )

    private fun mingw(base: Path, target: KonanTarget = KonanTarget.MINGW_X64) = StubMingw(
        target,
        MapStorage(
            base.toFile(),
            mapOf(
                "targetSysRoot" to "sysroot", "llvmHome" to "llvm", "linker" to "bin/lld-link",
                "targetTriple" to "x86_64-pc-windows-gnu",
            ),
            mapOf(
                "linkerKonanFlags" to listOf("-lkernel32", "-lskip"), "linkerDynamicFlags" to listOf("-shared"),
                "linkerOptimizationFlags" to listOf("-O1"), "linkerNoDebugFlags" to listOf("-s"),
            ),
        ),
    )

    private fun LinkerFlags.link(
        kind: LinkerOutputKind = LinkerOutputKind.EXECUTABLE,
        libraries: List<String> = emptyList(),
        linkerArgs: List<String> = listOf("-lextra"),
        optimize: Boolean = false,
        debug: Boolean = true,
        sanitizer: SanitizerKind? = null,
        needsProfileLibrary: Boolean = false,
    ) = finalLinkCommands(
        objectFiles = listOf("input.o"), executable = "out", libraries = libraries,
        linkerArgs = linkerArgs, optimize = optimize, debug = debug, kind = kind,
        outputDsymBundle = "", mimallocEnabled = false, sanitizer = sanitizer, needsProfileLibrary = needsProfileLibrary,
    )

    private fun profileRuntime(directory: Path, name: String): File =
        directory.resolve("llvm/lib/clang/19/lib/linux/$name").toFile().apply {
            parentFile.mkdirs()
            writeText("")
        }

    // ---- Gcc ----

    @Test
    fun `gcc executable links crt1 and the static crt begin and end objects`(@TempDir directory: Path) {
        val args = GccBasedLinker(gcc(directory)).link().single().args
        assertTrue(args.any { it.endsWith("usr/lib/crt1.o") })
        assertTrue(args.any { it.endsWith("lib/gcc/crtbegin.o") })
        assertTrue(args.any { it.endsWith("lib/gcc/crtend.o") })
        assertFalse(args.any { it.endsWith("crtbeginS.o") })
        assertTrue("--host-flag" in args)
        assertTrue("-lc" in args && "-lgcc" in args && "-lextra" in args)
        assertFalse("-O1" in args)
        assertFalse("-S" in args)
        assertFalse("-lrt" in args)
    }

    @Test
    fun `gcc dynamic library uses pic crt objects and dynamic flags`(@TempDir directory: Path) {
        val args = GccBasedLinker(gcc(directory)).link(kind = LinkerOutputKind.DYNAMIC_LIBRARY).single().args
        assertFalse(args.any { it.endsWith("crt1.o") })
        assertTrue(args.any { it.endsWith("crtbeginS.o") })
        assertTrue(args.any { it.endsWith("crtendS.o") })
        assertTrue("-shared" in args)
    }

    @Test
    fun `gcc optimization and stripping flags follow the build mode`(@TempDir directory: Path) {
        val args = GccBasedLinker(gcc(directory)).link(optimize = true, debug = false).single().args
        assertTrue("-O1" in args)
        assertTrue("-S" in args)
    }

    @Test
    fun `gcc static library is created with llvm-ar and rejects sanitizers`(@TempDir directory: Path) {
        val linker = GccBasedLinker(gcc(directory))
        val command = linker.link(kind = LinkerOutputKind.STATIC_LIBRARY, libraries = listOf("a.a")).single()
        assertTrue(command.argsWithExecutable.first().endsWith("llvm/bin/llvm-ar"))
        assertTrue("qcsDL" in command.argsWithExecutable)
        assertThrows(IllegalArgumentException::class.java) {
            linker.link(kind = LinkerOutputKind.STATIC_LIBRARY, sanitizer = SanitizerKind.ADDRESS)
        }
    }

    @Test
    fun `gcc sanitizers pull in their runtime libraries`(@TempDir directory: Path) {
        val linker = GccBasedLinker(gcc(directory))
        profileRuntime(directory, "libclang_rt.asan.a")
        val asan = linker.link(sanitizer = SanitizerKind.ADDRESS).single().args
        assertTrue("-lrt" in asan)
        assertTrue(asan.any { it.endsWith("libclang_rt.asan.a") })
        assertTrue(asan.any { it.endsWith("libclang_rt.asan_cxx.a") })
        val tsan = linker.link(sanitizer = SanitizerKind.THREAD).single().args
        assertTrue("-lrt" in tsan)
        assertTrue(tsan.any { it.endsWith("libclang_rt.tsan.a") })
        assertTrue(tsan.any { it.endsWith("libclang_rt.tsan_cxx.a") })
        assertThrows(IllegalStateException::class.java) { linker.link(sanitizer = SanitizerKind.HWADDRESS) }
    }

    @Test
    fun `gcc profile runtime is linked between user arguments and konan flags`(@TempDir directory: Path) {
        val linker = GccBasedLinker(gcc(directory))
        val runtime = profileRuntime(directory, "libclang_rt.profile.a")
        val args = linker.link(needsProfileLibrary = true).single().args
        assertEquals(runtime.absolutePath, linker.provideCompilerRtLibrary("profile"))
        assertTrue(args.indexOf("-lextra") < args.indexOf(runtime.absolutePath))
        assertEquals(args.indexOf(runtime.absolutePath) + 1, args.indexOf("-u__llvm_profile_runtime"))
        assertTrue(args.indexOf("-u__llvm_profile_runtime") < args.indexOf("-lc"))
        assertFalse(linker.link().single().args.contains("-u__llvm_profile_runtime"))
    }

    @Test
    fun `gcc prefers the architecture suffixed runtime when it exists`(@TempDir directory: Path) {
        val linker = GccBasedLinker(gcc(directory))
        val suffixed = profileRuntime(directory, "libclang_rt.profile-x86_64.a")
        assertEquals(suffixed.absolutePath, linker.provideCompilerRtLibrary("profile"))
        val plain = File(suffixed.parentFile, "libclang_rt.other.a").absolutePath
        assertEquals(plain, linker.provideCompilerRtLibrary("other"))
    }

    @Test
    fun `gcc profile runtime lookup reports missing toolchain directories`(@TempDir directory: Path) {
        val linker = GccBasedLinker(gcc(directory))
        File(directory.toFile(), "llvm/lib/clang").mkdirs()
        assertNull(linker.provideCompilerRtLibrary("profile"))
        File(directory.toFile(), "llvm/lib/clang/19/lib").mkdirs()
        assertNull(linker.provideCompilerRtLibrary("profile"))
        assertThrows(IllegalArgumentException::class.java) { linker.provideCompilerRtLibrary("profile", isDynamic = true) }
        assertThrows(NullPointerException::class.java) { linker.link(needsProfileLibrary = true) }
    }

    // ---- Mingw ----

    @Test
    fun `mingw rejects sanitizers`(@TempDir directory: Path) {
        assertThrows(IllegalArgumentException::class.java) {
            MingwLinker(mingw(directory)).link(sanitizer = SanitizerKind.ADDRESS)
        }
    }

    @Test
    fun `mingw static library uses llvm-ar`(@TempDir directory: Path) {
        val command = MingwLinker(mingw(directory)).link(kind = LinkerOutputKind.STATIC_LIBRARY).single()
        assertTrue(command.argsWithExecutable.first().endsWith("llvm/bin/llvm-ar"))
        assertTrue("qcsDL" in command.argsWithExecutable)
    }

    @Test
    fun `mingw executable without libraries passes arguments directly`(@TempDir directory: Path) {
        val args = MingwLinker(mingw(directory)).link().single().args
        assertFalse("--rsp-quoting=windows" in args)
        assertTrue("-lextra" in args)
        assertTrue(args.any { it.startsWith("-fuse-ld=") && it.endsWith("bin/lld-link") })
        assertTrue("x86_64-pc-windows-gnu" in args)
        assertFalse("-O1" in args)
        assertTrue("-lkernel32" in args)
    }

    @Test
    fun `mingw libraries are passed through a quoted response file`(@TempDir directory: Path) {
        val libraries = listOf("C:\\libs\\a.lib", "b.a")
        val args = MingwLinker(mingw(directory)).link(libraries = libraries, optimize = true, debug = false).single().args
        assertEquals("--rsp-quoting=windows", args.first())
        val response = args.single { it.startsWith("@") }
        assertEquals(libraries.map { "\"$it\"" }, File(response.removePrefix("@")).readLines())
        assertTrue("-O1" in args)
        assertTrue("-s" in args)
        assertFalse(args.containsAll(libraries))
    }

    @Test
    fun `mingw dynamic library adds shared flags`(@TempDir directory: Path) {
        val args = MingwLinker(mingw(directory)).link(kind = LinkerOutputKind.DYNAMIC_LIBRARY).single().args
        assertTrue("-shared" in args)
    }

    @Test
    fun `mingw profile runtime is resolved from the llvm toolchain`(@TempDir directory: Path) {
        val linker = MingwLinker(mingw(directory))
        File(directory.toFile(), "llvm/lib/clang").mkdirs()
        assertNull(linker.provideCompilerRtLibrary("profile"))
        assertThrows(NullPointerException::class.java) { linker.link(needsProfileLibrary = true) }
        File(directory.toFile(), "llvm/lib/clang/19").mkdirs()
        val expected = File(directory.toFile(), "llvm/lib/clang/19/lib/windows/libclang_rt.profile-x86_64.a").absolutePath
        assertEquals(expected, linker.provideCompilerRtLibrary("profile"))
        val args = linker.link(needsProfileLibrary = true).single().args
        assertTrue(expected in args)
        assertTrue("-u__llvm_profile_runtime" in args)
        assertThrows(IllegalArgumentException::class.java) { linker.provideCompilerRtLibrary("profile", isDynamic = true) }
    }

    @Test
    fun `mingw profile runtime is only available for x64`(@TempDir directory: Path) {
        File(directory.toFile(), "llvm/lib/clang/19").mkdirs()
        val linker = MingwLinker(mingw(directory, KonanTarget.LINUX_X64))
        assertThrows(IllegalStateException::class.java) { linker.provideCompilerRtLibrary("profile") }
    }

    // ---- OHOS profile runtime lookup ----

    @Test
    fun `ohos profile runtime lookup rejects dynamic libraries and unsupported targets`(@TempDir directory: Path) {
        val linker = OhosLinker(StubOhosConfigurables(KonanTarget.OHOS_ARM64, directory.toFile()))
        assertThrows(IllegalArgumentException::class.java) { linker.provideCompilerRtLibrary("profile", isDynamic = true) }
        assertNull(linker.provideCompilerRtLibrary("profile"))
        val other = OhosLinker(StubOhosConfigurables(KonanTarget.LINUX_ARM64, directory.resolve("other").toFile()))
        assertNull(other.provideCompilerRtLibrary("profile"))
    }
}

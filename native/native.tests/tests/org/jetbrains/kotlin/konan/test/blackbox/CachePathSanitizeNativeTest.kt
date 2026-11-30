/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.konan.test.blackbox

import com.intellij.testFramework.TestDataPath
import org.jetbrains.kotlin.codegen.forTestCompile.ForTestCompileRuntime
import org.jetbrains.kotlin.konan.monolithicCacheDirectoryName
import org.jetbrains.kotlin.konan.perFileCacheDirectoryName
import org.jetbrains.kotlin.konan.target.Family
import org.jetbrains.kotlin.konan.test.blackbox.support.TestCompilerArgs
import org.jetbrains.kotlin.konan.test.blackbox.support.group.UsePartialLinkage
import org.jetbrains.kotlin.konan.test.blackbox.support.settings.CacheMode
import org.jetbrains.kotlin.konan.test.blackbox.support.settings.KotlinNativeTargets
import org.jetbrains.kotlin.konan.test.blackbox.support.settings.ThreadStateChecker
import org.jetbrains.kotlin.test.TestMetadata
import org.jetbrains.kotlin.test.services.JUnit5Assertions.assertFalse
import org.jetbrains.kotlin.test.services.JUnit5Assertions.assertTrue
import org.junit.jupiter.api.Assumptions
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.io.File

/**
 * End-to-end coverage for cache path sanitization via real static-cache creation:
 * klib `uniqueName` with Maven `group:artifact` must become a cache directory
 * that does not contain `:` (see [perFileCacheDirectoryName] /
 * [monolithicCacheDirectoryName]). Encoding runs on all hosts; required on Windows
 * where `:` is an illegal path character.
 *
 * Uses [compileToStaticCache] (not a full program link) so the assertion targets
 * [CachedLibraries] directory naming without depending on host linker extras.
 */
@Tag("caches")
@TestMetadata(CachePathSanitizeNativeTest.TEST_SUITE_PATH)
@TestDataPath("\$PROJECT_ROOT")
@UsePartialLinkage(UsePartialLinkage.Mode.ERROR)
class CachePathSanitizeNativeTest : AbstractNativeSimpleTest() {

    @BeforeEach
    fun assumeCachesAreEnabled() {
        Assumptions.assumeFalse(testRunSettings.get<CacheMode>() == CacheMode.WithoutCache)
        Assumptions.assumeFalse(testRunSettings.get<ThreadStateChecker>() == ThreadStateChecker.ENABLED)
        // Same as AbstractNativeIncrementalCompilationTest: skip Windows *target*, allow Win host → OHOS.
        Assumptions.assumeFalse(testRunSettings.get<KotlinNativeTargets>().testTarget.family == Family.MINGW)
    }

    @Test
    @TestMetadata("simple")
    fun `static cache directory encodes colon in module uniqueName`() {
        val rootDir = ForTestCompileRuntime.transformTestDataPath("$TEST_SUITE_PATH/simple")
        val uniqueName = "com.example:kotlinApp"
        val makePerFileCache = testRunSettings.get<CacheMode>().makePerFileCaches
        val expectedCacheDirName = if (makePerFileCache) {
            perFileCacheDirectoryName(uniqueName)
        } else {
            monolithicCacheDirectoryName(uniqueName)
        }

        val lib = compileToLibrary(
            rootDir.resolve("lib"),
            buildDir,
            freeCompilerArgs = TestCompilerArgs(listOf("-module-name", uniqueName)),
            dependencies = emptyList(),
        )

        val cacheDir = buildDir.resolve("lib_cache").also { it.mkdirs() }
        compileToStaticCache(lib, cacheDir)

        assertTrue(cacheDir.resolve(expectedCacheDirName).exists()) {
            "Expected sanitized cache dir `$expectedCacheDirName` under $cacheDir, " +
                "entries=${cacheDir.list()?.toList()}"
        }
        assertFalse(cacheDir.resolve("$uniqueName-per-file-cache").exists()) {
            "Illegal colon cache directory must not be created on disk"
        }
        assertFalse(cacheDir.resolve("$uniqueName-cache").exists()) {
            "Illegal colon monolithic cache directory must not be created on disk"
        }
    }

    companion object {
        // Reuse the tiny auto-build fixture; only -module-name matters for sanitize.
        const val TEST_SUITE_PATH = "native/native.tests/testData/caches/testAutoBuild"
    }
}

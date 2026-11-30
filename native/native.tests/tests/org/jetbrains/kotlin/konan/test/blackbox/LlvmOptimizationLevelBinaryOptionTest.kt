package org.jetbrains.kotlin.konan.test.blackbox

import com.intellij.testFramework.TestDataPath
import org.jetbrains.kotlin.codegen.forTestCompile.ForTestCompileRuntime
import org.jetbrains.kotlin.konan.test.blackbox.support.ClassLevelProperty
import org.jetbrains.kotlin.konan.test.blackbox.support.EnforcedProperty
import org.jetbrains.kotlin.konan.test.blackbox.support.TestCase
import org.jetbrains.kotlin.konan.test.blackbox.support.TestCompilerArgs
import org.jetbrains.kotlin.konan.test.blackbox.support.TestKind
import org.jetbrains.kotlin.konan.test.blackbox.support.compilation.ExecutableCompilation
import org.jetbrains.kotlin.konan.test.blackbox.support.compilation.TestCompilationArtifact
import org.jetbrains.kotlin.konan.test.blackbox.support.compilation.TestCompilationResult
import org.jetbrains.kotlin.konan.test.blackbox.support.compilation.TestCompilationResult.Companion.assertSuccess
import org.jetbrains.kotlin.konan.test.blackbox.support.settings.Binaries
import org.junit.jupiter.api.Test
import kotlin.test.assertContains
import kotlin.test.assertIs

abstract class LlvmOptimizationLevelBinaryOptionTestBase : AbstractNativeSimpleTest() {
    protected val buildDir get() = testRunSettings.get<Binaries>().testBinariesDir
    protected val sourceFile
        get() = ForTestCompileRuntime.transformTestDataPath("native/native.tests/testData/llvmOptimizationLevel/main.kt")

    protected fun compileWithLlvmOptimizationLevel(
        level: String,
        additionalArgs: List<String> = emptyList(),
        artifactName: String = "llvmOptimizationLevel_$level",
    ): TestCompilationResult<out TestCompilationArtifact.Executable> {
        val testCase = generateTestCaseWithSingleFile(
            sourceFile = sourceFile,
            freeCompilerArgs = TestCompilerArgs(
                listOf("-Xbinary=llvmOptimizationLevel=$level") + additionalArgs
            ),
            extras = TestCase.NoTestRunnerExtras("main"),
            testKind = TestKind.STANDALONE_NO_TR,
        )
        return ExecutableCompilation(
            settings = testRunSettings,
            freeCompilerArgs = testCase.freeCompilerArgs,
            sourceModules = testCase.modules,
            extras = testCase.extras,
            dependencies = emptyList(),
            expectedArtifact = TestCompilationArtifact.Executable(buildDir.resolve(artifactName)),
        ).result
    }

    protected fun assertCompilationFailsWith(level: String, expectedMessageSubstring: String) {
        val result = compileWithLlvmOptimizationLevel(level)
        assertIs<TestCompilationResult.Failure>(result, "Compilation is expected to fail for llvmOptimizationLevel=$level")
        // Compiler output normalization lowercases diagnostic text.
        assertContains(result.toOutput(), expectedMessageSubstring, ignoreCase = true)
    }
}

@TestDataPath("\$PROJECT_ROOT")
@EnforcedProperty(ClassLevelProperty.COMPILER_OUTPUT_INTERCEPTOR, "NONE")
@EnforcedProperty(ClassLevelProperty.OPTIMIZATION_MODE, "DEBUG")
class LlvmOptimizationLevelDebugBinaryOptionTest : LlvmOptimizationLevelBinaryOptionTestBase() {
    @Test
    fun testInvalidValueIsRejected() {
        assertCompilationFailsWith(
            level = "Oz",
            expectedMessageSubstring = "Unknown value 'Oz' of binary option 'llvmOptimizationLevel'",
        )
    }

    @Test
    fun testOsIsIncompatibleWithDebug() {
        assertCompilationFailsWith(
            level = "Os",
            expectedMessageSubstring = "llvmOptimizationLevel=Os is not compatible with debug builds",
        )
    }
}

@TestDataPath("\$PROJECT_ROOT")
@EnforcedProperty(ClassLevelProperty.COMPILER_OUTPUT_INTERCEPTOR, "NONE")
@EnforcedProperty(ClassLevelProperty.OPTIMIZATION_MODE, "OPT")
class LlvmOptimizationLevelOptBinaryOptionTest : LlvmOptimizationLevelBinaryOptionTestBase() {
    @Test
    fun testInvalidValueIsRejected() {
        assertCompilationFailsWith(
            level = "Oz",
            expectedMessageSubstring = "Unknown value 'Oz' of binary option 'llvmOptimizationLevel'",
        )
    }

    @Test
    fun testOsIsAccepted() {
        // Runtime MemoryBuffer gzip needs zlib; keep acceptance focused on the binary option path.
        compileWithLlvmOptimizationLevel("Os", additionalArgs = listOf("-linker-option", "-lz")).assertSuccess()
    }

    @Test
    fun testOsIsAcceptedCaseInsensitive() {
        compileWithLlvmOptimizationLevel("os", additionalArgs = listOf("-linker-option", "-lz")).assertSuccess()
    }

    @Test
    fun testOsWithSmallBinaryWarnsAndSucceeds() {
        val result = compileWithLlvmOptimizationLevel(
            level = "Os",
            additionalArgs = listOf("-Xbinary=smallBinary=true", "-linker-option", "-lz"),
            artifactName = "llvmOptimizationLevel_Os_with_smallBinary",
        ).assertSuccess()
        val output = result.toOutput()
        // Compiler output normalization lowercases diagnostic text.
        assertContains(
            output,
            "Conflicting binary options: llvmOptimizationLevel=Os and smallBinary",
            ignoreCase = true,
        )
        assertContains(
            output,
            "LLVM optimization level will use Os rather than Oz; other smallBinary capabilities remain unaffected",
            ignoreCase = true,
        )
    }
}

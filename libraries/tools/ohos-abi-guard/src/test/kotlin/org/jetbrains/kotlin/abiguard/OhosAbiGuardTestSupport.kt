/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.abiguard

import java.io.File
import kotlin.metadata.KmAnnotation
import kotlin.metadata.KmAnnotationArgument
import kotlin.metadata.KmClass
import kotlin.metadata.KmClassifier
import kotlin.metadata.KmProperty
import kotlin.metadata.KmType
import kotlin.metadata.Visibility
import kotlin.metadata.visibility
import kotlin.metadata.internal.common.KmModuleFragment
import kotlinx.metadata.klib.KlibMetadataVersion
import kotlinx.metadata.klib.KlibModuleMetadata
import kotlinx.metadata.klib.fqName
import org.jetbrains.kotlin.abi.tools.AbiFilters
import org.jetbrains.kotlin.abi.tools.AbiTools
import org.jetbrains.kotlin.abi.tools.KlibDump
import org.jetbrains.kotlin.abi.tools.KlibTarget
import org.jetbrains.kotlin.library.KlibFormat
import org.jetbrains.kotlin.library.KotlinAbiVersion
import org.jetbrains.kotlin.library.KotlinLibraryVersioning
import org.jetbrains.kotlin.library.SerializedMetadata
import org.jetbrains.kotlin.library.impl.BuiltInsPlatform
import org.jetbrains.kotlin.library.writer.KlibWriter
import org.jetbrains.kotlin.library.writer.includeMetadata
import org.jetbrains.kotlin.metadata.deserialization.MetadataVersion
import org.junit.Rule
import org.junit.rules.TemporaryFolder

abstract class OhosAbiGuardTestSupport {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    internal fun config(mode: PlatformLibsMode = PlatformLibsMode.ALL): OhosAbiGuardConfig = OhosAbiGuardConfig(
        klibRoot = temporaryFolder.root.resolve("klib"),
        baselineDir = temporaryFolder.root.resolve("baseline"),
        currentDir = temporaryFolder.root.resolve("current"),
        reportDir = temporaryFolder.root.resolve("report"),
        targets = OhosAbiGuardConfig.DEFAULT_TARGETS,
        platformLibsMode = mode,
        skipIfNoBaseline = false,
        failOnStdlibFork = true,
        failOnPlatformFork = true,
    )

    internal fun renderLayout(module: KlibModuleMetadata, format: KlibFormat = KlibFormat.Directory): String {
        val file = temporaryFolder.newFolder().resolve("test.klib")
        writeLayoutKlib(file, module, format)
        return AbiTools.getInstance().extractKlibAbi(file).print(StringBuilder()).toString()
    }

    internal fun writeFile(root: File, path: String, content: String): File = root.resolve(path).apply {
        parentFile.mkdirs()
        writeText(content)
    }
}

internal fun layoutAnnotation(name: String, vararg arguments: Pair<String, KmAnnotationArgument>): KmAnnotation =
    KmAnnotation("kotlinx/cinterop/internal/$name", linkedMapOf(*arguments))

internal fun layoutClass(name: String = "platform/test/Struct", size: Long = 16): KmClass = KmClass().apply {
    this.name = name
    visibility = Visibility.PUBLIC
    annotations += layoutAnnotation(
        "CStruct.VarType",
        "size" to KmAnnotationArgument.LongValue(size),
        "align" to KmAnnotationArgument.IntValue(8),
    )
    properties += KmProperty("field").apply {
        visibility = Visibility.PUBLIC
        getter.visibility = Visibility.PUBLIC
        returnType = KmType().apply { classifier = KmClassifier.Class("kotlin/Int") }
        getter.annotations += layoutAnnotation("CStruct.MemberAt", "offset" to KmAnnotationArgument.LongValue(8))
    }
}

internal fun layoutModule(vararg classes: KmClass): KlibModuleMetadata {
    for (clazz in classes) {
        if ('.' !in clazz.name.substringAfterLast('/')) continue
        val parentName = clazz.name.substringBeforeLast('.')
        val parent = classes.firstOrNull { it.name == parentName } ?: continue
        val nestedName = clazz.name.substringAfterLast('.')
        if (nestedName !in parent.nestedClasses) parent.nestedClasses += nestedName
    }
    return KlibModuleMetadata(
        name = "test",
        fragments = listOf(KmModuleFragment().apply {
            fqName = "platform.test"
            this.classes += classes
        }),
        metadataVersion = KlibMetadataVersion.LATEST_STABLE_SUPPORTED,
    )
}

internal fun writeLayoutKlib(file: File, module: KlibModuleMetadata, format: KlibFormat = KlibFormat.Directory) {
    val metadata = module.write()
    KlibWriter {
        format(format)
        manifest {
            moduleName("test")
            versions(KotlinLibraryVersioning(null, KotlinAbiVersion.CURRENT, MetadataVersion(*metadata.metadataVersion.toArray())))
            platformAndTargets(BuiltInsPlatform.NATIVE, "ohos_arm64")
            customProperties {
                setProperty("interop", "true")
                setProperty("ir_provider", "kotlin.native.cinterop")
                setProperty("package", "platform.test")
            }
        }
        includeMetadata(SerializedMetadata(metadata.header, metadata.fragments, metadata.fragmentNames, metadata.metadataVersion.toArray()))
    }.writeTo(file.toPath())
}

internal fun testDump(
    targets: List<OhosTargetSpec>,
    declaration: String = "final fun platform.test/test() // platform.test/test|test(){}[0]",
): String =
    """
    // Klib ABI Dump
    // Targets: [${targets.joinToString { it.dumpDirName }}]
    // Rendering settings:
    // - Signature version: 2
    // - Show manifest properties: true
    // - Show declarations: true

    // Library unique name: <test>
    """.trimIndent() + "\n" + declaration + "\n"

/** Isolate stdlib IR extraction; platform ABI and layout use real serialized KLIBs. */
internal class RecordingAbiTools(private val config: OhosAbiGuardConfig) : AbiTools by AbiTools.getInstance() {
    val extracted = mutableListOf<File>()

    override fun extractKlibAbi(klib: File, target: KlibTarget?, filters: AbiFilters): KlibDump {
        extracted += klib
        val targets = if (target == null) config.targets else config.targets.filter { it.klibTarget == target }
        return if (target == null) AbiTools.getInstance().loadKlibDump(testDump(targets))
        else AbiTools.getInstance().extractKlibAbi(klib, target, filters)
    }
}

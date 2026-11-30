/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.abiguard

import kotlin.metadata.KmAnnotation
import kotlin.metadata.KmAnnotationArgument
import kotlin.metadata.Visibility
import kotlin.metadata.visibility
import kotlin.metadata.isVar
import kotlin.metadata.KmPropertyAccessorAttributes
import kotlinx.metadata.klib.KlibMetadataVersion
import kotlinx.metadata.klib.KlibModuleMetadata
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.jetbrains.kotlin.abi.tools.AbiTools
import org.jetbrains.kotlin.library.KlibFormat
import org.junit.Test

class InteropNativeLayoutTest : OhosAbiGuardTestSupport() {
    @Test
    fun structureSizeAndAlignmentChangesAreDetected() {
        val original = layoutClass()
        val baseline = renderLayout(layoutModule(original))
        for (argument in listOf("size" to KmAnnotationArgument.LongValue(24), "align" to KmAnnotationArgument.IntValue(4))) {
            val changed = layoutClass().apply {
                annotations[0] = KmAnnotation(annotations[0].className, annotations[0].arguments + argument)
            }
            assertNotEquals(baseline, renderLayout(layoutModule(changed)), argument.first)
        }
    }

    @Test
    fun fieldArrayAndBitFieldOffsetsAndWidthsAreDetected() {
        for (name in listOf("CStruct.MemberAt", "CStruct.ArrayMemberAt", "CStruct.BitField")) {
            fun dump(offset: Long, size: Int): String {
                val clazz = layoutClass()
                clazz.properties.single().getter.annotations.apply {
                    clear()
                    val arguments = listOf("offset" to KmAnnotationArgument.LongValue(offset))
                    if (name == "CStruct.BitField") {
                        add(layoutAnnotation(name, *arguments.toTypedArray(), "size" to KmAnnotationArgument.IntValue(size)))
                    } else {
                        add(layoutAnnotation(name, *arguments.toTypedArray()))
                    }
                }
                return renderLayout(layoutModule(clazz))
            }
            assertNotEquals(dump(8, 4), dump(0, 4), name)
            if (name == "CStruct.BitField") assertNotEquals(dump(8, 4), dump(8, 8))
        }
    }

    @Test
    fun enumStorageSizeChangesAreDetected() {
        fun dump(size: Int) = renderLayout(layoutModule(layoutClass().apply {
            annotations += layoutAnnotation("CEnumVarTypeSize", "size" to KmAnnotationArgument.IntValue(size))
        }))
        assertNotEquals(dump(4), dump(8))
    }

    @Test
    fun propertyAndSetterLayoutAnnotationsAreIncluded() {
        for (onSetter in listOf(false, true)) {
            val clazz = layoutClass()
            val property = clazz.properties.single()
            property.isVar = true
            property.setter = KmPropertyAccessorAttributes().apply { visibility = Visibility.PUBLIC }
            val baseline = renderLayout(layoutModule(clazz))
            val annotations = if (onSetter) property.setter!!.annotations else property.annotations
            annotations += layoutAnnotation("CStruct.MemberAt", "offset" to KmAnnotationArgument.LongValue(4))
            assertNotEquals(baseline, renderLayout(layoutModule(clazz)))
        }
    }

    @Test
    fun nestedClassesAreIncluded() {
        val outer = layoutClass()
        val nested = layoutClass("platform/test/Struct.Companion")
        assertNotEquals(
            renderLayout(layoutModule(outer)),
            renderLayout(layoutModule(outer, nested)),
        )
    }

    @Test
    fun declarationAnnotationAndArgumentOrderDoNotAffectDump() {
        val first = layoutClass()
        first.annotations += layoutAnnotation("CEnumVarTypeSize", "size" to KmAnnotationArgument.IntValue(4))
        val second = layoutClass("platform/test/Other")
        val baseline = renderLayout(layoutModule(first, second))
        first.annotations.replaceAll { annotation ->
            KmAnnotation(annotation.className, annotation.arguments.entries.reversed().associate { it.toPair() })
        }
        first.annotations.reverse()
        assertEquals(baseline, renderLayout(layoutModule(second, first)))
    }

    @Test
    fun ownerNamesPreventEqualLayoutsFromMaskingFieldChanges() {
        val clazz = layoutClass()
        val baseline = renderLayout(layoutModule(clazz))
        clazz.properties.single().name = "renamed"
        assertNotEquals(baseline, renderLayout(layoutModule(clazz)))
        clazz.properties.single().name = "field"
        clazz.name = "platform/test/Renamed"
        assertNotEquals(baseline, renderLayout(layoutModule(clazz)))
    }

    @Test
    fun unrelatedAnnotationsAreIgnored() {
        val clazz = layoutClass()
        val baseline = renderLayout(layoutModule(clazz))
        clazz.annotations += KmAnnotation("kotlin/Deprecated", mapOf("message" to KmAnnotationArgument.StringValue("changed")))
        assertEquals(baseline, renderLayout(layoutModule(clazz)))
    }

    @Test
    fun duplicateMetadataAnnotationsDoNotChangeDump() {
        val clazz = layoutClass()
        val baseline = renderLayout(layoutModule(clazz))
        clazz.annotations += clazz.annotations.toList()
        val getter = clazz.properties.single().getter
        getter.annotations += getter.annotations.toList()
        assertEquals(baseline, renderLayout(layoutModule(clazz)))
    }

    @Test
    fun ordinaryDeclarationsDoNotGainLayoutAttributes() {
        val clazz = layoutClass().apply {
            annotations.clear()
            properties.single().getter.annotations.clear()
        }
        assertFalse(renderLayout(layoutModule(clazz)).contains("native-layout:"))
    }

    @Test
    fun unsupportedLayoutArgumentsFailExplicitly() {
        val clazz = layoutClass().apply {
            annotations += layoutAnnotation("CStruct.VarType", "size" to KmAnnotationArgument.StringValue("unknown"))
        }
        assertFailsWith<IllegalStateException> { renderLayout(layoutModule(clazz)) }
    }

    @Test
    fun serializedPackedAndUnpackedMetadataProduceTheSameDump() {
        val clazz = layoutClass().apply {
            annotations += layoutAnnotation("CEnumVarTypeSize", "size" to KmAnnotationArgument.IntValue(4))
            properties.single().apply {
                annotations += layoutAnnotation("CStruct.ArrayMemberAt", "offset" to KmAnnotationArgument.LongValue(8))
                isVar = true
                setter = KmPropertyAccessorAttributes().apply {
                    visibility = Visibility.PUBLIC
                    annotations += layoutAnnotation(
                        "CStruct.BitField",
                        "offset" to KmAnnotationArgument.LongValue(8),
                        "size" to KmAnnotationArgument.IntValue(4),
                    )
                }
            }
        }
        val module = layoutModule(clazz, layoutClass("platform/test/Struct.Companion"))
        val expected = renderLayout(module)
        for (format in listOf(KlibFormat.Directory, KlibFormat.ZipArchive)) {
            for (version in listOf(KlibMetadataVersion(2, 4, 0), KlibMetadataVersion(2, 5, 0))) {
                val file = temporaryFolder.root.resolve("layout-$version-${if (format == KlibFormat.Directory) "dir" else "zip.klib"}")
                writeLayoutKlib(file, KlibModuleMetadata(module.name, module.fragments, version), format)
                assertEquals(expected, AbiTools.getInstance().extractKlibAbi(file).print(StringBuilder()).toString(), "$version $format")
            }
        }
    }

    @Test
    fun unreadableKlibFailsInsteadOfReturningEmptyDump() {
        val error = assertFailsWith<java.io.FileNotFoundException> { AbiTools.getInstance().extractKlibAbi(temporaryFolder.root.resolve("missing")) }
        assertTrue(error.message.orEmpty().isNotBlank())
    }
}

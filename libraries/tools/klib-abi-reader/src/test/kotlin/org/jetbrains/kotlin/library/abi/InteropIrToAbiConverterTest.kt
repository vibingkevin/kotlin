/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.library.abi

import org.jetbrains.kotlin.descriptors.DescriptorVisibilities
import org.jetbrains.kotlin.descriptors.Modality
import org.jetbrains.kotlin.ir.builders.declarations.buildClass
import org.jetbrains.kotlin.ir.builders.declarations.buildFun
import org.jetbrains.kotlin.ir.declarations.impl.IrExternalPackageFragmentImpl
import org.jetbrains.kotlin.ir.declarations.impl.IrFactoryImpl
import org.jetbrains.kotlin.ir.symbols.impl.IrExternalPackageFragmentSymbolImpl
import org.jetbrains.kotlin.ir.types.SimpleTypeNullability
import org.jetbrains.kotlin.ir.types.impl.IrSimpleTypeImpl
import org.jetbrains.kotlin.library.abi.impl.InteropIrToAbiConverter
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.Name
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

@OptIn(ExperimentalLibraryAbiReader::class)
class InteropIrToAbiConverterTest {
    @Test
    fun fakeOverrideFilteringIsLocalToEachConverter() {
        val clazz = IrFactoryImpl.buildClass {
            name = Name.identifier("Sample")
            visibility = DescriptorVisibilities.PUBLIC
            modality = Modality.OPEN
        }.apply {
            parent = IrExternalPackageFragmentImpl(IrExternalPackageFragmentSymbolImpl(), FqName("sample"))
        }
        clazz.declarations += IrFactoryImpl.buildFun {
            name = Name.identifier("inherited")
            visibility = DescriptorVisibilities.PUBLIC
            modality = Modality.OPEN
            isFakeOverride = true
            returnType = IrSimpleTypeImpl(clazz.symbol, SimpleTypeNullability.NOT_SPECIFIED, emptyList(), emptyList())
        }.apply { parent = clazz }

        fun converter(excludeFakeOverrides: Boolean) = InteropIrToAbiConverter(
            packageName = AbiCompoundName("sample"),
            supportedSignatureVersions = emptySet(),
            compositeFilter = null,
            excludeFakeOverrides = excludeFakeOverrides,
        )

        val keep = converter(excludeFakeOverrides = false)
        val exclude = converter(excludeFakeOverrides = true)
        assertEquals(1, (keep.convertTopLevel(clazz) as AbiClass).declarations.size)
        assertEquals(0, (exclude.convertTopLevel(clazz) as AbiClass).declarations.size)
        assertEquals(1, (keep.convertTopLevel(clazz) as AbiClass).declarations.size)
    }
}

/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.library.abi.impl

import kotlinx.metadata.klib.KlibMetadataVersion
import kotlinx.metadata.klib.KlibModuleMetadata
import org.jetbrains.kotlin.backend.common.serialization.encodings.BinarySymbolData
import org.jetbrains.kotlin.backend.konan.serialization.CInteropKlibMetadata2IRTransformer
import org.jetbrains.kotlin.builtins.DefaultBuiltIns
import org.jetbrains.kotlin.descriptors.impl.ModuleDescriptorImpl
import org.jetbrains.kotlin.descriptors.impl.EmptyPackageFragmentDescriptor
import org.jetbrains.kotlin.storage.LockBasedStorageManager
import org.jetbrains.kotlin.ir.IrProvider
import org.jetbrains.kotlin.ir.declarations.IrPackageFragment
import org.jetbrains.kotlin.ir.declarations.impl.IrExternalPackageFragmentImpl
import org.jetbrains.kotlin.ir.declarations.impl.IrFactoryImpl
import org.jetbrains.kotlin.ir.symbols.IrSymbol
import org.jetbrains.kotlin.ir.symbols.impl.IrExternalPackageFragmentSymbolImpl
import org.jetbrains.kotlin.ir.util.SymbolTable
import org.jetbrains.kotlin.library.KLIB_PROPERTY_PACKAGE
import org.jetbrains.kotlin.library.KotlinLibrary
import org.jetbrains.kotlin.library.abi.*
import org.jetbrains.kotlin.library.components.metadata
import org.jetbrains.kotlin.library.impl.BuiltInsPlatform
import org.jetbrains.kotlin.library.metadataVersion
import org.jetbrains.kotlin.library.uniqueName
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.Name
import kotlin.metadata.KmClass

@ExperimentalLibraryAbiReader
internal class InteropLibraryAbiDeserializer(
    private val klib: KotlinLibrary,
    private val platform: BuiltInsPlatform?,
    private val supportedSignatureVersions: Set<AbiSignatureVersion>,
    private val compositeFilter: AbiReadingFilter.Composite?,
) {
    private val packageFqName: FqName =
        klib.manifestProperties.getProperty(KLIB_PROPERTY_PACKAGE)?.let(::FqName)
            ?: error("Interop klib ${klib.path} does not contain manifest property: $KLIB_PROPERTY_PACKAGE")

    private val packageName = AbiCompoundName(packageFqName.asString())

    private val metadataReader = InteropKlibMetadataReader(klib)

    fun deserialize(): AbiTopLevelDeclarations {
        val converter = InteropIrToAbiConverter(
            packageName = packageName,
            supportedSignatureVersions = supportedSignatureVersions,
            compositeFilter = compositeFilter,
            excludeFakeOverrides = platform != BuiltInsPlatform.NATIVE,
        )

        val symbolTable = SymbolTable(signaturer = null, irFactory = IrFactoryImpl)
        val moduleDescriptor = ModuleDescriptorImpl(
            Name.special("<cinterop-abi:${klib.uniqueName}>"),
            LockBasedStorageManager("cinterop-abi"),
            DefaultBuiltIns.Instance,
        )
        val packageDescriptor = EmptyPackageFragmentDescriptor(moduleDescriptor, packageFqName)
        val externalPackageFragment: IrPackageFragment = IrExternalPackageFragmentImpl(
            IrExternalPackageFragmentSymbolImpl(packageDescriptor),
            packageFqName,
        )

        val emptyIrProvider = object : IrProvider {
            override fun getDeclaration(symbol: IrSymbol): org.jetbrains.kotlin.ir.declarations.IrDeclaration? = null
        }

        val transformer = CInteropKlibMetadata2IRTransformer(
            symbolTable = symbolTable,
            symbols = CInteropKlibMetadata2IRTransformer.ExternalSymbols(symbolTable),
            declarationTracker = object : CInteropKlibMetadata2IRTransformer.DeclarationTracker() {},
            getNestedKmClass = { classId -> metadataReader.findClass(classId) },
            getOrCreateContainingPackageFragment = { externalPackageFragment },
            getReferencedDeclarationSymbol = { signature, kind -> symbolTable.referenceBySignature(signature, kind) },
            irProviderForLazyAnnotations = emptyIrProvider,
        )

        val topLevels = ArrayList<AbiDeclaration>()
        for (fragment in metadataReader.loadModule().fragments) {
            for (kmClass in fragment.classes) {
                if (!kmClass.isTopLevelInPackage()) continue
                val irClass = transformer.transformTopLevelClass(kmClass)
                converter.convertTopLevel(irClass)?.let { topLevels += it }
            }

            val pkg = fragment.pkg ?: continue
            for (kmFunction in pkg.functions) {
                val irFunction = transformer.transformTopLevelFunction(kmFunction)
                converter.convertTopLevel(irFunction)?.let { topLevels += it }
            }
            for (kmProperty in pkg.properties) {
                val irProperty = transformer.transformTopLevelProperty(kmProperty)
                converter.convertTopLevel(irProperty)?.let { topLevels += it }
            }
        }

        topLevels.sortWith(compareBy<AbiDeclaration> { it.qualifiedName.packageName.value }.thenBy { it.qualifiedName.relativeName.value })
        return AbiTopLevelDeclarationsImpl(topLevels)
    }

    private fun KmClass.isTopLevelInPackage(): Boolean =
        ClassId.fromString(name).relativeClassName.pathSegments().size == 1

    private class InteropKlibMetadataReader(private val klib: KotlinLibrary) {
        private val classesById = mutableMapOf<ClassId, KmClass>()

        fun loadModule(): KlibModuleMetadata {
            val metadataComponent = klib.metadata
            val provider = object : KlibModuleMetadata.MetadataLibraryProvider {
                override val moduleHeaderData get() = metadataComponent.moduleHeaderData
                override val metadataVersion = KlibMetadataVersion(
                    klib.metadataVersion?.toArray() ?: error("No metadata version in ${klib.path}"),
                )

                override fun packageMetadata(fqName: String, partName: String) =
                    metadataComponent.getPackageFragment(fqName, partName)

                override fun packageMetadataParts(fqName: String) = metadataComponent.getPackageFragmentNames(fqName)
            }
            val module = KlibModuleMetadata.readStrict(provider)
            for (fragment in module.fragments) {
                for (clazz in fragment.classes) {
                    classesById[ClassId.fromString(clazz.name)] = clazz
                }
            }
            return module
        }

        fun findClass(classId: ClassId): KmClass? = classesById[classId]
    }

}

private fun SymbolTable.referenceBySignature(signature: org.jetbrains.kotlin.ir.util.IdSignature, kind: BinarySymbolData.SymbolKind): IrSymbol =
    when (kind) {
        BinarySymbolData.SymbolKind.CLASS_SYMBOL -> referenceClass(signature)
        BinarySymbolData.SymbolKind.FUNCTION_SYMBOL -> referenceSimpleFunction(signature)
        BinarySymbolData.SymbolKind.PROPERTY_SYMBOL -> referenceProperty(signature)
        BinarySymbolData.SymbolKind.CONSTRUCTOR_SYMBOL -> referenceConstructor(signature)
        BinarySymbolData.SymbolKind.ENUM_ENTRY_SYMBOL -> referenceEnumEntry(signature)
        else -> referenceClass(signature)
    }

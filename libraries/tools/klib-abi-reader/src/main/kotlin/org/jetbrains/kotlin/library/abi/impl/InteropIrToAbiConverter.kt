/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.library.abi.impl

import org.jetbrains.kotlin.descriptors.ClassKind
import org.jetbrains.kotlin.descriptors.DescriptorVisibility
import org.jetbrains.kotlin.descriptors.DescriptorVisibilities
import org.jetbrains.kotlin.descriptors.Modality
import org.jetbrains.kotlin.ir.declarations.*
import org.jetbrains.kotlin.ir.expressions.IrConst
import org.jetbrains.kotlin.ir.symbols.IrClassSymbol
import org.jetbrains.kotlin.ir.symbols.IrTypeParameterSymbol
import org.jetbrains.kotlin.ir.types.*
import org.jetbrains.kotlin.ir.util.IdSignature
import org.jetbrains.kotlin.ir.util.IdSignatureRenderer
import org.jetbrains.kotlin.ir.util.isFakeOverride
import org.jetbrains.kotlin.ir.util.render
import org.jetbrains.kotlin.library.abi.*
import org.jetbrains.kotlin.library.abi.AbiClassifierReference.ClassReference
import org.jetbrains.kotlin.library.abi.AbiTypeNullability.*
import org.jetbrains.kotlin.name.SpecialNames
import org.jetbrains.kotlin.types.Variance

@ExperimentalLibraryAbiReader
internal class InteropIrToAbiConverter(
    private val packageName: AbiCompoundName,
    private val supportedSignatureVersions: Set<AbiSignatureVersion>,
    private val compositeFilter: AbiReadingFilter.Composite?,
    private val excludeFakeOverrides: Boolean,
) {
    private val needV1Signatures = AbiSignatureVersions.Supported.V1 in supportedSignatureVersions
    private val needV2Signatures = AbiSignatureVersions.Supported.V2 in supportedSignatureVersions

    private val annotationInterner = object {
        private val uniqueAnnotations = hashMapOf<AbiAnnotation, AbiAnnotation>()
        fun intern(annotation: AbiAnnotation): AbiAnnotation = uniqueAnnotations.getOrPut(annotation) { annotation }
    }

    fun convertTopLevel(declaration: IrDeclaration): AbiDeclaration? =
        when (declaration) {
            is IrClass -> convertClass(declaration, containingClassModality = null, parentTypeParameterResolver = null)
            is IrSimpleFunction -> convertSimpleFunction(declaration, containingClass = null, parentTypeParameterResolver = null)
            is IrProperty -> convertProperty(declaration, containingClass = null, parentTypeParameterResolver = null)
            else -> null
        }

    private fun <T : AbiDeclaration> T?.discardIfExcluded(): T? =
        if (this != null && compositeFilter?.isDeclarationExcluded(this) == true) null else this

    private fun convertClass(
        irClass: IrClass,
        containingClassModality: AbiModality?,
        parentTypeParameterResolver: TypeParameterResolver?,
    ): AbiClass? {
        val annotations = convertAnnotations(irClass)
        if (!isPubliclyVisible(irClass.visibility, annotations, containingClassModality)) return null

        val qualifiedName = irClass.toAbiQualifiedName()
        val modality = irClass.modality.toAbiModality(containingClassModality)
        val thisClassEntity = ContainingClass(modality, excludeFakeOverrides)

        val thisClassTypeParameterResolver = TypeParameterResolver(
            declarationName = qualifiedName,
            parent = if (irClass.isInner) parentTypeParameterResolver else null,
            levelAdjustment = if (!irClass.isInner && parentTypeParameterResolver != null) parentTypeParameterResolver.level + 1 else 0,
        )

        val memberDeclarations = irClass.declarations.mapNotNull { member ->
            when (member) {
                is IrClass -> convertClass(member, modality, thisClassTypeParameterResolver)
                is IrConstructor -> convertFunction(member, isConstructor = true, containingClass = thisClassEntity, parentTypeParameterResolver = thisClassTypeParameterResolver)
                is IrSimpleFunction -> convertSimpleFunction(member, containingClass = thisClassEntity, parentTypeParameterResolver = thisClassTypeParameterResolver)
                is IrProperty -> convertProperty(member, containingClass = thisClassEntity, parentTypeParameterResolver = thisClassTypeParameterResolver)
                is IrEnumEntry -> convertEnumEntry(member, qualifiedName)
                else -> null
            }
        }

        return AbiClassImpl(
            qualifiedName = qualifiedName,
            signatures = irClass.symbol.signature.toAbiSignatures(),
            annotations = annotations,
            modality = modality,
            kind = irClass.kind.toAbiClassKindFromDescriptor(),
            isInner = irClass.isInner,
            isValue = irClass.isValue,
            isFunction = irClass.isFun,
            superTypes = irClass.superTypes.mapNotNull { convertType(it, thisClassTypeParameterResolver) }
                .filter { !isKotlinAny(it) },
            declarations = memberDeclarations,
            typeParameters = irClass.typeParameters.mapIndexed { index, tp ->
                convertTypeParameter(tp, index, thisClassTypeParameterResolver)
            },
        ).discardIfExcluded()
    }

    private fun convertEnumEntry(irEnumEntry: IrEnumEntry, containingClassName: AbiQualifiedName): AbiEnumEntry? {
        val simpleName = irEnumEntry.name.asString()
        val qualifiedName = AbiQualifiedName(
            containingClassName.packageName,
            AbiCompoundName("${containingClassName.relativeName}${AbiCompoundName.SEPARATOR}$simpleName"),
        )
        return AbiEnumEntryImpl(
            qualifiedName = qualifiedName,
            signatures = irEnumEntry.symbol.signature.toAbiSignatures(),
            annotations = convertAnnotations(irEnumEntry),
        ).discardIfExcluded()
    }

    private fun convertProperty(
        irProperty: IrProperty,
        containingClass: ContainingClass?,
        parentTypeParameterResolver: TypeParameterResolver?,
    ): AbiProperty? {
        val annotations = convertAnnotations(irProperty)
        if (!isPubliclyVisible(irProperty.visibility, annotations, containingClass?.modality)) return null
        if (irProperty.isFakeOverride && containingClass?.excludeFakeOverrides == true) return null

        val qualifiedName = irProperty.toAbiQualifiedName()
        val propertyEntity = ContainingProperty(qualifiedName, containingClass)

        return AbiPropertyImpl(
            qualifiedName = qualifiedName,
            signatures = irProperty.symbol.signature.toAbiSignatures(),
            annotations = annotations,
            modality = irProperty.modality.toAbiModality(containingClass?.modality),
            kind = when {
                irProperty.isConst -> AbiPropertyKind.CONST_VAL
                irProperty.isVar -> AbiPropertyKind.VAR
                else -> AbiPropertyKind.VAL
            },
            getter = irProperty.getter?.let {
                convertSimpleFunction(it, containingClass = containingClass, parentTypeParameterResolver = parentTypeParameterResolver, containingProperty = propertyEntity)
            },
            setter = irProperty.setter?.let {
                convertSimpleFunction(it, containingClass = containingClass, parentTypeParameterResolver = parentTypeParameterResolver, containingProperty = propertyEntity)
            },
            backingField = irProperty.backingField?.let { AbiFieldImpl(convertAnnotations(it)) },
        ).discardIfExcluded()
    }

    private fun convertSimpleFunction(
        irFunction: IrSimpleFunction,
        containingClass: ContainingClass?,
        parentTypeParameterResolver: TypeParameterResolver?,
        containingProperty: ContainingProperty? = null,
    ): AbiFunction? = convertFunction(
        irFunction = irFunction,
        isConstructor = false,
        containingClass = containingClass,
        parentTypeParameterResolver = parentTypeParameterResolver,
        containingProperty = containingProperty,
    )

    private fun convertFunction(
        irFunction: IrFunction,
        isConstructor: Boolean,
        containingClass: ContainingClass?,
        parentTypeParameterResolver: TypeParameterResolver?,
        containingProperty: ContainingProperty? = null,
    ): AbiFunction? {
        val annotations = convertAnnotations(irFunction)
        if (isConstructor && containingClass?.modality == AbiModality.SEALED) return null
        if (!isPubliclyVisible(irFunction.visibility, annotations, containingClass?.modality)) return null
        if (irFunction.isFakeOverride && containingClass?.excludeFakeOverrides == true) return null

        val qualifiedName = irFunction.toAbiQualifiedName()
        val typeParameterResolver = when {
            isConstructor -> parentTypeParameterResolver ?: error("Constructor without class type parameters")
            containingProperty != null -> TypeParameterResolver(containingProperty.propertyName, parentTypeParameterResolver, levelAdjustment = 1)
            else -> TypeParameterResolver(qualifiedName, parentTypeParameterResolver)
        }

        val valueParameters = buildList {
            irFunction.parameters.forEach { param ->
                val kind = when (param.kind) {
                    IrParameterKind.ExtensionReceiver -> AbiValueParameterKind.EXTENSION_RECEIVER
                    IrParameterKind.Context -> AbiValueParameterKind.CONTEXT
                    IrParameterKind.Regular, IrParameterKind.DispatchReceiver -> AbiValueParameterKind.REGULAR
                }
                if (param.kind == IrParameterKind.DispatchReceiver) return@forEach
                add(
                    AbiValueParameterImpl(
                        kind = kind,
                        type = convertType(param.type, typeParameterResolver) ?: ErrorTypeImpl,
                        isVararg = param.varargElementType != null,
                        hasDefaultArg = param.defaultValue != null,
                        isNoinline = param.isNoinline,
                        isCrossinline = param.isCrossinline,
                    )
                )
            }
        }

        return if (isConstructor) {
            AbiConstructorImpl(
                qualifiedName = qualifiedName,
                signatures = irFunction.symbol.signature.toAbiSignatures(),
                annotations = annotations,
                isInline = irFunction.isInline,
                valueParameters = valueParameters,
            )
        } else {
            val simpleFunction = irFunction as IrSimpleFunction
            val returnType = simpleFunction.returnType.let { convertType(it, typeParameterResolver) }
                ?.takeUnless { isKotlinUnit(it) }
            AbiFunctionImpl(
                qualifiedName = qualifiedName,
                signatures = irFunction.symbol.signature.toAbiSignatures(),
                annotations = annotations,
                modality = simpleFunction.modality.toAbiModality(containingClass?.modality),
                isInline = irFunction.isInline,
                isSuspend = simpleFunction.isSuspend,
                typeParameters = irFunction.typeParameters.mapIndexed { index, tp ->
                    convertTypeParameter(tp, index, typeParameterResolver)
                },
                valueParameters = valueParameters,
                returnType = returnType,
                companionExtensionsClass = null,
            )
        }.discardIfExcluded()
    }

    private fun convertTypeParameter(
        irTypeParameter: IrTypeParameter,
        index: Int,
        typeParameterResolver: TypeParameterResolver,
    ): AbiTypeParameter {
        return AbiTypeParameterImpl(
            tag = typeParameterResolver.computeTypeParameterTag(index),
            variance = irTypeParameter.variance.toAbiVariance(),
            isReified = irTypeParameter.isReified,
            upperBounds = irTypeParameter.superTypes.mapNotNull { convertType(it, typeParameterResolver) }
                .filter { !isKotlinAny(it, MARKED_NULLABLE) },
        )
    }

    private fun convertType(irType: IrType, typeParameterResolver: TypeParameterResolver): AbiType? {
        return when (irType) {
            is IrSimpleType -> {
                val classifier = irType.classifier
                val classifierReference = when (classifier) {
                    is IrClassSymbol -> {
                        val signature = classifier.signature ?: return ErrorTypeImpl
                        if (signature !is IdSignature.CommonSignature) return ErrorTypeImpl
                        ClassReferenceImpl(signature.extractQualifiedName())
                    }
                    is IrTypeParameterSymbol -> {
                        val typeParameter = classifier.owner
                        val ownerName = typeParameter.parent.let { parent ->
                            when (parent) {
                                is IrClass -> parent.toAbiQualifiedName()
                                is IrFunction -> parent.toAbiQualifiedName()
                                is IrProperty -> parent.toAbiQualifiedName()
                                else -> error("Unexpected type parameter owner: ${parent::class.simpleName}")
                            }
                        }
                        TypeParameterReferenceImpl(
                            typeParameterResolver.resolveTypeParameterTag(ownerName, typeParameter.index),
                        )
                    }
                    else -> return ErrorTypeImpl
                }
                SimpleTypeImpl(
                    classifierReference = classifierReference,
                    arguments = irType.arguments.map { convertTypeArgument(it, typeParameterResolver) },
                    nullability = when (irType.nullability) {
                        SimpleTypeNullability.MARKED_NULLABLE -> MARKED_NULLABLE
                        SimpleTypeNullability.DEFINITELY_NOT_NULL -> DEFINITELY_NOT_NULL
                        SimpleTypeNullability.NOT_SPECIFIED -> NOT_SPECIFIED
                    },
                )
            }
            is IrDynamicType -> DynamicTypeImpl
            else -> ErrorTypeImpl
        }
    }

    private fun convertTypeArgument(argument: IrTypeArgument, typeParameterResolver: TypeParameterResolver): AbiTypeArgument =
        when (argument) {
            is IrStarProjection -> StarProjectionImpl
            is IrTypeProjection -> TypeProjectionImpl(
                type = convertType(argument.type, typeParameterResolver) ?: ErrorTypeImpl,
                variance = argument.variance.toAbiVariance(),
            )
        }

    private fun convertAnnotations(annotationOwner: IrAnnotationContainer): AbiAnnotationListImpl {
        if (annotationOwner.annotations.isEmpty()) return AbiAnnotationListImpl.EMPTY
        return AbiAnnotationListImpl(
            annotationOwner.annotations.mapNotNull { irAnnotation ->
                val classSymbol = irAnnotation.type.classifierOrNull as? IrClassSymbol ?: return@mapNotNull null
                val signature = classSymbol.signature as? IdSignature.CommonSignature ?: return@mapNotNull null
                val rawName = signature.declarationFqName
                val className = if (rawName.endsWith(INIT_SUFFIX)) {
                    rawName.substring(0, rawName.length - INIT_SUFFIX.length)
                } else {
                    rawName
                }
                val qualifiedName = AbiQualifiedName(AbiCompoundName(signature.packageFqName), AbiCompoundName(className))
                val annotation = if (signature.packageFqName == "kotlinx.cinterop.internal" && className in NATIVE_LAYOUT_ANNOTATIONS) {
                    val arguments = irAnnotation.argumentMapping.entries.associate { entry ->
                        val value = (entry.value as? IrConst)?.value
                        val number = when (value) {
                            is Int -> value.toLong()
                            is Long -> value
                            else -> error("Unsupported native layout argument ${entry.key} in $qualifiedName")
                        }
                        entry.key.asString() to number
                    }
                    AbiNativeLayoutAnnotationImpl(qualifiedName, arguments)
                } else {
                    AbiAnnotationImpl(qualifiedName)
                }
                annotationInterner.intern(annotation)
            },
        )
    }

    private fun isPubliclyVisible(
        visibility: DescriptorVisibility,
        annotations: AbiAnnotationListImpl,
        containingClassModality: AbiModality?,
    ): Boolean = when (visibility) {
        DescriptorVisibilities.PUBLIC -> true
        DescriptorVisibilities.PROTECTED -> containingClassModality != AbiModality.FINAL
        DescriptorVisibilities.INTERNAL -> annotations.hasPublishedApi()
        else -> false
    }

    private fun AbiAnnotationListImpl.hasPublishedApi(): Boolean =
        annotatedWith().any { it.qualifiedName == PUBLISHED_API_CONSTRUCTOR_QUALIFIED_NAME }

    private fun IdSignature?.toAbiSignatures(): AbiSignatures {
        if (this == null) {
            return AbiSignaturesImpl(signatureV1 = null, signatureV2 = null)
        }
        return AbiSignaturesImpl(
            signatureV1 = if (needV1Signatures) render(IdSignatureRenderer.LEGACY) else null,
            signatureV2 = if (needV2Signatures) render(IdSignatureRenderer.DEFAULT) else null,
        )
    }

    private fun IrDeclaration.toAbiQualifiedName(): AbiQualifiedName {
        val declarationName = (this as IrDeclarationWithName).name.asString()
        val parent = this.parent
        return when (parent) {
            is IrPackageFragment -> AbiQualifiedName(packageName, AbiCompoundName(declarationName))
            is IrClass -> {
                val parentName = parent.toAbiQualifiedName()
                AbiQualifiedName(
                    parentName.packageName,
                    AbiCompoundName("${parentName.relativeName}${AbiCompoundName.SEPARATOR}$declarationName"),
                )
            }
            else -> error("Unexpected parent for ${this::class.simpleName}: ${parent::class.simpleName}")
        }
    }

    private fun IdSignature.CommonSignature.extractQualifiedName(): AbiQualifiedName =
        AbiQualifiedName(AbiCompoundName(packageFqName), AbiCompoundName(declarationFqName))

    private class ContainingClass(val modality: AbiModality, val excludeFakeOverrides: Boolean)

    private class ContainingProperty(val propertyName: AbiQualifiedName, val containingClass: ContainingClass?)

    private class TypeParameterResolver(
        private val declarationName: AbiQualifiedName,
        val parent: TypeParameterResolver?,
        levelAdjustment: Int = 0,
    ) {
        val level: Int = (parent?.let { it.level + 1 } ?: 0) + levelAdjustment

        fun computeTypeParameterTag(index: Int): String {
            val tagPrefix = computeTagPrefix(index)
            return if (level > 0) "$tagPrefix$level" else tagPrefix
        }

        fun resolveTypeParameterTag(declarationName: AbiQualifiedName, index: Int): String =
            if (declarationName == this.declarationName) {
                computeTypeParameterTag(index)
            } else {
                parent?.resolveTypeParameterTag(declarationName, index)
                    ?: error("Type parameter with local index $index can not be resolved for $declarationName")
            }

        companion object {
            private const val ALPHABET_SIZE: Int = 'Z' - 'A' + 1

            private fun computeTagPrefix(index: Int): String {
                val result = mutableListOf<Char>()
                var quotient = index
                var remainder = quotient % ALPHABET_SIZE
                do {
                    result += ('A' + remainder)
                    quotient /= ALPHABET_SIZE
                    remainder = (quotient - 1) % ALPHABET_SIZE
                } while (quotient != 0)
                return if (result.size == 1) result[0].toString() else result.asReversed().joinToString("")
            }
        }
    }

    companion object {
        private val NATIVE_LAYOUT_ANNOTATIONS = setOf(
            "CStruct.MemberAt", "CStruct.ArrayMemberAt", "CStruct.BitField", "CStruct.VarType", "CEnumVarTypeSize",
        )
        private val INIT_SUFFIX = "." + SpecialNames.INIT.asString()
        private val KOTLIN_COMPOUND_NAME = AbiCompoundName("kotlin")
        private val PUBLISHED_API_CONSTRUCTOR_QUALIFIED_NAME =
            AbiQualifiedName(KOTLIN_COMPOUND_NAME, AbiCompoundName("PublishedApi"))
        private val KOTLIN_ANY_QUALIFIED_NAME = AbiQualifiedName(KOTLIN_COMPOUND_NAME, AbiCompoundName("Any"))
        private val KOTLIN_UNIT_QUALIFIED_NAME = AbiQualifiedName(KOTLIN_COMPOUND_NAME, AbiCompoundName("Unit"))

        private fun isKotlinAny(type: AbiType, nullability: AbiTypeNullability = DEFINITELY_NOT_NULL): Boolean {
            if (type !is AbiType.Simple || type.nullability != nullability) return false
            return (type.classifierReference as? ClassReference)?.className == KOTLIN_ANY_QUALIFIED_NAME
        }

        private fun isKotlinUnit(type: AbiType): Boolean =
            type is AbiType.Simple &&
                type.nullability == DEFINITELY_NOT_NULL &&
                (type.classifierReference as? ClassReference)?.className == KOTLIN_UNIT_QUALIFIED_NAME

        private fun Variance.toAbiVariance(): AbiVariance = when (this) {
            Variance.INVARIANT -> AbiVariance.INVARIANT
            Variance.IN_VARIANCE -> AbiVariance.IN
            Variance.OUT_VARIANCE -> AbiVariance.OUT
        }

        private fun Modality.toAbiModality(containingClassModality: AbiModality?): AbiModality = when (this) {
            Modality.FINAL -> AbiModality.FINAL
            Modality.OPEN -> if (containingClassModality == AbiModality.FINAL) AbiModality.FINAL else AbiModality.OPEN
            Modality.ABSTRACT -> AbiModality.ABSTRACT
            Modality.SEALED -> AbiModality.SEALED
        }

        private fun ClassKind.toAbiClassKindFromDescriptor(): AbiClassKind = when (this) {
            ClassKind.CLASS -> AbiClassKind.CLASS
            ClassKind.INTERFACE -> AbiClassKind.INTERFACE
            ClassKind.OBJECT -> AbiClassKind.OBJECT
            ClassKind.ENUM_CLASS -> AbiClassKind.ENUM_CLASS
            ClassKind.ANNOTATION_CLASS -> AbiClassKind.ANNOTATION_CLASS
            ClassKind.ENUM_ENTRY -> error("Unexpected class kind: ENUM_ENTRY")
        }
    }
}

/*
 * Copyright 2010-2024 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.interop

import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property

abstract class NativeInteropExtension {
    abstract val defFileName: Property<String>
    /**
     * Optional absolute/other-project `.def` file. When set, overrides
     * `projectDirectory/[defFileName]` as the cinterop input.
     */
    abstract val defFile: RegularFileProperty
    abstract val usePrebuiltSources: Property<Boolean>
    abstract val useBootstrapNativeDistribution: Property<Boolean>
    abstract val commonCompilerArgs: ListProperty<String>
    abstract val cCompilerArgs: ListProperty<String>
    abstract val cppCompilerArgs: ListProperty<String>
    abstract val selfHeaders: ListProperty<String>
    abstract val systemIncludeDirs: ListProperty<String>
    abstract val linkerArgs: ListProperty<String>
    abstract val additionalLinkedStaticLibraries: ListProperty<String>
    abstract val nativeLibraryBaseName: Property<String>
    /**
     * Optional directory containing pre-generated `*stubs.c` (the `c/` folder from another
     * `genInteropStubs` output). When set, the shared library is compiled from those stubs so
     * JNI ordinals match that generator (required when the compiler uses one interop binding
     * but loads a differently linked native library, e.g. libllvmstubs-ohos).
     */
    abstract val cStubsDirectory: DirectoryProperty
    /**
     * When false, skip `genInteropStubs` and do not add generated Kotlin bindings to main sources.
     * Use with [cStubsDirectory] to link a native library from another project's C stubs
     * (e.g. `:llvmInteropOhos` reuses `:llvmInterop` stubs). Defaults to true.
     */
    abstract val generateBindings: Property<Boolean>
}

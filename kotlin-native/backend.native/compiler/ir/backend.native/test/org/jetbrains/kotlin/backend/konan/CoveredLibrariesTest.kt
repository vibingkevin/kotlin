/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan

import org.jetbrains.kotlin.cli.create
import org.jetbrains.kotlin.cli.common.diagnosticsCollector
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.config.LanguageVersionSettingsImpl
import org.jetbrains.kotlin.config.languageVersionSettings
import org.jetbrains.kotlin.diagnostics.KtDiagnosticWithoutSource
import org.jetbrains.kotlin.konan.config.NativeConfigurationKeys
import org.jetbrains.kotlin.konan.library.isImplicitlyLoadedFromKotlinNativeDistribution
import org.jetbrains.kotlin.library.*
import org.jetbrains.kotlin.library.metadata.resolver.KotlinLibraryResolveResult
import org.jetbrains.kotlin.library.metadata.resolver.KotlinResolvedLibrary
import org.junit.jupiter.api.Test
import java.lang.reflect.Proxy
import java.nio.file.Paths
import java.util.Properties
import kotlin.test.*

class CoveredLibrariesTest {

    @Test
    fun `coverage selection retains resolved dependency paths rather than user aliases`() {
        val dependency = library("/resolved/library.klib")
        val aliases = listOf("/checkout/../resolved/library.klib", "/symlink/library.klib")
        val selected = getCoveredLibraries(configuration(*aliases.toTypedArray()), resolved(listOf(dependency)),
                resolver(aliases.associateWith { dependency }), report = true)
        assertEquals(listOf(dependency), selected)
        assertSame(dependency, selected.single())
        assertTrue(dependency.path in selected.map { it.path }.toSet(),
                "linkKlibs compares resolved dependency paths, not unnormalized option strings")
    }
    @Test
    fun `missing coverage library reports its option instead of failing in generic required resolution`() {
        val configuration = configuration("missing.klib")
        assertFailsWith<KonanCompilationException> {
            getCoveredLibraries(configuration, resolved(emptyList()), resolver(emptyMap()), report = true)
        }
        assertEquals(listOf("Cannot resolve the library specified with '-Xlibrary-to-cover': missing.klib. " +
                "Make sure the path points to a valid Kotlin/Native library."), messages(configuration))
    }

    @Test
    fun `unlinked library is ignored with the required warning`() {
        val library = library("unlinked.klib")
        val configuration = configuration("unlinked.klib")
        assertTrue(getCoveredLibraries(configuration, resolved(emptyList()),
                resolver(mapOf("unlinked.klib" to library)), report = true).isEmpty())
        assertEquals(listOf("The following libraries are specified with '-Xlibrary-to-cover' but are not included in the current link. " +
                "Coverage information will not be generated for them: unlinked.klib  " +
                "Add these libraries to the link with '-library' if they should be covered."), messages(configuration))
    }

    @Test
    fun `multiple linked libraries are selected once and unsupported libraries are diagnosed`() {
        val first = library("a.klib")
        val second = library("b.klib")
        val interop = library("interop.klib", interop = true)
        val distribution = library("stdlib").apply { isImplicitlyLoadedFromKotlinNativeDistribution = true }
        val all = listOf(first, second, interop, distribution)
        val byName = all.associateBy { it.path.toString() }
        val configuration = configuration("a.klib", "b.klib", "a.klib", "interop.klib", "stdlib")
        assertEquals(listOf(first, second), getCoveredLibraries(configuration, resolved(all), resolver(byName), report = true))
        assertEquals(listOf(
                "Cannot generate code coverage for the Interop library interop.klib. The library will be ignored by '-Xlibrary-to-cover'.",
                "Cannot generate code coverage for the Default library stdlib. The library will be ignored by '-Xlibrary-to-cover'.",
        ), messages(configuration))
    }

    private fun configuration(vararg paths: String) = CompilerConfiguration.create().apply {
        languageVersionSettings = LanguageVersionSettingsImpl.DEFAULT
        put(NativeConfigurationKeys.LIBRARIES_TO_COVER, paths.toList())
    }

    private fun messages(configuration: CompilerConfiguration): List<String> =
            configuration.diagnosticsCollector.diagnostics.map { (it as KtDiagnosticWithoutSource).message }

    private fun resolved(libraries: List<KotlinLibrary>) = object : KotlinLibraryResolveResult {
        override fun getFullList() = libraries
        override fun filterRoots(predicate: (KotlinResolvedLibrary) -> Boolean) = error("Unused")
        override fun forEach(action: (KotlinLibrary) -> Unit) = libraries.forEach(action)
    }

    @Suppress("UNCHECKED_CAST")
    private fun resolver(libraries: Map<String, KotlinLibrary>): SearchPathResolver<KotlinLibrary> =
            Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SearchPathResolver::class.java)) { _, method, args ->
                check(method.name == "resolve" && args.single() is LenientUnresolvedLibrary)
                libraries[(args.single() as LenientUnresolvedLibrary).path]
            } as SearchPathResolver<KotlinLibrary>

    private fun library(path: String, interop: Boolean = false): KotlinLibrary {
        val attributes = KlibAttributes::class.java.getDeclaredConstructor().newInstance()
        val manifest = Properties().apply {
            if (interop) {
                setProperty("interop", "true")
                setProperty("ir_provider", "kotlin.native.cinterop")
            }
        }
        return Proxy.newProxyInstance(javaClass.classLoader, arrayOf(KotlinLibrary::class.java)) { proxy, method, args ->
            when (method.name) {
                "getPath" -> Paths.get(path)
                "getAttributes" -> attributes
                "getManifestProperties" -> manifest
                "equals" -> proxy === args.single()
                "hashCode" -> System.identityHashCode(proxy)
                "toString" -> path
                else -> error("Unused library method: $method")
            }
        } as KotlinLibrary
    }
}

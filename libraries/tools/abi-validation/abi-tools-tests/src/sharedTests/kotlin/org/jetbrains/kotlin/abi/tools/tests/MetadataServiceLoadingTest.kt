/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.abi.tools.tests

import java.util.ServiceLoader
import kotlin.test.assertTrue
import org.junit.Test

class MetadataServiceLoadingTest {
    @Test
    fun bothJvmAndKlibMetadataProvidersAreAvailable() {
        val loader = AbiToolsImpl.javaClass.classLoader
        fun providers(vararg names: String): Set<String> {
            val extensionType = names.firstNotNullOf { name ->
                try {
                    Class.forName(name, true, loader)
                } catch (_: ClassNotFoundException) {
                    null
                }
            }
            return ServiceLoader.load(extensionType, loader).map { it.javaClass.simpleName }.toSet()
        }
        val jvm = providers(
            "org.jetbrains.kotlin.abi.tools.kotlin.metadata.internal.extensions.MetadataExtensions",
            "kotlin.metadata.internal.extensions.MetadataExtensions",
        )
        val klib = providers(
            "org.jetbrains.kotlin.abi.tools.org.jetbrains.kotlin.library.abi.impl.metadata.internal.extensions.MetadataExtensions",
            "org.jetbrains.kotlin.library.abi.impl.metadata.internal.extensions.MetadataExtensions",
        )
        assertTrue("JvmMetadataExtensions" in jvm, "Missing JVM metadata provider: $jvm")
        assertTrue("KlibMetadataExtensions" in klib, "Missing KLIB metadata provider: $klib")
    }
}

/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan.ic.remote

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.URI

class IcRemotePathsTest {
    private fun settings(
        namespace: String = "default",
        compilerFingerprint: String = "cfp",
        flavor: String = "debug",
        binaryName: String = "app",
    ) = IcRemoteSettings(
        baseUri = URI("https://example.com/kotlin-ic/"),
        namespace = namespace,
        compilerFingerprint = compilerFingerprint,
        flavor = flavor,
        binaryName = binaryName,
        isPull = true,
        isPush = false,
        readToken = null,
        writeToken = null,
    )

    @Test
    fun `encodeSegment escapes colon and slash`() {
        assertEquals("a%3Ab%2Fc", IcRemotePaths.encodeSegment("a:b/c"))
        assertEquals("plain", IcRemotePaths.encodeSegment("plain"))
    }

    @Test
    fun `perFileObjectPath is content-addressed under ic-cache prefix`() {
        val path = IcRemotePaths.perFileObjectPath(
            settings(),
            libraryCacheDirName = "org.example:lib-cache",
            fileId = "pkg/File.kt",
            fileFingerprint = "hash1",
        )
        assertEquals(
            "default/cfp/kotlin-native-ic-cache/app/debug/org.example%3Alib-cache/pkg%2FFile.kt-hash1.tgz",
            path,
        )
        assertTrue(path.endsWith(IcRemotePaths.TGZ_SUFFIX))
    }

    @Test
    fun `icMonolithicObjectPath uses uniqueName and klib fingerprint`() {
        val path = IcRemotePaths.icMonolithicObjectPath(settings(), "cinteropLib", "klibFp")
        assertEquals(
            "default/cfp/kotlin-native-ic-cache/app/debug/cinteropLib-cache-klibFp.tgz",
            path,
        )
    }

    @Test
    fun `perKlibObjectPath uses klib-cache prefix and depHash`() {
        val path = IcRemotePaths.perKlibObjectPath(settings(flavor = "gSTATIC"), "stdlib", "dep123")
        assertEquals(
            "default/cfp/kotlin-native-ic-klib-cache/gSTATIC/stdlib/dep123/stdlib-cache.tgz",
            path,
        )
    }
}

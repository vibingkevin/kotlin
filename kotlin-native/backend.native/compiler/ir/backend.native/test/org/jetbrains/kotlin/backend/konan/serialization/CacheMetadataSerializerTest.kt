/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the LICENSE file.
 */

package org.jetbrains.kotlin.backend.konan.serialization

import org.jetbrains.kotlin.backend.common.serialization.FingerprintHash
import org.jetbrains.kotlin.backend.common.serialization.Hash128Bits
import org.jetbrains.kotlin.konan.target.KonanTarget
import java.io.StringReader
import java.io.StringWriter
import kotlin.test.Test
import kotlin.test.assertEquals

class CacheMetadataSerializerTest {

    @Test
    fun `round-trip preserves fingerprint-shaped metadata fields`() {
        // Current production fields are hashes / target names (no Win paths).
        val metadata = sampleMetadata(
            compilerFingerprint = "cfd5efb811e5e2be1acfff78e5c936a8e22259998fc0c04d57fffba7cc4283",
            runtimeFingerprint = "runtime-fp",
            dependenciesFingerprint = FingerprintHash(Hash128Bits(3uL, 4uL)),
        )
        val text = StringWriter().also { CacheMetadataSerializer.serialize(it, metadata) }.toString()
        val roundTrip = CacheMetadataSerializer.deserialize(StringReader(text))
        assertEquals(metadata.hash, roundTrip.hash)
        assertEquals(metadata.host, roundTrip.host)
        assertEquals(metadata.target, roundTrip.target)
        assertEquals(metadata.compilerFingerprint, roundTrip.compilerFingerprint)
        assertEquals(metadata.runtimeFingerprint, roundTrip.runtimeFingerprint)
        assertEquals(metadata.dependenciesFingerprint, roundTrip.dependenciesFingerprint)
    }

    @Test
    fun `round-trip preserves multi-equals value in compilerFingerprint`() {
        val metadata = sampleMetadata(compilerFingerprint = "{x=1, y=2=3=4}")
        val text = StringWriter().also { CacheMetadataSerializer.serialize(it, metadata) }.toString()
        val roundTrip = CacheMetadataSerializer.deserialize(StringReader(text))
        assertEquals("{x=1, y=2=3=4}", roundTrip.compilerFingerprint)
    }

    private fun sampleMetadata(
        compilerFingerprint: String = "compiler-fp",
        runtimeFingerprint: String? = null,
        dependenciesFingerprint: FingerprintHash? = null,
    ) = CacheMetadata(
        hash = FingerprintHash(Hash128Bits(1uL, 2uL)),
        host = KonanTarget.MACOS_ARM64,
        target = KonanTarget.OHOS_ARM64,
        compilerFingerprint = compilerFingerprint,
        runtimeFingerprint = runtimeFingerprint,
        dependenciesFingerprint = dependenciesFingerprint,
    )
}

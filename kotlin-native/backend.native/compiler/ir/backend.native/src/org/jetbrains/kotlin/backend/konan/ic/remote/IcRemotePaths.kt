/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan.ic.remote

internal object IcRemotePaths {
    const val TGZ_SUFFIX = ".tgz"

    fun encodeSegment(value: String): String =
        value.replace(":", "%3A").replace("/", "%2F")

    fun perFilePrefix(settings: IcRemoteSettings, libraryCacheDirName: String): String =
        listOf(
            encodeSegment(settings.namespace),
            encodeSegment(settings.compilerFingerprint),
            "kotlin-native-ic-cache",
            encodeSegment(settings.binaryName),
            encodeSegment(settings.flavor),
            encodeSegment(libraryCacheDirName),
        ).joinToString("/")

    /** Per-file unit object: `{fileId}-{contentHash}.tgz` (dependency freshness checked after download). */
    fun perFileObjectName(fileId: String, fileFingerprint: String): String =
        "${encodeSegment(fileId)}-${encodeSegment(fileFingerprint)}$TGZ_SUFFIX"

    fun perFileObjectPath(
        settings: IcRemoteSettings,
        libraryCacheDirName: String,
        fileId: String,
        fileFingerprint: String,
    ): String =
        perFilePrefix(settings, libraryCacheDirName) + "/" + perFileObjectName(fileId, fileFingerprint)

    /**
     * Monolithic IC-dir cache (e.g. project cinterop): same prefix as per-file up to [flavor],
     * object is `{uniqueName}-cache-{klibFingerprint}.tgz` (content-addressed; no per-library subdirectory).
     */
    fun icMonolithicPrefix(settings: IcRemoteSettings): String =
        listOf(
            encodeSegment(settings.namespace),
            encodeSegment(settings.compilerFingerprint),
            "kotlin-native-ic-cache",
            encodeSegment(settings.binaryName),
            encodeSegment(settings.flavor),
        ).joinToString("/")

    fun icMonolithicObjectName(uniqueName: String, klibFingerprint: String): String =
        "${encodeSegment(uniqueName)}-cache-${encodeSegment(klibFingerprint)}$TGZ_SUFFIX"

    fun icMonolithicObjectPath(settings: IcRemoteSettings, uniqueName: String, klibFingerprint: String): String =
        icMonolithicPrefix(settings) + "/" + icMonolithicObjectName(uniqueName, klibFingerprint)

    fun perKlibPrefix(settings: IcRemoteSettings, uniqueName: String, depHash: String): String =
        listOf(
            encodeSegment(settings.namespace),
            encodeSegment(settings.compilerFingerprint),
            "kotlin-native-ic-klib-cache",
            encodeSegment(settings.flavor),
            encodeSegment(uniqueName),
            encodeSegment(depHash),
        ).joinToString("/")

    fun perKlibObjectName(uniqueName: String): String =
        "${encodeSegment(uniqueName)}-cache$TGZ_SUFFIX"

    fun perKlibObjectPath(settings: IcRemoteSettings, uniqueName: String, depHash: String): String =
        perKlibPrefix(settings, uniqueName, depHash) + "/" + perKlibObjectName(uniqueName)
}

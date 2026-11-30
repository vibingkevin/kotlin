/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the LICENSE file.
 */

package org.jetbrains.kotlin.konan

/** Suffix for per-file IC cache root directory of a klib (see [perFileCacheDirectoryName]). */
const val KLIB_PER_FILE_CACHE_DIR_SUFFIX = "-per-file-cache"

/** Suffix for monolithic klib cache root directory (see [monolithicCacheDirectoryName]). */
const val KLIB_MONOLITHIC_CACHE_DIR_SUFFIX = "-cache"

/**
 * Encode klib `unique_name` for a **single** cache path component (all hosts).
 *
 * Only the Maven/Gradle coordinate separator between group and artifact is encoded.
 * Other characters in [uniqueName] are left as-is (they are already path-safe in practice).
 *
 * Required on Windows (`:` is illegal in a directory name); applied on every host so
 * cache directory names stay consistent (e.g. Win/Mac/Linux → same ohos IC layout).
 *
 * Sample (`kotlinApp`):
 * ```
 * uniqueName     = "com.example:kotlinApp"
 * illegal on Win = "com.example:kotlinApp-per-file-cache"   // ':' in directory name
 * encoded        = "com.example@kotlinApp-per-file-cache"  // group + "@" + artifact + suffix
 * ```
 *
 * Without ':' (stdlib, platform klibs) [uniqueName] is returned unchanged, e.g.
 * `"stdlib"` → `"stdlib-cache"`, not `"stdlib@cache"`.
 */
fun encodeKlibUniqueNameForCachePath(uniqueName: String): String {
    val groupArtifactSeparator = uniqueName.indexOf(':')
    if (groupArtifactSeparator < 0) {
        return uniqueName
    }
    val group = uniqueName.substring(0, groupArtifactSeparator)
    val artifact = uniqueName.substring(groupArtifactSeparator + 1)
    return "$group@$artifact"
}

/** `com.example:kotlinApp` → `com.example@kotlinApp-per-file-cache` */
fun perFileCacheDirectoryName(uniqueName: String): String =
    encodeKlibUniqueNameForCachePath(uniqueName) + KLIB_PER_FILE_CACHE_DIR_SUFFIX

/** `com.example:kotlinApp` → `com.example@kotlinApp-cache` */
fun monolithicCacheDirectoryName(uniqueName: String): String =
    encodeKlibUniqueNameForCachePath(uniqueName) + KLIB_MONOLITHIC_CACHE_DIR_SUFFIX

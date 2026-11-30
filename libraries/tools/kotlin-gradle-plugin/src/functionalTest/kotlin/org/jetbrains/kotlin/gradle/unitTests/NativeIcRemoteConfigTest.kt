/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.gradle.unitTests

import org.gradle.api.logging.Logging
import org.jetbrains.kotlin.gradle.plugin.PropertiesProvider
import org.jetbrains.kotlin.gradle.targets.native.ic.remote.IC_REMOTE_NAMESPACE_ARG
import org.jetbrains.kotlin.gradle.targets.native.ic.remote.IC_REMOTE_PUSH_ARG
import org.jetbrains.kotlin.gradle.targets.native.ic.remote.IC_REMOTE_TOKEN_READ_ARG
import org.jetbrains.kotlin.gradle.targets.native.ic.remote.IC_REMOTE_TOKEN_WRITE_ARG
import org.jetbrains.kotlin.gradle.targets.native.ic.remote.IC_REMOTE_URL_ARG
import org.jetbrains.kotlin.gradle.targets.native.ic.remote.NativeIcRemoteTokens
import org.jetbrains.kotlin.gradle.targets.native.ic.remote.readNativeIcRemoteTokensFromUserGradleProperties
import org.jetbrains.kotlin.gradle.targets.native.ic.remote.redactNativeIcRemoteSecretsForLogging
import org.jetbrains.kotlin.gradle.targets.native.ic.remote.resolveNativeIcRemoteCompilerArgs
import org.jetbrains.kotlin.gradle.util.buildProject
import org.jetbrains.kotlin.gradle.util.propertiesExtension
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NativeIcRemoteConfigTest {
    private fun logger() = Logging.getLogger("ic-remote-test")

    @Test
    fun `resolve returns null when remote flag is off`() {
        val project = buildProject {}
        assertNull(resolveNativeIcRemoteCompilerArgs(project))
    }

    @Test
    fun `resolve returns null and warns when url missing`() {
        val project = buildProject {
            propertiesExtension.set(PropertiesProvider.PropertyNames.KOTLIN_NATIVE_IC_REMOTE, "true")
        }
        assertNull(resolveNativeIcRemoteCompilerArgs(project))
    }

    @Test
    fun `resolve returns null for non absolute http url`() {
        val project = buildProject {
            propertiesExtension.set(PropertiesProvider.PropertyNames.KOTLIN_NATIVE_IC_REMOTE, "true")
            propertiesExtension.set(PropertiesProvider.PropertyNames.KOTLIN_NATIVE_IC_REMOTE_URL, "not-a-uri")
        }
        assertNull(resolveNativeIcRemoteCompilerArgs(project))
    }

    @Test
    fun `resolve accepts absolute https url with defaults`() {
        val project = buildProject {
            propertiesExtension.set(PropertiesProvider.PropertyNames.KOTLIN_NATIVE_IC_REMOTE, "true")
            propertiesExtension.set(
                PropertiesProvider.PropertyNames.KOTLIN_NATIVE_IC_REMOTE_URL,
                "https://example.com/kotlin-ic/",
            )
        }
        val args = resolveNativeIcRemoteCompilerArgs(project)!!
        assertEquals("https://example.com/kotlin-ic/", args.url)
        assertEquals("default", args.namespace)
        assertEquals(false, args.isPush)
        val withTokens = args.toArgumentList(NativeIcRemoteTokens(read = "r", write = "w"))
        assertTrue(withTokens.any { it.startsWith("$IC_REMOTE_URL_ARG=") })
        assertTrue(withTokens.any { it == "$IC_REMOTE_NAMESPACE_ARG=default" })
        assertTrue(withTokens.any { it == "$IC_REMOTE_TOKEN_READ_ARG=r" })
        assertTrue(withTokens.none { it == IC_REMOTE_PUSH_ARG })
        assertTrue(withTokens.none { it.startsWith("$IC_REMOTE_TOKEN_WRITE_ARG=") })
    }

    @Test
    fun `toArgumentList includes push and write token when enabled`() {
        val project = buildProject {
            propertiesExtension.set(PropertiesProvider.PropertyNames.KOTLIN_NATIVE_IC_REMOTE, "true")
            propertiesExtension.set(
                PropertiesProvider.PropertyNames.KOTLIN_NATIVE_IC_REMOTE_URL,
                "http://127.0.0.1:8080/ic/",
            )
            propertiesExtension.set(PropertiesProvider.PropertyNames.KOTLIN_NATIVE_IC_REMOTE_PUSH, "true")
            propertiesExtension.set(PropertiesProvider.PropertyNames.KOTLIN_NATIVE_IC_REMOTE_NAMESPACE, "team")
        }
        val args = resolveNativeIcRemoteCompilerArgs(project)!!
        assertEquals("team", args.namespace)
        assertTrue(args.isPush)
        val list = args.toArgumentList(NativeIcRemoteTokens(read = "R", write = "W"))
        assertTrue(list.contains(IC_REMOTE_PUSH_ARG))
        assertTrue(list.contains("$IC_REMOTE_TOKEN_WRITE_ARG=W"))
    }

    @Test
    fun `redactNativeIcRemoteSecretsForLogging masks token values`() {
        val input = listOf(
            "$IC_REMOTE_URL_ARG=https://example.com",
            "$IC_REMOTE_TOKEN_READ_ARG=secret-read",
            IC_REMOTE_TOKEN_WRITE_ARG,
            "secret-write",
            "plain",
        )
        assertEquals(
            listOf(
                "$IC_REMOTE_URL_ARG=https://example.com",
                "$IC_REMOTE_TOKEN_READ_ARG=***",
                IC_REMOTE_TOKEN_WRITE_ARG,
                "***",
                "plain",
            ),
            input.redactNativeIcRemoteSecretsForLogging(),
        )
        assertTrue(emptyList<String>().redactNativeIcRemoteSecretsForLogging().isEmpty())
    }

    @Test
    fun `token reader loads owner-only gradle properties`() {
        val home = Files.createTempDirectory("ic-remote-gradle-home")
        try {
            val props = home.resolve("gradle.properties")
            Files.writeString(
                props,
                """
                # comment
                kotlin.native.ic.remote.token.read=read-token
                kotlin.native.ic.remote.token.write=write-token
                
                ignored
                =bad
                """.trimIndent(),
            )
            Files.setPosixFilePermissions(
                props,
                setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
            )
            val tokens = readNativeIcRemoteTokensFromUserGradleProperties(home.toFile(), logger())
            assertEquals("read-token", tokens.read)
            assertEquals("write-token", tokens.write)
        } finally {
            home.toFile().deleteRecursively()
        }
    }

    @Test
    fun `token reader rejects group-readable properties file`() {
        val home = Files.createTempDirectory("ic-remote-gradle-home-insecure")
        try {
            val props = home.resolve("gradle.properties")
            Files.writeString(props, "kotlin.native.ic.remote.token.read=leak\n")
            Files.setPosixFilePermissions(
                props,
                setOf(
                    PosixFilePermission.OWNER_READ,
                    PosixFilePermission.OWNER_WRITE,
                    PosixFilePermission.GROUP_READ,
                ),
            )
            val tokens = readNativeIcRemoteTokensFromUserGradleProperties(home.toFile(), logger())
            assertNull(tokens.read)
            assertNull(tokens.write)
        } finally {
            home.toFile().deleteRecursively()
        }
    }

    @Test
    fun `token reader returns nulls when properties file is absent`() {
        val home = Files.createTempDirectory("ic-remote-gradle-home-missing")
        try {
            val tokens = readNativeIcRemoteTokensFromUserGradleProperties(home.toFile(), logger())
            assertNull(tokens.read)
            assertNull(tokens.write)
        } finally {
            home.toFile().deleteRecursively()
        }
    }
}

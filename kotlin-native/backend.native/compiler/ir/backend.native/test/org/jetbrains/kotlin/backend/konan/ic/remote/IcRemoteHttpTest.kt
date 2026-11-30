/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan.ic.remote

import com.sun.net.httpserver.HttpServer
import org.jetbrains.kotlin.cli.create
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.net.InetSocketAddress
import java.net.URI
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.io.path.readBytes
import kotlin.io.path.writeBytes

/**
 * HTTP-level tests for probe / download / upload against an in-process server.
 * Matches committed IcRemoteHttp behavior (no insecure-SSL bypass required — plain HTTP).
 */
class IcRemoteHttpTest {
    private lateinit var server: HttpServer
    private lateinit var baseUri: URI
    private val objects = ConcurrentHashMap<String, ByteArray>()
    private var namespaceProbeCode: Int = 200
    private var requireAuth: String? = null

    @BeforeEach
    fun startServer() {
        objects.clear()
        namespaceProbeCode = 200
        requireAuth = null
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        server.createContext("/") { exchange ->
            val path = exchange.requestURI.path
            val auth = exchange.requestHeaders.getFirst("Authorization")
            fun unauthorized(): Boolean {
                val expected = requireAuth ?: return false
                if (auth == expected) return false
                // Drain body so HttpURLConnection PUT does not fail mid-write.
                exchange.requestBody.readBytes()
                exchange.sendResponseHeaders(401, -1)
                exchange.close()
                return true
            }
            when (exchange.requestMethod) {
                "GET" -> {
                    if (unauthorized()) return@createContext
                    // Probe: GET {base}/{namespace}/
                    if (path.endsWith("/default/") || path.endsWith("/ns/")) {
                        exchange.sendResponseHeaders(namespaceProbeCode, -1)
                        exchange.close()
                        return@createContext
                    }
                    val key = path.removePrefix("/")
                    val body = objects[key]
                    if (body == null) {
                        exchange.sendResponseHeaders(404, -1)
                    } else {
                        exchange.sendResponseHeaders(200, body.size.toLong())
                        exchange.responseBody.use { it.write(body) }
                    }
                    exchange.close()
                }
                "PUT" -> {
                    if (unauthorized()) return@createContext
                    val key = path.removePrefix("/")
                    val bytes = exchange.requestBody.readBytes()
                    objects[key] = bytes
                    exchange.sendResponseHeaders(201, -1)
                    exchange.close()
                }
                else -> {
                    exchange.sendResponseHeaders(405, -1)
                    exchange.close()
                }
            }
        }
        server.start()
        baseUri = URI("http://127.0.0.1:${server.address.port}/kotlin-ic/")
    }

    @AfterEach
    fun stopServer() {
        server.stop(0)
    }

    private fun settings(
        namespace: String = "default",
        readToken: String? = null,
        writeToken: String? = null,
        isPull: Boolean = true,
        isPush: Boolean = true,
    ) = IcRemoteSettings(
        baseUri = baseUri,
        namespace = namespace,
        compilerFingerprint = "cfp",
        flavor = "debug",
        binaryName = "app",
        isPull = isPull,
        isPush = isPush,
        readToken = readToken,
        writeToken = writeToken,
    )

    private fun configuration() = CompilerConfiguration.create()

    private fun http(settings: IcRemoteSettings = settings()) =
        IcRemoteHttp(settings, configuration())

    @Test
    fun `probeNamespace maps 404 to NOT_FOUND`() {
        namespaceProbeCode = 404
        assertEquals(
            IcRemoteProbeResult.NOT_FOUND,
            IcRemoteHttp.probeNamespace(baseUri, "default", null, configuration()),
        )
    }

    @Test
    fun `probeNamespace maps 401 to UNAUTHORIZED`() {
        namespaceProbeCode = 401
        assertEquals(
            IcRemoteProbeResult.UNAUTHORIZED,
            IcRemoteHttp.probeNamespace(baseUri, "default", null, configuration()),
        )
    }

    @Test
    fun `probeNamespace maps 403 and 200 to REACHABLE`() {
        namespaceProbeCode = 403
        assertEquals(
            IcRemoteProbeResult.REACHABLE,
            IcRemoteHttp.probeNamespace(baseUri, "default", null, configuration()),
        )
        namespaceProbeCode = 200
        assertEquals(
            IcRemoteProbeResult.REACHABLE,
            IcRemoteHttp.probeNamespace(baseUri, "default", null, configuration()),
        )
    }

    @Test
    fun `probeNamespace returns UNREACHABLE for closed port`() {
        assertEquals(
            IcRemoteProbeResult.UNREACHABLE,
            IcRemoteHttp.probeNamespace(
                URI("http://127.0.0.1:1/kotlin-ic/"),
                "default",
                null,
                configuration(),
            ),
        )
    }

    @Test
    fun `probeNamespace sends Authorization read token`() {
        requireAuth = "Bearer READ"
        namespaceProbeCode = 200
        assertEquals(
            IcRemoteProbeResult.UNAUTHORIZED,
            IcRemoteHttp.probeNamespace(baseUri, "default", null, configuration()),
        )
        assertEquals(
            IcRemoteProbeResult.REACHABLE,
            IcRemoteHttp.probeNamespace(baseUri, "default", "Bearer READ", configuration()),
        )
    }

    @Test
    fun `download returns false on 404 without warning path`(@TempDir dir: Path) {
        val dest = dir.resolve("out.bin").toFile()
        assertFalse(http().download("missing/object.tgz", dest))
        assertFalse(dest.exists())
    }

    @Test
    fun `upload then download round-trip`(@TempDir dir: Path) {
        val payload = dir.resolve("payload.bin")
        payload.writeBytes(byteArrayOf(1, 2, 3, 4, 5))
        val objectPath = "default/cfp/unit.tgz"
        assertTrue(http().upload(objectPath, payload.toFile()))

        val dest = dir.resolve("got.bin").toFile()
        assertTrue(http().download(objectPath, dest))
        assertEquals(payload.readBytes().toList(), dest.readBytes().toList())
    }

    @Test
    fun `upload uses write token and download uses read token`(@TempDir dir: Path) {
        requireAuth = "Bearer WRITE"
        val payload = dir.resolve("p.bin").also { it.writeBytes(byteArrayOf(9)) }
        val objectPath = "ns/obj.tgz"
        assertFalse(http(settings(writeToken = "Bearer READ")).upload(objectPath, payload.toFile()))
        assertTrue(http(settings(writeToken = "Bearer WRITE")).upload(objectPath, payload.toFile()))

        requireAuth = "Bearer READ"
        val dest = dir.resolve("d.bin").toFile()
        assertFalse(http(settings(readToken = "Bearer WRITE")).download(objectPath, dest))
        assertTrue(http(settings(readToken = "Bearer READ")).download(objectPath, dest))
    }

    @Test
    fun `uploadWithRetries succeeds on first attempt`(@TempDir dir: Path) {
        val payload = dir.resolve("p.bin").also { it.writeBytes(byteArrayOf(7)) }
        assertTrue(http().uploadWithRetries("retry/ok.tgz", payload.toFile(), attempts = 3))
        assertTrue(objects.keys.any { it.endsWith("retry/ok.tgz") })
    }

    @Test
    fun `uploadWithRetries returns false when all attempts fail`(@TempDir dir: Path) {
        requireAuth = "Bearer WRITE"
        val payload = dir.resolve("p.bin").also { it.writeBytes(byteArrayOf(7)) }
        assertFalse(
            http(settings(writeToken = "Bearer WRONG")).uploadWithRetries(
                "retry/fail.tgz",
                payload.toFile(),
                attempts = 2,
            )
        )
    }

    @Test
    fun `mapConcurrent runs body for each item and no-ops on empty`() {
        val seen = ConcurrentHashMap.newKeySet<Int>()
        http().mapConcurrent(emptyList<Int>()) { seen += it }
        assertTrue(seen.isEmpty())
        http().mapConcurrent(listOf(1, 2, 3), parallelism = 2) { seen += it }
        assertEquals(setOf(1, 2, 3), seen)
    }

    @Test
    fun `download stores body on HTTP 200`(@TempDir dir: Path) {
        // Seed via upload so the in-memory store uses the same path key as HttpURLConnection.
        val payload = dir.resolve("seed.bin").also { it.writeBytes(byteArrayOf(4, 5, 6)) }
        assertTrue(http().upload("hit.bin", payload.toFile()))
        val dest = dir.resolve("out.bin").toFile()
        assertTrue(http().download("hit.bin", dest))
        assertEquals(listOf<Byte>(4, 5, 6), dest.readBytes().toList())
    }
}

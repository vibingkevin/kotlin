/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan.ic.remote

import org.jetbrains.kotlin.cli.CliDiagnostics
import org.jetbrains.kotlin.cli.report
import org.jetbrains.kotlin.config.CompilerConfiguration
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

internal enum class IcRemoteProbeResult {
    /** TCP/TLS/timeout — remote URL is not usable. */
    UNREACHABLE,
    /** HTTP 404 — namespace path has no listable content. */
    NOT_FOUND,
    /** HTTP 401 — Authorization rejected (treat like no pull). */
    UNAUTHORIZED,
    /** Any other HTTP response (including 403 on dirs without autoindex). */
    REACHABLE,
}

internal class IcRemoteHttp(
    private val settings: IcRemoteSettings,
    private val configuration: CompilerConfiguration,
    private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 120_000,
) {
    fun download(objectPath: String, destination: File): Boolean {
        val uri = resolve(objectPath)
        val connection = open(uri, "GET")
        return try {
            when (val code = connection.responseCode) {
                HttpURLConnection.HTTP_OK -> {
                    destination.parentFile?.mkdirs()
                    connection.inputStream.use { input -> destination.outputStream().use { output -> input.copyTo(output) } }
                    true
                }
                HttpURLConnection.HTTP_NOT_FOUND -> false
                else -> {
                    logWarning(formatHttpFailure("GET", uri, code, connection))
                    false
                }
            }
        } catch (e: IOException) {
            logWarning("GET failed: url=$uri, ${e.message}")
            false
        } finally {
            connection.disconnect()
        }
    }

    fun absoluteUri(objectPath: String): String = resolve(objectPath).toString()

    /** Single PUT attempt. Non-2xx and IO failures are WARNING (404 included if returned). */
    fun upload(objectPath: String, source: File): Boolean {
        val uri = resolve(objectPath)
        val connection = open(uri, "PUT")
        return try {
            connection.setFixedLengthStreamingMode(source.length())
            connection.setRequestProperty("Content-Type", "application/octet-stream")
            source.inputStream().use { input -> connection.outputStream.use { output -> input.copyTo(output) } }
            val code = connection.responseCode
            val ok = code in 200..299
            if (!ok) logWarning(formatHttpFailure("PUT", uri, code, connection))
            ok
        } catch (e: IOException) {
            logWarning("PUT failed: url=$uri, ${e.message}")
            false
        } finally {
            connection.disconnect()
        }
    }

    /**
     * PUT with a fixed number of attempts. Returns true on the first success.
     */
    fun uploadWithRetries(
        objectPath: String,
        source: File,
        attempts: Int = UPLOAD_ATTEMPTS,
    ): Boolean {
        repeat(attempts) { index ->
            if (upload(objectPath, source)) return true
            if (index < attempts - 1) {
                try {
                    Thread.sleep(UPLOAD_RETRY_DELAY_MS * (index + 1))
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return false
                }
            }
        }
        return false
    }

    fun <T> mapConcurrent(items: Collection<T>, parallelism: Int = 8, body: (T) -> Unit) {
        if (items.isEmpty()) return
        val pool = Executors.newFixedThreadPool(parallelism.coerceAtMost(items.size.coerceAtLeast(1)))
        try {
            val futures = mutableListOf<Future<*>>()
            for (item in items) {
                futures += pool.submit { body(item) }
            }
            futures.forEach { it.get() }
        } finally {
            pool.shutdown()
            pool.awaitTermination(5, TimeUnit.MINUTES)
        }
    }

    private fun resolve(objectPath: String): URI {
        val base = settings.baseUri.toString().trimEnd('/')
        return URI("$base/${objectPath.trimStart('/')}")
    }

    private fun open(uri: URI, method: String): HttpURLConnection {
        val token = when (method) {
            "PUT" -> settings.writeToken
            else -> settings.readToken
        }
        return openConnection(
            uri = uri,
            method = method,
            connectTimeoutMs = connectTimeoutMs,
            readTimeoutMs = readTimeoutMs,
            token = token,
        )
    }

    private fun formatHttpFailure(
        method: String,
        uri: URI,
        code: Int,
        connection: HttpURLConnection,
    ): String {
        val body = readResponseBody(connection)
        val detail = body.ifEmpty { connection.responseMessage.orEmpty() }
        return "$method failed: HTTP $code, url=$uri, response=$detail"
    }

    private fun readResponseBody(connection: HttpURLConnection): String {
        val stream = connection.errorStream ?: return ""
        return try {
            stream.bufferedReader().use { it.readText() }.trim().take(512)
        } catch (_: Exception) {
            ""
        }
    }

    private fun logWarning(message: String) {
        configuration.report(CliDiagnostics.KONAN_ARGUMENT_WARNING, "Native IC remote: $message")
    }

    companion object {
        const val UPLOAD_ATTEMPTS = 3
        private const val UPLOAD_RETRY_DELAY_MS = 200L
        private const val PROBE_CONNECT_TIMEOUT_MS = 3_000
        private const val PROBE_READ_TIMEOUT_MS = 3_000

        /**
         * Single short GET to `{base}/{namespace}/`.
         * Distinguishes unreachable URL vs missing namespace content.
         */
        fun probeNamespace(
            baseUri: URI,
            namespace: String,
            readToken: String?,
            configuration: CompilerConfiguration,
        ): IcRemoteProbeResult {
            val base = baseUri.toString().trimEnd('/')
            val encodedNs = IcRemotePaths.encodeSegment(namespace)
            val uri = URI("$base/$encodedNs/")
            var connection: HttpURLConnection? = null
            return try {
                connection = openConnection(
                    uri = uri,
                    method = "GET",
                    connectTimeoutMs = PROBE_CONNECT_TIMEOUT_MS,
                    readTimeoutMs = PROBE_READ_TIMEOUT_MS,
                    token = readToken,
                )
                when (connection.responseCode) {
                    HttpURLConnection.HTTP_NOT_FOUND -> IcRemoteProbeResult.NOT_FOUND
                    HttpURLConnection.HTTP_UNAUTHORIZED -> IcRemoteProbeResult.UNAUTHORIZED
                    else -> IcRemoteProbeResult.REACHABLE
                }
            } catch (_: IOException) {
                IcRemoteProbeResult.UNREACHABLE
            } finally {
                connection?.disconnect()
            }
        }

        private fun openConnection(
            uri: URI,
            method: String,
            connectTimeoutMs: Int,
            readTimeoutMs: Int,
            token: String?,
        ): HttpURLConnection {
            val connection = (uri.toURL().openConnection() as HttpURLConnection)
            connection.requestMethod = method
            connection.connectTimeout = connectTimeoutMs
            connection.readTimeout = readTimeoutMs
            connection.instanceFollowRedirects = true
            if (method == "PUT") {
                connection.doOutput = true
            }
            if (!token.isNullOrEmpty()) {
                connection.setRequestProperty("Authorization", token)
            }
            return connection
        }
    }
}

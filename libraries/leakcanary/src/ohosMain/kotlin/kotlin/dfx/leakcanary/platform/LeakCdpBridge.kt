/*
 * Copyright 2010-2026 JetBrains s.r.o. Use of this source code is governed by the Apache 2.0 license
 * that can be found in the LICENSE file.
 */

@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package kotlin.dfx.leakcanary.platform

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fread
import kotlin.dfx.leakcanary.api.LeakObjectInfo
import kotlin.dfx.leakcanary.api.UndisposedStableRefInfo
import kotlin.dfx.leakcanary.LeakCanary
import kotlin.native.runtime.DfxLeakBridge
import kotlinx.cinterop.staticCFunction

/**
 * SR007 CDP bridge (KMPLeak domain):
 *  - control callback: DevTools starts/stops monitoring over CDP (op: 1=start, 0=stop, 2=clear);
 *  - record publishing: detected/undisposed results are serialized to JSON and pushed into the runtime queue (KMPLeak.leakDetected).
 * Whitelist: `<filesDir>/leak_whitelist.json`
 * `{"whitelist":["com.example.Foo","com.example.subpkg.","holder:myTag"],"detectDelayMs":5000}`
 * -- exact class name / package-name prefix / `holder:` prefix matched against the tag; read at startup, effective next launch.
 */
public object LeakCdpBridge {

    public const val WHITELIST_PATH: String = "/data/storage/el2/base/haps/entry/files/leak_whitelist.json"

    private var installed = false
    private var whitelist: LeakWhitelist = LeakWhitelist(emptyList())

    public fun install() {
        if (installed) return
        installed = true
        whitelist = LeakWhitelist.load(WHITELIST_PATH)
        DfxLeakBridge.setLeakWatchControl(staticCFunction { op -> handleControlOp(op) })
    }

    public fun suppressed(info: LeakObjectInfo): Boolean =
            whitelist.suppressed(className = info.className, holder = info.tag)

    public fun suppressed(info: UndisposedStableRefInfo): Boolean =
            whitelist.suppressed(className = info.className, holder = info.className)

    public fun publishLeak(info: LeakObjectInfo) {
        val kind = "leak"
        val leakPoint = info.symbolizedLeakPoint?.let { parseFileLine(it) }
        val chain = info.referenceChain?.format()
        val disposePcs = info.disposeStackPcs?.take(16)?.joinToString(",") ?: ""
        val stack = info.symbolizedWatchStack?.take(16)?.map {
            "{\"functionName\":\"${jesc(it.functionName)}\",\"file\":\"${jesc(it.sourceFile)}\",\"line\":${it.lineNumber}}"
        }?.joinToString(",") ?: ""
        // SR007: the panel locates the object in the kdump by objectAddress, and Host symbolization
        // consumes the raw PCs. Both must survive into the record; names are only a convenience.
        val rawPcs = info.watchStackPcs?.take(16)?.joinToString(",") ?: ""
        val json = buildString {
            append("{\"kind\":\"").append(kind).append('"')
            append(",\"className\":\"").append(jesc(info.className)).append('"')
            append(",\"holder\":\"").append(jesc(info.tag)).append('"')
            append(",\"stableRefId\":").append(info.stableRefId ?: "null")
            append(",\"objectAddress\":").append(info.objectAddress ?: "null")
            append(",\"kdumpPath\":").append(info.kdumpPath?.let { "\"${jesc(it)}\"" } ?: "null")
            append(",\"kdumpStatus\":").append(info.kdumpStatus?.let { "\"${it.name}\"" } ?: "null")
            append(",\"leakPoint\":").append(
                leakPoint?.let { "{\"file\":\"${jesc(it.first)}\",\"line\":${it.second}}" } ?: "null",
            )
            append(",\"chain\":").append(chain?.let { "\"${jesc(it)}\"" } ?: "null")
            append(",\"watchStack\":[").append(stack).append(']')
            append(",\"watchStackPcs\":[").append(rawPcs).append(']')
            // The StableRef boundary path records the release site in disposeStackPcs and leaves
            // watchStackPcs empty; without it the Host cannot symbolize the release call site.
            append(",\"disposeStackPcs\":[").append(disposePcs).append(']')
            append('}')
        }
        DfxLeakBridge.publishLeakRecord(json)
    }

    public fun publishUndisposed(info: UndisposedStableRefInfo) {
        val rawPcs = info.createStackPcs?.take(16)?.joinToString(",") ?: ""
        val json = buildString {
            append("{\"kind\":\"undisposed\"")
            append(",\"className\":\"").append(jesc(info.className)).append('"')
            append(",\"stableRefId\":").append(info.stableRefId)
            append(",\"ageMs\":").append(info.ageMs)
            append(",\"objectAddress\":null,\"kdumpPath\":null,\"kdumpStatus\":null")
            append(",\"reason\":\"").append(jesc(info.reason)).append('"')
            append(",\"leakPoint\":null,\"chain\":null,\"watchStack\":[]")
            append(",\"watchStackPcs\":[").append(rawPcs).append(']')
            append('}')
        }
        DfxLeakBridge.publishLeakRecord(json)
    }
}

/**
 * Parses a symbolized leak point. Accepted shapes:
 *  - WatchedTarget.formatLeakPoint: "file.kt:12 functionName"
 *  - Kotlin/Native stack text: "(file.kt:12:5)", "(file.kt:12)"
 *
 * Takes the LAST ":<line>[:<column>]" of the file part: matching the first one broke paths that
 * contain ":<digits>" (e.g. "/p/1:2/x.kt:42" parsed as ("/p/1", 2)). Drive letters stay safe because
 * the line group requires digits. The pattern has no nested quantifiers, so matching is linear in the
 * string length; the input is a single stack-frame string capped at 16 frames per record.
 */
private val fileLinePattern = Regex(""":(\d+)(?::\d+)?""")
private const val MAX_LINE_NUMBER = 10_000_000

private fun parseFileLine(text: String): Pair<String, Int>? {
    // " (" starts the stack-text suffix; the "(file.kt:12)" shape brings its own parentheses.
    val body = text.substringBefore(" (").trim().trimStart('(').trimEnd(')')
    // formatLeakPoint appends " functionName" after a space; the file part itself has no trailing space
    // (a Windows path may contain spaces, but only before the final name).
    val filePart = if (' ' in body) body.substringBeforeLast(' ') else body
    val match = fileLinePattern.findAll(filePart).lastOrNull() ?: return null
    val file = filePart.substring(0, match.range.first).trim()
    val line = match.groupValues[1].toIntOrNull() ?: return null
    if (file.isEmpty() || line <= 0 || line > MAX_LINE_NUMBER) return null
    return file to line
}

private fun jesc(s: String): String = buildString {
    for (c in s) {
        when (c) {
            '"' -> append("\\\"")
            '\\' -> append("\\\\")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> {
                if (c < ' ') {
                    append("\\u")
                    append(c.code.toString(16).padStart(4, '0'))
                } else {
                    append(c)
                }
            }
        }
    }
}

private fun handleControlOp(op: Int) {
    when (op) {
        1 -> LeakCanary.start()
        0 -> LeakCanary.stop()
        2 -> println("[LeakCanary] CDP clear requested (device-side record queue)")
    }
}

/** Whitelist: exact class name, package-name prefix (ending with `.`), or `holder:` prefix matched against the tag/holder. */
public class LeakWhitelist(private val entries: List<String>) {

    public fun suppressed(className: String, holder: String): Boolean {
        for (raw in entries) {
            val entry = raw.trim()
            if (entry.isEmpty()) continue
            if (entry.startsWith("holder:")) {
                if (holder == entry.removePrefix("holder:")) return true
                continue
            }
            if (entry.endsWith(".")) {
                if (className.startsWith(entry)) return true
                continue
            }
            if (className == entry) return true
        }
        return false
    }

    public companion object {
        public fun load(path: String): LeakWhitelist {
            return try {
                val text = readTextFile(path) ?: return LeakWhitelist(emptyList())
                val entries = mutableListOf<String>()
                // Lightweight parsing: only the quoted strings inside the "whitelist" array are
                // entries. Object keys (e.g. "whitelist", "detectDelayMs") are followed by ':' and
                // are skipped, so a key name can never be matched as a class name.
                var inArray = false
                var i = 0
                while (i < text.length) {
                    when (text[i]) {
                        '[' -> inArray = true
                        ']' -> inArray = false
                        '"' -> {
                            val end = text.indexOf('"', i + 1)
                            if (end < 0) break
                            if (inArray) {
                                entries.add(text.substring(i + 1, end))
                            }
                            i = end + 1
                            continue
                        }
                    }
                    i++
                }
                LeakWhitelist(entries.filter { it.isNotBlank() })
            } catch (_: Throwable) {
                LeakWhitelist(emptyList())
            }
        }

        private fun readTextFile(path: String): String? {
            val file = fopen(path, "rb") ?: return null
            try {
                val builder = StringBuilder()
                val buffer = ByteArray(8192)
                while (true) {
                    val n = buffer.usePinned { pinned ->
                        fread(pinned.addressOf(0), 1u, buffer.size.toULong(), file)
                    }
                    if (n <= 0uL) break
                    builder.append(buffer.decodeToString(0, n.toInt()))
                }
                return builder.toString()
            } finally {
                fclose(file)
            }
        }
    }
}

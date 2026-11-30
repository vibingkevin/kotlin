/*
 * Copyright (C) 2026 Huawei Device Co., Ltd.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package kotlin.dfx.logging

import co.touchlab.kermit.LogWriter
import co.touchlab.kermit.Logger
import co.touchlab.kermit.Severity
import dfxlog.KotlinDebugAgentEmitRuntimeLogTag
import dfxlog.KotlinDebugAgentGetPort
import dfxhilog.LOG_APP
import dfxhilog.LOG_DEBUG
import dfxhilog.LOG_ERROR
import dfxhilog.LOG_INFO
import dfxhilog.LOG_WARN
import dfxhilog.OH_LOG_Print
import kotlinx.cinterop.ExperimentalForeignApi

/**
 * DFX log ingestion entry point (console panel).
 *
 * Two independent [LogWriter]s rather than one dual-writing sink: Kermit owns the fan-out
 * (it iterates its writer list per event), so each sink stays single-purpose and can be
 * enabled or filtered on its own.
 *
 *  - Sink A: [HiLogWriter] — hilog, the platform log.
 *  - Sink B: [DfxWriter]   — the DFX collection entry `KotlinDebugAgentEmitRuntimeLogTag`,
 *                            which feeds the LogRingBuffer and reaches the Console panel
 *                            through the CDP `Log.entryAdded` event.
 *
 * Constraints:
 *  - Zero changes to the third-party library: only the public [LogWriter] hook is used.
 *  - Zero changes to the runtime: only existing C exports are consumed (Debug links
 *    debug_agent.bc; Release links the noop_debugAgent.bc empty implementation).
 *  - Thread safety: no shared mutable state; only C ABI calls.
 *  - Failure isolation: never throws, never blocks.
 */

/**
 * Sink B: forwards events to the DFX runtime over the C ABI.
 *
 * [isLoggable] suppresses the call entirely when no CDP server is listening, so a release
 * build with no debugger attached costs a single port read instead of a C call per log line.
 */
@OptIn(ExperimentalForeignApi::class)
public class DfxWriter(
    private val fallbackTag: String = DEFAULT_TAG,
) : LogWriter() {

    override fun isLoggable(tag: String, severity: Severity): Boolean = dfxDebugPort() >= 0

    override fun log(severity: Severity, message: String, tag: String, throwable: Throwable?) {
        val effectiveTag = tag.ifEmpty { fallbackTag }
        emitToDfx(toDfxLevel(severity), effectiveTag, withThrowable(message, throwable))
    }

    private fun emitToDfx(level: Int, tag: String, msg: String) {
        KotlinDebugAgentEmitRuntimeLogTag(level, tag, msg)
    }
}

/**
 * Sink A: writes to HarmonyOS HiLog (visible in DevEco Log by tag).
 *
 * Level mapping: Kermit's six severities fold onto hilog's five (Verbose/Debug share
 * LOG_DEBUG, Assert folds into LOG_ERROR). The `%{public}s` format is required — the default
 * `%{private}s` would redact the message body.
 */
@OptIn(ExperimentalForeignApi::class)
public class HiLogWriter(
    private val domain: UInt = DEFAULT_DOMAIN,
    private val tag: String = DEFAULT_TAG,
) : LogWriter() {

    override fun log(severity: Severity, message: String, tag: String, throwable: Throwable?) {
        val hilogLevel = when (severity) {
            Severity.Verbose -> LOG_DEBUG
            Severity.Debug -> LOG_DEBUG
            Severity.Info -> LOG_INFO
            Severity.Warn -> LOG_WARN
            Severity.Error -> LOG_ERROR
            Severity.Assert -> LOG_ERROR
        }
        val effectiveTag = tag.ifEmpty { this.tag }
        // %{public}s: print the full message (the default private would redact it)
        OH_LOG_Print(LOG_APP, hilogLevel, domain, effectiveTag, "%{public}s", withThrowable(message, throwable))
    }
}

/**
 * Kermit's [LogWriter] receives [throwable] separately and does not render it. Append the
 * stack trace so both sinks keep showing exception context.
 */
private fun withThrowable(message: String, throwable: Throwable?): String {
    if (throwable == null) return message
    return message + "\n" + throwable.stackTraceToString()
}

/**
 * Initializes the unified logging facade. Call once at application startup.
 *
 * Kermit installs no writer automatically, so an explicit call is required. Without it the
 * global Logger keeps its default writer, which on OHOS is `CommonWriter` (plain println) —
 * so logs would still appear, but without hilog tags and without the DFX panel feed.
 *
 * Note on target support: Kermit publishes only `ohosArm64`. The `ohosX64` source set of this
 * module therefore does not compile against Kermit yet; the DFX log sinks are arm64-only until
 * the library publishes an x64 variant.
 *
 * @param isDebugBuild debug builds emit Debug and above; release builds emit Info and above.
 */
public fun initDfxLogging(isDebugBuild: Boolean = true) {
    Logger.setMinSeverity(if (isDebugBuild) Severity.Debug else Severity.Info)
    Logger.setLogWriters(DfxWriter(), HiLogWriter())
}

/**
 * DFX panel severity mapping: 1=error 2=warning 3=info 4=debug.
 *
 * Kermit has six severities; [Severity.Assert] is folded into the error bucket (1) — assert
 * denotes an invariant violation, which is at least as severe as an error.
 */
private fun toDfxLevel(severity: Severity): Int = when (severity) {
    Severity.Error, Severity.Assert -> 1
    Severity.Warn -> 2
    Severity.Info -> 3
    Severity.Verbose, Severity.Debug -> 4
}

/** HiLog domain. Must match the business-side logging convention. */
public const val DEFAULT_DOMAIN: UInt = 0xD002u

/** Fallback tag when the logger tag is empty. */
public const val DEFAULT_TAG: String = "kmp"

/** Diagnostics: query the actual CDP server listening port; returns -1 when not running. */
@OptIn(ExperimentalForeignApi::class)
public fun dfxDebugPort(): Int = try { KotlinDebugAgentGetPort() } catch (t: Throwable) { -1 }

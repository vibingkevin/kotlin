/*
 * Copyright (C) 2026 Eazytec. All rights reserved.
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

// REQUIRES_OHOS_API: 26
// WITH_PLATFORM_LIBS
// FREE_COMPILER_ARGS: -linker-option
// FREE_COMPILER_ARGS: --unresolved-symbols=ignore-all
import kotlin.test.*
import kotlinx.cinterop.*
import kotlin.experimental.ExperimentalNativeApi
import platform.ArkData.Preferences.*
import platform.ArkData.RDB.*
import platform.ArkUI.ArkUI_NativeModule.*
import platform.BasicServicesKit.OH_CommonEvent.*
import platform.ArkGraphics2D.Drawing.*
import platform.ArkGraphics2D.OH_NativeBuffer.*
import platform.PerformanceAnalysisKit.HiAppEvent.*
import platform.PerformanceAnalysisKit.HiLog.*
import platform.UniversalKeystoreKit.HuksKeyApi.*
import platform.UniversalKeystoreKit.HuksParamSetApi.*
import platform.UniversalKeystoreKit.HuksTypeApi.*
import platform.AVCodecKit.AVCapability.*
import platform.IPCKit.OHIPCParcel.*
import platform.NetworkKit.NetConnection.*
import platform.posix.memcpy
import platform.posix.memset
import platform.posix.usleep
import cnames.structs.*

// Top-level log buffer shared by the file-level CommonEvent staticCFunction callback.
private val commonEventCallbackLines = mutableListOf<String>()

@OptIn(ExperimentalForeignApi::class, ExperimentalNativeApi::class)
private val commonEventReceiveCallback =
    staticCFunction { data: CPointer<CommonEvent_RcvData>? ->
        if (data == null) {
            commonEventCallbackLines.add("[callback] CommonEvent rcvData=null")
            return@staticCFunction
        }
        try {
            commonEventCallbackLines.add("[callback] CommonEvent receive triggered")
            commonEventCallbackLines.add("  GetEventFromRcvData=${OH_CommonEvent_GetEventFromRcvData(data)?.toKString()}")
            commonEventCallbackLines.add("  GetBundleNameFromRcvData=${OH_CommonEvent_GetBundleNameFromRcvData(data)?.toKString()}")
            val para = OH_CommonEvent_GetParametersFromRcvData(data)
            commonEventCallbackLines.add("  GetParametersFromRcvData=${if (para != null) "non-null" else "null"}")
            if (para != null) {
                commonEventCallbackLines.add("  HasKey(longKey)=${OH_CommonEvent_HasKeyInParameters(para, "longKey")}")
                commonEventCallbackLines.add("  GetLong(longKey)=${OH_CommonEvent_GetLongFromParameters(para, "longKey", 0L)}")
                commonEventCallbackLines.add("  GetDouble(dKey)=${OH_CommonEvent_GetDoubleFromParameters(para, "dKey", 0.0)}")
                commonEventCallbackLines.add("  GetChar(cKey)=${OH_CommonEvent_GetCharFromParameters(para, "cKey", 'x'.code.toByte())}")
                commonEventCallbackLines.add("  GetBool(boolKey)=${OH_CommonEvent_GetBoolFromParameters(para, "boolKey", false)}")
            }
        } catch (t: Throwable) {
            commonEventCallbackLines.add("[callback] CommonEvent threw ${t::class.simpleName}: ${t.message}")
        }
    }

// Top-level log buffer shared by the file-level HiAppEvent staticCFunction callback.
private val hiAppEventCallbackLines = mutableListOf<String>()

@OptIn(ExperimentalForeignApi::class, ExperimentalNativeApi::class)
private val hiAppEventOnReceive =
    staticCFunction { domain: CPointer<ByteVar>?, _: CPointer<HiAppEvent_AppEventGroup>?, groupLen: UInt ->
        val d = domain?.toKString().orEmpty().ifBlank { "(empty)" }
        hiAppEventCallbackLines.add("[callback] HiAppEvent OnReceive domain=$d groupLen=$groupLen")
        Unit
    }

// Top-level log buffer shared by the file-level NetConnection staticCFunction callbacks.
private val netConnCallbackLines = mutableListOf<String>()

@OptIn(ExperimentalForeignApi::class, ExperimentalNativeApi::class)
private val netOnNetworkAvailable =
    staticCFunction { h: CPointer<NetConn_NetHandle>? ->
        val id = h?.pointed?.netId
        netConnCallbackLines.add("[callback] onNetworkAvailable netId=${id ?: "n/a"}")
        Unit
    }

@OptIn(ExperimentalForeignApi::class, ExperimentalNativeApi::class)
private val netOnNetCapabilitiesChange =
    staticCFunction { h: CPointer<NetConn_NetHandle>?, _: CPointer<NetConn_NetCapabilities>? ->
        val id = h?.pointed?.netId
        netConnCallbackLines.add("[callback] onNetCapabilitiesChange netId=${id ?: "n/a"}")
        Unit
    }

@OptIn(ExperimentalForeignApi::class, ExperimentalNativeApi::class)
private val netOnConnectionPropertiesChange =
    staticCFunction { h: CPointer<NetConn_NetHandle>?, _: CPointer<NetConn_ConnectionProperties>? ->
        val id = h?.pointed?.netId
        netConnCallbackLines.add("[callback] onConnetionProperties netId=${id ?: "n/a"}")
        Unit
    }

@OptIn(ExperimentalForeignApi::class, ExperimentalNativeApi::class)
private val netOnNetLost =
    staticCFunction { h: CPointer<NetConn_NetHandle>? ->
        val id = h?.pointed?.netId
        netConnCallbackLines.add("[callback] onNetLost netId=${id ?: "n/a"}")
        Unit
    }

private fun netOnNetUnavailableImpl() {
    netConnCallbackLines.add("[callback] onNetUnavailable")
}

@OptIn(ExperimentalForeignApi::class, ExperimentalNativeApi::class)
private val netOnNetUnavailable = staticCFunction(::netOnNetUnavailableImpl)

@OptIn(ExperimentalForeignApi::class, ExperimentalNativeApi::class)
private val netOnNetBlockStatusChange =
    staticCFunction { h: CPointer<NetConn_NetHandle>?, blocked: Boolean ->
        val id = h?.pointed?.netId
        netConnCallbackLines.add("[callback] onNetBlockStatusChange netId=${id ?: "n/a"} blocked=$blocked")
        Unit
    }

// Top-level log buffer shared by the file-level RDB staticCFunction callback.
private val rdbCorruptionCallbackLines = mutableListOf<String>()

@OptIn(ExperimentalForeignApi::class, ExperimentalNativeApi::class)
private val rdbCorruptedHandler =
    staticCFunction { ctx: COpaquePointer?, cfg: CPointer<OH_Rdb_ConfigV2>?, store: CPointer<OH_Rdb_Store>? ->
        rdbCorruptionCallbackLines.add("[callback] RdbCorruptedHandler triggered ctx=$ctx cfg=$cfg store=$store")
        Unit
    }

@OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
class GrammarTest {

    private fun logLine(message: String) {
        println("[stdout] GrammarTest $message")
    }

    @Test
    fun testArkDataCapiCallChain() {
        val databaseDir = "/data/storage/el2/database"
        val bundleName = "com.example.harmonyapp"
        val moduleName = "entry"

        // ---------- Preferences main flow ----------
        val option = OH_PreferencesOption_Create()
        logLine("OH_PreferencesOption_Create option=$option")
        assertNotNull(option)

        memScoped {
            val setNameRet = OH_PreferencesOption_SetFileName(option, "api26_pref_test")
            logLine("OH_PreferencesOption_SetFileName ret=$setNameRet")

            val errPref = alloc<IntVar>()
            val pref = OH_Preferences_Open(option, errPref.ptr)
            logLine("OH_Preferences_Open pref=$pref err=${errPref.value}")

            val value = OH_PreferencesValue_Create()
            logLine("OH_PreferencesValue_Create value=$value")
            if (value != null) {
                logLine("OH_PreferencesValue_SetBool ret=${OH_PreferencesValue_SetBool(value, true)}")
                logLine("OH_PreferencesValue_SetDouble ret=${OH_PreferencesValue_SetDouble(value, 1.0)}")
                logLine("OH_PreferencesValue_SetInt64 ret=${OH_PreferencesValue_SetInt64(value, 42L)}")
                val blob = allocArray<UByteVar>(3).apply {
                    this[0] = 1u
                    this[1] = 2u
                    this[2] = 3u
                }
                logLine("OH_PreferencesValue_SetBlob ret=${OH_PreferencesValue_SetBlob(value, blob, 3u)}")
                val outAddr = alloc<CPointerVar<UByteVar>>()
                val outCount = alloc<UIntVar>()
                logLine("OH_PreferencesValue_GetBlob ret=${OH_PreferencesValue_GetBlob(value, outAddr.ptr, outCount.ptr)}")
                OH_PreferencesValue_Destroy(value)
            }

            if (pref != null) {
                logLine("OH_Preferences_SetInt ret=${OH_Preferences_SetInt(pref, "key", 42)}")
                logLine("OH_Preferences_HasKey ret=${OH_Preferences_HasKey(pref, "key")}")
                logLine("OH_Preferences_RegisterMultiProcessDataObserver ret=${OH_Preferences_RegisterMultiProcessDataObserver(pref, null, null)}")
                val pairsVar = alloc<CPointerVar<OH_PreferencesPair>>()
                val countVar = alloc<UIntVar>()
                logLine("OH_Preferences_GetAll ret=${OH_Preferences_GetAll(pref, pairsVar.ptr, countVar.ptr)}")
                val pairs = pairsVar.value
                val count = countVar.value
                if (pairs != null && count > 0u) {
                    OH_PreferencesPair_Destroy(pairs, count)
                }
                OH_Preferences_Close(pref)
            }

            OH_PreferencesOption_Destroy(option)
        }

        // ---------- RDB Returning/Trans incremental flow ----------
        val cfg = OH_Rdb_CreateConfig()
        logLine("OH_Rdb_CreateConfig cfg=$cfg")
        assertNotNull(cfg)

        memScoped {
            OH_Rdb_SetDatabaseDir(cfg, databaseDir)
            OH_Rdb_SetStoreName(cfg, "Api26ArkData.db")
            OH_Rdb_SetEncrypted(cfg, false)
            OH_Rdb_SetSecurityLevel(cfg, S3.toInt())
            OH_Rdb_SetArea(cfg, RDB_SECURITY_AREA_EL2.toInt())
            OH_Rdb_SetBundleName(cfg, bundleName)
            OH_Rdb_SetModuleName(cfg, moduleName)

            val errRdb = alloc<IntVar>()
            val store = OH_Rdb_CreateOrOpen(cfg, errRdb.ptr)
            logLine("OH_Rdb_CreateOrOpen store=$store err=${errRdb.value}")

            if (store != null) {
                logLine("OH_Rdb_Execute ret=${OH_Rdb_Execute(store, "CREATE TABLE IF NOT EXISTS t(a INTEGER)")}")

                val opts = OH_RdbTrans_CreateOptions()
                if (opts != null) {
                    OH_RdbTransOption_SetType(opts, RDB_TRANS_IMMEDIATE)
                    val transVar = alloc<CPointerVar<OH_Rdb_Transaction>>()
                    logLine("OH_Rdb_CreateTransaction ret=${OH_Rdb_CreateTransaction(store, opts, transVar.ptr)}")
                    val trans = transVar.value
                    if (trans != null) {
                        val bucket = OH_Rdb_CreateValuesBucket()
                        bucket?.pointed?.putInt64?.let { put ->
                            put.invoke(bucket, "a".cstr.ptr, 1L)
                        }
                        val rows = OH_VBuckets_Create()
                        if (rows != null && bucket != null) {
                            OH_VBuckets_PutRow(rows, bucket)
                        }
                        val ctx = OH_RDB_CreateReturningContext()
                        if (ctx != null && rows != null) {
                            val retCols = allocArrayOf("rowid".cstr.ptr, "a".cstr.ptr)
                            OH_RDB_SetReturningFields(ctx, retCols, 2)
                            logLine("OH_RdbTrans_BatchInsertWithReturning ret=${OH_RdbTrans_BatchInsertWithReturning(trans, "t", rows, RDB_CONFLICT_NONE, ctx)}")
                            logLine("OH_RDB_GetChangedCount ret=${OH_RDB_GetChangedCount(ctx)}")
                        }
                        val pred = OH_Rdb_CreatePredicates("t")
                        val cols = allocArrayOf("a".cstr.ptr)
                        val cursor = OH_RdbTrans_QueryWithoutRowCount(trans, pred, cols, 1)
                        logLine("OH_RdbTrans_QueryWithoutRowCount cursor=$cursor")
                        cursor?.pointed?.destroy?.let { destroy -> destroy.invoke(cursor) }
                        pred?.pointed?.destroy?.let { destroy -> destroy.invoke(pred) }
                        logLine("OH_RdbTrans_Commit ret=${OH_RdbTrans_Commit(trans)}")
                        if (ctx != null) OH_RDB_DestroyReturningContext(ctx)
                        if (rows != null) OH_VBuckets_Destroy(rows)
                        bucket?.pointed?.destroy?.let { destroy -> destroy.invoke(bucket) }
                        OH_RdbTrans_Destroy(trans)
                    }
                    OH_RdbTrans_DestroyOptions(opts)
                }
                OH_Rdb_CloseStore(store)
            }
            OH_Rdb_DestroyConfig(cfg)
        }
        logLine("testArkDataCapiCallChain success")
    }

    @Test
    fun testArkUiCapiCallChain() {
        try {
            // BackgroundColorStyle
            val bgStyle = OH_ArkUI_BackgroundColorStyle_Create()
            logLine("OH_ArkUI_BackgroundColorStyle_Create bgStyle=$bgStyle")
            if (bgStyle != null) {
                logLine("OH_ArkUI_BackgroundColorStyle_SetRadius ret=${OH_ArkUI_BackgroundColorStyle_SetRadius(bgStyle, 2.0f, 2.0f, 2.0f, 2.0f)}")
                OH_ArkUI_BackgroundColorStyle_Destroy(bgStyle)
            }

            // ImageAttachment
            val imageAttach = OH_ArkUI_ImageAttachment_Create()
            logLine("OH_ArkUI_ImageAttachment_Create imageAttach=$imageAttach")
            if (imageAttach != null) {
                val margin = cValue<ArkUI_Margin> {
                    top = 4.0f
                    right = 8.0f
                    bottom = 4.0f
                    left = 8.0f
                }
                logLine("OH_ArkUI_ImageAttachment_SetMargin ret=${OH_ArkUI_ImageAttachment_SetMargin(imageAttach, margin)}")
                OH_ArkUI_ImageAttachment_Destroy(imageAttach)
            }

            // Matrix4 identity + combine
            val m1 = OH_ArkUI_Matrix4_CreateIdentity()
            val m2 = OH_ArkUI_Matrix4_CreateIdentity()
            logLine("OH_ArkUI_Matrix4_CreateIdentity m1=$m1 m2=$m2")
            if (m1 != null && m2 != null) {
                logLine("OH_ArkUI_Matrix4_Combine ret=${OH_ArkUI_Matrix4_Combine(m1, m2)}")
                logLine("OH_ArkUI_NativeModule_GetErrorMessage errMsg=${OH_ArkUI_NativeModule_GetErrorMessage()?.toKString()}")
            }
            m1?.let { OH_ArkUI_Matrix4_Dispose(it) }
            m2?.let { OH_ArkUI_Matrix4_Dispose(it) }

            // Matrix4RotationOptions
            val rotOpts = OH_ArkUI_Matrix4RotationOptions_Create()
            logLine("OH_ArkUI_Matrix4RotationOptions_Create rotOpts=$rotOpts")
            if (rotOpts != null) {
                logLine("OH_ArkUI_Matrix4RotationOptions_SetAngle ret=${OH_ArkUI_Matrix4RotationOptions_SetAngle(rotOpts, 45.0f)}")
            }

            // TextMarqueeOptions
            val marqueeOpts = OH_ArkUI_TextMarqueeOptions_Create()
            logLine("OH_ArkUI_TextMarqueeOptions_Create marqueeOpts=$marqueeOpts")
            if (marqueeOpts != null) {
                OH_ArkUI_TextMarqueeOptions_SetStep(marqueeOpts, 2.0f)
                OH_ArkUI_TextMarqueeOptions_SetFadeout(marqueeOpts, true)
                OH_ArkUI_TextMarqueeOptions_SetDelay(marqueeOpts, 1000)
                logLine("OH_ArkUI_TextMarqueeOptions_GetFadeout ret=${OH_ArkUI_TextMarqueeOptions_GetFadeout(marqueeOpts)}")
                logLine("OH_ArkUI_TextMarqueeOptions_GetStep ret=${OH_ArkUI_TextMarqueeOptions_GetStep(marqueeOpts)}")
            }

            // SelectedDragPreviewStyle
            val dragStyle = OH_ArkUI_SelectedDragPreviewStyle_Create()
            logLine("OH_ArkUI_SelectedDragPreviewStyle_Create dragStyle=$dragStyle")
            if (dragStyle != null) {
                OH_ArkUI_SelectedDragPreviewStyle_SetColor(dragStyle, 0xFF0000FFu)
                logLine("OH_ArkUI_SelectedDragPreviewStyle_GetColor ret=${OH_ArkUI_SelectedDragPreviewStyle_GetColor(dragStyle).toLong()}")
                OH_ArkUI_SelectedDragPreviewStyle_Dispose(dragStyle)
            }
            logLine("testArkUiCapiCallChain success")
        } catch (t: Throwable) {
            logLine("ArkUI call chain threw ${t::class.simpleName}: ${t.message}")
        }
    }

    @Test
    fun testCommonEventCapiCallChain() {
        try {
            val eventName = "my.app.test.custom_event"
            val bundle = "com.example.harmonyapp"

            memScoped {
                fun drainCommonEventCallbacks() {
                    commonEventCallbackLines.forEach { logLine(it) }
                    commonEventCallbackLines.clear()
                }

                val eventPtrSlots = allocArrayOf(eventName.cstr.ptr)
                val info = OH_CommonEvent_CreateSubscribeInfo(eventPtrSlots, 1)
                logLine("OH_CommonEvent_CreateSubscribeInfo info=$info")
                if (info != null) {
                    logLine("OH_CommonEvent_SetPublisherPermission ret=${OH_CommonEvent_SetPublisherPermission(info, "ohos.permission.GET_BUNDLE_INFO")}")
                    logLine("OH_CommonEvent_SetPublisherBundleName ret=${OH_CommonEvent_SetPublisherBundleName(info, bundle)}")

                    val sub = OH_CommonEvent_CreateSubscriber(info, commonEventReceiveCallback)
                    logLine("OH_CommonEvent_CreateSubscriber sub=$sub")
                    if (sub != null) {
                        logLine("OH_CommonEvent_Subscribe ret=${OH_CommonEvent_Subscribe(sub)}")
                        logLine("OH_CommonEvent_Publish ret=${OH_CommonEvent_Publish(eventName)}")
                        usleep(400_000u)
                        drainCommonEventCallbacks()

                        val params = OH_CommonEvent_CreateParameters()
                        logLine("OH_CommonEvent_CreateParameters params=$params")
                        if (params != null) {
                            logLine("OH_CommonEvent_SetDoubleToParameters ret=${OH_CommonEvent_SetDoubleToParameters(params, "dKey", 1.5)}")
                            logLine("OH_CommonEvent_SetLongToParameters ret=${OH_CommonEvent_SetLongToParameters(params, "longKey", 1L)}")
                            logLine("OH_CommonEvent_SetCharToParameters ret=${OH_CommonEvent_SetCharToParameters(params, "cKey", 'y'.code.toByte())}")
                            logLine("OH_CommonEvent_SetBoolToParameters ret=${OH_CommonEvent_SetBoolToParameters(params, "boolKey", true)}")

                            val pubInfo = OH_CommonEvent_CreatePublishInfo(true)
                            logLine("OH_CommonEvent_CreatePublishInfo pubInfo=$pubInfo")
                            if (pubInfo != null) {
                                logLine("OH_CommonEvent_SetPublishInfoParameters ret=${OH_CommonEvent_SetPublishInfoParameters(pubInfo, params)}")
                                logLine("OH_CommonEvent_PublishWithInfo ret=${OH_CommonEvent_PublishWithInfo(eventName, pubInfo)}")
                                usleep(400_000u)
                                drainCommonEventCallbacks()
                                OH_CommonEvent_DestroyPublishInfo(pubInfo)
                            }
                            OH_CommonEvent_DestroyParameters(params)
                        }

                        logLine("OH_CommonEvent_UnSubscribe ret=${OH_CommonEvent_UnSubscribe(sub)}")
                        OH_CommonEvent_DestroySubscriber(sub)
                    }
                    OH_CommonEvent_DestroySubscribeInfo(info)
                }
            }
            logLine("testCommonEventCapiCallChain success")
        } catch (t: Throwable) {
            logLine("CommonEvent call chain threw ${t::class.simpleName}: ${t.message}")
        }
    }

    @Test
    fun testDrawingCapiCallChain() {
        try {
            memScoped {
                // RoundRect
                val rect = OH_Drawing_RectCreate(0f, 0f, 100f, 80f)
                logLine("OH_Drawing_RectCreate rect=$rect")
                var roundRect: CPointer<OH_Drawing_RoundRect>? = null
                if (rect != null) {
                    roundRect = OH_Drawing_RoundRectCreate(rect, 8f, 8f)
                    logLine("OH_Drawing_RoundRectCreate roundRect=$roundRect")
                    if (roundRect != null) {
                        val radii = cValue<OH_Drawing_Point2D> { x = 16f; y = 20f }
                        OH_Drawing_RoundRectSetCorner(roundRect, OH_Drawing_CornerPos.CORNER_POS_TOP_LEFT, radii)
                        logLine("OH_Drawing_RoundRectSetCorner ok")
                        val corner = OH_Drawing_RoundRectGetCorner(roundRect, OH_Drawing_CornerPos.CORNER_POS_TOP_LEFT)
                        corner.useContents { logLine("OH_Drawing_RoundRectGetCorner x=$x y=$y") }
                    }
                }
                roundRect?.let { OH_Drawing_RoundRectDestroy(it) }
                rect?.let { OH_Drawing_RectDestroy(it) }

                // ColorFilter
                val matrix = FloatArray(20) { i -> if (i == 18) 1f else 0f }
                val colorFilter = matrix.usePinned { pinned ->
                    OH_Drawing_ColorFilterCreateMatrix(pinned.addressOf(0))
                }
                logLine("OH_Drawing_ColorFilterCreateMatrix colorFilter=$colorFilter")

                // Font + Path
                val font = OH_Drawing_FontCreate()
                val path = OH_Drawing_PathCreate()
                logLine("OH_Drawing_FontCreate font=$font")
                logLine("OH_Drawing_PathCreate path=$path")
                if (font != null && path != null) {
                    logLine("OH_Drawing_FontGetPathForGlyph ret=${OH_Drawing_FontGetPathForGlyph(font, 32.toUShort(), path)}")
                }
                path?.let { OH_Drawing_PathDestroy(it) }
                font?.let { OH_Drawing_FontDestroy(it) }
                colorFilter?.let { OH_Drawing_ColorFilterDestroy(it) }

                // FontMgr
                val fontMgr = OH_Drawing_FontMgrCreate()
                logLine("OH_Drawing_FontMgrCreate fontMgr=$fontMgr")
                if (fontMgr != null) {
                    val cnt = OH_Drawing_FontMgrGetFamilyCount(fontMgr)
                    logLine("OH_Drawing_FontMgrGetFamilyCount cnt=$cnt")
                    if (cnt > 0) {
                        val namePtr = OH_Drawing_FontMgrGetFamilyName(fontMgr, 0)
                        logLine("OH_Drawing_FontMgrGetFamilyName name=${namePtr?.toKString()}")
                        namePtr?.let { OH_Drawing_FontMgrDestroyFamilyName(it) }
                    }
                }
                fontMgr?.let { OH_Drawing_FontMgrDestroy(it) }

                // TextStyle
                val textStyle = OH_Drawing_CreateTextStyle()
                logLine("OH_Drawing_CreateTextStyle textStyle=$textStyle")
                if (textStyle != null) {
                    val familyPtrArr = allocArrayOf("sans-serif".cstr.ptr, "serif".cstr.ptr)
                    OH_Drawing_SetTextStyleFontFamilies(textStyle, 2, familyPtrArr)
                    val famCount = alloc<ULongVar>()
                    val famPtr = OH_Drawing_TextStyleGetFontFamilies(textStyle, famCount.ptr)
                    logLine("OH_Drawing_TextStyleGetFontFamilies famPtr=$famPtr count=${famCount.value}")
                    OH_Drawing_DestroyTextStyle(textStyle)
                }

                // Bitmap
                val bitmap = OH_Drawing_BitmapCreate()
                logLine("OH_Drawing_BitmapCreate bitmap=$bitmap")
                if (bitmap != null) {
                    val fmt = alloc<OH_Drawing_BitmapFormat>()
                    fmt.colorFormat = OH_Drawing_ColorFormat.COLOR_FORMAT_RGBA_8888
                    fmt.alphaFormat = OH_Drawing_AlphaFormat.ALPHA_FORMAT_PREMUL
                    OH_Drawing_BitmapBuild(bitmap, 64u, 48u, fmt.ptr)
                    logLine("OH_Drawing_BitmapGetWidth width=${OH_Drawing_BitmapGetWidth(bitmap)}")
                    OH_Drawing_BitmapDestroy(bitmap)
                }

                // FontCollection/Typography needs C++ Drawing stack and system font paths; kexe bare process may std::bad_cast — cover in HAP
                logLine("OH_Drawing_RegisterFont/Typography skipped on kexe")
            }
            logLine("testDrawingCapiCallChain success")
        } catch (t: Throwable) {
            logLine("Drawing call chain threw ${t::class.simpleName}: ${t.message}")
        }
    }

    @Test
    fun testDrawingApi26CapiCallChain() {
        try {
            memScoped {
                val typoStyle = OH_Drawing_CreateTypographyStyle()
                logLine("OH_Drawing_CreateTypographyStyle typoStyle=$typoStyle")
                val globalFc = OH_Drawing_GetFontCollectionGlobalInstance()
                logLine("OH_Drawing_GetFontCollectionGlobalInstance globalFc=$globalFc")
                var typoHandler: CPointer<OH_Drawing_TypographyCreate>? = null
                var typography: CPointer<OH_Drawing_Typography>? = null
                if (typoStyle != null) {
                    typoHandler = OH_Drawing_CreateTypographyHandler(typoStyle, globalFc)
                    logLine("OH_Drawing_CreateTypographyHandler typoHandler=$typoHandler")
                }
                if (typoHandler != null) {
                    val textStyle = OH_Drawing_CreateTextStyle()
                    if (textStyle != null) {
                        OH_Drawing_TypographyHandlerPushTextStyle(typoHandler, textStyle)
                        OH_Drawing_TypographyHandlerAddText(typoHandler, "API26 Drawing smoke")
                        OH_Drawing_TypographyHandlerPopTextStyle(typoHandler)
                        OH_Drawing_DestroyTextStyle(textStyle)
                    }
                    typography = OH_Drawing_CreateTypography(typoHandler)
                    logLine("OH_Drawing_CreateTypography typography=$typography")
                }
                if (typography != null) {
                    val constraints = cValue<OH_Drawing_RectSize> {
                        width = 320.0
                        height = 480.0
                    }
                    val arrayVar = alloc<CPointerVar<OH_Drawing_Array>>()
                    val sizeVar = alloc<ULongVar>()
                    val layoutSize = OH_Drawing_TypographyLayoutWithConstraintsWithBuffer(typography, constraints, arrayVar.ptr, sizeVar.ptr)
                    logLine("OH_Drawing_TypographyLayoutWithConstraintsWithBuffer layoutSize=$layoutSize size=${sizeVar.value}")
                    layoutSize?.useContents {
                        logLine("OH_Drawing_TypographyLayoutWithConstraintsWithBuffer result width=$width height=$height")
                    }
                }
                typography?.let { OH_Drawing_DestroyTypography(it) }
                typoHandler?.let { OH_Drawing_DestroyTypographyHandler(it) }
                typoStyle?.let { OH_Drawing_DestroyTypographyStyle(it) }

                // NativeBuffer
                val config = cValue<OH_NativeBuffer_Config> {
                    width = 64
                    height = 64
                    format = 12
                    usage = NATIVEBUFFER_USAGE_CPU_READ.toInt()
                    stride = 64 * 4
                }
                val isSupported = alloc<BooleanVar>()
                val rc = OH_NativeBuffer_IsSupported(config, isSupported.ptr)
                logLine("OH_NativeBuffer_IsSupported rc=$rc isSupported=${isSupported.value}")
            }
            logLine("testDrawingApi26CapiCallChain success")
        } catch (t: Throwable) {
            logLine("DrawingApi26 call chain threw ${t::class.simpleName}: ${t.message}")
        }
    }

    @Test
    fun testHiAppEventCapiCallChain() {
        try {
            hiAppEventCallbackLines.clear()
            memScoped {
                var plist = OH_HiAppEvent_CreateParamList()
                logLine("OH_HiAppEvent_CreateParamList plist=$plist")
                if (plist != null) {
                    plist = OH_HiAppEvent_AddInt8Param(plist, PARAM_USER_ID, (-42).toByte())
                    logLine("OH_HiAppEvent_AddInt8Param plist=$plist")
                    plist = OH_HiAppEvent_AddInt16Param(plist, "kmp_sample_i16", 32000)
                    logLine("OH_HiAppEvent_AddInt16Param plist=$plist")
                    plist = OH_HiAppEvent_AddFloatParam(plist, "kmp_sample_float", 2.718281828f)
                    logLine("OH_HiAppEvent_AddFloatParam plist=$plist")

                    val watcher = OH_HiAppEvent_CreateWatcher("kmp_hiappevent_smoke_watcher")
                    logLine("OH_HiAppEvent_CreateWatcher watcher=$watcher")
                    if (watcher != null) {
                        logLine("OH_HiAppEvent_SetWatcherOnReceive ret=${OH_HiAppEvent_SetWatcherOnReceive(watcher, hiAppEventOnReceive)}")
                        val crashNamePtr = EVENT_APP_CRASH.cstr.getPointer(this@memScoped)
                        val namesArr = allocArrayOf(crashNamePtr)
                        logLine("OH_HiAppEvent_SetAppEventFilter ret=${OH_HiAppEvent_SetAppEventFilter(watcher, DOMAIN_OS, 0x01u.toUByte(), namesArr, 1)}")
                        logLine("OH_HiAppEvent_AddWatcher ret=${OH_HiAppEvent_AddWatcher(watcher)}")

                        logLine("OH_HiAppEvent_Write ret=${OH_HiAppEvent_Write(DOMAIN_OS, EVENT_APP_CRASH, 1u, plist)}")
                        usleep(300_000u)
                        hiAppEventCallbackLines.forEach { logLine(it) }
                        hiAppEventCallbackLines.clear()

                        OH_HiAppEvent_DestroyParamList(plist)
                        logLine("OH_HiAppEvent_DestroyParamList ok")
                        logLine("OH_HiAppEvent_RemoveWatcher ret=${OH_HiAppEvent_RemoveWatcher(watcher)}")
                        OH_HiAppEvent_DestroyWatcher(watcher)
                    } else {
                        OH_HiAppEvent_DestroyParamList(plist)
                    }
                }
            }
            logLine("testHiAppEventCapiCallChain success")
        } catch (t: Throwable) {
            logLine("HiAppEvent call chain threw ${t::class.simpleName}: ${t.message}")
        }
    }

    @Test
    fun testHiLogCapiCallChain() {
        try {
            val ret = OH_LOG_Print(LOG_APP, LOG_INFO, 0u, "tag", "a=%{public}d b=%{public}d", 7, 42)
            logLine("OH_LOG_Print ret=$ret")
            logLine("testHiLogCapiCallChain success")
        } catch (t: Throwable) {
            logLine("HiLog call chain threw ${t::class.simpleName}: ${t.message}")
        }
    }

    @Test
    fun testHuksKeyApiCapiCallChain() {
        try {
            memScoped {
                // GetSdkVersion
                val sdkBuf = ByteArray(64)
                sdkBuf.usePinned { pinned ->
                    val versionBlob = alloc<OH_Huks_Blob>()
                    versionBlob.size = 64u
                    versionBlob.data = pinned.addressOf(0).reinterpret<UByteVar>()
                    val result = OH_Huks_GetSdkVersion(versionBlob.ptr)
                    result.useContents { logLine("OH_Huks_GetSdkVersion errorCode=$errorCode") }
                }

                // InitParamSet
                val paramSetVar = alloc<CPointerVar<OH_Huks_ParamSet>>()
                paramSetVar.value = null
                val initResult = OH_Huks_InitParamSet(paramSetVar.ptr)
                initResult.useContents { logLine("OH_Huks_InitParamSet errorCode=$errorCode") }
                val paramSet = paramSetVar.value
                logLine("OH_Huks_InitParamSet paramSet=$paramSet")

                if (paramSet != null) {
                    // AddParams
                    val huksParams = alloc<OH_Huks_Param>()
                    huksParams.tag = OH_HUKS_TAG_ALGORITHM
                    huksParams.uint32Param = OH_HUKS_ALG_RSA
                    val addResult = OH_Huks_AddParams(paramSet, huksParams.ptr, 1u)
                    addResult.useContents { logLine("OH_Huks_AddParams errorCode=$errorCode") }
                }

                // FreeParamSet
                OH_Huks_FreeParamSet(paramSetVar.ptr)
                logLine("OH_Huks_FreeParamSet ok")
            }
            logLine("testHuksKeyApiCapiCallChain success")
        } catch (t: Throwable) {
            logLine("HuksKeyApi call chain threw ${t::class.simpleName}: ${t.message}")
        }
    }

    @Test
    fun testIpcAvCodecCapiCallChain() {
        try {
            memScoped {
                // IPC Parcel Create
                val parcel = OH_IPCParcel_Create()
                logLine("OH_IPCParcel_Create parcel=$parcel")

                // AVCodec GetCapabilityList
                val capCount = alloc<UIntVar>()
                var caps: CPointer<CPointerVarOf<CPointer<OH_AVCapability>>>? = null
                var usedLabel = "VIDEO_ENCODER"
                val codecCandidates = listOf(
                    "VIDEO_ENCODER" to OH_AVCODEC_TYPE_VIDEO_ENCODER,
                    "VIDEO_DECODER" to OH_AVCODEC_TYPE_VIDEO_DECODER,
                    "AUDIO_ENCODER" to OH_AVCODEC_TYPE_AUDIO_ENCODER,
                    "AUDIO_DECODER" to OH_AVCODEC_TYPE_AUDIO_DECODER,
                )
                for ((label, type) in codecCandidates) {
                    capCount.value = 0u
                    val result = OH_AVCodec_GetCapabilityList(type, capCount.ptr)
                    if (result != null && capCount.value > 0u) {
                        caps = result
                        usedLabel = label
                        break
                    }
                    if (caps == null) {
                        caps = result
                        usedLabel = label
                    }
                }
                logLine("OH_AVCodec_GetCapabilityList caps=$caps count=${capCount.value} type=$usedLabel")

                if (caps != null && capCount.value > 0u) {
                    val mime = OH_AVCapability_GetMimeType(caps[0])
                    logLine("OH_AVCapability_GetMimeType mime=${mime?.toKString()}")
                }

                // IPC Parcel Write
                if (parcel != null) {
                    logLine("OH_IPCParcel_WriteUint16 ret=${OH_IPCParcel_WriteUint16(parcel, 42u)}")
                    logLine("OH_IPCParcel_WriteUint8 ret=${OH_IPCParcel_WriteUint8(parcel, 1u)}")
                    OH_IPCParcel_Destroy(parcel)
                }
            }
            logLine("testIpcAvCodecCapiCallChain success")
        } catch (t: Throwable) {
            logLine("IpcAvCodec call chain threw ${t::class.simpleName}: ${t.message}")
        }
    }

    @Test
    fun testNetConnectionCapiCallChain() {
        try {
            memScoped {
                val proxyRead = alloc<NetConn_HttpProxy>()
                memset(proxyRead.ptr, 0, sizeOf<NetConn_HttpProxy>().toULong())
                logLine("OH_NetConn_GetDefaultHttpProxy ret=${OH_NetConn_GetDefaultHttpProxy(proxyRead.ptr)}")

                val destHost = "223.5.5.5"
                val destBuf = allocArray<ByteVar>(256)
                memset(destBuf, 0, 256uL)
                destHost.encodeToByteArray().usePinned { pin ->
                    memcpy(destBuf, pin.addressOf(0), destHost.length.toULong())
                    destBuf[destHost.length] = 0
                }
                val probeInfo = alloc<NetConn_ProbeResultInfo>()
                memset(probeInfo.ptr, 0, sizeOf<NetConn_ProbeResultInfo>().toULong())
                logLine("OH_NetConn_QueryProbeResult ret=${OH_NetConn_QueryProbeResult(destBuf, 3, probeInfo.ptr)}")

                val proxySet = alloc<NetConn_HttpProxy>()
                memset(proxySet.ptr, 0, sizeOf<NetConn_HttpProxy>().toULong())
                val host = "192.168.0.1"
                host.encodeToByteArray().usePinned { pin ->
                    memcpy(proxySet.ptr.reinterpret<ByteVar>(), pin.addressOf(0), host.length.toULong())
                }
                proxySet.port = 8888u
                proxySet.exclusionListSize = 0
                logLine("OH_NetConn_SetAppHttpProxy ret=${OH_NetConn_SetAppHttpProxy(proxySet.ptr)}")

                netConnCallbackLines.clear()
                val cb = alloc<NetConn_NetConnCallback>()
                cb.onNetworkAvailable = netOnNetworkAvailable
                cb.onNetCapabilitiesChange = netOnNetCapabilitiesChange
                cb.onConnetionProperties = netOnConnectionPropertiesChange
                cb.onNetLost = netOnNetLost
                cb.onNetUnavailable = netOnNetUnavailable
                cb.onNetBlockStatusChange = netOnNetBlockStatusChange

                val callbackIdVar = alloc<UIntVar>()
                callbackIdVar.value = 0u
                logLine("OH_NetConn_RegisterDefaultNetConnCallback ret=${OH_NetConn_RegisterDefaultNetConnCallback(cb.ptr, callbackIdVar.ptr)}")
                usleep(500_000u)
                netConnCallbackLines.forEach { logLine(it) }
                netConnCallbackLines.clear()

                logLine("OH_NetConn_UnregisterNetConnCallback ret=${OH_NetConn_UnregisterNetConnCallback(callbackIdVar.value)}")
            }
            logLine("testNetConnectionCapiCallChain success")
        } catch (t: Throwable) {
            logLine("NetConnection call chain threw ${t::class.simpleName}: ${t.message}")
        }
    }

    @Test
    fun testRdbCapiCallChain() {
        try {
            val dir = "/data/storage/el3/database"
            val bundle = "com.samples.rdbstore"
            val module = "entry"

            fun setupConfig(cfg: CPointer<OH_Rdb_ConfigV2>, dbFile: String) {
                OH_Rdb_SetDatabaseDir(cfg, dir)
                OH_Rdb_SetArea(cfg, RDB_SECURITY_AREA_EL3.toInt())
                OH_Rdb_SetStoreName(cfg, dbFile)
                OH_Rdb_SetBundleName(cfg, bundle)
                OH_Rdb_SetModuleName(cfg, module)
                OH_Rdb_SetEncrypted(cfg, false)
                OH_Rdb_SetSecurityLevel(cfg, S3.toInt())
                OH_Rdb_SetDbType(cfg, RDB_SQLITE.toInt())
            }

            memScoped {
                // Scenario 1: main flow
                val cfg1 = OH_Rdb_CreateConfig()
                logLine("OH_Rdb_CreateConfig cfg1=$cfg1")
                if (cfg1 != null) {
                    setupConfig(cfg1, "RdbScene1.db")
                    val err1 = alloc<IntVar>()
                    val store1 = OH_Rdb_CreateOrOpen(cfg1, err1.ptr)
                    logLine("OH_Rdb_CreateOrOpen store1=$store1 err=${err1.value}")
                    if (store1 != null) {
                        logLine("OH_Rdb_Execute ret=${OH_Rdb_Execute(store1, "CREATE TABLE IF NOT EXISTS t(id INTEGER PRIMARY KEY, col INTEGER)")}")
                        val bucket = OH_Rdb_CreateValuesBucket()
                        if (bucket != null) {
                            val floatArr = allocArrayOf(1.0f)
                            logLine("OH_VBucket_PutFloatVector ret=${OH_VBucket_PutFloatVector(bucket, "col", floatArr, 1uL)}")
                            bucket.pointed.putInt64?.let { put -> logLine("OH_VBucket.putInt64 ret=${put.invoke(bucket, "col".cstr.ptr, 1L)}") }
                        }
                        val pred = OH_Rdb_CreatePredicates("t")
                        if (bucket != null) {
                            logLine("OH_Rdb_Insert ret=${OH_Rdb_Insert(store1, "t", bucket)}")
                        }
                        if (pred != null) {
                            val cols = allocArrayOf("col".cstr.ptr)
                            val cursor = OH_Rdb_Query(store1, pred, cols, 1)
                            logLine("OH_Rdb_Query cursor=$cursor")
                            cursor?.pointed?.destroy?.let { destroy -> destroy.invoke(cursor) }
                        }
                        bucket?.pointed?.destroy?.let { destroy -> destroy.invoke(bucket) }
                        pred?.pointed?.destroy?.let { destroy -> destroy.invoke(pred) }
                        logLine("OH_Rdb_CloseStore ret=${OH_Rdb_CloseStore(store1)}")
                    }
                    logLine("OH_Rdb_DestroyConfig ret=${OH_Rdb_DestroyConfig(cfg1)}")
                }

                usleep(100_000u)

                // Scenario 2: transaction + crypto + corrupted handler
                val cfg2 = OH_Rdb_CreateConfig()
                logLine("OH_Rdb_CreateConfig cfg2=$cfg2")
                if (cfg2 != null) {
                    setupConfig(cfg2, "RdbScene2.db")
                    val err2 = alloc<IntVar>()
                    val store2 = OH_Rdb_CreateOrOpen(cfg2, err2.ptr)
                    logLine("OH_Rdb_CreateOrOpen store2=$store2 err=${err2.value}")
                    if (store2 != null) {
                        logLine("OH_Rdb_Execute ret=${OH_Rdb_Execute(store2, "CREATE TABLE IF NOT EXISTS t(id INTEGER PRIMARY KEY, col INTEGER)")}")
                        val opts = OH_RdbTrans_CreateOptions()
                        if (opts != null) {
                            logLine("OH_RdbTransOption_SetType ret=${OH_RdbTransOption_SetType(opts, RDB_TRANS_IMMEDIATE)}")
                            val transVar = alloc<CPointerVar<OH_Rdb_Transaction>>()
                            logLine("OH_Rdb_CreateTransaction ret=${OH_Rdb_CreateTransaction(store2, opts, transVar.ptr)}")
                            val trans = transVar.value
                            if (trans != null) {
                                val valueObj = OH_Rdb_CreateValueObject()
                                val pred2 = OH_Rdb_CreatePredicates("t")
                                if (valueObj != null && pred2 != null) {
                                    val v = alloc<LongVar>().apply { value = 42L }
                                    valueObj.pointed.putInt64?.let { put -> logLine("OH_Rdb_ValueObject.putInt64 ret=${put.invoke(valueObj, v.ptr, 1u)}") }
                                    pred2.pointed.equalTo?.let { fn -> logLine("OH_Predicates.equalTo ret=${fn.invoke(pred2, "col".cstr.ptr, valueObj)}") }
                                    pred2.pointed.orderBy?.let { fn -> logLine("OH_Predicates.orderBy ret=${fn.invoke(pred2, "col".cstr.ptr, ASC.toUInt())}") }
                                    pred2.pointed.limit?.let { fn -> logLine("OH_Predicates.limit ret=${fn.invoke(pred2, 10u)}") }
                                    val colArr = allocArrayOf("col".cstr.ptr)
                                    val transCursor = OH_RdbTrans_Query(trans, pred2, colArr, 1)
                                    logLine("OH_RdbTrans_Query transCursor=$transCursor")
                                    transCursor?.pointed?.destroy?.let { destroy -> destroy.invoke(transCursor) }
                                    valueObj.pointed.destroy?.let { destroy -> destroy.invoke(valueObj) }
                                    pred2.pointed.destroy?.let { destroy -> destroy.invoke(pred2) }
                                }
                                OH_RdbTrans_Destroy(trans)
                                logLine("OH_RdbTrans_Destroy ok")
                            }
                            logLine("OH_RdbTrans_DestroyOptions ret=${OH_RdbTrans_DestroyOptions(opts)}")
                        }
                        val crypto = OH_Rdb_CreateCryptoParam()
                        if (crypto != null) {
                            logLine("OH_Crypto_SetIteration ret=${OH_Crypto_SetIteration(crypto, 100L)}")
                            val cfgTmp = OH_Rdb_CreateConfig()
                            if (cfgTmp != null) {
                                setupConfig(cfgTmp, "RdbScene2_crypto_tmp.db")
                                logLine("OH_Rdb_SetCryptoParam ret=${OH_Rdb_SetCryptoParam(cfgTmp, crypto)}")
                                logLine("OH_Rdb_DestroyConfig ret=${OH_Rdb_DestroyConfig(cfgTmp)}")
                            }
                            logLine("OH_Rdb_DestroyCryptoParam ret=${OH_Rdb_DestroyCryptoParam(crypto)}")
                        }
                        logLine("OH_Rdb_RegisterCorruptedHandler ret=${OH_Rdb_RegisterCorruptedHandler(cfg2, store2, rdbCorruptedHandler)}")
                        logLine("OH_Rdb_UnregisterCorruptedHandler ret=${OH_Rdb_UnregisterCorruptedHandler(cfg2, store2, rdbCorruptedHandler)}")
                        logLine("OH_Rdb_CloseStore ret=${OH_Rdb_CloseStore(store2)}")
                    }
                    logLine("OH_Rdb_DestroyConfig ret=${OH_Rdb_DestroyConfig(cfg2)}")
                }
            }
            logLine("testRdbCapiCallChain success")
        } catch (t: Throwable) {
            logLine("RDB call chain threw ${t::class.simpleName}: ${t.message}")
        }
    }
}

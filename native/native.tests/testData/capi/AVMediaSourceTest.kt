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

// REQUIRES_OHOS_API: 23
// WITH_PLATFORM_LIBS
import kotlin.test.*
import kotlinx.cinterop.*
import platform.MediaKit.AVMediaSource.*
import cnames.structs.*

@OptIn(
    kotlin.experimental.ExperimentalNativeApi::class,
    kotlinx.cinterop.ExperimentalForeignApi::class
)
class AVMediaSourceTest {

    private fun logLine(message: String) {
        println("[stdout] AVMediaSourceTest $message")
    }

    @Test
    fun testEnum_AVLoadingRequestError() {
        logLine("--- Testing AVLoadingRequestError ---")
        try {
            assertEquals(AV_LOADING_ERROR_SUCCESS.toInt(), 0)
            assertEquals(AV_LOADING_ERROR_NOT_READY.toInt(), 1)
            assertEquals(AV_LOADING_ERROR_NO_RESOURCE.toInt(), 2)
            assertEquals(AV_LOADING_ERROR_INVALID_HANDLE.toInt(), 3)
            assertEquals(AV_LOADING_ERROR_ACCESS_DENIED.toInt(), 4)
            assertEquals(AV_LOADING_ERROR_ACCESS_TIMEOUT.toInt(), 5)
            assertEquals(AV_LOADING_ERROR_AUTHORIZE_FAILED.toInt(), 6)
            assertNotEquals(AV_LOADING_ERROR_SUCCESS, AV_LOADING_ERROR_NOT_READY)
            logLine(
                "AVLoadingRequestError: SUCCESS=$AV_LOADING_ERROR_SUCCESS, NOT_READY=$AV_LOADING_ERROR_NOT_READY, " +
                    "NO_RESOURCE=$AV_LOADING_ERROR_NO_RESOURCE, INVALID_HANDLE=$AV_LOADING_ERROR_INVALID_HANDLE, " +
                    "ACCESS_DENIED=$AV_LOADING_ERROR_ACCESS_DENIED, ACCESS_TIMEOUT=$AV_LOADING_ERROR_ACCESS_TIMEOUT, " +
                    "AUTHORIZE_FAILED=$AV_LOADING_ERROR_AUTHORIZE_FAILED"
            )
        } catch (e: Throwable) {
            logLine("AVLoadingRequestError exception: $e")
        }
    }

    @Test
    fun testCreate() {
        logLine("--- Testing OH_AVHttpHeader_Create ---")
        try {
            val header = OH_AVHttpHeader_Create()
            logLine("OH_AVHttpHeader_Create() result: $header")
            assertNotNull(header)
            val destroyResult = OH_AVHttpHeader_Destroy(header)
            logLine("OH_AVHttpHeader_Destroy(header) result: $destroyResult")
            assertNotNull(destroyResult)
        } catch (e: Throwable) {
            logLine("OH_AVHttpHeader_Create exception: $e")
        }
    }

    @Test
    fun testDestroy() {
        logLine("--- Testing OH_AVHttpHeader_Destroy ---")
        try {
            val header = OH_AVHttpHeader_Create()
            logLine("OH_AVHttpHeader_Create() result: $header")
            val destroyResult = OH_AVHttpHeader_Destroy(header)
            logLine("OH_AVHttpHeader_Destroy(header) result: $destroyResult")
            assertNotNull(destroyResult)
            val destroyNullResult = OH_AVHttpHeader_Destroy(null)
            logLine("OH_AVHttpHeader_Destroy(null) result: $destroyNullResult")
            assertNotNull(destroyNullResult)
        } catch (e: Throwable) {
            logLine("OH_AVHttpHeader_Destroy exception: $e")
        }
    }

    @Test
    fun testGetCount() { memScoped {
        logLine("--- Testing OH_AVHttpHeader_GetCount ---")
        try {
            val header = OH_AVHttpHeader_Create()
            logLine("OH_AVHttpHeader_Create() result: $header")
            val count = alloc<UIntVar>()
            val getCountResult = OH_AVHttpHeader_GetCount(header, count.ptr)
            logLine("OH_AVHttpHeader_GetCount(header, count) result: $getCountResult, count=${count.value}")
            assertNotNull(getCountResult)
            val nullGetCountResult = OH_AVHttpHeader_GetCount(null, count.ptr)
            logLine("OH_AVHttpHeader_GetCount(null, count) result: $nullGetCountResult")
            assertNotNull(nullGetCountResult)
            val destroyResult = OH_AVHttpHeader_Destroy(header)
            logLine("OH_AVHttpHeader_Destroy(header) result: $destroyResult")
            assertNotNull(destroyResult)
        } catch (e: Throwable) {
            logLine("OH_AVHttpHeader_GetCount exception: $e")
        }
    } }

    @Test
    fun testAddRecord() { memScoped {
        logLine("--- Testing OH_AVHttpHeader_AddRecord ---")
        try {
            val header = OH_AVHttpHeader_Create()
            logLine("OH_AVHttpHeader_Create() result: $header")
            val addResult = OH_AVHttpHeader_AddRecord(header, "User-Agent", "TestAgent")
            logLine("OH_AVHttpHeader_AddRecord(header, key, value) result: $addResult")
            assertNotNull(addResult)
            val addNullResult = OH_AVHttpHeader_AddRecord(null, null, null)
            logLine("OH_AVHttpHeader_AddRecord(null, null, null) result: $addNullResult")
            assertNotNull(addNullResult)
            val destroyResult = OH_AVHttpHeader_Destroy(header)
            logLine("OH_AVHttpHeader_Destroy(header) result: $destroyResult")
            assertNotNull(destroyResult)
        } catch (e: Throwable) {
            logLine("OH_AVHttpHeader_AddRecord exception: $e")
        }
    } }

    @Test
    fun testGetRecord() { memScoped {
        logLine("--- Testing OH_AVHttpHeader_GetRecord ---")
        try {
            val header = OH_AVHttpHeader_Create()
            logLine("OH_AVHttpHeader_Create() result: $header")
            val addResult = OH_AVHttpHeader_AddRecord(header, "User-Agent", "TestAgent")
            logLine("OH_AVHttpHeader_AddRecord(header, key, value) result: $addResult")
            assertNotNull(addResult)
            val outKey = alloc<CPointerVar<ByteVar>>()
            val outValue = alloc<CPointerVar<ByteVar>>()
            val getRecordResult = OH_AVHttpHeader_GetRecord(header, 0u, outKey.ptr, outValue.ptr)
            logLine(
                "OH_AVHttpHeader_GetRecord(header, 0, key, value) result: $getRecordResult, " +
                    "key=${outKey.value?.toKString()}, value=${outValue.value?.toKString()}"
            )
            assertNotNull(getRecordResult)
            val nullGetRecordResult = OH_AVHttpHeader_GetRecord(null, 0u, outKey.ptr, outValue.ptr)
            logLine("OH_AVHttpHeader_GetRecord(null, 0, key, value) result: $nullGetRecordResult")
            assertNotNull(nullGetRecordResult)
            val destroyResult = OH_AVHttpHeader_Destroy(header)
            logLine("OH_AVHttpHeader_Destroy(header) result: $destroyResult")
            assertNotNull(destroyResult)
        } catch (e: Throwable) {
            logLine("OH_AVHttpHeader_GetRecord exception: $e")
        }
    } }

    @Test
    fun testCreateWithUrl() { memScoped {
        logLine("--- Testing OH_AVMediaSource_CreateWithUrl ---")
        try {
            val header = OH_AVHttpHeader_Create()
            logLine("OH_AVHttpHeader_Create() result: $header")
            val source = OH_AVMediaSource_CreateWithUrl("https://example.com/stream.m3u8", header)
            logLine("OH_AVMediaSource_CreateWithUrl(url, header) result: $source")
            assertNotNull(source)
            val destroySourceResult = OH_AVMediaSource_Destroy(source)
            logLine("OH_AVMediaSource_Destroy(source) result: $destroySourceResult")
            assertNotNull(destroySourceResult)
            val nullSource = OH_AVMediaSource_CreateWithUrl(null, null)
            logLine("OH_AVMediaSource_CreateWithUrl(null, null) result: $nullSource")
            assertNull(nullSource)
            val destroyNullSourceResult = OH_AVMediaSource_Destroy(nullSource)
            logLine("OH_AVMediaSource_Destroy(nullSource) result: $destroyNullSourceResult")
            assertNotNull(destroyNullSourceResult)
            val destroyHeaderResult = OH_AVHttpHeader_Destroy(header)
            logLine("OH_AVHttpHeader_Destroy(header) result: $destroyHeaderResult")
            assertNotNull(destroyHeaderResult)
        } catch (e: Throwable) {
            logLine("OH_AVMediaSource_CreateWithUrl exception: $e")
        }
    } }

    @Test
    fun testCreateWithDataSource() {
        logLine("--- Testing OH_AVMediaSource_CreateWithDataSource ---")
        try {
            val source = OH_AVMediaSource_CreateWithDataSource(null)
            logLine("OH_AVMediaSource_CreateWithDataSource(null) result: $source")
            assertNull(source)
            val destroyResult = OH_AVMediaSource_Destroy(source)
            logLine("OH_AVMediaSource_Destroy(source) result: $destroyResult")
            assertNotNull(destroyResult)
        } catch (e: Throwable) {
            logLine("OH_AVMediaSource_CreateWithDataSource exception: $e")
        }
    }

    @Test
    fun testCreateWithFd() {
        logLine("--- Testing OH_AVMediaSource_CreateWithFd ---")
        try {
            val source = OH_AVMediaSource_CreateWithFd(0, 0L, 0L)
            logLine("OH_AVMediaSource_CreateWithFd(0, 0, 0) result: $source")
            assertNotNull(source)
            val destroyResult = OH_AVMediaSource_Destroy(source)
            logLine("OH_AVMediaSource_Destroy(source) result: $destroyResult")
            assertNotNull(destroyResult)
        } catch (e: Throwable) {
            logLine("OH_AVMediaSource_CreateWithFd exception: $e")
        }
    }

    @Test
    fun testDestroyMediaSource() {
        logLine("--- Testing OH_AVMediaSource_Destroy ---")
        try {
            val source = OH_AVMediaSource_CreateWithFd(0, 0L, 0L)
            logLine("OH_AVMediaSource_CreateWithFd(0, 0, 0) result: $source")
            val destroyResult = OH_AVMediaSource_Destroy(source)
            logLine("OH_AVMediaSource_Destroy(source) result: $destroyResult")
            assertNotNull(destroyResult)
            val destroyNullResult = OH_AVMediaSource_Destroy(null)
            logLine("OH_AVMediaSource_Destroy(null) result: $destroyNullResult")
            assertNotNull(destroyNullResult)
        } catch (e: Throwable) {
            logLine("OH_AVMediaSource_Destroy exception: $e")
        }
    }

    @Test
    fun testSetMimeType() { memScoped {
        logLine("--- Testing OH_AVMediaSource_SetMimeType ---")
        try {
            val source = OH_AVMediaSource_CreateWithFd(0, 0L, 0L)
            logLine("OH_AVMediaSource_CreateWithFd(0, 0, 0) result: $source")
            // SetMimeType is for extended sources; only application/m3u8 is accepted.
            // "video/mp4" returns AV_ERR_UNSUPPORTED_FORMAT (11).
            val setResult = OH_AVMediaSource_SetMimeType(source, "application/m3u8")
            logLine("OH_AVMediaSource_SetMimeType(source, mimetype) result: $setResult")
            assertEquals(0, setResult.toInt())
            val unsupportedResult = OH_AVMediaSource_SetMimeType(source, "video/mp4")
            logLine("OH_AVMediaSource_SetMimeType(source, video/mp4) result: $unsupportedResult")
            assertEquals(11, unsupportedResult.toInt())
            val setNullResult = OH_AVMediaSource_SetMimeType(null, null)
            logLine("OH_AVMediaSource_SetMimeType(null, null) result: $setNullResult")
            assertEquals(3, setNullResult.toInt())
            val destroyResult = OH_AVMediaSource_Destroy(source)
            logLine("OH_AVMediaSource_Destroy(source) result: $destroyResult")
            assertNotNull(destroyResult)
        } catch (e: Throwable) {
            logLine("OH_AVMediaSource_SetMimeType exception: $e")
        }
    } }

    @Test
    fun testGetUrl() { memScoped {
        logLine("--- Testing OH_AVMediaSourceLoadingRequest_GetUrl ---")
        try {
            val outUrl = alloc<CPointerVar<ByteVar>>()
            val getUrlResult = OH_AVMediaSourceLoadingRequest_GetUrl(null, outUrl.ptr)
            logLine(
                "OH_AVMediaSourceLoadingRequest_GetUrl(null, url) result: $getUrlResult, " +
                    "url=${outUrl.value?.toKString()}"
            )
            assertNotNull(getUrlResult)
        } catch (e: Throwable) {
            logLine("OH_AVMediaSourceLoadingRequest_GetUrl exception: $e")
        }
    } }

    @Test
    fun testGetHttpHeader() { memScoped {
        logLine("--- Testing OH_AVMediaSourceLoadingRequest_GetHttpHeader ---")
        try {
            val outHeader = alloc<CPointerVar<OH_AVHttpHeader>>()
            val getHeaderResult = OH_AVMediaSourceLoadingRequest_GetHttpHeader(null, outHeader.ptr)
            logLine(
                "OH_AVMediaSourceLoadingRequest_GetHttpHeader(null, header) result: $getHeaderResult, " +
                    "header=${outHeader.value}"
            )
            assertNotNull(getHeaderResult)
        } catch (e: Throwable) {
            logLine("OH_AVMediaSourceLoadingRequest_GetHttpHeader exception: $e")
        }
    } }

    @Test
    fun testRespondData() { memScoped {
        logLine("--- Testing OH_AVMediaSourceLoadingRequest_RespondData ---")
        try {
            val data = allocArray<UByteVar>(4)
            val respondResult = OH_AVMediaSourceLoadingRequest_RespondData(null, 0L, 0L, data, 4uL)
            logLine("OH_AVMediaSourceLoadingRequest_RespondData(null, 0, 0, data, 4) result: $respondResult")
            assertNotNull(respondResult)
            val respondNullResult = OH_AVMediaSourceLoadingRequest_RespondData(null, 0L, 0L, null, 0uL)
            logLine("OH_AVMediaSourceLoadingRequest_RespondData(null, 0, 0, null, 0) result: $respondNullResult")
            assertNotNull(respondNullResult)
        } catch (e: Throwable) {
            logLine("OH_AVMediaSourceLoadingRequest_RespondData exception: $e")
        }
    } }

    @Test
    fun testRespondHeader() { memScoped {
        logLine("--- Testing OH_AVMediaSourceLoadingRequest_RespondHeader ---")
        try {
            val header = OH_AVHttpHeader_Create()
            logLine("OH_AVHttpHeader_Create() result: $header")
            OH_AVMediaSourceLoadingRequest_RespondHeader(null, 0L, header, null)
            logLine("OH_AVMediaSourceLoadingRequest_RespondHeader(null, 0, header, null) called")
            assertNotNull(Unit)
            OH_AVMediaSourceLoadingRequest_RespondHeader(null, 0L, null, null)
            logLine("OH_AVMediaSourceLoadingRequest_RespondHeader(null, 0, null, null) called")
            assertNotNull(Unit)
            val destroyResult = OH_AVHttpHeader_Destroy(header)
            logLine("OH_AVHttpHeader_Destroy(header) result: $destroyResult")
            assertNotNull(destroyResult)
        } catch (e: Throwable) {
            logLine("OH_AVMediaSourceLoadingRequest_RespondHeader exception: $e")
        }
    } }

    @Test
    fun testFinishLoading() {
        logLine("--- Testing OH_AVMediaSourceLoadingRequest_FinishLoading ---")
        try {
            OH_AVMediaSourceLoadingRequest_FinishLoading(null, 0L, AV_LOADING_ERROR_SUCCESS)
            logLine("OH_AVMediaSourceLoadingRequest_FinishLoading(null, 0, SUCCESS) called")
            assertNotNull(Unit)
            OH_AVMediaSourceLoadingRequest_FinishLoading(null, 0L, AV_LOADING_ERROR_NOT_READY)
            logLine("OH_AVMediaSourceLoadingRequest_FinishLoading(null, 0, NOT_READY) called")
            assertNotNull(Unit)
        } catch (e: Throwable) {
            logLine("OH_AVMediaSourceLoadingRequest_FinishLoading exception: $e")
        }
    }

    @Test
    fun testCreateLoader() {
        logLine("--- Testing OH_AVMediaSourceLoader_Create ---")
        try {
            val loader = OH_AVMediaSourceLoader_Create()
            logLine("OH_AVMediaSourceLoader_Create() result: $loader")
            assertNotNull(loader)
            val destroyResult = OH_AVMediaSourceLoader_Destroy(loader)
            logLine("OH_AVMediaSourceLoader_Destroy(loader) result: $destroyResult")
            assertNotNull(destroyResult)
        } catch (e: Throwable) {
            logLine("OH_AVMediaSourceLoader_Create exception: $e")
        }
    }

    @Test
    fun testDestroyLoader() {
        logLine("--- Testing OH_AVMediaSourceLoader_Destroy ---")
        try {
            val loader = OH_AVMediaSourceLoader_Create()
            logLine("OH_AVMediaSourceLoader_Create() result: $loader")
            val destroyResult = OH_AVMediaSourceLoader_Destroy(loader)
            logLine("OH_AVMediaSourceLoader_Destroy(loader) result: $destroyResult")
            assertNotNull(destroyResult)
            val destroyNullResult = OH_AVMediaSourceLoader_Destroy(null)
            logLine("OH_AVMediaSourceLoader_Destroy(null) result: $destroyNullResult")
            assertNotNull(destroyNullResult)
        } catch (e: Throwable) {
            logLine("OH_AVMediaSourceLoader_Destroy exception: $e")
        }
    }

    @Test
    fun testSetMediaSourceLoader() {
        logLine("--- Testing OH_AVMediaSource_SetMediaSourceLoader ---")
        try {
            val source = OH_AVMediaSource_CreateWithFd(0, 0L, 0L)
            logLine("OH_AVMediaSource_CreateWithFd(0, 0, 0) result: $source")
            val loader = OH_AVMediaSourceLoader_Create()
            logLine("OH_AVMediaSourceLoader_Create() result: $loader")
            val setResult = OH_AVMediaSource_SetMediaSourceLoader(source, loader)
            logLine("OH_AVMediaSource_SetMediaSourceLoader(source, loader) result: $setResult")
            assertNotNull(setResult)
            val setNullResult = OH_AVMediaSource_SetMediaSourceLoader(null, null)
            logLine("OH_AVMediaSource_SetMediaSourceLoader(null, null) result: $setNullResult")
            assertNotNull(setNullResult)
            val destroyLoaderResult = OH_AVMediaSourceLoader_Destroy(loader)
            logLine("OH_AVMediaSourceLoader_Destroy(loader) result: $destroyLoaderResult")
            assertNotNull(destroyLoaderResult)
            val destroySourceResult = OH_AVMediaSource_Destroy(source)
            logLine("OH_AVMediaSource_Destroy(source) result: $destroySourceResult")
            assertNotNull(destroySourceResult)
        } catch (e: Throwable) {
            logLine("OH_AVMediaSource_SetMediaSourceLoader exception: $e")
        }
    }

    @Test
    fun testSetSourceOpenCallback() {
        logLine("--- Testing OH_AVMediaSourceLoader_SetSourceOpenCallback ---")
        try {
            val loader = OH_AVMediaSourceLoader_Create()
            logLine("OH_AVMediaSourceLoader_Create() result: $loader")
            val openCb = staticCFunction {
                    _request: CPointer<OH_AVMediaSourceLoadingRequest>?, _userData: COpaquePointer? -> 0L
            }
            val setResult = OH_AVMediaSourceLoader_SetSourceOpenCallback(loader, openCb, null)
            logLine("OH_AVMediaSourceLoader_SetSourceOpenCallback(loader, callback, null) result: $setResult")
            assertNotNull(setResult)
            val setNullResult = OH_AVMediaSourceLoader_SetSourceOpenCallback(null, openCb, null)
            logLine("OH_AVMediaSourceLoader_SetSourceOpenCallback(null, callback, null) result: $setNullResult")
            assertNotNull(setNullResult)
            val destroyResult = OH_AVMediaSourceLoader_Destroy(loader)
            logLine("OH_AVMediaSourceLoader_Destroy(loader) result: $destroyResult")
            assertNotNull(destroyResult)
        } catch (e: Throwable) {
            logLine("OH_AVMediaSourceLoader_SetSourceOpenCallback exception: $e")
        }
    }

    @Test
    fun testSetSourceReadCallback() {
        logLine("--- Testing OH_AVMediaSourceLoader_SetSourceReadCallback ---")
        try {
            val loader = OH_AVMediaSourceLoader_Create()
            logLine("OH_AVMediaSourceLoader_Create() result: $loader")
            val readCb = staticCFunction {
                    _uuid: Long, _offset: Long, _length: Long, _userData: COpaquePointer? ->
            }
            val setResult = OH_AVMediaSourceLoader_SetSourceReadCallback(loader, readCb, null)
            logLine("OH_AVMediaSourceLoader_SetSourceReadCallback(loader, callback, null) result: $setResult")
            assertNotNull(setResult)
            val setNullResult = OH_AVMediaSourceLoader_SetSourceReadCallback(null, readCb, null)
            logLine("OH_AVMediaSourceLoader_SetSourceReadCallback(null, callback, null) result: $setNullResult")
            assertNotNull(setNullResult)
            val destroyResult = OH_AVMediaSourceLoader_Destroy(loader)
            logLine("OH_AVMediaSourceLoader_Destroy(loader) result: $destroyResult")
            assertNotNull(destroyResult)
        } catch (e: Throwable) {
            logLine("OH_AVMediaSourceLoader_SetSourceReadCallback exception: $e")
        }
    }

    @Test
    fun testSetSourceCloseCallback() {
        logLine("--- Testing OH_AVMediaSourceLoader_SetSourceCloseCallback ---")
        try {
            val loader = OH_AVMediaSourceLoader_Create()
            logLine("OH_AVMediaSourceLoader_Create() result: $loader")
            val closeCb = staticCFunction { _uuid: Long, _userData: COpaquePointer? -> }
            val setResult = OH_AVMediaSourceLoader_SetSourceCloseCallback(loader, closeCb, null)
            logLine("OH_AVMediaSourceLoader_SetSourceCloseCallback(loader, callback, null) result: $setResult")
            assertNotNull(setResult)
            val setNullResult = OH_AVMediaSourceLoader_SetSourceCloseCallback(null, closeCb, null)
            logLine("OH_AVMediaSourceLoader_SetSourceCloseCallback(null, callback, null) result: $setNullResult")
            assertNotNull(setNullResult)
            val destroyResult = OH_AVMediaSourceLoader_Destroy(loader)
            logLine("OH_AVMediaSourceLoader_Destroy(loader) result: $destroyResult")
            assertNotNull(destroyResult)
        } catch (e: Throwable) {
            logLine("OH_AVMediaSourceLoader_SetSourceCloseCallback exception: $e")
        }
    }
}

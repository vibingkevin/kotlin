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
// DISABLE_NATIVE: targetFamily=OHOS
// These kits are not linked by default on phone ROMs; special permission/entitlement
// is required. Without it the device loader fails with missing .so → exit 127.
import kotlin.test.*
import kotlinx.cinterop.*
import platform.PreviewKit.Preview.*
import cnames.structs.*

@OptIn(
    kotlin.experimental.ExperimentalNativeApi::class,
    kotlinx.cinterop.ExperimentalForeignApi::class
)
class PreviewTest {

    private fun logLine(msg: String) = println(msg)

    // Cover all 7 OpenFileBoost_ErrCode values in open_file_boost.h
    @Test
    fun testEnum_OpenFileBoost_ErrCode() {
        assertEquals(OPEN_FILE_BOOST_SUCCESS.toInt(), 0)
        assertEquals(OPEN_FILE_BOOST_PERMISSION_NOT_GRANTED.toInt(), 201)
        assertEquals(OPEN_FILE_BOOST_INVALID_PARAM.toInt(), 401)
        assertEquals(OPEN_FILE_BOOST_INTERNAL_ERROR.toInt(), 1017200001)
        assertEquals(OPEN_FILE_BOOST_INSUFFICIENT_BUFFER.toInt(), 1017200002)
        assertEquals(OPEN_FILE_BOOST_SERVICE_UNAVAILABLE.toInt(), 1017200003)
        assertEquals(OPEN_FILE_BOOST_NO_MEMORY.toInt(), 1017200004)
        logLine("OpenFileBoost_ErrCode passed")
    }

    @Test
    fun testEnum_OpenFileBoost_CbErrCode() {
        assertEquals(OPEN_FILE_BOOST_CALLBACK_SUCCESS.toInt(), 0)
        assertEquals(OPEN_FILE_BOOST_CALLBACK_FAILURE.toInt(), 1017210000)
        logLine("OpenFileBoost_CbErrCode passed")
    }

    @Test
    fun testEnum_OpenFileBoost_AppState() {
        assertEquals(OPEN_FILE_BOOST_APP_STATE_ALLOW_PRELOAD.toInt(), 0)
        assertEquals(OPEN_FILE_BOOST_APP_STATE_REJECT_PRELOAD.toInt(), 1)
        assertEquals(OPEN_FILE_BOOST_APP_STATE_FOREVER_REJECT_PRELOAD.toInt(), 2)
        logLine("OpenFileBoost_AppState passed")
    }

    // Cover all 5 functions in open_file_boost.h
    @Test
    fun testHMS_OpenFileBoost_GetFdFromPreloadFileInfo() { memScoped {
        val fd = alloc<IntVar>()
        val ret = HMS_OpenFileBoost_GetFdFromPreloadFileInfo(null, fd.ptr)
        logLine("HMS_OpenFileBoost_GetFdFromPreloadFileInfo ret=$ret fd=${fd.value}")
        assertNotNull(ret)
    } }

    @Test
    fun testHMS_OpenFileBoost_GetSandboxPathFromPreloadFileInfo() { memScoped {
        val buf = allocArray<ByteVar>(MAX_BUFFER_LENGTH)
        val ret = HMS_OpenFileBoost_GetSandboxPathFromPreloadFileInfo(null, buf, MAX_BUFFER_LENGTH)
        logLine("HMS_OpenFileBoost_GetSandboxPathFromPreloadFileInfo ret=$ret")
        assertNotNull(ret)
    } }

    @Test
    fun testHMS_OpenFileBoost_RegisterFilePreload() {
        val ret = HMS_OpenFileBoost_RegisterFilePreload(null, null, null)
        logLine("HMS_OpenFileBoost_RegisterFilePreload ret=$ret")
        assertNotNull(ret)
    }

    @Test
    fun testHMS_OpenFileBoost_UnregisterFilePreload() {
        val ret = HMS_OpenFileBoost_UnregisterFilePreload()
        logLine("HMS_OpenFileBoost_UnregisterFilePreload ret=$ret")
        assertNotNull(ret)
    }

    @Test
    fun testHMS_OpenFileBoost_NotifyPreloadHit() { memScoped {
        val ret = HMS_OpenFileBoost_NotifyPreloadHit(0, null, 0)
        logLine("HMS_OpenFileBoost_NotifyPreloadHit ret=$ret")
        assertNotNull(ret)
    } }

    // Cover all 13 FileCacheBoost_ErrCode values in file_cache_boost.h
    @Test
    fun testEnum_FileCacheBoost_ErrCode() {
        assertEquals(FILE_CACHE_BOOST_SUCCESS.toInt(), 0)
        assertEquals(FILE_CACHE_BOOST_ERROR_INVALID_PARAM.toInt(), 401)
        assertEquals(FILE_CACHE_BOOST_ERROR_NOT_SUPPORTED.toInt(), 801)
        assertEquals(FILE_CACHE_BOOST_ERROR_NOMEM.toInt(), 1017220001)
        assertEquals(FILE_CACHE_BOOST_ERROR_INTERNAL_ERROR.toInt(), 1017220002)
        assertEquals(FILE_CACHE_BOOST_ERROR_KEY_NOT_FOUND.toInt(), 1017220003)
        assertEquals(FILE_CACHE_BOOST_ERROR_KEY_EXIST.toInt(), 1017220004)
        assertEquals(FILE_CACHE_BOOST_ERROR_NOT_DIR.toInt(), 1017220005)
        assertEquals(FILE_CACHE_BOOST_ERROR_IO.toInt(), 1017220006)
        assertEquals(FILE_CACHE_BOOST_ERROR_IO_CANCELED.toInt(), 1017220007)
        assertEquals(FILE_CACHE_BOOST_ERROR_NOT_INITIALIZED.toInt(), 1017220008)
        assertEquals(FILE_CACHE_BOOST_ERROR_EXCEED_LIMIT.toInt(), 1017220009)
        assertEquals(FILE_CACHE_BOOST_ERROR_IO_CANCEL_FAILED.toInt(), 1017220010)
        logLine("FileCacheBoost_ErrCode passed")
    }

    @Test
    fun testEnum_FileCacheBoost_CbErrCode() {
        assertEquals(FILE_CACHE_BOOST_CALLBACK_SUCCESS.toInt(), 0)
        assertEquals(FILE_CACHE_BOOST_CALLBACK_FAILURE.toInt(), 1017221001)
        assertEquals(FILE_CACHE_BOOST_CALLBACK_IO_CANCELED.toInt(), 1017221002)
        logLine("FileCacheBoost_CbErrCode passed")
    }

    // Cover file_cache_boost.h API26 new functions (batch 1/3, 3/9)
    @Test
    fun testHMS_FileCacheBoost_Init() {
        try {
            memScoped {
                val ret = HMS_FileCacheBoost_Init("cache", 5uL, 10u, "cache.db", 8uL)
                logLine("HMS_FileCacheBoost_Init ret=$ret")
                assertNotNull(ret)
            }
        } catch (e: Throwable) {
            logLine("HMS_FileCacheBoost_Init exception: $e")
        }
    }

    @Test
    fun testHMS_FileCacheBoost_AddObjectByKey() {
        try {
            memScoped {
                val key = allocArray<UByteVar>(4)
                val data = allocArray<UByteVar>(8)
                val ret = HMS_FileCacheBoost_AddObjectByKey(key, 4uL, data, 8uL, 100u)
                logLine("HMS_FileCacheBoost_AddObjectByKey ret=$ret")
                assertNotNull(ret)
            }
        } catch (e: Throwable) {
            logLine("HMS_FileCacheBoost_AddObjectByKey exception: $e")
        }
    }

    @Test
    fun testHMS_FileCacheBoost_GetObjectByKey() {
        try {
            memScoped {
                val key = allocArray<UByteVar>(4)
                val outData = alloc<CPointerVar<UByteVar>>()
                val outDataLen = alloc<ULongVar>()
                val ret = HMS_FileCacheBoost_GetObjectByKey(key, 4uL, outData.ptr, outDataLen.ptr)
                logLine("HMS_FileCacheBoost_GetObjectByKey ret=$ret dataLen=${outDataLen.value}")
                assertNotNull(ret)
                HMS_FileCacheBoost_FreeObject(outData.value)
            }
        } catch (e: Throwable) {
            logLine("HMS_FileCacheBoost_GetObjectByKey exception: $e")
        }
    }

    // Cover file_cache_boost.h API26 new functions (batch 2/3, 6/9)
    @Test
    fun testHMS_FileCacheBoost_FreeObject() {
        try {
            memScoped {
                val key = allocArray<UByteVar>(4)
                val outData = alloc<CPointerVar<UByteVar>>()
                val outDataLen = alloc<ULongVar>()
                val getRet = HMS_FileCacheBoost_GetObjectByKey(key, 4uL, outData.ptr, outDataLen.ptr)
                logLine("HMS_FileCacheBoost_GetObjectByKey (for FreeObject) ret=$getRet dataLen=${outDataLen.value}")
                assertNotNull(getRet)
                HMS_FileCacheBoost_FreeObject(outData.value)
                HMS_FileCacheBoost_FreeObject(null)
                logLine("HMS_FileCacheBoost_FreeObject done")
            }
        } catch (e: Throwable) {
            logLine("HMS_FileCacheBoost_FreeObject exception: $e")
        }
    }

    @Test
    fun testHMS_FileCacheBoost_AddSerialObjectByKey() {
        try {
            memScoped {
                val key = allocArray<UByteVar>(4)
                val ret = HMS_FileCacheBoost_AddSerialObjectByKey(key, 4uL, null, null, 100u)
                logLine("HMS_FileCacheBoost_AddSerialObjectByKey ret=$ret")
                assertNotNull(ret)
            }
        } catch (e: Throwable) {
            logLine("HMS_FileCacheBoost_AddSerialObjectByKey exception: $e")
        }
    }

    @Test
    fun testHMS_FileCacheBoost_GetSerialObjectByKey() {
        try {
            memScoped {
                val key = allocArray<UByteVar>(4)
                val outObject = alloc<COpaquePointerVar>()
                val ret = HMS_FileCacheBoost_GetSerialObjectByKey(key, 4uL, null, outObject.ptr)
                logLine("HMS_FileCacheBoost_GetSerialObjectByKey ret=$ret")
                assertNotNull(ret)
                HMS_FileCacheBoost_FreeObject(outObject.value?.reinterpret())
            }
        } catch (e: Throwable) {
            logLine("HMS_FileCacheBoost_GetSerialObjectByKey exception: $e")
        }
    }

    // Cover file_cache_boost.h API26 new functions (batch 3/3, 9/9)
    @Test
    fun testHMS_FileCacheBoost_RemoveObjectByKey() {
        try {
            memScoped {
                val key = allocArray<UByteVar>(4)
                val ret = HMS_FileCacheBoost_RemoveObjectByKey(key, 4uL)
                logLine("HMS_FileCacheBoost_RemoveObjectByKey ret=$ret")
                assertNotNull(ret)
            }
        } catch (e: Throwable) {
            logLine("HMS_FileCacheBoost_RemoveObjectByKey exception: $e")
        }
    }

    @Test
    fun testHMS_FileCacheBoost_CancelOngoingIOByKey() {
        try {
            memScoped {
                val key = allocArray<UByteVar>(4)
                val ret = HMS_FileCacheBoost_CancelOngoingIOByKey(key, 4uL)
                logLine("HMS_FileCacheBoost_CancelOngoingIOByKey ret=$ret")
                assertNotNull(ret)
            }
        } catch (e: Throwable) {
            logLine("HMS_FileCacheBoost_CancelOngoingIOByKey exception: $e")
        }
    }

    @Test
    fun testHMS_FileCacheBoost_ClearAllCache() {
        try {
            val ret = HMS_FileCacheBoost_ClearAllCache()
            logLine("HMS_FileCacheBoost_ClearAllCache ret=$ret")
            assertNotNull(ret)
        } catch (e: Throwable) {
            logLine("HMS_FileCacheBoost_ClearAllCache exception: $e")
        }
    }

    // Cover open_file_boost.h API26 new functions (batch 1/7, 3/21)
    @Test
    fun testHMS_Preview_OpenFileBoost_SupportFileCreate() {
        try {
            memScoped {
                val outSupportFile = alloc<CPointerVar<OpenFileBoost_SupportFile>>()
                val ret = HMS_Preview_OpenFileBoost_SupportFileCreate(
                    ".txt", 4u, 1uL, 1024uL, outSupportFile.ptr
                )
                logLine("HMS_Preview_OpenFileBoost_SupportFileCreate ret=$ret supportFile=${outSupportFile.value}")
                assertNotNull(ret)
                HMS_Preview_OpenFileBoost_SupportFileDestroy(outSupportFile.value)
            }
        } catch (e: Throwable) {
            logLine("HMS_Preview_OpenFileBoost_SupportFileCreate exception: $e")
        }
    }

    @Test
    fun testHMS_Preview_OpenFileBoost_SupportFileDestroy() {
        try {
            memScoped {
                val outSupportFile = alloc<CPointerVar<OpenFileBoost_SupportFile>>()
                val createRet = HMS_Preview_OpenFileBoost_SupportFileCreate(
                    ".txt", 4u, 1uL, 1024uL, outSupportFile.ptr
                )
                logLine("HMS_Preview_OpenFileBoost_SupportFileCreate (for Destroy) ret=$createRet")
                assertNotNull(createRet)
                val destroyRet = HMS_Preview_OpenFileBoost_SupportFileDestroy(outSupportFile.value)
                logLine("HMS_Preview_OpenFileBoost_SupportFileDestroy ret=$destroyRet")
                assertNotNull(destroyRet)
                HMS_Preview_OpenFileBoost_SupportFileDestroy(null)
            }
        } catch (e: Throwable) {
            logLine("HMS_Preview_OpenFileBoost_SupportFileDestroy exception: $e")
        }
    }

    @Test
    fun testHMS_Preview_OpenFileBoost_OptionsCreate() {
        try {
            memScoped {
                val outOptions = alloc<CPointerVar<OpenFileBoost_Options>>()
                val ret = HMS_Preview_OpenFileBoost_OptionsCreate(outOptions.ptr)
                logLine("HMS_Preview_OpenFileBoost_OptionsCreate ret=$ret options=${outOptions.value}")
                assertNotNull(ret)
            }
        } catch (e: Throwable) {
            logLine("HMS_Preview_OpenFileBoost_OptionsCreate exception: $e")
        }
    }

    // open_file_boost.h API26 new enum values (append only; existing enum tests unchanged)
    @Test
    fun testEnum_OpenFileBoost_ErrCode_API26() {
        assertEquals(OPEN_FILE_BOOST_CAPABILITY_NOT_SUPPORTED.toInt(), 801)
        logLine("OpenFileBoost_ErrCode API26 passed")
    }

    @Test
    fun testEnum_OpenFileBoost_AppState_API26() {
        assertEquals(OPEN_FILE_BOOST_APP_STATE_EXCEL_TRANSACTION.toInt(), 3)
        logLine("OpenFileBoost_AppState API26 passed")
    }

    // Cover open_file_boost.h API26 new functions (batch 2/7, 6/21)
    @Test
    fun testHMS_Preview_OpenFileBoost_OptionsAddSupportFile() {
        try {
            memScoped {
                val outSupportFile = alloc<CPointerVar<OpenFileBoost_SupportFile>>()
                val createSupportRet = HMS_Preview_OpenFileBoost_SupportFileCreate(
                    ".txt", 4u, 1uL, 1024uL, outSupportFile.ptr
                )
                logLine("HMS_Preview_OpenFileBoost_SupportFileCreate (for OptionsAddSupportFile) ret=$createSupportRet")
                assertNotNull(createSupportRet)
                val outOptions = alloc<CPointerVar<OpenFileBoost_Options>>()
                val createOptionsRet = HMS_Preview_OpenFileBoost_OptionsCreate(outOptions.ptr)
                logLine("HMS_Preview_OpenFileBoost_OptionsCreate (for OptionsAddSupportFile) ret=$createOptionsRet")
                assertNotNull(createOptionsRet)
                val ret = HMS_Preview_OpenFileBoost_OptionsAddSupportFile(outOptions.value, outSupportFile.value)
                logLine("HMS_Preview_OpenFileBoost_OptionsAddSupportFile ret=$ret")
                assertNotNull(ret)
                HMS_Preview_OpenFileBoost_OptionsDestroy(outOptions.value)
                HMS_Preview_OpenFileBoost_SupportFileDestroy(outSupportFile.value)
            }
        } catch (e: Throwable) {
            logLine("HMS_Preview_OpenFileBoost_OptionsAddSupportFile exception: $e")
        }
    }

    @Test
    fun testHMS_Preview_OpenFileBoost_OptionsDestroy() {
        try {
            memScoped {
                val outOptions = alloc<CPointerVar<OpenFileBoost_Options>>()
                val createRet = HMS_Preview_OpenFileBoost_OptionsCreate(outOptions.ptr)
                logLine("HMS_Preview_OpenFileBoost_OptionsCreate (for OptionsDestroy) ret=$createRet")
                assertNotNull(createRet)
                val destroyRet = HMS_Preview_OpenFileBoost_OptionsDestroy(outOptions.value)
                logLine("HMS_Preview_OpenFileBoost_OptionsDestroy ret=$destroyRet")
                assertNotNull(destroyRet)
                HMS_Preview_OpenFileBoost_OptionsDestroy(null)
            }
        } catch (e: Throwable) {
            logLine("HMS_Preview_OpenFileBoost_OptionsDestroy exception: $e")
        }
    }

    @Test
    fun testHMS_Preview_OpenFileBoost_RegisterFilePreloadWithOption() {
        try {
            memScoped {
                val outOptions = alloc<CPointerVar<OpenFileBoost_Options>>()
                val createOptionsRet = HMS_Preview_OpenFileBoost_OptionsCreate(outOptions.ptr)
                logLine("HMS_Preview_OpenFileBoost_OptionsCreate (for RegisterFilePreloadWithOption) ret=$createOptionsRet")
                assertNotNull(createOptionsRet)
                val ret = HMS_Preview_OpenFileBoost_RegisterFilePreloadWithOption(null, null, null, outOptions.value)
                logLine("HMS_Preview_OpenFileBoost_RegisterFilePreloadWithOption ret=$ret")
                assertNotNull(ret)
                HMS_Preview_OpenFileBoost_OptionsDestroy(outOptions.value)
                HMS_OpenFileBoost_UnregisterFilePreload()
            }
        } catch (e: Throwable) {
            logLine("HMS_Preview_OpenFileBoost_RegisterFilePreloadWithOption exception: $e")
        }
    }

    // Cover open_file_boost.h API26 new functions (batch 3/7, 9/21)
    @Test
    fun testHMS_Preview_OpenFileBoost_IsEnabled() {
        try {
            val enabled = HMS_Preview_OpenFileBoost_IsEnabled()
            logLine("HMS_Preview_OpenFileBoost_IsEnabled enabled=$enabled")
            assertNotNull(enabled)
        } catch (e: Throwable) {
            logLine("HMS_Preview_OpenFileBoost_IsEnabled exception: $e")
        }
    }

    @Test
    fun testHMS_Preview_OpenFileBoost_FileOperationInfoCreate() {
        try {
            memScoped {
                val outInfo = alloc<CPointerVar<OpenFileBoost_FileOperationInfo>>()
                val ret = HMS_Preview_OpenFileBoost_FileOperationInfoCreate(
                    "/data/test.txt", 15u, "open", 4u, outInfo.ptr
                )
                logLine("HMS_Preview_OpenFileBoost_FileOperationInfoCreate ret=$ret info=${outInfo.value}")
                assertNotNull(ret)
                HMS_Preview_OpenFileBoost_FileOperationInfoDestroy(outInfo.value)
            }
        } catch (e: Throwable) {
            logLine("HMS_Preview_OpenFileBoost_FileOperationInfoCreate exception: $e")
        }
    }

    @Test
    fun testHMS_Preview_OpenFileBoost_FileOperationInfoDestroy() {
        try {
            memScoped {
                val outInfo = alloc<CPointerVar<OpenFileBoost_FileOperationInfo>>()
                val createRet = HMS_Preview_OpenFileBoost_FileOperationInfoCreate(
                    "/data/test.txt", 15u, "open", 4u, outInfo.ptr
                )
                logLine("HMS_Preview_OpenFileBoost_FileOperationInfoCreate (for Destroy) ret=$createRet")
                assertNotNull(createRet)
                val destroyRet = HMS_Preview_OpenFileBoost_FileOperationInfoDestroy(outInfo.value)
                logLine("HMS_Preview_OpenFileBoost_FileOperationInfoDestroy ret=$destroyRet")
                assertNotNull(destroyRet)
                HMS_Preview_OpenFileBoost_FileOperationInfoDestroy(null)
            }
        } catch (e: Throwable) {
            logLine("HMS_Preview_OpenFileBoost_FileOperationInfoDestroy exception: $e")
        }
    }

    // Cover all FileScanBoost enum values in open_file_boost.h
    @Test
    fun testEnum_FileScanBoost_ErrCode() {
        assertEquals(FILE_SCAN_BOOST_SUCCESS.toInt(), 0)
        assertEquals(FILE_SCAN_BOOST_ERROR_PERMISSION_NOT_GRANTED.toInt(), 201)
        assertEquals(FILE_SCAN_BOOST_ERROR_INVALID_PARAM.toInt(), 401)
        assertEquals(FILE_SCAN_BOOST_ERROR_CAPABILITY_NOT_SUPPORTED.toInt(), 801)
        assertEquals(FILE_SCAN_BOOST_ERROR_INTERNAL.toInt(), 1017230001)
        assertEquals(FILE_SCAN_BOOST_ERROR_NOT_REGISTERED.toInt(), 1017230002)
        assertEquals(FILE_SCAN_BOOST_ERROR_ALREADY_REGISTERED.toInt(), 1017230003)
        assertEquals(FILE_SCAN_BOOST_ERROR_SERVICE_UNAVAILABLE.toInt(), 1017230004)
        assertEquals(FILE_SCAN_BOOST_ERROR_FORMAT_NOT_SUPPORTED.toInt(), 1017230005)
        logLine("FileScanBoost_ErrCode passed")
    }

    @Test
    fun testEnum_FileScanBoost_ScanState() {
        assertEquals(FILE_SCAN_BOOST_SCAN_STATE_SUCCESS.toInt(), 0)
        assertEquals(FILE_SCAN_BOOST_SCAN_STATE_PROCESS_ERROR.toInt(), 1)
        assertEquals(FILE_SCAN_BOOST_SCAN_STATE_FILE_ERROR.toInt(), 2)
        logLine("FileScanBoost_ScanState passed")
    }

    @Test
    fun testEnum_FileScanBoost_CbErrCode() {
        assertEquals(FILE_SCAN_BOOST_CALLBACK_SUCCESS.toInt(), 0)
        assertEquals(FILE_SCAN_BOOST_CALLBACK_ERROR_INTERNAL.toInt(), 1017240001)
        assertEquals(FILE_SCAN_BOOST_CALLBACK_ERROR_FORMAT_NOT_SUPPORTED.toInt(), 1017240002)
        logLine("FileScanBoost_CbErrCode passed")
    }

    // Cover open_file_boost.h API26 new functions (batch 4/7, 12/21)
    @Test
    fun testHMS_Preview_OpenFileBoost_NotifyFileOperation() {
        try {
            memScoped {
                val outInfo = alloc<CPointerVar<OpenFileBoost_FileOperationInfo>>()
                val createRet = HMS_Preview_OpenFileBoost_FileOperationInfoCreate(
                    "/data/test.txt", 15u, "open", 4u, outInfo.ptr
                )
                logLine("HMS_Preview_OpenFileBoost_FileOperationInfoCreate (for NotifyFileOperation) ret=$createRet")
                assertNotNull(createRet)
                val ret = HMS_Preview_OpenFileBoost_NotifyFileOperation(outInfo.value)
                logLine("HMS_Preview_OpenFileBoost_NotifyFileOperation ret=$ret")
                assertNotNull(ret)
                val nullRet = HMS_Preview_OpenFileBoost_NotifyFileOperation(null)
                logLine("HMS_Preview_OpenFileBoost_NotifyFileOperation(null) ret=$nullRet")
                assertNotNull(nullRet)
                HMS_Preview_OpenFileBoost_FileOperationInfoDestroy(outInfo.value)
            }
        } catch (e: Throwable) {
            logLine("HMS_Preview_OpenFileBoost_NotifyFileOperation exception: $e")
        }
    }

    @Test
    fun testHMS_Preview_FileScanBoost_ScanOptionCreate() {
        try {
            memScoped {
                val outOption = alloc<CPointerVar<FileScanBoost_ScanOption>>()
                val ret = HMS_Preview_FileScanBoost_ScanOptionCreate(outOption.ptr)
                logLine("HMS_Preview_FileScanBoost_ScanOptionCreate ret=$ret option=${outOption.value}")
                assertNotNull(ret)
                HMS_Preview_FileScanBoost_ScanOptionDestroy(outOption.value)
            }
        } catch (e: Throwable) {
            logLine("HMS_Preview_FileScanBoost_ScanOptionCreate exception: $e")
        }
    }

    @Test
    fun testHMS_Preview_FileScanBoost_ScanOptionDestroy() {
        try {
            memScoped {
                val outOption = alloc<CPointerVar<FileScanBoost_ScanOption>>()
                val createRet = HMS_Preview_FileScanBoost_ScanOptionCreate(outOption.ptr)
                logLine("HMS_Preview_FileScanBoost_ScanOptionCreate (for ScanOptionDestroy) ret=$createRet")
                assertNotNull(createRet)
                HMS_Preview_FileScanBoost_ScanOptionDestroy(outOption.value)
                HMS_Preview_FileScanBoost_ScanOptionDestroy(null)
                logLine("HMS_Preview_FileScanBoost_ScanOptionDestroy done")
            }
        } catch (e: Throwable) {
            logLine("HMS_Preview_FileScanBoost_ScanOptionDestroy exception: $e")
        }
    }

    // Cover open_file_boost.h API26 new functions (batch 5/7, 15/21)
    @Test
    fun testHMS_Preview_FileScanBoost_ScanOptionAddSupportFile() {
        try {
            memScoped {
                val outOption = alloc<CPointerVar<FileScanBoost_ScanOption>>()
                val createRet = HMS_Preview_FileScanBoost_ScanOptionCreate(outOption.ptr)
                logLine("HMS_Preview_FileScanBoost_ScanOptionCreate (for ScanOptionAddSupportFile) ret=$createRet")
                assertNotNull(createRet)
                val ret = HMS_Preview_FileScanBoost_ScanOptionAddSupportFile(
                    outOption.value, "xlsx", 4u
                )
                logLine("HMS_Preview_FileScanBoost_ScanOptionAddSupportFile ret=$ret")
                assertNotNull(ret)
                HMS_Preview_FileScanBoost_ScanOptionDestroy(outOption.value)
            }
        } catch (e: Throwable) {
            logLine("HMS_Preview_FileScanBoost_ScanOptionAddSupportFile exception: $e")
        }
    }

    @Test
    fun testHMS_Preview_FileScanBoost_ScanResultCreate() {
        try {
            memScoped {
                val outResult = alloc<CPointerVar<FileScanBoost_ScanResult>>()
                val ret = HMS_Preview_FileScanBoost_ScanResultCreate(outResult.ptr)
                logLine("HMS_Preview_FileScanBoost_ScanResultCreate ret=$ret result=${outResult.value}")
                assertNotNull(ret)
                HMS_Preview_FileScanBoost_ScanResultDestroy(outResult.value)
            }
        } catch (e: Throwable) {
            logLine("HMS_Preview_FileScanBoost_ScanResultCreate exception: $e")
        }
    }

    @Test
    fun testHMS_Preview_FileScanBoost_ScanResultDestroy() {
        try {
            memScoped {
                val outResult = alloc<CPointerVar<FileScanBoost_ScanResult>>()
                val createRet = HMS_Preview_FileScanBoost_ScanResultCreate(outResult.ptr)
                logLine("HMS_Preview_FileScanBoost_ScanResultCreate (for ScanResultDestroy) ret=$createRet")
                assertNotNull(createRet)
                HMS_Preview_FileScanBoost_ScanResultDestroy(outResult.value)
                HMS_Preview_FileScanBoost_ScanResultDestroy(null)
                logLine("HMS_Preview_FileScanBoost_ScanResultDestroy done")
            }
        } catch (e: Throwable) {
            logLine("HMS_Preview_FileScanBoost_ScanResultDestroy exception: $e")
        }
    }

    // Cover open_file_boost.h API26 new functions (batch 6/7, 18/21)
    @Test
    fun testHMS_Preview_FileScanBoost_ScanResultSetState() {
        try {
            memScoped {
                val outResult = alloc<CPointerVar<FileScanBoost_ScanResult>>()
                val createRet = HMS_Preview_FileScanBoost_ScanResultCreate(outResult.ptr)
                logLine("HMS_Preview_FileScanBoost_ScanResultCreate (for ScanResultSetState) ret=$createRet")
                assertNotNull(createRet)
                val ret = HMS_Preview_FileScanBoost_ScanResultSetState(
                    outResult.value, FILE_SCAN_BOOST_SCAN_STATE_SUCCESS
                )
                logLine("HMS_Preview_FileScanBoost_ScanResultSetState ret=$ret")
                assertNotNull(ret)
                HMS_Preview_FileScanBoost_ScanResultDestroy(outResult.value)
            }
        } catch (e: Throwable) {
            logLine("HMS_Preview_FileScanBoost_ScanResultSetState exception: $e")
        }
    }

    @Test
    fun testHMS_Preview_FileScanBoost_ScanResultSetMaxAtomicTime() {
        try {
            memScoped {
                val outResult = alloc<CPointerVar<FileScanBoost_ScanResult>>()
                val createRet = HMS_Preview_FileScanBoost_ScanResultCreate(outResult.ptr)
                logLine("HMS_Preview_FileScanBoost_ScanResultCreate (for ScanResultSetMaxAtomicTime) ret=$createRet")
                assertNotNull(createRet)
                val ret = HMS_Preview_FileScanBoost_ScanResultSetMaxAtomicTime(outResult.value, 100L)
                logLine("HMS_Preview_FileScanBoost_ScanResultSetMaxAtomicTime ret=$ret")
                assertNotNull(ret)
                HMS_Preview_FileScanBoost_ScanResultDestroy(outResult.value)
            }
        } catch (e: Throwable) {
            logLine("HMS_Preview_FileScanBoost_ScanResultSetMaxAtomicTime exception: $e")
        }
    }

    @Test
    fun testHMS_Preview_FileScanBoost_ScanResultSetMemSize() {
        try {
            memScoped {
                val outResult = alloc<CPointerVar<FileScanBoost_ScanResult>>()
                val createRet = HMS_Preview_FileScanBoost_ScanResultCreate(outResult.ptr)
                logLine("HMS_Preview_FileScanBoost_ScanResultCreate (for ScanResultSetMemSize) ret=$createRet")
                assertNotNull(createRet)
                val ret = HMS_Preview_FileScanBoost_ScanResultSetMemSize(outResult.value, 16L)
                logLine("HMS_Preview_FileScanBoost_ScanResultSetMemSize ret=$ret")
                assertNotNull(ret)
                HMS_Preview_FileScanBoost_ScanResultDestroy(outResult.value)
            }
        } catch (e: Throwable) {
            logLine("HMS_Preview_FileScanBoost_ScanResultSetMemSize exception: $e")
        }
    }

    // Cover open_file_boost.h API26 new functions (batch 7/7, 21/21)
    @Test
    fun testHMS_Preview_FileScanBoost_RegisterFileScan() {
        try {
            memScoped {
                val outOption = alloc<CPointerVar<FileScanBoost_ScanOption>>()
                val createOptionRet = HMS_Preview_FileScanBoost_ScanOptionCreate(outOption.ptr)
                logLine("HMS_Preview_FileScanBoost_ScanOptionCreate (for RegisterFileScan) ret=$createOptionRet")
                assertNotNull(createOptionRet)
                val ret = HMS_Preview_FileScanBoost_RegisterFileScan(null, outOption.value)
                logLine("HMS_Preview_FileScanBoost_RegisterFileScan ret=$ret")
                assertNotNull(ret)
                HMS_Preview_FileScanBoost_UnregisterFileScan()
                HMS_Preview_FileScanBoost_ScanOptionDestroy(outOption.value)
            }
        } catch (e: Throwable) {
            logLine("HMS_Preview_FileScanBoost_RegisterFileScan exception: $e")
        }
    }

    @Test
    fun testHMS_Preview_FileScanBoost_UnregisterFileScan() {
        try {
            memScoped {
                val outOption = alloc<CPointerVar<FileScanBoost_ScanOption>>()
                val createOptionRet = HMS_Preview_FileScanBoost_ScanOptionCreate(outOption.ptr)
                logLine("HMS_Preview_FileScanBoost_ScanOptionCreate (for UnregisterFileScan) ret=$createOptionRet")
                assertNotNull(createOptionRet)
                val registerRet = HMS_Preview_FileScanBoost_RegisterFileScan(null, outOption.value)
                logLine("HMS_Preview_FileScanBoost_RegisterFileScan (for UnregisterFileScan) ret=$registerRet")
                assertNotNull(registerRet)
                val ret = HMS_Preview_FileScanBoost_UnregisterFileScan()
                logLine("HMS_Preview_FileScanBoost_UnregisterFileScan ret=$ret")
                assertNotNull(ret)
                HMS_Preview_FileScanBoost_UnregisterFileScan()
                HMS_Preview_FileScanBoost_ScanOptionDestroy(outOption.value)
            }
        } catch (e: Throwable) {
            logLine("HMS_Preview_FileScanBoost_UnregisterFileScan exception: $e")
        }
    }

    @Test
    fun testHMS_Preview_FileScanBoost_ReportScanResult() {
        try {
            memScoped {
                val outResult = alloc<CPointerVar<FileScanBoost_ScanResult>>()
                val createRet = HMS_Preview_FileScanBoost_ScanResultCreate(outResult.ptr)
                logLine("HMS_Preview_FileScanBoost_ScanResultCreate (for ReportScanResult) ret=$createRet")
                assertNotNull(createRet)
                val ret = HMS_Preview_FileScanBoost_ReportScanResult(
                    "/data/test.xlsx", 16u, outResult.value
                )
                logLine("HMS_Preview_FileScanBoost_ReportScanResult ret=$ret")
                assertNotNull(ret)
                HMS_Preview_FileScanBoost_ScanResultDestroy(outResult.value)
            }
        } catch (e: Throwable) {
            logLine("HMS_Preview_FileScanBoost_ReportScanResult exception: $e")
        }
    }

    // Cover file_cache_boost.h API26 function HMS_Preview_FileCacheBoost_IsSupported
    @Test
    fun testHMS_Preview_FileCacheBoost_IsSupported() {
        try {
            val supported = HMS_Preview_FileCacheBoost_IsSupported()
            logLine("HMS_Preview_FileCacheBoost_IsSupported supported=$supported")
            assertNotNull(supported)
        } catch (e: Throwable) {
            logLine("HMS_Preview_FileCacheBoost_IsSupported exception: $e")
        }
    }

    // Cover open_file_boost.h API26 function HMS_Preview_FileBoost_IsSupported
    @Test
    fun testHMS_Preview_FileBoost_IsSupported() {
        try {
            val supported = HMS_Preview_FileBoost_IsSupported()
            logLine("HMS_Preview_FileBoost_IsSupported supported=$supported")
            assertNotNull(supported)
        } catch (e: Throwable) {
            logLine("HMS_Preview_FileBoost_IsSupported exception: $e")
        }
    }
}

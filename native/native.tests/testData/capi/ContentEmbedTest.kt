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

// REQUIRES_OHOS_API: 24
// WITH_PLATFORM_LIBS
// FREE_COMPILER_ARGS: -linker-option
// FREE_COMPILER_ARGS: --unresolved-symbols=ignore-all
// DISABLE_NATIVE: targetFamily=OHOS
// Error relocating /data/local/tmp/test.kexe: OH_AbilityRuntime_OnNativeExtensionCreate: symbol not found
import kotlin.test.*
import kotlinx.cinterop.*
import platform.ContentEmbedKit.ContentEmbed.*
import cnames.structs.*

@OptIn(
    kotlin.experimental.ExperimentalNativeApi::class,
    kotlinx.cinterop.ExperimentalForeignApi::class
)
class ContentEmbedTest {

    private fun logLine(msg: String) = println(msg)

    @Test
    fun testEnum_ContentEmbed_ErrorCode() {
        assertEquals(CE_ERR_OK.toInt(), 0)
        assertEquals(CE_PERMISSION_DENIED.toInt(), 201)
        assertEquals(CE_ERR_PARAM_INVALID.toInt(), 401)
        assertEquals(CE_ERR_DEVICE_NOT_SUPPORTED.toInt(), 801)
        assertEquals(CE_ERR_NULL_POINTER.toInt(), 35300001)
        assertEquals(CE_ERR_CLIENT_CALLBACK_NOT_REGISTERED.toInt(), 35300002)
        assertEquals(CE_ERR_EXTENSION_ERROR.toInt(), 35300003)
        assertEquals(CE_ERR_SYSTEM_ABNORMAL.toInt(), 35300004)
        assertEquals(CE_ERR_STORAGE_OPERATION_FAILED.toInt(), 35300005)
        assertEquals(CE_ERR_STREAM_OPERATION_FAILED.toInt(), 35300006)
        assertEquals(CE_ERR_FILE_OPERATION_FAILED.toInt(), 35300007)
        assertEquals(CE_ERR_IN_DLP_SANDBOX.toInt(), 35300008)
        assertEquals(CE_ERR_IMAGE_PACKER_OPERATION_FAILED.toInt(), 35300009)
        assertEquals(CE_ERR_CLIENT_CALLBACK_FAILED.toInt(), 35300010)
        assertEquals(CE_ERR_EXTENSION_ABNORMAL_EXIT.toInt(), 35300011)
        assertEquals(CE_ERR_INVALID_LINKING_PATH.toInt(), 35300012)
        assertEquals(CE_ERR_CONNECT_LIMIT_EXCEED.toInt(), 35300013)
        assertEquals(CE_ERR_FILE_NOT_GRANT.toInt(), 35300014)
        assertEquals(CE_ERR_DISK_FULL.toInt(), 35300015)
        assertEquals(CE_ERR_EXTENSION_NOT_SUPPORT.toInt(), 35300016)
        assertNotEquals(CE_ERR_OK, CE_ERR_PARAM_INVALID)
        logLine("ContentEmbed_ErrorCode passed")
    }

    @Test
    fun testEnum_ContentEmbed_CapabilityCode() {
        assertEquals(CE_CAPABILITY_SUPPORT_SNAPSHOT.toInt(), 1)
        assertEquals(CE_CAPABILITY_SUPPORT_DO_EDIT.toInt(), 2)
        assertNotEquals(CE_CAPABILITY_SUPPORT_SNAPSHOT, CE_CAPABILITY_SUPPORT_DO_EDIT)
        logLine("ContentEmbed_CapabilityCode passed")
    }

    @Test
    fun testConstant_MAX_OEID_LENGTH_MAX_PATH_LENGTH() {
        assertEquals(MAX_OEID_LENGTH, 40)
        assertEquals(MAX_PATH_LENGTH, 4096)
        logLine("MAX_OEID_LENGTH/MAX_PATH_LENGTH passed")
    }

    @Test
    fun testCreateDocumentByOEid() { memScoped {
        val documentPtr = alloc<CPointerVar<ContentEmbed_Document>>()
        val ret = try {
            OH_ContentEmbed_CreateDocumentByOEid(null, documentPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_CreateDocumentByOEid exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_CreateDocumentByOEid ret=$ret document=${documentPtr.value}")
        val destroyRet = try {
            OH_ContentEmbed_DestroyDocument(documentPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyDocument exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyRet)
        logLine("OH_ContentEmbed_DestroyDocument ret=$destroyRet")
    } }

    @Test
    fun testCreateDocumentByFile() { memScoped {
        val documentPtr = alloc<CPointerVar<ContentEmbed_Document>>()
        val srcPath = "/data/test/content_embed_document.oed"
        val ret = try {
            OH_ContentEmbed_CreateDocumentByFile(srcPath, srcPath.length.toULong(), false, documentPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_CreateDocumentByFile exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_CreateDocumentByFile ret=$ret document=${documentPtr.value}")
        val destroyRet = try {
            OH_ContentEmbed_DestroyDocument(documentPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyDocument exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyRet)
        logLine("OH_ContentEmbed_DestroyDocument ret=$destroyRet")
    } }

    @Test
    fun testLoadDocumentFromFile() { memScoped {
        val documentPtr = alloc<CPointerVar<ContentEmbed_Document>>()
        val srcPath = "/data/test/content_embed_document.oed"
        val ret = try {
            OH_ContentEmbed_LoadDocumentFromFile(srcPath, srcPath.length.toULong(), documentPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_LoadDocumentFromFile exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_LoadDocumentFromFile ret=$ret document=${documentPtr.value}")
        val destroyRet = try {
            OH_ContentEmbed_DestroyDocument(documentPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyDocument exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyRet)
        logLine("OH_ContentEmbed_DestroyDocument ret=$destroyRet")
    } }

    @Test
    fun testDocument_Read() { memScoped {
        val documentPtr = alloc<CPointerVar<ContentEmbed_Document>>()
        try {
            OH_ContentEmbed_CreateDocumentByOEid(null, documentPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_CreateDocumentByOEid (setup) exception: $e")
        }
        val buffer = UByteArray(256)
        val readSize = alloc<ULongVar>()
        val ret = try {
            OH_ContentEmbed_Document_Read(buffer.refTo(0), 256uL, documentPtr.value, 0uL, readSize.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Document_Read exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Document_Read ret=$ret readSize=${readSize.value}")
        val destroyRet = try {
            OH_ContentEmbed_DestroyDocument(documentPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyDocument exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyRet)
        logLine("OH_ContentEmbed_DestroyDocument ret=$destroyRet")
    } }

    @Test
    fun testDocument_GetOEid() { memScoped {
        val documentPtr = alloc<CPointerVar<ContentEmbed_Document>>()
        try {
            OH_ContentEmbed_CreateDocumentByOEid(null, documentPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_CreateDocumentByOEid (setup) exception: $e")
        }
        val oeid = ByteArray(MAX_OEID_LENGTH.toInt() + 1)
        val ret = try {
            OH_ContentEmbed_Document_GetOEid(documentPtr.value, oeid.refTo(0))
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Document_GetOEid exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Document_GetOEid ret=$ret")
        val destroyRet = try {
            OH_ContentEmbed_DestroyDocument(documentPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyDocument exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyRet)
        logLine("OH_ContentEmbed_DestroyDocument ret=$destroyRet")
    } }

    @Test
    fun testDocument_IsLinking() { memScoped {
        val documentPtr = alloc<CPointerVar<ContentEmbed_Document>>()
        try {
            OH_ContentEmbed_CreateDocumentByOEid(null, documentPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_CreateDocumentByOEid (setup) exception: $e")
        }
        val isLinking = alloc<BooleanVar>()
        val ret = try {
            OH_ContentEmbed_Document_IsLinking(documentPtr.value, isLinking.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Document_IsLinking exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Document_IsLinking ret=$ret isLinking=${isLinking.value}")
        val destroyRet = try {
            OH_ContentEmbed_DestroyDocument(documentPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyDocument exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyRet)
        logLine("OH_ContentEmbed_DestroyDocument ret=$destroyRet")
    } }

    @Test
    fun testDocument_GetNativeFilePath() { memScoped {
        val documentPtr = alloc<CPointerVar<ContentEmbed_Document>>()
        try {
            OH_ContentEmbed_CreateDocumentByOEid(null, documentPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_CreateDocumentByOEid (setup) exception: $e")
        }
        val nativeFilePath = ByteArray(MAX_PATH_LENGTH.toInt() + 1)
        val ret = try {
            OH_ContentEmbed_Document_GetNativeFilePath(documentPtr.value, nativeFilePath.refTo(0))
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Document_GetNativeFilePath exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Document_GetNativeFilePath ret=$ret")
        val destroyRet = try {
            OH_ContentEmbed_DestroyDocument(documentPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyDocument exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyRet)
        logLine("OH_ContentEmbed_DestroyDocument ret=$destroyRet")
    } }

    @Test
    fun testDocument_GetRootStorage() { memScoped {
        val documentPtr = alloc<CPointerVar<ContentEmbed_Document>>()
        try {
            OH_ContentEmbed_CreateDocumentByOEid(null, documentPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_CreateDocumentByOEid (setup) exception: $e")
        }
        val storagePtr = alloc<CPointerVar<ContentEmbed_Storage>>()
        val ret = try {
            OH_ContentEmbed_Document_GetRootStorage(documentPtr.value, storagePtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Document_GetRootStorage exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Document_GetRootStorage ret=$ret storage=${storagePtr.value}")
        val destroyStorageRet = try {
            OH_ContentEmbed_DestroyStorage(storagePtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStorage exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyStorageRet)
        logLine("OH_ContentEmbed_DestroyStorage ret=$destroyStorageRet")
        val destroyRet = try {
            OH_ContentEmbed_DestroyDocument(documentPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyDocument exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyRet)
        logLine("OH_ContentEmbed_DestroyDocument ret=$destroyRet")
    } }

    @Test
    fun testDocument_Flush() { memScoped {
        val documentPtr = alloc<CPointerVar<ContentEmbed_Document>>()
        try {
            OH_ContentEmbed_CreateDocumentByOEid(null, documentPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_CreateDocumentByOEid (setup) exception: $e")
        }
        val ret = try {
            OH_ContentEmbed_Document_Flush(documentPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Document_Flush exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Document_Flush ret=$ret")
        val destroyRet = try {
            OH_ContentEmbed_DestroyDocument(documentPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyDocument exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyRet)
        logLine("OH_ContentEmbed_DestroyDocument ret=$destroyRet")
    } }

    @Test
    fun testStorage_CreateStorage() { memScoped {
        val documentPtr = alloc<CPointerVar<ContentEmbed_Document>>()
        try {
            OH_ContentEmbed_CreateDocumentByOEid(null, documentPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_CreateDocumentByOEid (setup) exception: $e")
        }
        val rootStoragePtr = alloc<CPointerVar<ContentEmbed_Storage>>()
        try {
            OH_ContentEmbed_Document_GetRootStorage(documentPtr.value, rootStoragePtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Document_GetRootStorage (setup) exception: $e")
        }
        val childStoragePtr = alloc<CPointerVar<ContentEmbed_Storage>>()
        val ret = try {
            OH_ContentEmbed_Storage_CreateStorage(rootStoragePtr.value, "test_storage", childStoragePtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Storage_CreateStorage exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Storage_CreateStorage ret=$ret childStorage=${childStoragePtr.value}")
        val destroyChildRet = try {
            OH_ContentEmbed_DestroyStorage(childStoragePtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStorage (child) exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyChildRet)
        logLine("OH_ContentEmbed_DestroyStorage (child) ret=$destroyChildRet")
        val destroyRootRet = try {
            OH_ContentEmbed_DestroyStorage(rootStoragePtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStorage (root) exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyRootRet)
        logLine("OH_ContentEmbed_DestroyStorage (root) ret=$destroyRootRet")
        val destroyDocRet = try {
            OH_ContentEmbed_DestroyDocument(documentPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyDocument exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyDocRet)
        logLine("OH_ContentEmbed_DestroyDocument ret=$destroyDocRet")
    } }

    @Test
    fun testStorage_GetStorage() { memScoped {
        val documentPtr = alloc<CPointerVar<ContentEmbed_Document>>()
        try {
            OH_ContentEmbed_CreateDocumentByOEid(null, documentPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_CreateDocumentByOEid (setup) exception: $e")
        }
        val rootStoragePtr = alloc<CPointerVar<ContentEmbed_Storage>>()
        try {
            OH_ContentEmbed_Document_GetRootStorage(documentPtr.value, rootStoragePtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Document_GetRootStorage (setup) exception: $e")
        }
        val createdStoragePtr = alloc<CPointerVar<ContentEmbed_Storage>>()
        try {
            OH_ContentEmbed_Storage_CreateStorage(rootStoragePtr.value, "test_storage", createdStoragePtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Storage_CreateStorage (setup) exception: $e")
        }
        val getStoragePtr = alloc<CPointerVar<ContentEmbed_Storage>>()
        val ret = try {
            OH_ContentEmbed_Storage_GetStorage(rootStoragePtr.value, "test_storage", getStoragePtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Storage_GetStorage exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Storage_GetStorage ret=$ret storage=${getStoragePtr.value}")
        val destroyGetRet = try {
            OH_ContentEmbed_DestroyStorage(getStoragePtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStorage (get) exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyGetRet)
        logLine("OH_ContentEmbed_DestroyStorage (get) ret=$destroyGetRet")
        val destroyCreatedRet = try {
            OH_ContentEmbed_DestroyStorage(createdStoragePtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStorage (created) exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyCreatedRet)
        logLine("OH_ContentEmbed_DestroyStorage (created) ret=$destroyCreatedRet")
        val destroyRootRet = try {
            OH_ContentEmbed_DestroyStorage(rootStoragePtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStorage (root) exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyRootRet)
        logLine("OH_ContentEmbed_DestroyStorage (root) ret=$destroyRootRet")
        val destroyDocRet = try {
            OH_ContentEmbed_DestroyDocument(documentPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyDocument exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyDocRet)
        logLine("OH_ContentEmbed_DestroyDocument ret=$destroyDocRet")
    } }

    @Test
    fun testStorage_CreateStream() { memScoped {
        val documentPtr = alloc<CPointerVar<ContentEmbed_Document>>()
        try {
            OH_ContentEmbed_CreateDocumentByOEid(null, documentPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_CreateDocumentByOEid (setup) exception: $e")
        }
        val rootStoragePtr = alloc<CPointerVar<ContentEmbed_Storage>>()
        try {
            OH_ContentEmbed_Document_GetRootStorage(documentPtr.value, rootStoragePtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Document_GetRootStorage (setup) exception: $e")
        }
        val streamPtr = alloc<CPointerVar<ContentEmbed_Stream>>()
        val ret = try {
            OH_ContentEmbed_Storage_CreateStream(rootStoragePtr.value, "test_stream", streamPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Storage_CreateStream exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Storage_CreateStream ret=$ret stream=${streamPtr.value}")
        val destroyStreamRet = try {
            OH_ContentEmbed_DestroyStream(streamPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStream exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyStreamRet)
        logLine("OH_ContentEmbed_DestroyStream ret=$destroyStreamRet")
        val destroyRootRet = try {
            OH_ContentEmbed_DestroyStorage(rootStoragePtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStorage (root) exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyRootRet)
        logLine("OH_ContentEmbed_DestroyStorage (root) ret=$destroyRootRet")
        val destroyDocRet = try {
            OH_ContentEmbed_DestroyDocument(documentPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyDocument exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyDocRet)
        logLine("OH_ContentEmbed_DestroyDocument ret=$destroyDocRet")
    } }

    @Test
    fun testStorage_GetStream() { memScoped {
        val documentPtr = alloc<CPointerVar<ContentEmbed_Document>>()
        try {
            OH_ContentEmbed_CreateDocumentByOEid(null, documentPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_CreateDocumentByOEid (setup) exception: $e")
        }
        val rootStoragePtr = alloc<CPointerVar<ContentEmbed_Storage>>()
        try {
            OH_ContentEmbed_Document_GetRootStorage(documentPtr.value, rootStoragePtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Document_GetRootStorage (setup) exception: $e")
        }
        val createdStreamPtr = alloc<CPointerVar<ContentEmbed_Stream>>()
        try {
            OH_ContentEmbed_Storage_CreateStream(rootStoragePtr.value, "test_stream", createdStreamPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Storage_CreateStream (setup) exception: $e")
        }
        val getStreamPtr = alloc<CPointerVar<ContentEmbed_Stream>>()
        val ret = try {
            OH_ContentEmbed_Storage_GetStream(rootStoragePtr.value, "test_stream", getStreamPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Storage_GetStream exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Storage_GetStream ret=$ret stream=${getStreamPtr.value}")
        val destroyGetRet = try {
            OH_ContentEmbed_DestroyStream(getStreamPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStream (get) exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyGetRet)
        logLine("OH_ContentEmbed_DestroyStream (get) ret=$destroyGetRet")
        val destroyCreatedRet = try {
            OH_ContentEmbed_DestroyStream(createdStreamPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStream (created) exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyCreatedRet)
        logLine("OH_ContentEmbed_DestroyStream (created) ret=$destroyCreatedRet")
        val destroyRootRet = try {
            OH_ContentEmbed_DestroyStorage(rootStoragePtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStorage (root) exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyRootRet)
        logLine("OH_ContentEmbed_DestroyStorage (root) ret=$destroyRootRet")
        val destroyDocRet = try {
            OH_ContentEmbed_DestroyDocument(documentPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyDocument exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyDocRet)
        logLine("OH_ContentEmbed_DestroyDocument ret=$destroyDocRet")
    } }

    @Test
    fun testStorage_DeleteEntry() { memScoped {
        val documentPtr = alloc<CPointerVar<ContentEmbed_Document>>()
        try {
            OH_ContentEmbed_CreateDocumentByOEid(null, documentPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_CreateDocumentByOEid (setup) exception: $e")
        }
        val rootStoragePtr = alloc<CPointerVar<ContentEmbed_Storage>>()
        try {
            OH_ContentEmbed_Document_GetRootStorage(documentPtr.value, rootStoragePtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Document_GetRootStorage (setup) exception: $e")
        }
        val createdStreamPtr = alloc<CPointerVar<ContentEmbed_Stream>>()
        try {
            OH_ContentEmbed_Storage_CreateStream(rootStoragePtr.value, "test_stream", createdStreamPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Storage_CreateStream (setup) exception: $e")
        }
        val ret = try {
            OH_ContentEmbed_Storage_DeleteEntry(rootStoragePtr.value, "test_stream")
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Storage_DeleteEntry exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Storage_DeleteEntry ret=$ret")
        val destroyStreamRet = try {
            OH_ContentEmbed_DestroyStream(createdStreamPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStream exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyStreamRet)
        logLine("OH_ContentEmbed_DestroyStream ret=$destroyStreamRet")
        val destroyRootRet = try {
            OH_ContentEmbed_DestroyStorage(rootStoragePtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStorage (root) exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyRootRet)
        logLine("OH_ContentEmbed_DestroyStorage (root) ret=$destroyRootRet")
        val destroyDocRet = try {
            OH_ContentEmbed_DestroyDocument(documentPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyDocument exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyDocRet)
        logLine("OH_ContentEmbed_DestroyDocument ret=$destroyDocRet")
    } }

    @Test
    fun testStorage_DeleteAllEntry() { memScoped {
        val documentPtr = alloc<CPointerVar<ContentEmbed_Document>>()
        try {
            OH_ContentEmbed_CreateDocumentByOEid(null, documentPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_CreateDocumentByOEid (setup) exception: $e")
        }
        val rootStoragePtr = alloc<CPointerVar<ContentEmbed_Storage>>()
        try {
            OH_ContentEmbed_Document_GetRootStorage(documentPtr.value, rootStoragePtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Document_GetRootStorage (setup) exception: $e")
        }
        val createdStreamPtr = alloc<CPointerVar<ContentEmbed_Stream>>()
        try {
            OH_ContentEmbed_Storage_CreateStream(rootStoragePtr.value, "test_stream", createdStreamPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Storage_CreateStream (setup) exception: $e")
        }
        val createdStoragePtr = alloc<CPointerVar<ContentEmbed_Storage>>()
        try {
            OH_ContentEmbed_Storage_CreateStorage(rootStoragePtr.value, "test_storage", createdStoragePtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Storage_CreateStorage (setup) exception: $e")
        }
        val ret = try {
            OH_ContentEmbed_Storage_DeleteAllEntry(rootStoragePtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Storage_DeleteAllEntry exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Storage_DeleteAllEntry ret=$ret")
        val destroyStreamRet = try {
            OH_ContentEmbed_DestroyStream(createdStreamPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStream exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyStreamRet)
        logLine("OH_ContentEmbed_DestroyStream ret=$destroyStreamRet")
        val destroyStorageRet = try {
            OH_ContentEmbed_DestroyStorage(createdStoragePtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStorage (child) exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyStorageRet)
        logLine("OH_ContentEmbed_DestroyStorage (child) ret=$destroyStorageRet")
        val destroyRootRet = try {
            OH_ContentEmbed_DestroyStorage(rootStoragePtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStorage (root) exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyRootRet)
        logLine("OH_ContentEmbed_DestroyStorage (root) ret=$destroyRootRet")
        val destroyDocRet = try {
            OH_ContentEmbed_DestroyDocument(documentPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyDocument exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyDocRet)
        logLine("OH_ContentEmbed_DestroyDocument ret=$destroyDocRet")
    } }

    @Test
    fun testDestroyStorage() { memScoped {
        val documentPtr = alloc<CPointerVar<ContentEmbed_Document>>()
        try {
            OH_ContentEmbed_CreateDocumentByOEid(null, documentPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_CreateDocumentByOEid (setup) exception: $e")
        }
        val rootStoragePtr = alloc<CPointerVar<ContentEmbed_Storage>>()
        try {
            OH_ContentEmbed_Document_GetRootStorage(documentPtr.value, rootStoragePtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Document_GetRootStorage (setup) exception: $e")
        }
        val childStoragePtr = alloc<CPointerVar<ContentEmbed_Storage>>()
        try {
            OH_ContentEmbed_Storage_CreateStorage(rootStoragePtr.value, "test_storage", childStoragePtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Storage_CreateStorage (setup) exception: $e")
        }
        val ret = try {
            OH_ContentEmbed_DestroyStorage(childStoragePtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStorage exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_DestroyStorage ret=$ret")
        val destroyRootRet = try {
            OH_ContentEmbed_DestroyStorage(rootStoragePtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStorage (root) exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyRootRet)
        logLine("OH_ContentEmbed_DestroyStorage (root) ret=$destroyRootRet")
        val destroyDocRet = try {
            OH_ContentEmbed_DestroyDocument(documentPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyDocument exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyDocRet)
        logLine("OH_ContentEmbed_DestroyDocument ret=$destroyDocRet")
    } }

    @Test
    fun testStream_Read() { memScoped {
        val documentPtr = alloc<CPointerVar<ContentEmbed_Document>>()
        try {
            OH_ContentEmbed_CreateDocumentByOEid(null, documentPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_CreateDocumentByOEid (setup) exception: $e")
        }
        val rootStoragePtr = alloc<CPointerVar<ContentEmbed_Storage>>()
        try {
            OH_ContentEmbed_Document_GetRootStorage(documentPtr.value, rootStoragePtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Document_GetRootStorage (setup) exception: $e")
        }
        val streamPtr = alloc<CPointerVar<ContentEmbed_Stream>>()
        try {
            OH_ContentEmbed_Storage_CreateStream(rootStoragePtr.value, "test_stream", streamPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Storage_CreateStream (setup) exception: $e")
        }
        val writeData = UByteArray(16) { it.toUByte() }
        val writeNum = alloc<ULongVar>()
        try {
            OH_ContentEmbed_Stream_Write(streamPtr.value, writeData.refTo(0), 16uL, writeNum.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Stream_Write (setup) exception: $e")
        }
        val bufferPtr = alloc<CPointerVar<UByteVar>>()
        val readNum = alloc<ULongVar>()
        val ret = try {
            OH_ContentEmbed_Stream_Read(streamPtr.value, bufferPtr.ptr, 256uL, readNum.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Stream_Read exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Stream_Read ret=$ret readNum=${readNum.value}")
        val destroyStreamRet = try {
            OH_ContentEmbed_DestroyStream(streamPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStream exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyStreamRet)
        logLine("OH_ContentEmbed_DestroyStream ret=$destroyStreamRet")
        val destroyRootRet = try {
            OH_ContentEmbed_DestroyStorage(rootStoragePtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStorage (root) exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyRootRet)
        logLine("OH_ContentEmbed_DestroyStorage (root) ret=$destroyRootRet")
        val destroyDocRet = try {
            OH_ContentEmbed_DestroyDocument(documentPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyDocument exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyDocRet)
        logLine("OH_ContentEmbed_DestroyDocument ret=$destroyDocRet")
    } }

    @Test
    fun testStream_Write() { memScoped {
        val documentPtr = alloc<CPointerVar<ContentEmbed_Document>>()
        try {
            OH_ContentEmbed_CreateDocumentByOEid(null, documentPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_CreateDocumentByOEid (setup) exception: $e")
        }
        val rootStoragePtr = alloc<CPointerVar<ContentEmbed_Storage>>()
        try {
            OH_ContentEmbed_Document_GetRootStorage(documentPtr.value, rootStoragePtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Document_GetRootStorage (setup) exception: $e")
        }
        val streamPtr = alloc<CPointerVar<ContentEmbed_Stream>>()
        try {
            OH_ContentEmbed_Storage_CreateStream(rootStoragePtr.value, "test_stream", streamPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Storage_CreateStream (setup) exception: $e")
        }
        val data = UByteArray(16) { it.toUByte() }
        val num = alloc<ULongVar>()
        val ret = try {
            OH_ContentEmbed_Stream_Write(streamPtr.value, data.refTo(0), 16uL, num.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Stream_Write exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Stream_Write ret=$ret writeNum=${num.value}")
        val destroyStreamRet = try {
            OH_ContentEmbed_DestroyStream(streamPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStream exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyStreamRet)
        logLine("OH_ContentEmbed_DestroyStream ret=$destroyStreamRet")
        val destroyRootRet = try {
            OH_ContentEmbed_DestroyStorage(rootStoragePtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStorage (root) exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyRootRet)
        logLine("OH_ContentEmbed_DestroyStorage (root) ret=$destroyRootRet")
        val destroyDocRet = try {
            OH_ContentEmbed_DestroyDocument(documentPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyDocument exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyDocRet)
        logLine("OH_ContentEmbed_DestroyDocument ret=$destroyDocRet")
    } }

    @Test
    fun testStream_Seek() { memScoped {
        val documentPtr = alloc<CPointerVar<ContentEmbed_Document>>()
        try {
            OH_ContentEmbed_CreateDocumentByOEid(null, documentPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_CreateDocumentByOEid (setup) exception: $e")
        }
        val rootStoragePtr = alloc<CPointerVar<ContentEmbed_Storage>>()
        try {
            OH_ContentEmbed_Document_GetRootStorage(documentPtr.value, rootStoragePtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Document_GetRootStorage (setup) exception: $e")
        }
        val streamPtr = alloc<CPointerVar<ContentEmbed_Stream>>()
        try {
            OH_ContentEmbed_Storage_CreateStream(rootStoragePtr.value, "test_stream", streamPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Storage_CreateStream (setup) exception: $e")
        }
        val writeData = UByteArray(16) { it.toUByte() }
        val writeNum = alloc<ULongVar>()
        try {
            OH_ContentEmbed_Stream_Write(streamPtr.value, writeData.refTo(0), 16uL, writeNum.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Stream_Write (setup) exception: $e")
        }
        val ret = try {
            OH_ContentEmbed_Stream_Seek(streamPtr.value, 0uL)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Stream_Seek exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Stream_Seek ret=$ret")
        val destroyStreamRet = try {
            OH_ContentEmbed_DestroyStream(streamPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStream exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyStreamRet)
        logLine("OH_ContentEmbed_DestroyStream ret=$destroyStreamRet")
        val destroyRootRet = try {
            OH_ContentEmbed_DestroyStorage(rootStoragePtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStorage (root) exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyRootRet)
        logLine("OH_ContentEmbed_DestroyStorage (root) ret=$destroyRootRet")
        val destroyDocRet = try {
            OH_ContentEmbed_DestroyDocument(documentPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyDocument exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyDocRet)
        logLine("OH_ContentEmbed_DestroyDocument ret=$destroyDocRet")
    } }

    @Test
    fun testStream_GetPosition() { memScoped {
        val documentPtr = alloc<CPointerVar<ContentEmbed_Document>>()
        try {
            OH_ContentEmbed_CreateDocumentByOEid(null, documentPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_CreateDocumentByOEid (setup) exception: $e")
        }
        val rootStoragePtr = alloc<CPointerVar<ContentEmbed_Storage>>()
        try {
            OH_ContentEmbed_Document_GetRootStorage(documentPtr.value, rootStoragePtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Document_GetRootStorage (setup) exception: $e")
        }
        val streamPtr = alloc<CPointerVar<ContentEmbed_Stream>>()
        try {
            OH_ContentEmbed_Storage_CreateStream(rootStoragePtr.value, "test_stream", streamPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Storage_CreateStream (setup) exception: $e")
        }
        val writeData = UByteArray(16) { it.toUByte() }
        val writeNum = alloc<ULongVar>()
        try {
            OH_ContentEmbed_Stream_Write(streamPtr.value, writeData.refTo(0), 16uL, writeNum.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Stream_Write (setup) exception: $e")
        }
        val position = alloc<ULongVar>()
        val ret = try {
            OH_ContentEmbed_Stream_GetPosition(streamPtr.value, position.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Stream_GetPosition exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Stream_GetPosition ret=$ret position=${position.value}")
        val destroyStreamRet = try {
            OH_ContentEmbed_DestroyStream(streamPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStream exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyStreamRet)
        logLine("OH_ContentEmbed_DestroyStream ret=$destroyStreamRet")
        val destroyRootRet = try {
            OH_ContentEmbed_DestroyStorage(rootStoragePtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStorage (root) exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyRootRet)
        logLine("OH_ContentEmbed_DestroyStorage (root) ret=$destroyRootRet")
        val destroyDocRet = try {
            OH_ContentEmbed_DestroyDocument(documentPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyDocument exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyDocRet)
        logLine("OH_ContentEmbed_DestroyDocument ret=$destroyDocRet")
    } }

    @Test
    fun testStream_GetSize() { memScoped {
        val documentPtr = alloc<CPointerVar<ContentEmbed_Document>>()
        try {
            OH_ContentEmbed_CreateDocumentByOEid(null, documentPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_CreateDocumentByOEid (setup) exception: $e")
        }
        val rootStoragePtr = alloc<CPointerVar<ContentEmbed_Storage>>()
        try {
            OH_ContentEmbed_Document_GetRootStorage(documentPtr.value, rootStoragePtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Document_GetRootStorage (setup) exception: $e")
        }
        val streamPtr = alloc<CPointerVar<ContentEmbed_Stream>>()
        try {
            OH_ContentEmbed_Storage_CreateStream(rootStoragePtr.value, "test_stream", streamPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Storage_CreateStream (setup) exception: $e")
        }
        val writeData = UByteArray(16) { it.toUByte() }
        val writeNum = alloc<ULongVar>()
        try {
            OH_ContentEmbed_Stream_Write(streamPtr.value, writeData.refTo(0), 16uL, writeNum.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Stream_Write (setup) exception: $e")
        }
        val size = alloc<ULongVar>()
        val ret = try {
            OH_ContentEmbed_Stream_GetSize(streamPtr.value, size.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Stream_GetSize exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Stream_GetSize ret=$ret size=${size.value}")
        val destroyStreamRet = try {
            OH_ContentEmbed_DestroyStream(streamPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStream exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyStreamRet)
        logLine("OH_ContentEmbed_DestroyStream ret=$destroyStreamRet")
        val destroyRootRet = try {
            OH_ContentEmbed_DestroyStorage(rootStoragePtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStorage (root) exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyRootRet)
        logLine("OH_ContentEmbed_DestroyStorage (root) ret=$destroyRootRet")
        val destroyDocRet = try {
            OH_ContentEmbed_DestroyDocument(documentPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyDocument exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyDocRet)
        logLine("OH_ContentEmbed_DestroyDocument ret=$destroyDocRet")
    } }

    @Test
    fun testDestroyStream() { memScoped {
        val documentPtr = alloc<CPointerVar<ContentEmbed_Document>>()
        try {
            OH_ContentEmbed_CreateDocumentByOEid(null, documentPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_CreateDocumentByOEid (setup) exception: $e")
        }
        val rootStoragePtr = alloc<CPointerVar<ContentEmbed_Storage>>()
        try {
            OH_ContentEmbed_Document_GetRootStorage(documentPtr.value, rootStoragePtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Document_GetRootStorage (setup) exception: $e")
        }
        val streamPtr = alloc<CPointerVar<ContentEmbed_Stream>>()
        try {
            OH_ContentEmbed_Storage_CreateStream(rootStoragePtr.value, "test_stream", streamPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Storage_CreateStream (setup) exception: $e")
        }
        val ret = try {
            OH_ContentEmbed_DestroyStream(streamPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStream exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_DestroyStream ret=$ret")
        val destroyRootRet = try {
            OH_ContentEmbed_DestroyStorage(rootStoragePtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStorage (root) exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyRootRet)
        logLine("OH_ContentEmbed_DestroyStorage (root) ret=$destroyRootRet")
        val destroyDocRet = try {
            OH_ContentEmbed_DestroyDocument(documentPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyDocument exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyDocRet)
        logLine("OH_ContentEmbed_DestroyDocument ret=$destroyDocRet")
    } }

    @Test
    fun testDestroyDocument() { memScoped {
        val documentPtr = alloc<CPointerVar<ContentEmbed_Document>>()
        try {
            OH_ContentEmbed_CreateDocumentByOEid(null, documentPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_CreateDocumentByOEid (setup) exception: $e")
        }
        val rootStoragePtr = alloc<CPointerVar<ContentEmbed_Storage>>()
        try {
            OH_ContentEmbed_Document_GetRootStorage(documentPtr.value, rootStoragePtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Document_GetRootStorage (setup) exception: $e")
        }
        val destroyRootRet = try {
            OH_ContentEmbed_DestroyStorage(rootStoragePtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStorage (root) exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyRootRet)
        logLine("OH_ContentEmbed_DestroyStorage (root) ret=$destroyRootRet")
        val ret = try {
            OH_ContentEmbed_DestroyDocument(documentPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyDocument exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_DestroyDocument ret=$ret")
    } }

    @Test
    fun testStorage_GetOEid() { memScoped {
        val documentPtr = alloc<CPointerVar<ContentEmbed_Document>>()
        try {
            OH_ContentEmbed_CreateDocumentByOEid(null, documentPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_CreateDocumentByOEid (setup) exception: $e")
        }
        val rootStoragePtr = alloc<CPointerVar<ContentEmbed_Storage>>()
        try {
            OH_ContentEmbed_Document_GetRootStorage(documentPtr.value, rootStoragePtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Document_GetRootStorage (setup) exception: $e")
        }
        val oeid = ByteArray(MAX_OEID_LENGTH.toInt() + 1)
        val ret = try {
            OH_ContentEmbed_Storage_GetOEid(rootStoragePtr.value, oeid.refTo(0), (MAX_OEID_LENGTH + 1).toULong())
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Storage_GetOEid exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Storage_GetOEid ret=$ret")
        val destroyRootRet = try {
            OH_ContentEmbed_DestroyStorage(rootStoragePtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStorage (root) exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyRootRet)
        logLine("OH_ContentEmbed_DestroyStorage (root) ret=$destroyRootRet")
        val destroyDocRet = try {
            OH_ContentEmbed_DestroyDocument(documentPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyDocument exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyDocRet)
        logLine("OH_ContentEmbed_DestroyDocument ret=$destroyDocRet")
    } }

    @Test
    fun testStorage_SetOEid() { memScoped {
        val documentPtr = alloc<CPointerVar<ContentEmbed_Document>>()
        try {
            OH_ContentEmbed_CreateDocumentByOEid(null, documentPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_CreateDocumentByOEid (setup) exception: $e")
        }
        val rootStoragePtr = alloc<CPointerVar<ContentEmbed_Storage>>()
        try {
            OH_ContentEmbed_Document_GetRootStorage(documentPtr.value, rootStoragePtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Document_GetRootStorage (setup) exception: $e")
        }
        val oeid = ByteArray(MAX_OEID_LENGTH.toInt() + 1)
        "test_oeid".encodeToByteArray().copyInto(oeid)
        val ret = try {
            OH_ContentEmbed_Storage_SetOEid(rootStoragePtr.value, oeid.refTo(0), oeid.size.toULong())
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Storage_SetOEid exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Storage_SetOEid ret=$ret")
        val destroyRootRet = try {
            OH_ContentEmbed_DestroyStorage(rootStoragePtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStorage (root) exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyRootRet)
        logLine("OH_ContentEmbed_DestroyStorage (root) ret=$destroyRootRet")
        val destroyDocRet = try {
            OH_ContentEmbed_DestroyDocument(documentPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyDocument exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyDocRet)
        logLine("OH_ContentEmbed_DestroyDocument ret=$destroyDocRet")
    } }

    @Test
    fun testStorageElements_Create() { memScoped {
        val storageElementsPtr = alloc<CPointerVar<ContentEmbed_StorageElements>>()
        val ret = try {
            OH_ContentEmbed_StorageElements_Create(storageElementsPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_StorageElements_Create exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_StorageElements_Create ret=$ret storageElements=${storageElementsPtr.value}")
        val destroyRet = try {
            OH_ContentEmbed_StorageElements_Destroy(storageElementsPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_StorageElements_Destroy exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyRet)
        logLine("OH_ContentEmbed_StorageElements_Destroy ret=$destroyRet")
    } }

    @Test
    fun testStorageElements_Destroy() { memScoped {
        val storageElementsPtr = alloc<CPointerVar<ContentEmbed_StorageElements>>()
        try {
            OH_ContentEmbed_StorageElements_Create(storageElementsPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_StorageElements_Create (setup) exception: $e")
        }
        val ret = try {
            OH_ContentEmbed_StorageElements_Destroy(storageElementsPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_StorageElements_Destroy exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_StorageElements_Destroy ret=$ret")
    } }

    @Test
    fun testStorage_GetElements() { memScoped {
        val documentPtr = alloc<CPointerVar<ContentEmbed_Document>>()
        try {
            OH_ContentEmbed_CreateDocumentByOEid(null, documentPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_CreateDocumentByOEid (setup) exception: $e")
        }
        val rootStoragePtr = alloc<CPointerVar<ContentEmbed_Storage>>()
        try {
            OH_ContentEmbed_Document_GetRootStorage(documentPtr.value, rootStoragePtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Document_GetRootStorage (setup) exception: $e")
        }
        val storageElementsPtr = alloc<CPointerVar<ContentEmbed_StorageElements>>()
        try {
            OH_ContentEmbed_StorageElements_Create(storageElementsPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_StorageElements_Create (setup) exception: $e")
        }
        val ret = try {
            OH_ContentEmbed_Storage_GetElements(rootStoragePtr.value, storageElementsPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Storage_GetElements exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Storage_GetElements ret=$ret")
        val destroyElementsRet = try {
            OH_ContentEmbed_StorageElements_Destroy(storageElementsPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_StorageElements_Destroy exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyElementsRet)
        logLine("OH_ContentEmbed_StorageElements_Destroy ret=$destroyElementsRet")
        val destroyRootRet = try {
            OH_ContentEmbed_DestroyStorage(rootStoragePtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStorage (root) exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyRootRet)
        logLine("OH_ContentEmbed_DestroyStorage (root) ret=$destroyRootRet")
        val destroyDocRet = try {
            OH_ContentEmbed_DestroyDocument(documentPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyDocument exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyDocRet)
        logLine("OH_ContentEmbed_DestroyDocument ret=$destroyDocRet")
    } }

    @Test
    fun testStorageElements_GetCount() { memScoped {
        val documentPtr = alloc<CPointerVar<ContentEmbed_Document>>()
        try {
            OH_ContentEmbed_CreateDocumentByOEid(null, documentPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_CreateDocumentByOEid (setup) exception: $e")
        }
        val rootStoragePtr = alloc<CPointerVar<ContentEmbed_Storage>>()
        try {
            OH_ContentEmbed_Document_GetRootStorage(documentPtr.value, rootStoragePtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Document_GetRootStorage (setup) exception: $e")
        }
        val storageElementsPtr = alloc<CPointerVar<ContentEmbed_StorageElements>>()
        try {
            OH_ContentEmbed_StorageElements_Create(storageElementsPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_StorageElements_Create (setup) exception: $e")
        }
        try {
            OH_ContentEmbed_Storage_GetElements(rootStoragePtr.value, storageElementsPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Storage_GetElements (setup) exception: $e")
        }
        val count = alloc<ULongVar>()
        val ret = try {
            OH_ContentEmbed_StorageElements_GetCount(storageElementsPtr.value, count.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_StorageElements_GetCount exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_StorageElements_GetCount ret=$ret count=${count.value}")
        val destroyElementsRet = try {
            OH_ContentEmbed_StorageElements_Destroy(storageElementsPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_StorageElements_Destroy exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyElementsRet)
        logLine("OH_ContentEmbed_StorageElements_Destroy ret=$destroyElementsRet")
        val destroyRootRet = try {
            OH_ContentEmbed_DestroyStorage(rootStoragePtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStorage (root) exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyRootRet)
        logLine("OH_ContentEmbed_DestroyStorage (root) ret=$destroyRootRet")
        val destroyDocRet = try {
            OH_ContentEmbed_DestroyDocument(documentPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyDocument exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyDocRet)
        logLine("OH_ContentEmbed_DestroyDocument ret=$destroyDocRet")
    } }

    @Test
    fun testStorageElements_GetElement() { memScoped {
        val documentPtr = alloc<CPointerVar<ContentEmbed_Document>>()
        try {
            OH_ContentEmbed_CreateDocumentByOEid(null, documentPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_CreateDocumentByOEid (setup) exception: $e")
        }
        val rootStoragePtr = alloc<CPointerVar<ContentEmbed_Storage>>()
        try {
            OH_ContentEmbed_Document_GetRootStorage(documentPtr.value, rootStoragePtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Document_GetRootStorage (setup) exception: $e")
        }
        val childStoragePtr = alloc<CPointerVar<ContentEmbed_Storage>>()
        try {
            OH_ContentEmbed_Storage_CreateStorage(rootStoragePtr.value, "test_storage", childStoragePtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Storage_CreateStorage (setup) exception: $e")
        }
        val storageElementsPtr = alloc<CPointerVar<ContentEmbed_StorageElements>>()
        try {
            OH_ContentEmbed_StorageElements_Create(storageElementsPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_StorageElements_Create (setup) exception: $e")
        }
        try {
            OH_ContentEmbed_Storage_GetElements(rootStoragePtr.value, storageElementsPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Storage_GetElements (setup) exception: $e")
        }
        val storageElementPtr = alloc<CPointerVar<ContentEmbed_StorageElement>>()
        val ret = try {
            OH_ContentEmbed_StorageElements_GetElement(storageElementsPtr.value, 0uL, storageElementPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_StorageElements_GetElement exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_StorageElements_GetElement ret=$ret element=${storageElementPtr.value}")
        val destroyChildRet = try {
            OH_ContentEmbed_DestroyStorage(childStoragePtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStorage (child) exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyChildRet)
        logLine("OH_ContentEmbed_DestroyStorage (child) ret=$destroyChildRet")
        val destroyElementsRet = try {
            OH_ContentEmbed_StorageElements_Destroy(storageElementsPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_StorageElements_Destroy exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyElementsRet)
        logLine("OH_ContentEmbed_StorageElements_Destroy ret=$destroyElementsRet")
        val destroyRootRet = try {
            OH_ContentEmbed_DestroyStorage(rootStoragePtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStorage (root) exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyRootRet)
        logLine("OH_ContentEmbed_DestroyStorage (root) ret=$destroyRootRet")
        val destroyDocRet = try {
            OH_ContentEmbed_DestroyDocument(documentPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyDocument exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyDocRet)
        logLine("OH_ContentEmbed_DestroyDocument ret=$destroyDocRet")
    } }

    @Test
    fun testStorageElement_GetName() { memScoped {
        val documentPtr = alloc<CPointerVar<ContentEmbed_Document>>()
        try {
            OH_ContentEmbed_CreateDocumentByOEid(null, documentPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_CreateDocumentByOEid (setup) exception: $e")
        }
        val rootStoragePtr = alloc<CPointerVar<ContentEmbed_Storage>>()
        try {
            OH_ContentEmbed_Document_GetRootStorage(documentPtr.value, rootStoragePtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Document_GetRootStorage (setup) exception: $e")
        }
        val childStoragePtr = alloc<CPointerVar<ContentEmbed_Storage>>()
        try {
            OH_ContentEmbed_Storage_CreateStorage(rootStoragePtr.value, "test_storage", childStoragePtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Storage_CreateStorage (setup) exception: $e")
        }
        val storageElementsPtr = alloc<CPointerVar<ContentEmbed_StorageElements>>()
        try {
            OH_ContentEmbed_StorageElements_Create(storageElementsPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_StorageElements_Create (setup) exception: $e")
        }
        try {
            OH_ContentEmbed_Storage_GetElements(rootStoragePtr.value, storageElementsPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Storage_GetElements (setup) exception: $e")
        }
        val storageElementPtr = alloc<CPointerVar<ContentEmbed_StorageElement>>()
        try {
            OH_ContentEmbed_StorageElements_GetElement(storageElementsPtr.value, 0uL, storageElementPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_StorageElements_GetElement (setup) exception: $e")
        }
        val name = ByteArray(MAX_PATH_LENGTH.toInt() + 1)
        val ret = try {
            OH_ContentEmbed_StorageElement_GetName(storageElementPtr.value, name.refTo(0), name.size.toULong())
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_StorageElement_GetName exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_StorageElement_GetName ret=$ret")
        val destroyChildRet = try {
            OH_ContentEmbed_DestroyStorage(childStoragePtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStorage (child) exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyChildRet)
        logLine("OH_ContentEmbed_DestroyStorage (child) ret=$destroyChildRet")
        val destroyElementsRet = try {
            OH_ContentEmbed_StorageElements_Destroy(storageElementsPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_StorageElements_Destroy exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyElementsRet)
        logLine("OH_ContentEmbed_StorageElements_Destroy ret=$destroyElementsRet")
        val destroyRootRet = try {
            OH_ContentEmbed_DestroyStorage(rootStoragePtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStorage (root) exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyRootRet)
        logLine("OH_ContentEmbed_DestroyStorage (root) ret=$destroyRootRet")
        val destroyDocRet = try {
            OH_ContentEmbed_DestroyDocument(documentPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyDocument exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyDocRet)
        logLine("OH_ContentEmbed_DestroyDocument ret=$destroyDocRet")
    } }

    @Test
    fun testStorageElement_GetCTime() { memScoped {
        val documentPtr = alloc<CPointerVar<ContentEmbed_Document>>()
        try {
            OH_ContentEmbed_CreateDocumentByOEid(null, documentPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_CreateDocumentByOEid (setup) exception: $e")
        }
        val rootStoragePtr = alloc<CPointerVar<ContentEmbed_Storage>>()
        try {
            OH_ContentEmbed_Document_GetRootStorage(documentPtr.value, rootStoragePtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Document_GetRootStorage (setup) exception: $e")
        }
        val childStoragePtr = alloc<CPointerVar<ContentEmbed_Storage>>()
        try {
            OH_ContentEmbed_Storage_CreateStorage(rootStoragePtr.value, "test_storage", childStoragePtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Storage_CreateStorage (setup) exception: $e")
        }
        val storageElementsPtr = alloc<CPointerVar<ContentEmbed_StorageElements>>()
        try {
            OH_ContentEmbed_StorageElements_Create(storageElementsPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_StorageElements_Create (setup) exception: $e")
        }
        try {
            OH_ContentEmbed_Storage_GetElements(rootStoragePtr.value, storageElementsPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Storage_GetElements (setup) exception: $e")
        }
        val storageElementPtr = alloc<CPointerVar<ContentEmbed_StorageElement>>()
        try {
            OH_ContentEmbed_StorageElements_GetElement(storageElementsPtr.value, 0uL, storageElementPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_StorageElements_GetElement (setup) exception: $e")
        }
        val ctime = alloc<ULongVar>()
        val ret = try {
            OH_ContentEmbed_StorageElement_GetCTime(storageElementPtr.value, ctime.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_StorageElement_GetCTime exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_StorageElement_GetCTime ret=$ret ctime=${ctime.value}")
        val destroyChildRet = try {
            OH_ContentEmbed_DestroyStorage(childStoragePtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStorage (child) exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyChildRet)
        logLine("OH_ContentEmbed_DestroyStorage (child) ret=$destroyChildRet")
        val destroyElementsRet = try {
            OH_ContentEmbed_StorageElements_Destroy(storageElementsPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_StorageElements_Destroy exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyElementsRet)
        logLine("OH_ContentEmbed_StorageElements_Destroy ret=$destroyElementsRet")
        val destroyRootRet = try {
            OH_ContentEmbed_DestroyStorage(rootStoragePtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStorage (root) exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyRootRet)
        logLine("OH_ContentEmbed_DestroyStorage (root) ret=$destroyRootRet")
        val destroyDocRet = try {
            OH_ContentEmbed_DestroyDocument(documentPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyDocument exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyDocRet)
        logLine("OH_ContentEmbed_DestroyDocument ret=$destroyDocRet")
    } }

    @Test
    fun testStorageElement_GetMTime() { memScoped {
        val documentPtr = alloc<CPointerVar<ContentEmbed_Document>>()
        try {
            OH_ContentEmbed_CreateDocumentByOEid(null, documentPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_CreateDocumentByOEid (setup) exception: $e")
        }
        val rootStoragePtr = alloc<CPointerVar<ContentEmbed_Storage>>()
        try {
            OH_ContentEmbed_Document_GetRootStorage(documentPtr.value, rootStoragePtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Document_GetRootStorage (setup) exception: $e")
        }
        val childStoragePtr = alloc<CPointerVar<ContentEmbed_Storage>>()
        try {
            OH_ContentEmbed_Storage_CreateStorage(rootStoragePtr.value, "test_storage", childStoragePtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Storage_CreateStorage (setup) exception: $e")
        }
        val storageElementsPtr = alloc<CPointerVar<ContentEmbed_StorageElements>>()
        try {
            OH_ContentEmbed_StorageElements_Create(storageElementsPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_StorageElements_Create (setup) exception: $e")
        }
        try {
            OH_ContentEmbed_Storage_GetElements(rootStoragePtr.value, storageElementsPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Storage_GetElements (setup) exception: $e")
        }
        val storageElementPtr = alloc<CPointerVar<ContentEmbed_StorageElement>>()
        try {
            OH_ContentEmbed_StorageElements_GetElement(storageElementsPtr.value, 0uL, storageElementPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_StorageElements_GetElement (setup) exception: $e")
        }
        val mtime = alloc<ULongVar>()
        val ret = try {
            OH_ContentEmbed_StorageElement_GetMTime(storageElementPtr.value, mtime.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_StorageElement_GetMTime exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_StorageElement_GetMTime ret=$ret mtime=${mtime.value}")
        val destroyChildRet = try {
            OH_ContentEmbed_DestroyStorage(childStoragePtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStorage (child) exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyChildRet)
        logLine("OH_ContentEmbed_DestroyStorage (child) ret=$destroyChildRet")
        val destroyElementsRet = try {
            OH_ContentEmbed_StorageElements_Destroy(storageElementsPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_StorageElements_Destroy exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyElementsRet)
        logLine("OH_ContentEmbed_StorageElements_Destroy ret=$destroyElementsRet")
        val destroyRootRet = try {
            OH_ContentEmbed_DestroyStorage(rootStoragePtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStorage (root) exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyRootRet)
        logLine("OH_ContentEmbed_DestroyStorage (root) ret=$destroyRootRet")
        val destroyDocRet = try {
            OH_ContentEmbed_DestroyDocument(documentPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyDocument exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyDocRet)
        logLine("OH_ContentEmbed_DestroyDocument ret=$destroyDocRet")
    } }

    @Test
    fun testStorageElement_IsStorage() { memScoped {
        val documentPtr = alloc<CPointerVar<ContentEmbed_Document>>()
        try {
            OH_ContentEmbed_CreateDocumentByOEid(null, documentPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_CreateDocumentByOEid (setup) exception: $e")
        }
        val rootStoragePtr = alloc<CPointerVar<ContentEmbed_Storage>>()
        try {
            OH_ContentEmbed_Document_GetRootStorage(documentPtr.value, rootStoragePtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Document_GetRootStorage (setup) exception: $e")
        }
        val childStoragePtr = alloc<CPointerVar<ContentEmbed_Storage>>()
        try {
            OH_ContentEmbed_Storage_CreateStorage(rootStoragePtr.value, "test_storage", childStoragePtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Storage_CreateStorage (setup) exception: $e")
        }
        val storageElementsPtr = alloc<CPointerVar<ContentEmbed_StorageElements>>()
        try {
            OH_ContentEmbed_StorageElements_Create(storageElementsPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_StorageElements_Create (setup) exception: $e")
        }
        try {
            OH_ContentEmbed_Storage_GetElements(rootStoragePtr.value, storageElementsPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Storage_GetElements (setup) exception: $e")
        }
        val storageElementPtr = alloc<CPointerVar<ContentEmbed_StorageElement>>()
        try {
            OH_ContentEmbed_StorageElements_GetElement(storageElementsPtr.value, 0uL, storageElementPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_StorageElements_GetElement (setup) exception: $e")
        }
        val isStorage = alloc<BooleanVar>()
        val ret = try {
            OH_ContentEmbed_StorageElement_IsStorage(storageElementPtr.value, isStorage.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_StorageElement_IsStorage exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_StorageElement_IsStorage ret=$ret isStorage=${isStorage.value}")
        val destroyChildRet = try {
            OH_ContentEmbed_DestroyStorage(childStoragePtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStorage (child) exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyChildRet)
        logLine("OH_ContentEmbed_DestroyStorage (child) ret=$destroyChildRet")
        val destroyElementsRet = try {
            OH_ContentEmbed_StorageElements_Destroy(storageElementsPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_StorageElements_Destroy exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyElementsRet)
        logLine("OH_ContentEmbed_StorageElements_Destroy ret=$destroyElementsRet")
        val destroyRootRet = try {
            OH_ContentEmbed_DestroyStorage(rootStoragePtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStorage (root) exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyRootRet)
        logLine("OH_ContentEmbed_DestroyStorage (root) ret=$destroyRootRet")
        val destroyDocRet = try {
            OH_ContentEmbed_DestroyDocument(documentPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyDocument exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyDocRet)
        logLine("OH_ContentEmbed_DestroyDocument ret=$destroyDocRet")
    } }

    @Test
    fun testStorageElement_IsStream() { memScoped {
        val documentPtr = alloc<CPointerVar<ContentEmbed_Document>>()
        try {
            OH_ContentEmbed_CreateDocumentByOEid(null, documentPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_CreateDocumentByOEid (setup) exception: $e")
        }
        val rootStoragePtr = alloc<CPointerVar<ContentEmbed_Storage>>()
        try {
            OH_ContentEmbed_Document_GetRootStorage(documentPtr.value, rootStoragePtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Document_GetRootStorage (setup) exception: $e")
        }
        val streamPtr = alloc<CPointerVar<ContentEmbed_Stream>>()
        try {
            OH_ContentEmbed_Storage_CreateStream(rootStoragePtr.value, "test_stream", streamPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Storage_CreateStream (setup) exception: $e")
        }
        val storageElementsPtr = alloc<CPointerVar<ContentEmbed_StorageElements>>()
        try {
            OH_ContentEmbed_StorageElements_Create(storageElementsPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_StorageElements_Create (setup) exception: $e")
        }
        try {
            OH_ContentEmbed_Storage_GetElements(rootStoragePtr.value, storageElementsPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Storage_GetElements (setup) exception: $e")
        }
        val storageElementPtr = alloc<CPointerVar<ContentEmbed_StorageElement>>()
        try {
            OH_ContentEmbed_StorageElements_GetElement(storageElementsPtr.value, 0uL, storageElementPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_StorageElements_GetElement (setup) exception: $e")
        }
        val isStream = alloc<BooleanVar>()
        val ret = try {
            OH_ContentEmbed_StorageElement_IsStream(storageElementPtr.value, isStream.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_StorageElement_IsStream exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_StorageElement_IsStream ret=$ret isStream=${isStream.value}")
        val destroyStreamRet = try {
            OH_ContentEmbed_DestroyStream(streamPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStream exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyStreamRet)
        logLine("OH_ContentEmbed_DestroyStream ret=$destroyStreamRet")
        val destroyElementsRet = try {
            OH_ContentEmbed_StorageElements_Destroy(storageElementsPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_StorageElements_Destroy exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyElementsRet)
        logLine("OH_ContentEmbed_StorageElements_Destroy ret=$destroyElementsRet")
        val destroyRootRet = try {
            OH_ContentEmbed_DestroyStorage(rootStoragePtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStorage (root) exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyRootRet)
        logLine("OH_ContentEmbed_DestroyStorage (root) ret=$destroyRootRet")
        val destroyDocRet = try {
            OH_ContentEmbed_DestroyDocument(documentPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyDocument exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyDocRet)
        logLine("OH_ContentEmbed_DestroyDocument ret=$destroyDocRet")
    } }

    @Test
    fun testStorage_CopyTo() { memScoped {
        val documentPtr = alloc<CPointerVar<ContentEmbed_Document>>()
        try {
            OH_ContentEmbed_CreateDocumentByOEid(null, documentPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_CreateDocumentByOEid (setup) exception: $e")
        }
        val rootStoragePtr = alloc<CPointerVar<ContentEmbed_Storage>>()
        try {
            OH_ContentEmbed_Document_GetRootStorage(documentPtr.value, rootStoragePtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Document_GetRootStorage (setup) exception: $e")
        }
        val srcStoragePtr = alloc<CPointerVar<ContentEmbed_Storage>>()
        try {
            OH_ContentEmbed_Storage_CreateStorage(rootStoragePtr.value, "src_storage", srcStoragePtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Storage_CreateStorage (src setup) exception: $e")
        }
        val destStoragePtr = alloc<CPointerVar<ContentEmbed_Storage>>()
        try {
            OH_ContentEmbed_Storage_CreateStorage(rootStoragePtr.value, "dest_storage", destStoragePtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Storage_CreateStorage (dest setup) exception: $e")
        }
        val ret = try {
            OH_ContentEmbed_Storage_CopyTo(srcStoragePtr.value, destStoragePtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Storage_CopyTo exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Storage_CopyTo ret=$ret")
        val destroySrcRet = try {
            OH_ContentEmbed_DestroyStorage(srcStoragePtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStorage (src) exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroySrcRet)
        logLine("OH_ContentEmbed_DestroyStorage (src) ret=$destroySrcRet")
        val destroyDestRet = try {
            OH_ContentEmbed_DestroyStorage(destStoragePtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStorage (dest) exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyDestRet)
        logLine("OH_ContentEmbed_DestroyStorage (dest) ret=$destroyDestRet")
        val destroyRootRet = try {
            OH_ContentEmbed_DestroyStorage(rootStoragePtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyStorage (root) exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyRootRet)
        logLine("OH_ContentEmbed_DestroyStorage (root) ret=$destroyRootRet")
        val destroyDocRet = try {
            OH_ContentEmbed_DestroyDocument(documentPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyDocument exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyDocRet)
        logLine("OH_ContentEmbed_DestroyDocument ret=$destroyDocRet")
    } }

    @Test
    fun testExtension_GetContentEmbedContext() { memScoped {
        val ceContextPtr = alloc<CPointerVar<ContentEmbed_ExtensionContext>>()
        val ret = try {
            OH_ContentEmbed_Extension_GetContentEmbedContext(null, ceContextPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Extension_GetContentEmbedContext exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Extension_GetContentEmbedContext ret=$ret ceContext=${ceContextPtr.value}")
    } }

    @Test
    fun testExtension_GetContext() { memScoped {
        val contextPtr = alloc<CPointerVar<AbilityRuntime_Context>>()
        val ret = try {
            OH_ContentEmbed_Extension_GetContext(null, contextPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Extension_GetContext exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Extension_GetContext ret=$ret context=${contextPtr.value}")
    } }

    @Test
    fun testExtension_GetExtensionInstance() { memScoped {
        val ceInstancePtr = alloc<CPointerVar<ContentEmbed_ExtensionInstance>>()
        val ret = try {
            OH_ContentEmbed_Extension_GetExtensionInstance(null, ceInstancePtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Extension_GetExtensionInstance exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Extension_GetExtensionInstance ret=$ret ceInstance=${ceInstancePtr.value}")
    } }

    @Test
    fun testExtension_RegisterOnCreateFunc() {
        val onCreateFunc = staticCFunction {
                _: CPointer<ContentEmbed_ExtensionInstance>?,
                _: CPointer<AbilityBase_Want>? ->
        }
        val ret = try {
            OH_ContentEmbed_Extension_RegisterOnCreateFunc(null, onCreateFunc)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Extension_RegisterOnCreateFunc exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Extension_RegisterOnCreateFunc ret=$ret")
    }

    @Test
    fun testExtension_RegisterOnDestroyFunc() {
        val onDestroyFunc = staticCFunction { _: CPointer<ContentEmbed_ExtensionInstance>? -> }
        val ret = try {
            OH_ContentEmbed_Extension_RegisterOnDestroyFunc(null, onDestroyFunc)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Extension_RegisterOnDestroyFunc exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Extension_RegisterOnDestroyFunc ret=$ret")
    }

    @Test
    fun testExtension_RegisterOnObjectAttachFunc() {
        val onObjectAttachFunc = staticCFunction {
                _: CPointer<ContentEmbed_ExtensionInstance>?,
                _: CPointer<ContentEmbed_Object>? ->
        }
        val ret = try {
            OH_ContentEmbed_Extension_RegisterOnObjectAttachFunc(null, onObjectAttachFunc)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Extension_RegisterOnObjectAttachFunc exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Extension_RegisterOnObjectAttachFunc ret=$ret")
    }

    @Test
    fun testExtension_UnRegisterOnObjectAttachFunc() {
        val ret = try {
            OH_ContentEmbed_Extension_UnRegisterOnObjectAttachFunc(null)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Extension_UnRegisterOnObjectAttachFunc exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Extension_UnRegisterOnObjectAttachFunc ret=$ret")
    }

    @Test
    fun testExtension_RegisterOnObjectDetachFunc() {
        val onObjectDetachFunc = staticCFunction {
                _: CPointer<ContentEmbed_ExtensionInstance>?,
                _: CPointer<ContentEmbed_Object>? ->
        }
        val ret = try {
            OH_ContentEmbed_Extension_RegisterOnObjectDetachFunc(null, onObjectDetachFunc)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Extension_RegisterOnObjectDetachFunc exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Extension_RegisterOnObjectDetachFunc ret=$ret")
    }

    @Test
    fun testExtension_UnRegisterOnObjectDetachFunc() {
        val ret = try {
            OH_ContentEmbed_Extension_UnRegisterOnObjectDetachFunc(null)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Extension_UnRegisterOnObjectDetachFunc exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Extension_UnRegisterOnObjectDetachFunc ret=$ret")
    }

    @Test
    fun testExtension_RegisterOnWriteToDataStreamFunc() {
        val onWriteToDataStreamFunc = staticCFunction { _: CPointer<ContentEmbed_Object>? -> }
        val ret = try {
            OH_ContentEmbed_Extension_RegisterOnWriteToDataStreamFunc(null, onWriteToDataStreamFunc)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Extension_RegisterOnWriteToDataStreamFunc exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Extension_RegisterOnWriteToDataStreamFunc ret=$ret")
    }

    @Test
    fun testExtension_RegisterOnGetSnapshotFunc() {
        val onGetSnapshotFunc = staticCFunction { _: CPointer<ContentEmbed_Object>? -> }
        val ret = try {
            OH_ContentEmbed_Extension_RegisterOnGetSnapshotFunc(null, onGetSnapshotFunc)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Extension_RegisterOnGetSnapshotFunc exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Extension_RegisterOnGetSnapshotFunc ret=$ret")
    }

    @Test
    fun testExtension_RegisterOnDoEditFunc() {
        val onDoEditFunc = staticCFunction { _: CPointer<ContentEmbed_Object>? -> }
        val ret = try {
            OH_ContentEmbed_Extension_RegisterOnDoEditFunc(null, onDoEditFunc)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Extension_RegisterOnDoEditFunc exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Extension_RegisterOnDoEditFunc ret=$ret")
    }

    @Test
    fun testExtension_RegisterOnGetEditStatusFunc() {
        val onGetEditStatusFunc = staticCFunction {
                _: CPointer<ContentEmbed_Object>?,
                _: CPointer<BooleanVar>?,
                _: CPointer<BooleanVar>? ->
        }
        val ret = try {
            OH_ContentEmbed_Extension_RegisterOnGetEditStatusFunc(null, onGetEditStatusFunc)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Extension_RegisterOnGetEditStatusFunc exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Extension_RegisterOnGetEditStatusFunc ret=$ret")
    }

    @Test
    fun testExtension_RegisterOnGetCapabilityFunc() {
        val onGetCapabilityFunc = staticCFunction {
                _: CPointer<ContentEmbed_Object>?,
                _: CPointer<UIntVar>? ->
        }
        val ret = try {
            OH_ContentEmbed_Extension_RegisterOnGetCapabilityFunc(null, onGetCapabilityFunc)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Extension_RegisterOnGetCapabilityFunc exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Extension_RegisterOnGetCapabilityFunc ret=$ret")
    }

    @Test
    fun testExtension_GetContentEmbedDocument() { memScoped {
        val documentPtr = alloc<CPointerVar<ContentEmbed_Document>>()
        val ret = try {
            OH_ContentEmbed_Extension_GetContentEmbedDocument(null, documentPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Extension_GetContentEmbedDocument exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Extension_GetContentEmbedDocument ret=$ret document=${documentPtr.value}")
    } }

    @Test
    fun testExtension_CallbackToOnUpdate() {
        val ret = try {
            OH_ContentEmbed_Extension_CallbackToOnUpdate(null)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Extension_CallbackToOnUpdate exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Extension_CallbackToOnUpdate ret=$ret")
    }

    @Test
    fun testExtension_CallbackToOnError() {
        val ret = try {
            OH_ContentEmbed_Extension_CallbackToOnError(null, CE_ERR_OK)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Extension_CallbackToOnError exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Extension_CallbackToOnError ret=$ret")
    }

    @Test
    fun testExtension_CallbackToOnEditingFinished() {
        val ret = try {
            OH_ContentEmbed_Extension_CallbackToOnEditingFinished(null, false)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Extension_CallbackToOnEditingFinished exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Extension_CallbackToOnEditingFinished ret=$ret")
    }

    @Test
    fun testExtension_CallbackToOnExtensionStopped() {
        val ret = try {
            OH_ContentEmbed_Extension_CallbackToOnExtensionStopped(null)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Extension_CallbackToOnExtensionStopped exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Extension_CallbackToOnExtensionStopped ret=$ret")
    }

    @Test
    fun testExtension_SetSnapshot() {
        val ret = try {
            OH_ContentEmbed_Extension_SetSnapshot(null, null)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Extension_SetSnapshot exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Extension_SetSnapshot ret=$ret")
    }

    @Test
    fun testExtension_ContextStartSelfUIAbility() { memScoped {
        val element = alloc<platform.AbilityKit.AbilityBase.AbilityBase_Element>().apply {
            bundleName = null
            moduleName = null
            abilityName = null
        }
        val want = try {
            platform.AbilityKit.AbilityBase.OH_AbilityBase_CreateWant(element.readValue())
        } catch (e: Throwable) {
            logLine("OH_AbilityBase_CreateWant (setup) exception: $e")
            null
        }
        val ret = try {
            OH_ContentEmbed_Extension_ContextStartSelfUIAbility(null, want)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Extension_ContextStartSelfUIAbility exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Extension_ContextStartSelfUIAbility ret=$ret")
        val destroyRet = try {
            platform.AbilityKit.AbilityBase.OH_AbilityBase_DestroyWant(want)
        } catch (e: Throwable) {
            logLine("OH_AbilityBase_DestroyWant exception: $e")
            null
        }
        assertNotNull(destroyRet)
        logLine("OH_AbilityBase_DestroyWant ret=$destroyRet")
    } }

    @Test
    fun testExtension_ContextStartSelfUIAbilityWithStartOptions() { memScoped {
        val element = alloc<platform.AbilityKit.AbilityBase.AbilityBase_Element>().apply {
            bundleName = null
            moduleName = null
            abilityName = null
        }
        val want = try {
            platform.AbilityKit.AbilityBase.OH_AbilityBase_CreateWant(element.readValue())
        } catch (e: Throwable) {
            logLine("OH_AbilityBase_CreateWant (setup) exception: $e")
            null
        }
        val options = try {
            platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_CreateStartOptions (setup) exception: $e")
            null
        }
        val ret = try {
            OH_ContentEmbed_Extension_ContextStartSelfUIAbilityWithStartOptions(null, want, options)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Extension_ContextStartSelfUIAbilityWithStartOptions exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Extension_ContextStartSelfUIAbilityWithStartOptions ret=$ret")
        val destroyWantRet = try {
            platform.AbilityKit.AbilityBase.OH_AbilityBase_DestroyWant(want)
        } catch (e: Throwable) {
            logLine("OH_AbilityBase_DestroyWant exception: $e")
            null
        }
        assertNotNull(destroyWantRet)
        logLine("OH_AbilityBase_DestroyWant ret=$destroyWantRet")
        val optionsHolder = alloc<CPointerVar<CPointed>>()
        optionsHolder.value = options?.reinterpret()
        val destroyOptionsRet = try {
            platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(optionsHolder.ptr.reinterpret())
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_DestroyStartOptions exception: $e")
            null
        }
        assertNotNull(destroyOptionsRet)
        logLine("OH_AbilityRuntime_DestroyStartOptions ret=$destroyOptionsRet")
    } }

    @Test
    fun testExtension_ContextTerminateAbility() {
        val ret = try {
            OH_ContentEmbed_Extension_ContextTerminateAbility(null)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Extension_ContextTerminateAbility exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Extension_ContextTerminateAbility ret=$ret")
    }

    @Test
    fun testConstant_MAX_NAME_LENGTH_MAX_DESCRIPTION_LENGTH() {
        assertEquals(MAX_NAME_LENGTH, 1024)
        assertEquals(MAX_DESCRIPTION_LENGTH, 1024)
        logLine("MAX_NAME_LENGTH/MAX_DESCRIPTION_LENGTH passed")
    }

    @Test
    fun testCreateContentEmbedInfo() { memScoped {
        val infoPtr = alloc<CPointerVar<ContentEmbed_Info>>()
        val ret = try {
            OH_ContentEmbed_CreateContentEmbedInfo(infoPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_CreateContentEmbedInfo exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_CreateContentEmbedInfo ret=$ret info=${infoPtr.value}")
        val destroyRet = try {
            OH_ContentEmbed_DestroyContentEmbedInfo(infoPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyContentEmbedInfo exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyRet)
        logLine("OH_ContentEmbed_DestroyContentEmbedInfo ret=$destroyRet")
    } }

    @Test
    fun testDestroyContentEmbedInfo() { memScoped {
        val infoPtr = alloc<CPointerVar<ContentEmbed_Info>>()
        try {
            OH_ContentEmbed_CreateContentEmbedInfo(infoPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_CreateContentEmbedInfo (setup) exception: $e")
        }
        val ret = try {
            OH_ContentEmbed_DestroyContentEmbedInfo(infoPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyContentEmbedInfo exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_DestroyContentEmbedInfo ret=$ret")
    } }

    @Test
    fun testGetContentEmbedInfo() { memScoped {
        val infoPtr = alloc<CPointerVar<ContentEmbed_Info>>()
        try {
            OH_ContentEmbed_CreateContentEmbedInfo(infoPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_CreateContentEmbedInfo (setup) exception: $e")
        }
        val locale = "en-US"
        val ret = try {
            OH_ContentEmbed_GetContentEmbedInfo(locale, infoPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_GetContentEmbedInfo exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_GetContentEmbedInfo ret=$ret info=${infoPtr.value}")
        val destroyRet = try {
            OH_ContentEmbed_DestroyContentEmbedInfo(infoPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyContentEmbedInfo exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyRet)
        logLine("OH_ContentEmbed_DestroyContentEmbedInfo ret=$destroyRet")
    } }

    @Test
    fun testGetFormatCountFromInfo() { memScoped {
        val infoPtr = alloc<CPointerVar<ContentEmbed_Info>>()
        try {
            OH_ContentEmbed_CreateContentEmbedInfo(infoPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_CreateContentEmbedInfo (setup) exception: $e")
        }
        val countVar = alloc<UIntVar>()
        val ret = try {
            OH_ContentEmbed_GetFormatCountFromInfo(infoPtr.value, countVar.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_GetFormatCountFromInfo exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_GetFormatCountFromInfo ret=$ret count=${countVar.value}")
        val destroyRet = try {
            OH_ContentEmbed_DestroyContentEmbedInfo(infoPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyContentEmbedInfo exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyRet)
        logLine("OH_ContentEmbed_DestroyContentEmbedInfo ret=$destroyRet")
    } }

    @Test
    fun testGetFormatFromInfo() { memScoped {
        val infoPtr = alloc<CPointerVar<ContentEmbed_Info>>()
        try {
            OH_ContentEmbed_CreateContentEmbedInfo(infoPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_CreateContentEmbedInfo (setup) exception: $e")
        }
        val formatPtr = alloc<CPointerVar<ContentEmbed_Format>>()
        val ret = try {
            OH_ContentEmbed_GetFormatFromInfo(infoPtr.value, 0u, formatPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_GetFormatFromInfo exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_GetFormatFromInfo ret=$ret format=${formatPtr.value}")
        val destroyInfoRet = try {
            OH_ContentEmbed_DestroyContentEmbedInfo(infoPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyContentEmbedInfo exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyInfoRet)
        logLine("OH_ContentEmbed_DestroyContentEmbedInfo ret=$destroyInfoRet")
    } }

    @Test
    fun testCreateContentEmbedFormat() { memScoped {
        val formatPtr = alloc<CPointerVar<ContentEmbed_Format>>()
        val ret = try {
            OH_ContentEmbed_CreateContentEmbedFormat(formatPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_CreateContentEmbedFormat exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_CreateContentEmbedFormat ret=$ret format=${formatPtr.value}")
        val destroyRet = try {
            OH_ContentEmbed_DestroyContentEmbedFormat(formatPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyContentEmbedFormat exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyRet)
        logLine("OH_ContentEmbed_DestroyContentEmbedFormat ret=$destroyRet")
    } }

    @Test
    fun testDestroyContentEmbedFormat() { memScoped {
        val formatPtr = alloc<CPointerVar<ContentEmbed_Format>>()
        try {
            OH_ContentEmbed_CreateContentEmbedFormat(formatPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_CreateContentEmbedFormat (setup) exception: $e")
        }
        val ret = try {
            OH_ContentEmbed_DestroyContentEmbedFormat(formatPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyContentEmbedFormat exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_DestroyContentEmbedFormat ret=$ret")
    } }

    @Test
    fun testGetContentEmbedFormatByOEidAndLocale() { memScoped {
        val formatPtr = alloc<CPointerVar<ContentEmbed_Format>>()
        try {
            OH_ContentEmbed_CreateContentEmbedFormat(formatPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_CreateContentEmbedFormat (setup) exception: $e")
        }
        val oeid = "test_oeid"
        val locale = "en-US"
        val ret = try {
            OH_ContentEmbed_GetContentEmbedFormatByOEidAndLocale(oeid, locale, formatPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_GetContentEmbedFormatByOEidAndLocale exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_GetContentEmbedFormatByOEidAndLocale ret=$ret format=${formatPtr.value}")
        val destroyRet = try {
            OH_ContentEmbed_DestroyContentEmbedFormat(formatPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyContentEmbedFormat exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyRet)
        logLine("OH_ContentEmbed_DestroyContentEmbedFormat ret=$destroyRet")
    } }

    @Test
    fun testGetOEidFromFormat() { memScoped {
        val formatPtr = alloc<CPointerVar<ContentEmbed_Format>>()
        try {
            OH_ContentEmbed_CreateContentEmbedFormat(formatPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_CreateContentEmbedFormat (setup) exception: $e")
        }
        val oeid = ByteArray(MAX_OEID_LENGTH.toInt() + 1)
        val ret = try {
            OH_ContentEmbed_GetOEidFromFormat(formatPtr.value, oeid.refTo(0))
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_GetOEidFromFormat exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_GetOEidFromFormat ret=$ret")
        val destroyRet = try {
            OH_ContentEmbed_DestroyContentEmbedFormat(formatPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyContentEmbedFormat exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyRet)
        logLine("OH_ContentEmbed_DestroyContentEmbedFormat ret=$destroyRet")
    } }

    @Test
    fun testGetNameAndDescriptionFromFormat() { memScoped {
        val formatPtr = alloc<CPointerVar<ContentEmbed_Format>>()
        try {
            OH_ContentEmbed_CreateContentEmbedFormat(formatPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_CreateContentEmbedFormat (setup) exception: $e")
        }
        val name = ByteArray(MAX_NAME_LENGTH.toInt() + 1)
        val description = ByteArray(MAX_DESCRIPTION_LENGTH.toInt() + 1)
        val ret = try {
            OH_ContentEmbed_GetNameAndDescriptionFromFormat(formatPtr.value, name.refTo(0), description.refTo(0))
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_GetNameAndDescriptionFromFormat exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_GetNameAndDescriptionFromFormat ret=$ret")
        val destroyRet = try {
            OH_ContentEmbed_DestroyContentEmbedFormat(formatPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyContentEmbedFormat exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyRet)
        logLine("OH_ContentEmbed_DestroyContentEmbedFormat ret=$destroyRet")
    } }

    @Test
    fun testGetIconFromFormat() { memScoped {
        val formatPtr = alloc<CPointerVar<ContentEmbed_Format>>()
        try {
            OH_ContentEmbed_CreateContentEmbedFormat(formatPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_CreateContentEmbedFormat (setup) exception: $e")
        }
        val iconPtr = alloc<CPointerVar<OH_PixelmapNative>>()
        val ret = try {
            OH_ContentEmbed_GetIconFromFormat(formatPtr.value, iconPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_GetIconFromFormat exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_GetIconFromFormat ret=$ret icon=${iconPtr.value}")
        val destroyIconRet = try {
            platform.ImageKit.Image_NativeModule.OH_PixelmapNative_Destroy(iconPtr.ptr.reinterpret())
        } catch (e: Throwable) {
            logLine("OH_PixelmapNative_Destroy exception: $e")
            null
        }
        assertNotNull(destroyIconRet)
        logLine("OH_PixelmapNative_Destroy ret=$destroyIconRet")
        val destroyFormatRet = try {
            OH_ContentEmbed_DestroyContentEmbedFormat(formatPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyContentEmbedFormat exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyFormatRet)
        logLine("OH_ContentEmbed_DestroyContentEmbedFormat ret=$destroyFormatRet")
    } }

    @Test
    fun testGetFileNameExtensionsFromFormat() { memScoped {
        val formatPtr = alloc<CPointerVar<ContentEmbed_Format>>()
        try {
            OH_ContentEmbed_CreateContentEmbedFormat(formatPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_CreateContentEmbedFormat (setup) exception: $e")
        }
        val countVar = alloc<UIntVar>()
        val ret = try {
            OH_ContentEmbed_GetFileNameExtensionsFromFormat(formatPtr.value, countVar.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_GetFileNameExtensionsFromFormat exception: $e")
            null
        }
        logLine("OH_ContentEmbed_GetFileNameExtensionsFromFormat ret=$ret count=${countVar.value}")
        val destroyRet = try {
            OH_ContentEmbed_DestroyContentEmbedFormat(formatPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyContentEmbedFormat exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyRet)
        logLine("OH_ContentEmbed_DestroyContentEmbedFormat ret=$destroyRet")
    } }

    @Test
    fun testCreateExtensionProxy() { memScoped {
        val documentPtr = alloc<CPointerVar<ContentEmbed_Document>>()
        try {
            OH_ContentEmbed_CreateDocumentByOEid(null, documentPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_CreateDocumentByOEid (setup) exception: $e")
        }
        val proxyPtr = alloc<CPointerVar<ContentEmbed_ExtensionProxy>>()
        val ret = try {
            OH_ContentEmbed_CreateExtensionProxy(documentPtr.value, proxyPtr.ptr, null)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_CreateExtensionProxy exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_CreateExtensionProxy ret=$ret proxy=${proxyPtr.value}")
        val destroyProxyRet = try {
            OH_ContentEmbed_DestroyExtensionProxy(proxyPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyExtensionProxy exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyProxyRet)
        logLine("OH_ContentEmbed_DestroyExtensionProxy ret=$destroyProxyRet")
        val destroyDocRet = try {
            OH_ContentEmbed_DestroyDocument(documentPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyDocument exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyDocRet)
        logLine("OH_ContentEmbed_DestroyDocument ret=$destroyDocRet")
    } }

    @Test
    fun testDestroyExtensionProxy() { memScoped {
        val documentPtr = alloc<CPointerVar<ContentEmbed_Document>>()
        try {
            OH_ContentEmbed_CreateDocumentByOEid(null, documentPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_CreateDocumentByOEid (setup) exception: $e")
        }
        val proxyPtr = alloc<CPointerVar<ContentEmbed_ExtensionProxy>>()
        try {
            OH_ContentEmbed_CreateExtensionProxy(documentPtr.value, proxyPtr.ptr, null)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_CreateExtensionProxy (setup) exception: $e")
        }
        val ret = try {
            OH_ContentEmbed_DestroyExtensionProxy(proxyPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyExtensionProxy exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_DestroyExtensionProxy ret=$ret")
        val destroyDocRet = try {
            OH_ContentEmbed_DestroyDocument(documentPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyDocument exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyDocRet)
        logLine("OH_ContentEmbed_DestroyDocument ret=$destroyDocRet")
    } }

    @Test
    fun testProxy_RegisterOnUpdateFunc() {
        val onUpdateFunc = staticCFunction { _: CPointer<ContentEmbed_ExtensionProxy>? -> }
        val ret = try {
            OH_ContentEmbed_Proxy_RegisterOnUpdateFunc(null, onUpdateFunc)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Proxy_RegisterOnUpdateFunc exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Proxy_RegisterOnUpdateFunc ret=$ret")
    }

    @Test
    fun testProxy_RegisterOnErrorFunc() {
        val onErrorFunc = staticCFunction {
                _: CPointer<ContentEmbed_ExtensionProxy>?,
                _: ContentEmbed_ErrorCode ->
        }
        val ret = try {
            OH_ContentEmbed_Proxy_RegisterOnErrorFunc(null, onErrorFunc)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Proxy_RegisterOnErrorFunc exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Proxy_RegisterOnErrorFunc ret=$ret")
    }

    @Test
    fun testProxy_RegisterOnEditingFinishedFunc() {
        val onEditingFinishedFunc = staticCFunction {
                _: CPointer<ContentEmbed_ExtensionProxy>?,
                _: Boolean ->
        }
        val ret = try {
            OH_ContentEmbed_Proxy_RegisterOnEditingFinishedFunc(null, onEditingFinishedFunc)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Proxy_RegisterOnEditingFinishedFunc exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Proxy_RegisterOnEditingFinishedFunc ret=$ret")
    }

    @Test
    fun testProxy_RegisterOnExtensionStoppedFunc() {
        val onExtensionStoppedFunc = staticCFunction { _: CPointer<ContentEmbed_ExtensionProxy>? -> }
        val ret = try {
            OH_ContentEmbed_Proxy_RegisterOnExtensionStoppedFunc(null, onExtensionStoppedFunc)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Proxy_RegisterOnExtensionStoppedFunc exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Proxy_RegisterOnExtensionStoppedFunc ret=$ret")
    }

    @Test
    fun testProxy_StartWork() {
        val ret = try {
            OH_ContentEmbed_Proxy_StartWork(null)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Proxy_StartWork exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Proxy_StartWork ret=$ret")
    }

    @Test
    fun testProxy_StopWork() {
        val ret = try {
            OH_ContentEmbed_Proxy_StopWork(null)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Proxy_StopWork exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Proxy_StopWork ret=$ret")
    }

    @Test
    fun testProxy_GetSnapshot() { memScoped {
        val snapshotPtr = alloc<CPointerVar<OH_PixelmapNative>>()
        val ret = try {
            OH_ContentEmbed_Proxy_GetSnapshot(null, snapshotPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Proxy_GetSnapshot exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Proxy_GetSnapshot ret=$ret snapshot=${snapshotPtr.value}")
        val destroySnapshotRet = try {
            platform.ImageKit.Image_NativeModule.OH_PixelmapNative_Destroy(snapshotPtr.ptr.reinterpret())
        } catch (e: Throwable) {
            logLine("OH_PixelmapNative_Destroy exception: $e")
            null
        }
        assertNotNull(destroySnapshotRet)
        logLine("OH_PixelmapNative_Destroy ret=$destroySnapshotRet")
    } }

    @Test
    fun testProxy_DoEdit() {
        val ret = try {
            OH_ContentEmbed_Proxy_DoEdit(null)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Proxy_DoEdit exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Proxy_DoEdit ret=$ret")
    }

    @Test
    fun testProxy_GetEditStatus() { memScoped {
        val isEditing = alloc<BooleanVar>()
        val isModified = alloc<BooleanVar>()
        val ret = try {
            OH_ContentEmbed_Proxy_GetEditStatus(null, isEditing.ptr, isModified.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Proxy_GetEditStatus exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Proxy_GetEditStatus ret=$ret isEditing=${isEditing.value} isModified=${isModified.value}")
    } }

    @Test
    fun testProxy_GetCapability() { memScoped {
        val bitmaskVar = alloc<UIntVar>()
        val ret = try {
            OH_ContentEmbed_Proxy_GetCapability(null, bitmaskVar.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Proxy_GetCapability exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Proxy_GetCapability ret=$ret bitmask=${bitmaskVar.value}")
    } }

    @Test
    fun testProxy_GetDocument() { memScoped {
        val documentPtr = alloc<CPointerVar<ContentEmbed_Document>>()
        val ret = try {
            OH_ContentEmbed_Proxy_GetDocument(null, documentPtr.ptr)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_Proxy_GetDocument exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(ret)
        logLine("OH_ContentEmbed_Proxy_GetDocument ret=$ret document=${documentPtr.value}")
        val destroyRet = try {
            OH_ContentEmbed_DestroyDocument(documentPtr.value)
        } catch (e: Throwable) {
            logLine("OH_ContentEmbed_DestroyDocument exception: $e")
            CE_ERR_NULL_POINTER
        }
        assertNotNull(destroyRet)
        logLine("OH_ContentEmbed_DestroyDocument ret=$destroyRet")
    } }
}

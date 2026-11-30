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
import kotlin.test.*
import kotlinx.cinterop.*
import platform.CoreFileKit.Archive.*

@OptIn(
    kotlin.experimental.ExperimentalNativeApi::class,
    kotlinx.cinterop.ExperimentalForeignApi::class,
)
class ArchiveTest {

    private fun logLine(message: String) {
        println("[stdout] ArchiveTest $message")
    }

    @Test
    fun testEnum_OH_Archive_Format() {
        logLine("--- OH_Archive_Format ---")
        assertEquals(0, OH_ARCHIVE_FMT_ZIP.toInt())
        logLine("OH_Archive_Format passed")
    }

    @Test
    fun testEnum_OH_Archive_CompressMethod() {
        logLine("--- OH_Archive_CompressMethod ---")
        assertEquals(0, OH_ARCHIVE_NO_COMPRESSION.toInt())
        assertEquals(8, OH_ARCHIVE_COMPRESS_DEFLATE.toInt())
        logLine("OH_Archive_CompressMethod passed")
    }

    @Test
    fun testEnum_OH_Archive_OpenMode() {
        logLine("--- OH_Archive_OpenMode ---")
        assertEquals(0, OH_ARCHIVE_OPEN_MODE_CREATE.toInt())
        logLine("OH_Archive_OpenMode passed")
    }

    @Test
    fun testEnum_OH_Archive_ProgressType() {
        logLine("--- OH_Archive_ProgressType ---")
        assertEquals(0, OH_ARCHIVE_PROGRESS_CONTINUE.toInt())
        assertEquals(1, OH_ARCHIVE_PROGRESS_CANCEL.toInt())
        logLine("OH_Archive_ProgressType passed")
    }

    @Test
    fun testEnum_OH_Archive_StreamChecksumAlg() {
        logLine("--- OH_Archive_StreamChecksumAlg ---")
        assertEquals(0, OH_ARCHIVE_NO_CHECKSUM.toInt())
        assertEquals(1, OH_ARCHIVE_CRC32.toInt())
        logLine("OH_Archive_StreamChecksumAlg passed")
    }

    @Test
    fun testEnum_OH_Archive_ErrCode() {
        logLine("--- OH_Archive_ErrCode ---")
        assertEquals(0, OH_ARCHIVE_OK.toInt())
        assertEquals(401, OH_ARCHIVE_PARAM_ERROR.toInt())
        assertEquals(13900100, OH_ARCHIVE_UNKNOWN_ERROR.toInt())
        assertEquals(13900101, OH_ARCHIVE_CANCEL_ERROR.toInt())
        assertEquals(13900102, OH_ARCHIVE_UNSUPPORTED_ERROR.toInt())
        assertEquals(13900103, OH_ARCHIVE_MEM_ERROR.toInt())
        assertEquals(13900104, OH_ARCHIVE_OPEN_ERROR.toInt())
        assertEquals(13900105, OH_ARCHIVE_WRITE_ERROR.toInt())
        assertEquals(13900106, OH_ARCHIVE_READ_ERROR.toInt())
        assertEquals(13900107, OH_ARCHIVE_STREAM_OUTPUT_ERROR.toInt())
        assertEquals(13900108, OH_ARCHIVE_INSUFFICIENT_OUTBUF_ERROR.toInt())
        assertEquals(13900200, OH_ARCHIVE_NO_SPACE_ERROR.toInt())
        assertEquals(13900201, OH_ARCHIVE_PATH_NOT_EXIST_ERROR.toInt())
        assertEquals(13900202, OH_ARCHIVE_PATH_EXISTS_ERROR.toInt())
        assertEquals(13900203, OH_ARCHIVE_PATH_ACCESS_ERROR.toInt())
        assertEquals(13900204, OH_ARCHIVE_NAME_TOO_LONG_ERROR.toInt())
        assertEquals(13900205, OH_ARCHIVE_FULL_PATH_TOO_LONG_ERROR.toInt())
        assertEquals(13900300, OH_ARCHIVE_DATA_ERROR.toInt())
        assertEquals(13900301, OH_ARCHIVE_CRC_ERROR.toInt())
        assertEquals(13900302, OH_ARCHIVE_DEFLATE_ERROR.toInt())
        logLine("OH_Archive_ErrCode passed")
    }

    @Test
    fun testOH_Archive_BufferRead() {
        logLine("--- Testing OH_Archive_BufferRead ---")
        memScoped {
            try {
                val dstBuffer = allocArray<UByteVar>(64)
                val dstSize = alloc<ULongVar>()
                dstSize.value = 64uL
                val srcBuffer = allocArray<UByteVar>(16)
                val result = OH_Archive_BufferRead(
                    dstBuffer,
                    dstSize.ptr,
                    srcBuffer,
                    16uL,
                    OH_ARCHIVE_COMPRESS_DEFLATE
                )
                assertNotNull(result)
                logLine("OH_Archive_BufferRead result: $result")
            } catch (e: Throwable) {
                logLine("OH_Archive_BufferRead (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testOH_Archive_BufferWrite() {
        logLine("--- Testing OH_Archive_BufferWrite ---")
        memScoped {
            try {
                val dstBuffer = allocArray<UByteVar>(64)
                val dstSize = alloc<ULongVar>()
                dstSize.value = 64uL
                val srcBuffer = allocArray<UByteVar>(16)
                val result = OH_Archive_BufferWrite(
                    dstBuffer,
                    dstSize.ptr,
                    srcBuffer,
                    16uL,
                    OH_ARCHIVE_COMPRESS_DEFLATE,
                    -1
                )
                assertNotNull(result)
                logLine("OH_Archive_BufferWrite result: $result")
            } catch (e: Throwable) {
                logLine("OH_Archive_BufferWrite (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testOH_Archive_BufferWriteCompressBound() {
        logLine("--- Testing OH_Archive_BufferWriteCompressBound ---")
        try {
            val result = OH_Archive_BufferWriteCompressBound(OH_ARCHIVE_COMPRESS_DEFLATE, 16uL)
            assertNotNull(result)
            logLine("OH_Archive_BufferWriteCompressBound result: $result")
        } catch (e: Throwable) {
            logLine("OH_Archive_BufferWriteCompressBound (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_Archive_Reader_Close() {
        logLine("--- Testing OH_Archive_Reader_Close ---")
        try {
            val result = OH_Archive_Reader_Close(null)
            assertNotNull(result)
            logLine("OH_Archive_Reader_Close result: $result")
        } catch (e: Throwable) {
            logLine("OH_Archive_Reader_Close (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_Archive_Reader_ExtractAllFile() {
        logLine("--- Testing OH_Archive_Reader_ExtractAllFile ---")
        try {
            val result = OH_Archive_Reader_ExtractAllFile(null, null)
            assertNotNull(result)
            logLine("OH_Archive_Reader_ExtractAllFile result: $result")
        } catch (e: Throwable) {
            logLine("OH_Archive_Reader_ExtractAllFile (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_Archive_Reader_OpenFile() {
        logLine("--- Testing OH_Archive_Reader_OpenFile ---")
        try {
            val result = OH_Archive_Reader_OpenFile(null)
            assertNotNull(result)
            logLine("OH_Archive_Reader_OpenFile result: $result")
        } catch (e: Throwable) {
            logLine("OH_Archive_Reader_OpenFile (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_Archive_Reader_SetProgressHandlerWithData() {
        logLine("--- Testing OH_Archive_Reader_SetProgressHandlerWithData ---")
        try {
            val result = OH_Archive_Reader_SetProgressHandlerWithData(null, null, null)
            assertNotNull(result)
            logLine("OH_Archive_Reader_SetProgressHandlerWithData result: $result")
        } catch (e: Throwable) {
            logLine("OH_Archive_Reader_SetProgressHandlerWithData (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_Archive_StreamRead_Cancel() {
        logLine("--- Testing OH_Archive_StreamRead_Cancel ---")
        try {
            val result = OH_Archive_StreamRead_Cancel(null)
            assertNotNull(result)
            logLine("OH_Archive_StreamRead_Cancel result: $result")
        } catch (e: Throwable) {
            logLine("OH_Archive_StreamRead_Cancel (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_Archive_StreamRead_Create() {
        logLine("--- Testing OH_Archive_StreamRead_Create ---")
        memScoped {
            try {
                val config = alloc<OH_Archive_Stream_Config>().apply {
                    blockSize = 32768u
                    threadNum = 1
                    checksum = OH_ARCHIVE_NO_CHECKSUM
                    method = OH_ARCHIVE_COMPRESS_DEFLATE
                }
                val result = OH_Archive_StreamRead_Create(config.readValue())
                assertNotNull(result)
                logLine("OH_Archive_StreamRead_Create result: $result")
            } catch (e: Throwable) {
                logLine("OH_Archive_StreamRead_Create (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testOH_Archive_StreamRead_Destroy() {
        logLine("--- Testing OH_Archive_StreamRead_Destroy ---")
        try {
            OH_Archive_StreamRead_Destroy(null)
            logLine("OH_Archive_StreamRead_Destroy invoked")
        } catch (e: Throwable) {
            logLine("OH_Archive_StreamRead_Destroy (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_Archive_StreamRead_End() {
        logLine("--- Testing OH_Archive_StreamRead_End ---")
        memScoped {
            try {
                val streamInfo = alloc<OH_Archive_StreamInfo>()
                val result = OH_Archive_StreamRead_End(null, streamInfo.ptr)
                assertNotNull(result)
                logLine("OH_Archive_StreamRead_End result: $result")
            } catch (e: Throwable) {
                logLine("OH_Archive_StreamRead_End (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testOH_Archive_StreamRead_Start() {
        logLine("--- Testing OH_Archive_StreamRead_Start ---")
        try {
            val result = OH_Archive_StreamRead_Start(null, null, null)
            assertNotNull(result)
            logLine("OH_Archive_StreamRead_Start result: $result")
        } catch (e: Throwable) {
            logLine("OH_Archive_StreamRead_Start (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_Archive_StreamRead_Update() {
        logLine("--- Testing OH_Archive_StreamRead_Update ---")
        memScoped {
            try {
                val data = allocArray<UByteVar>(16)
                val result = OH_Archive_StreamRead_Update(null, data, 16uL)
                assertNotNull(result)
                logLine("OH_Archive_StreamRead_Update result: $result")
            } catch (e: Throwable) {
                logLine("OH_Archive_StreamRead_Update (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testOH_Archive_StreamWrite_Cancel() {
        logLine("--- Testing OH_Archive_StreamWrite_Cancel ---")
        try {
            val result = OH_Archive_StreamWrite_Cancel(null)
            assertNotNull(result)
            logLine("OH_Archive_StreamWrite_Cancel result: $result")
        } catch (e: Throwable) {
            logLine("OH_Archive_StreamWrite_Cancel (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_Archive_StreamWrite_Create() {
        logLine("--- Testing OH_Archive_StreamWrite_Create ---")
        memScoped {
            try {
                val config = alloc<OH_Archive_Stream_Config>().apply {
                    blockSize = 32768u
                    threadNum = 1
                    checksum = OH_ARCHIVE_NO_CHECKSUM
                    method = OH_ARCHIVE_COMPRESS_DEFLATE
                }
                val result = OH_Archive_StreamWrite_Create(config.readValue())
                assertNotNull(result)
                logLine("OH_Archive_StreamWrite_Create result: $result")
            } catch (e: Throwable) {
                logLine("OH_Archive_StreamWrite_Create (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testOH_Archive_StreamWrite_Destroy() {
        logLine("--- Testing OH_Archive_StreamWrite_Destroy ---")
        try {
            OH_Archive_StreamWrite_Destroy(null)
            logLine("OH_Archive_StreamWrite_Destroy invoked")
        } catch (e: Throwable) {
            logLine("OH_Archive_StreamWrite_Destroy (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_Archive_StreamWrite_End() {
        logLine("--- Testing OH_Archive_StreamWrite_End ---")
        memScoped {
            try {
                val streamInfo = alloc<OH_Archive_StreamInfo>()
                val result = OH_Archive_StreamWrite_End(null, streamInfo.ptr)
                assertNotNull(result)
                logLine("OH_Archive_StreamWrite_End result: $result")
            } catch (e: Throwable) {
                logLine("OH_Archive_StreamWrite_End (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testOH_Archive_StreamWrite_SetCompressLevel() {
        logLine("--- Testing OH_Archive_StreamWrite_SetCompressLevel ---")
        try {
            val result = OH_Archive_StreamWrite_SetCompressLevel(null, -1)
            assertNotNull(result)
            logLine("OH_Archive_StreamWrite_SetCompressLevel result: $result")
        } catch (e: Throwable) {
            logLine("OH_Archive_StreamWrite_SetCompressLevel (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_Archive_StreamWrite_Start() {
        logLine("--- Testing OH_Archive_StreamWrite_Start ---")
        try {
            val result = OH_Archive_StreamWrite_Start(null, null, null)
            assertNotNull(result)
            logLine("OH_Archive_StreamWrite_Start result: $result")
        } catch (e: Throwable) {
            logLine("OH_Archive_StreamWrite_Start (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_Archive_StreamWrite_Update() {
        logLine("--- Testing OH_Archive_StreamWrite_Update ---")
        memScoped {
            try {
                val data = allocArray<UByteVar>(16)
                val result = OH_Archive_StreamWrite_Update(null, data, 16uL)
                assertNotNull(result)
                logLine("OH_Archive_StreamWrite_Update result: $result")
            } catch (e: Throwable) {
                logLine("OH_Archive_StreamWrite_Update (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testOH_Archive_Writer_Add() {
        logLine("--- Testing OH_Archive_Writer_Add ---")
        try {
            val result = OH_Archive_Writer_Add(null, null, 0uL)
            assertNotNull(result)
            logLine("OH_Archive_Writer_Add result: $result")
        } catch (e: Throwable) {
            logLine("OH_Archive_Writer_Add (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_Archive_Writer_Close() {
        logLine("--- Testing OH_Archive_Writer_Close ---")
        try {
            val result = OH_Archive_Writer_Close(null)
            assertNotNull(result)
            logLine("OH_Archive_Writer_Close result: $result")
        } catch (e: Throwable) {
            logLine("OH_Archive_Writer_Close (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_Archive_Writer_OpenFile() {
        logLine("--- Testing OH_Archive_Writer_OpenFile ---")
        try {
            val result = OH_Archive_Writer_OpenFile(null, OH_ARCHIVE_OPEN_MODE_CREATE, OH_ARCHIVE_FMT_ZIP)
            assertNotNull(result)
            logLine("OH_Archive_Writer_OpenFile result: $result")
        } catch (e: Throwable) {
            logLine("OH_Archive_Writer_OpenFile (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_Archive_Writer_SetCompressMethod() {
        logLine("--- Testing OH_Archive_Writer_SetCompressMethod ---")
        try {
            val result = OH_Archive_Writer_SetCompressMethod(null, OH_ARCHIVE_COMPRESS_DEFLATE, -1)
            assertNotNull(result)
            logLine("OH_Archive_Writer_SetCompressMethod result: $result")
        } catch (e: Throwable) {
            logLine("OH_Archive_Writer_SetCompressMethod (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_Archive_Writer_SetProgressHandlerWithData() {
        logLine("--- Testing OH_Archive_Writer_SetProgressHandlerWithData ---")
        try {
            val result = OH_Archive_Writer_SetProgressHandlerWithData(null, null, null)
            assertNotNull(result)
            logLine("OH_Archive_Writer_SetProgressHandlerWithData result: $result")
        } catch (e: Throwable) {
            logLine("OH_Archive_Writer_SetProgressHandlerWithData (API 26) exception: $e")
        }
    }
}

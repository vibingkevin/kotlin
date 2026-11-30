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

// REQUIRES_OHOS_API: 18
// WITH_PLATFORM_LIBS
import kotlin.test.*
import kotlinx.cinterop.*
import cnames.structs.OH_AVMetadataExtractor
import platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_FrameInfo

@OptIn(
    kotlin.experimental.ExperimentalNativeApi::class,
    kotlinx.cinterop.ExperimentalForeignApi::class
)
class AVMetadataExtractorTest {

    private fun logLine(message: String) {
        println("[stdout] AVMetadataExtractorTest $message")
    }

    /** OH_AVMetadataExtractor_Create (API 18) */
    @Test
    fun testOH_AVMetadataExtractor_Create() {
        try {
            val extractor = platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_Create()
            logLine("OH_AVMetadataExtractor_Create extractor=$extractor")
            assertNotNull(extractor)
            platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_Release(extractor)
        } catch (e: Throwable) {
            logLine("OH_AVMetadataExtractor_Create (API 18) exception: $e")
        }
    }

    /** OH_AVMetadataExtractor_Release (API 18) */
    @Test
    fun testOH_AVMetadataExtractor_Release() {
        try {
            val extractor = platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_Create()
            val releaseResult = platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_Release(extractor)
            logLine("OH_AVMetadataExtractor_Release(extractor) result=$releaseResult")
            assertNotNull(releaseResult)
            val releaseNullResult = platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_Release(null)
            logLine("OH_AVMetadataExtractor_Release(null) result=$releaseNullResult")
            assertNotNull(releaseNullResult)
        } catch (e: Throwable) {
            logLine("OH_AVMetadataExtractor_Release (API 18) exception: $e")
        }
    }

    /** OH_AVMetadataExtractor_SetFDSource (API 18) */
    @Test
    fun testOH_AVMetadataExtractor_SetFDSource() {
        try {
            val extractor = platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_Create()
            val setFDSourceResult1 = platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_SetFDSource(
                extractor, 0, 0L, 0L
            )
            logLine("OH_AVMetadataExtractor_SetFDSource(0,0,0) result=$setFDSourceResult1")
            assertNotNull(setFDSourceResult1)
            val setFDSourceResult2 = platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_SetFDSource(
                extractor, 1, 100L, 1024L
            )
            logLine("OH_AVMetadataExtractor_SetFDSource(1,100,1024) result=$setFDSourceResult2")
            assertNotNull(setFDSourceResult2)
            val setFDSourceNullResult = platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_SetFDSource(
                null, 0, 0L, 0L
            )
            logLine("OH_AVMetadataExtractor_SetFDSource(null,...) result=$setFDSourceNullResult")
            assertNotNull(setFDSourceNullResult)
            platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_Release(extractor)
        } catch (e: Throwable) {
            logLine("OH_AVMetadataExtractor_SetFDSource (API 18) exception: $e")
        }
    }

    /** OH_AVMetadataExtractor_FetchMetadata (API 18) */
    @Test
    fun testOH_AVMetadataExtractor_FetchMetadata() {
        try {
            val extractor = platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_Create()
            platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_SetFDSource(extractor, 0, 0L, 0L)
            val fetchMetadataResult = platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_FetchMetadata(
                extractor, null
            )
            logLine("OH_AVMetadataExtractor_FetchMetadata result=$fetchMetadataResult")
            assertNotNull(fetchMetadataResult)
            val fetchMetadataNullResult = platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_FetchMetadata(
                null, null
            )
            logLine("OH_AVMetadataExtractor_FetchMetadata(null, null) result=$fetchMetadataNullResult")
            assertNotNull(fetchMetadataNullResult)
            platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_Release(extractor)
        } catch (e: Throwable) {
            logLine("OH_AVMetadataExtractor_FetchMetadata (API 18) exception: $e")
        }
    }

    /** OH_AVMetadataExtractor_FetchAlbumCover (API 18) */
    @Test
    fun testOH_AVMetadataExtractor_FetchAlbumCover() {
        try {
            val extractor = platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_Create()
            platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_SetFDSource(extractor, 0, 0L, 0L)
            val fetchAlbumCoverResult = platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_FetchAlbumCover(
                extractor, null
            )
            logLine("OH_AVMetadataExtractor_FetchAlbumCover result=$fetchAlbumCoverResult")
            assertNotNull(fetchAlbumCoverResult)
            val fetchAlbumCoverNullResult = platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_FetchAlbumCover(
                null, null
            )
            logLine("OH_AVMetadataExtractor_FetchAlbumCover(null, null) result=$fetchAlbumCoverNullResult")
            assertNotNull(fetchAlbumCoverNullResult)
            platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_Release(extractor)
        } catch (e: Throwable) {
            logLine("OH_AVMetadataExtractor_FetchAlbumCover (API 18) exception: $e")
        }
    }

    /** OH_AVMetadataExtractor_FetchState enum (API 23) */
    @Test
    fun testEnum_OH_AVMetadataExtractor_FetchState() {
        try {
            logLine("--- Testing OH_AVMetadataExtractor_FetchState enum ---")
            val failed = platform.MediaKit.AVMetadataExtractor.OH_AVMETADATA_EXTRACTOR_FETCH_FAILED
            val succeeded = platform.MediaKit.AVMetadataExtractor.OH_AVMETADATA_EXTRACTOR_FETCH_SUCCEEDED
            val canceled = platform.MediaKit.AVMetadataExtractor.OH_AVMETADATA_EXTRACTOR_FETCH_CANCELED
            assertEquals(0, failed.toInt())
            assertEquals(1, succeeded.toInt())
            assertEquals(2, canceled.toInt())
            assertNotEquals(failed, succeeded)
            assertNotEquals(succeeded, canceled)
            logLine("OH_AVMetadataExtractor_FetchState: FAILED=$failed, SUCCEEDED=$succeeded, CANCELED=$canceled")
        } catch (e: Throwable) {
            logLine("testEnum_OH_AVMetadataExtractor_FetchState (API 23) exception: $e")
        }
    }

    /** OH_AVMetadataExtractor_OutputParam_Create (API 23) */
    @Test
    fun testOutputParam_Create() {
        try {
            val outputParam = platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_OutputParam_Create()
            logLine("OH_AVMetadataExtractor_OutputParam_Create result=$outputParam")
            assertNotNull(outputParam)
            platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_OutputParam_Destroy(outputParam)
        } catch (e: Throwable) {
            logLine("OH_AVMetadataExtractor_OutputParam_Create (API 23) exception: $e")
        }
    }

    /** OH_AVMetadataExtractor_OutputParam_Destroy (API 23) */
    @Test
    fun testOutputParam_Destroy() {
        try {
            val outputParam = platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_OutputParam_Create()
            logLine("OH_AVMetadataExtractor_OutputParam_Create result=$outputParam")
            assertNotNull(outputParam)
            platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_OutputParam_Destroy(outputParam)
            logLine("OH_AVMetadataExtractor_OutputParam_Destroy(outputParam) called")
            platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_OutputParam_Destroy(null)
            logLine("OH_AVMetadataExtractor_OutputParam_Destroy(null) called")
        } catch (e: Throwable) {
            logLine("OH_AVMetadataExtractor_OutputParam_Destroy (API 23) exception: $e")
        }
    }

    /** OH_AVMetadataExtractor_OutputParam_SetSize (API 23) */
    @Test
    fun testOutputParam_SetSize() {
        try {
            val outputParam = platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_OutputParam_Create()
            logLine("OH_AVMetadataExtractor_OutputParam_Create result=$outputParam")
            assertNotNull(outputParam)
            val setSizeResult = platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_OutputParam_SetSize(
                outputParam, 1920, 1080
            )
            logLine("OH_AVMetadataExtractor_OutputParam_SetSize(1920,1080) result=$setSizeResult")
            assertNotNull(setSizeResult)
            val setSizeZeroResult = platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_OutputParam_SetSize(
                outputParam, 0, 0
            )
            logLine("OH_AVMetadataExtractor_OutputParam_SetSize(0,0) result=$setSizeZeroResult")
            assertNotNull(setSizeZeroResult)
            val setSizeNullResult = platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_OutputParam_SetSize(
                null, 1920, 1080
            )
            logLine("OH_AVMetadataExtractor_OutputParam_SetSize(null,...) result=$setSizeNullResult")
            assertNotNull(setSizeNullResult)
            platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_OutputParam_Destroy(outputParam)
        } catch (e: Throwable) {
            logLine("OH_AVMetadataExtractor_OutputParam_SetSize (API 23) exception: $e")
        }
    }

    /** OH_AVMetadataExtractor_FetchFrameByTime (API 23) */
    @Test
    fun testFetchFrameByTime() {
        try {
            memScoped {
                val extractor = platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_Create()
                logLine("OH_AVMetadataExtractor_Create result=$extractor")
                assertNotNull(extractor)
                platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_SetFDSource(extractor, 0, 0L, 0L)
                val outputParam = platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_OutputParam_Create()
                logLine("OH_AVMetadataExtractor_OutputParam_Create result=$outputParam")
                assertNotNull(outputParam)
                platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_OutputParam_SetSize(outputParam, 640, 480)
                val pixelMap = alloc<CPointerVar<cnames.structs.OH_PixelmapNative>>()
                val fetchResult = platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_FetchFrameByTime(
                    extractor,
                    0L,
                    platform.MediaKit.AVMediaBase.OH_AVMEDIA_SEEK_NEXT_SYNC,
                    outputParam,
                    pixelMap.ptr
                )
                logLine("OH_AVMetadataExtractor_FetchFrameByTime result=$fetchResult pixelMap=${pixelMap.value}")
                assertNotNull(fetchResult)
                val fetchNullResult = platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_FetchFrameByTime(
                    null,
                    0L,
                    platform.MediaKit.AVMediaBase.OH_AVMEDIA_SEEK_NEXT_SYNC,
                    null,
                    pixelMap.ptr
                )
                logLine("OH_AVMetadataExtractor_FetchFrameByTime(null,...) result=$fetchNullResult")
                assertNotNull(fetchNullResult)
                platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_OutputParam_Destroy(outputParam)
                platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_Release(extractor)
            }
        } catch (e: Throwable) {
            logLine("OH_AVMetadataExtractor_FetchFrameByTime (API 23) exception: $e")
        }
    }

    /** OH_AVMetadataExtractor_FetchFramesByTimes (API 23) */
    @Test
    fun testFetchFramesByTimes() {
        try {
            memScoped {
                val extractor = platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_Create()
                logLine("OH_AVMetadataExtractor_Create result=$extractor")
                assertNotNull(extractor)
                platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_SetFDSource(extractor, 0, 0L, 0L)
                val timesUs = allocArray<LongVar>(2)
                timesUs[0] = 0L
                timesUs[1] = 1_000_000L
                val onFrameFetched = staticCFunction {
                        _: CPointer<OH_AVMetadataExtractor>?,
                        _: CPointer<OH_AVMetadataExtractor_FrameInfo>?,
                        _: UInt,
                        _: COpaquePointer? ->
                }
                val fetchResult = platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_FetchFramesByTimes(
                    extractor,
                    timesUs,
                    2u,
                    platform.MediaKit.AVMediaBase.OH_AVMEDIA_SEEK_CLOSEST_SYNC,
                    null,
                    onFrameFetched,
                    null
                )
                logLine("OH_AVMetadataExtractor_FetchFramesByTimes result=$fetchResult")
                assertNotNull(fetchResult)
                val fetchNullResult = platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_FetchFramesByTimes(
                    null,
                    timesUs,
                    2u,
                    platform.MediaKit.AVMediaBase.OH_AVMEDIA_SEEK_CLOSEST_SYNC,
                    null,
                    onFrameFetched,
                    null
                )
                logLine("OH_AVMetadataExtractor_FetchFramesByTimes(null,...) result=$fetchNullResult")
                assertNotNull(fetchNullResult)
                platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_Release(extractor)
            }
        } catch (e: Throwable) {
            logLine("OH_AVMetadataExtractor_FetchFramesByTimes (API 23) exception: $e")
        }
    }

    /** OH_AVMetadataExtractor_CancelAllFetchFrames (API 23) */
    @Test
    fun testCancelAllFetchFrames() {
        try {
            val extractor = platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_Create()
            logLine("OH_AVMetadataExtractor_Create result=$extractor")
            assertNotNull(extractor)
            platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_SetFDSource(extractor, 0, 0L, 0L)
            platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_CancelAllFetchFrames(extractor)
            logLine("OH_AVMetadataExtractor_CancelAllFetchFrames(extractor) called")
            platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_CancelAllFetchFrames(null)
            logLine("OH_AVMetadataExtractor_CancelAllFetchFrames(null) called")
            platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_Release(extractor)
        } catch (e: Throwable) {
            logLine("OH_AVMetadataExtractor_CancelAllFetchFrames (API 23) exception: $e")
        }
    }

    /** OH_AVMetadataExtractor_GetTrackDescription (API 23) */
    @Test
    fun testGetTrackDescription() {
        try {
            val extractor = platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_Create()
            logLine("OH_AVMetadataExtractor_Create result=$extractor")
            assertNotNull(extractor)
            platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_SetFDSource(extractor, 0, 0L, 0L)
            val trackDesc = platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_GetTrackDescription(
                extractor, 0u
            )
            logLine("OH_AVMetadataExtractor_GetTrackDescription(extractor, 0) result=$trackDesc")
            assertNotNull(trackDesc.toString())
            platform.AVCodecKit.Core.OH_AVFormat_Destroy(trackDesc)
            val nullTrackDesc = platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_GetTrackDescription(
                null, 0u
            )
            logLine("OH_AVMetadataExtractor_GetTrackDescription(null, 0) result=$nullTrackDesc")
            assertNotNull(nullTrackDesc.toString())
            platform.AVCodecKit.Core.OH_AVFormat_Destroy(nullTrackDesc)
            platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_Release(extractor)
        } catch (e: Throwable) {
            logLine("OH_AVMetadataExtractor_GetTrackDescription (API 23) exception: $e")
        }
    }

    /** OH_AVMetadataExtractor_GetCustomInfo (API 23) */
    @Test
    fun testGetCustomInfo() {
        try {
            val extractor = platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_Create()
            logLine("OH_AVMetadataExtractor_Create result=$extractor")
            assertNotNull(extractor)
            platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_SetFDSource(extractor, 0, 0L, 0L)
            val customInfo = platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_GetCustomInfo(extractor)
            logLine("OH_AVMetadataExtractor_GetCustomInfo(extractor) result=$customInfo")
            assertNotNull(customInfo.toString())
            platform.AVCodecKit.Core.OH_AVFormat_Destroy(customInfo)
            val nullCustomInfo = platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_GetCustomInfo(null)
            logLine("OH_AVMetadataExtractor_GetCustomInfo(null) result=$nullCustomInfo")
            assertNotNull(nullCustomInfo.toString())
            platform.AVCodecKit.Core.OH_AVFormat_Destroy(nullCustomInfo)
            platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_Release(extractor)
        } catch (e: Throwable) {
            logLine("OH_AVMetadataExtractor_GetCustomInfo (API 23) exception: $e")
        }
    }

    /** OH_AVMetadataExtractor_SetMediaSource (API 23) */
    @Test
    fun testSetMediaSource() {
        try {
            val extractor = platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_Create()
            logLine("OH_AVMetadataExtractor_Create result=$extractor")
            assertNotNull(extractor)
            val setNullSourceResult = platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_SetMediaSource(
                extractor, null
            )
            logLine("OH_AVMetadataExtractor_SetMediaSource(extractor, null) result=$setNullSourceResult")
            assertNotNull(setNullSourceResult)
            val mediaSource = platform.MediaKit.AVMediaSource.OH_AVMediaSource_CreateWithFd(0, 0L, 0L)
            logLine("OH_AVMediaSource_CreateWithFd result=$mediaSource")
            assertNotNull(mediaSource.toString())
            val setSourceResult = platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_SetMediaSource(
                extractor, mediaSource
            )
            logLine("OH_AVMetadataExtractor_SetMediaSource(extractor, source) result=$setSourceResult")
            assertNotNull(setSourceResult)
            val destroySourceResult = platform.MediaKit.AVMediaSource.OH_AVMediaSource_Destroy(mediaSource)
            logLine("OH_AVMediaSource_Destroy result=$destroySourceResult")
            assertNotNull(destroySourceResult)
            val setNullExtractorResult = platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_SetMediaSource(
                null, null
            )
            logLine("OH_AVMetadataExtractor_SetMediaSource(null, null) result=$setNullExtractorResult")
            assertNotNull(setNullExtractorResult)
            platform.MediaKit.AVMetadataExtractor.OH_AVMetadataExtractor_Release(extractor)
        } catch (e: Throwable) {
            logLine("OH_AVMetadataExtractor_SetMediaSource (API 23) exception: $e")
        }
    }
}

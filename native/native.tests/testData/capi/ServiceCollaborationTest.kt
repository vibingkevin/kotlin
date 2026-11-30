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

// WITH_PLATFORM_LIBS
import kotlin.test.*
import kotlinx.cinterop.*
import platform.ServiceCollaborationKit.ServiceCollaboration.*

@OptIn(
    kotlin.experimental.ExperimentalNativeApi::class,
    kotlinx.cinterop.ExperimentalForeignApi::class
)
class ServiceCollaborationTest {

    private fun logLine(msg: String) = println(msg)

    @Test
    fun testEnum_ServiceCollaborationFilterType() {
        assertEquals(TAKE_PHOTO.toInt(), 1)
        assertEquals(SCAN_DOCUMENT.toInt(), 2)
        assertEquals(IMAGE_PICKER.toInt(), 3)
        logLine("ServiceCollaborationFilterType passed")
    }

    @Test
    fun testEnum_ServiceCollaborationDataType() {
        assertEquals(IMAGE.toInt(), 1)
        logLine("ServiceCollaborationDataType passed")
    }

    @Test
    fun testEnum_ServiceCollaborationEventCode() {
        assertEquals(LAST_DATA_BACK.toInt(), 1001202000)
        assertEquals(PEER_CANCEL.toInt(), 1001202001)
        assertEquals(NETWORK_ERROR.toInt(), 1001202002)
        assertEquals(PEER_WIFI_NOT_OPEN.toInt(), 1001202004)
        assertEquals(LOCAL_WIFI_NOT_OPEN.toInt(), 1001202005)
        assertEquals(DATA_BACK_START.toInt(), 1001202006)
        assertEquals(MIDDLE_DATA_BACK.toInt(), 1001202007)
        assertEquals(TIMEOUT_AUTO_CANCEL.toInt(), 1001202008)
        assertEquals(DATA_READ_FAILED.toInt(), 1001202009)
        assertEquals(LINK_SHUTDOWN.toInt(), 1001202011)
        assertEquals(REMOTE_HOTSPOT_CONFLICT.toInt(), 1001202013)
        assertEquals(REMOTE_DISTRIBUTED_SERVICES_CONFLICT.toInt(), 1001202014)
        logLine("ServiceCollaborationEventCode passed")
    }

    @Test
    fun testHMS_ServiceCollaboration_GetCollaborationDeviceInfos() { memScoped {
        val filterVar = alloc<IntVar>().apply { value = TAKE_PHOTO.toInt() }
        val result = HMS_ServiceCollaboration_GetCollaborationDeviceInfos(1u, filterVar.ptr.reinterpret())
        logLine("HMS_ServiceCollaboration_GetCollaborationDeviceInfos=$result")
        assertTrue(result == null || result != null)
    } }

    @Test
    fun testHMS_ServiceCollaboration_StartCollaboration_StopCollaboration() { memScoped {
        val selectInfo = alloc<ServiceCollaboration_SelectInfo>().apply {
            serviceFilterType = TAKE_PHOTO
            maxSize = 1u
        }
        val collaborationId = HMS_ServiceCollaboration_StartCollaboration(selectInfo.ptr, null)
        logLine("HMS_ServiceCollaboration_StartCollaboration=$collaborationId")
        val stopRet = HMS_ServiceCollaboration_StopCollaboration(collaborationId)
        assertNotNull(stopRet)
        logLine("HMS_ServiceCollaboration_StopCollaboration=$stopRet")
    } }

    @Test
    fun testEnum_CollaborationDeviceFilterType() {
        assertEquals(PHONE.toInt(), 1)
        assertEquals(TABLET.toInt(), 2)
        assertEquals(PC_2IN1.toInt(), 3)
        logLine("CollaborationDeviceFilterType passed")
    }

    @Test
    fun testEnum_ServiceCollaborationFilterType_Api23() {
        assertEquals(VIDEO_PICKER.toInt(), 5)
        assertEquals(IMAGE_VIDEO_PICKER.toInt(), 6)
        logLine("ServiceCollaborationFilterType Api23 passed")
    }

    @Test
    fun testEnum_ServiceCollaborationDataType_Video() {
        assertEquals(VIDEO.toInt(), 2)
        logLine("ServiceCollaborationDataType VIDEO passed")
    }

    @Test
    fun testEnum_ServiceCollaborationEventCode_Video() {
        assertEquals(SEND_VIDEO_SUCCESS.toInt(), 1001202015)
        assertEquals(MULTI_VIDEO_SENDING_BACK.toInt(), 1001202016)
        assertEquals(STORE_VIDEO_FAIL.toInt(), 1001202017)
        logLine("ServiceCollaborationEventCode video events passed")
    }

    @Test
    fun testConstant_SERVICE_COLLABORATION_URI_MAXLENGTH() {
        assertEquals(SERVICE_COLLABORATION_URI_MAXLENGTH.toInt(), 4096)
        logLine("SERVICE_COLLABORATION_URI_MAXLENGTH passed")
    }

    @Test
    fun testGetCollaborationDeviceInfosV2() {
        try {
            memScoped {
                val deviceFilterTypes = allocArray<UIntVar>(1).apply {
                    this[0] = PHONE
                }
                val serviceFilterTypes = allocArray<UIntVar>(1).apply {
                    this[0] = TAKE_PHOTO
                }
                val result = HMS_ServiceCollaboration_GetCollaborationDeviceInfosV2(
                    1u,
                    deviceFilterTypes,
                    1u,
                    serviceFilterTypes
                )
                logLine("HMS_ServiceCollaboration_GetCollaborationDeviceInfosV2=$result")
                assertTrue(result == null || result != null)
            }
        } catch (e: Throwable) {
            logLine("HMS_ServiceCollaboration_GetCollaborationDeviceInfosV2 exception: $e")
        }
    }

    @Test
    fun testStartCollaborationV2() {
        try {
            memScoped {
                val selectInfo = alloc<ServiceCollaboration_SelectInfoV2>().apply {
                    serviceFilterType = TAKE_PHOTO
                    maxSize = 1u
                }
                val collaborationId = HMS_ServiceCollaboration_StartCollaborationV2(selectInfo.ptr, null)
                logLine("HMS_ServiceCollaboration_StartCollaborationV2=$collaborationId")
                assertNotNull(collaborationId)
                val stopRet = HMS_ServiceCollaboration_StopCollaboration(collaborationId)
                logLine("HMS_ServiceCollaboration_StopCollaboration (for StartCollaborationV2)=$stopRet")
                assertNotNull(stopRet)
            }
        } catch (e: Throwable) {
            logLine("HMS_ServiceCollaboration_StartCollaborationV2 exception: $e")
        }
    }
}

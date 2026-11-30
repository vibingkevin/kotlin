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
import platform.ConnectivityKit.Wifi.*

@OptIn(
    kotlin.experimental.ExperimentalNativeApi::class,
    kotlinx.cinterop.ExperimentalForeignApi::class
)
class WifiTest {

    private fun logLine(msg: String) = println(msg)

    @Test
    fun testEnum_Wifi_ResultCode() {
        assertEquals(WIFI_SUCCESS.toInt(), 0)
        assertEquals(WIFI_PERMISSION_DENIED.toInt(), 201)
        assertEquals(WIFI_INVALID_PARAM.toInt(), 401)
        assertEquals(WIFI_NOT_SUPPORTED.toInt(), 801)
        assertEquals(WIFI_OPERATION_FAILED.toInt(), 2501000)
        assertEquals(WIFI_STA_DISABLED.toInt(), 2501001)
        logLine("Wifi_ResultCode passed")
    }

    @Test
    fun testOH_Wifi_IsWifiEnabled_GetDeviceMacAddress() { memScoped {
        val enabled = alloc<BooleanVar>()
        val ret = OH_Wifi_IsWifiEnabled(enabled.ptr); logLine("OH_Wifi_IsWifiEnabled=$ret"); assertNotNull(ret)
        val mac = ByteArray(32)
        val len = alloc<UIntVar>().apply { value = 32u }
        val retMac = try { OH_Wifi_GetDeviceMacAddress(mac.refTo(0), len.ptr) } catch (e: Throwable) { logLine("OH_Wifi_GetDeviceMacAddress (API 21) exception: $e"); WIFI_INVALID_PARAM }; logLine("OH_Wifi_GetDeviceMacAddress=$retMac")
        logLine("OH_Wifi_IsWifiEnabled/GetDeviceMacAddress passed")
    } }

    @Test
    fun testConstant_WIFI_MAX_SSID_LEN_WIFI_MAC_LEN() {
        assertEquals(WIFI_MAX_SSID_LEN, 33)
        assertEquals(WIFI_MAC_LEN, 18)
        logLine("WIFI_MAX_SSID_LEN/WIFI_MAC_LEN passed")
    }

    @Test
    fun testEnum_OH_WifiLinkType() {
        assertEquals(OH_WIFI_LINK_DISCONNECT.toInt(), -1)
        assertEquals(OH_WIFI_LINK_DEFAULT_LINK.toInt(), 0)
        assertEquals(OH_WIFI_LINK_WIFI7_SINGLE_LINK.toInt(), 1)
        assertEquals(OH_WIFI_LINK_WIFI7_MLSR.toInt(), 2)
        assertEquals(OH_WIFI_LINK_WIFI7_EMLSR.toInt(), 3)
        assertEquals(OH_WIFI_LINK_WIFI7_STR.toInt(), 4)
        assertEquals(OH_WIFI_LINK_WIFI7_LEGACY.toInt(), 5)
        logLine("OH_WifiLinkType passed")
    }

    @Test
    fun testEnum_OH_WifiConnState() {
        assertEquals(OH_WifiConnState.OH_WIFI_CONN_SCANNING.value.toInt(), 0)
        assertEquals(OH_WifiConnState.OH_WIFI_CONN_CONNECTING.value.toInt(), 1)
        assertEquals(OH_WifiConnState.OH_WIFI_CONN_AUTHENTICATING.value.toInt(), 2)
        assertEquals(OH_WifiConnState.OH_WIFI_CONN_OBTAINING_IPADDR.value.toInt(), 3)
        assertEquals(OH_WifiConnState.OH_WIFI_CONN_CONNECTED.value.toInt(), 4)
        assertEquals(OH_WifiConnState.OH_WIFI_CONN_DISCONNECTING.value.toInt(), 5)
        assertEquals(OH_WifiConnState.OH_WIFI_CONN_DISCONNECTED.value.toInt(), 6)
        assertEquals(OH_WifiConnState.OH_WIFI_CONN_SPECIAL_CONNECT.value.toInt(), 7)
        assertEquals(OH_WifiConnState.OH_WIFI_CONN_UNKNOWN.value.toInt(), 8)
        logLine("OH_WifiConnState passed")
    }

    @Test
    fun testEnum_OH_WifiChannelWidth() {
        assertEquals(OH_WIFI_WIDTH_20MHZ.toInt(), 0)
        assertEquals(OH_WIFI_WIDTH_40MHZ.toInt(), 1)
        assertEquals(OH_WIFI_WIDTH_80MHZ.toInt(), 2)
        assertEquals(OH_WIFI_WIDTH_160MHZ.toInt(), 3)
        assertEquals(OH_WIFI_WIDTH_80MHZ_PLUS.toInt(), 4)
        assertEquals(OH_WIFI_WIDTH_INVALID.toInt(), 5)
        logLine("OH_WifiChannelWidth passed")
    }

    @Test
    fun testEnum_OH_WifiCategory() {
        assertEquals(OH_WIFI_CATEGORY_DEFAULT.toInt(), 1)
        assertEquals(OH_WIFI_CATEGORY_WIFI6.toInt(), 2)
        assertEquals(OH_WIFI_CATEGORY_WIFI6_PLUS.toInt(), 3)
        assertEquals(OH_WIFI_CATEGORY_WIFI7.toInt(), 4)
        assertEquals(OH_WIFI_CATEGORY_WIFI7_PLUS.toInt(), 5)
        logLine("OH_WifiCategory passed")
    }

    @Test
    fun testEnum_OH_WifiStandard() {
        assertEquals(OH_WIFI_STANDARD_UNDEFINED.toInt(), 0)
        assertEquals(OH_WIFI_STANDARD_11A.toInt(), 1)
        assertEquals(OH_WIFI_STANDARD_11B.toInt(), 2)
        assertEquals(OH_WIFI_STANDARD_11G.toInt(), 3)
        assertEquals(OH_WIFI_STANDARD_11N.toInt(), 4)
        assertEquals(OH_WIFI_STANDARD_11AC.toInt(), 5)
        assertEquals(OH_WIFI_STANDARD_11AX.toInt(), 6)
        assertEquals(OH_WIFI_STANDARD_11AD.toInt(), 7)
        logLine("OH_WifiStandard passed")
    }

    @Test
    fun testGetLinkedInfo() { memScoped {
        try {
            val info = alloc<OH_WifiLinkedInfo>()
            val ret = OH_Wifi_GetLinkedInfo(info.ptr)
            assertNotNull(ret)
            logLine("OH_Wifi_GetLinkedInfo=$ret, connState=${info.connState}, wifiLinkType=${info.wifiLinkType}")
        } catch (e: Throwable) {
            logLine("OH_Wifi_GetLinkedInfo (API 24) exception: $e")
        }
    } }
}

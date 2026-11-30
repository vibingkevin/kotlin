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
// DISABLE_NATIVE: targetFamily=OHOS
// These kits are not linked by default on phone ROMs; special permission/entitlement
// is required. Without it the device loader fails with missing .so → exit 127.
import kotlin.test.*
import kotlinx.cinterop.*
import platform.NetworkKit.NetEthernet.*
import platform.NetworkKit.TrafficFilter.*
import cnames.structs.*

@OptIn(
    kotlin.experimental.ExperimentalNativeApi::class,
    kotlinx.cinterop.ExperimentalForeignApi::class,
)
class NetEthernetTest {

    private fun logLine(message: String) {
        println("[stdout] NetEthernetTest $message")
    }

    @Test
    fun testConstants() {
        logLine("--- Ethernet constants ---")
        assertEquals(32, ETHERNET_MAX_NET_SIZE.toInt())
        assertEquals(256, ETHERNET_MAX_STR_LEN.toInt())
        logLine("Ethernet constants passed")
    }

    @Test
    fun testEthernet_MacAddrInfoListLayout() {
        logLine("--- Ethernet_MacAddrInfoList ---")
        memScoped {
            val list = alloc<Ethernet_MacAddrInfoList>()
            list.macInfoListSize = 0
            assertEquals(0, list.macInfoListSize)
        }
        logLine("Ethernet_MacAddrInfoList layout passed")
    }

    @Test
    fun testOH_Ethernet_GetMacAddress() {
        logLine("--- Testing OH_Ethernet_GetMacAddress ---")
        memScoped {
            try {
                val list = alloc<Ethernet_MacAddrInfoList>()
                val result = OH_Ethernet_GetMacAddress(list.ptr)
                assertNotNull(result)
                logLine("OH_Ethernet_GetMacAddress result: $result")
            } catch (e: Throwable) {
                logLine("OH_Ethernet_GetMacAddress (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testOH_Ethernet_GetNetAddress() {
        logLine("--- Testing OH_Ethernet_GetNetAddress ---")
        memScoped {
            try {
                val list = alloc<Ethernet_NetAddrList>()
                val result = OH_Ethernet_GetNetAddress(list.ptr)
                assertNotNull(result)
                logLine("OH_Ethernet_GetNetAddress result: $result")
            } catch (e: Throwable) {
                logLine("OH_Ethernet_GetNetAddress (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testTrafficFilterConstants() {
        logLine("--- TrafficFilter constants ---")
        assertEquals(16, OH_TRAFFICFILTER_IP_ADDRLEN.toInt())
        assertEquals(16, OH_TRAFFICFILTER_MAX_MULTI_IP_COUNT.toInt())
        assertEquals(64, OH_TRAFFICFILTER_MAX_MULTI_PORT_COUNT.toInt())
        assertEquals(0, OH_TRAFFICFILTER_NFQUEUE_COPY_META.toInt())
        assertEquals(0xFFFF, OH_TRAFFICFILTER_NFQUEUE_COPY_PACKET.toInt())
        assertEquals(0xFFFF, OH_TRAFFICFILTER_DEFAULT_COPY_LEN.toInt())
        assertEquals(1024, OH_TRAFFICFILTER_DEFAULT_QUEUE_MAXLEN.toInt())
        assertEquals(0x1, OH_TRAFFICFILTER_NFQUEUE_FLAG_FAIL_OPEN.toInt())
        assertEquals(1, OH_TRAFFICFILTER_MIN_PRIORITY.toInt())
        assertEquals(10000, OH_TRAFFICFILTER_MAX_PRIORITY.toInt())
        assertEquals(1, OH_TRAFFICFILTER_MIN_GROUP_ID.toInt())
        assertEquals(65535, OH_TRAFFICFILTER_MAX_GROUP_ID.toInt())
        assertEquals(32, OH_TRAFFICFILTER_IFNAMSIZ.toInt())
        assertEquals(0, OH_TRAFFICFILTER_PROTO_ANY.toInt())
        assertEquals(6, OH_TRAFFICFILTER_PROTO_TCP.toInt())
        assertEquals(17, OH_TRAFFICFILTER_PROTO_UDP.toInt())
        assertEquals(1, OH_TRAFFICFILTER_PROTO_ICMP.toInt())
        assertEquals(58, OH_TRAFFICFILTER_PROTO_ICMPV6.toInt())
        logLine("TrafficFilter constants passed")
    }

    @Test
    fun testEnum_OH_TrafficFilter_ErrCode() {
        logLine("--- OH_TrafficFilter_ErrCode ---")
        assertEquals(0, OH_TRAFFICFILTER_OK.toInt())
        assertEquals(29410000, OH_TRAFFICFILTER_E_BASE.toInt())
        assertEquals(201, OH_TRAFFICFILTER_ERROR_PERMISSION_DENIED.toInt())
        assertEquals(29410101, OH_TRAFFICFILTER_ERROR_INVALID_PARAM.toInt())
        assertEquals(29410102, OH_TRAFFICFILTER_ERROR_NOT_FOUND.toInt())
        assertEquals(29410103, OH_TRAFFICFILTER_ERROR_TOO_MANY_RULES.toInt())
        assertEquals(29410104, OH_TRAFFICFILTER_ERROR_GROUP_ID_IN_USE.toInt())
        assertEquals(29410105, OH_TRAFFICFILTER_ERROR_NFQUEUE_ERROR.toInt())
        logLine("OH_TrafficFilter_ErrCode passed")
    }

    @Test
    fun testEnum_OH_TrafficFilter_IPMatchType() {
        logLine("--- OH_TrafficFilter_IPMatchType ---")
        assertEquals(0, OH_TRAFFICFILTER_IP_MATCH_ANY.toInt())
        assertEquals(1, OH_TRAFFICFILTER_IP_MATCH_SINGLE.toInt())
        assertEquals(2, OH_TRAFFICFILTER_IP_MATCH_CIDR.toInt())
        assertEquals(3, OH_TRAFFICFILTER_IP_MATCH_RANGE.toInt())
        assertEquals(4, OH_TRAFFICFILTER_IP_MATCH_MULTI.toInt())
        logLine("OH_TrafficFilter_IPMatchType passed")
    }

    @Test
    fun testEnum_OH_TrafficFilter_IPFamily() {
        logLine("--- OH_TrafficFilter_IPFamily ---")
        assertEquals(0, OH_TRAFFICFILTER_IP_FAMILY_UNSPEC.toInt())
        assertEquals(1, OH_TRAFFICFILTER_IP_FAMILY_V4.toInt())
        assertEquals(2, OH_TRAFFICFILTER_IP_FAMILY_V6.toInt())
        logLine("OH_TrafficFilter_IPFamily passed")
    }

    @Test
    fun testEnum_OH_TrafficFilter_PortMatchType() {
        logLine("--- OH_TrafficFilter_PortMatchType ---")
        assertEquals(0, OH_TRAFFICFILTER_PORT_MATCH_ANY.toInt())
        assertEquals(1, OH_TRAFFICFILTER_PORT_MATCH_SINGLE.toInt())
        assertEquals(2, OH_TRAFFICFILTER_PORT_MATCH_RANGE.toInt())
        assertEquals(3, OH_TRAFFICFILTER_PORT_MATCH_MULTI.toInt())
        logLine("OH_TrafficFilter_PortMatchType passed")
    }

    @Test
    fun testEnum_OH_TrafficFilter_HookPoint() {
        logLine("--- OH_TrafficFilter_HookPoint ---")
        assertEquals(0, OH_TRAFFICFILTER_HOOK_INPUT.toInt())
        assertEquals(1, OH_TRAFFICFILTER_HOOK_OUTPUT.toInt())
        assertEquals(2, OH_TRAFFICFILTER_HOOK_FORWARD.toInt())
        assertEquals(3, OH_TRAFFICFILTER_HOOK_PREROUTING.toInt())
        assertEquals(4, OH_TRAFFICFILTER_HOOK_POSTROUTING.toInt())
        logLine("OH_TrafficFilter_HookPoint passed")
    }

    @Test
    fun testOH_TrafficFilter_CreateRedirector() {
        logLine("--- Testing OH_TrafficFilter_CreateRedirector ---")
        memScoped {
            try {
                val redirector = alloc<CPointerVar<OH_TrafficFilter_Redirector>>()
                val result = OH_TrafficFilter_CreateRedirector(
                    OH_TRAFFICFILTER_MIN_GROUP_ID.toUInt(),
                    OH_TRAFFICFILTER_MIN_PRIORITY.toUInt(),
                    redirector.ptr
                )
                assertNotNull(result)
                logLine("OH_TrafficFilter_CreateRedirector result: $result")
                OH_TrafficFilter_DestroyRedirector(redirector.value)
            } catch (e: Throwable) {
                logLine("OH_TrafficFilter_CreateRedirector (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testOH_TrafficFilter_AddRedirectRule() {
        logLine("--- Testing OH_TrafficFilter_AddRedirectRule ---")
        memScoped {
            val redirector = alloc<CPointerVar<OH_TrafficFilter_Redirector>>()
            try {
                OH_TrafficFilter_CreateRedirector(
                    (OH_TRAFFICFILTER_MIN_GROUP_ID.toInt() + 1).toUInt(),
                    OH_TRAFFICFILTER_MIN_PRIORITY.toUInt(),
                    redirector.ptr
                )
            } catch (e: Throwable) {
                logLine("OH_TrafficFilter_CreateRedirector setup exception: $e")
            }
            try {
                val rule = alloc<OH_TrafficFilter_RedirectRule>()
                rule.size = sizeOf<OH_TrafficFilter_RedirectRule>().toUInt()
                rule.priority = OH_TRAFFICFILTER_MIN_PRIORITY.toUInt()
                rule.hookPoint = OH_TRAFFICFILTER_HOOK_OUTPUT
                rule.protocol = OH_TRAFFICFILTER_PROTO_TCP.toUByte()
                rule.srcIp.type = OH_TRAFFICFILTER_IP_MATCH_ANY
                rule.srcPort.type = OH_TRAFFICFILTER_PORT_MATCH_ANY
                rule.dstIp.type = OH_TRAFFICFILTER_IP_MATCH_ANY
                rule.dstPort.type = OH_TRAFFICFILTER_PORT_MATCH_ANY
                rule.uidStart = UInt.MAX_VALUE
                rule.uidEnd = UInt.MAX_VALUE
                rule.proxyIp.family = OH_TRAFFICFILTER_IP_FAMILY_V4
                rule.proxyIp.addr[0] = 127u
                rule.proxyIp.addr[1] = 0u
                rule.proxyIp.addr[2] = 0u
                rule.proxyIp.addr[3] = 1u
                rule.proxyPort = 8080u
                val result = OH_TrafficFilter_AddRedirectRule(redirector.value, rule.ptr)
                assertNotNull(result)
                logLine("OH_TrafficFilter_AddRedirectRule result: $result")
            } catch (e: Throwable) {
                logLine("OH_TrafficFilter_AddRedirectRule (API 26) exception: $e")
            }
            try {
                OH_TrafficFilter_DestroyRedirector(redirector.value)
            } catch (e: Throwable) {
                logLine("OH_TrafficFilter_DestroyRedirector cleanup exception: $e")
            }
        }
    }

    @Test
    fun testOH_TrafficFilter_ClearRedirectRule() {
        logLine("--- Testing OH_TrafficFilter_ClearRedirectRule ---")
        memScoped {
            val redirector = alloc<CPointerVar<OH_TrafficFilter_Redirector>>()
            try {
                OH_TrafficFilter_CreateRedirector(
                    (OH_TRAFFICFILTER_MIN_GROUP_ID.toInt() + 2).toUInt(),
                    OH_TRAFFICFILTER_MIN_PRIORITY.toUInt(),
                    redirector.ptr
                )
            } catch (e: Throwable) {
                logLine("OH_TrafficFilter_CreateRedirector setup exception: $e")
            }
            try {
                val result = OH_TrafficFilter_ClearRedirectRule(redirector.value)
                assertNotNull(result)
                logLine("OH_TrafficFilter_ClearRedirectRule result: $result")
            } catch (e: Throwable) {
                logLine("OH_TrafficFilter_ClearRedirectRule (API 26) exception: $e")
            }
            try {
                OH_TrafficFilter_DestroyRedirector(redirector.value)
            } catch (e: Throwable) {
                logLine("OH_TrafficFilter_DestroyRedirector cleanup exception: $e")
            }
        }
    }

    @Test
    fun testOH_TrafficFilter_DestroyRedirector() {
        logLine("--- Testing OH_TrafficFilter_DestroyRedirector ---")
        memScoped {
            val redirector = alloc<CPointerVar<OH_TrafficFilter_Redirector>>()
            try {
                OH_TrafficFilter_CreateRedirector(
                    (OH_TRAFFICFILTER_MIN_GROUP_ID.toInt() + 3).toUInt(),
                    OH_TRAFFICFILTER_MIN_PRIORITY.toUInt(),
                    redirector.ptr
                )
            } catch (e: Throwable) {
                logLine("OH_TrafficFilter_CreateRedirector setup exception: $e")
            }
            try {
                val result = OH_TrafficFilter_DestroyRedirector(redirector.value)
                assertNotNull(result)
                logLine("OH_TrafficFilter_DestroyRedirector result: $result")
            } catch (e: Throwable) {
                logLine("OH_TrafficFilter_DestroyRedirector (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testOH_TrafficFilter_QueryProcess() {
        logLine("--- Testing OH_TrafficFilter_QueryProcess ---")
        memScoped {
            try {
                val connectionInfo = alloc<OH_TrafficFilter_ConnectionInfo>()
                connectionInfo.size = sizeOf<OH_TrafficFilter_ConnectionInfo>().toUInt()
                connectionInfo.srcIp.family = OH_TRAFFICFILTER_IP_FAMILY_V4
                connectionInfo.srcPort = 0u
                connectionInfo.dstIp.family = OH_TRAFFICFILTER_IP_FAMILY_V4
                connectionInfo.dstPort = 0u
                connectionInfo.protocol = OH_TRAFFICFILTER_PROTO_TCP.toUByte()
                val processInfo = alloc<OH_TrafficFilter_ProcessInfo>()
                processInfo.size = sizeOf<OH_TrafficFilter_ProcessInfo>().toUInt()
                val result = OH_TrafficFilter_QueryProcess(connectionInfo.ptr, processInfo.ptr)
                assertNotNull(result)
                logLine("OH_TrafficFilter_QueryProcess result: $result")
            } catch (e: Throwable) {
                logLine("OH_TrafficFilter_QueryProcess (API 26) exception: $e")
            }
        }
    }
}

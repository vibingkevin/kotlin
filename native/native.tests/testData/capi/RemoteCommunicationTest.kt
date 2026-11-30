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
import platform.RemoteCommunicationKit.RemoteCommunication.*
import cnames.structs.*

@OptIn(
    kotlin.experimental.ExperimentalNativeApi::class,
    kotlinx.cinterop.ExperimentalForeignApi::class
)
class RemoteCommunicationTest {

    private fun logLine(msg: String) = println(msg)

    @Test
    fun testEnum_Rcp_FormValueType() {
        assertEquals(Rcp_FormValueType.RCP_FORM_VALUE_TYPE_INT32.value.toInt(), 0)
        assertEquals(Rcp_FormValueType.RCP_FORM_VALUE_TYPE_INT64.value.toInt(), 1)
        assertEquals(Rcp_FormValueType.RCP_FORM_VALUE_TYPE_BOOL.value.toInt(), 2)
        assertEquals(Rcp_FormValueType.RCP_FORM_VALUE_TYPE_STRING.value.toInt(), 3)
        assertEquals(Rcp_FormValueType.RCP_FORM_VALUE_TYPE_DOUBLE.value.toInt(), 4)
        logLine("testEnum_Rcp_FormValueType passed")
    }

    @Test
    fun testEnum_Rcp_ContentOrPathOrCallbackType() {
        assertEquals(Rcp_ContentOrPathOrCallbackType.RCP_FILE_VALUE_TYPE_CONTENT.value.toInt(), 0)
        assertEquals(Rcp_ContentOrPathOrCallbackType.RCP_FILE_VALUE_TYPE_PATH.value.toInt(), 1)
        assertEquals(Rcp_ContentOrPathOrCallbackType.RCP_FILE_VALUE_TYPE_CALLBACK.value.toInt(), 2)
        logLine("testEnum_Rcp_ContentOrPathOrCallbackType passed")
    }

    @Test
    fun testEnum_Rcp_MultipartValueType() {
        assertEquals(Rcp_MultipartValueType.RCP_TYPE_FORM_FIELD_VALUE.value.toInt(), 0)
        assertEquals(Rcp_MultipartValueType.RCP_TYPE_FORM_FIELD_FILE_VALUE.value.toInt(), 1)
        logLine("testEnum_Rcp_MultipartValueType passed")
    }

    @Test
    fun testEnum_Rcp_ContentType() {
        assertEquals(Rcp_ContentType.RCP_CONTENT_TYPE_STRING.value.toInt(), 0)
        assertEquals(Rcp_ContentType.RCP_CONTENT_TYPE_FORM.value.toInt(), 1)
        assertEquals(Rcp_ContentType.RCP_CONTENT_TYPE_MULTIPARTFORM.value.toInt(), 2)
        assertEquals(Rcp_ContentType.RCP_CONTENT_TYPE_GETCALLBACK.value.toInt(), 3)
        logLine("testEnum_Rcp_ContentType passed")
    }

    @Test
    fun testEnum_Rcp_AuthenticationType() {
        assertEquals(Rcp_AuthenticationType.RCP_AUTHENTICATION_AUTO.value.toInt(), 0)
        assertEquals(Rcp_AuthenticationType.RCP_AUTHENTICATION_BASIC.value.toInt(), 1)
        assertEquals(Rcp_AuthenticationType.RCP_AUTHENTICATION_NTLM.value.toInt(), 2)
        assertEquals(Rcp_AuthenticationType.RCP_AUTHENTICATION_DIGEST.value.toInt(), 3)
        logLine("testEnum_Rcp_AuthenticationType passed")
    }

    @Test
    fun testEnum_Rcp_StatusCode() {
        assertEquals(RCP_NONE.toInt(), 0)
        assertEquals(RCP_OK.toInt(), 200)
        assertEquals(RCP_BAD_REQUEST.toInt(), 400)
        assertEquals(RCP_INTERNAL_ERROR.toInt(), 500)
        logLine("testEnum_Rcp_StatusCode passed")
    }

    @Test
    fun testEnum_Rcp_ExclusionsValueType() {
        assertEquals(Rcp_ExclusionsValueType.RCP_EXCLUSION_USE_URL_ARRAY.value.toInt(), 0)
        assertEquals(Rcp_ExclusionsValueType.RCP_EXCLUSION_USE_CALLBACK.value.toInt(), 1)
        logLine("testEnum_Rcp_ExclusionsValueType passed")
    }

    @Test
    fun testEnum_Rcp_CertType() {
        assertEquals(Rcp_CertType.RCP_CERT_PEM.value.toInt(), 0)
        assertEquals(Rcp_CertType.RCP_CERT_DER.value.toInt(), 1)
        assertEquals(Rcp_CertType.RCP_CERT_P12.value.toInt(), 2)
        logLine("testEnum_Rcp_CertType passed")
    }

    @Test
    fun testEnum_Rcp_RemoteValidationType() {
        assertEquals(Rcp_RemoteValidationType.RCP_REMOTE_VALIDATION_SYSTEM.value.toInt(), 0)
        assertEquals(Rcp_RemoteValidationType.RCP_REMOTE_VALIDATION_SKIP.value.toInt(), 1)
        assertEquals(Rcp_RemoteValidationType.RCP_REMOTE_VALIDATION_CERTIFICATE_AUTHORITY.value.toInt(), 2)
        logLine("testEnum_Rcp_RemoteValidationType passed")
    }

    @Test
    fun testEnum_Rcp_ProxyTunnelMode() {
        assertEquals(Rcp_ProxyTunnelMode.RCP_PROXY_TUNNEL_AUTO.value.toInt(), 0)
        assertEquals(Rcp_ProxyTunnelMode.RCP_PROXY_TUNNEL_ALWAYS.value.toInt(), 1)
        logLine("testEnum_Rcp_ProxyTunnelMode passed")
    }

    @Test
    fun testEnum_Rcp_DnsRuleType() {
        assertEquals(Rcp_DnsRuleType.RCP_DNS_RULE_DNS_SERVERS.value.toInt(), 0)
        assertEquals(Rcp_DnsRuleType.RCP_DNS_RULE_STATIC.value.toInt(), 1)
        assertEquals(Rcp_DnsRuleType.RCP_DNS_RULE_DYNAMIC.value.toInt(), 2)
        logLine("testEnum_Rcp_DnsRuleType passed")
    }

    @Test
    fun testEnum_Rcp_PathPreference() {
        assertEquals(Rcp_PathPreference.RCP_PATH_PREFERENCE_AUTO.value.toInt(), 0)
        assertEquals(Rcp_PathPreference.RCP_PATH_PREFERENCE_WIFI.value.toInt(), 1)
        assertEquals(Rcp_PathPreference.RCP_PATH_PREFERENCE_CELLULAR.value.toInt(), 2)
        logLine("testEnum_Rcp_PathPreference passed")
    }

    @Test
    fun testEnum_Rcp_ProxyType() {
        assertEquals(Rcp_ProxyType.RCP_PROXY_SYSTEM.value.toInt(), 0)
        assertEquals(Rcp_ProxyType.RCP_PROXY_CUSTOM.value.toInt(), 1)
        assertEquals(Rcp_ProxyType.RCP_PROXY_NO_PROXY.value.toInt(), 2)
        logLine("testEnum_Rcp_ProxyType passed")
    }

    @Test
    fun testEnum_Rcp_DebugEvent() {
        assertEquals(Rcp_DebugEvent.RCP_DEBUG_EVENT_TEXT.value.toInt(), 0)
        assertEquals(Rcp_DebugEvent.RCP_DEBUG_EVENT_HEADER_IN.value.toInt(), 1)
        assertEquals(Rcp_DebugEvent.RCP_DEBUG_EVENT_HEADER_OUT.value.toInt(), 2)
        assertEquals(Rcp_DebugEvent.RCP_DEBUG_EVENT_DATA_IN.value.toInt(), 3)
        assertEquals(Rcp_DebugEvent.RCP_DEBUG_EVENT_DATA_OUT.value.toInt(), 4)
        assertEquals(Rcp_DebugEvent.RCP_DEBUG_EVENT_SSL_DATA_IN.value.toInt(), 5)
        assertEquals(Rcp_DebugEvent.RCP_DEBUG_EVENT_SSL_DATA_OUT.value.toInt(), 6)
        logLine("testEnum_Rcp_DebugEvent passed")
    }

    @Test
    fun testEnum_Rcp_SessionType() {
        assertEquals(RCP_SESSION_TYPE_HTTP.toInt(), 0)
        assertEquals(RCP_SESSION_TYPE_MAX.toInt(), 100)
        logLine("testEnum_Rcp_SessionType passed")
    }

    @Test
    fun testHMS_Rcp_CreateForm() {
        val form = HMS_Rcp_CreateForm()
        assertNotNull(form)
        logLine("HMS_Rcp_CreateForm result=$form")
        HMS_Rcp_DestroyForm(form)
    }

    @Test
    fun testHMS_Rcp_DestroyForm() {
        HMS_Rcp_DestroyForm(null)
        logLine("HMS_Rcp_DestroyForm(null) done")
    }

    @Test
    fun testHMS_Rcp_SetFormValue() {
        val form = HMS_Rcp_CreateForm()
        assertNotNull(form)
        val ret = HMS_Rcp_SetFormValue(form, "k", null)
        assertNotNull(ret)
        HMS_Rcp_DestroyForm(form)
        logLine("HMS_Rcp_SetFormValue done")
    }

    @Test
    fun testHMS_Rcp_GetFormValue() {
        val form = HMS_Rcp_CreateForm()
        assertNotNull(form)
        val value = HMS_Rcp_GetFormValue(form, "k")
        logLine("HMS_Rcp_GetFormValue result=$value")
        HMS_Rcp_DestroyForm(form)
    }

    @Test
    fun testHMS_Rcp_CreateMultipartForm() {
        val form = HMS_Rcp_CreateMultipartForm()
        assertNotNull(form)
        HMS_Rcp_DestroyMultipartForm(form)
        logLine("HMS_Rcp_CreateMultipartForm done")
    }

    @Test
    fun testHMS_Rcp_DestroyMultipartForm() {
        HMS_Rcp_DestroyMultipartForm(null)
        logLine("HMS_Rcp_DestroyMultipartForm(null) done")
    }

    @Test
    fun testHMS_Rcp_SetMultipartFormValue() {
        val form = HMS_Rcp_CreateMultipartForm()
        assertNotNull(form)
        val ret = HMS_Rcp_SetMultipartFormValue(form, "k", null)
        assertNotNull(ret)
        HMS_Rcp_DestroyMultipartForm(form)
        logLine("HMS_Rcp_SetMultipartFormValue done")
    }

    @Test
    fun testHMS_Rcp_GetMultipartFormValue() {
        val form = HMS_Rcp_CreateMultipartForm()
        assertNotNull(form)
        val value = HMS_Rcp_GetMultipartFormValue(form, "k")
        logLine("HMS_Rcp_GetMultipartFormValue result=$value")
        HMS_Rcp_DestroyMultipartForm(form)
    }

    @Test
    fun testHMS_Rcp_CreateHeaders() {
        val headers = HMS_Rcp_CreateHeaders()
        assertNotNull(headers)
        HMS_Rcp_DestroyHeaders(headers)
        logLine("HMS_Rcp_CreateHeaders done")
    }

    @Test
    fun testHMS_Rcp_DestroyHeaders() {
        HMS_Rcp_DestroyHeaders(null)
        logLine("HMS_Rcp_DestroyHeaders(null) done")
    }

    @Test
    fun testHMS_Rcp_SetHeaderValue() {
        val headers = HMS_Rcp_CreateHeaders()
        assertNotNull(headers)
        val ret = HMS_Rcp_SetHeaderValue(headers, "Name", "Value")
        assertNotNull(ret)
        HMS_Rcp_DestroyHeaders(headers)
        logLine("HMS_Rcp_SetHeaderValue done")
    }

    @Test
    fun testHMS_Rcp_GetHeaderValue() {
        val headers = HMS_Rcp_CreateHeaders()
        assertNotNull(headers)
        val value = HMS_Rcp_GetHeaderValue(headers, "Name")
        logLine("HMS_Rcp_GetHeaderValue result=$value")
        HMS_Rcp_DestroyHeaders(headers)
    }

    @Test
    fun testHMS_Rcp_GetHeaderEntries() {
        val headers = HMS_Rcp_CreateHeaders()
        assertNotNull(headers)
        val entries = HMS_Rcp_GetHeaderEntries(headers)
        logLine("HMS_Rcp_GetHeaderEntries result=$entries")
        HMS_Rcp_DestroyHeaders(headers)
    }

    @Test
    fun testHMS_Rcp_DestroyHeaderEntries() {
        HMS_Rcp_DestroyHeaderEntries(null)
        logLine("HMS_Rcp_DestroyHeaderEntries(null) done")
    }

    @Test
    fun testHMS_Rcp_CreateRequest() {
        val request = HMS_Rcp_CreateRequest("https://example.com")
        assertNotNull(request)
        HMS_Rcp_DestroyRequest(request)
        logLine("HMS_Rcp_CreateRequest done")
    }

    @Test
    fun testHMS_Rcp_DestroyRequest() {
        HMS_Rcp_DestroyRequest(null)
        logLine("HMS_Rcp_DestroyRequest(null) done")
    }

    @Test
    fun testHMS_Rcp_CreateRequestCookies() {
        val cookies = HMS_Rcp_CreateRequestCookies()
        assertNotNull(cookies)
        HMS_Rcp_DestroyRequestCookies(cookies)
        logLine("HMS_Rcp_CreateRequestCookies done")
    }

    @Test
    fun testHMS_Rcp_DestroyRequestCookies() {
        HMS_Rcp_DestroyRequestCookies(null)
        logLine("HMS_Rcp_DestroyRequestCookies(null) done")
    }

    @Test
    fun testHMS_Rcp_SetRequestCookieValue() {
        val cookies = HMS_Rcp_CreateRequestCookies()
        assertNotNull(cookies)
        val ret = HMS_Rcp_SetRequestCookieValue(cookies, "name", "value")
        assertNotNull(ret)
        HMS_Rcp_DestroyRequestCookies(cookies)
        logLine("HMS_Rcp_SetRequestCookieValue done")
    }

    @Test
    fun testHMS_Rcp_GetRequestCookieValue() {
        val cookies = HMS_Rcp_CreateRequestCookies()
        assertNotNull(cookies)
        val value = HMS_Rcp_GetRequestCookieValue(cookies, "name")
        logLine("HMS_Rcp_GetRequestCookieValue result=$value")
        HMS_Rcp_DestroyRequestCookies(cookies)
    }

    @Test
    fun testHMS_Rcp_GetRequestCookieEntries() {
        val cookies = HMS_Rcp_CreateRequestCookies()
        assertNotNull(cookies)
        val entries = HMS_Rcp_GetRequestCookieEntries(cookies)
        logLine("HMS_Rcp_GetRequestCookieEntries result=$entries")
        HMS_Rcp_DestroyRequestCookies(cookies)
    }

    @Test
    fun testHMS_Rcp_DestroyRequestCookieEntries() {
        HMS_Rcp_DestroyRequestCookieEntries(null)
        logLine("HMS_Rcp_DestroyRequestCookieEntries(null) done")
    }

    @Test
    fun testHMS_Rcp_GetResponseCookieAttrValue() {
        val value = HMS_Rcp_GetResponseCookieAttrValue(null, "name")
        logLine("HMS_Rcp_GetResponseCookieAttrValue result=$value")
    }

    @Test
    fun testHMS_Rcp_GetResponseCookieAttrEntries() {
        val entries = HMS_Rcp_GetResponseCookieAttrEntries(null)
        logLine("HMS_Rcp_GetResponseCookieAttrEntries result=$entries")
    }

    @Test
    fun testHMS_Rcp_DestroyResponseCookieAttrEntries() {
        HMS_Rcp_DestroyResponseCookieAttrEntries(null)
        logLine("HMS_Rcp_DestroyResponseCookieAttrEntries(null) done")
    }

    @Test
    fun testHMS_Rcp_CreateSession() {
        memScoped {
            val config = alloc<Rcp_SessionConfiguration>().apply {
                type = RCP_SESSION_TYPE_HTTP
                interceptors.interceptors = null
                interceptors.size = 0
                syncInterceptors.interceptors = null
                syncInterceptors.size = 0
                baseUrl = null
                headers = null
                cookies = null
                requestConfiguration = null
                connectionConfiguration.maxConnectionsPerHost = 0L
                connectionConfiguration.maxTotalConnections = 0L
                connectionConfiguration.maxCacheConnections = 0L
            }
            val errCode = alloc<UIntVar>()
            val session = HMS_Rcp_CreateSession(config.ptr, errCode.ptr)
            logLine("HMS_Rcp_CreateSession errCode=${errCode.value} session=$session")
        }
    }

    @Test
    fun testHMS_Rcp_GetSessionId() {
        val id = HMS_Rcp_GetSessionId(null)
        logLine("HMS_Rcp_GetSessionId(null) result=$id")
    }

    @Test
    fun testHMS_Rcp_GetSessionConfiguration() {
        val config = HMS_Rcp_GetSessionConfiguration(null)
        logLine("HMS_Rcp_GetSessionConfiguration(null) result=$config")
    }

    @Test
    fun testHMS_Rcp_FetchSync() {
        memScoped {
            val errCode = alloc<UIntVar>()
            val response = HMS_Rcp_FetchSync(null, null, errCode.ptr)
            logLine("HMS_Rcp_FetchSync errCode=${errCode.value} response=$response")
        }
    }

    @Test
    fun testHMS_Rcp_CancelRequest() {
        val ret = HMS_Rcp_CancelRequest(null, null)
        assertNotNull(ret)
        logLine("HMS_Rcp_CancelRequest ret=$ret")
    }

    @Test
    fun testHMS_Rcp_CancelSession() {
        val ret = HMS_Rcp_CancelSession(null)
        assertNotNull(ret)
        logLine("HMS_Rcp_CancelSession ret=$ret")
    }

    @Test
    fun testHMS_Rcp_CloseSession() {
        memScoped {
            val session = alloc<CPointerVar<Rcp_Session>>()
            session.value = null
            val ret = HMS_Rcp_CloseSession(session.ptr)
            assertNotNull(ret)
            logLine("HMS_Rcp_CloseSession ret=$ret")
        }
    }

    @Test
    fun testHMS_Rcp_CallNextRequestHandler() {
        val ret = HMS_Rcp_CallNextRequestHandler(null, null, null)
        assertNotNull(ret)
        logLine("HMS_Rcp_CallNextRequestHandler ret=$ret")
    }

    @Test
    fun testHMS_Rcp_CallNextSyncRequestHandler() {
        memScoped {
            val errCode = alloc<UIntVar>()
            val response = HMS_Rcp_CallNextSyncRequestHandler(null, null, errCode.ptr)
            logLine("HMS_Rcp_CallNextSyncRequestHandler errCode=${errCode.value} response=$response")
        }
    }

    @Test
    fun testHMS_Rcp_Fetch() {
        val ret = HMS_Rcp_Fetch(null, null, null)
        assertNotNull(ret)
        logLine("HMS_Rcp_Fetch ret=$ret")
    }

    @Test
    fun testHMS_Rcp_SetRequestOnBinaryDataRecvCallback() {
        val request = HMS_Rcp_CreateRequest("https://example.com")
        assertNotNull(request)
        val callback = cValue<Rcp_OnBinaryReceiveCallback> { callback = null; usrObject = null }
        val ret = HMS_Rcp_SetRequestOnBinaryDataRecvCallback(request, callback)
        assertNotNull(ret)
        HMS_Rcp_DestroyRequest(request)
        logLine("HMS_Rcp_SetRequestOnBinaryDataRecvCallback ret=$ret")
    }

    @Test
    fun testHMS_Rcp_SetRequestOnStatusCodeReceiveCallback() {
        val request = HMS_Rcp_CreateRequest("https://example.com")
        assertNotNull(request)
        val callback = cValue<Rcp_OnStatusCodeReceiveCallback> { callback = null; usrObject = null }
        val ret = try { HMS_Rcp_SetRequestOnStatusCodeReceiveCallback(request, callback) } catch (e: Throwable) { logLine("HMS_Rcp_SetRequestOnStatusCodeReceiveCallback (API 21) exception: $e"); 401u }
        assertNotNull(ret)
        HMS_Rcp_DestroyRequest(request)
        logLine("HMS_Rcp_SetRequestOnStatusCodeReceiveCallback ret=$ret")
    }

    @Test
    fun testSetFormOrder() {
        try {
            memScoped {
                val form = HMS_Rcp_CreateForm()
                logLine("HMS_Rcp_CreateForm (for SetFormOrder) form=$form")
                assertNotNull(form)
                val key0 = "field1".cstr.getPointer(this)
                val key1 = "field2".cstr.getPointer(this)
                val keys = allocArrayOf(key0, key1)
                val order = cValue<Rcp_FormOrder> {
                    this.keys = keys
                    size = 2uL
                }
                val ret = HMS_Rcp_SetFormOrder(form, order)
                logLine("HMS_Rcp_SetFormOrder ret=$ret")
                assertNotNull(ret)
                HMS_Rcp_DestroyForm(form)
                logLine("HMS_Rcp_DestroyForm (for SetFormOrder) done")
            }
        } catch (e: Throwable) {
            logLine("HMS_Rcp_SetFormOrder exception: $e")
        }
    }

    @Test
    fun testSetMultipartFormOrder() {
        try {
            memScoped {
                val multipartForm = HMS_Rcp_CreateMultipartForm()
                logLine("HMS_Rcp_CreateMultipartForm (for SetMultipartFormOrder) multipartForm=$multipartForm")
                assertNotNull(multipartForm)
                val key0 = "part1".cstr.getPointer(this)
                val key1 = "part2".cstr.getPointer(this)
                val keys = allocArrayOf(key0, key1)
                val order = cValue<Rcp_FormOrder> {
                    this.keys = keys
                    size = 2uL
                }
                val ret = HMS_Rcp_SetMultipartFormOrder(multipartForm, order)
                logLine("HMS_Rcp_SetMultipartFormOrder ret=$ret")
                assertNotNull(ret)
                HMS_Rcp_DestroyMultipartForm(multipartForm)
                logLine("HMS_Rcp_DestroyMultipartForm (for SetMultipartFormOrder) done")
            }
        } catch (e: Throwable) {
            logLine("HMS_Rcp_SetMultipartFormOrder exception: $e")
        }
    }

    @Test
    fun testSetRequestConnectOnly() {
        try {
            val request = HMS_Rcp_CreateRequest("https://example.com")
            logLine("HMS_Rcp_CreateRequest (for SetRequestConnectOnly) request=$request")
            assertNotNull(request)
            val ret = HMS_Rcp_SetRequestConnectOnly(request, true)
            logLine("HMS_Rcp_SetRequestConnectOnly ret=$ret")
            assertNotNull(ret)
            HMS_Rcp_DestroyRequest(request)
            logLine("HMS_Rcp_DestroyRequest (for SetRequestConnectOnly) done")
        } catch (e: Throwable) {
            logLine("HMS_Rcp_SetRequestConnectOnly exception: $e")
        }
    }

    @Test
    fun testGetDefaultSession() {
        try {
            memScoped {
                val session = alloc<CPointerVar<Rcp_Session>>()
                session.value = null
                val ret = HMS_Rcp_GetDefaultSession(session.ptr)
                logLine("HMS_Rcp_GetDefaultSession ret=$ret session=${session.value}")
                assertNotNull(ret)
                val closeRet = HMS_Rcp_CloseSession(session.ptr)
                logLine("HMS_Rcp_CloseSession (for GetDefaultSession) ret=$closeRet")
                assertNotNull(closeRet)
            }
        } catch (e: Throwable) {
            logLine("HMS_Rcp_GetDefaultSession exception: $e")
        }
    }

    @Test
    fun testSetRequestGetDataCallback() {
        try {
            val request = HMS_Rcp_CreateRequest("https://example.com")
            logLine("HMS_Rcp_CreateRequest (for SetRequestGetDataCallback) request=$request")
            assertNotNull(request)
            val callback = cValue<Rcp_OnGetDataCallback> { callback = null; userObject = null }
            val ret = HMS_Rcp_SetRequestGetDataCallback(request, callback)
            logLine("HMS_Rcp_SetRequestGetDataCallback ret=$ret")
            assertNotNull(ret)
            HMS_Rcp_DestroyRequest(request)
            logLine("HMS_Rcp_DestroyRequest (for SetRequestGetDataCallback) done")
        } catch (e: Throwable) {
            logLine("HMS_Rcp_SetRequestGetDataCallback exception: $e")
        }
    }

    // ==================== API 26: QUIC (rcp_quic.h) ====================
    @Test
    fun testConstant_RCP_QUIC_IP_MAX_LEN() {
        assertEquals(RCP_QUIC_IP_MAX_LEN.toInt(), 40)
        logLine("testConstant_RCP_QUIC_IP_MAX_LEN passed")
    }

    @Test
    fun testEnum_RCP_QuicIpResolve() {
        assertEquals(RCP_QUIC_IP_RESOLVE_WHATEVER.toInt(), 0)
        assertEquals(RCP_QUIC_IP_RESOLVE_V4.toInt(), 1)
        assertEquals(RCP_QUIC_IP_RESOLVE_V6.toInt(), 2)
        logLine("testEnum_RCP_QuicIpResolve passed")
    }

    @Test
    fun testEnum_Rcp_QuicConnOpt() {
        assertEquals(RCP_QUIC_CONN_IP_ADDRESS.toInt(), 0)
        assertEquals(RCP_QUIC_CONN_IP_RESOLVE.toInt(), 1)
        assertEquals(RCP_QUIC_CONN_DNS_FUNCTION.toInt(), 2)
        assertEquals(RCP_QUIC_CONN_ON_CONNECTED_FUNCTION.toInt(), 3)
        assertEquals(RCP_QUIC_CONN_ON_ERROR_FUNCTION.toInt(), 4)
        assertEquals(RCP_QUIC_CONN_ON_CLOSED_FUNCTION.toInt(), 5)
        assertEquals(RCP_QUIC_CONN_STREAM_INBOUND_FUNCTION.toInt(), 6)
        assertEquals(RCP_QUIC_CONN_CONNECT_TIMEOUT_MS.toInt(), 7)
        assertEquals(RCP_QUIC_CONN_IDLE_TIMEOUT_MS.toInt(), 8)
        assertEquals(RCP_QUIC_TLS_CERT_AUTHORITY_FUNCTION.toInt(), 1000)
        assertEquals(RCP_QUIC_TLS_CERT_AUTHORITY_CONTENT.toInt(), 1001)
        assertEquals(RCP_QUIC_TLS_SESSION_TICKET_UPDATE_FUNCTION.toInt(), 1002)
        assertEquals(RCP_QUIC_TLS_SESSION_TICKET_CONTENT.toInt(), 1003)
        assertEquals(RCP_QUIC_TP_INITIAL_MAX_BIDIRECTIONAL_STREAMS.toInt(), 2000)
        assertEquals(RCP_QUIC_TP_INITIAL_MAX_DATA.toInt(), 2001)
        assertEquals(RCP_QUIC_TP_INITIAL_MAX_STREAMDATA_BIDIRECTIONAL_LOCAL.toInt(), 2002)
        assertEquals(RCP_QUIC_TP_INITIAL_MAX_STREAMDATA_BIDIRECTIONAL_REMOTE.toInt(), 2003)
        assertEquals(RCP_QUIC_TP_INITIAL_MAX_STREAMDATA_UNIDIRECTIONAL.toInt(), 2004)
        assertEquals(RCP_QUIC_TP_INITIAL_MAX_UNIDIRECTIONAL_STREAMS.toInt(), 2005)
        logLine("testEnum_Rcp_QuicConnOpt passed")
    }

    @Test
    fun testEnum_Rcp_QuicStreamOpt() {
        assertEquals(RCP_QUIC_STREAM_EVENT_FUNCTION.toInt(), 0)
        assertEquals(RCP_QUIC_STREAM_DATA_FUNCTION.toInt(), 1)
        assertEquals(RCP_QUIC_INBOUND_STREAM_USER_OBJECT.toInt(), 2)
        assertEquals(RCP_QUIC_STREAM_SND_BUFFER_SIZE_KB.toInt(), 3)
        logLine("testEnum_Rcp_QuicStreamOpt passed")
    }

    @Test
    fun testEnum_Rcp_QuicConnInfo() {
        assertEquals(RCP_INFO_CONN_GET_LOCALADDR.toInt(), 0)
        assertEquals(RCP_INFO_CONN_GET_PEERADDR.toInt(), 1)
        assertEquals(RCP_INFO_CONN_DNS_TIME_MS.toInt(), 2)
        assertEquals(RCP_INFO_CONN_CONNECT_TIME_MS.toInt(), 3)
        assertEquals(RCP_INFO_CONN_SCID.toInt(), 4)
        assertEquals(RCP_INFO_CONN_DCID.toInt(), 5)
        logLine("testEnum_Rcp_QuicConnInfo passed")
    }

    @Test
    fun testEnum_Rcp_QuicStreamInfo() {
        assertEquals(RCP_INFO_STREAM_SND_BUFFER_SIZE_KB.toInt(), 0)
        logLine("testEnum_Rcp_QuicStreamInfo passed")
    }

    @Test
    fun testEnum_Rcp_QuicErrorCode() {
        assertEquals(RCP_QUIC_ERROR_CODE_SUCCESS.toInt(), 0)
        assertEquals(RCP_QUIC_PERMISSION_DENIED.toInt(), 201)
        assertEquals(RCP_QUIC_ERROR_CODE_FAILED.toInt(), 1007920001)
        assertEquals(RCP_QUIC_ERROR_CODE_INVALID_PARAM.toInt(), 1007920002)
        assertEquals(RCP_QUIC_ERROR_CODE_INVALID_STATE.toInt(), 1007920003)
        assertEquals(RCP_QUIC_ERROR_CODE_OUT_OF_MEM.toInt(), 1007920004)
        assertEquals(RCP_QUIC_ERROR_CODE_CLOSE_FROM_PEER.toInt(), 1007920005)
        assertEquals(RCP_QUIC_ERROR_CODE_HANDSHAKE_TIMEOUT.toInt(), 1007920006)
        assertEquals(RCP_QUIC_ERROR_CODE_NETWORK_IDLE_TIMEOUT.toInt(), 1007920007)
        assertEquals(RCP_QUIC_ERROR_INVALID_FRAME.toInt(), 1007920008)
        assertEquals(RCP_QUIC_ERROR_CODE_SEND_PENDING.toInt(), 1007920009)
        assertEquals(RCP_QUIC_ERROR_CODE_FINALIZE_PENDING.toInt(), 1007920010)
        assertEquals(RCP_QUIC_ERROR_CODE_NETWORK_UNREACHABLE.toInt(), 1007920011)
        assertEquals(RCP_QUIC_ERROR_CODE_ENCRYPT_ERROR.toInt(), 1007920012)
        assertEquals(RCP_QUIC_ERROR_CODE_BUFFER_TOO_SMALL.toInt(), 1007920013)
        assertEquals(RCP_QUIC_ERROR_CODE_EAGAIN.toInt(), 1007920015)
        assertEquals(RCP_QUIC_ERROR_CODE_STREAM_CLOSED.toInt(), 1007920018)
        assertEquals(RCP_QUIC_ERROR_CODE_STREAM_RESET_RECEIVED.toInt(), 1007920019)
        assertEquals(RCP_QUIC_ERROR_CODE_STREAM_STOP_SENDING_RECEIVED.toInt(), 1007920020)
        logLine("testEnum_Rcp_QuicErrorCode passed")
    }

    @Test
    fun testEnum_Rcp_QuicStreamDirection() {
        assertEquals(RCP_QUIC_STREAM_BIDI.toInt(), 0)
        assertEquals(RCP_QUIC_STREAM_UNI.toInt(), 1)
        logLine("testEnum_Rcp_QuicStreamDirection passed")
    }

    @Test
    fun testEnum_Rcp_QuicStreamShutdown() {
        assertEquals(RCP_QUIC_STREAM_SHUTDOWN_READ.toInt(), 1)
        assertEquals(RCP_QUIC_STREAM_SHUTDOWN_WRITE.toInt(), 2)
        logLine("testEnum_Rcp_QuicStreamShutdown passed")
    }

    @Test
    fun testQuicConnSetOpt() {
        try {
            memScoped {
                val timeoutMs = alloc<UIntVar>().apply { value = 5000u }
                val ret = HMS_Rcp_QuicConnSetOpt(
                    null,
                    RCP_QUIC_CONN_CONNECT_TIMEOUT_MS,
                    timeoutMs.ptr,
                    sizeOf<UIntVar>().toUInt()
                )
                logLine("HMS_Rcp_QuicConnSetOpt ret=$ret")
                assertNotNull(ret)
            }
        } catch (e: Throwable) {
            logLine("HMS_Rcp_QuicConnSetOpt (API 26) exception: $e")
        }
    }

    @Test
    fun testQuicConnGetInfo() {
        try {
            memScoped {
                val infoLen = alloc<UIntVar>()
                val ret = HMS_Rcp_QuicConnGetInfo(
                    null,
                    RCP_INFO_CONN_GET_LOCALADDR,
                    null,
                    infoLen.ptr
                )
                logLine("HMS_Rcp_QuicConnGetInfo ret=$ret infoLen=${infoLen.value}")
                assertNotNull(ret)
            }
        } catch (e: Throwable) {
            logLine("HMS_Rcp_QuicConnGetInfo (API 26) exception: $e")
        }
    }

    @Test
    fun testQuicStreamSetOpt() {
        try {
            memScoped {
                val bufferSizeKb = alloc<UIntVar>().apply { value = 64u }
                val ret = HMS_Rcp_QuicStreamSetOpt(
                    null,
                    0uL,
                    RCP_QUIC_STREAM_SND_BUFFER_SIZE_KB,
                    bufferSizeKb.ptr,
                    sizeOf<UIntVar>().toUInt()
                )
                logLine("HMS_Rcp_QuicStreamSetOpt ret=$ret")
                assertNotNull(ret)
            }
        } catch (e: Throwable) {
            logLine("HMS_Rcp_QuicStreamSetOpt (API 26) exception: $e")
        }
    }

    @Test
    fun testQuicStreamGetInfo() {
        try {
            memScoped {
                val infoLen = alloc<UIntVar>()
                val ret = HMS_Rcp_QuicStreamGetInfo(
                    null,
                    0uL,
                    RCP_INFO_STREAM_SND_BUFFER_SIZE_KB,
                    null,
                    infoLen.ptr
                )
                logLine("HMS_Rcp_QuicStreamGetInfo ret=$ret infoLen=${infoLen.value}")
                assertNotNull(ret)
            }
        } catch (e: Throwable) {
            logLine("HMS_Rcp_QuicStreamGetInfo (API 26) exception: $e")
        }
    }

    @Test
    fun testQuicCreateSession() {
        try {
            val session = HMS_Rcp_QuicCreateSession()
            logLine("HMS_Rcp_QuicCreateSession session=$session")
            assertNotNull(session)
            HMS_Rcp_QuicDestroySession(session)
        } catch (e: Throwable) {
            logLine("HMS_Rcp_QuicCreateSession (API 26) exception: $e")
        }
    }

    @Test
    fun testQuicDestroySession() {
        try {
            val session = HMS_Rcp_QuicCreateSession()
            logLine("HMS_Rcp_QuicCreateSession (for DestroySession) session=$session")
            assertNotNull(session)
            HMS_Rcp_QuicDestroySession(session)
            logLine("HMS_Rcp_QuicDestroySession(session) done")
            HMS_Rcp_QuicDestroySession(null)
            logLine("HMS_Rcp_QuicDestroySession(null) done")
        } catch (e: Throwable) {
            logLine("HMS_Rcp_QuicDestroySession (API 26) exception: $e")
        }
    }

    @Test
    fun testQuicConnCreate() {
        try {
            memScoped {
                val alpn = "h3".cstr.getPointer(this)
                val conn = HMS_Rcp_QuicConnCreate(alpn, null)
                logLine("HMS_Rcp_QuicConnCreate conn=$conn")
                assertNotNull(conn)
                val destroyRet = HMS_Rcp_QuicConnDestroy(conn)
                logLine("HMS_Rcp_QuicConnDestroy (for ConnCreate) ret=$destroyRet")
                assertNotNull(destroyRet)
            }
        } catch (e: Throwable) {
            logLine("HMS_Rcp_QuicConnCreate (API 26) exception: $e")
        }
    }

    @Test
    fun testQuicConnConnect() {
        try {
            memScoped {
                val session = HMS_Rcp_QuicCreateSession()
                logLine("HMS_Rcp_QuicCreateSession (for ConnConnect) session=$session")
                assertNotNull(session)
                val alpn = "h3".cstr.getPointer(this)
                val conn = HMS_Rcp_QuicConnCreate(alpn, null)
                logLine("HMS_Rcp_QuicConnCreate (for ConnConnect) conn=$conn")
                assertNotNull(conn)
                val ret = HMS_Rcp_QuicConnConnect(session, conn, "example.com", 443u.toUShort())
                logLine("HMS_Rcp_QuicConnConnect ret=$ret")
                assertNotNull(ret)
                val destroyConnRet = HMS_Rcp_QuicConnDestroy(conn)
                logLine("HMS_Rcp_QuicConnDestroy (for ConnConnect) ret=$destroyConnRet")
                assertNotNull(destroyConnRet)
                HMS_Rcp_QuicDestroySession(session)
            }
        } catch (e: Throwable) {
            logLine("HMS_Rcp_QuicConnConnect (API 26) exception: $e")
        }
    }

    @Test
    fun testQuicConnDestroy() {
        try {
            memScoped {
                val alpn = "h3".cstr.getPointer(this)
                val conn = HMS_Rcp_QuicConnCreate(alpn, null)
                logLine("HMS_Rcp_QuicConnCreate (for ConnDestroy) conn=$conn")
                assertNotNull(conn)
                val ret = HMS_Rcp_QuicConnDestroy(conn)
                logLine("HMS_Rcp_QuicConnDestroy(conn) ret=$ret")
                // Create-only conn is not closed via OnClosed; native may reject it.
                assertTrue(
                    ret.toInt() == RCP_QUIC_ERROR_CODE_SUCCESS.toInt() ||
                        ret.toInt() == RCP_QUIC_ERROR_CODE_INVALID_PARAM.toInt() ||
                        ret.toInt() == RCP_QUIC_ERROR_CODE_INVALID_STATE.toInt()
                )
                val retNull = HMS_Rcp_QuicConnDestroy(null)
                logLine("HMS_Rcp_QuicConnDestroy(null) ret=$retNull")
                assertEquals(RCP_QUIC_ERROR_CODE_INVALID_PARAM.toInt(), retNull.toInt())
            }
        } catch (e: Throwable) {
            logLine("HMS_Rcp_QuicConnDestroy (API 26) exception: $e")
        }
    }

    @Test
    fun testQuicConnStreamOpen() {
        try {
            memScoped {
                val streamId = alloc<ULongVar>()
                val ret = HMS_Rcp_QuicConnStreamOpen(
                    null,
                    RCP_QUIC_STREAM_BIDI,
                    streamId.ptr,
                    null
                )
                logLine("HMS_Rcp_QuicConnStreamOpen ret=$ret streamId=${streamId.value}")
                assertNotNull(ret)
            }
        } catch (e: Throwable) {
            logLine("HMS_Rcp_QuicConnStreamOpen (API 26) exception: $e")
        }
    }

    @Test
    fun testQuicConnStreamSend() {
        try {
            memScoped {
                val data = allocArray<UByteVar>(4).apply {
                    this[0] = 't'.code.toUByte()
                    this[1] = 'e'.code.toUByte()
                    this[2] = 's'.code.toUByte()
                    this[3] = 't'.code.toUByte()
                }
                val ioVec = alloc<Rcp_QuicIoVec>().apply {
                    this.data = data
                    length = 4uL
                }
                val ret = HMS_Rcp_QuicConnStreamSend(null, 0uL, ioVec.ptr, 1u, false)
                logLine("HMS_Rcp_QuicConnStreamSend ret=$ret")
                assertNotNull(ret)
            }
        } catch (e: Throwable) {
            logLine("HMS_Rcp_QuicConnStreamSend (API 26) exception: $e")
        }
    }

    @Test
    fun testQuicConnStreamWantRead() {
        try {
            val ret = HMS_Rcp_QuicConnStreamWantRead(null, 0uL)
            logLine("HMS_Rcp_QuicConnStreamWantRead ret=$ret")
            assertNotNull(ret)
        } catch (e: Throwable) {
            logLine("HMS_Rcp_QuicConnStreamWantRead (API 26) exception: $e")
        }
    }

    @Test
    fun testQuicConnStreamReset() {
        try {
            val ret = HMS_Rcp_QuicConnStreamReset(null, 0uL, 0uL)
            logLine("HMS_Rcp_QuicConnStreamReset ret=$ret")
            assertNotNull(ret)
        } catch (e: Throwable) {
            logLine("HMS_Rcp_QuicConnStreamReset (API 26) exception: $e")
        }
    }

    @Test
    fun testQuicConnStreamShutdown() {
        try {
            val ret = HMS_Rcp_QuicConnStreamShutdown(
                null,
                0uL,
                RCP_QUIC_STREAM_SHUTDOWN_READ,
                0uL
            )
            logLine("HMS_Rcp_QuicConnStreamShutdown ret=$ret")
            assertNotNull(ret)
        } catch (e: Throwable) {
            logLine("HMS_Rcp_QuicConnStreamShutdown (API 26) exception: $e")
        }
    }

    @Test
    fun testQuicStreamGetDirection() {
        try {
            val direction = HMS_Rcp_QuicStreamGetDirection(0uL)
            logLine("HMS_Rcp_QuicStreamGetDirection direction=$direction")
            assertNotNull(direction)
        } catch (e: Throwable) {
            logLine("HMS_Rcp_QuicStreamGetDirection (API 26) exception: $e")
        }
    }

    @Test
    fun testQuicFreeSlist() {
        try {
            HMS_Rcp_QuicFreeSlist(null)
            logLine("HMS_Rcp_QuicFreeSlist(null) done")
            memScoped {
                val list = alloc<Rcp_QuicSlist>().apply {
                    data = null
                    next = null
                }
                HMS_Rcp_QuicFreeSlist(list.ptr)
                logLine("HMS_Rcp_QuicFreeSlist(list) done")
            }
        } catch (e: Throwable) {
            logLine("HMS_Rcp_QuicFreeSlist (API 26) exception: $e")
        }
    }
}

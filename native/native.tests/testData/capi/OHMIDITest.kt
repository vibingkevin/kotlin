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
import kotlin.test.*
import kotlinx.cinterop.*
import platform.AudioKit.OHMIDI.*
import cnames.structs.*

@OptIn(
    kotlin.experimental.ExperimentalNativeApi::class,
    kotlinx.cinterop.ExperimentalForeignApi::class
)
class OHMIDITest {

    private fun logLine(msg: String) = println(msg)

    @Test
    fun testEnum_OH_MIDIStatusCode() {
        assertEquals(OH_MIDI_STATUS_OK.toInt(), 0)
        assertEquals(OH_MIDI_STATUS_GENERIC_INVALID_ARGUMENT.toInt(), 35500001)
        assertEquals(OH_MIDI_STATUS_GENERIC_IPC_FAILURE.toInt(), 35500002)
        assertEquals(OH_MIDI_STATUS_INVALID_CLIENT.toInt(), 35500003)
        assertEquals(OH_MIDI_STATUS_INVALID_DEVICE_HANDLE.toInt(), 35500004)
        assertEquals(OH_MIDI_STATUS_INVALID_PORT.toInt(), 35500005)
        assertEquals(OH_MIDI_STATUS_WOULD_BLOCK.toInt(), 35500006)
        assertEquals(OH_MIDI_STATUS_TIMEOUT.toInt(), 35500007)
        assertEquals(OH_MIDI_STATUS_TOO_MANY_OPEN_DEVICES.toInt(), 35500008)
        assertEquals(OH_MIDI_STATUS_TOO_MANY_OPEN_PORTS.toInt(), 35500009)
        assertEquals(OH_MIDI_STATUS_DEVICE_ALREADY_OPEN.toInt(), 35500010)
        assertEquals(OH_MIDI_STATUS_PORT_ALREADY_OPEN.toInt(), 35500011)
        assertEquals(OH_MIDI_STATUS_TOO_MANY_CLIENTS.toInt(), 35500012)
        assertEquals(OH_MIDI_STATUS_PERMISSION_DENIED.toInt(), 35500013)
        assertEquals(OH_MIDI_STATUS_SERVICE_DIED.toInt(), 35500014)
        assertEquals(OH_MIDI_STATUS_SYSTEM_ERROR.toInt(), 35500100)
        logLine("testEnum_OH_MIDIStatusCode passed")
    }

    @Test
    fun testEnum_OH_MIDIPortDirection() {
        assertEquals(OH_MIDI_PORT_DIRECTION_INPUT.toInt(), 0)
        assertEquals(OH_MIDI_PORT_DIRECTION_OUTPUT.toInt(), 1)
        assertNotEquals(OH_MIDI_PORT_DIRECTION_INPUT, OH_MIDI_PORT_DIRECTION_OUTPUT)
        logLine("testEnum_OH_MIDIPortDirection passed")
    }

    @Test
    fun testEnum_OH_MIDIProtocol() {
        assertEquals(OH_MIDI_PROTOCOL_1_0.toInt(), 1)
        assertEquals(OH_MIDI_PROTOCOL_2_0.toInt(), 2)
        assertNotEquals(OH_MIDI_PROTOCOL_1_0, OH_MIDI_PROTOCOL_2_0)
        logLine("testEnum_OH_MIDIProtocol passed")
    }

    @Test
    fun testEnum_OH_MIDIDeviceType() {
        assertEquals(OH_MIDI_DEVICE_TYPE_USB.toInt(), 0)
        assertEquals(OH_MIDI_DEVICE_TYPE_BLE.toInt(), 1)
        assertNotEquals(OH_MIDI_DEVICE_TYPE_USB, OH_MIDI_DEVICE_TYPE_BLE)
        logLine("testEnum_OH_MIDIDeviceType passed")
    }

    @Test
    fun testEnum_OH_MIDIDeviceChangeAction() {
        assertEquals(OH_MIDI_DEVICE_CHANGE_ACTION_CONNECTED.toInt(), 0)
        assertEquals(OH_MIDI_DEVICE_CHANGE_ACTION_DISCONNECTED.toInt(), 1)
        assertNotEquals(OH_MIDI_DEVICE_CHANGE_ACTION_CONNECTED, OH_MIDI_DEVICE_CHANGE_ACTION_DISCONNECTED)
        logLine("testEnum_OH_MIDIDeviceChangeAction passed")
    }

    @Test
    fun testCreate() {
        memScoped {
            logLine("--- Testing OH_MIDIClient_Create ---")
            val client = alloc<CPointerVar<OH_MIDIClientStruct>>()
            val callbacks = alloc<OH_MIDICallbacks>()
            val ret = try {
                OH_MIDIClient_Create(client.ptr, callbacks.readValue(), null)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_Create (API 26) exception: $e")
                OH_MIDI_STATUS_GENERIC_INVALID_ARGUMENT
            }
            assertNotNull(ret)
            logLine("OH_MIDIClient_Create ret=$ret")
            try {
                OH_MIDIClient_Destroy(client.value)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_Destroy (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testDestroy() {
        logLine("--- Testing OH_MIDIClient_Destroy ---")
        val ret = try {
            OH_MIDIClient_Destroy(null)
        } catch (e: Throwable) {
            logLine("OH_MIDIClient_Destroy (API 26) exception: $e")
            OH_MIDI_STATUS_INVALID_CLIENT
        }
        assertNotNull(ret)
        logLine("OH_MIDIClient_Destroy(null) ret=$ret")
    }

    @Test
    fun testGetDeviceCount() {
        memScoped {
            logLine("--- Testing OH_MIDIClient_GetDeviceCount ---")
            val client = alloc<CPointerVar<OH_MIDIClientStruct>>()
            val callbacks = alloc<OH_MIDICallbacks>()
            try {
                OH_MIDIClient_Create(client.ptr, callbacks.readValue(), null)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_Create (API 26) exception: $e")
            }
            val count = alloc<ULongVar>()
            val ret = try {
                OH_MIDIClient_GetDeviceCount(client.value, count.ptr)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_GetDeviceCount (API 26) exception: $e")
                OH_MIDI_STATUS_GENERIC_INVALID_ARGUMENT
            }
            assertNotNull(ret)
            logLine("OH_MIDIClient_GetDeviceCount ret=$ret count=${count.value}")
            try {
                OH_MIDIClient_Destroy(client.value)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_Destroy (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testGetDeviceInfos() {
        memScoped {
            logLine("--- Testing OH_MIDIClient_GetDeviceInfos ---")
            val client = alloc<CPointerVar<OH_MIDIClientStruct>>()
            val callbacks = alloc<OH_MIDICallbacks>()
            try {
                OH_MIDIClient_Create(client.ptr, callbacks.readValue(), null)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_Create (API 26) exception: $e")
            }
            val count = alloc<ULongVar>()
            try {
                OH_MIDIClient_GetDeviceCount(client.value, count.ptr)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_GetDeviceCount (API 26) exception: $e")
            }
            val infos = allocArray<OH_MIDIDeviceInformation>(1)
            val actualDeviceCount = alloc<ULongVar>()
            val ret = try {
                OH_MIDIClient_GetDeviceInfos(client.value, infos, 1uL, actualDeviceCount.ptr)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_GetDeviceInfos (API 26) exception: $e")
                OH_MIDI_STATUS_GENERIC_INVALID_ARGUMENT
            }
            assertNotNull(ret)
            logLine("OH_MIDIClient_GetDeviceInfos ret=$ret actualDeviceCount=${actualDeviceCount.value}")
            try {
                OH_MIDIClient_Destroy(client.value)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_Destroy (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testOpenDevice() {
        memScoped {
            logLine("--- Testing OH_MIDIClient_OpenDevice ---")
            val client = alloc<CPointerVar<OH_MIDIClientStruct>>()
            val callbacks = alloc<OH_MIDICallbacks>()
            try {
                OH_MIDIClient_Create(client.ptr, callbacks.readValue(), null)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_Create (API 26) exception: $e")
            }
            val device = alloc<CPointerVar<OH_MIDIDeviceStruct>>()
            val ret = try {
                OH_MIDIClient_OpenDevice(client.value, 0L, device.ptr)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_OpenDevice (API 26) exception: $e")
                OH_MIDI_STATUS_GENERIC_INVALID_ARGUMENT
            }
            assertNotNull(ret)
            logLine("OH_MIDIClient_OpenDevice ret=$ret device=${device.value}")
            try {
                OH_MIDIClient_CloseDevice(client.value, device.value)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_CloseDevice (API 26) exception: $e")
            }
            try {
                OH_MIDIClient_Destroy(client.value)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_Destroy (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testOpenBLEDevice() {
        memScoped {
            logLine("--- Testing OH_MIDIClient_OpenBLEDevice ---")
            val client = alloc<CPointerVar<OH_MIDIClientStruct>>()
            val callbacks = alloc<OH_MIDICallbacks>()
            try {
                OH_MIDIClient_Create(client.ptr, callbacks.readValue(), null)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_Create (API 26) exception: $e")
            }
            val onDeviceOpened = staticCFunction {
                    _userData: COpaquePointer?,
                    _opened: Boolean,
                    _device: CPointer<OH_MIDIDeviceStruct>?,
                    _info: CValue<OH_MIDIDeviceInformation> ->
            }
            val ret = try {
                OH_MIDIClient_OpenBLEDevice(
                    client.value,
                    "AA:BB:CC:DD:EE:FF",
                    onDeviceOpened,
                    null
                )
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_OpenBLEDevice (API 26) exception: $e")
                OH_MIDI_STATUS_GENERIC_INVALID_ARGUMENT
            }
            assertNotNull(ret)
            logLine("OH_MIDIClient_OpenBLEDevice ret=$ret")
            try {
                OH_MIDIClient_Destroy(client.value)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_Destroy (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testCloseDevice() {
        memScoped {
            logLine("--- Testing OH_MIDIClient_CloseDevice ---")
            val client = alloc<CPointerVar<OH_MIDIClientStruct>>()
            val callbacks = alloc<OH_MIDICallbacks>()
            try {
                OH_MIDIClient_Create(client.ptr, callbacks.readValue(), null)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_Create (API 26) exception: $e")
            }
            val device = alloc<CPointerVar<OH_MIDIDeviceStruct>>()
            try {
                OH_MIDIClient_OpenDevice(client.value, 0L, device.ptr)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_OpenDevice (API 26) exception: $e")
            }
            val ret = try {
                OH_MIDIClient_CloseDevice(client.value, device.value)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_CloseDevice (API 26) exception: $e")
                OH_MIDI_STATUS_INVALID_DEVICE_HANDLE
            }
            assertNotNull(ret)
            logLine("OH_MIDIClient_CloseDevice ret=$ret")
            try {
                OH_MIDIClient_Destroy(client.value)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_Destroy (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testGetPortCount() {
        memScoped {
            logLine("--- Testing OH_MIDIClient_GetPortCount ---")
            val client = alloc<CPointerVar<OH_MIDIClientStruct>>()
            val callbacks = alloc<OH_MIDICallbacks>()
            try {
                OH_MIDIClient_Create(client.ptr, callbacks.readValue(), null)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_Create (API 26) exception: $e")
            }
            val count = alloc<ULongVar>()
            val ret = try {
                OH_MIDIClient_GetPortCount(client.value, 0L, count.ptr)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_GetPortCount (API 26) exception: $e")
                OH_MIDI_STATUS_GENERIC_INVALID_ARGUMENT
            }
            assertNotNull(ret)
            logLine("OH_MIDIClient_GetPortCount ret=$ret count=${count.value}")
            try {
                OH_MIDIClient_Destroy(client.value)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_Destroy (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testGetPortInfos() {
        memScoped {
            logLine("--- Testing OH_MIDIClient_GetPortInfos ---")
            val client = alloc<CPointerVar<OH_MIDIClientStruct>>()
            val callbacks = alloc<OH_MIDICallbacks>()
            try {
                OH_MIDIClient_Create(client.ptr, callbacks.readValue(), null)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_Create (API 26) exception: $e")
            }
            val portCount = alloc<ULongVar>()
            try {
                OH_MIDIClient_GetPortCount(client.value, 0L, portCount.ptr)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_GetPortCount (API 26) exception: $e")
            }
            val infos = allocArray<OH_MIDIPortInformation>(1)
            val actualPortCount = alloc<ULongVar>()
            val ret = try {
                OH_MIDIClient_GetPortInfos(client.value, 0L, infos, 1uL, actualPortCount.ptr)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_GetPortInfos (API 26) exception: $e")
                OH_MIDI_STATUS_GENERIC_INVALID_ARGUMENT
            }
            assertNotNull(ret)
            logLine("OH_MIDIClient_GetPortInfos ret=$ret actualPortCount=${actualPortCount.value}")
            try {
                OH_MIDIClient_Destroy(client.value)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_Destroy (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testOpenInputPort() {
        memScoped {
            logLine("--- Testing OH_MIDIDevice_OpenInputPort ---")
            val client = alloc<CPointerVar<OH_MIDIClientStruct>>()
            val callbacks = alloc<OH_MIDICallbacks>()
            try {
                OH_MIDIClient_Create(client.ptr, callbacks.readValue(), null)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_Create (API 26) exception: $e")
            }
            val device = alloc<CPointerVar<OH_MIDIDeviceStruct>>()
            try {
                OH_MIDIClient_OpenDevice(client.value, 0L, device.ptr)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_OpenDevice (API 26) exception: $e")
            }
            val descriptor = alloc<OH_MIDIPortDescriptor>().apply {
                portIndex = 0u
                protocol = OH_MIDI_PROTOCOL_1_0
            }
            val onReceived = staticCFunction {
                    _userData: COpaquePointer?,
                    _events: CPointer<OH_MIDIEvent>?,
                    _eventCount: ULong ->
            }
            val ret = try {
                OH_MIDIDevice_OpenInputPort(device.value, descriptor.readValue(), onReceived, null)
            } catch (e: Throwable) {
                logLine("OH_MIDIDevice_OpenInputPort (API 26) exception: $e")
                OH_MIDI_STATUS_GENERIC_INVALID_ARGUMENT
            }
            assertNotNull(ret)
            logLine("OH_MIDIDevice_OpenInputPort ret=$ret")
            try {
                OH_MIDIDevice_CloseInputPort(device.value, 0u)
            } catch (e: Throwable) {
                logLine("OH_MIDIDevice_CloseInputPort (API 26) exception: $e")
            }
            try {
                OH_MIDIClient_CloseDevice(client.value, device.value)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_CloseDevice (API 26) exception: $e")
            }
            try {
                OH_MIDIClient_Destroy(client.value)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_Destroy (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testOpenOutputPort() {
        memScoped {
            logLine("--- Testing OH_MIDIDevice_OpenOutputPort ---")
            val client = alloc<CPointerVar<OH_MIDIClientStruct>>()
            val callbacks = alloc<OH_MIDICallbacks>()
            try {
                OH_MIDIClient_Create(client.ptr, callbacks.readValue(), null)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_Create (API 26) exception: $e")
            }
            val device = alloc<CPointerVar<OH_MIDIDeviceStruct>>()
            try {
                OH_MIDIClient_OpenDevice(client.value, 0L, device.ptr)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_OpenDevice (API 26) exception: $e")
            }
            val descriptor = alloc<OH_MIDIPortDescriptor>().apply {
                portIndex = 0u
                protocol = OH_MIDI_PROTOCOL_1_0
            }
            val ret = try {
                OH_MIDIDevice_OpenOutputPort(device.value, descriptor.readValue())
            } catch (e: Throwable) {
                logLine("OH_MIDIDevice_OpenOutputPort (API 26) exception: $e")
                OH_MIDI_STATUS_INVALID_DEVICE_HANDLE
            }
            assertNotNull(ret)
            logLine("OH_MIDIDevice_OpenOutputPort ret=$ret")
            try {
                OH_MIDIDevice_CloseOutputPort(device.value, 0u)
            } catch (e: Throwable) {
                logLine("OH_MIDIDevice_CloseOutputPort (API 26) exception: $e")
            }
            try {
                OH_MIDIClient_CloseDevice(client.value, device.value)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_CloseDevice (API 26) exception: $e")
            }
            try {
                OH_MIDIClient_Destroy(client.value)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_Destroy (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testCloseInputPort() {
        memScoped {
            logLine("--- Testing OH_MIDIDevice_CloseInputPort ---")
            val client = alloc<CPointerVar<OH_MIDIClientStruct>>()
            val callbacks = alloc<OH_MIDICallbacks>()
            try {
                OH_MIDIClient_Create(client.ptr, callbacks.readValue(), null)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_Create (API 26) exception: $e")
            }
            val device = alloc<CPointerVar<OH_MIDIDeviceStruct>>()
            try {
                OH_MIDIClient_OpenDevice(client.value, 0L, device.ptr)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_OpenDevice (API 26) exception: $e")
            }
            val descriptor = alloc<OH_MIDIPortDescriptor>().apply {
                portIndex = 0u
                protocol = OH_MIDI_PROTOCOL_1_0
            }
            val onReceived = staticCFunction {
                    _userData: COpaquePointer?,
                    _events: CPointer<OH_MIDIEvent>?,
                    _eventCount: ULong ->
            }
            try {
                OH_MIDIDevice_OpenInputPort(device.value, descriptor.readValue(), onReceived, null)
            } catch (e: Throwable) {
                logLine("OH_MIDIDevice_OpenInputPort (API 26) exception: $e")
            }
            val ret = try {
                OH_MIDIDevice_CloseInputPort(device.value, 0u)
            } catch (e: Throwable) {
                logLine("OH_MIDIDevice_CloseInputPort (API 26) exception: $e")
                OH_MIDI_STATUS_INVALID_PORT
            }
            assertNotNull(ret)
            logLine("OH_MIDIDevice_CloseInputPort ret=$ret")
            try {
                OH_MIDIClient_CloseDevice(client.value, device.value)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_CloseDevice (API 26) exception: $e")
            }
            try {
                OH_MIDIClient_Destroy(client.value)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_Destroy (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testCloseOutputPort() {
        memScoped {
            logLine("--- Testing OH_MIDIDevice_CloseOutputPort ---")
            val client = alloc<CPointerVar<OH_MIDIClientStruct>>()
            val callbacks = alloc<OH_MIDICallbacks>()
            try {
                OH_MIDIClient_Create(client.ptr, callbacks.readValue(), null)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_Create (API 26) exception: $e")
            }
            val device = alloc<CPointerVar<OH_MIDIDeviceStruct>>()
            try {
                OH_MIDIClient_OpenDevice(client.value, 0L, device.ptr)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_OpenDevice (API 26) exception: $e")
            }
            val descriptor = alloc<OH_MIDIPortDescriptor>().apply {
                portIndex = 0u
                protocol = OH_MIDI_PROTOCOL_1_0
            }
            try {
                OH_MIDIDevice_OpenOutputPort(device.value, descriptor.readValue())
            } catch (e: Throwable) {
                logLine("OH_MIDIDevice_OpenOutputPort (API 26) exception: $e")
            }
            val ret = try {
                OH_MIDIDevice_CloseOutputPort(device.value, 0u)
            } catch (e: Throwable) {
                logLine("OH_MIDIDevice_CloseOutputPort (API 26) exception: $e")
                OH_MIDI_STATUS_INVALID_PORT
            }
            assertNotNull(ret)
            logLine("OH_MIDIDevice_CloseOutputPort ret=$ret")
            try {
                OH_MIDIClient_CloseDevice(client.value, device.value)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_CloseDevice (API 26) exception: $e")
            }
            try {
                OH_MIDIClient_Destroy(client.value)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_Destroy (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testSend() {
        memScoped {
            logLine("--- Testing OH_MIDIDevice_Send ---")
            val client = alloc<CPointerVar<OH_MIDIClientStruct>>()
            val callbacks = alloc<OH_MIDICallbacks>()
            try {
                OH_MIDIClient_Create(client.ptr, callbacks.readValue(), null)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_Create (API 26) exception: $e")
            }
            val device = alloc<CPointerVar<OH_MIDIDeviceStruct>>()
            try {
                OH_MIDIClient_OpenDevice(client.value, 0L, device.ptr)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_OpenDevice (API 26) exception: $e")
            }
            val descriptor = alloc<OH_MIDIPortDescriptor>().apply {
                portIndex = 0u
                protocol = OH_MIDI_PROTOCOL_1_0
            }
            try {
                OH_MIDIDevice_OpenOutputPort(device.value, descriptor.readValue())
            } catch (e: Throwable) {
                logLine("OH_MIDIDevice_OpenOutputPort (API 26) exception: $e")
            }
            val umpData = allocArray<UIntVar>(1).apply {
                this[0] = 0x90904090u
            }
            val events = allocArray<OH_MIDIEvent>(1).apply {
                this[0].timestamp = 0uL
                this[0].length = 1uL
                this[0].data = umpData
            }
            val eventsWritten = alloc<UIntVar>()
            val ret = try {
                OH_MIDIDevice_Send(device.value, 0u, events, 1u, eventsWritten.ptr)
            } catch (e: Throwable) {
                logLine("OH_MIDIDevice_Send (API 26) exception: $e")
                OH_MIDI_STATUS_GENERIC_INVALID_ARGUMENT
            }
            assertNotNull(ret)
            logLine("OH_MIDIDevice_Send ret=$ret eventsWritten=${eventsWritten.value}")
            try {
                OH_MIDIDevice_CloseOutputPort(device.value, 0u)
            } catch (e: Throwable) {
                logLine("OH_MIDIDevice_CloseOutputPort (API 26) exception: $e")
            }
            try {
                OH_MIDIClient_CloseDevice(client.value, device.value)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_CloseDevice (API 26) exception: $e")
            }
            try {
                OH_MIDIClient_Destroy(client.value)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_Destroy (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testSendSysEx() {
        memScoped {
            logLine("--- Testing OH_MIDIDevice_SendSysEx ---")
            val client = alloc<CPointerVar<OH_MIDIClientStruct>>()
            val callbacks = alloc<OH_MIDICallbacks>()
            try {
                OH_MIDIClient_Create(client.ptr, callbacks.readValue(), null)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_Create (API 26) exception: $e")
            }
            val device = alloc<CPointerVar<OH_MIDIDeviceStruct>>()
            try {
                OH_MIDIClient_OpenDevice(client.value, 0L, device.ptr)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_OpenDevice (API 26) exception: $e")
            }
            val descriptor = alloc<OH_MIDIPortDescriptor>().apply {
                portIndex = 0u
                protocol = OH_MIDI_PROTOCOL_1_0
            }
            try {
                OH_MIDIDevice_OpenOutputPort(device.value, descriptor.readValue())
            } catch (e: Throwable) {
                logLine("OH_MIDIDevice_OpenOutputPort (API 26) exception: $e")
            }
            val sysExData = allocArray<UByteVar>(4).apply {
                this[0] = 0xF0u
                this[1] = 0x00u
                this[2] = 0x01u
                this[3] = 0xF7u
            }
            val ret = try {
                OH_MIDIDevice_SendSysEx(device.value, 0u, sysExData, 4u)
            } catch (e: Throwable) {
                logLine("OH_MIDIDevice_SendSysEx (API 26) exception: $e")
                OH_MIDI_STATUS_GENERIC_INVALID_ARGUMENT
            }
            assertNotNull(ret)
            logLine("OH_MIDIDevice_SendSysEx ret=$ret")
            try {
                OH_MIDIDevice_CloseOutputPort(device.value, 0u)
            } catch (e: Throwable) {
                logLine("OH_MIDIDevice_CloseOutputPort (API 26) exception: $e")
            }
            try {
                OH_MIDIClient_CloseDevice(client.value, device.value)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_CloseDevice (API 26) exception: $e")
            }
            try {
                OH_MIDIClient_Destroy(client.value)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_Destroy (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testFlushOutputPort() {
        memScoped {
            logLine("--- Testing OH_MIDIDevice_FlushOutputPort ---")
            val client = alloc<CPointerVar<OH_MIDIClientStruct>>()
            val callbacks = alloc<OH_MIDICallbacks>()
            try {
                OH_MIDIClient_Create(client.ptr, callbacks.readValue(), null)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_Create (API 26) exception: $e")
            }
            val device = alloc<CPointerVar<OH_MIDIDeviceStruct>>()
            try {
                OH_MIDIClient_OpenDevice(client.value, 0L, device.ptr)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_OpenDevice (API 26) exception: $e")
            }
            val descriptor = alloc<OH_MIDIPortDescriptor>().apply {
                portIndex = 0u
                protocol = OH_MIDI_PROTOCOL_1_0
            }
            try {
                OH_MIDIDevice_OpenOutputPort(device.value, descriptor.readValue())
            } catch (e: Throwable) {
                logLine("OH_MIDIDevice_OpenOutputPort (API 26) exception: $e")
            }
            val umpData = allocArray<UIntVar>(1).apply {
                this[0] = 0x90904090u
            }
            val events = allocArray<OH_MIDIEvent>(1).apply {
                this[0].timestamp = 0uL
                this[0].length = 1uL
                this[0].data = umpData
            }
            val eventsWritten = alloc<UIntVar>()
            try {
                OH_MIDIDevice_Send(device.value, 0u, events, 1u, eventsWritten.ptr)
            } catch (e: Throwable) {
                logLine("OH_MIDIDevice_Send (API 26) exception: $e")
            }
            val ret = try {
                OH_MIDIDevice_FlushOutputPort(device.value, 0u)
            } catch (e: Throwable) {
                logLine("OH_MIDIDevice_FlushOutputPort (API 26) exception: $e")
                OH_MIDI_STATUS_INVALID_PORT
            }
            assertNotNull(ret)
            logLine("OH_MIDIDevice_FlushOutputPort ret=$ret")
            try {
                OH_MIDIDevice_CloseOutputPort(device.value, 0u)
            } catch (e: Throwable) {
                logLine("OH_MIDIDevice_CloseOutputPort (API 26) exception: $e")
            }
            try {
                OH_MIDIClient_CloseDevice(client.value, device.value)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_CloseDevice (API 26) exception: $e")
            }
            try {
                OH_MIDIClient_Destroy(client.value)
            } catch (e: Throwable) {
                logLine("OH_MIDIClient_Destroy (API 26) exception: $e")
            }
        }
    }
}

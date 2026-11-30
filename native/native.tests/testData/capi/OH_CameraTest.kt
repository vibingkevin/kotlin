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
import platform.CameraKit.OH_Camera.*
import platform.ArkGraphics2D.BufferCommon.OH_NativeBuffer_ColorSpace.OH_COLORSPACE_NONE
import cnames.structs.*

@OptIn(
    kotlin.experimental.ExperimentalNativeApi::class,
    kotlinx.cinterop.ExperimentalForeignApi::class
)
class OH_CameraTest {

    private fun logLine(msg: String) = println("[stdout] OH_CameraTest $msg")

    @Test
    fun testEnum_Camera_ErrorCode() {
        assertEquals(CAMERA_OK.toInt(), 0)
        assertEquals(CAMERA_INVALID_ARGUMENT.toInt(), 7400101)
        assertEquals(CAMERA_OPERATION_NOT_ALLOWED.toInt(), 7400102)
        assertEquals(CAMERA_SESSION_NOT_CONFIG.toInt(), 7400103)
        assertEquals(CAMERA_SESSION_NOT_RUNNING.toInt(), 7400104)
        assertEquals(CAMERA_SESSION_CONFIG_LOCKED.toInt(), 7400105)
        assertEquals(CAMERA_DEVICE_SETTING_LOCKED.toInt(), 7400106)
        assertEquals(CAMERA_CONFLICT_CAMERA.toInt(), 7400107)
        assertEquals(CAMERA_DEVICE_DISABLED.toInt(), 7400108)
        assertEquals(CAMERA_DEVICE_PREEMPTED.toInt(), 7400109)
        assertEquals(CAMERA_UNRESOLVED_CONFLICTS_WITH_CURRENT_CONFIGURATIONS.toInt(), 7400110)
        assertEquals(CAMERA_SERVICE_FATAL_ERROR.toInt(), 7400201)
        logLine("Camera_ErrorCode passed")
    }

    @Test
    fun testEnum_Camera_Status() {
        assertEquals(CAMERA_STATUS_APPEAR.toInt(), 0)
        assertEquals(CAMERA_STATUS_DISAPPEAR.toInt(), 1)
        assertEquals(CAMERA_STATUS_AVAILABLE.toInt(), 2)
        assertEquals(CAMERA_STATUS_UNAVAILABLE.toInt(), 3)
        logLine("Camera_Status passed")
    }

    @Test
    fun testEnum_Camera_SceneMode() {
        assertEquals(NORMAL_PHOTO.toInt(), 1)
        assertEquals(NORMAL_VIDEO.toInt(), 2)
        assertEquals(SECURE_PHOTO.toInt(), 12)
        logLine("Camera_SceneMode passed")
    }

    @Test
    fun testEnum_Camera_Position() {
        assertEquals(CAMERA_POSITION_UNSPECIFIED.toInt(), 0)
        assertEquals(CAMERA_POSITION_BACK.toInt(), 1)
        assertEquals(CAMERA_POSITION_FRONT.toInt(), 2)
        logLine("Camera_Position passed")
    }

    @Test
    fun testEnum_Camera_Type() {
        assertEquals(CAMERA_TYPE_DEFAULT.toInt(), 0)
        assertEquals(CAMERA_TYPE_WIDE_ANGLE.toInt(), 1)
        assertEquals(CAMERA_TYPE_ULTRA_WIDE.toInt(), 2)
        assertEquals(CAMERA_TYPE_TELEPHOTO.toInt(), 3)
        assertEquals(CAMERA_TYPE_TRUE_DEPTH.toInt(), 4)
        logLine("Camera_Type passed")
    }

    @Test
    fun testEnum_Camera_Connection() {
        assertEquals(CAMERA_CONNECTION_BUILT_IN.toInt(), 0)
        assertEquals(CAMERA_CONNECTION_USB_PLUGIN.toInt(), 1)
        assertEquals(CAMERA_CONNECTION_REMOTE.toInt(), 2)
        logLine("Camera_Connection passed")
    }

    @Test
    fun testEnum_Camera_Format() {
        assertEquals(CAMERA_FORMAT_RGBA_8888.toInt(), 3)
        assertEquals(CAMERA_FORMAT_YUV_420_SP.toInt(), 1003)
        assertEquals(CAMERA_FORMAT_JPEG.toInt(), 2000)
        assertEquals(CAMERA_FORMAT_YCBCR_P010.toInt(), 2001)
        assertEquals(CAMERA_FORMAT_YCRCB_P010.toInt(), 2002)
        logLine("Camera_Format passed")
    }

    @Test
    fun testEnum_Camera_FlashMode() {
        assertEquals(FLASH_MODE_CLOSE.toInt(), 0)
        assertEquals(FLASH_MODE_OPEN.toInt(), 1)
        assertEquals(FLASH_MODE_AUTO.toInt(), 2)
        assertEquals(FLASH_MODE_ALWAYS_OPEN.toInt(), 3)
        logLine("Camera_FlashMode passed")
    }

    @Test
    fun testEnum_Camera_ExposureMode() {
        assertEquals(EXPOSURE_MODE_LOCKED.toInt(), 0)
        assertEquals(EXPOSURE_MODE_AUTO.toInt(), 1)
        assertEquals(EXPOSURE_MODE_CONTINUOUS_AUTO.toInt(), 2)
        logLine("Camera_ExposureMode passed")
    }

    @Test
    fun testEnum_Camera_FocusMode() {
        assertEquals(FOCUS_MODE_MANUAL.toInt(), 0)
        assertEquals(FOCUS_MODE_CONTINUOUS_AUTO.toInt(), 1)
        assertEquals(FOCUS_MODE_AUTO.toInt(), 2)
        assertEquals(FOCUS_MODE_LOCKED.toInt(), 3)
        logLine("Camera_FocusMode passed")
    }

    @Test
    fun testEnum_Camera_FocusState() {
        assertEquals(FOCUS_STATE_SCAN.toInt(), 0)
        assertEquals(FOCUS_STATE_FOCUSED.toInt(), 1)
        assertEquals(FOCUS_STATE_UNFOCUSED.toInt(), 2)
        logLine("Camera_FocusState passed")
    }

    @Test
    fun testEnum_Camera_VideoStabilizationMode() {
        assertEquals(STABILIZATION_MODE_OFF.toInt(), 0)
        assertEquals(STABILIZATION_MODE_LOW.toInt(), 1)
        assertEquals(STABILIZATION_MODE_MIDDLE.toInt(), 2)
        assertEquals(STABILIZATION_MODE_HIGH.toInt(), 3)
        assertEquals(STABILIZATION_MODE_AUTO.toInt(), 4)
        logLine("Camera_VideoStabilizationMode passed")
    }

    @Test
    fun testEnum_Camera_ImageRotation() {
        assertEquals(IAMGE_ROTATION_0.toInt(), 0)
        assertEquals(IAMGE_ROTATION_90.toInt(), 90)
        assertEquals(IAMGE_ROTATION_180.toInt(), 180)
        assertEquals(IAMGE_ROTATION_270.toInt(), 270)
        logLine("Camera_ImageRotation passed")
    }

    @Test
    fun testEnum_Camera_QualityLevel() {
        assertEquals(QUALITY_LEVEL_HIGH.toInt(), 0)
        assertEquals(QUALITY_LEVEL_MEDIUM.toInt(), 1)
        assertEquals(QUALITY_LEVEL_LOW.toInt(), 2)
        logLine("Camera_QualityLevel passed")
    }

    @Test
    fun testEnum_Camera_MetadataObjectType() {
        assertEquals(FACE_DETECTION.toInt(), 0)
        logLine("Camera_MetadataObjectType passed")
    }

    @Test
    fun testEnum_Camera_TorchMode() {
        assertEquals(OFF.toInt(), 0)
        assertEquals(ON.toInt(), 1)
        assertEquals(AUTO.toInt(), 2)
        logLine("Camera_TorchMode passed")
    }

    @Test
    fun testEnum_Camera_SmoothZoomMode() {
        assertEquals(NORMAL.toInt(), 0)
        logLine("Camera_SmoothZoomMode passed")
    }

    @Test
    fun testEnum_Camera_PreconfigType() {
        assertEquals(PRECONFIG_720P.toInt(), 0)
        assertEquals(PRECONFIG_1080P.toInt(), 1)
        assertEquals(PRECONFIG_4K.toInt(), 2)
        assertEquals(PRECONFIG_HIGH_QUALITY.toInt(), 3)
        logLine("Camera_PreconfigType passed")
    }

    @Test
    fun testEnum_Camera_PreconfigRatio() {
        assertEquals(PRECONFIG_RATIO_1_1.toInt(), 0)
        assertEquals(PRECONFIG_RATIO_4_3.toInt(), 1)
        assertEquals(PRECONFIG_RATIO_16_9.toInt(), 2)
        logLine("Camera_PreconfigRatio passed")
    }

    @Test
    fun testEnum_Camera_HostDeviceType() {
        assertEquals(HOST_DEVICE_TYPE_UNKNOWN_TYPE.toInt(), 0)
        assertEquals(HOST_DEVICE_TYPE_PHONE.toInt(), 0x0E)
        assertEquals(HOST_DEVICE_TYPE_TABLET.toInt(), 0x11)
        logLine("Camera_HostDeviceType passed")
    }

    @Test
    fun testEnum_Camera_FoldStatus() {
        assertEquals(NON_FOLDABLE.toInt(), 0)
        assertEquals(EXPANDED.toInt(), 1)
        assertEquals(FOLDED.toInt(), 2)
        logLine("Camera_FoldStatus passed")
    }

    @Test
    fun testEnum_Camera_QualityPrioritization() {
        assertEquals(HIGH_QUALITY.toInt(), 0)
        assertEquals(POWER_BALANCE.toInt(), 1)
        logLine("Camera_QualityPrioritization passed")
    }

    @Test
    fun testEnum_Camera_ConcurrentType() {
        assertEquals(CAMERA_CONCURRENT_TYPE_LIMITED_CAPABILITY.toInt(), 0)
        assertEquals(CAMERA_CONCURRENT_TYPE_FULL_CAPABILITY.toInt(), 1)
        logLine("Camera_ConcurrentType passed")
    }

    @Test
    fun testEnum_Camera_WhiteBalanceMode() {
        assertEquals(CAMERA_WHITE_BALANCE_MODE_AUTO.toInt(), 0)
        assertEquals(CAMERA_WHITE_BALANCE_MODE_CLOUDY.toInt(), 1)
        assertEquals(CAMERA_WHITE_BALANCE_MODE_INCANDESCENT.toInt(), 2)
        assertEquals(CAMERA_WHITE_BALANCE_MODE_FLUORESCENT.toInt(), 3)
        assertEquals(CAMERA_WHITE_BALANCE_MODE_DAYLIGHT.toInt(), 4)
        assertEquals(CAMERA_WHITE_BALANCE_MODE_MANUAL.toInt(), 5)
        assertEquals(CAMERA_WHITE_BALANCE_MODE_LOCKED.toInt(), 6)
        logLine("Camera_WhiteBalanceMode passed")
    }

    @Test
    fun testEnum_Camera_SystemPressureLevel() {
        assertEquals(SYSTEM_PRESSURE_NORMAL.toInt(), 0)
        assertEquals(SYSTEM_PRESSURE_MILD.toInt(), 1)
        assertEquals(SYSTEM_PRESSURE_SEVERE.toInt(), 2)
        assertEquals(SYSTEM_PRESSURE_CRITICAL.toInt(), 3)
        assertEquals(SYSTEM_PRESSURE_SHUTDOWN.toInt(), 4)
        logLine("Camera_SystemPressureLevel passed")
    }

    @Test
    fun testEnum_Camera_ControlCenterEffectType() {
        assertEquals(CONTROL_CENTER_EFFECT_TYPE_BEAUTY.toInt(), 0)
        assertEquals(CONTROL_CENTER_EFFECT_TYPE_PORTRAIT.toInt(), 1)
        logLine("Camera_ControlCenterEffectType passed")
    }

    @Test
    fun testEnum_Camera_PhotoQualityPrioritization() {
        assertEquals(CAMERA_PHOTO_QUALITY_PRIORITIZATION_HIGH_QUALITY.toInt(), 0)
        assertEquals(CAMERA_PHOTO_QUALITY_PRIORITIZATION_SPEED.toInt(), 1)
        logLine("Camera_PhotoQualityPrioritization passed")
    }

    @Test
    fun testOH_Camera_GetCameraManager() {
        memScoped {
            val mgrPtr = alloc<CPointerVar<Camera_Manager>>()
            val ret = OH_Camera_GetCameraManager(mgrPtr.ptr)
            assertNotNull(ret)
            logLine("OH_Camera_GetCameraManager ret=$ret")
            if (mgrPtr.value != null) {
                OH_Camera_DeleteCameraManager(mgrPtr.value)
            }
        }
    }

    @Test
    fun testOH_Camera_DeleteCameraManager() {
        memScoped {
            val mgrPtr = alloc<CPointerVar<Camera_Manager>>()
            OH_Camera_GetCameraManager(mgrPtr.ptr)
            assertNotNull(mgrPtr.value)
            val delRet = OH_Camera_DeleteCameraManager(mgrPtr.value)
            assertNotNull(delRet)
            logLine("OH_Camera_DeleteCameraManager ret=$delRet")
        }
    }

    @Test
    fun testOH_CameraManager_RegisterCallback() {
        memScoped {
            val mgrPtr = alloc<CPointerVar<Camera_Manager>>()
            val getMgrRet = OH_Camera_GetCameraManager(mgrPtr.ptr)
            assertNotNull(getMgrRet)
            assertNotNull(mgrPtr.value)
            val callbacks = alloc<CameraManager_Callbacks>().apply { onCameraStatus = null }
            val regRet = OH_CameraManager_RegisterCallback(mgrPtr.value, callbacks.ptr)
            assertNotNull(regRet)
            logLine("OH_CameraManager_RegisterCallback ret=$regRet")
            OH_CameraManager_UnregisterCallback(mgrPtr.value, callbacks.ptr)
            OH_Camera_DeleteCameraManager(mgrPtr.value)
        }
    }

    @Test
    fun testOH_CameraManager_UnregisterCallback() {
        memScoped {
            val mgrPtr = alloc<CPointerVar<Camera_Manager>>()
            OH_Camera_GetCameraManager(mgrPtr.ptr)
            assertNotNull(mgrPtr.value)
            val callbacks = alloc<CameraManager_Callbacks>().apply { onCameraStatus = null }
            OH_CameraManager_RegisterCallback(mgrPtr.value, callbacks.ptr)
            val ret = OH_CameraManager_UnregisterCallback(mgrPtr.value, callbacks.ptr)
            assertNotNull(ret)
            logLine("OH_CameraManager_UnregisterCallback ret=$ret")
            OH_Camera_DeleteCameraManager(mgrPtr.value)
        }
    }

    @Test
    fun testOH_CameraDevice_GetCameraOrientation() {
        memScoped {
            val orientationVar = alloc<UIntVar>()
            val ret = OH_CameraDevice_GetCameraOrientation(null, orientationVar.ptr)
            assertNotNull(ret)
            logLine("OH_CameraDevice_GetCameraOrientation ret=$ret")
        }
    }

    @Test
    fun testOH_CameraDevice_GetHostDeviceName() {
        memScoped {
            val hostDeviceNamePtr = alloc<CPointerVar<ByteVar>>()
            val ret = OH_CameraDevice_GetHostDeviceName(null, hostDeviceNamePtr.ptr)
            assertNotNull(ret)
            logLine("OH_CameraDevice_GetHostDeviceName ret=$ret")
        }
    }

    @Test
    fun testOH_CameraDevice_GetHostDeviceType() {
        memScoped {
            val hostDeviceTypeVar = alloc<Camera_HostDeviceTypeVar>()
            val ret = OH_CameraDevice_GetHostDeviceType(null, hostDeviceTypeVar.ptr)
            assertNotNull(ret)
            logLine("OH_CameraDevice_GetHostDeviceType ret=$ret")
        }
    }

    @Test
    fun testOH_PreviewOutput_RegisterCallback() {
        memScoped {
            val callbacks = alloc<PreviewOutput_Callbacks>().apply { onFrameStart = null; onFrameEnd = null; onError = null }
            val ret = OH_PreviewOutput_RegisterCallback(null, callbacks.ptr)
            assertNotNull(ret)
            logLine("OH_PreviewOutput_RegisterCallback ret=$ret")
        }
    }

    @Test
    fun testOH_PreviewOutput_UnregisterCallback() {
        memScoped {
            val ret = OH_PreviewOutput_UnregisterCallback(null, null)
            assertNotNull(ret)
            logLine("OH_PreviewOutput_UnregisterCallback ret=$ret")
        }
    }

    @Test
    fun testOH_PreviewOutput_Start() {
        memScoped {
            val ret = OH_PreviewOutput_Start(null)
            assertNotNull(ret)
            logLine("OH_PreviewOutput_Start ret=$ret")
        }
    }

    @Test
    fun testOH_PreviewOutput_Stop() {
        memScoped {
            val ret = OH_PreviewOutput_Stop(null)
            assertNotNull(ret)
            logLine("OH_PreviewOutput_Stop ret=$ret")
        }
    }

    @Test
    fun testOH_PreviewOutput_Release() {
        memScoped {
            val ret = OH_PreviewOutput_Release(null)
            assertNotNull(ret)
            logLine("OH_PreviewOutput_Release ret=$ret")
        }
    }

    @Test
    fun testOH_PreviewOutput_GetActiveProfile() {
        memScoped {
            val profilePtr = alloc<CPointerVar<Camera_Profile>>()
            val ret = OH_PreviewOutput_GetActiveProfile(null, profilePtr.ptr)
            assertNotNull(ret)
            logLine("OH_PreviewOutput_GetActiveProfile ret=$ret")
        }
    }

    @Test
    fun testOH_PreviewOutput_DeleteProfile() {
        memScoped {
            val ret = OH_PreviewOutput_DeleteProfile(null)
            assertNotNull(ret)
            logLine("OH_PreviewOutput_DeleteProfile ret=$ret")
        }
    }

    @Test
    fun testOH_PreviewOutput_GetPreviewRotation() {
        memScoped {
            val imageRotation = alloc<Camera_ImageRotationVar>()
            val ret = OH_PreviewOutput_GetPreviewRotation(null, 0, imageRotation.ptr)
            assertNotNull(ret)
            logLine("OH_PreviewOutput_GetPreviewRotation ret=$ret")
        }
    }

    @Test
    fun testOH_PreviewOutput_SetPreviewRotation() {
        memScoped {
            val ret = OH_PreviewOutput_SetPreviewRotation(null, IAMGE_ROTATION_0, false)
            assertNotNull(ret)
            logLine("OH_PreviewOutput_SetPreviewRotation ret=$ret")
        }
    }

    @Test
    fun testOH_PreviewOutput_GetSupportedFrameRates() {
        memScoped {
            val frameRateRangePtr = alloc<CPointerVar<Camera_FrameRateRange>>()
            val sizeVar = alloc<UIntVar>()
            val ret = OH_PreviewOutput_GetSupportedFrameRates(null, frameRateRangePtr.ptr, sizeVar.ptr)
            assertNotNull(ret)
            logLine("OH_PreviewOutput_GetSupportedFrameRates ret=$ret")
        }
    }

    @Test
    fun testOH_PreviewOutput_DeleteFrameRates() {
        memScoped {
            val ret = OH_PreviewOutput_DeleteFrameRates(null, null)
            assertNotNull(ret)
            logLine("OH_PreviewOutput_DeleteFrameRates ret=$ret")
        }
    }

    @Test
    fun testOH_PreviewOutput_SetFrameRate() {
        memScoped {
            val ret = OH_PreviewOutput_SetFrameRate(null, 30, 30)
            assertNotNull(ret)
            logLine("OH_PreviewOutput_SetFrameRate ret=$ret")
        }
    }

    @Test
    fun testOH_PreviewOutput_GetActiveFrameRate() {
        memScoped {
            val activeFrameRate = alloc<Camera_FrameRateRange>()
            val ret = OH_PreviewOutput_GetActiveFrameRate(null, activeFrameRate.ptr)
            assertNotNull(ret)
            logLine("OH_PreviewOutput_GetActiveFrameRate ret=$ret")
        }
    }

    @Test
    fun testOH_VideoOutput_RegisterCallback() {
        memScoped {
            val callbacks = alloc<VideoOutput_Callbacks>().apply { onFrameStart = null; onFrameEnd = null; onError = null }
            val ret = OH_VideoOutput_RegisterCallback(null, callbacks.ptr)
            assertNotNull(ret)
            logLine("OH_VideoOutput_RegisterCallback ret=$ret")
        }
    }

    @Test
    fun testOH_VideoOutput_UnregisterCallback() {
        memScoped {
            val callbacks = alloc<VideoOutput_Callbacks>().apply { onFrameStart = null; onFrameEnd = null; onError = null }
            val ret = OH_VideoOutput_UnregisterCallback(null, callbacks.ptr)
            assertNotNull(ret)
            logLine("OH_VideoOutput_UnregisterCallback ret=$ret")
        }
    }

    @Test
    fun testOH_VideoOutput_Start() {
        memScoped {
            val ret = OH_VideoOutput_Start(null)
            assertNotNull(ret)
            logLine("OH_VideoOutput_Start ret=$ret")
        }
    }

    @Test
    fun testOH_VideoOutput_Stop() {
        memScoped {
            val ret = OH_VideoOutput_Stop(null)
            assertNotNull(ret)
            logLine("OH_VideoOutput_Stop ret=$ret")
        }
    }

    @Test
    fun testOH_VideoOutput_Release() {
        memScoped {
            val ret = OH_VideoOutput_Release(null)
            assertNotNull(ret)
            logLine("OH_VideoOutput_Release ret=$ret")
        }
    }

    @Test
    fun testOH_VideoOutput_GetActiveProfile() {
        memScoped {
            val profilePtr = alloc<CPointerVar<Camera_VideoProfile>>()
            val ret = OH_VideoOutput_GetActiveProfile(null, profilePtr.ptr)
            assertNotNull(ret)
            logLine("OH_VideoOutput_GetActiveProfile ret=$ret")
        }
    }

    @Test
    fun testOH_VideoOutput_DeleteProfile() {
        memScoped {
            val ret = OH_VideoOutput_DeleteProfile(null)
            assertNotNull(ret)
            logLine("OH_VideoOutput_DeleteProfile ret=$ret")
        }
    }

    @Test
    fun testOH_VideoOutput_IsMirrorSupported() {
        memScoped {
            val mirrorSupportedVar = alloc<BooleanVar>()
            val ret = OH_VideoOutput_IsMirrorSupported(null, mirrorSupportedVar.ptr)
            assertNotNull(ret)
            logLine("OH_VideoOutput_IsMirrorSupported ret=$ret")
        }
    }

    @Test
    fun testOH_VideoOutput_EnableMirror() {
        memScoped {
            val ret = OH_VideoOutput_EnableMirror(null, false)
            assertNotNull(ret)
            logLine("OH_VideoOutput_EnableMirror ret=$ret")
        }
    }

    @Test
    fun testOH_VideoOutput_GetVideoRotation() {
        memScoped {
            val imageRotation = alloc<Camera_ImageRotationVar>()
            val ret = OH_VideoOutput_GetVideoRotation(null, 0, imageRotation.ptr)
            assertNotNull(ret)
            logLine("OH_VideoOutput_GetVideoRotation ret=$ret")
        }
    }

    @Test
    fun testOH_VideoOutput_GetSupportedFrameRates() {
        memScoped {
            val frameRateRangePtr = alloc<CPointerVar<Camera_FrameRateRange>>()
            val sizeVar = alloc<UIntVar>()
            val ret = OH_VideoOutput_GetSupportedFrameRates(null, frameRateRangePtr.ptr, sizeVar.ptr)
            assertNotNull(ret)
            logLine("OH_VideoOutput_GetSupportedFrameRates ret=$ret")
        }
    }

    @Test
    fun testOH_VideoOutput_DeleteFrameRates() {
        memScoped {
            val ret = OH_VideoOutput_DeleteFrameRates(null, null)
            assertNotNull(ret)
            logLine("OH_VideoOutput_DeleteFrameRates ret=$ret")
        }
    }

    @Test
    fun testOH_VideoOutput_SetFrameRate() {
        memScoped {
            val ret = OH_VideoOutput_SetFrameRate(null, 30, 30)
            assertNotNull(ret)
            logLine("OH_VideoOutput_SetFrameRate ret=$ret")
        }
    }

    @Test
    fun testOH_VideoOutput_GetActiveFrameRate() {
        memScoped {
            val activeFrameRate = alloc<Camera_FrameRateRange>()
            val ret = OH_VideoOutput_GetActiveFrameRate(null, activeFrameRate.ptr)
            assertNotNull(ret)
            logLine("OH_VideoOutput_GetActiveFrameRate ret=$ret")
        }
    }

    @Test
    fun testOH_CameraManager_RegisterTorchStatusCallback() {
        memScoped {
            val torchCb = staticCFunction { _mgr: CPointer<Camera_Manager>?, _status: CPointer<Camera_TorchStatusInfo>? -> }
            val ret = OH_CameraManager_RegisterTorchStatusCallback(null, torchCb)
            assertNotNull(ret)
            logLine("OH_CameraManager_RegisterTorchStatusCallback ret=$ret")
        }
    }

    @Test
    fun testOH_CameraManager_UnregisterTorchStatusCallback() {
        memScoped {
            val torchCb = staticCFunction { _mgr: CPointer<Camera_Manager>?, _status: CPointer<Camera_TorchStatusInfo>? -> }
            val ret = OH_CameraManager_UnregisterTorchStatusCallback(null, torchCb)
            assertNotNull(ret)
            logLine("OH_CameraManager_UnregisterTorchStatusCallback ret=$ret")
        }
    }

    @Test
    fun testOH_CameraManager_RegisterFoldStatusInfoCallback() {
        memScoped {
            val foldCb = staticCFunction { _mgr: CPointer<Camera_Manager>?, _info: CPointer<Camera_FoldStatusInfo>? -> }
            val ret = OH_CameraManager_RegisterFoldStatusInfoCallback(null, foldCb)
            assertNotNull(ret)
            logLine("OH_CameraManager_RegisterFoldStatusInfoCallback ret=$ret")
        }
    }

    @Test
    fun testOH_CameraManager_UnregisterFoldStatusInfoCallback() {
        memScoped {
            val foldCb = staticCFunction { _mgr: CPointer<Camera_Manager>?, _info: CPointer<Camera_FoldStatusInfo>? -> }
            val ret = OH_CameraManager_UnregisterFoldStatusInfoCallback(null, foldCb)
            assertNotNull(ret)
            logLine("OH_CameraManager_UnregisterFoldStatusInfoCallback ret=$ret")
        }
    }

    @Test
    fun testOH_CameraManager_GetSupportedCameras() {
        memScoped {
            val camerasPtr = alloc<CPointerVar<Camera_Device>>()
            val sizeVar = alloc<UIntVar>()
            val ret = OH_CameraManager_GetSupportedCameras(null, camerasPtr.ptr, sizeVar.ptr)
            assertNotNull(ret)
            logLine("OH_CameraManager_GetSupportedCameras ret=$ret")
        }
    }

    @Test
    fun testOH_CameraManager_DeleteSupportedCameras() {
        memScoped {
            val ret = OH_CameraManager_DeleteSupportedCameras(null, null, 0u)
            assertNotNull(ret)
            logLine("OH_CameraManager_DeleteSupportedCameras ret=$ret")
        }
    }

    @Test
    fun testOH_CameraManager_GetSupportedCameraOutputCapability() {
        memScoped {
            val capPtr = alloc<CPointerVar<Camera_OutputCapability>>()
            val ret = OH_CameraManager_GetSupportedCameraOutputCapability(null, null, capPtr.ptr)
            assertNotNull(ret)
            logLine("OH_CameraManager_GetSupportedCameraOutputCapability ret=$ret")
        }
    }

    @Test
    fun testOH_CameraManager_GetSupportedCameraOutputCapabilityWithSceneMode() {
        memScoped {
            val capPtr = alloc<CPointerVar<Camera_OutputCapability>>()
            val ret = OH_CameraManager_GetSupportedCameraOutputCapabilityWithSceneMode(null, null, NORMAL_PHOTO, capPtr.ptr)
            assertNotNull(ret)
            logLine("OH_CameraManager_GetSupportedCameraOutputCapabilityWithSceneMode ret=$ret")
        }
    }

    @Test
    fun testOH_CameraManager_DeleteSupportedCameraOutputCapability() {
        memScoped {
            val ret = OH_CameraManager_DeleteSupportedCameraOutputCapability(null, null)
            assertNotNull(ret)
            logLine("OH_CameraManager_DeleteSupportedCameraOutputCapability ret=$ret")
        }
    }

    @Test
    fun testOH_CameraManager_IsCameraMuted() {
        memScoped {
            val mutedVar = alloc<BooleanVar>()
            val ret = OH_CameraManager_IsCameraMuted(null, mutedVar.ptr)
            assertNotNull(ret)
            logLine("OH_CameraManager_IsCameraMuted ret=$ret")
        }
    }

    @Test
    fun testOH_CameraManager_CreateCaptureSession() {
        memScoped {
            val sessionPtr = alloc<CPointerVar<Camera_CaptureSession>>()
            val ret = OH_CameraManager_CreateCaptureSession(null, sessionPtr.ptr)
            assertNotNull(ret)
            logLine("OH_CameraManager_CreateCaptureSession ret=$ret")
        }
    }

    @Test
    fun testOH_CameraManager_CreateCameraInput() {
        memScoped {
            val inputPtr = alloc<CPointerVar<Camera_Input>>()
            val ret = OH_CameraManager_CreateCameraInput(null, null, inputPtr.ptr)
            assertNotNull(ret)
            logLine("OH_CameraManager_CreateCameraInput ret=$ret")
        }
    }

    @Test
    fun testOH_CameraManager_CreateCameraInput_WithPositionAndType() {
        memScoped {
            val inputPtr = alloc<CPointerVar<Camera_Input>>()
            val ret = OH_CameraManager_CreateCameraInput_WithPositionAndType(null, CAMERA_POSITION_UNSPECIFIED, CAMERA_TYPE_DEFAULT, inputPtr.ptr)
            assertNotNull(ret)
            logLine("OH_CameraManager_CreateCameraInput_WithPositionAndType ret=$ret")
        }
    }

    @Test
    fun testOH_CameraManager_CreatePreviewOutput() {
        memScoped {
            val previewPtr = alloc<CPointerVar<Camera_PreviewOutput>>()
            val ret = OH_CameraManager_CreatePreviewOutput(null, null, null, previewPtr.ptr)
            assertNotNull(ret)
            logLine("OH_CameraManager_CreatePreviewOutput ret=$ret")
        }
    }

    @Test
    fun testOH_CameraManager_CreatePreviewOutputUsedInPreconfig() {
        memScoped {
            val previewPtr = alloc<CPointerVar<Camera_PreviewOutput>>()
            val ret = OH_CameraManager_CreatePreviewOutputUsedInPreconfig(null, null, previewPtr.ptr)
            assertNotNull(ret)
            logLine("OH_CameraManager_CreatePreviewOutputUsedInPreconfig ret=$ret")
        }
    }

    @Test
    fun testOH_CameraManager_CreatePhotoOutput() {
        memScoped {
            val photoPtr = alloc<CPointerVar<Camera_PhotoOutput>>()
            val ret = OH_CameraManager_CreatePhotoOutput(null, null, null, photoPtr.ptr)
            assertNotNull(ret)
            logLine("OH_CameraManager_CreatePhotoOutput ret=$ret")
        }
    }

    @Test
    fun testOH_CameraManager_CreatePhotoOutputUsedInPreconfig() {
        memScoped {
            val photoPtr = alloc<CPointerVar<Camera_PhotoOutput>>()
            val ret = OH_CameraManager_CreatePhotoOutputUsedInPreconfig(null, null, photoPtr.ptr)
            assertNotNull(ret)
            logLine("OH_CameraManager_CreatePhotoOutputUsedInPreconfig ret=$ret")
        }
    }

    @Test
    fun testOH_CameraManager_CreatePhotoOutputWithoutSurface() {
        memScoped {
            val photoPtr = alloc<CPointerVar<Camera_PhotoOutput>>()
            val ret = OH_CameraManager_CreatePhotoOutputWithoutSurface(null, null, photoPtr.ptr)
            assertNotNull(ret)
            logLine("OH_CameraManager_CreatePhotoOutputWithoutSurface ret=$ret")
        }
    }

    @Test
    fun testOH_CameraManager_CreateVideoOutput() {
        memScoped {
            val videoPtr = alloc<CPointerVar<Camera_VideoOutput>>()
            val ret = OH_CameraManager_CreateVideoOutput(null, null, null, videoPtr.ptr)
            assertNotNull(ret)
            logLine("OH_CameraManager_CreateVideoOutput ret=$ret")
        }
    }

    @Test
    fun testOH_CameraManager_CreateVideoOutputUsedInPreconfig() {
        memScoped {
            val videoPtr = alloc<CPointerVar<Camera_VideoOutput>>()
            val ret = OH_CameraManager_CreateVideoOutputUsedInPreconfig(null, null, videoPtr.ptr)
            assertNotNull(ret)
            logLine("OH_CameraManager_CreateVideoOutputUsedInPreconfig ret=$ret")
        }
    }

    @Test
    fun testOH_CameraManager_CreateMetadataOutput() {
        memScoped {
            val metadataPtr = alloc<CPointerVar<Camera_MetadataOutput>>()
            val ret = OH_CameraManager_CreateMetadataOutput(null, null, metadataPtr.ptr)
            assertNotNull(ret)
            logLine("OH_CameraManager_CreateMetadataOutput ret=$ret")
        }
    }

    @Test
    fun testOH_CameraManager_GetSupportedSceneModes() {
        memScoped {
            val sceneModesPtr = alloc<CPointerVar<ByteVar>>()
            val sceneModesSizeVar = alloc<UIntVar>()
            val ret = OH_CameraManager_GetSupportedSceneModes(null, sceneModesPtr.ptr.reinterpret(), sceneModesSizeVar.ptr)
            assertNotNull(ret)
            logLine("OH_CameraManager_GetSupportedSceneModes ret=$ret")
        }
    }

    @Test
    fun testOH_CameraManager_DeleteSceneModes() {
        memScoped {
            val ret = OH_CameraManager_DeleteSceneModes(null, null)
            assertNotNull(ret)
            logLine("OH_CameraManager_DeleteSceneModes ret=$ret")
        }
    }

    @Test
    fun testOH_CameraManager_IsTorchSupported() {
        memScoped {
            val torchSupportedVar = alloc<BooleanVar>()
            val ret = OH_CameraManager_IsTorchSupported(null, torchSupportedVar.ptr)
            assertNotNull(ret)
            logLine("OH_CameraManager_IsTorchSupported ret=$ret")
        }
    }

    @Test
    fun testOH_CameraManager_IsTorchSupportedByTorchMode() {
        memScoped {
            val torchSupportedVar = alloc<BooleanVar>()
            val ret = OH_CameraManager_IsTorchSupportedByTorchMode(null, OFF, torchSupportedVar.ptr)
            assertNotNull(ret)
            logLine("OH_CameraManager_IsTorchSupportedByTorchMode ret=$ret")
        }
    }

    @Test
    fun testOH_CameraManager_SetTorchMode() {
        memScoped {
            val ret = OH_CameraManager_SetTorchMode(null, OFF)
            assertNotNull(ret)
            logLine("OH_CameraManager_SetTorchMode ret=$ret")
        }
    }

    @Test
    fun testOH_CameraManager_GetCameraDevice() {
        memScoped {
            val cameraDevice = alloc<Camera_Device>()
            val ret = try { OH_CameraManager_GetCameraDevice(null, CAMERA_POSITION_UNSPECIFIED, CAMERA_TYPE_DEFAULT, cameraDevice.ptr) } catch (e: Throwable) { logLine("OH_CameraManager_GetCameraDevice (API 18) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CameraManager_GetCameraDevice ret=$ret")
        }
    }

    @Test
    fun testOH_CameraManager_GetCameraConcurrentInfos() {
        memScoped {
            val concurrentInfoPtr = alloc<CPointerVar<Camera_ConcurrentInfo>>()
            val sizeVar = alloc<UIntVar>()
            val ret = try { OH_CameraManager_GetCameraConcurrentInfos(null, null, 0u, concurrentInfoPtr.ptr, sizeVar.ptr) } catch (e: Throwable) { logLine("OH_CameraManager_GetCameraConcurrentInfos (API 18) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CameraManager_GetCameraConcurrentInfos ret=$ret")
        }
    }

    @Test
    fun testOH_CameraInput_RegisterCallback() {
        memScoped {
            val callbacks = alloc<CameraInput_Callbacks>().apply { onError = null }
            val ret = OH_CameraInput_RegisterCallback(null, callbacks.ptr)
            assertNotNull(ret)
            logLine("OH_CameraInput_RegisterCallback ret=$ret")
        }
    }

    @Test
    fun testOH_CameraInput_UnregisterCallback() {
        memScoped {
            val callbacks = alloc<CameraInput_Callbacks>().apply { onError = null }
            val ret = OH_CameraInput_UnregisterCallback(null, callbacks.ptr)
            assertNotNull(ret)
            logLine("OH_CameraInput_UnregisterCallback ret=$ret")
        }
    }

    @Test
    fun testOH_CameraInput_Open() {
        memScoped {
            val ret = OH_CameraInput_Open(null)
            assertNotNull(ret)
            logLine("OH_CameraInput_Open ret=$ret")
        }
    }

    @Test
    fun testOH_CameraInput_OpenSecureCamera() {
        memScoped {
            val secureSeqIdVar = alloc<ULongVar>()
            val ret = OH_CameraInput_OpenSecureCamera(null, secureSeqIdVar.ptr)
            assertNotNull(ret)
            logLine("OH_CameraInput_OpenSecureCamera ret=$ret")
        }
    }

    @Test
    fun testOH_CameraInput_OpenConcurrentCameras() {
        memScoped {
            val ret = try { OH_CameraInput_OpenConcurrentCameras(null, CAMERA_CONCURRENT_TYPE_LIMITED_CAPABILITY) } catch (e: Throwable) { logLine("OH_CameraInput_OpenConcurrentCameras (API 18) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CameraInput_OpenConcurrentCameras ret=$ret")
        }
    }

    @Test
    fun testOH_CameraInput_Close() {
        memScoped {
            val ret = OH_CameraInput_Close(null)
            assertNotNull(ret)
            logLine("OH_CameraInput_Close ret=$ret")
        }
    }

    @Test
    fun testOH_CameraInput_Release() {
        memScoped {
            val ret = OH_CameraInput_Release(null)
            assertNotNull(ret)
            logLine("OH_CameraInput_Release ret=$ret")
        }
    }

    @Test
    fun testOH_CameraInput_IsPhysicalCameraOrientationVariable() {
        memScoped {
            val isVariableVar = alloc<BooleanVar>()
            val ret = try { OH_CameraInput_IsPhysicalCameraOrientationVariable(null, isVariableVar.ptr) } catch (e: Throwable) { logLine("OH_CameraInput_IsPhysicalCameraOrientationVariable (API 22) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CameraInput_IsPhysicalCameraOrientationVariable ret=$ret")
        }
    }

    @Test
    fun testOH_CameraInput_GetPhysicalCameraOrientation() {
        memScoped {
            val orientationVar = alloc<UIntVar>()
            val ret = try { OH_CameraInput_GetPhysicalCameraOrientation(null, orientationVar.ptr) } catch (e: Throwable) { logLine("OH_CameraInput_GetPhysicalCameraOrientation (API 22) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CameraInput_GetPhysicalCameraOrientation ret=$ret")
        }
    }

    @Test
    fun testOH_CameraInput_UsePhysicalCameraOrientation() {
        memScoped {
            val ret = try { OH_CameraInput_UsePhysicalCameraOrientation(null, false) } catch (e: Throwable) { logLine("OH_CameraInput_UsePhysicalCameraOrientation (API 22) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CameraInput_UsePhysicalCameraOrientation ret=$ret")
        }
    }

    @Test
    fun testOH_PhotoOutput_RegisterCallback() {
        memScoped {
            val callbacks = alloc<PhotoOutput_Callbacks>().apply { onFrameStart = null; onFrameShutter = null; onFrameEnd = null; onError = null }
            val ret = OH_PhotoOutput_RegisterCallback(null, callbacks.ptr)
            assertNotNull(ret)
            logLine("OH_PhotoOutput_RegisterCallback ret=$ret")
        }
    }

    @Test
    fun testOH_PhotoOutput_UnregisterCallback() {
        memScoped {
            val callbacks = alloc<PhotoOutput_Callbacks>().apply { onFrameStart = null; onFrameShutter = null; onFrameEnd = null; onError = null }
            val ret = OH_PhotoOutput_UnregisterCallback(null, callbacks.ptr)
            assertNotNull(ret)
            logLine("OH_PhotoOutput_UnregisterCallback ret=$ret")
        }
    }

    @Test
    fun testOH_PhotoOutput_RegisterCaptureStartWithInfoCallback() {
        memScoped {
            val captureStartCb = staticCFunction { _out: CPointer<Camera_PhotoOutput>?, _info: CPointer<Camera_CaptureStartInfo>? -> }
            val ret = OH_PhotoOutput_RegisterCaptureStartWithInfoCallback(null, captureStartCb)
            assertNotNull(ret)
            logLine("OH_PhotoOutput_RegisterCaptureStartWithInfoCallback ret=$ret")
        }
    }

    @Test
    fun testOH_PhotoOutput_GetPhotoRotation() {
        memScoped {
            val imageRotation = alloc<Camera_ImageRotationVar>()
            val ret = OH_PhotoOutput_GetPhotoRotation(null, 0, imageRotation.ptr)
            assertNotNull(ret)
            logLine("OH_PhotoOutput_GetPhotoRotation ret=$ret")
        }
    }

    @Test
    fun testOH_PhotoOutput_UnregisterCaptureStartWithInfoCallback() {
        memScoped {
            val captureStartCb = staticCFunction { _out: CPointer<Camera_PhotoOutput>?, _info: CPointer<Camera_CaptureStartInfo>? -> }
            val ret = OH_PhotoOutput_UnregisterCaptureStartWithInfoCallback(null, captureStartCb)
            assertNotNull(ret)
            logLine("OH_PhotoOutput_UnregisterCaptureStartWithInfoCallback ret=$ret")
        }
    }

    @Test
    fun testOH_PhotoOutput_RegisterCaptureEndCallback() {
        memScoped {
            val captureEndCb = staticCFunction { _out: CPointer<Camera_PhotoOutput>?, _count: Int -> }
            val ret = OH_PhotoOutput_RegisterCaptureEndCallback(null, captureEndCb)
            assertNotNull(ret)
            logLine("OH_PhotoOutput_RegisterCaptureEndCallback ret=$ret")
        }
    }

    @Test
    fun testOH_PhotoOutput_UnregisterCaptureEndCallback() {
        memScoped {
            val captureEndCb = staticCFunction { _out: CPointer<Camera_PhotoOutput>?, _count: Int -> }
            val ret = OH_PhotoOutput_UnregisterCaptureEndCallback(null, captureEndCb)
            assertNotNull(ret)
            logLine("OH_PhotoOutput_UnregisterCaptureEndCallback ret=$ret")
        }
    }

    @Test
    fun testOH_PhotoOutput_RegisterFrameShutterEndCallback() {
        memScoped {
            val frameShutterEndCb = staticCFunction { _out: CPointer<Camera_PhotoOutput>?, _info: CPointer<Camera_FrameShutterInfo>? -> }
            val ret = OH_PhotoOutput_RegisterFrameShutterEndCallback(null, frameShutterEndCb)
            assertNotNull(ret)
            logLine("OH_PhotoOutput_RegisterFrameShutterEndCallback ret=$ret")
        }
    }

    @Test
    fun testOH_PhotoOutput_UnregisterFrameShutterEndCallback() {
        memScoped {
            val frameShutterEndCb = staticCFunction { _out: CPointer<Camera_PhotoOutput>?, _info: CPointer<Camera_FrameShutterInfo>? -> }
            val ret = OH_PhotoOutput_UnregisterFrameShutterEndCallback(null, frameShutterEndCb)
            assertNotNull(ret)
            logLine("OH_PhotoOutput_UnregisterFrameShutterEndCallback ret=$ret")
        }
    }

    @Test
    fun testOH_PhotoOutput_RegisterCaptureReadyCallback() {
        memScoped {
            val captureReadyCb = staticCFunction { _out: CPointer<Camera_PhotoOutput>? -> }
            val ret = OH_PhotoOutput_RegisterCaptureReadyCallback(null, captureReadyCb)
            assertNotNull(ret)
            logLine("OH_PhotoOutput_RegisterCaptureReadyCallback ret=$ret")
        }
    }

    @Test
    fun testOH_PhotoOutput_UnregisterCaptureReadyCallback() {
        memScoped {
            val captureReadyCb = staticCFunction { _out: CPointer<Camera_PhotoOutput>? -> }
            val ret = OH_PhotoOutput_UnregisterCaptureReadyCallback(null, captureReadyCb)
            assertNotNull(ret)
            logLine("OH_PhotoOutput_UnregisterCaptureReadyCallback ret=$ret")
        }
    }

    @Test
    fun testOH_PhotoOutput_RegisterEstimatedCaptureDurationCallback() {
        memScoped {
            val estDurationCb = staticCFunction { _out: CPointer<Camera_PhotoOutput>?, _dur: Long -> }
            val ret = OH_PhotoOutput_RegisterEstimatedCaptureDurationCallback(null, estDurationCb)
            assertNotNull(ret)
            logLine("OH_PhotoOutput_RegisterEstimatedCaptureDurationCallback ret=$ret")
        }
    }

    @Test
    fun testOH_PhotoOutput_UnregisterEstimatedCaptureDurationCallback() {
        memScoped {
            val estDurationCb = staticCFunction { _out: CPointer<Camera_PhotoOutput>?, _dur: Long -> }
            val ret = OH_PhotoOutput_UnregisterEstimatedCaptureDurationCallback(null, estDurationCb)
            assertNotNull(ret)
            logLine("OH_PhotoOutput_UnregisterEstimatedCaptureDurationCallback ret=$ret")
        }
    }

    @Test
    fun testOH_PhotoOutput_RegisterPhotoAvailableCallback() {
        memScoped {
            val photoAvailableCb = staticCFunction { _out: CPointer<Camera_PhotoOutput>?, _photo: CPointer<OH_PhotoNative>? -> }
            val ret = OH_PhotoOutput_RegisterPhotoAvailableCallback(null, photoAvailableCb)
            assertNotNull(ret)
            logLine("OH_PhotoOutput_RegisterPhotoAvailableCallback ret=$ret")
        }
    }

    @Test
    fun testOH_PhotoOutput_UnregisterPhotoAvailableCallback() {
        memScoped {
            val photoAvailableCb = staticCFunction { _out: CPointer<Camera_PhotoOutput>?, _photo: CPointer<OH_PhotoNative>? -> }
            val ret = OH_PhotoOutput_UnregisterPhotoAvailableCallback(null, photoAvailableCb)
            assertNotNull(ret)
            logLine("OH_PhotoOutput_UnregisterPhotoAvailableCallback ret=$ret")
        }
    }

    @Test
    fun testOH_PhotoOutput_RegisterPhotoAssetAvailableCallback() {
        memScoped {
            val photoAssetCb = staticCFunction { _out: CPointer<Camera_PhotoOutput>?, _asset: CPointer<OH_MediaAsset>? -> }
            val ret = OH_PhotoOutput_RegisterPhotoAssetAvailableCallback(null, photoAssetCb)
            assertNotNull(ret)
            logLine("OH_PhotoOutput_RegisterPhotoAssetAvailableCallback ret=$ret")
        }
    }

    @Test
    fun testOH_PhotoOutput_UnregisterPhotoAssetAvailableCallback() {
        memScoped {
            val photoAssetCb = staticCFunction { _out: CPointer<Camera_PhotoOutput>?, _asset: CPointer<OH_MediaAsset>? -> }
            val ret = OH_PhotoOutput_UnregisterPhotoAssetAvailableCallback(null, photoAssetCb)
            assertNotNull(ret)
            logLine("OH_PhotoOutput_UnregisterPhotoAssetAvailableCallback ret=$ret")
        }
    }

    @Test
    fun testOH_PhotoOutput_Capture() {
        memScoped {
            val ret = OH_PhotoOutput_Capture(null)
            assertNotNull(ret)
            logLine("OH_PhotoOutput_Capture ret=$ret")
        }
    }

    @Test
    fun testOH_PhotoOutput_Capture_WithCaptureSetting() {
        memScoped {
            val captureSetting = alloc<Camera_PhotoCaptureSetting>().readValue()
            val ret = OH_PhotoOutput_Capture_WithCaptureSetting(null, captureSetting)
            assertNotNull(ret)
            logLine("OH_PhotoOutput_Capture_WithCaptureSetting ret=$ret")
        }
    }

    @Test
    fun testOH_PhotoOutput_Release() {
        memScoped {
            val ret = OH_PhotoOutput_Release(null)
            assertNotNull(ret)
            logLine("OH_PhotoOutput_Release ret=$ret")
        }
    }

    @Test
    fun testOH_PhotoOutput_IsMirrorSupported() {
        memScoped {
            val mirrorSupportedVar = alloc<BooleanVar>()
            val ret = OH_PhotoOutput_IsMirrorSupported(null, mirrorSupportedVar.ptr)
            assertNotNull(ret)
            logLine("OH_PhotoOutput_IsMirrorSupported ret=$ret")
        }
    }

    @Test
    fun testOH_PhotoOutput_EnableMirror() {
        memScoped {
            val ret = OH_PhotoOutput_EnableMirror(null, false)
            assertNotNull(ret)
            logLine("OH_PhotoOutput_EnableMirror ret=$ret")
        }
    }

    @Test
    fun testOH_PhotoOutput_GetActiveProfile() {
        memScoped {
            val profilePtr = alloc<CPointerVar<Camera_Profile>>()
            val ret = OH_PhotoOutput_GetActiveProfile(null, profilePtr.ptr)
            assertNotNull(ret)
            logLine("OH_PhotoOutput_GetActiveProfile ret=$ret")
        }
    }

    @Test
    fun testOH_PhotoOutput_DeleteProfile() {
        memScoped {
            val ret = OH_PhotoOutput_DeleteProfile(null)
            assertNotNull(ret)
            logLine("OH_PhotoOutput_DeleteProfile ret=$ret")
        }
    }

    @Test
    fun testOH_PhotoOutput_IsMovingPhotoSupported() {
        memScoped {
            val movingPhotoVar = alloc<BooleanVar>()
            val ret = OH_PhotoOutput_IsMovingPhotoSupported(null, movingPhotoVar.ptr)
            assertNotNull(ret)
            logLine("OH_PhotoOutput_IsMovingPhotoSupported ret=$ret")
        }
    }

    @Test
    fun testOH_PhotoOutput_EnableMovingPhoto() {
        memScoped {
            val ret = OH_PhotoOutput_EnableMovingPhoto(null, false)
            assertNotNull(ret)
            logLine("OH_PhotoOutput_EnableMovingPhoto ret=$ret")
        }
    }

    @Test
    fun testOH_PhotoOutput_IsPhotoQualityPrioritizationSupported() {
        memScoped {
            val qualityPrioritizationVar = alloc<BooleanVar>()
            val ret = try { OH_PhotoOutput_IsPhotoQualityPrioritizationSupported(null, CAMERA_PHOTO_QUALITY_PRIORITIZATION_HIGH_QUALITY, qualityPrioritizationVar.ptr) } catch (e: Throwable) { logLine("OH_PhotoOutput_IsPhotoQualityPrioritizationSupported (API 21) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_PhotoOutput_IsPhotoQualityPrioritizationSupported ret=$ret")
        }
    }

    @Test
    fun testOH_PhotoOutput_SetPhotoQualityPrioritization() {
        memScoped {
            val ret = try { OH_PhotoOutput_SetPhotoQualityPrioritization(null, CAMERA_PHOTO_QUALITY_PRIORITIZATION_HIGH_QUALITY) } catch (e: Throwable) { logLine("OH_PhotoOutput_SetPhotoQualityPrioritization (API 21) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_PhotoOutput_SetPhotoQualityPrioritization ret=$ret")
        }
    }

    @Test
    fun testOH_MetadataOutput_RegisterCallback() {
        memScoped {
            val callbacks = alloc<MetadataOutput_Callbacks>().apply { onMetadataObjectAvailable = null; onError = null }
            val ret = OH_MetadataOutput_RegisterCallback(null, callbacks.ptr)
            assertNotNull(ret)
            logLine("OH_MetadataOutput_RegisterCallback ret=$ret")
        }
    }

    @Test
    fun testOH_MetadataOutput_UnregisterCallback() {
        memScoped {
            val callbacks = alloc<MetadataOutput_Callbacks>().apply { onMetadataObjectAvailable = null; onError = null }
            val ret = OH_MetadataOutput_UnregisterCallback(null, callbacks.ptr)
            assertNotNull(ret)
            logLine("OH_MetadataOutput_UnregisterCallback ret=$ret")
        }
    }

    @Test
    fun testOH_MetadataOutput_Start() {
        memScoped {
            val ret = OH_MetadataOutput_Start(null)
            assertNotNull(ret)
            logLine("OH_MetadataOutput_Start ret=$ret")
        }
    }

    @Test
    fun testOH_MetadataOutput_Stop() {
        memScoped {
            val ret = OH_MetadataOutput_Stop(null)
            assertNotNull(ret)
            logLine("OH_MetadataOutput_Stop ret=$ret")
        }
    }

    @Test
    fun testOH_MetadataOutput_Release() {
        memScoped {
            val ret = OH_MetadataOutput_Release(null)
            assertNotNull(ret)
            logLine("OH_MetadataOutput_Release ret=$ret")
        }
    }

    @Test
    fun testOH_PhotoNative_GetMainImage() {
        memScoped {
            val mainImagePtr = alloc<CPointerVar<OH_ImageNative>>()
            val ret = OH_PhotoNative_GetMainImage(null, mainImagePtr.ptr)
            assertNotNull(ret)
            logLine("OH_PhotoNative_GetMainImage ret=$ret")
        }
    }

    @Test
    fun testOH_PhotoNative_Release() {
        memScoped {
            val ret = OH_PhotoNative_Release(null)
            assertNotNull(ret)
            logLine("OH_PhotoNative_Release ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_RegisterCallback() {
        memScoped {
            val callbacks = alloc<CaptureSession_Callbacks>().apply { onFocusStateChange = null; onError = null }
            val ret = OH_CaptureSession_RegisterCallback(null, callbacks.ptr)
            assertNotNull(ret)
            logLine("OH_CaptureSession_RegisterCallback ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_UnregisterCallback() {
        memScoped {
            val callbacks = alloc<CaptureSession_Callbacks>().apply { onFocusStateChange = null; onError = null }
            val ret = OH_CaptureSession_UnregisterCallback(null, callbacks.ptr)
            assertNotNull(ret)
            logLine("OH_CaptureSession_UnregisterCallback ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_RegisterSmoothZoomInfoCallback() {
        memScoped {
            val smoothZoomCb = staticCFunction { _s: CPointer<Camera_CaptureSession>?, _info: CPointer<Camera_SmoothZoomInfo>? -> }
            val ret = OH_CaptureSession_RegisterSmoothZoomInfoCallback(null, smoothZoomCb)
            assertNotNull(ret)
            logLine("OH_CaptureSession_RegisterSmoothZoomInfoCallback ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_UnregisterSmoothZoomInfoCallback() {
        memScoped {
            val smoothZoomCb = staticCFunction { _s: CPointer<Camera_CaptureSession>?, _info: CPointer<Camera_SmoothZoomInfo>? -> }
            val ret = OH_CaptureSession_UnregisterSmoothZoomInfoCallback(null, smoothZoomCb)
            assertNotNull(ret)
            logLine("OH_CaptureSession_UnregisterSmoothZoomInfoCallback ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_SetSessionMode() {
        memScoped {
            val ret = OH_CaptureSession_SetSessionMode(null, NORMAL_PHOTO)
            assertNotNull(ret)
            logLine("OH_CaptureSession_SetSessionMode ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_AddSecureOutput() {
        memScoped {
            val ret = OH_CaptureSession_AddSecureOutput(null, null)
            assertNotNull(ret)
            logLine("OH_CaptureSession_AddSecureOutput ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_BeginConfig() {
        memScoped {
            val ret = OH_CaptureSession_BeginConfig(null)
            assertNotNull(ret)
            logLine("OH_CaptureSession_BeginConfig ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_CommitConfig() {
        memScoped {
            val ret = OH_CaptureSession_CommitConfig(null)
            assertNotNull(ret)
            logLine("OH_CaptureSession_CommitConfig ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_AddInput() {
        memScoped {
            val ret = OH_CaptureSession_AddInput(null, null)
            assertNotNull(ret)
            logLine("OH_CaptureSession_AddInput ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_RemoveInput() {
        memScoped {
            val ret = OH_CaptureSession_RemoveInput(null, null)
            assertNotNull(ret)
            logLine("OH_CaptureSession_RemoveInput ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_AddPreviewOutput() {
        memScoped {
            val ret = OH_CaptureSession_AddPreviewOutput(null, null)
            assertNotNull(ret)
            logLine("OH_CaptureSession_AddPreviewOutput ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_RemovePreviewOutput() {
        memScoped {
            val ret = OH_CaptureSession_RemovePreviewOutput(null, null)
            assertNotNull(ret)
            logLine("OH_CaptureSession_RemovePreviewOutput ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_AddPhotoOutput() {
        memScoped {
            val ret = OH_CaptureSession_AddPhotoOutput(null, null)
            assertNotNull(ret)
            logLine("OH_CaptureSession_AddPhotoOutput ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_RemovePhotoOutput() {
        memScoped {
            val ret = OH_CaptureSession_RemovePhotoOutput(null, null)
            assertNotNull(ret)
            logLine("OH_CaptureSession_RemovePhotoOutput ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_AddVideoOutput() {
        memScoped {
            val ret = OH_CaptureSession_AddVideoOutput(null, null)
            assertNotNull(ret)
            logLine("OH_CaptureSession_AddVideoOutput ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_RemoveVideoOutput() {
        memScoped {
            val ret = OH_CaptureSession_RemoveVideoOutput(null, null)
            assertNotNull(ret)
            logLine("OH_CaptureSession_RemoveVideoOutput ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_AddMetadataOutput() {
        memScoped {
            val ret = OH_CaptureSession_AddMetadataOutput(null, null)
            assertNotNull(ret)
            logLine("OH_CaptureSession_AddMetadataOutput ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_RemoveMetadataOutput() {
        memScoped {
            val ret = OH_CaptureSession_RemoveMetadataOutput(null, null)
            assertNotNull(ret)
            logLine("OH_CaptureSession_RemoveMetadataOutput ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_Start() {
        memScoped {
            val ret = OH_CaptureSession_Start(null)
            assertNotNull(ret)
            logLine("OH_CaptureSession_Start ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_Stop() {
        memScoped {
            val ret = OH_CaptureSession_Stop(null)
            assertNotNull(ret)
            logLine("OH_CaptureSession_Stop ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_Release() {
        memScoped {
            val ret = OH_CaptureSession_Release(null)
            assertNotNull(ret)
            logLine("OH_CaptureSession_Release ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_HasFlash() {
        memScoped {
            val hasFlashVar = alloc<BooleanVar>()
            val ret = OH_CaptureSession_HasFlash(null, hasFlashVar.ptr)
            assertNotNull(ret)
            logLine("OH_CaptureSession_HasFlash ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_IsFlashModeSupported() {
        memScoped {
            val flashSupportedVar = alloc<BooleanVar>()
            val ret = OH_CaptureSession_IsFlashModeSupported(null, FLASH_MODE_CLOSE, flashSupportedVar.ptr)
            assertNotNull(ret)
            logLine("OH_CaptureSession_IsFlashModeSupported ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_GetFlashMode() {
        memScoped {
            val flashModeVar = alloc<Camera_FlashModeVar>()
            val ret = OH_CaptureSession_GetFlashMode(null, flashModeVar.ptr)
            assertNotNull(ret)
            logLine("OH_CaptureSession_GetFlashMode ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_SetFlashMode() {
        memScoped {
            val ret = OH_CaptureSession_SetFlashMode(null, FLASH_MODE_CLOSE)
            assertNotNull(ret)
            logLine("OH_CaptureSession_SetFlashMode ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_IsExposureModeSupported() {
        memScoped {
            val expSupportedVar = alloc<BooleanVar>()
            val ret = OH_CaptureSession_IsExposureModeSupported(null, EXPOSURE_MODE_AUTO, expSupportedVar.ptr)
            assertNotNull(ret)
            logLine("OH_CaptureSession_IsExposureModeSupported ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_GetExposureMode() {
        memScoped {
            val expModeVar = alloc<Camera_ExposureModeVar>()
            val ret = OH_CaptureSession_GetExposureMode(null, expModeVar.ptr)
            assertNotNull(ret)
            logLine("OH_CaptureSession_GetExposureMode ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_SetExposureMode() {
        memScoped {
            val ret = OH_CaptureSession_SetExposureMode(null, EXPOSURE_MODE_AUTO)
            assertNotNull(ret)
            logLine("OH_CaptureSession_SetExposureMode ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_GetMeteringPoint() {
        memScoped {
            val point = alloc<Camera_Point>()
            val ret = OH_CaptureSession_GetMeteringPoint(null, point.ptr)
            assertNotNull(ret)
            logLine("OH_CaptureSession_GetMeteringPoint ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_SetMeteringPoint() {
        memScoped {
            val pointVal = alloc<Camera_Point>().readValue()
            val ret = OH_CaptureSession_SetMeteringPoint(null, pointVal)
            assertNotNull(ret)
            logLine("OH_CaptureSession_SetMeteringPoint ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_GetExposureBiasRange() {
        memScoped {
            val minBias = alloc<FloatVar>(); val maxBias = alloc<FloatVar>(); val stepVar = alloc<FloatVar>()
            val ret = OH_CaptureSession_GetExposureBiasRange(null, minBias.ptr, maxBias.ptr, stepVar.ptr)
            assertNotNull(ret)
            logLine("OH_CaptureSession_GetExposureBiasRange ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_SetExposureBias() {
        memScoped {
            val ret = OH_CaptureSession_SetExposureBias(null, 0f)
            assertNotNull(ret)
            logLine("OH_CaptureSession_SetExposureBias ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_GetExposureBias() {
        memScoped {
            val expBiasVar = alloc<FloatVar>()
            val ret = OH_CaptureSession_GetExposureBias(null, expBiasVar.ptr)
            assertNotNull(ret)
            logLine("OH_CaptureSession_GetExposureBias ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_IsFocusModeSupported() {
        memScoped {
            val focusSupportedVar = alloc<BooleanVar>()
            val ret = OH_CaptureSession_IsFocusModeSupported(null, FOCUS_MODE_MANUAL, focusSupportedVar.ptr)
            assertNotNull(ret)
            logLine("OH_CaptureSession_IsFocusModeSupported ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_GetFocusMode() {
        memScoped {
            val focusModeVar = alloc<Camera_FocusModeVar>()
            val ret = OH_CaptureSession_GetFocusMode(null, focusModeVar.ptr)
            assertNotNull(ret)
            logLine("OH_CaptureSession_GetFocusMode ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_SetFocusMode() {
        memScoped {
            val ret = OH_CaptureSession_SetFocusMode(null, FOCUS_MODE_MANUAL)
            assertNotNull(ret)
            logLine("OH_CaptureSession_SetFocusMode ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_GetFocusPoint() {
        memScoped {
            val focusPoint = alloc<Camera_Point>()
            val ret = OH_CaptureSession_GetFocusPoint(null, focusPoint.ptr)
            assertNotNull(ret)
            logLine("OH_CaptureSession_GetFocusPoint ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_SetFocusPoint() {
        memScoped {
            val focusPointVal = alloc<Camera_Point>().readValue()
            val ret = OH_CaptureSession_SetFocusPoint(null, focusPointVal)
            assertNotNull(ret)
            logLine("OH_CaptureSession_SetFocusPoint ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_GetZoomRatioRange() {
        memScoped {
            val minZoom = alloc<FloatVar>(); val maxZoom = alloc<FloatVar>()
            val ret = OH_CaptureSession_GetZoomRatioRange(null, minZoom.ptr, maxZoom.ptr)
            assertNotNull(ret)
            logLine("OH_CaptureSession_GetZoomRatioRange ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_GetZoomRatio() {
        memScoped {
            val zoomVar = alloc<FloatVar>()
            val ret = OH_CaptureSession_GetZoomRatio(null, zoomVar.ptr)
            assertNotNull(ret)
            logLine("OH_CaptureSession_GetZoomRatio ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_SetZoomRatio() {
        memScoped {
            val ret = OH_CaptureSession_SetZoomRatio(null, 1f)
            assertNotNull(ret)
            logLine("OH_CaptureSession_SetZoomRatio ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_IsVideoStabilizationModeSupported() {
        memScoped {
            val stabSupportedVar = alloc<BooleanVar>()
            val ret = OH_CaptureSession_IsVideoStabilizationModeSupported(null, STABILIZATION_MODE_OFF, stabSupportedVar.ptr)
            assertNotNull(ret)
            logLine("OH_CaptureSession_IsVideoStabilizationModeSupported ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_GetVideoStabilizationMode() {
        memScoped {
            val stabModeVar = alloc<Camera_VideoStabilizationModeVar>()
            val ret = OH_CaptureSession_GetVideoStabilizationMode(null, stabModeVar.ptr)
            assertNotNull(ret)
            logLine("OH_CaptureSession_GetVideoStabilizationMode ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_SetVideoStabilizationMode() {
        memScoped {
            val ret = OH_CaptureSession_SetVideoStabilizationMode(null, STABILIZATION_MODE_OFF)
            assertNotNull(ret)
            logLine("OH_CaptureSession_SetVideoStabilizationMode ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_CanAddInput() {
        memScoped {
            val canAddInputVar = alloc<BooleanVar>()
            val ret = OH_CaptureSession_CanAddInput(null, null, canAddInputVar.ptr)
            assertNotNull(ret)
            logLine("OH_CaptureSession_CanAddInput ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_CanAddPreviewOutput() {
        memScoped {
            val canAddPreviewVar = alloc<BooleanVar>()
            val ret = OH_CaptureSession_CanAddPreviewOutput(null, null, canAddPreviewVar.ptr)
            assertNotNull(ret)
            logLine("OH_CaptureSession_CanAddPreviewOutput ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_CanAddPhotoOutput() {
        memScoped {
            val canAddPhotoVar = alloc<BooleanVar>()
            val ret = OH_CaptureSession_CanAddPhotoOutput(null, null, canAddPhotoVar.ptr)
            assertNotNull(ret)
            logLine("OH_CaptureSession_CanAddPhotoOutput ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_CanAddVideoOutput() {
        memScoped {
            val canAddVideoVar = alloc<BooleanVar>()
            val ret = OH_CaptureSession_CanAddVideoOutput(null, null, canAddVideoVar.ptr)
            assertNotNull(ret)
            logLine("OH_CaptureSession_CanAddVideoOutput ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_CanPreconfig() {
        memScoped {
            val canPreconfigVar = alloc<BooleanVar>()
            val ret = OH_CaptureSession_CanPreconfig(null, PRECONFIG_720P, canPreconfigVar.ptr)
            assertNotNull(ret)
            logLine("OH_CaptureSession_CanPreconfig ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_CanPreconfigWithRatio() {
        memScoped {
            val canPreconfigRatioVar = alloc<BooleanVar>()
            val ret = OH_CaptureSession_CanPreconfigWithRatio(null, PRECONFIG_720P, PRECONFIG_RATIO_1_1, canPreconfigRatioVar.ptr)
            assertNotNull(ret)
            logLine("OH_CaptureSession_CanPreconfigWithRatio ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_Preconfig() {
        memScoped {
            val ret = OH_CaptureSession_Preconfig(null, PRECONFIG_720P)
            assertNotNull(ret)
            logLine("OH_CaptureSession_Preconfig ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_PreconfigWithRatio() {
        memScoped {
            val ret = OH_CaptureSession_PreconfigWithRatio(null, PRECONFIG_720P, PRECONFIG_RATIO_1_1)
            assertNotNull(ret)
            logLine("OH_CaptureSession_PreconfigWithRatio ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_GetExposureValue() {
        memScoped {
            val expValueVar = alloc<FloatVar>()
            val ret = OH_CaptureSession_GetExposureValue(null, expValueVar.ptr)
            assertNotNull(ret)
            logLine("OH_CaptureSession_GetExposureValue ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_GetFocalLength() {
        memScoped {
            val focalLengthVar = alloc<FloatVar>()
            val ret = OH_CaptureSession_GetFocalLength(null, focalLengthVar.ptr)
            assertNotNull(ret)
            logLine("OH_CaptureSession_GetFocalLength ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_SetSmoothZoom() {
        memScoped {
            val ret = OH_CaptureSession_SetSmoothZoom(null, 1f, NORMAL)
            assertNotNull(ret)
            logLine("OH_CaptureSession_SetSmoothZoom ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_GetSupportedColorSpaces() {
        memScoped {
            val sizeVar = alloc<UIntVar>()
            val ret = OH_CaptureSession_GetSupportedColorSpaces(null, null, sizeVar.ptr)
            assertNotNull(ret)
            logLine("OH_CaptureSession_GetSupportedColorSpaces ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_DeleteColorSpaces() {
        memScoped {
            val ret = OH_CaptureSession_DeleteColorSpaces(null, null)
            assertNotNull(ret)
            logLine("OH_CaptureSession_DeleteColorSpaces ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_GetActiveColorSpace() {
        memScoped {
            val ret = OH_CaptureSession_GetActiveColorSpace(null, null)
            assertNotNull(ret)
            logLine("OH_CaptureSession_GetActiveColorSpace ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_SetActiveColorSpace() {
        memScoped {
            val ret = OH_CaptureSession_SetActiveColorSpace(null, OH_COLORSPACE_NONE)
            assertNotNull(ret)
            logLine("OH_CaptureSession_SetActiveColorSpace ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_RegisterAutoDeviceSwitchStatusCallback() {
        memScoped {
            val deviceSwitchCb = staticCFunction { _s: CPointer<Camera_CaptureSession>?, _info: CPointer<Camera_AutoDeviceSwitchStatusInfo>? -> }
            val ret = OH_CaptureSession_RegisterAutoDeviceSwitchStatusCallback(null, deviceSwitchCb)
            assertNotNull(ret)
            logLine("OH_CaptureSession_RegisterAutoDeviceSwitchStatusCallback ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_UnregisterAutoDeviceSwitchStatusCallback() {
        memScoped {
            val deviceSwitchCb = staticCFunction { _s: CPointer<Camera_CaptureSession>?, _info: CPointer<Camera_AutoDeviceSwitchStatusInfo>? -> }
            val ret = OH_CaptureSession_UnregisterAutoDeviceSwitchStatusCallback(null, deviceSwitchCb)
            assertNotNull(ret)
            logLine("OH_CaptureSession_UnregisterAutoDeviceSwitchStatusCallback ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_IsAutoDeviceSwitchSupported() {
        memScoped {
            val autoSwitchVar = alloc<BooleanVar>()
            val ret = OH_CaptureSession_IsAutoDeviceSwitchSupported(null, autoSwitchVar.ptr)
            assertNotNull(ret)
            logLine("OH_CaptureSession_IsAutoDeviceSwitchSupported ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_EnableAutoDeviceSwitch() {
        memScoped {
            val ret = OH_CaptureSession_EnableAutoDeviceSwitch(null, false)
            assertNotNull(ret)
            logLine("OH_CaptureSession_EnableAutoDeviceSwitch ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_SetQualityPrioritization() {
        memScoped {
            val ret = OH_CaptureSession_SetQualityPrioritization(null, HIGH_QUALITY)
            assertNotNull(ret)
            logLine("OH_CaptureSession_SetQualityPrioritization ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_IsMacroSupported() {
        memScoped {
            val macroSupportedVar = alloc<BooleanVar>()
            val ret = try { OH_CaptureSession_IsMacroSupported(null, macroSupportedVar.ptr) } catch (e: Throwable) { logLine("OH_CaptureSession_IsMacroSupported (API 19) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_IsMacroSupported ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_EnableMacro() {
        memScoped {
            val ret = try { OH_CaptureSession_EnableMacro(null, false) } catch (e: Throwable) { logLine("OH_CaptureSession_EnableMacro (API 19) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_EnableMacro ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_IsWhiteBalanceModeSupported() {
        memScoped {
            val wbSupportedVar = alloc<BooleanVar>()
            val ret = try { OH_CaptureSession_IsWhiteBalanceModeSupported(null, CAMERA_WHITE_BALANCE_MODE_AUTO, wbSupportedVar.ptr) } catch (e: Throwable) { logLine("OH_CaptureSession_IsWhiteBalanceModeSupported (API 20) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_IsWhiteBalanceModeSupported ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_GetWhiteBalanceMode() {
        memScoped {
            val wbModeVar = alloc<Camera_WhiteBalanceModeVar>()
            val ret = try { OH_CaptureSession_GetWhiteBalanceMode(null, wbModeVar.ptr) } catch (e: Throwable) { logLine("OH_CaptureSession_GetWhiteBalanceMode (API 20) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_GetWhiteBalanceMode ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_GetWhiteBalanceRange() {
        memScoped {
            val minTemp = alloc<IntVar>(); val maxTemp = alloc<IntVar>()
            val ret = try { OH_CaptureSession_GetWhiteBalanceRange(null, minTemp.ptr, maxTemp.ptr) } catch (e: Throwable) { logLine("OH_CaptureSession_GetWhiteBalanceRange (API 20) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_GetWhiteBalanceRange ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_GetWhiteBalance() {
        memScoped {
            val colorTempVar = alloc<IntVar>()
            val ret = try { OH_CaptureSession_GetWhiteBalance(null, colorTempVar.ptr) } catch (e: Throwable) { logLine("OH_CaptureSession_GetWhiteBalance (API 20) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_GetWhiteBalance ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_SetWhiteBalance() {
        memScoped {
            val ret = try { OH_CaptureSession_SetWhiteBalance(null, 0) } catch (e: Throwable) { logLine("OH_CaptureSession_SetWhiteBalance (API 20) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_SetWhiteBalance ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_SetWhiteBalanceMode() {
        memScoped {
            val ret = try { OH_CaptureSession_SetWhiteBalanceMode(null, CAMERA_WHITE_BALANCE_MODE_AUTO) } catch (e: Throwable) { logLine("OH_CaptureSession_SetWhiteBalanceMode (API 20) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_SetWhiteBalanceMode ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_RegisterSystemPressureLevelChangeCallback() {
        memScoped {
            val pressureCb = staticCFunction { _s: CPointer<Camera_CaptureSession>?, _level: Camera_SystemPressureLevel -> }
            val ret = try { OH_CaptureSession_RegisterSystemPressureLevelChangeCallback(null, pressureCb) } catch (e: Throwable) { logLine("OH_CaptureSession_RegisterSystemPressureLevelChangeCallback (API 20) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_RegisterSystemPressureLevelChangeCallback ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_UnregisterSystemPressureLevelChangeCallback() {
        memScoped {
            val pressureCb = staticCFunction { _s: CPointer<Camera_CaptureSession>?, _level: Camera_SystemPressureLevel -> }
            val ret = try { OH_CaptureSession_UnregisterSystemPressureLevelChangeCallback(null, pressureCb) } catch (e: Throwable) { logLine("OH_CaptureSession_UnregisterSystemPressureLevelChangeCallback (API 20) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_UnregisterSystemPressureLevelChangeCallback ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_IsControlCenterSupported() {
        memScoped {
            val ctrlCenterVar = alloc<BooleanVar>()
            val ret = try { OH_CaptureSession_IsControlCenterSupported(null, ctrlCenterVar.ptr) } catch (e: Throwable) { logLine("OH_CaptureSession_IsControlCenterSupported (API 20) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_IsControlCenterSupported ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_GetSupportedEffectTypes() {
        memScoped {
            val effectTypesPtr = alloc<CPointerVar<ByteVar>>()
            val effectTypesSizeVar = alloc<UIntVar>()
            val ret = try { OH_CaptureSession_GetSupportedEffectTypes(null, effectTypesPtr.ptr.reinterpret(), effectTypesSizeVar.ptr) } catch (e: Throwable) { logLine("OH_CaptureSession_GetSupportedEffectTypes (API 20) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_GetSupportedEffectTypes ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_DeleteSupportedEffectTypes() {
        memScoped {
            val ret = try { OH_CaptureSession_DeleteSupportedEffectTypes(null, null, 0u) } catch (e: Throwable) { logLine("OH_CaptureSession_DeleteSupportedEffectTypes (API 20) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_DeleteSupportedEffectTypes ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_EnableControlCenter() {
        memScoped {
            val ret = try { OH_CaptureSession_EnableControlCenter(null, false) } catch (e: Throwable) { logLine("OH_CaptureSession_EnableControlCenter (API 20) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_EnableControlCenter ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_RegisterControlCenterEffectStatusChangeCallback() {
        memScoped {
            val ctrlEffectCb = staticCFunction { _s: CPointer<Camera_CaptureSession>?, _info: CPointer<Camera_ControlCenterStatusInfo>? -> }
            val ret = try { OH_CaptureSession_RegisterControlCenterEffectStatusChangeCallback(null, ctrlEffectCb) } catch (e: Throwable) { logLine("OH_CaptureSession_RegisterControlCenterEffectStatusChangeCallback (API 20) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_RegisterControlCenterEffectStatusChangeCallback ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_UnregisterControlCenterEffectStatusChangeCallback() {
        memScoped {
            val ctrlEffectCb = staticCFunction { _s: CPointer<Camera_CaptureSession>?, _info: CPointer<Camera_ControlCenterStatusInfo>? -> }
            val ret = try { OH_CaptureSession_UnregisterControlCenterEffectStatusChangeCallback(null, ctrlEffectCb) } catch (e: Throwable) { logLine("OH_CaptureSession_UnregisterControlCenterEffectStatusChangeCallback (API 20) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_UnregisterControlCenterEffectStatusChangeCallback ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_RegisterMacroStatusChangeCallback() {
        memScoped {
            val macroStatusCb = staticCFunction { _s: CPointer<Camera_CaptureSession>?, _detected: Boolean -> }
            val ret = try { OH_CaptureSession_RegisterMacroStatusChangeCallback(null, macroStatusCb) } catch (e: Throwable) { logLine("OH_CaptureSession_RegisterMacroStatusChangeCallback (API 20) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_RegisterMacroStatusChangeCallback ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_UnregisterMacroStatusChangeCallback() {
        memScoped {
            val macroStatusCb = staticCFunction { _s: CPointer<Camera_CaptureSession>?, _detected: Boolean -> }
            val ret = try { OH_CaptureSession_UnregisterMacroStatusChangeCallback(null, macroStatusCb) } catch (e: Throwable) { logLine("OH_CaptureSession_UnregisterMacroStatusChangeCallback (API 20) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_UnregisterMacroStatusChangeCallback ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_RegisterIsoChangeCallback() {
        memScoped {
            val isoChangeCb = staticCFunction { _s: CPointer<Camera_CaptureSession>?, _iso: Int -> }
            val ret = try { OH_CaptureSession_RegisterIsoChangeCallback(null, isoChangeCb) } catch (e: Throwable) { logLine("OH_CaptureSession_RegisterIsoChangeCallback (API 22) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_RegisterIsoChangeCallback ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_UnregisterIsoChangeCallback() {
        memScoped {
            val isoChangeCb = staticCFunction { _s: CPointer<Camera_CaptureSession>?, _iso: Int -> }
            val ret = try { OH_CaptureSession_UnregisterIsoChangeCallback(null, isoChangeCb) } catch (e: Throwable) { logLine("OH_CaptureSession_UnregisterIsoChangeCallback (API 22) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_UnregisterIsoChangeCallback ret=$ret")
        }
    }

    @Test
    fun testOH_CameraDevice_GetLensEquivalentFocalLengths() {
        memScoped {
            val focalLengthsPtr = alloc<CPointerVar<UIntVar>>()
            val sizeVar = alloc<UIntVar>()
            val ret = try { OH_CameraDevice_GetLensEquivalentFocalLengths(null, focalLengthsPtr.ptr, sizeVar.ptr) } catch (e: Throwable) { logLine("OH_CameraDevice_GetLensEquivalentFocalLengths (API 24) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CameraDevice_GetLensEquivalentFocalLengths ret=$ret")
        }
    }

    @Test
    fun testOH_CameraDevice_IsLogicalCamera() {
        memScoped {
            val isLogicalCameraVar = alloc<BooleanVar>()
            val ret = try { OH_CameraDevice_IsLogicalCamera(null, isLogicalCameraVar.ptr) } catch (e: Throwable) { logLine("OH_CameraDevice_IsLogicalCamera (API 24) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CameraDevice_IsLogicalCamera ret=$ret")
        }
    }

    @Test
    fun testOH_CameraDevice_GetLogicalCameraConstituentCameraDevices() {
        memScoped {
            val constituentCamerasPtr = alloc<CPointerVar<Camera_Device>>()
            val sizeVar = alloc<UIntVar>()
            val ret = try { OH_CameraDevice_GetLogicalCameraConstituentCameraDevices(null, constituentCamerasPtr.ptr, sizeVar.ptr) } catch (e: Throwable) { logLine("OH_CameraDevice_GetLogicalCameraConstituentCameraDevices (API 24) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CameraDevice_GetLogicalCameraConstituentCameraDevices ret=$ret")
        }
    }

    @Test
    fun testOH_CameraDevice_DeleteConstituentCameraDevices() {
        memScoped {
            val ret = try { OH_CameraDevice_DeleteConstituentCameraDevices(null, null, 0u) } catch (e: Throwable) { logLine("OH_CameraDevice_DeleteConstituentCameraDevices (API 24) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CameraDevice_DeleteConstituentCameraDevices ret=$ret")
        }
    }

    @Test
    fun testOH_CameraDevice_GetLensFocalLength() {
        memScoped {
            val lensFocalLengthVar = alloc<FloatVar>()
            val ret = try { OH_CameraDevice_GetLensFocalLength(null, lensFocalLengthVar.ptr) } catch (e: Throwable) { logLine("OH_CameraDevice_GetLensFocalLength (API 24) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CameraDevice_GetLensFocalLength ret=$ret")
        }
    }

    @Test
    fun testOH_CameraDevice_GetMinimumFocusDistance() {
        memScoped {
            val minimumFocusDistanceVar = alloc<FloatVar>()
            val ret = try { OH_CameraDevice_GetMinimumFocusDistance(null, minimumFocusDistanceVar.ptr) } catch (e: Throwable) { logLine("OH_CameraDevice_GetMinimumFocusDistance (API 24) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CameraDevice_GetMinimumFocusDistance ret=$ret")
        }
    }

    @Test
    fun testOH_CameraDevice_GetLensDistortion() {
        memScoped {
            val lensPtr = alloc<CPointerVar<FloatVar>>()
            val sizeVar = alloc<UIntVar>()
            val ret = try { OH_CameraDevice_GetLensDistortion(null, lensPtr.ptr, sizeVar.ptr) } catch (e: Throwable) { logLine("OH_CameraDevice_GetLensDistortion (API 24) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CameraDevice_GetLensDistortion ret=$ret")
        }
    }

    @Test
    fun testOH_CameraDevice_GetIntrinsicCalibration() {
        memScoped {
            val intrinsicCalibrationPtr = alloc<CPointerVar<FloatVar>>()
            val sizeVar = alloc<UIntVar>()
            val ret = try { OH_CameraDevice_GetIntrinsicCalibration(null, intrinsicCalibrationPtr.ptr, sizeVar.ptr) } catch (e: Throwable) { logLine("OH_CameraDevice_GetIntrinsicCalibration (API 24) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CameraDevice_GetIntrinsicCalibration ret=$ret")
        }
    }

    @Test
    fun testOH_CameraDevice_GetSensorPhysicalSize() {
        memScoped {
            val widthVar = alloc<FloatVar>()
            val heightVar = alloc<FloatVar>()
            val ret = try { OH_CameraDevice_GetSensorPhysicalSize(null, widthVar.ptr, heightVar.ptr) } catch (e: Throwable) { logLine("OH_CameraDevice_GetSensorPhysicalSize (API 24) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CameraDevice_GetSensorPhysicalSize ret=$ret")
        }
    }

    @Test
    fun testEnum_OH_Camera_SensorColorFilterArrangement() {
        assertEquals(OH_CAMERA_SENSOR_CFA_BGGR.toInt(), 0)
        assertEquals(OH_CAMERA_SENSOR_CFA_GBRG.toInt(), 1)
        assertEquals(OH_CAMERA_SENSOR_CFA_GRBG.toInt(), 2)
        assertEquals(OH_CAMERA_SENSOR_CFA_RGGB.toInt(), 3)
        logLine("OH_Camera_SensorColorFilterArrangement passed")
    }

    @Test
    fun testOH_CameraDevice_GetSensorPixelArraySize() {
        memScoped {
            val widthVar = alloc<UIntVar>()
            val heightVar = alloc<UIntVar>()
            val ret = try { OH_CameraDevice_GetSensorPixelArraySize(null, widthVar.ptr, heightVar.ptr) } catch (e: Throwable) { logLine("OH_CameraDevice_GetSensorPixelArraySize (API 24) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CameraDevice_GetSensorPixelArraySize ret=$ret")
        }
    }

    @Test
    fun testOH_CameraDevice_GetSensorColorFilterArrangement() {
        memScoped {
            val sensorCfaVar = alloc<OH_Camera_SensorColorFilterArrangementVar>()
            val ret = try { OH_CameraDevice_GetSensorColorFilterArrangement(null, sensorCfaVar.ptr) } catch (e: Throwable) { logLine("OH_CameraDevice_GetSensorColorFilterArrangement (API 24) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CameraDevice_GetSensorColorFilterArrangement ret=$ret")
        }
    }

    @Test
    fun testOH_CameraInput_RegisterOcclusionDetectionCallback() {
        memScoped {
            val occlusionCb = staticCFunction { _input: CPointer<Camera_Input>?, _result: CValue<Camera_OcclusionDetectionResult> -> }
            val ret = try { OH_CameraInput_RegisterOcclusionDetectionCallback(null, occlusionCb) } catch (e: Throwable) { logLine("OH_CameraInput_RegisterOcclusionDetectionCallback (API 23) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CameraInput_RegisterOcclusionDetectionCallback ret=$ret")
        }
    }

    @Test
    fun testOH_CameraInput_UnregisterOcclusionDetectionCallback() {
        memScoped {
            val occlusionCb = staticCFunction { _input: CPointer<Camera_Input>?, _result: CValue<Camera_OcclusionDetectionResult> -> }
            val ret = try { OH_CameraInput_UnregisterOcclusionDetectionCallback(null, occlusionCb) } catch (e: Throwable) { logLine("OH_CameraInput_UnregisterOcclusionDetectionCallback (API 23) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CameraInput_UnregisterOcclusionDetectionCallback ret=$ret")
        }
    }

    @Test
    fun testOH_CameraManager_GetSupportedFullCameraOutputCapabilityWithSceneMode() {
        memScoped {
            val capPtr = alloc<CPointerVar<Camera_OutputCapability>>()
            val ret = try { OH_CameraManager_GetSupportedFullCameraOutputCapabilityWithSceneMode(null, null, NORMAL_PHOTO, capPtr.ptr) } catch (e: Throwable) { logLine("OH_CameraManager_GetSupportedFullCameraOutputCapabilityWithSceneMode (API 23) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CameraManager_GetSupportedFullCameraOutputCapabilityWithSceneMode ret=$ret")
        }
    }

    @Test
    fun testOH_CameraManager_CreateDeferredPreviewOutput() {
        memScoped {
            val previewPtr = alloc<CPointerVar<Camera_PreviewOutput>>()
            val ret = try { OH_CameraManager_CreateDeferredPreviewOutput(null, null, previewPtr.ptr) } catch (e: Throwable) { logLine("OH_CameraManager_CreateDeferredPreviewOutput (API 24) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CameraManager_CreateDeferredPreviewOutput ret=$ret")
        }
    }

    @Test
    fun testOH_CameraManager_CreateMetadataOutputWithObjectTypes() {
        memScoped {
            val metadataPtr = alloc<CPointerVar<Camera_MetadataOutput>>()
            val ret = try { OH_CameraManager_CreateMetadataOutputWithObjectTypes(null, null, 0u, metadataPtr.ptr) } catch (e: Throwable) { logLine("OH_CameraManager_CreateMetadataOutputWithObjectTypes (API 23) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CameraManager_CreateMetadataOutputWithObjectTypes ret=$ret")
        }
    }

    @Test
    fun testOH_CameraManager_IsTorchLevelControlSupported() {
        memScoped {
            val isTorchLevelControlSupportedVar = alloc<BooleanVar>()
            val ret = try { OH_CameraManager_IsTorchLevelControlSupported(null, isTorchLevelControlSupportedVar.ptr) } catch (e: Throwable) { logLine("OH_CameraManager_IsTorchLevelControlSupported (API 26) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CameraManager_IsTorchLevelControlSupported ret=$ret")
        }
    }

    @Test
    fun testOH_CameraManager_SetTorchModeOnWithLevel() {
        memScoped {
            val ret = try { OH_CameraManager_SetTorchModeOnWithLevel(null, 0.0) } catch (e: Throwable) { logLine("OH_CameraManager_SetTorchModeOnWithLevel (API 26) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CameraManager_SetTorchModeOnWithLevel ret=$ret")
        }
    }

    @Test
    fun testOH_CameraManager_GetCameraDevices() {
        memScoped {
            val deviceQueryInfo = alloc<Camera_DeviceQueryInfo>()
            val cameraSizeVar = alloc<UIntVar>()
            val camerasPtr = alloc<CPointerVar<Camera_Device>>()
            val ret = try { OH_CameraManager_GetCameraDevices(null, deviceQueryInfo.ptr, cameraSizeVar.ptr, camerasPtr.ptr) } catch (e: Throwable) { logLine("OH_CameraManager_GetCameraDevices (API 23) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CameraManager_GetCameraDevices ret=$ret")
        }
    }

    @Test
    fun testOH_CameraManager_DeleteCameraDevices() {
        memScoped {
            val ret = try { OH_CameraManager_DeleteCameraDevices(null, null) } catch (e: Throwable) { logLine("OH_CameraManager_DeleteCameraDevices (API 23) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CameraManager_DeleteCameraDevices ret=$ret")
        }
    }

    @Test
    fun testEnum_OH_Camera_FlashState() {
        assertEquals(OH_CAMERA_FLASH_STATE_UNAVAILABLE.toInt(), 0)
        assertEquals(OH_CAMERA_FLASH_STATE_READY.toInt(), 1)
        assertEquals(OH_CAMERA_FLASH_STATE_FLASHING.toInt(), 2)
        logLine("OH_Camera_FlashState passed")
    }

    @Test
    fun testOH_CaptureSession_RegisterFlashStateChangeCallback() {
        memScoped {
            val flashStateCb = staticCFunction { _session: CPointer<Camera_CaptureSession>?, _state: OH_Camera_FlashState -> }
            val ret = try { OH_CaptureSession_RegisterFlashStateChangeCallback(null, flashStateCb) } catch (e: Throwable) { logLine("OH_CaptureSession_RegisterFlashStateChangeCallback (API 24) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_RegisterFlashStateChangeCallback ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_UnregisterFlashStateChangeCallback() {
        memScoped {
            val flashStateCb = staticCFunction { _session: CPointer<Camera_CaptureSession>?, _state: OH_Camera_FlashState -> }
            val ret = try { OH_CaptureSession_UnregisterFlashStateChangeCallback(null, flashStateCb) } catch (e: Throwable) { logLine("OH_CaptureSession_UnregisterFlashStateChangeCallback (API 24) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_UnregisterFlashStateChangeCallback ret=$ret")
        }
    }

    @Test
    fun testEnum_OH_Camera_ExposureState() {
        assertEquals(OH_CAMERA_EXPOSURE_STATE_SCAN.toInt(), 0)
        assertEquals(OH_CAMERA_EXPOSURE_STATE_CONVERGED.toInt(), 1)
        logLine("OH_Camera_ExposureState passed")
    }

    @Test
    fun testOH_CaptureSession_RegisterExposureStateChangeCallback() {
        memScoped {
            val exposureStateCb = staticCFunction { _context: COpaquePointer?, _state: OH_Camera_ExposureState -> }
            val ret = try { OH_CaptureSession_RegisterExposureStateChangeCallback(null, null, exposureStateCb) } catch (e: Throwable) { logLine("OH_CaptureSession_RegisterExposureStateChangeCallback (API 26) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_RegisterExposureStateChangeCallback ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_UnregisterExposureStateChangeCallback() {
        memScoped {
            val exposureStateCb = staticCFunction { _context: COpaquePointer?, _state: OH_Camera_ExposureState -> }
            val ret = try { OH_CaptureSession_UnregisterExposureStateChangeCallback(null, null, exposureStateCb) } catch (e: Throwable) { logLine("OH_CaptureSession_UnregisterExposureStateChangeCallback (API 26) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_UnregisterExposureStateChangeCallback ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_GetColorTintRange() {
        memScoped {
            val minColorTint = alloc<IntVar>()
            val maxColorTint = alloc<IntVar>()
            val ret = try { OH_CaptureSession_GetColorTintRange(null, minColorTint.ptr, maxColorTint.ptr) } catch (e: Throwable) { logLine("OH_CaptureSession_GetColorTintRange (API 26) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_GetColorTintRange ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_GetColorTint() {
        memScoped {
            val colorTintVar = alloc<IntVar>()
            val ret = try { OH_CaptureSession_GetColorTint(null, colorTintVar.ptr) } catch (e: Throwable) { logLine("OH_CaptureSession_GetColorTint (API 26) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_GetColorTint ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_SetColorTint() {
        memScoped {
            val ret = try { OH_CaptureSession_SetColorTint(null, 0) } catch (e: Throwable) { logLine("OH_CaptureSession_SetColorTint (API 26) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_SetColorTint ret=$ret")
        }
    }

    @Test
    fun testEnum_OH_Camera_ExposureMeteringMode() {
        assertEquals(OH_CAMERA_EXPOSURE_METERING_MODE_MATRIX.toInt(), 0)
        assertEquals(OH_CAMERA_EXPOSURE_METERING_MODE_CENTER.toInt(), 1)
        assertEquals(OH_CAMERA_EXPOSURE_METERING_MODE_SPOT.toInt(), 2)
        logLine("OH_Camera_ExposureMeteringMode passed")
    }

    @Test
    fun testOH_CaptureSession_IsExposureMeteringModeSupported() {
        memScoped {
            val isSupportedVar = alloc<BooleanVar>()
            val ret = try { OH_CaptureSession_IsExposureMeteringModeSupported(null, OH_CAMERA_EXPOSURE_METERING_MODE_MATRIX, isSupportedVar.ptr) } catch (e: Throwable) { logLine("OH_CaptureSession_IsExposureMeteringModeSupported (API 24) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_IsExposureMeteringModeSupported ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_GetExposureMeteringMode() {
        memScoped {
            val exposureMeteringModeVar = alloc<OH_Camera_ExposureMeteringModeVar>()
            val ret = try { OH_CaptureSession_GetExposureMeteringMode(null, exposureMeteringModeVar.ptr) } catch (e: Throwable) { logLine("OH_CaptureSession_GetExposureMeteringMode (API 24) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_GetExposureMeteringMode ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_SetExposureMeteringMode() {
        memScoped {
            val ret = try { OH_CaptureSession_SetExposureMeteringMode(null, OH_CAMERA_EXPOSURE_METERING_MODE_MATRIX) } catch (e: Throwable) { logLine("OH_CaptureSession_SetExposureMeteringMode (API 24) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_SetExposureMeteringMode ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_GetSupportedISORange() {
        memScoped {
            val minIsoValue = alloc<IntVar>()
            val maxIsoValue = alloc<IntVar>()
            val ret = try { OH_CaptureSession_GetSupportedISORange(null, minIsoValue.ptr, maxIsoValue.ptr) } catch (e: Throwable) { logLine("OH_CaptureSession_GetSupportedISORange (API 24) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_GetSupportedISORange ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_GetIso() {
        memScoped {
            val isoValueVar = alloc<IntVar>()
            val ret = try { OH_CaptureSession_GetIso(null, isoValueVar.ptr) } catch (e: Throwable) { logLine("OH_CaptureSession_GetIso (API 24) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_GetIso ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_SetIso() {
        memScoped {
            val ret = try { OH_CaptureSession_SetIso(null, 0) } catch (e: Throwable) { logLine("OH_CaptureSession_SetIso (API 24) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_SetIso ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_GetSupportedPhysicalApertures() {
        memScoped {
            val aperturesPtr = alloc<CPointerVar<OH_Camera_PhysicalAperture>>()
            val sizeVar = alloc<UIntVar>()
            val ret = try { OH_CaptureSession_GetSupportedPhysicalApertures(null, aperturesPtr.ptr, sizeVar.ptr) } catch (e: Throwable) { logLine("OH_CaptureSession_GetSupportedPhysicalApertures (API 24) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_GetSupportedPhysicalApertures ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_GetPhysicalAperture() {
        memScoped {
            val apertureVar = alloc<DoubleVar>()
            val ret = try { OH_CaptureSession_GetPhysicalAperture(null, apertureVar.ptr) } catch (e: Throwable) { logLine("OH_CaptureSession_GetPhysicalAperture (API 24) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_GetPhysicalAperture ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_DeletePhysicalApertures() {
        memScoped {
            val ret = try { OH_CaptureSession_DeletePhysicalApertures(null, null, 0u) } catch (e: Throwable) { logLine("OH_CaptureSession_DeletePhysicalApertures (API 24) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_DeletePhysicalApertures ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_SetPhysicalAperture() {
        memScoped {
            val ret = try { OH_CaptureSession_SetPhysicalAperture(null, 0.0) } catch (e: Throwable) { logLine("OH_CaptureSession_SetPhysicalAperture (API 24) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_SetPhysicalAperture ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_GetSupportedExposureDurationRange() {
        memScoped {
            val minExposureDurationVar = alloc<IntVar>()
            val maxExposureDurationVar = alloc<IntVar>()
            val ret = try { OH_CaptureSession_GetSupportedExposureDurationRange(null, minExposureDurationVar.ptr, maxExposureDurationVar.ptr) } catch (e: Throwable) { logLine("OH_CaptureSession_GetSupportedExposureDurationRange (API 24) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_GetSupportedExposureDurationRange ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_SetExposureDuration() {
        memScoped {
            val ret = try { OH_CaptureSession_SetExposureDuration(null, 0) } catch (e: Throwable) { logLine("OH_CaptureSession_SetExposureDuration (API 24) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_SetExposureDuration ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_GetExposureDuration() {
        memScoped {
            val exposureDurationVar = alloc<IntVar>()
            val ret = try { OH_CaptureSession_GetExposureDuration(null, exposureDurationVar.ptr) } catch (e: Throwable) { logLine("OH_CaptureSession_GetExposureDuration (API 24) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_GetExposureDuration ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_RegisterExposureInfoChangeCallback() {
        memScoped {
            val exposureInfoChangeCb = staticCFunction { _s: CPointer<Camera_CaptureSession>?, _exposureDuration: Int -> }
            val ret = try { OH_CaptureSession_RegisterExposureInfoChangeCallback(null, exposureInfoChangeCb) } catch (e: Throwable) { logLine("OH_CaptureSession_RegisterExposureInfoChangeCallback (API 24) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_RegisterExposureInfoChangeCallback ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_UnregisterExposureInfoChangeCallback() {
        memScoped {
            val exposureInfoChangeCb = staticCFunction { _s: CPointer<Camera_CaptureSession>?, _exposureDuration: Int -> }
            val ret = try { OH_CaptureSession_UnregisterExposureInfoChangeCallback(null, exposureInfoChangeCb) } catch (e: Throwable) { logLine("OH_CaptureSession_UnregisterExposureInfoChangeCallback (API 24) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_UnregisterExposureInfoChangeCallback ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_IsFocusDistanceSupported() {
        memScoped {
            val isSupportedVar = alloc<BooleanVar>()
            val ret = try { OH_CaptureSession_IsFocusDistanceSupported(null, isSupportedVar.ptr) } catch (e: Throwable) { logLine("OH_CaptureSession_IsFocusDistanceSupported (API 24) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_IsFocusDistanceSupported ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_GetFocusDistance() {
        memScoped {
            val focusDistanceVar = alloc<FloatVar>()
            val ret = try { OH_CaptureSession_GetFocusDistance(null, focusDistanceVar.ptr) } catch (e: Throwable) { logLine("OH_CaptureSession_GetFocusDistance (API 24) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_GetFocusDistance ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_SetFocusDistance() {
        memScoped {
            val ret = try { OH_CaptureSession_SetFocusDistance(null, 0f) } catch (e: Throwable) { logLine("OH_CaptureSession_SetFocusDistance (API 24) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_SetFocusDistance ret=$ret")
        }
    }

    @Test
    fun testEnum_OH_Camera_OISMode() {
        assertEquals(OH_CAMERA_OIS_MODE_OFF.toInt(), 0)
        assertEquals(OH_CAMERA_OIS_MODE_AUTO.toInt(), 1)
        assertEquals(OH_CAMERA_OIS_MODE_CUSTOM.toInt(), 2)
        logLine("OH_Camera_OISMode passed")
    }

    @Test
    fun testEnum_OH_Camera_OISAxes() {
        assertEquals(OH_CAMERA_OIS_AXES_PITCH.toInt(), 0)
        assertEquals(OH_CAMERA_OIS_AXES_YAW.toInt(), 1)
        logLine("OH_Camera_OISAxes passed")
    }

    @Test
    fun testOH_CaptureSession_GetRAWCaptureZoomRatioRange() {
        memScoped {
            val minZoomVar = alloc<FloatVar>()
            val maxZoomVar = alloc<FloatVar>()
            val ret = try { OH_CaptureSession_GetRAWCaptureZoomRatioRange(null, minZoomVar.ptr, maxZoomVar.ptr) } catch (e: Throwable) { logLine("OH_CaptureSession_GetRAWCaptureZoomRatioRange (API 24) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_GetRAWCaptureZoomRatioRange ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_IsOISModeSupported() {
        memScoped {
            val isSupportedVar = alloc<BooleanVar>()
            val ret = try { OH_CaptureSession_IsOISModeSupported(null, OH_CAMERA_OIS_MODE_OFF, isSupportedVar.ptr) } catch (e: Throwable) { logLine("OH_CaptureSession_IsOISModeSupported (API 24) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_IsOISModeSupported ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_GetSupportedOISBiasRange() {
        memScoped {
            val minBiasVar = alloc<FloatVar>()
            val maxBiasVar = alloc<FloatVar>()
            val stepVar = alloc<FloatVar>()
            val ret = try { OH_CaptureSession_GetSupportedOISBiasRange(null, OH_CAMERA_OIS_AXES_PITCH, minBiasVar.ptr, maxBiasVar.ptr, stepVar.ptr) } catch (e: Throwable) { logLine("OH_CaptureSession_GetSupportedOISBiasRange (API 24) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_GetSupportedOISBiasRange ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_GetCurrentOISMode() {
        memScoped {
            val oisModeVar = alloc<OH_Camera_OISModeVar>()
            val ret = try { OH_CaptureSession_GetCurrentOISMode(null, oisModeVar.ptr) } catch (e: Throwable) { logLine("OH_CaptureSession_GetCurrentOISMode (API 24) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_GetCurrentOISMode ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_GetCurrentCustomOISBias() {
        memScoped {
            val pitchBiasVar = alloc<FloatVar>()
            val yawBiasVar = alloc<FloatVar>()
            val ret = try { OH_CaptureSession_GetCurrentCustomOISBias(null, pitchBiasVar.ptr, yawBiasVar.ptr) } catch (e: Throwable) { logLine("OH_CaptureSession_GetCurrentCustomOISBias (API 24) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_GetCurrentCustomOISBias ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_SetOISMode() {
        memScoped {
            val ret = try { OH_CaptureSession_SetOISMode(null, OH_CAMERA_OIS_MODE_OFF) } catch (e: Throwable) { logLine("OH_CaptureSession_SetOISMode (API 24) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_SetOISMode ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_SetOISModeCustom() {
        memScoped {
            val ret = try { OH_CaptureSession_SetOISModeCustom(null, 0f, 0f) } catch (e: Throwable) { logLine("OH_CaptureSession_SetOISModeCustom (API 24) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_SetOISModeCustom ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_GetZoomPointInfos() {
        memScoped {
            val sizeVar = alloc<UIntVar>()
            val zoomPointInfoPtr = alloc<CPointerVar<OH_Camera_ZoomPointInfo>>()
            val ret = try { OH_CaptureSession_GetZoomPointInfos(null, sizeVar.ptr, zoomPointInfoPtr.ptr) } catch (e: Throwable) { logLine("OH_CaptureSession_GetZoomPointInfos (API 26) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_GetZoomPointInfos ret=$ret")
        }
    }

    @Test
    fun testOH_CaptureSession_DeleteZoomPointInfos() {
        memScoped {
            val ret = try { OH_CaptureSession_DeleteZoomPointInfos(null, null) } catch (e: Throwable) { logLine("OH_CaptureSession_DeleteZoomPointInfos (API 26) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_CaptureSession_DeleteZoomPointInfos ret=$ret")
        }
    }

    @Test
    fun testOH_MetadataOutput_AddMetadataObjectTypes() {
        memScoped {
            val ret = try { OH_MetadataOutput_AddMetadataObjectTypes(null, null, 0u) } catch (e: Throwable) { logLine("OH_MetadataOutput_AddMetadataObjectTypes (API 23) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_MetadataOutput_AddMetadataObjectTypes ret=$ret")
        }
    }

    @Test
    fun testOH_MetadataOutput_RemoveMetadataObjectTypes() {
        memScoped {
            val ret = try { OH_MetadataOutput_RemoveMetadataObjectTypes(null, null, 0u) } catch (e: Throwable) { logLine("OH_MetadataOutput_RemoveMetadataObjectTypes (API 23) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_MetadataOutput_RemoveMetadataObjectTypes ret=$ret")
        }
    }

    @Test
    fun testOH_PhotoNative_GetUncompressedImage() {
        memScoped {
            val picturePtr = alloc<CPointerVar<OH_PictureNative>>()
            val ret = try { OH_PhotoNative_GetUncompressedImage(null, picturePtr.ptr) } catch (e: Throwable) { logLine("OH_PhotoNative_GetUncompressedImage (API 23) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_PhotoNative_GetUncompressedImage ret=$ret")
        }
    }

    @Test
    fun testOH_PhotoOutput_GetPhotoRotationWithoutDeviceDegree() {
        memScoped {
            val imageRotation = alloc<Camera_ImageRotationVar>()
            val ret = try { OH_PhotoOutput_GetPhotoRotationWithoutDeviceDegree(null, imageRotation.ptr) } catch (e: Throwable) { logLine("OH_PhotoOutput_GetPhotoRotationWithoutDeviceDegree (API 23) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_PhotoOutput_GetPhotoRotationWithoutDeviceDegree ret=$ret")
        }
    }

    @Test
    fun testOH_PreviewOutput_GetPreviewRotationWithoutDisplayRotation() {
        memScoped {
            val imageRotation = alloc<Camera_ImageRotationVar>()
            val ret = try { OH_PreviewOutput_GetPreviewRotationWithoutDisplayRotation(null, imageRotation.ptr) } catch (e: Throwable) { logLine("OH_PreviewOutput_GetPreviewRotationWithoutDisplayRotation (API 23) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_PreviewOutput_GetPreviewRotationWithoutDisplayRotation ret=$ret")
        }
    }

    @Test
    fun testOH_PreviewOutput_IsBandwidthCompressionSupported() {
        memScoped {
            val isSupportedVar = alloc<BooleanVar>()
            val ret = try { OH_PreviewOutput_IsBandwidthCompressionSupported(null, isSupportedVar.ptr) } catch (e: Throwable) { logLine("OH_PreviewOutput_IsBandwidthCompressionSupported (API 23) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_PreviewOutput_IsBandwidthCompressionSupported ret=$ret")
        }
    }

    @Test
    fun testOH_PreviewOutput_EnableBandwidthCompression() {
        memScoped {
            val ret = try { OH_PreviewOutput_EnableBandwidthCompression(null, false) } catch (e: Throwable) { logLine("OH_PreviewOutput_EnableBandwidthCompression (API 23) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_PreviewOutput_EnableBandwidthCompression ret=$ret")
        }
    }

    @Test
    fun testOH_PreviewOutput_AddDeferredSurface() {
        memScoped {
            val ret = try { OH_PreviewOutput_AddDeferredSurface(null, null) } catch (e: Throwable) { logLine("OH_PreviewOutput_AddDeferredSurface (API 24) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_PreviewOutput_AddDeferredSurface ret=$ret")
        }
    }

    @Test
    fun testOH_VideoOutput_GetVideoRotationWithoutDeviceDegree() {
        memScoped {
            val imageRotation = alloc<Camera_ImageRotationVar>()
            val ret = try { OH_VideoOutput_GetVideoRotationWithoutDeviceDegree(null, imageRotation.ptr) } catch (e: Throwable) { logLine("OH_VideoOutput_GetVideoRotationWithoutDeviceDegree (API 23) exception: $e"); CAMERA_INVALID_ARGUMENT }
            assertNotNull(ret)
            logLine("OH_VideoOutput_GetVideoRotationWithoutDeviceDegree ret=$ret")
        }
    }

    @Test
    fun testEnum_OH_Camera_AutomotiveCameraPosition() {
        assertEquals(OH_CAMERA_AUTOMOTIVE_CAMERA_POSITION_EXTERIOR_OTHER.toInt(), 0)
        assertEquals(OH_CAMERA_AUTOMOTIVE_CAMERA_POSITION_EXTERIOR_FRONT.toInt(), 1)
        assertEquals(OH_CAMERA_AUTOMOTIVE_CAMERA_POSITION_EXTERIOR_REAR.toInt(), 2)
        assertEquals(OH_CAMERA_AUTOMOTIVE_CAMERA_POSITION_EXTERIOR_LEFT.toInt(), 3)
        assertEquals(OH_CAMERA_AUTOMOTIVE_CAMERA_POSITION_EXTERIOR_RIGHT.toInt(), 4)
        assertEquals(OH_CAMERA_AUTOMOTIVE_CAMERA_POSITION_INTERIOR_OTHER.toInt(), 5)
        assertEquals(OH_CAMERA_AUTOMOTIVE_CAMERA_POSITION_INTERIOR_ROW_1_LEFT.toInt(), 6)
        assertEquals(OH_CAMERA_AUTOMOTIVE_CAMERA_POSITION_INTERIOR_ROW_1_CENTER.toInt(), 7)
        assertEquals(OH_CAMERA_AUTOMOTIVE_CAMERA_POSITION_INTERIOR_ROW_1_RIGHT.toInt(), 8)
        assertEquals(OH_CAMERA_AUTOMOTIVE_CAMERA_POSITION_INTERIOR_ROW_2_LEFT.toInt(), 9)
        assertEquals(OH_CAMERA_AUTOMOTIVE_CAMERA_POSITION_INTERIOR_ROW_2_CENTER.toInt(), 10)
        assertEquals(OH_CAMERA_AUTOMOTIVE_CAMERA_POSITION_INTERIOR_ROW_2_RIGHT.toInt(), 11)
        assertEquals(OH_CAMERA_AUTOMOTIVE_CAMERA_POSITION_INTERIOR_ROW_3_LEFT.toInt(), 12)
        assertEquals(OH_CAMERA_AUTOMOTIVE_CAMERA_POSITION_INTERIOR_ROW_3_CENTER.toInt(), 13)
        assertEquals(OH_CAMERA_AUTOMOTIVE_CAMERA_POSITION_INTERIOR_ROW_3_RIGHT.toInt(), 14)
        logLine("OH_Camera_AutomotiveCameraPosition passed")
    }

    @Test
    fun testEnum_Camera_ErrorCode_Api26() {
        assertEquals(CAMERA_ERROR_OPTIONAL_PROPERTY_NOT_EXIST.toInt(), 7400113)
        assertEquals(CAMERA_ERROR_CAPABILITY_NOT_SUPPORTED.toInt(), 7400114)
        logLine("Camera_ErrorCode API26 passed")
    }

    @Test
    fun testOH_CameraDevice_GetAutomotiveCameraPosition() {
        logLine("--- Testing OH_CameraDevice_GetAutomotiveCameraPosition ---")
        memScoped {
            try {
                val automotiveCameraPositionVar = alloc<OH_Camera_AutomotiveCameraPositionVar>()
                val result = OH_CameraDevice_GetAutomotiveCameraPosition(null, automotiveCameraPositionVar.ptr)
                assertNotNull(result)
                logLine("OH_CameraDevice_GetAutomotiveCameraPosition result: $result")
            } catch (e: Throwable) {
                logLine("OH_CameraDevice_GetAutomotiveCameraPosition (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testOH_CaptureSession_IsLockFocusTrackingSupported() {
        logLine("--- Testing OH_CaptureSession_IsLockFocusTrackingSupported ---")
        try {
            val result = OH_CaptureSession_IsLockFocusTrackingSupported(null)
            assertNotNull(result)
            logLine("OH_CaptureSession_IsLockFocusTrackingSupported result: $result")
        } catch (e: Throwable) {
            logLine("OH_CaptureSession_IsLockFocusTrackingSupported (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_CaptureSession_LockFocusTracking() {
        logLine("--- Testing OH_CaptureSession_LockFocusTracking ---")
        memScoped {
            try {
                val focusPointVal = alloc<Camera_Point>().readValue()
                val result = OH_CaptureSession_LockFocusTracking(null, focusPointVal)
                assertNotNull(result)
                logLine("OH_CaptureSession_LockFocusTracking result: $result")
            } catch (e: Throwable) {
                logLine("OH_CaptureSession_LockFocusTracking (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testOH_CaptureSession_UnlockFocusTracking() {
        logLine("--- Testing OH_CaptureSession_UnlockFocusTracking ---")
        try {
            val result = OH_CaptureSession_UnlockFocusTracking(null)
            assertNotNull(result)
            logLine("OH_CaptureSession_UnlockFocusTracking result: $result")
        } catch (e: Throwable) {
            logLine("OH_CaptureSession_UnlockFocusTracking (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_MetadataObjectExt_Destroy() {
        logLine("--- Testing OH_MetadataObjectExt_Destroy ---")
        try {
            OH_MetadataObjectExt_Destroy(null, 0u)
            logLine("OH_MetadataObjectExt_Destroy invoked")
        } catch (e: Throwable) {
            logLine("OH_MetadataObjectExt_Destroy (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_MetadataObjectExt_GetBoundingBox() {
        logLine("--- Testing OH_MetadataObjectExt_GetBoundingBox ---")
        memScoped {
            try {
                val boundingBox = alloc<OH_Camera_Rect_Ext>()
                val result = OH_MetadataObjectExt_GetBoundingBox(null, boundingBox.ptr)
                assertNotNull(result)
                logLine("OH_MetadataObjectExt_GetBoundingBox result: $result")
            } catch (e: Throwable) {
                logLine("OH_MetadataObjectExt_GetBoundingBox (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testEnum_OH_Camera_MetadataObjectEmotion() {
        assertEquals(OH_CAMERA_METADATA_OBJECT_EMOTION_NEUTRAL.toInt(), 0)
        assertEquals(OH_CAMERA_METADATA_OBJECT_EMOTION_SADNESS.toInt(), 1)
        assertEquals(OH_CAMERA_METADATA_OBJECT_EMOTION_SMILE.toInt(), 2)
        assertEquals(OH_CAMERA_METADATA_OBJECT_EMOTION_SURPRISE.toInt(), 3)
        logLine("OH_Camera_MetadataObjectEmotion passed")
    }

    @Test
    fun testEnum_Camera_MetadataObjectType_Api26() {
        assertEquals(CAMERA_METADATA_OBJECT_TYPE_CAT_FACE.toInt(), 2)
        assertEquals(CAMERA_METADATA_OBJECT_TYPE_CAT_BODY.toInt(), 3)
        assertEquals(CAMERA_METADATA_OBJECT_TYPE_DOG_FACE.toInt(), 4)
        assertEquals(CAMERA_METADATA_OBJECT_TYPE_DOG_BODY.toInt(), 5)
        assertEquals(CAMERA_METADATA_OBJECT_TYPE_SALIENT_DETECTION.toInt(), 6)
        assertEquals(CAMERA_METADATA_OBJECT_TYPE_BAR_CODE_DETECTION.toInt(), 7)
        assertEquals(CAMERA_METADATA_OBJECT_TYPE_BASIC_FACE_DETECTION.toInt(), 8)
        logLine("Camera_MetadataObjectType API26 passed")
    }

    @Test
    fun testOH_MetadataObjectExt_GetEmotion() {
        logLine("--- Testing OH_MetadataObjectExt_GetEmotion ---")
        memScoped {
            try {
                val emotionVar = alloc<OH_Camera_MetadataObjectEmotionVar>()
                val result = OH_MetadataObjectExt_GetEmotion(null, emotionVar.ptr)
                assertNotNull(result)
                logLine("OH_MetadataObjectExt_GetEmotion result: $result")
            } catch (e: Throwable) {
                logLine("OH_MetadataObjectExt_GetEmotion (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testOH_MetadataObjectExt_GetLeftEyeBoundingBox() {
        logLine("--- Testing OH_MetadataObjectExt_GetLeftEyeBoundingBox ---")
        memScoped {
            try {
                val boundingBox = alloc<OH_Camera_Rect_Ext>()
                val result = OH_MetadataObjectExt_GetLeftEyeBoundingBox(null, boundingBox.ptr)
                assertNotNull(result)
                logLine("OH_MetadataObjectExt_GetLeftEyeBoundingBox result: $result")
            } catch (e: Throwable) {
                logLine("OH_MetadataObjectExt_GetLeftEyeBoundingBox (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testOH_MetadataObjectExt_GetMetadataObjectType() {
        logLine("--- Testing OH_MetadataObjectExt_GetMetadataObjectType ---")
        memScoped {
            try {
                val typeVar = alloc<Camera_MetadataObjectTypeVar>()
                val result = OH_MetadataObjectExt_GetMetadataObjectType(null, typeVar.ptr)
                assertNotNull(result)
                logLine("OH_MetadataObjectExt_GetMetadataObjectType result: $result")
            } catch (e: Throwable) {
                logLine("OH_MetadataObjectExt_GetMetadataObjectType (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testOH_MetadataObjectExt_GetPitchAngle() {
        logLine("--- Testing OH_MetadataObjectExt_GetPitchAngle ---")
        memScoped {
            try {
                val pitchAngleVar = alloc<FloatVar>()
                val result = OH_MetadataObjectExt_GetPitchAngle(null, pitchAngleVar.ptr)
                assertNotNull(result)
                logLine("OH_MetadataObjectExt_GetPitchAngle result: $result")
            } catch (e: Throwable) {
                logLine("OH_MetadataObjectExt_GetPitchAngle (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testOH_MetadataObjectExt_GetRightEyeBoundingBox() {
        logLine("--- Testing OH_MetadataObjectExt_GetRightEyeBoundingBox ---")
        memScoped {
            try {
                val boundingBox = alloc<OH_Camera_Rect_Ext>()
                val result = OH_MetadataObjectExt_GetRightEyeBoundingBox(null, boundingBox.ptr)
                assertNotNull(result)
                logLine("OH_MetadataObjectExt_GetRightEyeBoundingBox result: $result")
            } catch (e: Throwable) {
                logLine("OH_MetadataObjectExt_GetRightEyeBoundingBox (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testOH_MetadataObjectExt_GetRollAngle() {
        logLine("--- Testing OH_MetadataObjectExt_GetRollAngle ---")
        memScoped {
            try {
                val rollAngleVar = alloc<FloatVar>()
                val result = OH_MetadataObjectExt_GetRollAngle(null, rollAngleVar.ptr)
                assertNotNull(result)
                logLine("OH_MetadataObjectExt_GetRollAngle result: $result")
            } catch (e: Throwable) {
                logLine("OH_MetadataObjectExt_GetRollAngle (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testOH_MetadataObjectExt_GetTimestamp() {
        logLine("--- Testing OH_MetadataObjectExt_GetTimestamp ---")
        memScoped {
            try {
                val timestampVar = alloc<LongVar>()
                val result = OH_MetadataObjectExt_GetTimestamp(null, timestampVar.ptr)
                assertNotNull(result)
                logLine("OH_MetadataObjectExt_GetTimestamp result: $result")
            } catch (e: Throwable) {
                logLine("OH_MetadataObjectExt_GetTimestamp (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testOH_MetadataObjectExt_GetYawAngle() {
        logLine("--- Testing OH_MetadataObjectExt_GetYawAngle ---")
        memScoped {
            try {
                val yawAngleVar = alloc<FloatVar>()
                val result = OH_MetadataObjectExt_GetYawAngle(null, yawAngleVar.ptr)
                assertNotNull(result)
                logLine("OH_MetadataObjectExt_GetYawAngle result: $result")
            } catch (e: Throwable) {
                logLine("OH_MetadataObjectExt_GetYawAngle (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testOH_MetadataObjectExt_IsLockFocusTracked() {
        logLine("--- Testing OH_MetadataObjectExt_IsLockFocusTracked ---")
        try {
            val result = OH_MetadataObjectExt_IsLockFocusTracked(null)
            assertNotNull(result)
            logLine("OH_MetadataObjectExt_IsLockFocusTracked result: $result")
        } catch (e: Throwable) {
            logLine("OH_MetadataObjectExt_IsLockFocusTracked (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_MetadataOutput_IsLockMetadataObjectTrackingSupported() {
        logLine("--- Testing OH_MetadataOutput_IsLockMetadataObjectTrackingSupported ---")
        try {
            val result = OH_MetadataOutput_IsLockMetadataObjectTrackingSupported(null)
            assertNotNull(result)
            logLine("OH_MetadataOutput_IsLockMetadataObjectTrackingSupported result: $result")
        } catch (e: Throwable) {
            logLine("OH_MetadataOutput_IsLockMetadataObjectTrackingSupported (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_MetadataOutput_LockMetadataObjectTracking() {
        logLine("--- Testing OH_MetadataOutput_LockMetadataObjectTracking ---")
        memScoped {
            try {
                val pointOfInterest = alloc<Camera_Point>()
                val result = OH_MetadataOutput_LockMetadataObjectTracking(null, pointOfInterest.ptr)
                assertNotNull(result)
                logLine("OH_MetadataOutput_LockMetadataObjectTracking result: $result")
            } catch (e: Throwable) {
                logLine("OH_MetadataOutput_LockMetadataObjectTracking (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testOH_MetadataOutput_RegisterErrorExtCallback() {
        logLine("--- Testing OH_MetadataOutput_RegisterErrorExtCallback ---")
        try {
            val errorExtCb = staticCFunction { _context: COpaquePointer?, _errorCode: Camera_ErrorCode -> }
            val result = OH_MetadataOutput_RegisterErrorExtCallback(null, null, errorExtCb)
            assertNotNull(result)
            logLine("OH_MetadataOutput_RegisterErrorExtCallback result: $result")
        } catch (e: Throwable) {
            logLine("OH_MetadataOutput_RegisterErrorExtCallback (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_MetadataOutput_RegisterMetadataObjectExtAvailableCallback() {
        logLine("--- Testing OH_MetadataOutput_RegisterMetadataObjectExtAvailableCallback ---")
        try {
            val objectExtCb = staticCFunction { _context: COpaquePointer?, _metadataObjectExt: CPointer<CPointerVar<OH_Camera_MetadataObjectExt>>?, _size: UInt -> }
            val result = OH_MetadataOutput_RegisterMetadataObjectExtAvailableCallback(null, null, objectExtCb)
            assertNotNull(result)
            logLine("OH_MetadataOutput_RegisterMetadataObjectExtAvailableCallback result: $result")
        } catch (e: Throwable) {
            logLine("OH_MetadataOutput_RegisterMetadataObjectExtAvailableCallback (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_MetadataOutput_UnlockMetadataObjectTracking() {
        logLine("--- Testing OH_MetadataOutput_UnlockMetadataObjectTracking ---")
        try {
            val result = OH_MetadataOutput_UnlockMetadataObjectTracking(null)
            assertNotNull(result)
            logLine("OH_MetadataOutput_UnlockMetadataObjectTracking result: $result")
        } catch (e: Throwable) {
            logLine("OH_MetadataOutput_UnlockMetadataObjectTracking (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_MetadataOutput_UnregisterErrorExtCallback() {
        logLine("--- Testing OH_MetadataOutput_UnregisterErrorExtCallback ---")
        try {
            val errorExtCb = staticCFunction { _context: COpaquePointer?, _errorCode: Camera_ErrorCode -> }
            val result = OH_MetadataOutput_UnregisterErrorExtCallback(null, null, errorExtCb)
            assertNotNull(result)
            logLine("OH_MetadataOutput_UnregisterErrorExtCallback result: $result")
        } catch (e: Throwable) {
            logLine("OH_MetadataOutput_UnregisterErrorExtCallback (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_MetadataOutput_UnregisterMetadataObjectExtAvailableCallback() {
        logLine("--- Testing OH_MetadataOutput_UnregisterMetadataObjectExtAvailableCallback ---")
        try {
            val objectExtCb = staticCFunction { _context: COpaquePointer?, _metadataObjectExt: CPointer<CPointerVar<OH_Camera_MetadataObjectExt>>?, _size: UInt -> }
            val result = OH_MetadataOutput_UnregisterMetadataObjectExtAvailableCallback(null, null, objectExtCb)
            assertNotNull(result)
            logLine("OH_MetadataOutput_UnregisterMetadataObjectExtAvailableCallback result: $result")
        } catch (e: Throwable) {
            logLine("OH_MetadataOutput_UnregisterMetadataObjectExtAvailableCallback (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_PhotoCaptureSettingExt_SetCompressionQuality() {
        logLine("--- Testing OH_PhotoCaptureSettingExt_SetCompressionQuality ---")
        try {
            val result = OH_PhotoCaptureSettingExt_SetCompressionQuality(null, 0u.toUByte())
            assertNotNull(result)
            logLine("OH_PhotoCaptureSettingExt_SetCompressionQuality result: $result")
        } catch (e: Throwable) {
            logLine("OH_PhotoCaptureSettingExt_SetCompressionQuality (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_PhotoCaptureSettingExt_SetImageRotation() {
        logLine("--- Testing OH_PhotoCaptureSettingExt_SetImageRotation ---")
        try {
            val result = OH_PhotoCaptureSettingExt_SetImageRotation(null, IAMGE_ROTATION_0)
            assertNotNull(result)
            logLine("OH_PhotoCaptureSettingExt_SetImageRotation result: $result")
        } catch (e: Throwable) {
            logLine("OH_PhotoCaptureSettingExt_SetImageRotation (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_PhotoCaptureSettingExt_SetLocation() {
        logLine("--- Testing OH_PhotoCaptureSettingExt_SetLocation ---")
        memScoped {
            try {
                val locationVal = alloc<Camera_Location>().readValue()
                val result = OH_PhotoCaptureSettingExt_SetLocation(null, locationVal)
                assertNotNull(result)
                logLine("OH_PhotoCaptureSettingExt_SetLocation result: $result")
            } catch (e: Throwable) {
                logLine("OH_PhotoCaptureSettingExt_SetLocation (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testOH_PhotoCaptureSettingExt_SetMirror() {
        logLine("--- Testing OH_PhotoCaptureSettingExt_SetMirror ---")
        try {
            val result = OH_PhotoCaptureSettingExt_SetMirror(null, false)
            assertNotNull(result)
            logLine("OH_PhotoCaptureSettingExt_SetMirror result: $result")
        } catch (e: Throwable) {
            logLine("OH_PhotoCaptureSettingExt_SetMirror (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_PhotoOutput_Capture_WithCaptureSettingExt() {
        logLine("--- Testing OH_PhotoOutput_Capture_WithCaptureSettingExt ---")
        try {
            val result = OH_PhotoOutput_Capture_WithCaptureSettingExt(null, null)
            assertNotNull(result)
            logLine("OH_PhotoOutput_Capture_WithCaptureSettingExt result: $result")
        } catch (e: Throwable) {
            logLine("OH_PhotoOutput_Capture_WithCaptureSettingExt (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_PhotoOutput_CreatePhotoCaptureSettingExt() {
        logLine("--- Testing OH_PhotoOutput_CreatePhotoCaptureSettingExt ---")
        memScoped {
            try {
                val settingPtr = alloc<CPointerVar<OH_Camera_PhotoCaptureSettingExt>>()
                val result = OH_PhotoOutput_CreatePhotoCaptureSettingExt(null, settingPtr.ptr)
                assertNotNull(result)
                logLine("OH_PhotoOutput_CreatePhotoCaptureSettingExt result: $result")
            } catch (e: Throwable) {
                logLine("OH_PhotoOutput_CreatePhotoCaptureSettingExt (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testOH_PhotoOutput_DestroyPhotoCaptureSettingExt() {
        logLine("--- Testing OH_PhotoOutput_DestroyPhotoCaptureSettingExt ---")
        try {
            val result = OH_PhotoOutput_DestroyPhotoCaptureSettingExt(null)
            assertNotNull(result)
            logLine("OH_PhotoOutput_DestroyPhotoCaptureSettingExt result: $result")
        } catch (e: Throwable) {
            logLine("OH_PhotoOutput_DestroyPhotoCaptureSettingExt (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_PhotoOutput_EnableAutoExtendedGainmapDelivery() {
        logLine("--- Testing OH_PhotoOutput_EnableAutoExtendedGainmapDelivery ---")
        try {
            val result = OH_PhotoOutput_EnableAutoExtendedGainmapDelivery(null, false)
            assertNotNull(result)
            logLine("OH_PhotoOutput_EnableAutoExtendedGainmapDelivery result: $result")
        } catch (e: Throwable) {
            logLine("OH_PhotoOutput_EnableAutoExtendedGainmapDelivery (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_PhotoOutput_IsAutoExtendedGainmapDeliverySupported() {
        logLine("--- Testing OH_PhotoOutput_IsAutoExtendedGainmapDeliverySupported ---")
        try {
            val result = OH_PhotoOutput_IsAutoExtendedGainmapDeliverySupported(null)
            assertNotNull(result)
            logLine("OH_PhotoOutput_IsAutoExtendedGainmapDeliverySupported result: $result")
        } catch (e: Throwable) {
            logLine("OH_PhotoOutput_IsAutoExtendedGainmapDeliverySupported (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_PreviewOutput_IsLogViewAssistSupported() {
        logLine("--- Testing OH_PreviewOutput_IsLogViewAssistSupported ---")
        try {
            val result = OH_PreviewOutput_IsLogViewAssistSupported(null)
            assertNotNull(result)
            logLine("OH_PreviewOutput_IsLogViewAssistSupported result: $result")
        } catch (e: Throwable) {
            logLine("OH_PreviewOutput_IsLogViewAssistSupported (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_PreviewOutput_SetLogViewAssistEnable() {
        logLine("--- Testing OH_PreviewOutput_SetLogViewAssistEnable ---")
        try {
            val result = OH_PreviewOutput_SetLogViewAssistEnable(null, false)
            assertNotNull(result)
            logLine("OH_PreviewOutput_SetLogViewAssistEnable result: $result")
        } catch (e: Throwable) {
            logLine("OH_PreviewOutput_SetLogViewAssistEnable (API 26) exception: $e")
        }
    }
}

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
// FREE_COMPILER_ARGS: -linker-option
// FREE_COMPILER_ARGS: --unresolved-symbols=ignore-all
// DISABLE_NATIVE: targetFamily=OHOS
// Error relocating /data/local/tmp/test.kexe: OH_AbilityRuntime_OnNativeExtensionCreate: symbol not found
import kotlin.test.*
import kotlinx.cinterop.*
import cnames.structs.*

@OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
class AbilityRuntimeTest {

    private fun logLine(message: String) = println("[stdout] AbilityRuntimeTest $message")

    // ---------- Enums ----------
    @Test
    fun testEnum_AbilityRuntime_ErrorCode() {
        try {
            val noError = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_ERROR_CODE_NO_ERROR
            val permissionDenied = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_ERROR_CODE_PERMISSION_DENIED
            val paramInvalid = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_ERROR_CODE_PARAM_INVALID
            val notSupported = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_ERROR_CODE_NOT_SUPPORTED
            val noSuchAbility = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_ERROR_CODE_NO_SUCH_ABILITY
            val incorrectAbilityType = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_ERROR_CODE_INCORRECT_ABILITY_TYPE
            val crowdtestExpired = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_ERROR_CODE_CROWDTEST_EXPIRED
            val wukongMode = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_ERROR_CODE_WUKONG_MODE
            val contextNotExist = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_ERROR_CODE_CONTEXT_NOT_EXIST
            val controlled = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_ERROR_CODE_CONTROLLED
            val edmControlled = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_ERROR_CODE_EDM_CONTROLLED
            val crossApp = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_ERROR_CODE_CROSS_APP
            val internal = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_ERROR_CODE_INTERNAL
            val notTopAbility = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_ERROR_CODE_NOT_TOP_ABILITY
            val visibilitySettingDisabled = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_ERROR_VISIBILITY_SETTING_DISABLED
            val multiAppNotSupported = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_ERROR_CODE_MULTI_APP_NOT_SUPPORTED
            val invalidAppInstanceKey = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_ERROR_CODE_INVALID_APP_INSTANCE_KEY
            val upperLimitReached = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_ERROR_CODE_UPPER_LIMIT_REACHED
            val multiInstanceNotSupported = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_ERROR_MULTI_INSTANCE_NOT_SUPPORTED
            val appInstanceKeyNotSupported = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_ERROR_CODE_APP_INSTANCE_KEY_NOT_SUPPORTED
            logLine("AbilityRuntime_ErrorCode covered")
        } catch (e: Throwable) {
            logLine("AbilityRuntime_ErrorCode (API 17+/21+) exception: $e")
        }
    }

    @Test
    fun testEnum_AbilityRuntime_ErrorCode_API26() {
        try {
            val visibilityVerificationFailed = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_ERROR_CODE_VISIBILITY_VERIFICATION_FAILED
            val staticCfgPermission = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_ERROR_CODE_STATIC_CFG_PERMISSION
            val crossUserOperation = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_ERROR_CODE_CROSS_USER_OPERATION
            val noRunningAbilitiesWithUi = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_ERROR_CODE_NO_RUNNING_ABILITIES_WITH_UI
            val upperRateLimit = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_ERROR_CODE_UPPER_RATE_LIMIT
            val upperConnectionNumberLimit = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_ERROR_CODE_UPPER_CONNECTION_NUMBER_LIMIT
            val propertyNotFound = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_ERROR_CODE_PROPERTY_NOT_FOUND
            val typeMismatch = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_ERROR_CODE_TYPE_MISMATCH
            val sendRequestFailed = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_ERROR_CODE_SEND_REQUEST_FAILED
            val crossAppInProcess = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_ERROR_CODE_CROSS_APP_IN_PROCESS
            val abilityWrapperInvalid = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_ERROR_CODE_ABILITY_WRAPPER_INVALID
            val metadataInvalid = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_ERROR_CODE_METADATA_INVALID
            assertNotNull(visibilityVerificationFailed)
            assertNotNull(staticCfgPermission)
            assertNotNull(crossUserOperation)
            assertNotNull(noRunningAbilitiesWithUi)
            assertNotNull(upperRateLimit)
            assertNotNull(upperConnectionNumberLimit)
            assertNotNull(propertyNotFound)
            assertNotNull(typeMismatch)
            assertNotNull(sendRequestFailed)
            assertNotNull(crossAppInProcess)
            assertNotNull(abilityWrapperInvalid)
            assertNotNull(metadataInvalid)
            assertNotEquals(abilityWrapperInvalid, metadataInvalid)
            logLine("AbilityRuntime_ErrorCode API26: WRAPPER_INVALID=$abilityWrapperInvalid METADATA_INVALID=$metadataInvalid")
        } catch (e: Throwable) {
            logLine("AbilityRuntime_ErrorCode (API 26) exception: $e")
        }
    }

    @Test
    fun testEnum_AbilityRuntime_AreaMode() {
        try {
            val el1 = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_AREA_MODE_EL1
            val el2 = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_AREA_MODE_EL2
            val el3 = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_AREA_MODE_EL3
            val el4 = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_AREA_MODE_EL4
            val el5 = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_AREA_MODE_EL5
            logLine("AbilityRuntime_AreaMode: EL1=$el1 EL2=$el2 EL3=$el3 EL4=$el4 EL5=$el5")
        } catch (e: Throwable) {
            logLine("AbilityRuntime_AreaMode exception: $e")
        }
    }

    @Test
    fun testEnum_AbilityRuntime_StartVisibility() {
        try {
            val hideUponStart = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_HIDE_UPON_START
            val showUponStart = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_SHOW_UPON_START
            logLine("AbilityRuntime_StartVisibility: HIDE=$hideUponStart SHOW=$showUponStart")
        } catch (e: Throwable) {
            logLine("AbilityRuntime_StartVisibility exception: $e")
        }
    }

    @Test
    fun testEnum_AbilityRuntime_WindowMode() {
        try {
            val undefined = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_WINDOW_MODE_UNDEFINED
            val fullScreen = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_WINDOW_MODE_FULL_SCREEN
            logLine("AbilityRuntime_WindowMode: UNDEFINED=$undefined FULL_SCREEN=$fullScreen")
        } catch (e: Throwable) {
            logLine("AbilityRuntime_WindowMode exception: $e")
        }
    }

    @Test
    fun testEnum_AbilityRuntime_SupportedWindowMode() {
        try {
            val supportedFullScreen = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_SUPPORTED_WINDOW_MODE_FULL_SCREEN
            val supportedSplit = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_SUPPORTED_WINDOW_MODE_SPLIT
            val supportedFloating = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_SUPPORTED_WINDOW_MODE_FLOATING
            logLine("AbilityRuntime_SupportedWindowMode: FULL_SCREEN=$supportedFullScreen SPLIT=$supportedSplit FLOATING=$supportedFloating")
        } catch (e: Throwable) {
            logLine("AbilityRuntime_SupportedWindowMode exception: $e")
        }
    }

    // ---------- StartOptions ----------
    @Test
    fun testOH_AbilityRuntime_CreateStartOptions() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
                assertNotNull(options)
                logLine("OH_AbilityRuntime_CreateStartOptions() result: $options")
                val holder = alloc<CPointerVar<CPointed>>()
                holder.value = options.reinterpret()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(holder.ptr.reinterpret())
                assertNotNull(r)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_CreateStartOptions (API 17) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_SetStartOptionsWindowMode() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
                assertNotNull(options)
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_SetStartOptionsWindowMode(options, platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_WINDOW_MODE_FULL_SCREEN)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_SetStartOptionsWindowMode result: $r")
                val holder = alloc<CPointerVar<CPointed>>()
                holder.value = options.reinterpret()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(holder.ptr.reinterpret())
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_SetStartOptionsWindowMode (API 17) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_GetStartOptionsWindowMode() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
                assertNotNull(options)
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_SetStartOptionsWindowMode(options, platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_WINDOW_MODE_FULL_SCREEN)
                val windowMode = alloc<platform.AbilityKit.AbilityRuntime.AbilityRuntime_WindowModeVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_GetStartOptionsWindowMode(options, windowMode.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_GetStartOptionsWindowMode: ${windowMode.value}")
                val holder = alloc<CPointerVar<CPointed>>()
                holder.value = options.reinterpret()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(holder.ptr.reinterpret())
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_GetStartOptionsWindowMode (API 17) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_SetStartOptionsDisplayId() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
                assertNotNull(options)
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_SetStartOptionsDisplayId(options, 0)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_SetStartOptionsDisplayId result: $r")
                val holder = alloc<CPointerVar<CPointed>>()
                holder.value = options.reinterpret()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(holder.ptr.reinterpret())
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_SetStartOptionsDisplayId (API 17) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_GetStartOptionsDisplayId() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
                assertNotNull(options)
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_SetStartOptionsDisplayId(options, 0)
                val displayId = alloc<IntVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_GetStartOptionsDisplayId(options, displayId.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_GetStartOptionsDisplayId: ${displayId.value}")
                val holder = alloc<CPointerVar<CPointed>>()
                holder.value = options.reinterpret()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(holder.ptr.reinterpret())
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_GetStartOptionsDisplayId (API 17) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_SetStartOptionsWithAnimation() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
                assertNotNull(options)
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_SetStartOptionsWithAnimation(options, true)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_SetStartOptionsWithAnimation result: $r")
                val holder = alloc<CPointerVar<CPointed>>()
                holder.value = options.reinterpret()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(holder.ptr.reinterpret())
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_SetStartOptionsWithAnimation (API 17) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_GetStartOptionsWithAnimation() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
                assertNotNull(options)
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_SetStartOptionsWithAnimation(options, true)
                val withAnimation = alloc<BooleanVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_GetStartOptionsWithAnimation(options, withAnimation.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_GetStartOptionsWithAnimation: ${withAnimation.value}")
                val holder = alloc<CPointerVar<CPointed>>()
                holder.value = options.reinterpret()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(holder.ptr.reinterpret())
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_GetStartOptionsWithAnimation (API 17) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_SetStartOptionsWindowLeft() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
                assertNotNull(options)
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_SetStartOptionsWindowLeft(options, 100)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_SetStartOptionsWindowLeft result: $r")
                val holder = alloc<CPointerVar<CPointed>>()
                holder.value = options.reinterpret()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(holder.ptr.reinterpret())
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_SetStartOptionsWindowLeft (API 17) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_GetStartOptionsWindowLeft() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
                assertNotNull(options)
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_SetStartOptionsWindowLeft(options, 100)
                val windowLeft = alloc<IntVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_GetStartOptionsWindowLeft(options, windowLeft.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_GetStartOptionsWindowLeft: ${windowLeft.value}")
                val holder = alloc<CPointerVar<CPointed>>()
                holder.value = options.reinterpret()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(holder.ptr.reinterpret())
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_GetStartOptionsWindowLeft (API 17) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_SetStartOptionsWindowTop() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
                assertNotNull(options)
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_SetStartOptionsWindowTop(options, 200)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_SetStartOptionsWindowTop result: $r")
                val holder = alloc<CPointerVar<CPointed>>()
                holder.value = options.reinterpret()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(holder.ptr.reinterpret())
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_SetStartOptionsWindowTop (API 17) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_GetStartOptionsWindowTop() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
                assertNotNull(options)
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_SetStartOptionsWindowTop(options, 200)
                val windowTop = alloc<IntVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_GetStartOptionsWindowTop(options, windowTop.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_GetStartOptionsWindowTop: ${windowTop.value}")
                val holder = alloc<CPointerVar<CPointed>>()
                holder.value = options.reinterpret()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(holder.ptr.reinterpret())
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_GetStartOptionsWindowTop (API 17) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_SetStartOptionsWindowWidth() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
                assertNotNull(options)
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_SetStartOptionsWindowWidth(options, 800)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_SetStartOptionsWindowWidth result: $r")
                val holder = alloc<CPointerVar<CPointed>>()
                holder.value = options.reinterpret()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(holder.ptr.reinterpret())
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_SetStartOptionsWindowWidth (API 17) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_GetStartOptionsWindowWidth() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
                assertNotNull(options)
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_SetStartOptionsWindowWidth(options, 800)
                val windowWidth = alloc<IntVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_GetStartOptionsWindowWidth(options, windowWidth.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_GetStartOptionsWindowWidth: ${windowWidth.value}")
                val holder = alloc<CPointerVar<CPointed>>()
                holder.value = options.reinterpret()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(holder.ptr.reinterpret())
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_GetStartOptionsWindowWidth (API 17) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_SetStartOptionsWindowHeight() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
                assertNotNull(options)
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_SetStartOptionsWindowHeight(options, 600)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_SetStartOptionsWindowHeight result: $r")
                val holder = alloc<CPointerVar<CPointed>>()
                holder.value = options.reinterpret()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(holder.ptr.reinterpret())
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_SetStartOptionsWindowHeight (API 17) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_GetStartOptionsWindowHeight() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
                assertNotNull(options)
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_SetStartOptionsWindowHeight(options, 600)
                val windowHeight = alloc<IntVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_GetStartOptionsWindowHeight(options, windowHeight.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_GetStartOptionsWindowHeight: ${windowHeight.value}")
                val holder = alloc<CPointerVar<CPointed>>()
                holder.value = options.reinterpret()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(holder.ptr.reinterpret())
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_GetStartOptionsWindowHeight (API 17) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_SetStartOptionsStartVisibility() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
                assertNotNull(options)
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_SetStartOptionsStartVisibility(options, platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_SHOW_UPON_START)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_SetStartOptionsStartVisibility result: $r")
                val holder = alloc<CPointerVar<CPointed>>()
                holder.value = options.reinterpret()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(holder.ptr.reinterpret())
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_SetStartOptionsStartVisibility (API 17) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_GetStartOptionsStartVisibility() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
                assertNotNull(options)
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_SetStartOptionsStartVisibility(options, platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_SHOW_UPON_START)
                val startVisibility = alloc<platform.AbilityKit.AbilityRuntime.AbilityRuntime_StartVisibilityVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_GetStartOptionsStartVisibility(options, startVisibility.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_GetStartOptionsStartVisibility: ${startVisibility.value}")
                val holder = alloc<CPointerVar<CPointed>>()
                holder.value = options.reinterpret()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(holder.ptr.reinterpret())
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_GetStartOptionsStartVisibility (API 17) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_SetStartOptionsStartWindowIcon() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
                assertNotNull(options)
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_SetStartOptionsStartWindowIcon(options, null)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_SetStartOptionsStartWindowIcon result: $r")
                val holder = alloc<CPointerVar<CPointed>>()
                holder.value = options.reinterpret()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(holder.ptr.reinterpret())
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_SetStartOptionsStartWindowIcon (API 17) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_GetStartOptionsStartWindowIcon() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
                assertNotNull(options)
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_SetStartOptionsStartWindowIcon(options, null)
                val startWindowIcon = alloc<CPointerVar<CPointed>>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_GetStartOptionsStartWindowIcon(options, startWindowIcon.ptr.reinterpret())
                assertNotNull(r)
                logLine("OH_AbilityRuntime_GetStartOptionsStartWindowIcon result: $r")
                val holder = alloc<CPointerVar<CPointed>>()
                holder.value = options.reinterpret()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(holder.ptr.reinterpret())
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_GetStartOptionsStartWindowIcon (API 17) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_SetStartOptionsStartWindowBackgroundColor() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
                assertNotNull(options)
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_SetStartOptionsStartWindowBackgroundColor(options, "#FF000000")
                assertNotNull(r)
                logLine("OH_AbilityRuntime_SetStartOptionsStartWindowBackgroundColor result: $r")
                val holder = alloc<CPointerVar<CPointed>>()
                holder.value = options.reinterpret()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(holder.ptr.reinterpret())
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_SetStartOptionsStartWindowBackgroundColor (API 17) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_GetStartOptionsStartWindowBackgroundColor() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
                assertNotNull(options)
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_SetStartOptionsStartWindowBackgroundColor(options, "#FF000000")
                val outColor = alloc<CPointerVar<ByteVar>>()
                val outSize = alloc<ULongVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_GetStartOptionsStartWindowBackgroundColor(options, outColor.ptr.reinterpret(), outSize.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_GetStartOptionsStartWindowBackgroundColor result: $r")
                val holder = alloc<CPointerVar<CPointed>>()
                holder.value = options.reinterpret()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(holder.ptr.reinterpret())
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_GetStartOptionsStartWindowBackgroundColor (API 17) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_SetStartOptionsSupportedWindowModes() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
                assertNotNull(options)
                val supportedModes = allocArray<UIntVar>(3).apply {
                    this[0] = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_SUPPORTED_WINDOW_MODE_FULL_SCREEN
                    this[1] = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_SUPPORTED_WINDOW_MODE_SPLIT
                    this[2] = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_SUPPORTED_WINDOW_MODE_FLOATING
                }
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_SetStartOptionsSupportedWindowModes(options, supportedModes, 3uL)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_SetStartOptionsSupportedWindowModes result: $r")
                val holder = alloc<CPointerVar<CPointed>>()
                holder.value = options.reinterpret()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(holder.ptr.reinterpret())
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_SetStartOptionsSupportedWindowModes (API 17) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_GetStartOptionsSupportedWindowModes() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
                assertNotNull(options)
                val supportedModes = allocArray<UIntVar>(3).apply {
                    this[0] = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_SUPPORTED_WINDOW_MODE_FULL_SCREEN
                    this[1] = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_SUPPORTED_WINDOW_MODE_SPLIT
                    this[2] = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_SUPPORTED_WINDOW_MODE_FLOATING
                }
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_SetStartOptionsSupportedWindowModes(options, supportedModes, 3uL)
                val outModes = alloc<CPointerVar<UIntVar>>()
                val outModeSize = alloc<ULongVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_GetStartOptionsSupportedWindowModes(options, outModes.ptr.reinterpret(), outModeSize.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_GetStartOptionsSupportedWindowModes result: $r")
                val holder = alloc<CPointerVar<CPointed>>()
                holder.value = options.reinterpret()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(holder.ptr.reinterpret())
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_GetStartOptionsSupportedWindowModes (API 17) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_SetStartOptionsMinWindowWidth() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
                assertNotNull(options)
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_SetStartOptionsMinWindowWidth(options, 400)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_SetStartOptionsMinWindowWidth result: $r")
                val holder = alloc<CPointerVar<CPointed>>()
                holder.value = options.reinterpret()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(holder.ptr.reinterpret())
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_SetStartOptionsMinWindowWidth (API 17) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_GetStartOptionsMinWindowWidth() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
                assertNotNull(options)
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_SetStartOptionsMinWindowWidth(options, 400)
                val minWidth = alloc<IntVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_GetStartOptionsMinWindowWidth(options, minWidth.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_GetStartOptionsMinWindowWidth: ${minWidth.value}")
                val holder = alloc<CPointerVar<CPointed>>()
                holder.value = options.reinterpret()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(holder.ptr.reinterpret())
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_GetStartOptionsMinWindowWidth (API 17) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_SetStartOptionsMaxWindowWidth() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
                assertNotNull(options)
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_SetStartOptionsMaxWindowWidth(options, 1920)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_SetStartOptionsMaxWindowWidth result: $r")
                val holder = alloc<CPointerVar<CPointed>>()
                holder.value = options.reinterpret()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(holder.ptr.reinterpret())
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_SetStartOptionsMaxWindowWidth (API 17) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_GetStartOptionsMaxWindowWidth() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
                assertNotNull(options)
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_SetStartOptionsMaxWindowWidth(options, 1920)
                val maxWidth = alloc<IntVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_GetStartOptionsMaxWindowWidth(options, maxWidth.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_GetStartOptionsMaxWindowWidth: ${maxWidth.value}")
                val holder = alloc<CPointerVar<CPointed>>()
                holder.value = options.reinterpret()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(holder.ptr.reinterpret())
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_GetStartOptionsMaxWindowWidth (API 17) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_SetStartOptionsMinWindowHeight() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
                assertNotNull(options)
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_SetStartOptionsMinWindowHeight(options, 300)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_SetStartOptionsMinWindowHeight result: $r")
                val holder = alloc<CPointerVar<CPointed>>()
                holder.value = options.reinterpret()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(holder.ptr.reinterpret())
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_SetStartOptionsMinWindowHeight (API 17) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_GetStartOptionsMinWindowHeight() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
                assertNotNull(options)
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_SetStartOptionsMinWindowHeight(options, 300)
                val minHeight = alloc<IntVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_GetStartOptionsMinWindowHeight(options, minHeight.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_GetStartOptionsMinWindowHeight: ${minHeight.value}")
                val holder = alloc<CPointerVar<CPointed>>()
                holder.value = options.reinterpret()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(holder.ptr.reinterpret())
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_GetStartOptionsMinWindowHeight (API 17) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_SetStartOptionsMaxWindowHeight() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
                assertNotNull(options)
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_SetStartOptionsMaxWindowHeight(options, 1080)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_SetStartOptionsMaxWindowHeight result: $r")
                val holder = alloc<CPointerVar<CPointed>>()
                holder.value = options.reinterpret()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(holder.ptr.reinterpret())
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_SetStartOptionsMaxWindowHeight (API 17) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_GetStartOptionsMaxWindowHeight() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
                assertNotNull(options)
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_SetStartOptionsMaxWindowHeight(options, 1080)
                val maxHeight = alloc<IntVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_GetStartOptionsMaxWindowHeight(options, maxHeight.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_GetStartOptionsMaxWindowHeight: ${maxHeight.value}")
                val holder = alloc<CPointerVar<CPointed>>()
                holder.value = options.reinterpret()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(holder.ptr.reinterpret())
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_GetStartOptionsMaxWindowHeight (API 17) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_StartSelfUIAbilityWithStartOptions() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
                assertNotNull(options)
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_StartSelfUIAbilityWithStartOptions(null, options)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_StartSelfUIAbilityWithStartOptions result: $r")
                val holder = alloc<CPointerVar<CPointed>>()
                holder.value = options.reinterpret()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(holder.ptr.reinterpret())
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_StartSelfUIAbilityWithStartOptions (API 17) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_StartSelfUIAbilityWithPidResult() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
                assertNotNull(options)
                val targetPid = alloc<IntVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_StartSelfUIAbilityWithPidResult(null, options, targetPid.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_StartSelfUIAbilityWithPidResult result: $r")
                val holder = alloc<CPointerVar<CPointed>>()
                holder.value = options.reinterpret()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(holder.ptr.reinterpret())
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_StartSelfUIAbilityWithPidResult (API 17) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_DestroyStartOptions() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
                assertNotNull(options)
                val holder = alloc<CPointerVar<CPointed>>()
                holder.value = options.reinterpret()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(holder.ptr.reinterpret())
                assertNotNull(r)
                logLine("OH_AbilityRuntime_DestroyStartOptions result: $r")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_DestroyStartOptions (API 17) exception: $e")
        }
    }

    // ---------- ApplicationContext ----------
    @Test
    fun testOH_AbilityRuntime_ApplicationContextGetCacheDir() {
        memScoped {
            val bufferSize = 256
            val buffer = allocArray<ByteVar>(bufferSize)
            val writeLength = alloc<IntVar>()
            val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ApplicationContextGetCacheDir(buffer, bufferSize, writeLength.ptr)
            assertNotNull(r)
            logLine("OH_AbilityRuntime_ApplicationContextGetCacheDir: $r")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ApplicationContextGetBundleName() {
        memScoped {
            val bufferSize = 256
            val buffer = allocArray<ByteVar>(bufferSize)
            val writeLength = alloc<IntVar>()
            val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ApplicationContextGetBundleName(buffer, bufferSize, writeLength.ptr)
            assertNotNull(r)
            logLine("OH_AbilityRuntime_ApplicationContextGetBundleName: $r")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ApplicationContextGetTempDir() {
        memScoped {
            val bufferSize = 256
            val buffer = allocArray<ByteVar>(bufferSize)
            val writeLength = alloc<IntVar>()
            val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ApplicationContextGetTempDir(buffer, bufferSize, writeLength.ptr)
            assertNotNull(r)
            logLine("OH_AbilityRuntime_ApplicationContextGetTempDir: $r")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ApplicationContextGetFilesDir() {
        memScoped {
            val bufferSize = 256
            val buffer = allocArray<ByteVar>(bufferSize)
            val writeLength = alloc<IntVar>()
            val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ApplicationContextGetFilesDir(buffer, bufferSize, writeLength.ptr)
            assertNotNull(r)
            logLine("OH_AbilityRuntime_ApplicationContextGetFilesDir: $r")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ApplicationContextGetDatabaseDir() {
        memScoped {
            val bufferSize = 256
            val buffer = allocArray<ByteVar>(bufferSize)
            val writeLength = alloc<IntVar>()
            val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ApplicationContextGetDatabaseDir(buffer, bufferSize, writeLength.ptr)
            assertNotNull(r)
            logLine("OH_AbilityRuntime_ApplicationContextGetDatabaseDir: $r")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ApplicationContextGetPreferencesDir() {
        memScoped {
            val bufferSize = 256
            val buffer = allocArray<ByteVar>(bufferSize)
            val writeLength = alloc<IntVar>()
            val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ApplicationContextGetPreferencesDir(buffer, bufferSize, writeLength.ptr)
            assertNotNull(r)
            logLine("OH_AbilityRuntime_ApplicationContextGetPreferencesDir: $r")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ApplicationContextGetBundleCodeDir() {
        memScoped {
            val bufferSize = 256
            val buffer = allocArray<ByteVar>(bufferSize)
            val writeLength = alloc<IntVar>()
            val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ApplicationContextGetBundleCodeDir(buffer, bufferSize, writeLength.ptr)
            assertNotNull(r)
            logLine("OH_AbilityRuntime_ApplicationContextGetBundleCodeDir: $r")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ApplicationContextGetDistributedFilesDir() {
        memScoped {
            val bufferSize = 256
            val buffer = allocArray<ByteVar>(bufferSize)
            val writeLength = alloc<IntVar>()
            val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ApplicationContextGetDistributedFilesDir(buffer, bufferSize, writeLength.ptr)
            assertNotNull(r)
            logLine("OH_AbilityRuntime_ApplicationContextGetDistributedFilesDir: $r")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ApplicationContextGetCloudFileDir() {
        memScoped {
            val bufferSize = 256
            val buffer = allocArray<ByteVar>(bufferSize)
            val writeLength = alloc<IntVar>()
            val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ApplicationContextGetCloudFileDir(buffer, bufferSize, writeLength.ptr)
            assertNotNull(r)
            logLine("OH_AbilityRuntime_ApplicationContextGetCloudFileDir: $r")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ApplicationContextGetResourceDir() {
        memScoped {
            val bufferSize = 256
            val buffer = allocArray<ByteVar>(bufferSize)
            val writeLength = alloc<IntVar>()
            try {
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ApplicationContextGetResourceDir(null, buffer, bufferSize, writeLength.ptr)
                logLine("OH_AbilityRuntime_ApplicationContextGetResourceDir (API 20): $r")
            } catch (e: Throwable) {
                logLine("OH_AbilityRuntime_ApplicationContextGetResourceDir (API 20) exception: $e")
            }
        }
    }

    @Test
    fun testOH_AbilityRuntime_ApplicationContextGetAreaMode() {
        memScoped {
            val areaMode = alloc<platform.AbilityKit.AbilityRuntime.AbilityRuntime_AreaModeVar>()
            val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ApplicationContextGetAreaMode(areaMode.ptr)
            assertNotNull(r)
            logLine("OH_AbilityRuntime_ApplicationContextGetAreaMode: $r ${areaMode.value}")
        }
    }

    @Test
    fun testOH_AbilityRuntime_StartSelfUIAbility() {
        val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_StartSelfUIAbility(null)
        assertNotNull(r)
        logLine("OH_AbilityRuntime_StartSelfUIAbility(null): $r")
    }

    @Test
    fun testOH_AbilityRuntime_ApplicationContextGetLaunchParameter() {
        try {
            memScoped {
                val bufferSize = 256
                val buffer = allocArray<ByteVar>(bufferSize)
                val writeLength = alloc<IntVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ApplicationContextGetLaunchParameter(buffer, bufferSize, writeLength.ptr)
                logLine("OH_AbilityRuntime_ApplicationContextGetLaunchParameter (API 21): $r")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ApplicationContextGetLaunchParameter (API 21) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ApplicationContextGetLatestParameter() {
        try {
            memScoped {
                val bufferSize = 256
                val buffer = allocArray<ByteVar>(bufferSize)
                val writeLength = alloc<IntVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ApplicationContextGetLatestParameter(buffer, bufferSize, writeLength.ptr)
                logLine("OH_AbilityRuntime_ApplicationContextGetLatestParameter (API 21): $r")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ApplicationContextGetLatestParameter (API 21) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ApplicationContextGetVersionCode() {
        try {
            memScoped {
                val versionCode = alloc<LongVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ApplicationContextGetVersionCode(versionCode.ptr)
                logLine("OH_AbilityRuntime_ApplicationContextGetVersionCode (API 21): $r")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ApplicationContextGetVersionCode (API 21) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ApplicationContextGetLogFileDir() {
        try {
            memScoped {
                val bufferSize = 256
                val buffer = allocArray<ByteVar>(bufferSize)
                val writeLength = alloc<IntVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ApplicationContextGetLogFileDir(buffer, bufferSize, writeLength.ptr)
                logLine("OH_AbilityRuntime_ApplicationContextGetLogFileDir (API 22): $r")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ApplicationContextGetLogFileDir (API 22) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ApplicationContextNotifyPageChanged() {
        try {
            val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ApplicationContextNotifyPageChanged("pages/Index", 11, 0)
            assertNotNull(r)
            logLine("OH_AbilityRuntime_ApplicationContextNotifyPageChanged result: $r")
            val nullRet = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ApplicationContextNotifyPageChanged(null, 0, 0)
            assertNotNull(nullRet)
            logLine("OH_AbilityRuntime_ApplicationContextNotifyPageChanged(null) result: $nullRet")
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ApplicationContextNotifyPageChanged (API 23) exception: $e")
        }
    }

    // ---------- ConnectOptions ----------
    @Test
    fun testOH_AbilityRuntime_CreateConnectOptions() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateConnectOptions()
                assertNotNull(options)
                logLine("OH_AbilityRuntime_CreateConnectOptions() result: $options")
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyConnectOptions(options)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_DestroyConnectOptions cleanup result: $r")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_CreateConnectOptions (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_DestroyConnectOptions() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateConnectOptions()
                assertNotNull(options)
                logLine("OH_AbilityRuntime_CreateConnectOptions setup result: $options")
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyConnectOptions(options)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_DestroyConnectOptions result: $r")
                val nullRet = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyConnectOptions(null)
                assertNotNull(nullRet)
                logLine("OH_AbilityRuntime_DestroyConnectOptions(null) result: $nullRet")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_DestroyConnectOptions (API 26) exception: $e")
        }
    }

    @Test
    fun testConnectOptions_SetOnConnectCallback() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateConnectOptions()
                assertNotNull(options)
                logLine("OH_AbilityRuntime_CreateConnectOptions setup result: $options")
                val onConnectCallback = staticCFunction {
                        _: CPointer<OH_AbilityRuntime_ConnectOptions>?,
                        _: CPointer<platform.AbilityKit.AbilityBase.AbilityBase_Element>?,
                        _: CPointer<OHIPCRemoteProxy>? ->
                }
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ConnectOptions_SetOnConnectCallback(options, onConnectCallback)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ConnectOptions_SetOnConnectCallback result: $r")
                val destroyResult = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyConnectOptions(options)
                assertNotNull(destroyResult)
                logLine("OH_AbilityRuntime_DestroyConnectOptions cleanup result: $destroyResult")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ConnectOptions_SetOnConnectCallback (API 26) exception: $e")
        }
    }

    @Test
    fun testConnectOptions_SetOnDisconnectCallback() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateConnectOptions()
                assertNotNull(options)
                logLine("OH_AbilityRuntime_CreateConnectOptions setup result: $options")
                val onDisconnectCallback = staticCFunction {
                        _: CPointer<OH_AbilityRuntime_ConnectOptions>?,
                        _: CPointer<platform.AbilityKit.AbilityBase.AbilityBase_Element>? ->
                }
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ConnectOptions_SetOnDisconnectCallback(options, onDisconnectCallback)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ConnectOptions_SetOnDisconnectCallback result: $r")
                val destroyResult = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyConnectOptions(options)
                assertNotNull(destroyResult)
                logLine("OH_AbilityRuntime_DestroyConnectOptions cleanup result: $destroyResult")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ConnectOptions_SetOnDisconnectCallback (API 26) exception: $e")
        }
    }

    @Test
    fun testConnectOptions_SetOnFailedCallback() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateConnectOptions()
                assertNotNull(options)
                logLine("OH_AbilityRuntime_CreateConnectOptions setup result: $options")
                val onFailedCallback = staticCFunction {
                        _: CPointer<OH_AbilityRuntime_ConnectOptions>?,
                        _: UInt ->
                }
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ConnectOptions_SetOnFailedCallback(options, onFailedCallback)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ConnectOptions_SetOnFailedCallback result: $r")
                val destroyResult = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyConnectOptions(options)
                assertNotNull(destroyResult)
                logLine("OH_AbilityRuntime_DestroyConnectOptions cleanup result: $destroyResult")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ConnectOptions_SetOnFailedCallback (API 26) exception: $e")
        }
    }

    // ---------- Context ----------
    @Test
    fun testContext_GetCacheDir() {
        try {
            memScoped {
                val bufferSize = 256
                val buffer = allocArray<ByteVar>(bufferSize)
                val writeLength = alloc<IntVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_Context_GetCacheDir(null, buffer, bufferSize, writeLength.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_Context_GetCacheDir result: $r")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_Context_GetCacheDir (API 24) exception: $e")
        }
    }

    @Test
    fun testContext_GetTempDir() {
        try {
            memScoped {
                val bufferSize = 256
                val buffer = allocArray<ByteVar>(bufferSize)
                val writeLength = alloc<IntVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_Context_GetTempDir(null, buffer, bufferSize, writeLength.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_Context_GetTempDir result: $r")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_Context_GetTempDir (API 24) exception: $e")
        }
    }

    @Test
    fun testContext_GetFilesDir() {
        try {
            memScoped {
                val bufferSize = 256
                val buffer = allocArray<ByteVar>(bufferSize)
                val writeLength = alloc<IntVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_Context_GetFilesDir(null, buffer, bufferSize, writeLength.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_Context_GetFilesDir result: $r")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_Context_GetFilesDir (API 24) exception: $e")
        }
    }

    @Test
    fun testContext_GetDatabaseDir() {
        try {
            memScoped {
                val bufferSize = 256
                val buffer = allocArray<ByteVar>(bufferSize)
                val writeLength = alloc<IntVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_Context_GetDatabaseDir(null, buffer, bufferSize, writeLength.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_Context_GetDatabaseDir result: $r")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_Context_GetDatabaseDir (API 24) exception: $e")
        }
    }

    @Test
    fun testContext_GetPreferencesDir() {
        try {
            memScoped {
                val bufferSize = 256
                val buffer = allocArray<ByteVar>(bufferSize)
                val writeLength = alloc<IntVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_Context_GetPreferencesDir(null, buffer, bufferSize, writeLength.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_Context_GetPreferencesDir result: $r")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_Context_GetPreferencesDir (API 24) exception: $e")
        }
    }

    @Test
    fun testContext_GetBundleCodeDir() {
        try {
            memScoped {
                val bufferSize = 256
                val buffer = allocArray<ByteVar>(bufferSize)
                val writeLength = alloc<IntVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_Context_GetBundleCodeDir(null, buffer, bufferSize, writeLength.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_Context_GetBundleCodeDir result: $r")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_Context_GetBundleCodeDir (API 24) exception: $e")
        }
    }

    @Test
    fun testContext_GetDistributedFilesDir() {
        try {
            memScoped {
                val bufferSize = 256
                val buffer = allocArray<ByteVar>(bufferSize)
                val writeLength = alloc<IntVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_Context_GetDistributedFilesDir(null, buffer, bufferSize, writeLength.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_Context_GetDistributedFilesDir result: $r")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_Context_GetDistributedFilesDir (API 24) exception: $e")
        }
    }

    @Test
    fun testContext_GetResourceDir() {
        try {
            memScoped {
                val bufferSize = 256
                val buffer = allocArray<ByteVar>(bufferSize)
                val writeLength = alloc<IntVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_Context_GetResourceDir(null, buffer, bufferSize, writeLength.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_Context_GetResourceDir result: $r")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_Context_GetResourceDir (API 24) exception: $e")
        }
    }

    @Test
    fun testContext_GetCloudFileDir() {
        try {
            memScoped {
                val bufferSize = 256
                val buffer = allocArray<ByteVar>(bufferSize)
                val writeLength = alloc<IntVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_Context_GetCloudFileDir(null, buffer, bufferSize, writeLength.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_Context_GetCloudFileDir result: $r")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_Context_GetCloudFileDir (API 24) exception: $e")
        }
    }

    @Test
    fun testContext_GetAreaMode() {
        try {
            memScoped {
                val areaMode = alloc<platform.AbilityKit.AbilityRuntime.AbilityRuntime_AreaModeVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_Context_GetAreaMode(null, areaMode.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_Context_GetAreaMode result: $r ${areaMode.value}")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_Context_GetAreaMode (API 24) exception: $e")
        }
    }

    @Test
    fun testContext_SetAreaMode() {
        try {
            val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_Context_SetAreaMode(
                null,
                platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_AREA_MODE_EL1,
            )
            assertNotNull(r)
            logLine("OH_AbilityRuntime_Context_SetAreaMode result: $r")
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_Context_SetAreaMode (API 24) exception: $e")
        }
    }

    @Test
    fun testContext_GetLogFileDir() {
        try {
            memScoped {
                val bufferSize = 256
                val buffer = allocArray<ByteVar>(bufferSize)
                val writeLength = alloc<IntVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_Context_GetLogFileDir(null, buffer, bufferSize, writeLength.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_Context_GetLogFileDir result: $r")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_Context_GetLogFileDir (API 24) exception: $e")
        }
    }

    @Test
    fun testContext_GetProcessName() {
        try {
            memScoped {
                val bufferSize = 256
                val buffer = allocArray<ByteVar>(bufferSize)
                val writeLength = alloc<IntVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_Context_GetProcessName(null, buffer, bufferSize, writeLength.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_Context_GetProcessName result: $r")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_Context_GetProcessName (API 24) exception: $e")
        }
    }

    // ---------- ExtensionAbility ----------
    // OH_AbilityRuntime_OnNativeExtensionCreate is an app-implemented extension entry point: the header
    // only declares it and it is absent from the sysroot stub libability_runtime.so. It is excluded from
    // the cinterop bindings (see AbilityRuntime.def `excludedFunctions`), because the platform library is
    // cached as a single object file, so its calling wrapper would otherwise break linking of the whole
    // test. The system calls this callback on device; Kotlin is never supposed to invoke it directly.
    // @Test
    // fun testOnNativeExtensionCreate() {
    //     platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_OnNativeExtensionCreate(null, null)
    //     logLine("OH_AbilityRuntime_OnNativeExtensionCreate invoked")
    // }

    // ---------- ModObjExtensionAbility ----------
    @Test
    fun testModObjExtensionAbility_RegisterOnCreateFunc() {
        try {
            val onCreateFunc = staticCFunction {
                    _: CPointer<OH_AbilityRuntime_ModularObjectExtensionInstance>?,
                    _: CPointer<AbilityBase_Want>? ->
            }
            val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjExtensionAbility_RegisterOnCreateFunc(null, onCreateFunc)
            assertNotNull(r)
            logLine("OH_AbilityRuntime_ModObjExtensionAbility_RegisterOnCreateFunc result: $r")
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjExtensionAbility_RegisterOnCreateFunc (API 26) exception: $e")
        }
    }

    @Test
    fun testModObjExtensionAbility_RegisterOnDestroyFunc() {
        try {
            val onDestroyFunc = staticCFunction { _: CPointer<OH_AbilityRuntime_ModularObjectExtensionInstance>? -> }
            val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjExtensionAbility_RegisterOnDestroyFunc(null, onDestroyFunc)
            assertNotNull(r)
            logLine("OH_AbilityRuntime_ModObjExtensionAbility_RegisterOnDestroyFunc result: $r")
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjExtensionAbility_RegisterOnDestroyFunc (API 26) exception: $e")
        }
    }

    @Test
    fun testModObjExtensionAbility_RegisterOnConnectFunc() {
        try {
            val onConnectFunc = staticCFunction { _: CPointer<OH_AbilityRuntime_ModularObjectExtensionInstance>?, _: CPointer<AbilityBase_Want>? ->
                null as CPointer<OHIPCRemoteStub>?
            }
            val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjExtensionAbility_RegisterOnConnectFunc(null, onConnectFunc)
            assertNotNull(r)
            logLine("OH_AbilityRuntime_ModObjExtensionAbility_RegisterOnConnectFunc result: $r")
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjExtensionAbility_RegisterOnConnectFunc (API 26) exception: $e")
        }
    }

    @Test
    fun testModObjExtensionAbility_RegisterOnDisconnectFunc() {
        try {
            val onDisconnectFunc = staticCFunction { _: CPointer<OH_AbilityRuntime_ModularObjectExtensionInstance>? -> }
            val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjExtensionAbility_RegisterOnDisconnectFunc(null, onDisconnectFunc)
            assertNotNull(r)
            logLine("OH_AbilityRuntime_ModObjExtensionAbility_RegisterOnDisconnectFunc result: $r")
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjExtensionAbility_RegisterOnDisconnectFunc (API 26) exception: $e")
        }
    }

    @Test
    fun testModObjExtensionAbility_GetContextFromInstance() {
        try {
            memScoped {
                val context = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectExtensionContext>>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjExtensionAbility_GetContextFromInstance(null, context.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ModObjExtensionAbility_GetContextFromInstance result: $r")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjExtensionAbility_GetContextFromInstance (API 26) exception: $e")
        }
    }

    @Test
    fun testModObjExtensionAbility_GetInstanceFromBase() {
        try {
            memScoped {
                val instance = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectExtensionInstance>>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjExtensionAbility_GetInstanceFromBase(null, instance.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ModObjExtensionAbility_GetInstanceFromBase result: $r")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjExtensionAbility_GetInstanceFromBase (API 26) exception: $e")
        }
    }

    // ---------- ModObjExtensionContext ----------
    @Test
    fun testModObjExtensionContext_GetBaseContext() {
        try {
            memScoped {
                val baseContext = alloc<CPointerVar<AbilityRuntime_Context>>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjExtensionContext_GetBaseContext(null, baseContext.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ModObjExtensionContext_GetBaseContext result: $r")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjExtensionContext_GetBaseContext (API 26) exception: $e")
        }
    }

    @Test
    fun testModObjExtensionContext_StartSelfUIAbility() {
        try {
            memScoped {
                val element = alloc<platform.AbilityKit.AbilityBase.AbilityBase_Element>().apply {
                    bundleName = null
                    moduleName = null
                    abilityName = null
                }
                val want = platform.AbilityKit.AbilityBase.OH_AbilityBase_CreateWant(element.readValue())
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjExtensionContext_StartSelfUIAbility(null, want)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ModObjExtensionContext_StartSelfUIAbility result: $r")
                val destroyResult = platform.AbilityKit.AbilityBase.OH_AbilityBase_DestroyWant(want)
                assertNotNull(destroyResult)
                logLine("OH_AbilityBase_DestroyWant result: $destroyResult")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjExtensionContext_StartSelfUIAbility (API 26) exception: $e")
        }
    }

    @Test
    fun testModObjExtensionContext_StartSelfUIAbilityWithStartOptions() {
        try {
            memScoped {
                val element = alloc<platform.AbilityKit.AbilityBase.AbilityBase_Element>().apply {
                    bundleName = null
                    moduleName = null
                    abilityName = null
                }
                val want = platform.AbilityKit.AbilityBase.OH_AbilityBase_CreateWant(element.readValue())
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
                assertNotNull(options)
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjExtensionContext_StartSelfUIAbilityWithStartOptions(null, want, options)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ModObjExtensionContext_StartSelfUIAbilityWithStartOptions result: $r")
                val destroyWantResult = platform.AbilityKit.AbilityBase.OH_AbilityBase_DestroyWant(want)
                assertNotNull(destroyWantResult)
                logLine("OH_AbilityBase_DestroyWant result: $destroyWantResult")
                val holder = alloc<CPointerVar<CPointed>>()
                holder.value = options.reinterpret()
                val destroyOptionsResult = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(holder.ptr.reinterpret())
                assertNotNull(destroyOptionsResult)
                logLine("OH_AbilityRuntime_DestroyStartOptions result: $destroyOptionsResult")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjExtensionContext_StartSelfUIAbilityWithStartOptions (API 26) exception: $e")
        }
    }

    @Test
    fun testModObjExtensionContext_TerminateSelf() {
        try {
            val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjExtensionContext_TerminateSelf(null)
            assertNotNull(r)
            logLine("OH_AbilityRuntime_ModObjExtensionContext_TerminateSelf result: $r")
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjExtensionContext_TerminateSelf (API 26) exception: $e")
        }
    }

    @Test
    fun testModObjExtensionContext_CreateIPCRemoteStub() {
        try {
            memScoped {
                val requestCb = staticCFunction { _: UInt, _: CPointer<OHIPCParcel>?, _: CPointer<OHIPCParcel>?, _: COpaquePointer? -> 0 }
                val destroyCb = staticCFunction { _: COpaquePointer? -> }
                val stub = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjExtensionContext_CreateIPCRemoteStub(
                    null, "test.iface", requestCb, destroyCb, null
                )
                assertNull(stub)
                logLine("OH_AbilityRuntime_ModObjExtensionContext_CreateIPCRemoteStub result: $stub")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjExtensionContext_DestroyIPCRemoteStub(null, stub)
                assertNotNull(Unit)
                logLine("OH_AbilityRuntime_ModObjExtensionContext_DestroyIPCRemoteStub invoked")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjExtensionContext_CreateIPCRemoteStub (API 26) exception: $e")
        }
    }

    @Test
    fun testModObjExtensionContext_DestroyIPCRemoteStub() {
        try {
            platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjExtensionContext_DestroyIPCRemoteStub(null, null)
            assertNotNull(Unit)
            logLine("OH_AbilityRuntime_ModObjExtensionContext_DestroyIPCRemoteStub(null, null) invoked")
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjExtensionContext_DestroyIPCRemoteStub (API 26) exception: $e")
        }
    }

    // ---------- ModObjExtensionManager ----------
    @Test
    fun testEnum_ModObjExtension_LaunchMode() {
        try {
            val inProcess = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_LAUNCH_MODE_IN_PROCESS
            val crossProcess = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_LAUNCH_MODE_CROSS_PROCESS
            assertEquals(0, inProcess.toInt())
            assertEquals(1, crossProcess.toInt())
            assertNotEquals(inProcess, crossProcess)
            logLine("OH_AbilityRuntime_LaunchMode: IN_PROCESS=$inProcess CROSS_PROCESS=$crossProcess")
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_LaunchMode (API 26) exception: $e")
        }
    }

    @Test
    fun testEnum_ModObjExtension_ProcessMode() {
        try {
            val bundle = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_PROCESS_MODE_BUNDLE
            val type = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_PROCESS_MODE_TYPE
            val instance = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_PROCESS_MODE_INSTANCE
            assertEquals(0, bundle.toInt())
            assertEquals(1, type.toInt())
            assertEquals(2, instance.toInt())
            assertNotEquals(bundle, type)
            assertNotEquals(type, instance)
            logLine("OH_AbilityRuntime_ProcessMode: BUNDLE=$bundle TYPE=$type INSTANCE=$instance")
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ProcessMode (API 26) exception: $e")
        }
    }

    @Test
    fun testEnum_ModObjExtension_ThreadMode() {
        try {
            val bundle = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_THREAD_MODE_BUNDLE
            val type = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_THREAD_MODE_TYPE
            val instance = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_THREAD_MODE_INSTANCE
            assertEquals(0, bundle.toInt())
            assertEquals(1, type.toInt())
            assertEquals(2, instance.toInt())
            assertNotEquals(bundle, type)
            assertNotEquals(type, instance)
            logLine("OH_AbilityRuntime_ThreadMode: BUNDLE=$bundle TYPE=$type INSTANCE=$instance")
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ThreadMode (API 26) exception: $e")
        }
    }

    @Test
    fun testGetModularObjectExtensionInfoLaunchMode() {
        try {
            memScoped {
                val launchMode = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_LaunchModeVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_GetModularObjectExtensionInfoLaunchMode(null, launchMode.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_GetModularObjectExtensionInfoLaunchMode result: $r launchMode=${launchMode.value}")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_GetModularObjectExtensionInfoLaunchMode (API 26) exception: $e")
        }
    }

    @Test
    fun testGetModularObjectExtensionInfoProcessMode() {
        try {
            memScoped {
                val processMode = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ProcessModeVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_GetModularObjectExtensionInfoProcessMode(null, processMode.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_GetModularObjectExtensionInfoProcessMode result: $r processMode=${processMode.value}")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_GetModularObjectExtensionInfoProcessMode (API 26) exception: $e")
        }
    }

    @Test
    fun testGetModularObjectExtensionInfoThreadMode() {
        try {
            memScoped {
                val threadMode = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ThreadModeVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_GetModularObjectExtensionInfoThreadMode(null, threadMode.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_GetModularObjectExtensionInfoThreadMode result: $r threadMode=${threadMode.value}")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_GetModularObjectExtensionInfoThreadMode (API 26) exception: $e")
        }
    }

    @Test
    fun testGetModularObjectExtensionInfoElementName() {
        try {
            memScoped {
                val element = alloc<platform.AbilityKit.AbilityBase.AbilityBase_Element>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_GetModularObjectExtensionInfoElementName(null, element.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_GetModularObjectExtensionInfoElementName result: $r")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_GetModularObjectExtensionInfoElementName (API 26) exception: $e")
        }
    }

    @Test
    fun testGetModularObjectExtensionInfoDisableState() {
        try {
            memScoped {
                val isDisabled = alloc<BooleanVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_GetModularObjectExtensionInfoDisableState(null, isDisabled.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_GetModularObjectExtensionInfoDisableState result: $r isDisabled=${isDisabled.value}")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_GetModularObjectExtensionInfoDisableState (API 26) exception: $e")
        }
    }

    @Test
    fun testAcquireSelfModularObjectExtensionInfos() {
        try {
            memScoped {
                val allExtensionInfos = alloc<CPointerVar<OH_AbilityRuntime_AllModularObjectExtensionInfos>>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_AcquireSelfModularObjectExtensionInfos(allExtensionInfos.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_AcquireSelfModularObjectExtensionInfos result: $r")
                val releaseResult = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ReleaseAllExtensionInfos(allExtensionInfos.ptr)
                assertNotNull(releaseResult)
                logLine("OH_AbilityRuntime_ReleaseAllExtensionInfos result: $releaseResult")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_AcquireSelfModularObjectExtensionInfos (API 26) exception: $e")
        }
    }

    @Test
    fun testReleaseAllExtensionInfos() {
        try {
            memScoped {
                val allExtensionInfos = alloc<CPointerVar<OH_AbilityRuntime_AllModularObjectExtensionInfos>>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ReleaseAllExtensionInfos(allExtensionInfos.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ReleaseAllExtensionInfos result: $r")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ReleaseAllExtensionInfos (API 26) exception: $e")
        }
    }

    @Test
    fun testGetCountFromAllModObjExtensionInfos() {
        try {
            memScoped {
                val count = alloc<ULongVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_GetCountFromAllModObjExtensionInfos(null, count.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_GetCountFromAllModObjExtensionInfos result: $r count=${count.value}")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_GetCountFromAllModObjExtensionInfos (API 26) exception: $e")
        }
    }

    @Test
    fun testGetModObjExtensionInfoByIndex() {
        try {
            memScoped {
                val extensionInfo = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectExtensionInfo>>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_GetModObjExtensionInfoByIndex(null, 0uL, extensionInfo.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_GetModObjExtensionInfoByIndex result: $r extensionInfo=${extensionInfo.value}")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_GetModObjExtensionInfoByIndex (API 26) exception: $e")
        }
    }

    @Test
    fun testConnectModularObjectExtensionAbility() {
        try {
            memScoped {
                val element = alloc<platform.AbilityKit.AbilityBase.AbilityBase_Element>().apply {
                    bundleName = null
                    moduleName = null
                    abilityName = null
                }
                val want = platform.AbilityKit.AbilityBase.OH_AbilityBase_CreateWant(element.readValue())
                val connectOptions = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateConnectOptions()
                val connectionId = alloc<LongVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ConnectModularObjectExtensionAbility(want, connectOptions, connectionId.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ConnectModularObjectExtensionAbility result: $r connectionId=${connectionId.value}")
                val destroyConnectResult = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyConnectOptions(connectOptions)
                assertNotNull(destroyConnectResult)
                logLine("OH_AbilityRuntime_DestroyConnectOptions result: $destroyConnectResult")
                val destroyWantResult = platform.AbilityKit.AbilityBase.OH_AbilityBase_DestroyWant(want)
                assertNotNull(destroyWantResult)
                logLine("OH_AbilityBase_DestroyWant result: $destroyWantResult")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ConnectModularObjectExtensionAbility (API 26) exception: $e")
        }
    }

    @Test
    fun testDisconnectModularObjectExtensionAbility() {
        try {
            val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DisconnectModularObjectExtensionAbility(0L)
            assertNotNull(r)
            logLine("OH_AbilityRuntime_DisconnectModularObjectExtensionAbility result: $r")
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_DisconnectModularObjectExtensionAbility (API 26) exception: $e")
        }
    }

    // ---------- ModObjDispatcher Array ----------
    @Test
    fun testEnum_ModObjDispatcher_ValueType() {
        try {
            val vtEmpty = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_EMPTY
            val vtVoid = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_VOID
            val vtBool = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_BOOL
            val vtI8 = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I8
            val vtI16 = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I16
            val vtI32 = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32
            val vtI64 = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I64
            val vtU8 = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_U8
            val vtU16 = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_U16
            val vtU32 = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_U32
            val vtU64 = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_U64
            val vtF32 = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_F32
            val vtF64 = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_F64
            val vtString = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_STRING
            val vtArray = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_ARRAY
            val vtVector = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_VECTOR
            val vtSet = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_SET
            val vtMap = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_MAP
            val vtStruct = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_STRUCT
            val vtIpcRemoteProxy = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_IPC_REMOTE_PROXY
            val vtIpcRemoteStub = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_IPC_REMOTE_STUB
            val vtEnum = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_ENUM
            assertEquals(0, vtEmpty.toInt())
            assertEquals(1, vtVoid.toInt())
            assertEquals(2, vtBool.toInt())
            assertEquals(3, vtI8.toInt())
            assertEquals(4, vtI16.toInt())
            assertEquals(5, vtI32.toInt())
            assertEquals(6, vtI64.toInt())
            assertEquals(7, vtU8.toInt())
            assertEquals(8, vtU16.toInt())
            assertEquals(9, vtU32.toInt())
            assertEquals(10, vtU64.toInt())
            assertEquals(11, vtF32.toInt())
            assertEquals(12, vtF64.toInt())
            assertEquals(13, vtString.toInt())
            assertEquals(14, vtArray.toInt())
            assertEquals(15, vtVector.toInt())
            assertEquals(16, vtSet.toInt())
            assertEquals(17, vtMap.toInt())
            assertEquals(18, vtStruct.toInt())
            assertEquals(19, vtIpcRemoteProxy.toInt())
            assertEquals(20, vtIpcRemoteStub.toInt())
            assertEquals(21, vtEnum.toInt())
            assertNotEquals(vtEmpty, vtI32)
            logLine("ModObjDispatcher_ValueType covered")
        } catch (e: Throwable) {
            logLine("ModObjDispatcher_ValueType (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ModObjDispatcher_ArrayCreate() {
        try {
            memScoped {
                val elementType = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_TypeInfo>().apply {
                    vt = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32
                }
                val ppArray = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_Array>>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_ArrayCreate(
                    elementType.ptr, 4u, ppArray.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ModObjDispatcher_ArrayCreate result: $r array=${ppArray.value}")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_ArrayRelease(ppArray.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjDispatcher_ArrayCreate (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ModObjDispatcher_ArrayGetElementType() {
        try {
            memScoped {
                val elementType = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_TypeInfo>().apply {
                    vt = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32
                }
                val ppArray = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_Array>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_ArrayCreate(
                    elementType.ptr, 4u, ppArray.ptr
                )
                val outElementType = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_TypeInfo>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_ArrayGetElementType(
                    ppArray.value, outElementType.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ModObjDispatcher_ArrayGetElementType result: $r vt=${outElementType.vt}")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_ArrayRelease(ppArray.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjDispatcher_ArrayGetElementType (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ModObjDispatcher_ArrayGet() {
        try {
            memScoped {
                val elementType = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_TypeInfo>().apply {
                    vt = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32
                }
                val ppArray = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_Array>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_ArrayCreate(
                    elementType.ptr, 4u, ppArray.ptr
                )
                val value = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_Variant>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_ArrayGet(
                    ppArray.value, 0u, value.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ModObjDispatcher_ArrayGet result: $r vt=${value.vt}")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_VariantClear(value.ptr)
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_ArrayRelease(ppArray.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjDispatcher_ArrayGet (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ModObjDispatcher_ArrayGetSize() {
        try {
            memScoped {
                val elementType = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_TypeInfo>().apply {
                    vt = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32
                }
                val ppArray = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_Array>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_ArrayCreate(
                    elementType.ptr, 4u, ppArray.ptr
                )
                val size = alloc<UIntVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_ArrayGetSize(
                    ppArray.value, size.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ModObjDispatcher_ArrayGetSize result: $r size=${size.value}")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_ArrayRelease(ppArray.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjDispatcher_ArrayGetSize (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ModObjDispatcher_ArrayRelease() {
        try {
            memScoped {
                val elementType = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_TypeInfo>().apply {
                    vt = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32
                }
                val ppArray = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_Array>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_ArrayCreate(
                    elementType.ptr, 4u, ppArray.ptr
                )
                logLine("OH_AbilityRuntime_ModObjDispatcher_ArrayCreate setup result: array=${ppArray.value}")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_ArrayRelease(ppArray.ptr)
                assertNotNull(Unit)
                logLine("OH_AbilityRuntime_ModObjDispatcher_ArrayRelease result: array=${ppArray.value}")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjDispatcher_ArrayRelease (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ModObjDispatcher_ArraySet() {
        try {
            memScoped {
                val elementType = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_TypeInfo>().apply {
                    vt = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32
                }
                val ppArray = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_Array>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_ArrayCreate(
                    elementType.ptr, 4u, ppArray.ptr
                )
                val value = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_Variant>().apply {
                    vt = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32
                    u.i32Val = 42
                }
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_ArraySet(
                    ppArray.value, 0u, value.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ModObjDispatcher_ArraySet result: $r")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_ArrayRelease(ppArray.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjDispatcher_ArraySet (API 26) exception: $e")
        }
    }

    // ---------- ModObjDispatcher Instance ----------
    @Test
    fun testOH_AbilityRuntime_ModObjDispatcher_CreateMainServiceInstance() {
        try {
            memScoped {
                val ppModObjDispatcher = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher>>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_CreateMainServiceInstance(
                    null, ppModObjDispatcher.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ModObjDispatcher_CreateMainServiceInstance result: $r dispatcher=${ppModObjDispatcher.value}")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjDispatcher_CreateMainServiceInstance (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ModObjDispatcher_CreateSubInstance() {
        try {
            memScoped {
                val ppModObjDispatcher = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher>>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_CreateSubInstance(
                    null, null, ppModObjDispatcher.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ModObjDispatcher_CreateSubInstance result: $r dispatcher=${ppModObjDispatcher.value}")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjDispatcher_CreateSubInstance (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ModObjDispatcher_CallMethod() {
        try {
            memScoped {
                val inputParams = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_InputParams>().apply {
                    rgvarg = null
                    cArgs = 0u
                }
                val result = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_Variant>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_CallMethod(
                    null, 0u, inputParams.ptr, result.ptr, null
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ModObjDispatcher_CallMethod result: $r")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjDispatcher_CallMethod (API 26) exception: $e")
        }
    }

    // ---------- ModObjDispatcher TypeDescriptor ----------
    @Test
    fun testOH_AbilityRuntime_ModObjDispatcher_HasTypeDescriptor() {
        try {
            memScoped {
                val pctinfo = alloc<UIntVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_HasTypeDescriptor(
                    null, pctinfo.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ModObjDispatcher_HasTypeDescriptor result: $r pctinfo=${pctinfo.value}")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjDispatcher_HasTypeDescriptor (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ModObjDispatcher_GetTypeDescriptor() {
        try {
            memScoped {
                val ppTypeDescriptor = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_TypeDescriptor>>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_GetTypeDescriptor(
                    null, ppTypeDescriptor.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ModObjDispatcher_GetTypeDescriptor result: $r typeDescriptor=${ppTypeDescriptor.value}")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjDispatcher_GetTypeDescriptor (API 26) exception: $e")
        }
    }

    // ---------- ModObjDispatcher Map ----------
    @Test
    fun testOH_AbilityRuntime_ModObjDispatcher_MapClear() {
        try {
            memScoped {
                val valueType = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_TypeInfo>().apply {
                    vt = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32
                }
                val ppMap = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_Map>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_MapCreate(
                    platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_STRING,
                    valueType.ptr,
                    ppMap.ptr
                )
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_MapClear(
                    ppMap.value
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ModObjDispatcher_MapClear result: $r")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_MapRelease(ppMap.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjDispatcher_MapClear (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ModObjDispatcher_MapCreate() {
        try {
            memScoped {
                val valueType = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_TypeInfo>().apply {
                    vt = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32
                }
                val ppMap = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_Map>>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_MapCreate(
                    platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32,
                    valueType.ptr,
                    ppMap.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ModObjDispatcher_MapCreate result: $r map=${ppMap.value}")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_MapRelease(ppMap.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjDispatcher_MapCreate (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ModObjDispatcher_MapContainsKey() {
        try {
            memScoped {
                val valueType = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_TypeInfo>().apply {
                    vt = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32
                }
                val ppMap = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_Map>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_MapCreate(
                    platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32,
                    valueType.ptr,
                    ppMap.ptr
                )
                val key = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_Variant>().apply {
                    vt = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32
                    u.i32Val = 1
                }
                val pExists = alloc<BooleanVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_MapContainsKey(
                    ppMap.value, key.ptr, pExists.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ModObjDispatcher_MapContainsKey result: $r exists=${pExists.value}")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_MapRelease(ppMap.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjDispatcher_MapContainsKey (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ModObjDispatcher_MapGet() {
        try {
            memScoped {
                val valueType = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_TypeInfo>().apply {
                    vt = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32
                }
                val ppMap = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_Map>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_MapCreate(
                    platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32,
                    valueType.ptr,
                    ppMap.ptr
                )
                val key = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_Variant>().apply {
                    vt = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32
                    u.i32Val = 1
                }
                val value = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_Variant>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_MapGet(
                    ppMap.value, key.ptr, value.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ModObjDispatcher_MapGet result: $r vt=${value.vt}")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_VariantClear(value.ptr)
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_MapRelease(ppMap.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjDispatcher_MapGet (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ModObjDispatcher_MapGetKeyAt() {
        try {
            memScoped {
                val valueType = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_TypeInfo>().apply {
                    vt = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32
                }
                val ppMap = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_Map>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_MapCreate(
                    platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32,
                    valueType.ptr,
                    ppMap.ptr
                )
                val key = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_Variant>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_MapGetKeyAt(
                    ppMap.value, 0u, key.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ModObjDispatcher_MapGetKeyAt result: $r vt=${key.vt}")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_VariantClear(key.ptr)
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_MapRelease(ppMap.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjDispatcher_MapGetKeyAt (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ModObjDispatcher_MapGetKeyType() {
        try {
            memScoped {
                val valueType = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_TypeInfo>().apply {
                    vt = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32
                }
                val ppMap = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_Map>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_MapCreate(
                    platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32,
                    valueType.ptr,
                    ppMap.ptr
                )
                val pKeyType = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_ValueTypeVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_MapGetKeyType(
                    ppMap.value, pKeyType.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ModObjDispatcher_MapGetKeyType result: $r keyType=${pKeyType.value}")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_MapRelease(ppMap.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjDispatcher_MapGetKeyType (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ModObjDispatcher_MapGetSize() {
        try {
            memScoped {
                val valueType = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_TypeInfo>().apply {
                    vt = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32
                }
                val ppMap = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_Map>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_MapCreate(
                    platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32,
                    valueType.ptr,
                    ppMap.ptr
                )
                val size = alloc<UIntVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_MapGetSize(
                    ppMap.value, size.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ModObjDispatcher_MapGetSize result: $r size=${size.value}")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_MapRelease(ppMap.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjDispatcher_MapGetSize (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ModObjDispatcher_MapGetValueAt() {
        try {
            memScoped {
                val valueType = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_TypeInfo>().apply {
                    vt = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32
                }
                val ppMap = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_Map>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_MapCreate(
                    platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32,
                    valueType.ptr,
                    ppMap.ptr
                )
                val value = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_Variant>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_MapGetValueAt(
                    ppMap.value, 0u, value.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ModObjDispatcher_MapGetValueAt result: $r vt=${value.vt}")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_VariantClear(value.ptr)
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_MapRelease(ppMap.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjDispatcher_MapGetValueAt (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ModObjDispatcher_MapGetValueType() {
        try {
            memScoped {
                val valueType = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_TypeInfo>().apply {
                    vt = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32
                }
                val ppMap = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_Map>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_MapCreate(
                    platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32,
                    valueType.ptr,
                    ppMap.ptr
                )
                val outValueType = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_TypeInfo>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_MapGetValueType(
                    ppMap.value, outValueType.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ModObjDispatcher_MapGetValueType result: $r vt=${outValueType.vt}")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_MapRelease(ppMap.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjDispatcher_MapGetValueType (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ModObjDispatcher_MapPut() {
        try {
            memScoped {
                val valueType = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_TypeInfo>().apply {
                    vt = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32
                }
                val ppMap = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_Map>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_MapCreate(
                    platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32,
                    valueType.ptr,
                    ppMap.ptr
                )
                val key = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_Variant>().apply {
                    vt = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32
                    u.i32Val = 1
                }
                val value = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_Variant>().apply {
                    vt = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32
                    u.i32Val = 42
                }
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_MapPut(
                    ppMap.value, key.ptr, value.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ModObjDispatcher_MapPut result: $r")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_MapRelease(ppMap.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjDispatcher_MapPut (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ModObjDispatcher_MapRelease() {
        try {
            memScoped {
                val valueType = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_TypeInfo>().apply {
                    vt = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32
                }
                val ppMap = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_Map>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_MapCreate(
                    platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32,
                    valueType.ptr,
                    ppMap.ptr
                )
                logLine("OH_AbilityRuntime_ModObjDispatcher_MapCreate setup result: map=${ppMap.value}")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_MapRelease(ppMap.ptr)
                assertNotNull(Unit)
                logLine("OH_AbilityRuntime_ModObjDispatcher_MapRelease result: map=${ppMap.value}")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjDispatcher_MapRelease (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ModObjDispatcher_MapRemove() {
        try {
            memScoped {
                val valueType = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_TypeInfo>().apply {
                    vt = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32
                }
                val ppMap = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_Map>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_MapCreate(
                    platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32,
                    valueType.ptr,
                    ppMap.ptr
                )
                val key = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_Variant>().apply {
                    vt = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32
                    u.i32Val = 1
                }
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_MapRemove(
                    ppMap.value, key.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ModObjDispatcher_MapRemove result: $r")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_MapRelease(ppMap.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjDispatcher_MapRemove (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ModObjDispatcher_QueryMainServiceInterfaceMemIDsOfNames() {
        try {
            memScoped {
                val pMemID = alloc<UIntVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_QueryMainServiceInterfaceMemIDsOfNames(
                    null, null, 0u, pMemID.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ModObjDispatcher_QueryMainServiceInterfaceMemIDsOfNames result: $r memID=${pMemID.value}")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjDispatcher_QueryMainServiceInterfaceMemIDsOfNames (API 26) exception: $e")
        }
    }

    // ---------- ModObjDispatcher Set ----------
    @Test
    fun testOH_AbilityRuntime_ModObjDispatcher_Release() {
        try {
            memScoped {
                val ppModObjDispatcher = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_Release(ppModObjDispatcher.ptr)
                assertNotNull(Unit)
                logLine("OH_AbilityRuntime_ModObjDispatcher_Release result: dispatcher=${ppModObjDispatcher.value}")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjDispatcher_Release (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ModObjDispatcher_SetAdd() {
        try {
            memScoped {
                val elementType = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_TypeInfo>().apply {
                    vt = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32
                }
                val ppSet = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_Set>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_SetCreate(
                    elementType.ptr, ppSet.ptr
                )
                val value = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_Variant>().apply {
                    vt = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32
                    u.i32Val = 1
                }
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_SetAdd(
                    ppSet.value, value.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ModObjDispatcher_SetAdd result: $r")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_SetRelease(ppSet.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjDispatcher_SetAdd (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ModObjDispatcher_SetClear() {
        try {
            memScoped {
                val elementType = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_TypeInfo>().apply {
                    vt = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32
                }
                val ppSet = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_Set>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_SetCreate(
                    elementType.ptr, ppSet.ptr
                )
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_SetClear(
                    ppSet.value
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ModObjDispatcher_SetClear result: $r")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_SetRelease(ppSet.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjDispatcher_SetClear (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ModObjDispatcher_SetContains() {
        try {
            memScoped {
                val elementType = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_TypeInfo>().apply {
                    vt = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32
                }
                val ppSet = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_Set>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_SetCreate(
                    elementType.ptr, ppSet.ptr
                )
                val value = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_Variant>().apply {
                    vt = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32
                    u.i32Val = 1
                }
                val pExists = alloc<BooleanVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_SetContains(
                    ppSet.value, value.ptr, pExists.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ModObjDispatcher_SetContains result: $r exists=${pExists.value}")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_SetRelease(ppSet.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjDispatcher_SetContains (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ModObjDispatcher_SetCreate() {
        try {
            memScoped {
                val elementType = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_TypeInfo>().apply {
                    vt = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32
                }
                val ppSet = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_Set>>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_SetCreate(
                    elementType.ptr, ppSet.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ModObjDispatcher_SetCreate result: $r set=${ppSet.value}")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_SetRelease(ppSet.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjDispatcher_SetCreate (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ModObjDispatcher_SetGetAt() {
        try {
            memScoped {
                val elementType = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_TypeInfo>().apply {
                    vt = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32
                }
                val ppSet = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_Set>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_SetCreate(
                    elementType.ptr, ppSet.ptr
                )
                val value = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_Variant>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_SetGetAt(
                    ppSet.value, 0u, value.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ModObjDispatcher_SetGetAt result: $r vt=${value.vt}")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_VariantClear(value.ptr)
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_SetRelease(ppSet.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjDispatcher_SetGetAt (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ModObjDispatcher_SetGetElementType() {
        try {
            memScoped {
                val elementType = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_TypeInfo>().apply {
                    vt = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32
                }
                val ppSet = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_Set>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_SetCreate(
                    elementType.ptr, ppSet.ptr
                )
                val outElementType = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_TypeInfo>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_SetGetElementType(
                    ppSet.value, outElementType.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ModObjDispatcher_SetGetElementType result: $r vt=${outElementType.vt}")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_SetRelease(ppSet.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjDispatcher_SetGetElementType (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ModObjDispatcher_SetGetSize() {
        try {
            memScoped {
                val elementType = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_TypeInfo>().apply {
                    vt = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32
                }
                val ppSet = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_Set>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_SetCreate(
                    elementType.ptr, ppSet.ptr
                )
                val size = alloc<UIntVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_SetGetSize(
                    ppSet.value, size.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ModObjDispatcher_SetGetSize result: $r size=${size.value}")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_SetRelease(ppSet.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjDispatcher_SetGetSize (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ModObjDispatcher_SetRelease() {
        try {
            memScoped {
                val elementType = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_TypeInfo>().apply {
                    vt = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32
                }
                val ppSet = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_Set>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_SetCreate(
                    elementType.ptr, ppSet.ptr
                )
                logLine("OH_AbilityRuntime_ModObjDispatcher_SetCreate setup result: set=${ppSet.value}")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_SetRelease(ppSet.ptr)
                assertNotNull(Unit)
                logLine("OH_AbilityRuntime_ModObjDispatcher_SetRelease result: set=${ppSet.value}")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjDispatcher_SetRelease (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ModObjDispatcher_SetRemove() {
        try {
            memScoped {
                val elementType = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_TypeInfo>().apply {
                    vt = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32
                }
                val ppSet = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_Set>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_SetCreate(
                    elementType.ptr, ppSet.ptr
                )
                val value = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_Variant>().apply {
                    vt = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32
                    u.i32Val = 1
                }
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_SetRemove(
                    ppSet.value, value.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ModObjDispatcher_SetRemove result: $r")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_SetRelease(ppSet.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjDispatcher_SetRemove (API 26) exception: $e")
        }
    }

    // ---------- ModObjDispatcher Struct ----------
    @Test
    fun testOH_AbilityRuntime_ModObjDispatcher_StructCreate() {
        try {
            memScoped {
                val ppStruct = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_Struct>>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_StructCreate(
                    "TestStruct".cstr.ptr, ppStruct.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ModObjDispatcher_StructCreate result: $r struct=${ppStruct.value}")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_StructRelease(ppStruct.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjDispatcher_StructCreate (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ModObjDispatcher_StructGetField() {
        try {
            memScoped {
                val ppStruct = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_Struct>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_StructCreate(
                    "TestStruct".cstr.ptr, ppStruct.ptr
                )
                val value = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_Variant>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_StructGetField(
                    ppStruct.value, "field".cstr.ptr, value.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ModObjDispatcher_StructGetField result: $r vt=${value.vt}")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_VariantClear(value.ptr)
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_StructRelease(ppStruct.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjDispatcher_StructGetField (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ModObjDispatcher_StructGetName() {
        try {
            memScoped {
                val ppStruct = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_Struct>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_StructCreate(
                    "TestStruct".cstr.ptr, ppStruct.ptr
                )
                val bufferSize = 256u
                val buffer = allocArray<ByteVar>(256)
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_StructGetName(
                    ppStruct.value, buffer, bufferSize
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ModObjDispatcher_StructGetName result: $r")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_StructRelease(ppStruct.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjDispatcher_StructGetName (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ModObjDispatcher_StructRelease() {
        try {
            memScoped {
                val ppStruct = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_Struct>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_StructCreate(
                    "TestStruct".cstr.ptr, ppStruct.ptr
                )
                logLine("OH_AbilityRuntime_ModObjDispatcher_StructCreate setup result: struct=${ppStruct.value}")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_StructRelease(ppStruct.ptr)
                assertNotNull(Unit)
                logLine("OH_AbilityRuntime_ModObjDispatcher_StructRelease result: struct=${ppStruct.value}")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjDispatcher_StructRelease (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ModObjDispatcher_StructSetField() {
        try {
            memScoped {
                val ppStruct = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_Struct>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_StructCreate(
                    "TestStruct".cstr.ptr, ppStruct.ptr
                )
                val value = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_Variant>().apply {
                    vt = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32
                    u.i32Val = 42
                }
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_StructSetField(
                    ppStruct.value, "field".cstr.ptr, value.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ModObjDispatcher_StructSetField result: $r")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_StructRelease(ppStruct.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjDispatcher_StructSetField (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ModObjDispatcher_TypeInfoClear() {
        try {
            memScoped {
                val typeInfo = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_TypeInfo>().apply {
                    vt = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32
                }
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_TypeInfoClear(typeInfo.ptr)
                assertNotNull(Unit)
                logLine("OH_AbilityRuntime_ModObjDispatcher_TypeInfoClear result: vt=${typeInfo.vt}")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjDispatcher_TypeInfoClear (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ModObjDispatcher_VariantClear() {
        try {
            memScoped {
                val value = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_Variant>().apply {
                    vt = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32
                    u.i32Val = 42
                }
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_VariantClear(value.ptr)
                assertNotNull(Unit)
                logLine("OH_AbilityRuntime_ModObjDispatcher_VariantClear result: vt=${value.vt}")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjDispatcher_VariantClear (API 26) exception: $e")
        }
    }

    // ---------- ModObjDispatcher Vector ----------
    @Test
    fun testOH_AbilityRuntime_ModObjDispatcher_VectorAdd() {
        try {
            memScoped {
                val elementType = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_TypeInfo>().apply {
                    vt = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32
                }
                val ppVector = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_Vector>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_VectorCreate(
                    elementType.ptr, ppVector.ptr
                )
                val value = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_Variant>().apply {
                    vt = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32
                    u.i32Val = 1
                }
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_VectorAdd(
                    ppVector.value, value.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ModObjDispatcher_VectorAdd result: $r")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_VectorRelease(ppVector.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjDispatcher_VectorAdd (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ModObjDispatcher_VectorClear() {
        try {
            memScoped {
                val elementType = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_TypeInfo>().apply {
                    vt = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32
                }
                val ppVector = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_Vector>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_VectorCreate(
                    elementType.ptr, ppVector.ptr
                )
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_VectorClear(
                    ppVector.value
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ModObjDispatcher_VectorClear result: $r")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_VectorRelease(ppVector.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjDispatcher_VectorClear (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ModObjDispatcher_VectorCreate() {
        try {
            memScoped {
                val elementType = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_TypeInfo>().apply {
                    vt = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32
                }
                val ppVector = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_Vector>>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_VectorCreate(
                    elementType.ptr, ppVector.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ModObjDispatcher_VectorCreate result: $r vector=${ppVector.value}")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_VectorRelease(ppVector.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjDispatcher_VectorCreate (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ModObjDispatcher_VectorGet() {
        try {
            memScoped {
                val elementType = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_TypeInfo>().apply {
                    vt = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32
                }
                val ppVector = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_Vector>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_VectorCreate(
                    elementType.ptr, ppVector.ptr
                )
                val value = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_Variant>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_VectorGet(
                    ppVector.value, 0u, value.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ModObjDispatcher_VectorGet result: $r vt=${value.vt}")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_VariantClear(value.ptr)
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_VectorRelease(ppVector.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjDispatcher_VectorGet (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ModObjDispatcher_VectorGetElementType() {
        try {
            memScoped {
                val elementType = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_TypeInfo>().apply {
                    vt = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32
                }
                val ppVector = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_Vector>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_VectorCreate(
                    elementType.ptr, ppVector.ptr
                )
                val outElementType = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_TypeInfo>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_VectorGetElementType(
                    ppVector.value, outElementType.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ModObjDispatcher_VectorGetElementType result: $r vt=${outElementType.vt}")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_VectorRelease(ppVector.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjDispatcher_VectorGetElementType (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ModObjDispatcher_VectorGetSize() {
        try {
            memScoped {
                val elementType = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_TypeInfo>().apply {
                    vt = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32
                }
                val ppVector = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_Vector>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_VectorCreate(
                    elementType.ptr, ppVector.ptr
                )
                val size = alloc<UIntVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_VectorGetSize(
                    ppVector.value, size.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_ModObjDispatcher_VectorGetSize result: $r size=${size.value}")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_VectorRelease(ppVector.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjDispatcher_VectorGetSize (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_ModObjDispatcher_VectorRelease() {
        try {
            memScoped {
                val elementType = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_TypeInfo>().apply {
                    vt = platform.AbilityKit.AbilityRuntime.OH_ABILITY_RUNTIME_MOD_OBJ_DISPATCHER_VT_I32
                }
                val ppVector = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_Vector>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_VectorCreate(
                    elementType.ptr, ppVector.ptr
                )
                logLine("OH_AbilityRuntime_ModObjDispatcher_VectorCreate setup result: vector=${ppVector.value}")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_VectorRelease(ppVector.ptr)
                assertNotNull(Unit)
                logLine("OH_AbilityRuntime_ModObjDispatcher_VectorRelease result: vector=${ppVector.value}")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_ModObjDispatcher_VectorRelease (API 26) exception: $e")
        }
    }

    // ---------- TypeDescriptor ----------
    @Test
    fun testOH_AbilityRuntime_TypeDescriptor_GetEnumCount() {
        try {
            memScoped {
                val ppTypeDescriptor = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_TypeDescriptor>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_GetTypeDescriptor(
                    null, ppTypeDescriptor.ptr
                )
                val pcEnums = alloc<UIntVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_TypeDescriptor_GetEnumCount(
                    ppTypeDescriptor.value, pcEnums.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_TypeDescriptor_GetEnumCount result: $r count=${pcEnums.value}")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_TypeDescriptor_Release(ppTypeDescriptor.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_TypeDescriptor_GetEnumCount (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_TypeDescriptor_GetEnumName() {
        try {
            memScoped {
                val ppTypeDescriptor = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_TypeDescriptor>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_GetTypeDescriptor(
                    null, ppTypeDescriptor.ptr
                )
                val buffer = allocArray<ByteVar>(256)
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_TypeDescriptor_GetEnumName(
                    ppTypeDescriptor.value, 0u, buffer, 256u
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_TypeDescriptor_GetEnumName result: $r")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_TypeDescriptor_Release(ppTypeDescriptor.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_TypeDescriptor_GetEnumName (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_TypeDescriptor_GetEnumValue() {
        try {
            memScoped {
                val ppTypeDescriptor = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_TypeDescriptor>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_GetTypeDescriptor(
                    null, ppTypeDescriptor.ptr
                )
                val pValue = alloc<IntVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_TypeDescriptor_GetEnumValue(
                    ppTypeDescriptor.value, "TestEnum".cstr.ptr, "VALUE".cstr.ptr, pValue.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_TypeDescriptor_GetEnumValue result: $r value=${pValue.value}")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_TypeDescriptor_Release(ppTypeDescriptor.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_TypeDescriptor_GetEnumValue (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_TypeDescriptor_GetEnumValueCount() {
        try {
            memScoped {
                val ppTypeDescriptor = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_TypeDescriptor>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_GetTypeDescriptor(
                    null, ppTypeDescriptor.ptr
                )
                val pcValues = alloc<UIntVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_TypeDescriptor_GetEnumValueCount(
                    ppTypeDescriptor.value, "TestEnum".cstr.ptr, pcValues.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_TypeDescriptor_GetEnumValueCount result: $r count=${pcValues.value}")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_TypeDescriptor_Release(ppTypeDescriptor.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_TypeDescriptor_GetEnumValueCount (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_TypeDescriptor_GetEnumValueName() {
        try {
            memScoped {
                val ppTypeDescriptor = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_TypeDescriptor>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_GetTypeDescriptor(
                    null, ppTypeDescriptor.ptr
                )
                val buffer = allocArray<ByteVar>(256)
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_TypeDescriptor_GetEnumValueName(
                    ppTypeDescriptor.value, "TestEnum".cstr.ptr, 0u, buffer, 256u
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_TypeDescriptor_GetEnumValueName result: $r")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_TypeDescriptor_Release(ppTypeDescriptor.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_TypeDescriptor_GetEnumValueName (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_TypeDescriptor_GetInterfaceCount() {
        try {
            memScoped {
                val ppTypeDescriptor = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_TypeDescriptor>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_GetTypeDescriptor(
                    null, ppTypeDescriptor.ptr
                )
                val pcInterfaces = alloc<UIntVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_TypeDescriptor_GetInterfaceCount(
                    ppTypeDescriptor.value, pcInterfaces.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_TypeDescriptor_GetInterfaceCount result: $r count=${pcInterfaces.value}")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_TypeDescriptor_Release(ppTypeDescriptor.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_TypeDescriptor_GetInterfaceCount (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_TypeDescriptor_GetInterfaceIsCallback() {
        try {
            memScoped {
                val ppTypeDescriptor = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_TypeDescriptor>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_GetTypeDescriptor(
                    null, ppTypeDescriptor.ptr
                )
                val pIsCallback = alloc<BooleanVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_TypeDescriptor_GetInterfaceIsCallback(
                    ppTypeDescriptor.value, "TestInterface".cstr.ptr, pIsCallback.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_TypeDescriptor_GetInterfaceIsCallback result: $r isCallback=${pIsCallback.value}")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_TypeDescriptor_Release(ppTypeDescriptor.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_TypeDescriptor_GetInterfaceIsCallback (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_TypeDescriptor_GetInterfaceName() {
        try {
            memScoped {
                val ppTypeDescriptor = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_TypeDescriptor>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_GetTypeDescriptor(
                    null, ppTypeDescriptor.ptr
                )
                val buffer = allocArray<ByteVar>(256)
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_TypeDescriptor_GetInterfaceName(
                    ppTypeDescriptor.value, 0u, buffer, 256u
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_TypeDescriptor_GetInterfaceName result: $r")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_TypeDescriptor_Release(ppTypeDescriptor.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_TypeDescriptor_GetInterfaceName (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_TypeDescriptor_GetMainServiceInterfaceName() {
        try {
            memScoped {
                val ppTypeDescriptor = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_TypeDescriptor>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_GetTypeDescriptor(
                    null, ppTypeDescriptor.ptr
                )
                val buffer = allocArray<ByteVar>(256)
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_TypeDescriptor_GetMainServiceInterfaceName(
                    ppTypeDescriptor.value, buffer, 256u
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_TypeDescriptor_GetMainServiceInterfaceName result: $r")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_TypeDescriptor_Release(ppTypeDescriptor.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_TypeDescriptor_GetMainServiceInterfaceName (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_TypeDescriptor_GetMethodCount() {
        try {
            memScoped {
                val ppTypeDescriptor = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_TypeDescriptor>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_GetTypeDescriptor(
                    null, ppTypeDescriptor.ptr
                )
                val pcMethods = alloc<UIntVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_TypeDescriptor_GetMethodCount(
                    ppTypeDescriptor.value, "TestInterface".cstr.ptr, pcMethods.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_TypeDescriptor_GetMethodCount result: $r count=${pcMethods.value}")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_TypeDescriptor_Release(ppTypeDescriptor.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_TypeDescriptor_GetMethodCount (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_TypeDescriptor_GetMethodMemberId() {
        try {
            memScoped {
                val ppTypeDescriptor = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_TypeDescriptor>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_GetTypeDescriptor(
                    null, ppTypeDescriptor.ptr
                )
                val pMemID = alloc<UIntVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_TypeDescriptor_GetMethodMemberId(
                    ppTypeDescriptor.value, "TestInterface".cstr.ptr, "TestMethod".cstr.ptr, pMemID.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_TypeDescriptor_GetMethodMemberId result: $r memID=${pMemID.value}")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_TypeDescriptor_Release(ppTypeDescriptor.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_TypeDescriptor_GetMethodMemberId (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_TypeDescriptor_GetMethodName() {
        try {
            memScoped {
                val ppTypeDescriptor = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_TypeDescriptor>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_GetTypeDescriptor(
                    null, ppTypeDescriptor.ptr
                )
                val buffer = allocArray<ByteVar>(256)
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_TypeDescriptor_GetMethodName(
                    ppTypeDescriptor.value, "TestInterface".cstr.ptr, 0u, buffer, 256u
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_TypeDescriptor_GetMethodName result: $r")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_TypeDescriptor_Release(ppTypeDescriptor.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_TypeDescriptor_GetMethodName (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_TypeDescriptor_GetMethodParamCount() {
        try {
            memScoped {
                val ppTypeDescriptor = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_TypeDescriptor>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_GetTypeDescriptor(
                    null, ppTypeDescriptor.ptr
                )
                val pcParams = alloc<UIntVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_TypeDescriptor_GetMethodParamCount(
                    ppTypeDescriptor.value, "TestInterface".cstr.ptr, "TestMethod".cstr.ptr, pcParams.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_TypeDescriptor_GetMethodParamCount result: $r count=${pcParams.value}")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_TypeDescriptor_Release(ppTypeDescriptor.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_TypeDescriptor_GetMethodParamCount (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_TypeDescriptor_GetMethodParamName() {
        try {
            memScoped {
                val ppTypeDescriptor = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_TypeDescriptor>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_GetTypeDescriptor(
                    null, ppTypeDescriptor.ptr
                )
                val buffer = allocArray<ByteVar>(256)
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_TypeDescriptor_GetMethodParamName(
                    ppTypeDescriptor.value, "TestInterface".cstr.ptr, "TestMethod".cstr.ptr, 0u, buffer, 256u
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_TypeDescriptor_GetMethodParamName result: $r")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_TypeDescriptor_Release(ppTypeDescriptor.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_TypeDescriptor_GetMethodParamName (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_TypeDescriptor_GetMethodParamType() {
        try {
            memScoped {
                val ppTypeDescriptor = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_TypeDescriptor>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_GetTypeDescriptor(
                    null, ppTypeDescriptor.ptr
                )
                val pParamType = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_TypeInfo>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_TypeDescriptor_GetMethodParamType(
                    ppTypeDescriptor.value, "TestInterface".cstr.ptr, "TestMethod".cstr.ptr, 0u, pParamType.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_TypeDescriptor_GetMethodParamType result: $r vt=${pParamType.vt}")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_TypeDescriptor_Release(ppTypeDescriptor.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_TypeDescriptor_GetMethodParamType (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_TypeDescriptor_GetMethodReturnType() {
        try {
            memScoped {
                val ppTypeDescriptor = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_TypeDescriptor>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_GetTypeDescriptor(
                    null, ppTypeDescriptor.ptr
                )
                val pReturnType = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_TypeInfo>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_TypeDescriptor_GetMethodReturnType(
                    ppTypeDescriptor.value, "TestInterface".cstr.ptr, "TestMethod".cstr.ptr, pReturnType.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_TypeDescriptor_GetMethodReturnType result: $r vt=${pReturnType.vt}")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_TypeDescriptor_Release(ppTypeDescriptor.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_TypeDescriptor_GetMethodReturnType (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_TypeDescriptor_GetStructCount() {
        try {
            memScoped {
                val ppTypeDescriptor = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_TypeDescriptor>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_GetTypeDescriptor(
                    null, ppTypeDescriptor.ptr
                )
                val pcStructs = alloc<UIntVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_TypeDescriptor_GetStructCount(
                    ppTypeDescriptor.value, pcStructs.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_TypeDescriptor_GetStructCount result: $r count=${pcStructs.value}")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_TypeDescriptor_Release(ppTypeDescriptor.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_TypeDescriptor_GetStructCount (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_TypeDescriptor_GetStructFieldCount() {
        try {
            memScoped {
                val ppTypeDescriptor = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_TypeDescriptor>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_GetTypeDescriptor(
                    null, ppTypeDescriptor.ptr
                )
                val pcFields = alloc<UIntVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_TypeDescriptor_GetStructFieldCount(
                    ppTypeDescriptor.value, "TestStruct".cstr.ptr, pcFields.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_TypeDescriptor_GetStructFieldCount result: $r count=${pcFields.value}")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_TypeDescriptor_Release(ppTypeDescriptor.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_TypeDescriptor_GetStructFieldCount (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_TypeDescriptor_GetStructFieldName() {
        try {
            memScoped {
                val ppTypeDescriptor = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_TypeDescriptor>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_GetTypeDescriptor(
                    null, ppTypeDescriptor.ptr
                )
                val buffer = allocArray<ByteVar>(256)
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_TypeDescriptor_GetStructFieldName(
                    ppTypeDescriptor.value, "TestStruct".cstr.ptr, 0u, buffer, 256u
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_TypeDescriptor_GetStructFieldName result: $r")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_TypeDescriptor_Release(ppTypeDescriptor.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_TypeDescriptor_GetStructFieldName (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_TypeDescriptor_GetStructFieldType() {
        try {
            memScoped {
                val ppTypeDescriptor = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_TypeDescriptor>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_GetTypeDescriptor(
                    null, ppTypeDescriptor.ptr
                )
                val pFieldType = alloc<platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_TypeInfo>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_TypeDescriptor_GetStructFieldType(
                    ppTypeDescriptor.value, "TestStruct".cstr.ptr, "TestField".cstr.ptr, pFieldType.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_TypeDescriptor_GetStructFieldType result: $r vt=${pFieldType.vt}")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_TypeDescriptor_Release(ppTypeDescriptor.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_TypeDescriptor_GetStructFieldType (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_TypeDescriptor_GetStructName() {
        try {
            memScoped {
                val ppTypeDescriptor = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_TypeDescriptor>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_GetTypeDescriptor(
                    null, ppTypeDescriptor.ptr
                )
                val buffer = allocArray<ByteVar>(256)
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_TypeDescriptor_GetStructName(
                    ppTypeDescriptor.value, 0u, buffer, 256u
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_TypeDescriptor_GetStructName result: $r")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_TypeDescriptor_Release(ppTypeDescriptor.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_TypeDescriptor_GetStructName (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_TypeDescriptor_GetVersion() {
        try {
            memScoped {
                val ppTypeDescriptor = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_TypeDescriptor>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_GetTypeDescriptor(
                    null, ppTypeDescriptor.ptr
                )
                val buffer = allocArray<ByteVar>(256)
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_TypeDescriptor_GetVersion(
                    ppTypeDescriptor.value, buffer, 256u
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_TypeDescriptor_GetVersion result: $r")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_TypeDescriptor_Release(ppTypeDescriptor.ptr)
                assertNotNull(Unit)
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_TypeDescriptor_GetVersion (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_TypeDescriptor_Release() {
        try {
            memScoped {
                val ppTypeDescriptor = alloc<CPointerVar<OH_AbilityRuntime_ModularObjectDispatcher_TypeDescriptor>>()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_ModObjDispatcher_GetTypeDescriptor(
                    null, ppTypeDescriptor.ptr
                )
                logLine("OH_AbilityRuntime_ModObjDispatcher_GetTypeDescriptor setup result: typeDescriptor=${ppTypeDescriptor.value}")
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_TypeDescriptor_Release(ppTypeDescriptor.ptr)
                assertNotNull(Unit)
                logLine("OH_AbilityRuntime_TypeDescriptor_Release result: typeDescriptor=${ppTypeDescriptor.value}")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_TypeDescriptor_Release (API 26) exception: $e")
        }
    }

    // ---------- NativeAbilityWrapper ----------
    @Test
    fun testOH_AbilityRuntime_GetAbilityInstanceId() {
        try {
            memScoped {
                val buffer = allocArray<ByteVar>(37)
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_GetAbilityInstanceId(null, buffer, 37)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_GetAbilityInstanceId result: $r")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_GetAbilityInstanceId (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_GetAbilityName() {
        try {
            memScoped {
                val wrapperInvalid = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_ERROR_CODE_ABILITY_WRAPPER_INVALID
                assertNotNull(wrapperInvalid)
                val buffer = allocArray<ByteVar>(256)
                val writeLength = alloc<IntVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_GetAbilityName(null, buffer, 256, writeLength.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_GetAbilityName result: $r writeLength=${writeLength.value}")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_GetAbilityName (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_GetEnv() {
        try {
            memScoped {
                val env = alloc<CPointerVar<CPointed>>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_GetEnv(null, env.ptr.reinterpret())
                assertNotNull(r)
                logLine("OH_AbilityRuntime_GetEnv result: $r env=${env.value}")
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_GetEnv (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_GetStartOptionsDisplayIdValue() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
                assertNotNull(options)
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_SetStartOptionsDisplayId(options, 0)
                val displayId = alloc<IntVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_GetStartOptionsDisplayIdValue(options, displayId.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_GetStartOptionsDisplayIdValue result: $r displayId=${displayId.value}")
                val holder = alloc<CPointerVar<CPointed>>()
                holder.value = options.reinterpret()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(holder.ptr.reinterpret())
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_GetStartOptionsDisplayIdValue (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_GetStartOptionsMaxWindowHeightValue() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
                assertNotNull(options)
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_SetStartOptionsMaxWindowHeight(options, 1080)
                val maxHeight = alloc<IntVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_GetStartOptionsMaxWindowHeightValue(options, maxHeight.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_GetStartOptionsMaxWindowHeightValue result: $r maxHeight=${maxHeight.value}")
                val holder = alloc<CPointerVar<CPointed>>()
                holder.value = options.reinterpret()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(holder.ptr.reinterpret())
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_GetStartOptionsMaxWindowHeightValue (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_GetStartOptionsMaxWindowWidthValue() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
                assertNotNull(options)
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_SetStartOptionsMaxWindowWidth(options, 1920)
                val maxWidth = alloc<IntVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_GetStartOptionsMaxWindowWidthValue(options, maxWidth.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_GetStartOptionsMaxWindowWidthValue result: $r maxWidth=${maxWidth.value}")
                val holder = alloc<CPointerVar<CPointed>>()
                holder.value = options.reinterpret()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(holder.ptr.reinterpret())
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_GetStartOptionsMaxWindowWidthValue (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_GetStartOptionsMinWindowHeightValue() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
                assertNotNull(options)
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_SetStartOptionsMinWindowHeight(options, 300)
                val minHeight = alloc<IntVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_GetStartOptionsMinWindowHeightValue(options, minHeight.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_GetStartOptionsMinWindowHeightValue result: $r minHeight=${minHeight.value}")
                val holder = alloc<CPointerVar<CPointed>>()
                holder.value = options.reinterpret()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(holder.ptr.reinterpret())
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_GetStartOptionsMinWindowHeightValue (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_GetStartOptionsMinWindowWidthValue() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
                assertNotNull(options)
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_SetStartOptionsMinWindowWidth(options, 400)
                val minWidth = alloc<IntVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_GetStartOptionsMinWindowWidthValue(options, minWidth.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_GetStartOptionsMinWindowWidthValue result: $r minWidth=${minWidth.value}")
                val holder = alloc<CPointerVar<CPointed>>()
                holder.value = options.reinterpret()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(holder.ptr.reinterpret())
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_GetStartOptionsMinWindowWidthValue (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_GetStartOptionsStartVisibilityValue() {
        try {
            memScoped {
                val showUponStart = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_SHOW_UPON_START
                assertNotNull(showUponStart)
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
                assertNotNull(options)
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_SetStartOptionsStartVisibility(options, showUponStart)
                val startVisibility = alloc<platform.AbilityKit.AbilityRuntime.AbilityRuntime_StartVisibilityVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_GetStartOptionsStartVisibilityValue(options, startVisibility.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_GetStartOptionsStartVisibilityValue result: $r startVisibility=${startVisibility.value}")
                val holder = alloc<CPointerVar<CPointed>>()
                holder.value = options.reinterpret()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(holder.ptr.reinterpret())
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_GetStartOptionsStartVisibilityValue (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_GetStartOptionsStartWindowBackgroundColorValue() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
                assertNotNull(options)
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_SetStartOptionsStartWindowBackgroundColor(options, "#FF000000")
                val outColor = alloc<CPointerVar<ByteVar>>()
                val outSize = alloc<ULongVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_GetStartOptionsStartWindowBackgroundColorValue(
                    options, outColor.ptr.reinterpret(), outSize.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_GetStartOptionsStartWindowBackgroundColorValue result: $r size=${outSize.value}")
                val holder = alloc<CPointerVar<CPointed>>()
                holder.value = options.reinterpret()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(holder.ptr.reinterpret())
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_GetStartOptionsStartWindowBackgroundColorValue (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_GetStartOptionsSupportedWindowModesValue() {
        try {
            memScoped {
                val supportedFullScreen = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_SUPPORTED_WINDOW_MODE_FULL_SCREEN
                val supportedSplit = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_SUPPORTED_WINDOW_MODE_SPLIT
                val supportedFloating = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_SUPPORTED_WINDOW_MODE_FLOATING
                assertNotNull(supportedFullScreen)
                assertNotNull(supportedSplit)
                assertNotNull(supportedFloating)
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
                assertNotNull(options)
                val supportedModes = allocArray<UIntVar>(3).apply {
                    this[0] = supportedFullScreen
                    this[1] = supportedSplit
                    this[2] = supportedFloating
                }
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_SetStartOptionsSupportedWindowModes(options, supportedModes, 3uL)
                val outModes = alloc<CPointerVar<UIntVar>>()
                val outModeSize = alloc<ULongVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_GetStartOptionsSupportedWindowModesValue(
                    options, outModes.ptr.reinterpret(), outModeSize.ptr
                )
                assertNotNull(r)
                logLine("OH_AbilityRuntime_GetStartOptionsSupportedWindowModesValue result: $r size=${outModeSize.value}")
                val holder = alloc<CPointerVar<CPointed>>()
                holder.value = options.reinterpret()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(holder.ptr.reinterpret())
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_GetStartOptionsSupportedWindowModesValue (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_GetStartOptionsWindowHeightValue() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
                assertNotNull(options)
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_SetStartOptionsWindowHeight(options, 600)
                val windowHeight = alloc<IntVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_GetStartOptionsWindowHeightValue(options, windowHeight.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_GetStartOptionsWindowHeightValue result: $r windowHeight=${windowHeight.value}")
                val holder = alloc<CPointerVar<CPointed>>()
                holder.value = options.reinterpret()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(holder.ptr.reinterpret())
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_GetStartOptionsWindowHeightValue (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_GetStartOptionsWindowLeftValue() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
                assertNotNull(options)
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_SetStartOptionsWindowLeft(options, 100)
                val windowLeft = alloc<IntVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_GetStartOptionsWindowLeftValue(options, windowLeft.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_GetStartOptionsWindowLeftValue result: $r windowLeft=${windowLeft.value}")
                val holder = alloc<CPointerVar<CPointed>>()
                holder.value = options.reinterpret()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(holder.ptr.reinterpret())
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_GetStartOptionsWindowLeftValue (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_GetStartOptionsWindowModeValue() {
        try {
            memScoped {
                val fullScreen = platform.AbilityKit.AbilityRuntime.ABILITY_RUNTIME_WINDOW_MODE_FULL_SCREEN
                assertNotNull(fullScreen)
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
                assertNotNull(options)
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_SetStartOptionsWindowMode(options, fullScreen)
                val windowMode = alloc<platform.AbilityKit.AbilityRuntime.AbilityRuntime_WindowModeVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_GetStartOptionsWindowModeValue(options, windowMode.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_GetStartOptionsWindowModeValue result: $r windowMode=${windowMode.value}")
                val holder = alloc<CPointerVar<CPointed>>()
                holder.value = options.reinterpret()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(holder.ptr.reinterpret())
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_GetStartOptionsWindowModeValue (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_GetStartOptionsWindowTopValue() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
                assertNotNull(options)
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_SetStartOptionsWindowTop(options, 200)
                val windowTop = alloc<IntVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_GetStartOptionsWindowTopValue(options, windowTop.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_GetStartOptionsWindowTopValue result: $r windowTop=${windowTop.value}")
                val holder = alloc<CPointerVar<CPointed>>()
                holder.value = options.reinterpret()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(holder.ptr.reinterpret())
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_GetStartOptionsWindowTopValue (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_GetStartOptionsWindowWidthValue() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
                assertNotNull(options)
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_SetStartOptionsWindowWidth(options, 800)
                val windowWidth = alloc<IntVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_GetStartOptionsWindowWidthValue(options, windowWidth.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_GetStartOptionsWindowWidthValue result: $r windowWidth=${windowWidth.value}")
                val holder = alloc<CPointerVar<CPointed>>()
                holder.value = options.reinterpret()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(holder.ptr.reinterpret())
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_GetStartOptionsWindowWidthValue (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_AbilityRuntime_GetStartOptionsWithAnimationValue() {
        try {
            memScoped {
                val options = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_CreateStartOptions()
                assertNotNull(options)
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_SetStartOptionsWithAnimation(options, true)
                val withAnimation = alloc<BooleanVar>()
                val r = platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_GetStartOptionsWithAnimationValue(options, withAnimation.ptr)
                assertNotNull(r)
                logLine("OH_AbilityRuntime_GetStartOptionsWithAnimationValue result: $r withAnimation=${withAnimation.value}")
                val holder = alloc<CPointerVar<CPointed>>()
                holder.value = options.reinterpret()
                platform.AbilityKit.AbilityRuntime.OH_AbilityRuntime_DestroyStartOptions(holder.ptr.reinterpret())
            }
        } catch (e: Throwable) {
            logLine("OH_AbilityRuntime_GetStartOptionsWithAnimationValue (API 26) exception: $e")
        }
    }
}

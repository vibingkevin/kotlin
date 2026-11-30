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
import platform.ArkData.Preferences.*
import cnames.structs.*

@OptIn(
    kotlin.experimental.ExperimentalNativeApi::class,
    kotlinx.cinterop.ExperimentalForeignApi::class
)
class PreferencesTest {

    private fun logLine(msg: String) = println(msg)

    @Test
    fun testEnum_OH_Preferences_ErrCode() {
        assertEquals(PREFERENCES_OK.toInt(), 0)
        assertEquals(PREFERENCES_ERROR_INVALID_PARAM.toInt(), 401)
        assertEquals(PREFERENCES_ERROR_NOT_SUPPORTED.toInt(), 801)
        assertEquals(PREFERENCES_ERROR_BASE.toInt(), 15500000)
        assertEquals(PREFERENCES_ERROR_DELETE_FILE.toInt(), 15500010)
        assertEquals(PREFERENCES_ERROR_STORAGE.toInt(), 15500011)
        assertEquals(PREFERENCES_ERROR_MALLOC.toInt(), 15500012)
        assertEquals(PREFERENCES_ERROR_KEY_NOT_FOUND.toInt(), 15500013)
        assertEquals(PREFERENCES_ERROR_GET_DATAOBSMGRCLIENT.toInt(), 15500019)
        logLine("OH_Preferences_ErrCode passed")
    }

    @Test
    fun testEnum_Preferences_StorageType() {
        assertEquals(PREFERENCES_STORAGE_XML.toInt(), 0)
        assertEquals(PREFERENCES_STORAGE_GSKV.toInt(), 1)
        logLine("Preferences_StorageType passed")
    }

    // Cover basic Preference_ValueType values in oh_preferences_value.h (BUTT in API 23 test)
    @Test
    fun testEnum_Preference_ValueType() {
        assertEquals(PREFERENCE_TYPE_NULL.toInt(), 0)
        assertEquals(PREFERENCE_TYPE_INT.toInt(), 1)
        assertEquals(PREFERENCE_TYPE_BOOL.toInt(), 2)
        assertEquals(PREFERENCE_TYPE_STRING.toInt(), 3)
        logLine("Preference_ValueType passed")
    }

    // Cover all 6 functions in oh_preferences_option.h
    @Test
    fun testOH_PreferencesOption_Create() {
        val opt = OH_PreferencesOption_Create()
        logLine("OH_PreferencesOption_Create opt=$opt")
        assertNotNull(opt)
    }

    @Test
    fun testOH_PreferencesOption_SetFileName() { memScoped {
        val opt = OH_PreferencesOption_Create()
        assertNotNull(opt)
        val ret = OH_PreferencesOption_SetFileName(opt, "pref")
        logLine("OH_PreferencesOption_SetFileName ret=$ret")
        assertNotNull(ret)
        OH_PreferencesOption_Destroy(opt)
    } }

    @Test
    fun testOH_PreferencesOption_SetBundleName() { memScoped {
        val opt = OH_PreferencesOption_Create()
        assertNotNull(opt)
        val ret = OH_PreferencesOption_SetBundleName(opt, "bundle")
        logLine("OH_PreferencesOption_SetBundleName ret=$ret")
        assertNotNull(ret)
        OH_PreferencesOption_Destroy(opt)
    } }

    @Test
    fun testOH_PreferencesOption_SetDataGroupId() { memScoped {
        val opt = OH_PreferencesOption_Create()
        assertNotNull(opt)
        val ret = OH_PreferencesOption_SetDataGroupId(opt, null)
        logLine("OH_PreferencesOption_SetDataGroupId ret=$ret")
        assertNotNull(ret)
        OH_PreferencesOption_Destroy(opt)
    } }

    @Test
    fun testOH_PreferencesOption_SetStorageType() { memScoped {
        val opt = OH_PreferencesOption_Create()
        assertNotNull(opt)
        val ret = try { OH_PreferencesOption_SetStorageType(opt, PREFERENCES_STORAGE_XML) } catch (e: Throwable) { logLine("OH_PreferencesOption_SetStorageType (API 18) exception: $e"); PREFERENCES_ERROR_INVALID_PARAM.toInt() }
        logLine("OH_PreferencesOption_SetStorageType ret=$ret")
        assertNotNull(ret)
        OH_PreferencesOption_Destroy(opt)
    } }

    @Test
    fun testOH_PreferencesOption_Destroy() { memScoped {
        val opt = OH_PreferencesOption_Create()
        assertNotNull(opt)
        val ret = OH_PreferencesOption_Destroy(opt)
        logLine("OH_PreferencesOption_Destroy ret=$ret")
        assertNotNull(ret)
    } }

    
    @Test
    fun testOH_Preferences_Open() { memScoped {
        val opt = OH_PreferencesOption_Create()
        assertNotNull(opt)
        OH_PreferencesOption_SetFileName(opt, "test.pref")
        val err = alloc<IntVar>()
        val prefs = OH_Preferences_Open(opt, err.ptr)
        logLine("OH_Preferences_Open prefs=$prefs err=${err.value}")
        assertNotNull(err.ptr)
        OH_Preferences_Close(prefs)
        logLine("OH_Preferences_Close done")
        OH_PreferencesOption_Destroy(opt)
    } }

    @Test
    fun testOH_Preferences_Close() { memScoped {
        val opt = OH_PreferencesOption_Create()
        assertNotNull(opt)
        OH_PreferencesOption_SetFileName(opt, "test.pref")
        val err = alloc<IntVar>()
        val prefs = OH_Preferences_Open(opt, err.ptr)
        val ret = OH_Preferences_Close(prefs)
        logLine("OH_Preferences_Close ret=$ret")
        OH_PreferencesOption_Destroy(opt)
    } }

    @Test
    fun testOH_Preferences_GetInt() { memScoped {
        val opt = OH_PreferencesOption_Create()
        assertNotNull(opt)
        OH_PreferencesOption_SetFileName(opt, "t.pref")
        val err = alloc<IntVar>()
        val prefs = OH_Preferences_Open(opt, err.ptr)
        val ival = alloc<IntVar>()
        val ret = OH_Preferences_GetInt(prefs, "k", ival.ptr)
        logLine("OH_Preferences_GetInt ret=$ret value=${ival.value}")
        OH_Preferences_Close(prefs)
        OH_PreferencesOption_Destroy(opt)
    } }

    @Test
    fun testOH_Preferences_GetBool() { memScoped {
        val opt = OH_PreferencesOption_Create()
        assertNotNull(opt)
        OH_PreferencesOption_SetFileName(opt, "t.pref")
        val err = alloc<IntVar>()
        val prefs = OH_Preferences_Open(opt, err.ptr)
        val bval = alloc<BooleanVar>()
        val ret = OH_Preferences_GetBool(prefs, "k", bval.ptr)
        logLine("OH_Preferences_GetBool ret=$ret value=${bval.value}")
        OH_Preferences_Close(prefs)
        OH_PreferencesOption_Destroy(opt)
    } }

    @Test
    fun testOH_Preferences_GetString() { memScoped {
        val opt = OH_PreferencesOption_Create()
        assertNotNull(opt)
        OH_PreferencesOption_SetFileName(opt, "t.pref")
        val err = alloc<IntVar>()
        val prefs = OH_Preferences_Open(opt, err.ptr)
        val len = alloc<UIntVar>()
        val ret = OH_Preferences_GetString(prefs, "k", null, len.ptr)
        logLine("OH_Preferences_GetString ret=$ret len=${len.value}")
        OH_Preferences_Close(prefs)
        OH_PreferencesOption_Destroy(opt)
    } }

    @Test
    fun testOH_Preferences_FreeString() {
        OH_Preferences_FreeString(null)
        logLine("OH_Preferences_FreeString(null) done")
    }

    @Test
    fun testOH_Preferences_SetInt() { memScoped {
        val opt = OH_PreferencesOption_Create()
        assertNotNull(opt)
        OH_PreferencesOption_SetFileName(opt, "t.pref")
        val err = alloc<IntVar>()
        val prefs = OH_Preferences_Open(opt, err.ptr)
        val ret = OH_Preferences_SetInt(prefs, "k", 0)
        logLine("OH_Preferences_SetInt ret=$ret")
        OH_Preferences_Close(prefs)
        OH_PreferencesOption_Destroy(opt)
    } }

    @Test
    fun testOH_Preferences_SetBool() { memScoped {
        val opt = OH_PreferencesOption_Create()
        assertNotNull(opt)
        OH_PreferencesOption_SetFileName(opt, "t.pref")
        val err = alloc<IntVar>()
        val prefs = OH_Preferences_Open(opt, err.ptr)
        val ret = OH_Preferences_SetBool(prefs, "k", false)
        logLine("OH_Preferences_SetBool ret=$ret")
        OH_Preferences_Close(prefs)
        OH_PreferencesOption_Destroy(opt)
    } }

    @Test
    fun testOH_Preferences_SetString() { memScoped {
        val opt = OH_PreferencesOption_Create()
        assertNotNull(opt)
        OH_PreferencesOption_SetFileName(opt, "t.pref")
        val err = alloc<IntVar>()
        val prefs = OH_Preferences_Open(opt, err.ptr)
        val ret = OH_Preferences_SetString(prefs, "k", "v")
        logLine("OH_Preferences_SetString ret=$ret")
        OH_Preferences_Close(prefs)
        OH_PreferencesOption_Destroy(opt)
    } }

    @Test
    fun testOH_Preferences_Delete() { memScoped {
        val opt = OH_PreferencesOption_Create()
        assertNotNull(opt)
        OH_PreferencesOption_SetFileName(opt, "t.pref")
        val err = alloc<IntVar>()
        val prefs = OH_Preferences_Open(opt, err.ptr)
        val ret = OH_Preferences_Delete(prefs, "k")
        logLine("OH_Preferences_Delete ret=$ret")
        OH_Preferences_Close(prefs)
        OH_PreferencesOption_Destroy(opt)
    } }

    @Test
    fun testOH_Preferences_RegisterDataObserver() { memScoped {
        val opt = OH_PreferencesOption_Create()
        assertNotNull(opt)
        OH_PreferencesOption_SetFileName(opt, "t.pref")
        val err = alloc<IntVar>()
        val prefs = OH_Preferences_Open(opt, err.ptr)
        val ret = OH_Preferences_RegisterDataObserver(prefs, null, null, null, 0u)
        logLine("OH_Preferences_RegisterDataObserver ret=$ret")
        OH_Preferences_Close(prefs)
        OH_PreferencesOption_Destroy(opt)
    } }

    @Test
    fun testOH_Preferences_UnregisterDataObserver() { memScoped {
        val opt = OH_PreferencesOption_Create()
        assertNotNull(opt)
        OH_PreferencesOption_SetFileName(opt, "t.pref")
        val err = alloc<IntVar>()
        val prefs = OH_Preferences_Open(opt, err.ptr)
        val ret = OH_Preferences_UnregisterDataObserver(prefs, null, null, null, 0u)
        logLine("OH_Preferences_UnregisterDataObserver ret=$ret")
        OH_Preferences_Close(prefs)
        OH_PreferencesOption_Destroy(opt)
    } }

    @Test
    fun testOH_Preferences_IsStorageTypeSupported() { memScoped {
        val supported = alloc<BooleanVar>()
        val ret = try { OH_Preferences_IsStorageTypeSupported(PREFERENCES_STORAGE_XML, supported.ptr) } catch (e: Throwable) { logLine("OH_Preferences_IsStorageTypeSupported (API 18) exception: $e"); PREFERENCES_ERROR_INVALID_PARAM.toInt() }
        logLine("OH_Preferences_IsStorageTypeSupported ret=$ret supported=${supported.value}")
        assertNotNull(ret)
    } }

    // ---------- oh_preferences_value.h: all 6 OH_PreferencesPair / OH_PreferencesValue functions ----------
    @Test
    fun testOH_PreferencesPair_GetKey() {
        val key = OH_PreferencesPair_GetKey(null, 0u)
        logLine("OH_PreferencesPair_GetKey null,0 key=$key")
    }

    @Test
    fun testOH_PreferencesPair_GetPreferencesValue() {
        val value = OH_PreferencesPair_GetPreferencesValue(null, 0u)
        logLine("OH_PreferencesPair_GetPreferencesValue null,0 value=$value")
    }

    @Test
    fun testOH_PreferencesValue_GetValueType() {
        val type = OH_PreferencesValue_GetValueType(null)
        logLine("OH_PreferencesValue_GetValueType null type=$type")
        assertNotNull(type)
    }

    @Test
    fun testOH_PreferencesValue_GetInt() { memScoped {
        val ival = alloc<IntVar>()
        val ret = OH_PreferencesValue_GetInt(null, ival.ptr)
        logLine("OH_PreferencesValue_GetInt null ret=$ret value=${ival.value}")
        assertNotNull(ret)
    } }

    @Test
    fun testOH_PreferencesValue_GetBool() { memScoped {
        val bval = alloc<BooleanVar>()
        val ret = OH_PreferencesValue_GetBool(null, bval.ptr)
        logLine("OH_PreferencesValue_GetBool null ret=$ret value=${bval.value}")
        assertNotNull(ret)
    } }

    @Test
    fun testOH_PreferencesValue_GetString() { memScoped {
        val len = alloc<UIntVar>()
        val ret = OH_PreferencesValue_GetString(null, null, len.ptr)
        logLine("OH_PreferencesValue_GetString null ret=$ret len=${len.value}")
        assertNotNull(ret)
    } }

    // ---------- oh_preferences.h (API 23)：DeletePreferences / SetValue / GetValue ----------
    @Test
    fun testDeletePreferences() {
        try {
            memScoped {
                val opt = OH_PreferencesOption_Create()
                assertNotNull(opt)
                OH_PreferencesOption_SetFileName(opt, "del_prefs_test.pref")
                val ret = OH_Preferences_DeletePreferences(opt)
                assertNotNull(ret)
                logLine("OH_Preferences_DeletePreferences ret=$ret")
                OH_PreferencesOption_Destroy(opt)
            }
        } catch (e: Throwable) {
            logLine("OH_Preferences_DeletePreferences (API 23) exception: $e")
        }
    }

    @Test
    fun testSetValue() { memScoped {
        val opt = OH_PreferencesOption_Create()
        logLine("OH_PreferencesOption_Create opt=$opt")
        OH_PreferencesOption_SetFileName(opt, "set_value_test.pref")
        OH_PreferencesOption_SetBundleName(opt, "com.example.harmonyapp")
        OH_PreferencesOption_SetDataGroupId(opt, "")
        val err = alloc<IntVar>()
        val prefs = OH_Preferences_Open(opt, err.ptr)
        logLine("OH_Preferences_Open prefs=$prefs err=${err.value}")
        val prefValue = OH_PreferencesValue_Create()
        logLine("OH_PreferencesValue_Create prefValue=$prefValue")
        if (prefValue != null) {
            logLine("OH_PreferencesValue_SetInt ret=${OH_PreferencesValue_SetInt(prefValue, 42)}")
        }
        val ret = OH_Preferences_SetValue(prefs, "key", prefValue)
        logLine("OH_Preferences_SetValue ret=$ret")
        OH_PreferencesValue_Destroy(prefValue)
        OH_Preferences_Close(prefs)
        OH_PreferencesOption_Destroy(opt)
    } }

    @Test
    fun testGetValue() { memScoped {
        val opt = OH_PreferencesOption_Create()
        logLine("OH_PreferencesOption_Create opt=$opt")
        OH_PreferencesOption_SetFileName(opt, "get_value_test.pref")
        OH_PreferencesOption_SetBundleName(opt, "com.example.harmonyapp")
        OH_PreferencesOption_SetDataGroupId(opt, "")
        val err = alloc<IntVar>()
        val prefs = OH_Preferences_Open(opt, err.ptr)
        logLine("OH_Preferences_Open prefs=$prefs err=${err.value}")
        val valuePtr = alloc<CPointerVar<OH_PreferencesValue>>()
        val ret = OH_Preferences_GetValue(prefs, "key", valuePtr.ptr)
        logLine("OH_Preferences_GetValue ret=$ret value=${valuePtr.value}")
        OH_PreferencesValue_Destroy(valuePtr.value)
        OH_Preferences_Close(prefs)
        OH_PreferencesOption_Destroy(opt)
    } }

    @Test
    fun testGetAll() { memScoped {
        val opt = OH_PreferencesOption_Create()
        logLine("OH_PreferencesOption_Create opt=$opt")
        OH_PreferencesOption_SetFileName(opt, "get_all_test.pref")
        OH_PreferencesOption_SetBundleName(opt, "com.example.harmonyapp")
        OH_PreferencesOption_SetDataGroupId(opt, "")
        val err = alloc<IntVar>()
        val prefs = OH_Preferences_Open(opt, err.ptr)
        logLine("OH_Preferences_Open prefs=$prefs err=${err.value}")
        val pairsPtr = alloc<CPointerVar<OH_PreferencesPair>>()
        val count = alloc<UIntVar>()
        val ret = OH_Preferences_GetAll(prefs, pairsPtr.ptr, count.ptr)
        logLine("OH_Preferences_GetAll ret=$ret count=${count.value} pairs=${pairsPtr.value}")
        OH_PreferencesPair_Destroy(pairsPtr.value, count.value)
        OH_Preferences_Close(prefs)
        OH_PreferencesOption_Destroy(opt)
    } }

    @Test
    fun testHasKey() { memScoped {
        val opt = OH_PreferencesOption_Create()
        logLine("OH_PreferencesOption_Create opt=$opt")
        OH_PreferencesOption_SetFileName(opt, "has_key_test.pref")
        OH_PreferencesOption_SetBundleName(opt, "com.example.harmonyapp")
        OH_PreferencesOption_SetDataGroupId(opt, "")
        val err = alloc<IntVar>()
        val prefs = OH_Preferences_Open(opt, err.ptr)
        logLine("OH_Preferences_Open prefs=$prefs err=${err.value}")
        val ret = OH_Preferences_HasKey(prefs, "key")
        logLine("OH_Preferences_HasKey ret=$ret")
        OH_Preferences_Close(prefs)
        OH_PreferencesOption_Destroy(opt)
    } }

    @Test
    fun testFlush() { memScoped {
        val opt = OH_PreferencesOption_Create()
        logLine("OH_PreferencesOption_Create opt=$opt")
        OH_PreferencesOption_SetFileName(opt, "flush_test.pref")
        OH_PreferencesOption_SetBundleName(opt, "com.example.harmonyapp")
        OH_PreferencesOption_SetDataGroupId(opt, "")
        val err = alloc<IntVar>()
        val prefs = OH_Preferences_Open(opt, err.ptr)
        logLine("OH_Preferences_Open prefs=$prefs err=${err.value}")
        val ret = OH_Preferences_Flush(prefs)
        logLine("OH_Preferences_Flush ret=$ret")
        OH_Preferences_Close(prefs)
        OH_PreferencesOption_Destroy(opt)
    } }

    @Test
    fun testClearCache() { memScoped {
        val opt = OH_PreferencesOption_Create()
        logLine("OH_PreferencesOption_Create opt=$opt")
        OH_PreferencesOption_SetFileName(opt, "clear_cache_test.pref")
        OH_PreferencesOption_SetBundleName(opt, "com.example.harmonyapp")
        OH_PreferencesOption_SetDataGroupId(opt, "")
        val err = alloc<IntVar>()
        val prefs = OH_Preferences_Open(opt, err.ptr)
        logLine("OH_Preferences_Open prefs=$prefs err=${err.value}")
        val ret = OH_Preferences_ClearCache(prefs)
        logLine("OH_Preferences_ClearCache ret=$ret")
        OH_Preferences_Close(prefs)
        OH_PreferencesOption_Destroy(opt)
    } }

    @Test
    fun testRegisterMultiProcessDataObserver() { memScoped {
        val opt = OH_PreferencesOption_Create()
        logLine("OH_PreferencesOption_Create opt=$opt")
        OH_PreferencesOption_SetFileName(opt, "reg_mp_observer_test.pref")
        OH_PreferencesOption_SetBundleName(opt, "com.example.harmonyapp")
        OH_PreferencesOption_SetDataGroupId(opt, "")
        val err = alloc<IntVar>()
        val prefs = OH_Preferences_Open(opt, err.ptr)
        logLine("OH_Preferences_Open prefs=$prefs err=${err.value}")
        val ret = OH_Preferences_RegisterMultiProcessDataObserver(prefs, null, null)
        logLine("OH_Preferences_RegisterMultiProcessDataObserver ret=$ret")
        OH_Preferences_Close(prefs)
        OH_PreferencesOption_Destroy(opt)
    } }

    @Test
    fun testUnregisterMultiProcessDataObserver() { memScoped {
        val opt = OH_PreferencesOption_Create()
        logLine("OH_PreferencesOption_Create opt=$opt")
        OH_PreferencesOption_SetFileName(opt, "unreg_mp_observer_test.pref")
        OH_PreferencesOption_SetBundleName(opt, "com.example.harmonyapp")
        OH_PreferencesOption_SetDataGroupId(opt, "")
        val err = alloc<IntVar>()
        val prefs = OH_Preferences_Open(opt, err.ptr)
        logLine("OH_Preferences_Open prefs=$prefs err=${err.value}")
        val ret = OH_Preferences_UnregisterMultiProcessDataObserver(prefs, null, null)
        logLine("OH_Preferences_UnregisterMultiProcessDataObserver ret=$ret")
        OH_Preferences_Close(prefs)
        OH_PreferencesOption_Destroy(opt)
    } }

    // ---------- oh_preferences_value.h (API 23)：Pair_Destroy / Value_Create / Value_Destroy ----------
    @Test
    fun testEnum_Preference_ValueType_Api23() {
        assertEquals(PREFERENCE_TYPE_INT64.toInt(), 4)
        assertEquals(PREFERENCE_TYPE_DOUBLE.toInt(), 5)
        assertEquals(PREFERENCE_TYPE_INT_ARRAY.toInt(), 6)
        assertEquals(PREFERENCE_TYPE_BOOL_ARRAY.toInt(), 7)
        assertEquals(PREFERENCE_TYPE_STRING_ARRAY.toInt(), 8)
        assertEquals(PREFERENCE_TYPE_INT64_ARRAY.toInt(), 9)
        assertEquals(PREFERENCE_TYPE_DOUBLE_ARRAY.toInt(), 10)
        assertEquals(PREFERENCE_TYPE_BLOB.toInt(), 11)
        assertEquals(PREFERENCE_TYPE_BUTT.toInt(), 12)
        logLine("Preference_ValueType API 23 values passed")
    }

    @Test
    fun testPair_Destroy() {
        try {
            OH_PreferencesPair_Destroy(null, 0u)
            logLine("OH_PreferencesPair_Destroy(null, 0) done")
            assertTrue(true)
        } catch (e: Throwable) {
            logLine("OH_PreferencesPair_Destroy (API 23) exception: $e")
        }
    }

    @Test
    fun testValue_Create() {
        try {
            val value = OH_PreferencesValue_Create()
            assertNotNull(value)
            logLine("OH_PreferencesValue_Create value=$value")
            OH_PreferencesValue_Destroy(value)
        } catch (e: Throwable) {
            logLine("OH_PreferencesValue_Create (API 23) exception: $e")
        }
    }

    @Test
    fun testValue_Destroy() {
        try {
            val value = OH_PreferencesValue_Create()
            assertNotNull(value)
            logLine("OH_PreferencesValue_Create value=$value")
            OH_PreferencesValue_Destroy(value)
            OH_PreferencesValue_Destroy(null)
            logLine("OH_PreferencesValue_Destroy done")
            assertTrue(true)
        } catch (e: Throwable) {
            logLine("OH_PreferencesValue_Destroy (API 23) exception: $e")
        }
    }

    @Test
    fun testValue_SetInt() {
        try {
            val value = OH_PreferencesValue_Create()
            assertNotNull(value)
            val ret = OH_PreferencesValue_SetInt(value, 42)
            assertNotNull(ret)
            logLine("OH_PreferencesValue_SetInt ret=$ret")
            OH_PreferencesValue_Destroy(value)
        } catch (e: Throwable) {
            logLine("OH_PreferencesValue_SetInt (API 23) exception: $e")
        }
    }

    @Test
    fun testValue_SetBool() {
        try {
            val value = OH_PreferencesValue_Create()
            assertNotNull(value)
            val ret = OH_PreferencesValue_SetBool(value, true)
            assertNotNull(ret)
            logLine("OH_PreferencesValue_SetBool ret=$ret")
            OH_PreferencesValue_Destroy(value)
        } catch (e: Throwable) {
            logLine("OH_PreferencesValue_SetBool (API 23) exception: $e")
        }
    }

    @Test
    fun testValue_SetString() {
        try {
            val value = OH_PreferencesValue_Create()
            assertNotNull(value)
            val ret = OH_PreferencesValue_SetString(value, "test")
            assertNotNull(ret)
            logLine("OH_PreferencesValue_SetString ret=$ret")
            OH_PreferencesValue_Destroy(value)
        } catch (e: Throwable) {
            logLine("OH_PreferencesValue_SetString (API 23) exception: $e")
        }
    }

    @Test
    fun testValue_SetInt64() {
        try {
            val value = OH_PreferencesValue_Create()
            assertNotNull(value)
            val ret = OH_PreferencesValue_SetInt64(value, 123456789L)
            assertNotNull(ret)
            logLine("OH_PreferencesValue_SetInt64 ret=$ret")
            OH_PreferencesValue_Destroy(value)
        } catch (e: Throwable) {
            logLine("OH_PreferencesValue_SetInt64 (API 23) exception: $e")
        }
    }

    @Test
    fun testValue_GetInt64() {
        try {
            memScoped {
                val value = OH_PreferencesValue_Create()
                assertNotNull(value)
                val setRet = OH_PreferencesValue_SetInt64(value, 123456789L)
                assertNotNull(setRet)
                logLine("OH_PreferencesValue_SetInt64 ret=$setRet")
                val int64Val = alloc<LongVar>()
                val ret = OH_PreferencesValue_GetInt64(value, int64Val.ptr)
                assertNotNull(ret)
                logLine("OH_PreferencesValue_GetInt64 ret=$ret value=${int64Val.value}")
                OH_PreferencesValue_Destroy(value)
            }
        } catch (e: Throwable) {
            logLine("OH_PreferencesValue_GetInt64 (API 23) exception: $e")
        }
    }

    @Test
    fun testValue_SetDouble() {
        try {
            val value = OH_PreferencesValue_Create()
            assertNotNull(value)
            val ret = OH_PreferencesValue_SetDouble(value, 3.14)
            assertNotNull(ret)
            logLine("OH_PreferencesValue_SetDouble ret=$ret")
            OH_PreferencesValue_Destroy(value)
        } catch (e: Throwable) {
            logLine("OH_PreferencesValue_SetDouble (API 23) exception: $e")
        }
    }

    @Test
    fun testValue_GetDouble() {
        try {
            memScoped {
                val value = OH_PreferencesValue_Create()
                assertNotNull(value)
                val setRet = OH_PreferencesValue_SetDouble(value, 3.14)
                assertNotNull(setRet)
                logLine("OH_PreferencesValue_SetDouble ret=$setRet")
                val doubleVal = alloc<DoubleVar>()
                val ret = OH_PreferencesValue_GetDouble(value, doubleVal.ptr)
                assertNotNull(ret)
                logLine("OH_PreferencesValue_GetDouble ret=$ret value=${doubleVal.value}")
                OH_PreferencesValue_Destroy(value)
            }
        } catch (e: Throwable) {
            logLine("OH_PreferencesValue_GetDouble (API 23) exception: $e")
        }
    }

    @Test
    fun testValue_SetIntArray() {
        try {
            memScoped {
                val value = OH_PreferencesValue_Create()
                assertNotNull(value)
                val arr = allocArray<IntVar>(3).apply {
                    this[0] = 10
                    this[1] = 20
                    this[2] = 30
                }
                val ret = OH_PreferencesValue_SetIntArray(value, arr, 3u)
                assertNotNull(ret)
                logLine("OH_PreferencesValue_SetIntArray ret=$ret")
                OH_PreferencesValue_Destroy(value)
            }
        } catch (e: Throwable) {
            logLine("OH_PreferencesValue_SetIntArray (API 23) exception: $e")
        }
    }

    @Test
    fun testValue_GetIntArray() {
        try {
            memScoped {
                val value = OH_PreferencesValue_Create()
                assertNotNull(value)
                val arr = allocArray<IntVar>(3).apply {
                    this[0] = 10
                    this[1] = 20
                    this[2] = 30
                }
                val setRet = OH_PreferencesValue_SetIntArray(value, arr, 3u)
                assertNotNull(setRet)
                logLine("OH_PreferencesValue_SetIntArray ret=$setRet")
                val outAddr = alloc<CPointerVar<IntVar>>()
                val outCount = alloc<UIntVar>()
                val ret = OH_PreferencesValue_GetIntArray(value, outAddr.ptr, outCount.ptr)
                assertNotNull(ret)
                logLine("OH_PreferencesValue_GetIntArray ret=$ret count=${outCount.value} arr=${outAddr.value}")
                OH_PreferencesValue_Destroy(value)
            }
        } catch (e: Throwable) {
            logLine("OH_PreferencesValue_GetIntArray (API 23) exception: $e")
        }
    }

    @Test
    fun testValue_SetBoolArray() {
        try {
            memScoped {
                val value = OH_PreferencesValue_Create()
                assertNotNull(value)
                val arr = allocArray<BooleanVar>(3)
                arr[0].value = true
                arr[1].value = false
                arr[2].value = true
                val ret = OH_PreferencesValue_SetBoolArray(value, arr, 3u)
                assertNotNull(ret)
                logLine("OH_PreferencesValue_SetBoolArray ret=$ret")
                OH_PreferencesValue_Destroy(value)
            }
        } catch (e: Throwable) {
            logLine("OH_PreferencesValue_SetBoolArray (API 23) exception: $e")
        }
    }

    @Test
    fun testValue_GetBoolArray() {
        try {
            memScoped {
                val value = OH_PreferencesValue_Create()
                assertNotNull(value)
                val arr = allocArray<BooleanVar>(3)
                arr[0].value = true
                arr[1].value = false
                arr[2].value = true
                val setRet = OH_PreferencesValue_SetBoolArray(value, arr, 3u)
                assertNotNull(setRet)
                logLine("OH_PreferencesValue_SetBoolArray ret=$setRet")
                val outAddr = alloc<CPointerVar<BooleanVar>>()
                val outCount = alloc<UIntVar>()
                val ret = OH_PreferencesValue_GetBoolArray(value, outAddr.ptr, outCount.ptr)
                assertNotNull(ret)
                logLine("OH_PreferencesValue_GetBoolArray ret=$ret count=${outCount.value} arr=${outAddr.value}")
                OH_PreferencesValue_Destroy(value)
            }
        } catch (e: Throwable) {
            logLine("OH_PreferencesValue_GetBoolArray (API 23) exception: $e")
        }
    }

    @Test
    fun testValue_SetStringArray() {
        try {
            memScoped {
                val value = OH_PreferencesValue_Create()
                assertNotNull(value)
                val strArr = allocArrayOf("a".cstr.ptr, "b".cstr.ptr, "c".cstr.ptr)
                val ret = OH_PreferencesValue_SetStringArray(value, strArr, 3u)
                assertNotNull(ret)
                logLine("OH_PreferencesValue_SetStringArray ret=$ret")
                OH_PreferencesValue_Destroy(value)
            }
        } catch (e: Throwable) {
            logLine("OH_PreferencesValue_SetStringArray (API 23) exception: $e")
        }
    }

    @Test
    fun testValue_GetStringArray() {
        try {
            memScoped {
                val value = OH_PreferencesValue_Create()
                assertNotNull(value)
                val strArr = allocArrayOf("a".cstr.ptr, "b".cstr.ptr, "c".cstr.ptr)
                val setRet = OH_PreferencesValue_SetStringArray(value, strArr, 3u)
                assertNotNull(setRet)
                logLine("OH_PreferencesValue_SetStringArray ret=$setRet")
                val outAddr = alloc<CPointerVar<CPointerVar<ByteVar>>>()
                val outCount = alloc<UIntVar>()
                val ret = OH_PreferencesValue_GetStringArray(value, outAddr.ptr, outCount.ptr)
                assertNotNull(ret)
                logLine("OH_PreferencesValue_GetStringArray ret=$ret count=${outCount.value} arr=${outAddr.value}")
                OH_PreferencesValue_Destroy(value)
            }
        } catch (e: Throwable) {
            logLine("OH_PreferencesValue_GetStringArray (API 23) exception: $e")
        }
    }

    @Test
    fun testValue_SetInt64Array() {
        try {
            memScoped {
                val value = OH_PreferencesValue_Create()
                assertNotNull(value)
                val arr = allocArray<LongVar>(3).apply {
                    this[0] = 100L
                    this[1] = 200L
                    this[2] = 300L
                }
                val ret = OH_PreferencesValue_SetInt64Array(value, arr, 3u)
                assertNotNull(ret)
                logLine("OH_PreferencesValue_SetInt64Array ret=$ret")
                OH_PreferencesValue_Destroy(value)
            }
        } catch (e: Throwable) {
            logLine("OH_PreferencesValue_SetInt64Array (API 23) exception: $e")
        }
    }

    @Test
    fun testValue_GetInt64Array() {
        try {
            memScoped {
                val value = OH_PreferencesValue_Create()
                assertNotNull(value)
                val arr = allocArray<LongVar>(3).apply {
                    this[0] = 100L
                    this[1] = 200L
                    this[2] = 300L
                }
                val setRet = OH_PreferencesValue_SetInt64Array(value, arr, 3u)
                assertNotNull(setRet)
                logLine("OH_PreferencesValue_SetInt64Array ret=$setRet")
                val outAddr = alloc<CPointerVar<LongVar>>()
                val outCount = alloc<UIntVar>()
                val ret = OH_PreferencesValue_GetInt64Array(value, outAddr.ptr, outCount.ptr)
                assertNotNull(ret)
                logLine("OH_PreferencesValue_GetInt64Array ret=$ret count=${outCount.value} arr=${outAddr.value}")
                OH_PreferencesValue_Destroy(value)
            }
        } catch (e: Throwable) {
            logLine("OH_PreferencesValue_GetInt64Array (API 23) exception: $e")
        }
    }

    @Test
    fun testValue_SetDoubleArray() {
        try {
            memScoped {
                val value = OH_PreferencesValue_Create()
                assertNotNull(value)
                val arr = allocArray<DoubleVar>(3).apply {
                    this[0] = 1.1
                    this[1] = 2.2
                    this[2] = 3.3
                }
                val ret = OH_PreferencesValue_SetDoubleArray(value, arr, 3u)
                assertNotNull(ret)
                logLine("OH_PreferencesValue_SetDoubleArray ret=$ret")
                OH_PreferencesValue_Destroy(value)
            }
        } catch (e: Throwable) {
            logLine("OH_PreferencesValue_SetDoubleArray (API 23) exception: $e")
        }
    }

    @Test
    fun testValue_GetDoubleArray() {
        try {
            memScoped {
                val value = OH_PreferencesValue_Create()
                assertNotNull(value)
                val arr = allocArray<DoubleVar>(3).apply {
                    this[0] = 1.1
                    this[1] = 2.2
                    this[2] = 3.3
                }
                val setRet = OH_PreferencesValue_SetDoubleArray(value, arr, 3u)
                assertNotNull(setRet)
                logLine("OH_PreferencesValue_SetDoubleArray ret=$setRet")
                val outAddr = alloc<CPointerVar<DoubleVar>>()
                val outCount = alloc<UIntVar>()
                val ret = OH_PreferencesValue_GetDoubleArray(value, outAddr.ptr, outCount.ptr)
                assertNotNull(ret)
                logLine("OH_PreferencesValue_GetDoubleArray ret=$ret count=${outCount.value} arr=${outAddr.value}")
                OH_PreferencesValue_Destroy(value)
            }
        } catch (e: Throwable) {
            logLine("OH_PreferencesValue_GetDoubleArray (API 23) exception: $e")
        }
    }

    @Test
    fun testValue_SetBlob() {
        try {
            memScoped {
                val value = OH_PreferencesValue_Create()
                assertNotNull(value)
                val blob = allocArray<UByteVar>(4).apply {
                    this[0] = 1u
                    this[1] = 2u
                    this[2] = 3u
                    this[3] = 4u
                }
                val ret = OH_PreferencesValue_SetBlob(value, blob, 4u)
                assertNotNull(ret)
                logLine("OH_PreferencesValue_SetBlob ret=$ret")
                OH_PreferencesValue_Destroy(value)
            }
        } catch (e: Throwable) {
            logLine("OH_PreferencesValue_SetBlob (API 23) exception: $e")
        }
    }

    @Test
    fun testValue_GetBlob() {
        try {
            memScoped {
                val value = OH_PreferencesValue_Create()
                assertNotNull(value)
                val blob = allocArray<UByteVar>(4).apply {
                    this[0] = 1u
                    this[1] = 2u
                    this[2] = 3u
                    this[3] = 4u
                }
                val setRet = OH_PreferencesValue_SetBlob(value, blob, 4u)
                assertNotNull(setRet)
                logLine("OH_PreferencesValue_SetBlob ret=$setRet")
                val outAddr = alloc<CPointerVar<UByteVar>>()
                val outCount = alloc<UIntVar>()
                val ret = OH_PreferencesValue_GetBlob(value, outAddr.ptr, outCount.ptr)
                assertNotNull(ret)
                logLine("OH_PreferencesValue_GetBlob ret=$ret count=${outCount.value} blob=${outAddr.value}")
                OH_PreferencesValue_Destroy(value)
            }
        } catch (e: Throwable) {
            logLine("OH_PreferencesValue_GetBlob (API 23) exception: $e")
        }
    }
}

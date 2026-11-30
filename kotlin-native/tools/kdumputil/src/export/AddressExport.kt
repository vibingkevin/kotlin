/*
 * Copyright 2010-2026 JetBrains s.r.o. Use of this source code is governed by the Apache 2.0 license
 * that can be found in the LICENSE file.
 */

package export

import kdump.ObjectItem
import kdump.readDump
import kdump.RuntimeType
import kdump.StableRef
import kdump.Type
import java.io.File

/**
 * SR008 host-side machine-readable export:
 *  - `stableRefs <kdump>`: the StableRef table (`stableRefId objectId`, hex); the StableRef
 *    direction (ArkTS -> Kotlin) uses stableRefId as the alignment key.
 *  - `nativePtrs <kdump>`: NATIVE_PTR fields on object instances (`instanceAddr nativePtrValue`);
 *    the napi_reference direction (Kotlin -> ArkTS) matches nativePtrValue against the
 *    napi_reference addresses in the ArkTS snapshot with strict equality (normalize the kdump
 *    instance/field values and the rawheap_translator addresses to the same radix first).
 */
fun mainStableRefs(pathname: String) {
    val dump = kdumpFile(pathname)
    dump.items.filterIsInstance<StableRef>().forEach { ref ->
        println("0x%016x 0x%016x".format(ref.id.long, ref.objectId.long))
    }
}

fun mainNativePtrs(pathname: String) {
    val dump = kdumpFile(pathname)
    val types = dump.items.filterIsInstance<Type>().associateBy { it.id }
    for (item in dump.items.filterIsInstance<ObjectItem>()) {
        val type = types[item.typeId] ?: continue
        val body = type.body as? Type.Body.Object ?: continue
        val debug = body.debug ?: continue
        for (field in debug.fields) {
            if (field.type != RuntimeType.NATIVE_PTR) continue
            val value = readNativePtr(item, field.offset) ?: continue
            println("0x%016x 0x%016x".format(item.id.long, value.toLong()))
        }
    }
}

private fun kdumpFile(pathname: String) = File(pathname).readDump()

private fun readNativePtr(item: ObjectItem, offset: Int): ULong? {
    val bytes = item.byteArray
    if (offset < 0 || offset + 8 > bytes.size) return null
    var value = 0uL
    for (i in 7 downTo 0) { // little-endian
        value = (value shl 8) or (bytes[offset + i].toULong() and 0xFFuL)
    }
    return value
}

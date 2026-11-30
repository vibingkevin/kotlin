// WITH_STDLIB

/*
 * KOTLIN CODEGEN BOX SPEC TEST (POSITIVE)
 *
 * SPEC VERSION: 1.9-rfc+0.1
 * MAIN LINK: combine-test, declarations, classifier-declaration, class-declaration, inheritance-delegation -> paragraph 6 -> sentence 6
 * PRIMARY LINKS: declarations, property-declaration, delegated-property-declaration -> paragraph 6 -> sentence 6
 * NUMBER: 1
 * DESCRIPTION: mutable property with getValue and setValue delegates
 */

// TESTCASE NUMBER: 1
import kotlin.reflect.KProperty

class CustomDelegate<T>(private var value: T) {
    operator fun getValue(thisRef: Any?, property: KProperty<*>) = value
    operator fun setValue(thisRef: Any?, property: KProperty<*>, v: T) {
        value = v
    }
}

class Box {
    var x: Int by CustomDelegate(0)
}

fun box(): String {
    val result = Box().apply { x = 42 }.x
    if (result != 42) return "NOK"
    return "OK"
}

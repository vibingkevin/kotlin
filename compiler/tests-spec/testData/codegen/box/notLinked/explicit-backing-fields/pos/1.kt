// LANGUAGE: +ExplicitBackingFields
// WITH_STDLIB

/*
 * KOTLIN CODEGEN BOX NOT LINKED SPEC TEST (POSITIVE)
 *
 * SECTIONS: explicit-backing-fields
 * NUMBER: 1
 * DESCRIPTION: Explicit backing field whose type differs from the property type
 * ISSUES: KT-14663
 */

class Test {
    val numbers: List<Int> field: MutableList<Int>

    init {
        numbers = mutableListOf(1, 2, 3)
    }
}

fun box(): String {
    return if (Test().numbers == listOf(1, 2, 3)) "OK" else "FAIL"
}

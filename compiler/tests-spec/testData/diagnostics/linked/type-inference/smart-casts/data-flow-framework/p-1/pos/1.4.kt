// FIR_IDENTICAL
// DIAGNOSTICS: -UNUSED_VARIABLE -ASSIGNED_BUT_NEVER_ACCESSED_VARIABLE -UNUSED_VALUE -UNUSED_PARAMETER -UNUSED_EXPRESSION
// SKIP_TXT

/*
 * KOTLIN DIAGNOSTICS SPEC TEST (POSITIVE)
 *
 * SPEC VERSION: 1.9-rfc+0.1
 * MAIN LINK: type-inference, smart-casts, data-flow-framework -> paragraph 1 -> sentence 1
 * NUMBER: 4
 * DESCRIPTION: x as T transfer refines expression type after cast
 */

// TESTCASE NUMBER: 1
fun case_1(x: Any) {
    x as Int
    val y = x + 1
    println(y)
}

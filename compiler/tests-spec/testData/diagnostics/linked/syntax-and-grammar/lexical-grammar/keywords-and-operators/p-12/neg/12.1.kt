// FIR_IDENTICAL
// DIAGNOSTICS: -UNUSED_VARIABLE -ASSIGNED_BUT_NEVER_ACCESSED_VARIABLE -UNUSED_VALUE -UNUSED_PARAMETER -UNUSED_EXPRESSION
// SKIP_TXT

/*
 * KOTLIN DIAGNOSTICS SPEC TEST (NEGATIVE)
 *
 * SPEC VERSION: 1.9-rfc+0.1
 * MAIN LINK: syntax-and-grammar, lexical-grammar, keywords-and-operators -> paragraph 12 -> sentence 12
 * NUMBER: 1
 * DESCRIPTION: DIV token without right-hand operand causes parser error
 */

// TESTCASE NUMBER: 1
fun case1(): String {
    val x = 1 <!OVERLOAD_RESOLUTION_AMBIGUITY!>/<!>
    return "OK"
}

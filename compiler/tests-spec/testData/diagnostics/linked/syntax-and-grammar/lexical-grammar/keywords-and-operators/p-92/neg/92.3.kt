// FIR_IDENTICAL
// DIAGNOSTICS: -UNUSED_VARIABLE -ASSIGNED_BUT_NEVER_ACCESSED_VARIABLE -UNUSED_VALUE -UNUSED_PARAMETER -UNUSED_EXPRESSION
// SKIP_TXT

/*
 * KOTLIN DIAGNOSTICS SPEC TEST (NEGATIVE)
 *
 * SPEC VERSION: 1.9-rfc+0.1
 * MAIN LINK: syntax-and-grammar, lexical-grammar, keywords-and-operators -> paragraph 92 -> sentence 92
 * NUMBER: 3
 * DESCRIPTION: Incomplete return RETURN without expression in String function causes compile error
 */

// TESTCASE NUMBER: 1
fun brokenReturn92(): String {
    <!RETURN_TYPE_MISMATCH!>return<!>
    "OK"
}

fun case1(): String {
    return "OK"
}

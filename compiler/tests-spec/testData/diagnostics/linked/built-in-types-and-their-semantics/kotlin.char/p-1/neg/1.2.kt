// FIR_IDENTICAL
// DIAGNOSTICS: -UNUSED_VARIABLE -ASSIGNED_BUT_NEVER_ACCESSED_VARIABLE -UNUSED_VALUE -UNUSED_PARAMETER
// SKIP_TXT

/*
 * KOTLIN DIAGNOSTICS SPEC TEST (NEGATIVE)
 *
 * SPEC VERSION: 1.9-rfc+0.1
 * MAIN LINK: built-in-types-and-their-semantics, kotlin.char -> paragraph 1 -> sentence 1
 * NUMBER: 2
 * DESCRIPTION: kotlin.Char compareTo rejects non-matching operands
 * HELPERS: checkType
 */

// TESTCASE NUMBER: 1
fun case_1() {
    'a'.compareTo(<!ARGUMENT_TYPE_MISMATCH!>"x"<!>)
}


// TESTCASE NUMBER: 2
fun case_2() {
    'a'.compareTo(<!ARGUMENT_TYPE_MISMATCH!>true<!>)
}


// TESTCASE NUMBER: 3
fun case_3(c: Char) {
    c.compareTo(<!ARGUMENT_TYPE_MISMATCH!>Any()<!>)
}

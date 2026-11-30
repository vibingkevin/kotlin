// FIR_IDENTICAL
// DIAGNOSTICS: -UNUSED_VARIABLE -ASSIGNED_BUT_NEVER_ACCESSED_VARIABLE -UNUSED_VALUE -UNUSED_PARAMETER -UNUSED_EXPRESSION
// SKIP_TXT

/*
 * KOTLIN DIAGNOSTICS SPEC TEST (NEGATIVE)
 *
 * SPEC VERSION: 1.9-rfc+0.1
 * MAIN LINK: syntax-and-grammar, lexical-grammar, keywords-and-operators -> paragraph 43 -> sentence 43
 * NUMBER: 2
 * DESCRIPTION: Space in LE token as < = breaks LTEQ lexeme
 */

// TESTCASE NUMBER: 1
fun case1(): String {
    if (1 < <!SYNTAX!>=<!><!SYNTAX!><!> 2<!SYNTAX!>)<!> {
        <!RETURN_NOT_ALLOWED!>return<!> "OK"
    }
    return "NOK"
}

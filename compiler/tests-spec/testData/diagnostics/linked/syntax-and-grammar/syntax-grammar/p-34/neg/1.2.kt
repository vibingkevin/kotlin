// DIAGNOSTICS: -UNUSED_VARIABLE -ASSIGNED_BUT_NEVER_ACCESSED_VARIABLE -UNUSED_VALUE -UNUSED_PARAMETER -UNUSED_EXPRESSION
// SKIP_TXT

/*
 * KOTLIN DIAGNOSTICS SPEC TEST (NEGATIVE)
 *
 * SPEC VERSION: 1.9-rfc+0.1
 * MAIN LINK: syntax-and-grammar, syntax-grammar -> paragraph 34 -> sentence 1
 * NUMBER: 2
 * DESCRIPTION: functionBody invalid for loop in block
 */

// TESTCASE NUMBER: 1
package syntax.grammar.p34.neg2

fun case1(): Unit {
    <!ITERATOR_AMBIGUITY!>for (<!SYNTAX!><!>) { }<!>
}

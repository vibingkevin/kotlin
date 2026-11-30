// DIAGNOSTICS: -UNUSED_VARIABLE -ASSIGNED_BUT_NEVER_ACCESSED_VARIABLE -UNUSED_VALUE -UNUSED_PARAMETER -UNUSED_EXPRESSION
// SKIP_TXT

/*
 * KOTLIN DIAGNOSTICS SPEC TEST (NEGATIVE)
 *
 * SPEC VERSION: 1.9-rfc+0.1
 * MAIN LINK: syntax-and-grammar, syntax-grammar -> paragraph 29 -> sentence 1
 * NUMBER: 1
 * DESCRIPTION: anonymousInitializer invalid for loop in init block
 */

// TESTCASE NUMBER: 1
package syntax.grammar.p29.neg1

class Case1 {
    init {
        <!ITERATOR_AMBIGUITY!>for (<!SYNTAX!><!>) { }<!>
    }
}

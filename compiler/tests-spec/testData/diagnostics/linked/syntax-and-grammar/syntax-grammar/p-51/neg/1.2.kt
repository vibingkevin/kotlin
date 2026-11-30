// DISABLE_WITH_PARSER: LightTree
// DIAGNOSTICS: -UNUSED_VARIABLE -ASSIGNED_BUT_NEVER_ACCESSED_VARIABLE -UNUSED_VALUE -UNUSED_PARAMETER -UNUSED_EXPRESSION
// SKIP_TXT

/*
 * KOTLIN DIAGNOSTICS SPEC TEST (NEGATIVE)
 *
 * SPEC VERSION: 1.9-rfc+0.1
 * MAIN LINK: syntax-and-grammar, syntax-grammar -> paragraph 51 -> sentence 1
 * NUMBER: 2
 * DESCRIPTION: type missing type in nullableType
 */

// TESTCASE NUMBER: 1

package syntax.grammar.p51.neg2

val value: (<!SYNTAX!><!>)? = null

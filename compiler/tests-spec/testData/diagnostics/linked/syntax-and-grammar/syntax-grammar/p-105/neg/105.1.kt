// DIAGNOSTICS: -UNUSED_VARIABLE -ASSIGNED_BUT_NEVER_ACCESSED_VARIABLE -UNUSED_VALUE -UNUSED_PARAMETER -UNUSED_EXPRESSION
// SKIP_TXT

/*
 * KOTLIN DIAGNOSTICS SPEC TEST (NEGATIVE)
 *
 * SPEC VERSION: 1.9-rfc+0.1
 * MAIN LINK: syntax-and-grammar, syntax-grammar -> paragraph 105 -> sentence 105
 * PRIMARY LINKS: syntax-and-grammar, syntax-grammar -> paragraph 57 -> sentence 57
 * NUMBER: 1
 * DESCRIPTION: typeArguments unclosed type argument list
 */

// TESTCASE NUMBER: 1
package syntax.grammar.p105.neg1

fun <T> id(v: T): T = v

fun case1() { <!CANNOT_INFER_PARAMETER_TYPE, FUNCTION_CALL_EXPECTED, NO_VALUE_FOR_PARAMETER!>id<!><!OPERATOR_MODIFIER_REQUIRED!><<!>Int }

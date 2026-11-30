// FIR_IDENTICAL
// DIAGNOSTICS: -UNUSED_VARIABLE -UNUSED_PARAMETER -UNUSED_VALUE -UNUSED_EXPRESSION
// SKIP_TXT

/*
 * KOTLIN DIAGNOSTICS SPEC TEST (NEGATIVE)
 *
 * SPEC VERSION: 1.9-rfc+0.1
 * MAIN LINK: combine-test, declarations, classifier-declaration, class-declaration -> paragraph 367 -> sentence 367
 * declarations, declaration-visibility -> paragraph 367 -> sentence 367
 * declarations, property-declaration -> paragraph 367 -> sentence 367
 * NUMBER: 1
 * DESCRIPTION: assignment to public val with private set fails outside class
 */

// TESTCASE NUMBER: 1
class Counter { var count: Int = 0; private set }
fun test() { Counter().<!INVISIBLE_SETTER!>count<!> = 2 }

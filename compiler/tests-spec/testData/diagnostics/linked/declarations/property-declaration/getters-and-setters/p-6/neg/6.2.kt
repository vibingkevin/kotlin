// FIR_IDENTICAL
// DIAGNOSTICS: -UNUSED_VARIABLE -ASSIGNED_BUT_NEVER_ACCESSED_VARIABLE -UNUSED_VALUE -UNUSED_PARAMETER -UNUSED_EXPRESSION -NOTHING_TO_INLINE
// SKIP_TXT

/*
 * KOTLIN DIAGNOSTICS SPEC TEST (NEGATIVE)
 *
 * SPEC VERSION: 1.9-rfc+0.1
 * MAIN LINK: declarations, property-declaration, getters-and-setters -> paragraph 6 -> sentence 6
 * NUMBER: 2
 * DESCRIPTION: inline property cannot use lateinit
 */

// TESTCASE NUMBER: 1
class Holder {
    <!WRONG_MODIFIER_TARGET!>inline<!> lateinit <!INLINE_PROPERTY_WITH_BACKING_FIELD!>var value: String<!>
}

// FIR_IDENTICAL
// WITH_STDLIB
// DIAGNOSTICS: -UNUSED_VARIABLE -ASSIGNED_BUT_NEVER_ACCESSED_VARIABLE -UNUSED_VALUE -UNUSED_PARAMETER -UNUSED_EXPRESSION
// SKIP_TXT

/*
 * KOTLIN DIAGNOSTICS SPEC TEST (NEGATIVE)
 *
 * SPEC VERSION: 1.9-rfc+0.1
 * MAIN LINK: annotations, built-in-annotations, kotlin-opt-in -> paragraph 1 -> sentence 1
 * NUMBER: 1
 * DESCRIPTION: OptIn markerClass parameter must be KClass of Annotation
 */

// TESTCASE NUMBER: 1
@OptIn(<!ARGUMENT_TYPE_MISMATCH!>1<!>)
fun badOptIn17563() {}

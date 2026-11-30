// LANGUAGE: -AnnotationAllUseSiteTarget

/*
 * KOTLIN DIAGNOSTICS NOT LINKED SPEC TEST (NEGATIVE)
 *
 * SECTIONS: annotation-all-use-site-target
 * NUMBER: 1
 * DESCRIPTION: The all use-site target is an unsupported feature when disabled
 * ISSUES: KT-73256
 */

// TESTCASE NUMBER: 1

annotation class Default

<!UNSUPPORTED_FEATURE!>@all:Default<!>
class My(<!UNSUPPORTED_FEATURE!>@all:Default<!> val x: Int)

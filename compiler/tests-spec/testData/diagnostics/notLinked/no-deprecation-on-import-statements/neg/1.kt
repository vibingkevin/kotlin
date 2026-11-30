// LANGUAGE: -NoDeprecationOnImportStatements

/*
 * KOTLIN DIAGNOSTICS NOT LINKED SPEC TEST (NEGATIVE)
 *
 * SECTIONS: no-deprecation-on-import-statements
 * NUMBER: 1
 * DESCRIPTION: Import of a deprecated top-level class reports deprecation on the import statement when the feature is disabled
 * ISSUES: KT-52673
 */

// TESTCASE NUMBER: 1

import <!DEPRECATION!>DeprecatedClass<!>

@Deprecated("obsolete")
class DeprecatedClass

fun foo() {}

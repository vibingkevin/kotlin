// LANGUAGE: +NoDeprecationOnImportStatements

/*
 * KOTLIN DIAGNOSTICS NOT LINKED SPEC TEST (POSITIVE)
 *
 * SECTIONS: no-deprecation-on-import-statements
 * NUMBER: 1
 * DESCRIPTION: Import of a deprecated top-level class does not report deprecation on the import statement
 * ISSUES: KT-52673
 */

import DeprecatedClass

@Deprecated("obsolete")
class DeprecatedClass

fun foo() {}

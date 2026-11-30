// LANGUAGE: +AllowReturnInExpressionBodyWithExplicitType

/*
 * KOTLIN CODEGEN BOX NOT LINKED SPEC TEST (POSITIVE)
 *
 * SECTIONS: return-in-expression-body
 * NUMBER: 1
 * DESCRIPTION: Return statement in expression body with explicit return type
 * ISSUES: KT-76926
 */

fun box(): String = return "OK"

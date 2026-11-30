// LANGUAGE: +NameBasedDestructuring -LocalVariableTargetedAnnotationOnDestructuring

/*
 * KOTLIN DIAGNOSTICS NOT LINKED SPEC TEST (NEGATIVE)
 *
 * SECTIONS: local-variable-targeted-annotation-on-destructuring
 * NUMBER: 1
 * DESCRIPTION: Local variable targeted annotations are not applicable on destructuring declarations when the feature is disabled
 * ISSUES: KT-81408
 */

// TESTCASE NUMBER: 1

@Target(AnnotationTarget.LOCAL_VARIABLE)
annotation class Ann

data class Foo(val x: String)

fun bar(foo: Foo) {
    <!WRONG_ANNOTATION_TARGET!>@Ann<!> val (x) = foo
    <!WRONG_ANNOTATION_TARGET!>@Ann<!> val [b] = foo
    <!WRONG_ANNOTATION_TARGET!>@Ann<!> [val c] = foo
    <!WRONG_ANNOTATION_TARGET!>@Ann<!> (val y = x) = foo
}

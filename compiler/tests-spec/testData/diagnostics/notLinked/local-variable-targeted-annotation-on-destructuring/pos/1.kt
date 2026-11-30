// LANGUAGE: +NameBasedDestructuring +LocalVariableTargetedAnnotationOnDestructuring

/*
 * KOTLIN DIAGNOSTICS NOT LINKED SPEC TEST (POSITIVE)
 *
 * SECTIONS: local-variable-targeted-annotation-on-destructuring
 * NUMBER: 1
 * DESCRIPTION: Local variable targeted annotations are applicable on destructuring declarations
 * ISSUES: KT-81408
 */

@Target(AnnotationTarget.LOCAL_VARIABLE)
annotation class Ann

data class Foo(val x: String)

fun bar(foo: Foo) {
    @Ann val (x) = foo
    @Ann val [b] = foo
    @Ann [val c] = foo
    @Ann (val y = x) = foo
}

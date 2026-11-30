// LANGUAGE: +CheckLambdaAgainstTypeVariableContradictionInResolution

/*
 * KOTLIN DIAGNOSTICS NOT LINKED SPEC TEST (NEGATIVE)
 *
 * SECTIONS: generic-function-overload-resolution
 * NUMBER: 1
 * DESCRIPTION: Overload resolution still reports ambiguity when a lambda matches both a type variable and its function type
 * ISSUES: KT-58310
 */

// TESTCASE NUMBER: 1

class Box<T>

fun <T> foo(box: Box<T>, value: T) {}
fun <T> foo(box: Box<T>, value: () -> T) {}

fun <T> Box<T>.qux(value: T) {}
fun <T> Box<T>.qux(value: () -> T) {}

fun test(box: Box<Any>) {
    <!OVERLOAD_RESOLUTION_AMBIGUITY!>foo<!>(box) { "hello" }
    box.<!OVERLOAD_RESOLUTION_AMBIGUITY!>qux<!> { "hello" }
}

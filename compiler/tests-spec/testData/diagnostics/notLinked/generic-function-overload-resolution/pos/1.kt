// LANGUAGE: +CheckLambdaAgainstTypeVariableContradictionInResolution

/*
 * KOTLIN DIAGNOSTICS NOT LINKED SPEC TEST (POSITIVE)
 *
 * SECTIONS: generic-function-overload-resolution
 * NUMBER: 1
 * DESCRIPTION: Overload resolution selects the functional overload when a lambda does not contradict the fixed type variable
 * ISSUES: KT-58310
 */

class Box<T>

fun <T> foo(box: Box<T>, value: T) {}
fun <T> foo(box: Box<T>, value: () -> T) {}

fun <T> Box<T>.qux(value: T) {}
fun <T> Box<T>.qux(value: () -> T) {}

fun test(box: Box<String>) {
    foo(box) { "hello" }
    box.qux { "hello" }
}

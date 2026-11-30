// LANGUAGE: +ImprovedExhaustivenessChecksIn21
// WITH_STDLIB

/*
 * KOTLIN CODEGEN BOX NOT LINKED SPEC TEST (POSITIVE)
 *
 * SECTIONS: sealed-upper-bound-when-exhaustiveness
 * NUMBER: 1
 * DESCRIPTION: A when expression on a type parameter with a sealed upper bound is exhaustive and produces correct code
 * ISSUES: KT-21908
 */

sealed interface SealedI
class A(val x: Int): SealedI
class B: SealedI

fun <T: SealedI> test(v: T) = when (v) {
    is A -> v.x
    is B -> 2
}

fun box(): String {
    if (test(A(1)) != 1) return "FAIL 1"
    if (test(B()) != 2) return "FAIL 2"
    return "OK"
}

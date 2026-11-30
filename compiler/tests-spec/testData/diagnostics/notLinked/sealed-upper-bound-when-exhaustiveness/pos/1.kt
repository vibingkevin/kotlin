// LANGUAGE: +ImprovedExhaustivenessChecksIn21

/*
 * KOTLIN DIAGNOSTICS NOT LINKED SPEC TEST (POSITIVE)
 *
 * SECTIONS: sealed-upper-bound-when-exhaustiveness
 * NUMBER: 1
 * DESCRIPTION: A when expression on a type parameter with a sealed upper bound is exhaustive over all subtypes
 * ISSUES: KT-21908
 */

sealed interface SealedI
class A: SealedI
class B: SealedI

fun <T: SealedI> test(v: T) = when (v) {
    is A -> 1
    is B -> 2
}

// LANGUAGE: +DataFlowBasedExhaustiveness

/*
 * KOTLIN CODEGEN BOX NOT LINKED SPEC TEST (POSITIVE)
 *
 * SECTIONS: data-flow-based-exhaustiveness
 * NUMBER: 1
 * DESCRIPTION: Exhaustive when over sealed class after data-flow narrowing
 * ISSUES: KT-76635
 */

sealed class Variants {
    object A : Variants()
    object B : Variants()
    object C : Variants()
}

fun test(v: Variants): String {
    if (v is Variants.A) return "A"
    return when (v) {
        Variants.B -> "B"
        Variants.C -> "C"
    }
}

fun box(): String {
    if (test(Variants.A) != "A") return "FAIL 1"
    if (test(Variants.B) != "B") return "FAIL 2"
    if (test(Variants.C) != "C") return "FAIL 3"
    return "OK"
}

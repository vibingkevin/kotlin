// LANGUAGE: +MultiDollarInterpolation

/*
 * KOTLIN CODEGEN BOX NOT LINKED SPEC TEST (POSITIVE)
 *
 * SECTIONS: multi-dollar-interpolation
 * NUMBER: 1
 * DESCRIPTION: Multi-dollar string interpolation with different dollar prefix lengths
 * ISSUES: KT-2425
 */

fun box(): String {
    val value = "OK"
    if ($"$value" != "OK") return "FAIL 1"
    if ($$"$$value" != "OK") return "FAIL 2"
    if ($$$$"$$$$value" != "OK") return "FAIL 3"
    if ($$"$value" != "\$value") return "FAIL 4"
    return "OK"
}

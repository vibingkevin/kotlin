@file:OptIn(ExperimentalVersionOverloading::class)

/*
 * KOTLIN DIAGNOSTICS NOT LINKED SPEC TEST (POSITIVE)
 *
 * SECTIONS: versioned-overloads
 * NUMBER: 1
 * DESCRIPTION: Versioned overloads via @IntroducedAt are valid with ascending versions and default values
 * ISSUES: KT-80852
 */

class C {
    fun foo(
        a: Int,
        @IntroducedAt("1") a1: Int = 1,
        @IntroducedAt("2") b: Int = a + a1,
    ) { }
}

@file:OptIn(ExperimentalVersionOverloading::class)

/*
 * KOTLIN DIAGNOSTICS NOT LINKED SPEC TEST (NEGATIVE)
 *
 * SECTIONS: versioned-overloads
 * NUMBER: 1
 * DESCRIPTION: @IntroducedAt is rejected on non-optional parameters and default values cannot depend on later versions
 * ISSUES: KT-80852
 */

// TESTCASE NUMBER: 1

class C {
    fun foo(
        <!INVALID_VERSIONING_ON_NON_OPTIONAL!>@IntroducedAt("1")<!> a: Int,
        @IntroducedAt("2") b: Int = 2,
    ) { }
}

fun bar(@IntroducedAt("1") x: Int = 10, y: Int = <!INVALID_DEFAULT_VALUE_DEPENDENCY!>x<!>) {}

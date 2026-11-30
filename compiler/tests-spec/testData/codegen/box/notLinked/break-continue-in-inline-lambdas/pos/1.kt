// LANGUAGE: +BreakContinueInInlineLambdas

/*
 * KOTLIN CODEGEN BOX NOT LINKED SPEC TEST (POSITIVE)
 *
 * SECTIONS: break-continue-in-inline-lambdas
 * NUMBER: 1
 * DESCRIPTION: Non-local break inside lambda passed to an inline function
 * ISSUES: KT-1436
 */

inline fun foo(block: () -> Unit) { block() }

fun box(): String {
    while (true) {
        foo { break }
        return "FAIL"
    }
    return "OK"
}

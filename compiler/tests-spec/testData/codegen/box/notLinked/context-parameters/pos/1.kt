// LANGUAGE: +ContextParameters

/*
 * KOTLIN CODEGEN BOX NOT LINKED SPEC TEST (POSITIVE)
 *
 * SECTIONS: context-parameters
 * NUMBER: 1
 * DESCRIPTION: Context parameter used inside a local function
 * ISSUES: KT-72222
 */

fun box(): String {
    context(s: String)
    fun f() = s

    return with("OK") {
        f()
    }
}

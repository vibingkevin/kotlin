// LANGUAGE: +ContextParameters +ExplicitContextArguments

/*
 * KOTLIN CODEGEN BOX NOT LINKED SPEC TEST (POSITIVE)
 *
 * SECTIONS: explicit-context-arguments
 * NUMBER: 1
 * DESCRIPTION: Explicitly passing a context argument to a context-parameterized function
 * ISSUES: KT-81684
 */

class Scope(val name: String)

interface Interface {
    fun foo(): String

    context(scope: Scope)
    fun foo(): String
}

class ClassBoth : Interface {
    override fun foo() = "O"

    context(scope: Scope)
    override fun foo() = "K"
}

fun box(): String {
    val c = ClassBoth()
    return c.foo() + c.foo(scope = Scope(""))
}

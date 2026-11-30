// LANGUAGE: +NestedTypeAliases

/*
 * KOTLIN CODEGEN BOX NOT LINKED SPEC TEST (POSITIVE)
 *
 * SECTIONS: nested-type-aliases
 * NUMBER: 1
 * DESCRIPTION: Type alias declared inside a class body
 * ISSUES: KT-45285
 */

class Foo {
    class Bar(val x: String)

    typealias Alias = Bar
}

fun box(): String {
    val value = Foo.Alias("OK")
    return if (value.x == "OK") "OK" else "FAIL"
}

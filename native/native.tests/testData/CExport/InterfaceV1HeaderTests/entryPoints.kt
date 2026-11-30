package entry.points

fun commonFunction() = Unit

val targetProperty = 42

fun omittedFunction() = Unit

val omittedProperty = 0

class Foo {
    fun selectedFunction() = Unit

    val selectedProperty = 1

    fun omittedFunction() = Unit

    val omittedProperty = 0
}

class Wildcard {
    fun includedFunction() = Unit

    val includedProperty = 2
}

// WITH_STDLIB

/*
 * KOTLIN CODEGEN BOX SPEC TEST (POSITIVE)
 *
 * SPEC VERSION: 1.9-rfc+0.1
 * MAIN LINK: combine-test, declarations, classifier-declaration, class-declaration -> paragraph 252 -> sentence 252
 * PRIMARY LINKS: declarations, declarations-with-type-parameters -> paragraph 252 -> sentence 252
 *                expressions, object-literals, functional-interface-lambda-literals -> paragraph 252 -> sentence 252
 *                inheritance, inheriting -> paragraph 252 -> sentence 252
 * NUMBER: 1
 * DESCRIPTION: a fun interface may declare a type parameter and be constructed via SAM lambda with a fixed type argument; contrasts with interface-declaration p-19 non-generic fun interface and with p-231 non-fun generic interface producers
 */

// TESTCASE NUMBER: 1
fun interface Runner<T> {
    fun run(t: T): T
}

class IntRunner : Runner<Int> {
    override fun run(t: Int): Int = t
}

class StringRunner : Runner<String> {
    override fun run(t: String): String = t.uppercase()
}

fun box(): String {
    if (IntRunner().run(9) != 9) return "NOK: class-runner"
    if (StringRunner().run("ab") != "AB") return "NOK: class-string"

    val viaObject: Runner<Int> = object : Runner<Int> {
        override fun run(t: Int): Int = t * 2
    }
    if (viaObject.run(3) != 6) return "NOK: object-runner"

    val viaSam: Runner<Int> = Runner { it + 1 }
    if (viaSam.run(1) != 2) return "NOK: sam-runner"
    return "OK"
}

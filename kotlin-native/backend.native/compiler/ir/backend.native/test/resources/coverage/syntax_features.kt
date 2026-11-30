import kotlin.jvm.JvmInline

// Test source for CoverageRegionCollector IR tests (compiled to klib with -Xcoverage -g).
// Line markers in comments refer to 1-based source lines in this file after compilation.

fun whenFeature(x: Int): Int {
    return when (x) {
        1 -> 10
        2 -> 20
        else -> 30
    }
}

fun whileFeature(n: Int): Int {
    var i = 0
    var sum = 0
    while (i < n) {
        sum += i
        i++
    }
    return sum
}

fun ifFeature(x: Int): String {
    return if (x > 0) {
        "pos"
    } else {
        "non-pos"
    }
}

fun returnFeature(): Int {
    if (true) return 42
    return 0
}

fun tryFeature(mayThrow: Boolean): Int {
    return try {
        if (mayThrow) throw IllegalStateException("fail")
        100
    } catch (_: IllegalStateException) {
        200
    }
}

class C(val v: Int) {
    fun method(): Int {
        return v + 1
    }
}

class WithInit {
    val counter: Int = 40

    init {
        counter + 1
    }

    fun localFunFeature(): Int {
        fun localAdd(a: Int, b: Int): Int = a + b
        return localAdd(counter, 2)
    }
}

class WithSecondary(val n: Int) {
    constructor(label: String) : this(label.length)
}

fun lambdaFeature(): Int {
    val double = { x: Int -> x * 2 }
    return double(21)
}

inline fun inlineLambdaHelper(value: Int, transform: (Int) -> Int): Int =
    if (value > 0) transform(value) else -value

fun inlineLambdaFeature(value: Int): Int = inlineLambdaHelper(value) { it + 1 }

inline fun inlineLocalLambdaHelper(value: Int, transform: (Int) -> Int): Int {
    val deferred = { input: Int -> if (input > 0) input + value else -input }
    return transform(deferred(value))
}

fun inlineLocalLambdaFeature(value: Int): Int = inlineLocalLambdaHelper(value) { it + 1 }

fun doWhileFeature(limit: Int): Int {
    var value = 0
    do {
        value++
        if (value == 2) continue
        if (value > limit) break
    } while (value < limit)
    return value
}

fun forFeature(values: List<Int>): Int {
    var sum = 0
    for (value in values) {
        if (value < 0) continue
        if (value > 10) break
        sum += value
    }
    return sum
}

fun safeCallAndElvisFeature(value: String?): Int = value?.length ?: -1

fun elvisFeature(value: Int?): Int = value ?: 7

fun nonNullAssertionFeature(value: String?): Int = value!!.length

fun scopeFunctionsFeature(values: MutableList<Int>): Int {
    val first = values.firstOrNull()?.let { it + 1 } ?: 0
    val transformed = run { first.also { values.add(it) } }
    with(values) {
        apply { add(transformed) }
        also { add(size) }
    }
    return transformed
}

fun stringTemplateAndBuilderFeature(value: Int): String = buildString {
    append("value=$value")
    append(if (value > 0) " positive" else " non-positive")
    append(
        """
            line one: $value
            line two: ${value * 2}
        """.trimIndent()
    )
}

fun collectionOperationsFeature(values: List<Int>): List<Int> =
    values.filter { it > 0 }.map { it * 2 }.also { mapped ->
        mapped.any { it > 10 }
        mapped.all { it > 0 }
        mapped.firstOrNull()
    }

@JvmInline
value class CheckedValue(val value: Int) {
    init {
        require(value >= 0)
    }
}

fun valueClassFeature(value: Int): Int = CheckedValue(value).value

suspend fun suspendFeature(value: Int): Int = if (value > 0) value else -value

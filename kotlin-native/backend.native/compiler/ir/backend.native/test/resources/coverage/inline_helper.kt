// Companion file for cross-file inline region tests.

inline fun inlineDouble(x: Int, combine: (Int) -> Int = { it * 2 }): Int = combine(x)

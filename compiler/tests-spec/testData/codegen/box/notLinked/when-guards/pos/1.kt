// LANGUAGE: +WhenGuards
// WITH_STDLIB

/*
 * KOTLIN CODEGEN BOX NOT LINKED SPEC TEST (POSITIVE)
 *
 * SECTIONS: when-guards
 * NUMBER: 1
 * DESCRIPTION: When guards on a sealed interface subject
 * ISSUES: KT-13626
 */

sealed interface Status {
    data object Loading : Status
    data class Ok(val info: List<String>) : Status
    data class Error(val isCritical: Boolean) : Status
}

fun render(status: Status): String = when (status) {
    Status.Loading -> "loading"
    is Status.Ok if status.info.isEmpty() -> "no data"
    is Status.Ok -> status.info.joinToString()
    is Status.Error if status.isCritical -> "critical"
    else -> "unknown"
}

fun box(): String {
    if (render(Status.Loading) != "loading") return "FAIL 1"
    if (render(Status.Ok(emptyList())) != "no data") return "FAIL 2"
    if (render(Status.Ok(listOf("info"))) != "info") return "FAIL 3"
    if (render(Status.Error(true)) != "critical") return "FAIL 4"
    if (render(Status.Error(false)) != "unknown") return "FAIL 5"
    return "OK"
}

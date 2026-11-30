// FIR_IDENTICAL
// WITH_STDLIB
// DIAGNOSTICS: -UNUSED_VARIABLE -ASSIGNED_BUT_NEVER_ACCESSED_VARIABLE -UNUSED_VALUE -UNUSED_PARAMETER -UNUSED_EXPRESSION
// SKIP_TXT

/*
 * KOTLIN DIAGNOSTICS SPEC TEST (NEGATIVE)
 *
 * SPEC VERSION: 1.9-rfc+0.1
 * MAIN LINK: asynchronous-programming-with-coroutines, implementation-details, continuation-interception -> paragraph 2 -> sentence 2
 * NUMBER: 1
 * DESCRIPTION: ContinuationInterceptor interceptContinuation return type must match
 */

import kotlin.coroutines.*

// TESTCASE NUMBER: 1
fun case_1() {

    class BadFullInterceptor18143 : AbstractCoroutineContextElement(ContinuationInterceptor), ContinuationInterceptor {
        override fun <T> interceptContinuation(continuation: Continuation<T>): Continuation<T> {
            val wrong: Continuation<String> = object : Continuation<String> {
                override val context: CoroutineContext = continuation.context
                override fun resumeWith(result: Result<String>) {}
            }
            return <!RETURN_TYPE_MISMATCH!>wrong<!>
        }

        override fun releaseInterceptedContinuation(continuation: Continuation<*>) {}
    }
}

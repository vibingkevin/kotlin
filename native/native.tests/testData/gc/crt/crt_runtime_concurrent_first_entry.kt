// KIND: STANDALONE_NO_TR
// ENTRY_POINT: crt.runtime.concurrentfirstentry.main
// DISABLE_NATIVE: gcType=NOOP
// -opt in FREE_COMPILER_ARGS conflicts with the -g that DEBUG mode adds.
// DISABLE_NATIVE: optimizationMode=DEBUG
// DISABLE_NATIVE: optimizationMode=NO
// OUTPUT_REGEX: OK[\r\n]+
// FREE_COMPILER_ARGS: -nomain -opt -opt-in=kotlin.native.runtime.NativeRuntimeApi,kotlin.native.internal.InternalForKotlinNative,kotlin.experimental.ExperimentalNativeApi,kotlinx.cinterop.ExperimentalForeignApi -Xallocator=crt -Xbinary=gc=cmc -Xbinary=globalDataLazyInit=true -Xbinary=runtimeAssertionsMode=panic -Xbinary=verifyKotlinStack=true -friend-modules=$KOTLIN_NATIVE_DISTRIBUTION$/klib/common/stdlib

// Race native threads through first runtime initialization, then check fresh
// thread registration, nested callbacks, caught exceptions and cleaner progress.

// MODULE: cinterop
// FILE: first_entry_bridge.def
package = first_entry_bridge
headerFilter = NOTHING
---
#include <errno.h>
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <time.h>
#include <unistd.h>

void Kotlin_initRuntimeIfNeeded(void);
void Kotlin_mm_switchThreadStateRunnable(void);
void Kotlin_mm_switchThreadStateNative(void);
void SaveX28(void);
void RestoreX28(void);
int TestFirstEntry_enter(int);
int TestFirstEntry_nested(int);
void TestFirstEntry_createCleaner(void);
void TestFirstEntry_releaseCleaner(void);
void TestFirstEntry_collect(void);
int TestFirstEntry_finalizersRun(void);

static void require(int condition, const char* message) {
    if (!condition) {
        fprintf(stderr, "%s\n", message);
        abort();
    }
}

// Follow the native entry protocol, including x28 preservation.
static void enter_kotlin(void) {
    SaveX28();
    Kotlin_initRuntimeIfNeeded();
    Kotlin_mm_switchThreadStateRunnable();
}

static void leave_kotlin(void) {
    Kotlin_mm_switchThreadStateNative();
    RestoreX28();
}

static int nested_callback(int value) {
    enter_kotlin();
    int result = TestFirstEntry_enter(value);
    leave_kotlin();
    return result;
}

static pthread_mutex_t mutex = PTHREAD_MUTEX_INITIALIZER;
static pthread_cond_t condition = PTHREAD_COND_INITIALIZER;
static int ready = 0;
static int start = 0;
static int finished = 0;

// Bound initialization and finalizer progress from a thread that stays native.
static void* watchdog(void* unused) {
    struct timespec deadline;
    require(clock_gettime(CLOCK_REALTIME, &deadline) == 0, "watchdog clock failed");
    deadline.tv_sec += 20;
    pthread_mutex_lock(&mutex);
    while (!finished) {
        int status = pthread_cond_timedwait(&condition, &mutex, &deadline);
        if (status == ETIMEDOUT) {
            fprintf(stderr, "concurrent Kotlin initialization or finalization timed out\n");
            _Exit(2);
        }
        require(status == 0, "watchdog wait failed");
    }
    pthread_mutex_unlock(&mutex);
    return NULL;
}

static void* first_entry(void* argument) {
    int value = *(int*)argument;
    pthread_mutex_lock(&mutex);
    ++ready;
    pthread_cond_broadcast(&condition);
    while (!start) pthread_cond_wait(&condition, &mutex);
    pthread_mutex_unlock(&mutex);

    enter_kotlin();
    for (int call = 0; call < 4; ++call) {
        require(TestFirstEntry_enter(value + call) == 64 * (value + call), "Kotlin entry returned bad data");
    }
    leave_kotlin();
    return NULL;
}

static void enter_concurrently(void) {
    enum { THREADS = 16 };
    pthread_t threads[THREADS];
    int arguments[THREADS];
    ready = 0;
    start = 0;
    for (int i = 0; i < THREADS; ++i) {
        arguments[i] = i;
        require(pthread_create(&threads[i], NULL, first_entry, &arguments[i]) == 0, "thread creation failed");
    }
    pthread_mutex_lock(&mutex);
    while (ready != THREADS) pthread_cond_wait(&condition, &mutex);
    start = 1;
    pthread_cond_broadcast(&condition);
    pthread_mutex_unlock(&mutex);
    for (int i = 0; i < THREADS; ++i) {
        require(pthread_join(threads[i], NULL) == 0, "thread join failed");
    }
}

// -nomain keeps the executable entry in C. All runtime static constructors have
// completed; Kotlin initialization starts only when the gated native threads enter.
__attribute__((used, retain)) int main(void) {
    pthread_t timer;
    require(pthread_create(&timer, NULL, watchdog, NULL) == 0, "watchdog creation failed");
    enter_concurrently();
    enter_concurrently(); // Fresh thread registration after global initialization.

    for (int i = 0; i < 100; ++i) {
        enter_kotlin();
        require(TestFirstEntry_nested(i) == 64 * i + 1, "nested callback or caught exception returned bad data");
        leave_kotlin();
    }
    enter_kotlin();
    TestFirstEntry_createCleaner();
    require(TestFirstEntry_finalizersRun() == 0, "reachable cleaner ran early");
    TestFirstEntry_releaseCleaner();
    leave_kotlin();

    int finalized = 0;
    for (int i = 0; i < 200 && finalized == 0; ++i) {
        enter_kotlin();
        TestFirstEntry_collect();
        finalized = TestFirstEntry_finalizersRun();
        leave_kotlin();
        usleep(10000);
    }
    require(finalized == 1, "cleaner did not run exactly once");
    pthread_mutex_lock(&mutex);
    finished = 1;
    pthread_cond_broadcast(&condition);
    pthread_mutex_unlock(&mutex);
    require(pthread_join(timer, NULL) == 0, "watchdog join failed");
    puts("OK");
    return 0;
}

// MODULE: main(cinterop)
// FILE: main.kt
@file:OptIn(kotlin.experimental.ExperimentalNativeApi::class, kotlin.native.runtime.NativeRuntimeApi::class, kotlinx.cinterop.ExperimentalForeignApi::class)

package crt.runtime.concurrentfirstentry

import first_entry_bridge.nested_callback
import kotlin.native.Retain
import kotlin.native.internal.ExportForCppRuntime
import kotlin.concurrent.AtomicInt
import kotlin.native.ref.Cleaner
import kotlin.native.ref.createCleaner
import kotlin.native.runtime.GC

private val initialized = Array(16) { it * 3 }
private val finalized = AtomicInt(0)
private var cleaner: Cleaner? = null

@Retain
@ExportForCppRuntime("TestFirstEntry_enter")
fun enter(value: Int): Int {
    check(initialized.indices.all { initialized[it] == it * 3 })
    val values = IntArray(64) { value + it }
    return values.sum() - 2016
}

@Retain
@ExportForCppRuntime("TestFirstEntry_createCleaner")
fun createFinalizableObject() {
    check(cleaner == null)
    cleaner = createCleaner(42) { value ->
        check(value == 42)
        finalized.incrementAndGet()
    }
}

@Retain
@ExportForCppRuntime("TestFirstEntry_releaseCleaner")
fun releaseFinalizableObject() {
    cleaner = null
}

@Retain
@ExportForCppRuntime("TestFirstEntry_collect")
fun collect() {
    GC.collect()
}

@Retain
@ExportForCppRuntime("TestFirstEntry_finalizersRun")
fun finalizersRun(): Int = finalized.value

@Retain
@ExportForCppRuntime("TestFirstEntry_nested")
fun nestedEntry(value: Int): Int {
    val nested = nested_callback(value)
    return try {
        throw IllegalStateException("nested value=$nested")
    } catch (e: IllegalStateException) {
        check(e.message == "nested value=$nested")
        nested + 1
    }
}
// Satisfy the harness's -entry main; the executable starts from the C main.
fun main() {
    error("This test must start from the native main")
}

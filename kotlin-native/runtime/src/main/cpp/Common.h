/*
 * Copyright 2010-2017 JetBrains s.r.o.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

#ifndef RUNTIME_COMMON_H
#define RUNTIME_COMMON_H

#define RUNTIME_NOTHROW __attribute__((nothrow))
#define RUNTIME_NORETURN __attribute__((noreturn))
#define RUNTIME_CONST __attribute__((const))
#define RUNTIME_PURE __attribute__((pure))

#if __has_attribute(retain)
// See https://youtrack.jetbrains.com/issue/KT-68640
#define RUNTIME_EXPORT __attribute__((used,retain))
#else
#define RUNTIME_EXPORT __attribute__((used))
#endif

#define RUNTIME_WEAK __attribute__((weak))
#define RUNTIME_NODEBUG __attribute__((nodebug))

#define ALWAYS_INLINE __attribute__((always_inline))
#define NO_INLINE __attribute__((noinline))
#define PERFORMANCE_INLINE __attribute__((annotate("performance_inline")))

// C++ declarations of Kotlin @ExportForCppRuntime callees. KotlinStubGenerator
// lowers this annotation to the real C-to-Kotlin boundary stub when precise
// stack maps are enabled. Keep it on declarations that have a Kotlin
// definition in the runtime; declaration-only helpers must remain untagged.
#ifdef ENABLE_STACKMAP
#define EXPORT_FOR_CPP_RUNTIME_DECL __attribute__((annotate("export_for_cpp_runtime_k"), used))
#else
#define EXPORT_FOR_CPP_RUNTIME_DECL
#endif

#define OPTNONE __attribute__((optnone))

#define THREAD_LOCAL_VARIABLE __thread

#define ARRAY_SIZE(a) (sizeof(a) / sizeof(a[0]))

#if KONAN_OBJC_INTEROP
#define KONAN_TYPE_INFO_HAS_WRITABLE_PART 1
#endif

#ifndef KONAN_COMPILER_INTERFACE
#define AS1
#else
#define AS1 __attribute__((address_space(1)))
#endif


#endif // RUNTIME_COMMON_H

/*
 * Copyright (C) 2026 Huawei Device Co., Ltd.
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

package kotlin.native.runtime

import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.native.internal.installCoroutineJobCompletionRegistrarHook
import kotlin.coroutines.native.internal.registerCoroutineJobCompletion
import kotlin.coroutines.native.internal.installCoroutineJobIdResolverHook
import kotlin.coroutines.native.internal.installCoroutineJobNameResolverHook
import kotlin.coroutines.native.internal.installCoroutineJobParentResolverHook

/**
 * Coroutine analysis: the application installs the kotlinx Job resolvers
 * (the stdlib cannot depend on kotlinx).
 *
 * Call before starting coroutine work; in Debug builds the probes write into the registry
 * once CDP `KMPCoroutine.enable` has been called.
 */
@NativeRuntimeApi
@SinceKotlin("2.2")
public object CoroutineAnalysis {
    /**
     * Resolves a collision-free stable id of the kotlinx Job from [CoroutineContext].
     * Object hash codes alone are not unique; SDK resolvers allocate positive 64-bit ids.
     * Return null for no Job; probes skip creation when an installed resolver returns no identity.
     * Without an installed resolver, probes use process-unique negative synthetic ids for
     * continuation lifetimes. These ids are independent of object addresses and are not kotlinx Job ids.
     */
    public fun installJobIdResolver(resolveId: (CoroutineContext) -> Long?) {
        installCoroutineJobIdResolverHook(resolveId)
    }

    /**
     * Resolves the parent Job id from [CoroutineContext]; null for a root Job or no Job.
     */
    public fun installJobParentResolver(resolveParentId: (CoroutineContext) -> Long?) {
        installCoroutineJobParentResolverHook(resolveParentId)
    }

    /**
     * Resolves the coroutine name (kotlinx `CoroutineName.name`) from [CoroutineContext].
     * Null for an unnamed Job; the registry then publishes an empty name and the panel falls back
     * to the Job id.
     */
    public fun installJobNameResolver(resolveName: (CoroutineContext) -> String?) {
        installCoroutineJobNameResolverHook(resolveName)
    }

    /**
     * Installs an observer for the actual Job termination, including completion after its children.
     * Return true only when the supplied callback will run once at that terminal transition; it may run
     * synchronously if the Job has already ended. Return false to use continuation completion.
     * The observer must not retain the coroutine context or continuation beyond the Job lifetime.
     */
    public fun installJobCompletionRegistrar(
        register: (context: CoroutineContext, onCompletion: (Throwable?) -> Unit) -> Boolean,
    ) {
        installCoroutineJobCompletionRegistrarHook { context, _, callback -> register(context, callback) }
    }

    /**
     * Installs an observer bridge that replaces older registrations without accumulating handlers.
     * [register] receives the process-monotonic registration sequence; ignore an older sequence
     * arriving after a newer one for the same Job. The callback contains no Job or context reference.
     */
    public fun installJobCompletionBridge(
        register: (context: CoroutineContext, registration: Long, onCompletion: (Throwable?) -> Unit) -> Boolean,
    ) {
        installCoroutineJobCompletionRegistrarHook(register)
    }

    /**
     * Subscribes [listener] to the terminal state of the Job in [context] through the completion
     * registrar that already owns the per-Job hook, so one Job does not accumulate a second
     * invokeOnCompletion per DFX subsystem.
     *
     * The subscription uses a reserved negative registration, so a bridge that replaces older
     * registrations keeps its coroutine-registry callback and dispatches to the auxiliary listener as
     * well. Returns false when no completion registrar is installed; the caller then installs its own
     * hook.
     */
    public fun registerJobCompletionListener(
        context: CoroutineContext,
        listener: (Throwable?) -> Unit,
    ): Boolean = registerCoroutineJobCompletion(context, JOB_COMPLETION_LISTENER_REGISTRATION, listener)

    private const val JOB_COMPLETION_LISTENER_REGISTRATION: Long = -1L

}

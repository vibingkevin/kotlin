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

#include "RuntimeDfxApi.h"

#include "coroutine/CoroutineRegistry.h"

namespace dfx {

void RuntimeDfxOnCoroutineEnable() noexcept
{
    coroutine::CoroutineRegistry::Instance().SetEnabled(true);
}

void RuntimeDfxOnCoroutineDisable() noexcept
{
    coroutine::CoroutineRegistry::Instance().SetEnabled(false);
}

bool RuntimeDfxGetJobTreeJson(char* buf, size_t cap) noexcept
{
    return coroutine::CoroutineRegistry::Instance().GetJobTreeJson(buf, cap);
}

std::string RuntimeDfxGetJobTreeJsonString()
{
    return coroutine::CoroutineRegistry::Instance().GetJobTreeJsonString();
}

CoroutineQueryResult RuntimeDfxGetJobTreeSnapshot()
{
    return coroutine::CoroutineRegistry::Instance().GetJobTreeSnapshot();
}

CoroutineQueryResult RuntimeDfxGetJobSnapshot(int64_t jobId)
{
    return coroutine::CoroutineRegistry::Instance().GetJobSnapshot(jobId);
}

CoroutineCollectionState RuntimeDfxGetCoroutineCollectionState() noexcept
{
    return coroutine::CoroutineRegistry::Instance().CollectionState();
}

bool RuntimeDfxGetJobJson(char* buf, size_t cap, int64_t jobId) noexcept
{
    return coroutine::CoroutineRegistry::Instance().GetJobJson(buf, cap, jobId);
}

std::string RuntimeDfxGetJobJsonString(int64_t jobId)
{
    return coroutine::CoroutineRegistry::Instance().GetJobJsonString(jobId);
}

bool RuntimeDfxIsCoroutineEnabled() noexcept
{
    return coroutine::CoroutineRegistry::Instance().IsEnabled();
}

bool RuntimeDfxIsJobRegistered(int64_t jobId) noexcept
{
    return coroutine::CoroutineRegistry::Instance().IsRegistered(jobId);
}

uint64_t RuntimeDfxGetCoroutineEvictedCount() noexcept
{
    return coroutine::CoroutineRegistry::Instance().EvictedCount();
}

size_t RuntimeDfxGetCoroutineTableCapacity() noexcept
{
    return coroutine::CoroutineRegistry::maxActive;
}

void RuntimeDfxOnJobCreated(long label, long jobId, long parentId) noexcept
{
    coroutine::CoroutineRegistry::Instance().OnJobCreated(label, jobId, parentId);
}

void RuntimeDfxOnJobNamed(long label, long jobId, const char* name) noexcept
{
    coroutine::CoroutineRegistry::Instance().OnJobNamed(label, jobId, name);
}

void RuntimeDfxOnJobResumed(long label, long jobId) noexcept
{
    coroutine::CoroutineRegistry::Instance().OnJobResumed(label, jobId);
}

void RuntimeDfxOnJobSuspended(long label, long jobId, const char* file, int line, bool fromLibrary) noexcept
{
    coroutine::CoroutineRegistry::Instance().OnJobSuspended(label, jobId, file, line, fromLibrary);
}

void RuntimeDfxOnJobCompleted(long label, long jobId) noexcept
{
    coroutine::CoroutineRegistry::Instance().OnJobCompleted(label, jobId);
}

void RuntimeDfxOnJobCancelled(long label, long jobId) noexcept
{
    coroutine::CoroutineRegistry::Instance().OnJobCancelled(label, jobId);
}

void RuntimeDfxOnJobFailed(long label, long jobId) noexcept
{
    coroutine::CoroutineRegistry::Instance().OnJobFailed(label, jobId);
}

} // namespace dfx

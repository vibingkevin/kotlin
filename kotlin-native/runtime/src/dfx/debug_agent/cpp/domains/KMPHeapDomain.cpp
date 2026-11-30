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

#include "domains/KMPHeapDomain.h"

#include <fcntl.h>
#include <sys/stat.h>
#include <unistd.h>

#include <cstdint>
#include <cstdio>
#include <chrono>
#include <ctime>
#include <exception>
#include <string>
#include <vector>

#include "AgentBootstrap.h"
#include "BuildIdUtils.h"
#include "CdpSession.h"
#include "JsonReader.h"
#include "Memory.h"

#ifdef KONAN_OHOS
#include <zlib.h>

// The gzip writer runs in a forked child: arm the waiter before the fork and wait for the child
// before the file size is read (the same contract as the HiDebug listener in Runtime.cpp).
#include "MemoryDump.hpp"
#endif

namespace kmp {
namespace debug_agent {
namespace {

// Last-resort dump directory when /proc/self/maps cannot name the hosting HAP module.
constexpr const char* FALLBACK_DUMP_DIR = "/data/storage/el2/base/haps/entry/temp";
// Dump progress milestones reported through KMPHeap.dumpProgress.
constexpr int PROGRESS_START_PERCENT = 5;
constexpr int PROGRESS_FILE_CREATED_PERCENT = 30;
constexpr int PROGRESS_DONE_PERCENT = 100;
constexpr mode_t DUMP_FILE_MODE = 0644;

std::string Quoted(const std::string& value)
{
    return "\"" + DfxEscapeJsonValue(value) + "\"";
}

// Reads the optional top-level `dir` parameter through the shared JsonReader: it validates the whole
// document, decodes JSON escapes (a path may contain \") and only looks at top-level members, unlike
// a raw substring search over nested objects.
std::string ExtractDumpDir(const std::string& params)
{
    dfx::JsonDocument document;
    if (!dfx::ReadJsonDocument(params, document) || document.type != dfx::JsonType::OBJECT) {
        return {};
    }
    const dfx::JsonValue* value = document.Find("dir");
    if (value == nullptr || value->type != dfx::JsonType::STRING) {
        return {};
    }
    return value->text;
}

// Build id of the Kotlin/Native image this runtime is linked into; the host pairs it with the
// matching symbol file. Resolved once per process: the .so path comes from the maps entry that
// covers this translation unit, so no dlsym/dladdr support is needed. Empty when it cannot be
// resolved (non-ELF target, or an image without a readable build-id note).
std::string RuntimeImageBuildId()
{
    static const std::string buildId = []() -> std::string {
        const auto entries = BuildIdUtils::parseMapsFile(/*target_pid=*/ 0);
        if (entries.empty()) {
            return std::string();
        }
        const auto address = reinterpret_cast<uintptr_t>(&RuntimeImageBuildId);
        const std::string imagePath = BuildIdUtils::findSoPathFromMaps(address, entries);
        if (imagePath.empty()) {
            return std::string();
        }
        std::vector<uint8_t> bytes;
        return BuildIdUtils::getSoBuildId(imagePath, bytes);
    }();
    return buildId;
}

struct DumpRequest {
    std::string path;
    int fd = -1;
    bool ok = false;
};

#ifdef KONAN_OHOS
// zlib window bits: 16 + MAX_WBITS selects the gzip wrapper.
constexpr int ZLIB_GZIP_BITS = 16;
constexpr size_t INFLATE_BUFFER_BYTES = 64 * 1024;
constexpr unsigned char GZIP_MAGIC_0 = 0x1f;
constexpr unsigned char GZIP_MAGIC_1 = 0x8b;

bool HasGzipMagic(FILE* file)
{
    unsigned char magic[2] = {};
    return ::fread(magic, 1, sizeof(magic), file) == sizeof(magic) && magic[0] == GZIP_MAGIC_0 &&
        magic[1] == GZIP_MAGIC_1;
}

// The dump entry reports the child's exit status, but a child killed after writing part of the
// stream (disk full, OOM killer) leaves a file whose size says nothing about completeness. Inflate
// the whole stream: zlib verifies the CRC32/ISIZE trailer, so a truncated member fails.
bool InflateCompletely(FILE* file, std::vector<unsigned char>& in, std::vector<unsigned char>& out)
{
    z_stream stream{};
    struct InflateGuard {
        z_stream* stream;
        ~InflateGuard() { inflateEnd(stream); }
    };
    if (inflateInit2(&stream, ZLIB_GZIP_BITS + MAX_WBITS) != Z_OK) {
        return false;
    }
    const InflateGuard guard{&stream};
    int status = Z_OK;
    while (status == Z_OK) {
        if (stream.avail_in == 0) {
            const size_t readBytes = ::fread(in.data(), 1, in.size(), file);
            if (readBytes == 0) {
                status = Z_BUF_ERROR;
                break;
            }
            stream.next_in = in.data();
            stream.avail_in = static_cast<uInt>(readBytes);
        }
        stream.next_out = out.data();
        stream.avail_out = static_cast<uInt>(out.size());
        status = inflate(&stream, Z_NO_FLUSH);
    }
    return status == Z_STREAM_END;
}

bool IsCompleteGzipDump(const std::string& path)
{
    // The buffers are allocated before the file is opened: a std::bad_alloc here must not leak
    // the FILE* owned by this function.
    std::vector<unsigned char> in(INFLATE_BUFFER_BYTES);
    std::vector<unsigned char> out(INFLATE_BUFFER_BYTES);
    FILE* file = ::fopen(path.c_str(), "rb");
    if (file == nullptr) {
        return false;
    }
    bool complete = false;
    if (HasGzipMagic(file)) {
        // Rewind: inflate with the gzip wrapper expects the header from the first byte.
        ::rewind(file);
        complete = InflateCompletely(file, in, out);
    }
    ::fclose(file);
    return complete;
}
#endif

// Runs with the runtime context installed (see RunDump): the dump entry takes the dump guard,
// enters STW and, on OHOS, forks the gzip writer.
void* DumpHeap(void* argument, void*)
{
    auto& request = *static_cast<DumpRequest*>(argument);
#ifdef KONAN_OHOS
    kotlin::mm::ArmForkedDumpWaiter();
#endif
    bool accepted = Kotlin_native_runtime_Debugging_dumpMemoryAsync(nullptr, request.fd, /*isStrip=*/ false);
#ifdef KONAN_OHOS
    if (accepted) {
        accepted = kotlin::mm::WaitForLastForkedDump();
    } else {
        kotlin::mm::DisarmForkedDumpWaiter();
    }
#endif
    request.ok = accepted;
    return nullptr;
}

bool OpenDumpFile(DumpRequest& request, const std::string& dir)
{
    // Microsecond resolution: a second-resolution name would make two requests in the same
    // second reuse the same path and overwrite the previous snapshot.
    const auto stampUs = std::chrono::duration_cast<std::chrono::microseconds>(
        std::chrono::system_clock::now().time_since_epoch()).count();
    request.path = dir + "/kdump_cdp_" + std::to_string(stampUs) + ".kdump";
    request.fd = ::open(request.path.c_str(), O_CREAT | O_WRONLY | O_TRUNC, DUMP_FILE_MODE);
    return request.fd >= 0;
}

void WaitForDump(DumpRequest& request)
{
    {
        // Enter the runtime like every other C++ -> Kotlin boundary: this attaches the worker to the
        // runtime, switches it to runnable and fixes x28, which the dump entry (GC lock + STW) needs.
        kotlin::CalledFromNativeGuard guard(/*reentrant=*/ true);
        DumpHeap(&request, nullptr);
    }
    ::close(request.fd);
    request.fd = -1;
}

long long FileSizeOrZero(const std::string& path)
{
    struct stat st{};
    return ::stat(path.c_str(), &st) == 0 ? static_cast<long long>(st.st_size) : 0;
}

bool IsDumpFileComplete(const std::string& path)
{
#ifdef KONAN_OHOS
    return IsCompleteGzipDump(path);
#else
    static_cast<void>(path);
    return true;
#endif
}

} // namespace

KMPHeapDomain::KMPHeapDomain(CdpSession& session) noexcept : session_(session) {}

KMPHeapDomain::~KMPHeapDomain()
{
    if (dumpThread_.joinable()) {
        dumpThread_.join();
    }
}

void KMPHeapDomain::SendEvent(const std::string& method, const std::string& paramsJson)
{
    session_.SendEvent(method, paramsJson);
}

bool KMPHeapDomain::HandleMethod(const std::string& method, int id, const std::string& params,
    std::string& outResponse)
{
    if (method == "KMPHeap.enable" || method == "KMPHeap.disable") {
        // Enabling only subscribes the panel to the dump events; a snapshot is a one-shot request,
        // so there is no state to toggle here.
        outResponse = DfxOkResponse(id, "{}");
        return true;
    }

    if (method == "KMPHeap.takeHeapDump") {
        {
            std::lock_guard lock(dumpMutex_);
            if (dumpRunning_) {
                outResponse = DfxError(id, JsonRpcError::SERVER_ERROR, "heap dump already in progress",
                    DfxErrorCode::DUMP_ALREADY_IN_PROGRESS, "{\"reason\":\"dump-in-progress\"}");
                return true;
            }
            dumpRunning_ = true;
        }

        std::string dir = ExtractDumpDir(params);
        if (dir.empty()) {
            // The default belongs to the HAP module that hosts this library, not to a fixed "entry".
            const std::string module = AgentBootstrap::ModuleNameFromMaps();
            dir = module.empty() ? FALLBACK_DUMP_DIR : "/data/storage/el2/base/haps/" + module + "/temp";
        }

        // Answer at once: a dump takes seconds and must not hold the request/response window of
        // the WebSocket. The previous worker has already reported its result.
        if (dumpThread_.joinable()) {
            dumpThread_.join();
        }
        dumpThread_ = std::thread([this, dir]() { RunDump(dir); });
        outResponse = DfxOkResponse(id, "{\"accepted\":true}");
        return true;
    }

    return false;
}

void KMPHeapDomain::SendDumpProgress(int percent)
{
    SendEvent("KMPHeap.dumpProgress", "{\"phase\":\"dump\",\"percent\":" + std::to_string(percent) + "}");
}

void KMPHeapDomain::SendDumpError(const std::string& stage, const std::string& reason)
{
    SendEvent("KMPHeap.dumpError", "{\"stage\":" + Quoted(stage) + ",\"reason\":" + Quoted(reason) + "}");
}

void KMPHeapDomain::FinishDump() noexcept
{
    std::lock_guard lock(dumpMutex_);
    dumpRunning_ = false;
}

void KMPHeapDomain::FailDump(int fd, const std::string& path, const std::string& stage, const std::string& reason) noexcept
{
    if (fd >= 0) {
        ::close(fd);
    }
    if (!path.empty()) {
        ::remove(path.c_str());
    }
    FinishDump();
    try {
        SendDumpError(stage, reason);
    } catch (...) {
        // FailDump is noexcept: an allocation failure while reporting the failure must not terminate the
        // process; the fd is closed, the partial file removed and dumpRunning_ released above.
    }
}

void KMPHeapDomain::RunDump(const std::string& dir)
{
    // This runs on a domain-owned std::thread: an exception escaping the entry point calls
    // std::terminate, which the IO thread's own guard cannot cover. Any failure is reported as a
    // dumpError event instead, and the running flag is always released.
    DumpRequest request;
    try {
        SendDumpProgress(PROGRESS_START_PERCENT);
        if (!OpenDumpFile(request, dir)) {
            FailDump(request.fd, request.path, "open", "cannot create file");
            return;
        }
        SendDumpProgress(PROGRESS_FILE_CREATED_PERCENT);
        WaitForDump(request);
        const long long sizeBytes = request.ok ? FileSizeOrZero(request.path) : 0;
        FinishDump();
        if (!request.ok) {
            FailDump(request.fd, request.path, "dump", "dump failed or dump-exclusive busy");
            return;
        }
        if (sizeBytes <= 0) {
            FailDump(request.fd, request.path, "dump", "output file is empty (child write failed)");
            return;
        }
        if (!IsDumpFileComplete(request.path)) {
            FailDump(request.fd, request.path, "dump", "output file is truncated (incomplete gzip stream)");
            return;
        }
        SendDumpProgress(PROGRESS_DONE_PERCENT);
        SendEvent("KMPHeap.dumpDone", "{\"devicePath\":" + Quoted(AgentBootstrap::ToHostVisiblePath(request.path)) +
            ",\"sizeBytes\":" + std::to_string(sizeBytes) + ",\"buildId\":" + Quoted(RuntimeImageBuildId()) + "}");
    } catch (const std::exception& error) {
        FailDump(request.fd, request.path, "dump", std::string("internal error: ") + error.what());
    } catch (...) {
        FailDump(request.fd, request.path, "dump", "internal error");
    }
}

} // namespace debug_agent
} // namespace kmp

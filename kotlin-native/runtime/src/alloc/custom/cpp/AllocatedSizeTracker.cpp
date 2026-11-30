/*
 * Copyright 2022-2024 JetBrains s.r.o. Use of this source code is governed by the Apache 2.0 license
 * that can be found in the LICENSE file.
 */

#include "AllocatedSizeTracker.hpp"
#include "AllocatorImpl.hpp"
#include "GlobalData.hpp"
#include "KAssert.h"
#include "MemoryDump.hpp"
#include "OomEventReporter.hpp"

#include <algorithm>
#include <cerrno>
#ifdef KONAN_OHOS
#include <chrono>
#endif
#include <cstdio>
#include <cstring>
#include <cstdlib>
#include <ctime>
#include <dirent.h>
#include <fcntl.h>
#include <iomanip>
#include <sstream>
#include <sys/stat.h>
#include <unistd.h>

#include "Memory.h"

#ifdef KONAN_OHOS
#include <hilog/log.h>

#define OOM_LOG_INFO(fmt, ...) OH_LOG_Print(LOG_APP, LOG_INFO, 0xFF00, "KotlinRuntime", fmt, ##__VA_ARGS__)
#define OOM_LOG_ERROR(fmt, ...) OH_LOG_Print(LOG_APP, LOG_ERROR, 0xFF00, "KotlinRuntime", fmt, ##__VA_ARGS__)
#else
#define OOM_LOG_INFO(fmt, ...) ((void)0)
#define OOM_LOG_ERROR(fmt, ...) ((void)0)
#endif

using namespace kotlin;

namespace {
void (*schedulerNotificationTestHook)(std::size_t) = nullptr;
constexpr char kDumpFileExtension[] = ".dump";
constexpr std::size_t kDumpFileExtensionLength = sizeof(kDumpFileExtension) - 1;
constexpr std::size_t kMaxOomDumpFiles = 10;
constexpr std::int64_t kNoOomDumpCooldownNs = 0;
#ifdef KONAN_OHOS
constexpr int kOomDumpRetryCooldownSeconds = 1;
constexpr std::int64_t kOomDumpRetryCooldownNs =
        std::chrono::duration_cast<std::chrono::nanoseconds>(
                std::chrono::seconds(kOomDumpRetryCooldownSeconds)).count();

std::int64_t MonotonicNowNs() {
    return std::chrono::duration_cast<std::chrono::nanoseconds>(
            std::chrono::steady_clock::now().time_since_epoch()).count();
}
#endif

bool IsOomDumpFileName(const std::string& filename) {
    return filename.find("oom_dump_") == 0 && filename.size() >= kDumpFileExtensionLength &&
            filename.compare(
                filename.size() - kDumpFileExtensionLength, kDumpFileExtensionLength, kDumpFileExtension) == 0;
}

bool ShouldReplaceOldestDump(
    time_t candidateMtime,
    const std::string& candidatePath,
    bool hasOldest,
    time_t oldestMtime,
    const std::string& oldestDumpFile) {
    return !hasOldest || candidateMtime < oldestMtime ||
            (candidateMtime == oldestMtime && candidatePath < oldestDumpFile);
}

#ifdef KONAN_OHOS
std::string ResolveOomDumpDirectory() {
    if (const char* overrideDir = std::getenv("KOTLIN_OOM_DUMP_DIR")) {
        if (overrideDir[0] != '\0') {
            return overrideDir;
        }
    }
    return "/data/storage/el2/base/haps/entry/temp";
}

#endif

// Delete one oldest dump file when total count reaches maxFiles.
void CleanupOldDumpFiles(const std::string& directory, std::size_t maxFiles) {
    DIR* dir = opendir(directory.c_str());
    if (dir == nullptr) {
        OOM_LOG_ERROR("Failed to open directory %{public}s for reading dump files", directory.c_str());
        return;
    }

    std::size_t count = 0;
    std::string oldestPath;
    time_t oldestMtime = 0;
    bool hasOldest = false;

    while (auto* entry = readdir(dir)) {
        std::string filename = entry->d_name;
        // Match oom_dump_YYYYMMDD_HHMMSS.dump
        if (!IsOomDumpFileName(filename)) {
            continue;
        }

        std::string path = directory + "/" + filename;
        struct stat statBuffer {};
        if (stat(path.c_str(), &statBuffer) != 0) {
            continue;
        }
        ++count;

        if (ShouldReplaceOldestDump(statBuffer.st_mtime, path, hasOldest, oldestMtime, oldestPath)) {
            oldestMtime = statBuffer.st_mtime;
            oldestPath = path;
            hasOldest = true;
        }
    }
    closedir(dir);

    if (count < maxFiles) {
        return;
    }

    if (!hasOldest) {
        OOM_LOG_ERROR("No valid dump file found to delete in %{public}s", directory.c_str());
        return;
    }

    if (unlink(oldestPath.c_str()) == 0) {
        OOM_LOG_INFO("Deleted oldest dump file: %{public}s", oldestPath.c_str());
    } else {
        OOM_LOG_ERROR("Failed to delete oldest dump file: %{public}s, errno: %{public}d", oldestPath.c_str(), errno);
    }
}

}

void alloc::AllocatedSizeTracker::Page::onPageOverflow(std::size_t allocatedBytes) noexcept {
    RuntimeAssert(allocatedBytes >= allocatedBytesLastRecorded_,
                  "A page can't overflow with less allocated bytes (%zu) than there were after the last sweep (%zu)",
                  allocatedBytes, allocatedBytesLastRecorded_);
    auto allocatedSinceLastSweep = allocatedBytes - allocatedBytesLastRecorded_;
    allocatedBytesLastRecorded_ = allocatedBytes;
    auto& heap = mm::GlobalData::Instance().allocator().impl().heap();
    heap.allocatedSizeTracker().recordDifferenceAndNotifyScheduler(static_cast<std::ptrdiff_t>(allocatedSinceLastSweep));
}

void alloc::AllocatedSizeTracker::Page::afterSweep(std::size_t allocatedBytes) noexcept {
    auto diffBytes = static_cast<std::ptrdiff_t>(allocatedBytes) - static_cast<std::ptrdiff_t>(allocatedBytesLastRecorded_);
    allocatedBytesLastRecorded_ = allocatedBytes;
    auto& heap = mm::GlobalData::Instance().allocator().impl().heap();
    heap.allocatedSizeTracker().recordDifference(diffBytes);
}

std::size_t alloc::AllocatedSizeTracker::Heap::recordDifference(std::ptrdiff_t diffBytes) noexcept {
    auto prevRecord = allocatedBytes_.fetch_add(diffBytes, std::memory_order_relaxed);
    RuntimeAssert(diffBytes >= 0 || prevRecord >= -diffBytes, "Negative overflow: %td+(%td) must be >= 0", prevRecord, diffBytes);
    auto nowAllocated = static_cast<std::size_t>(prevRecord + diffBytes);
    // Re-arm dump trigger once heap usage drops back to threshold (e.g. after GC sweep).
    if (nowAllocated <= oomThreshold_) {
        hasDumped_.store(false, std::memory_order_relaxed);
        nextOomDumpNs_.store(kNoOomDumpCooldownNs, std::memory_order_relaxed);
    }
    return nowAllocated;
}

bool alloc::AllocatedSizeTracker::Heap::ShouldDumpAndMark(std::size_t nowAllocated) noexcept {
    if (nowAllocated <= oomThreshold_) {
        return false;
    }
    bool expected = false;
    return hasDumped_.compare_exchange_strong(expected, true, std::memory_order_acq_rel, std::memory_order_relaxed);
}

std::tm* alloc::AllocatedSizeTracker::Heap::ResolveLocalTimeOrFallback(std::time_t now, std::tm& tmBuf) noexcept {
#ifdef KONAN_OHOS
    std::tm* localTime = localtime_r(&now, &tmBuf);
    if (localTime == nullptr) {
        localTime = gmtime_r(&now, &tmBuf);
    }
#else
    std::tm* localTime = std::localtime(&now);
#endif
    if (localTime == nullptr) {
        OOM_LOG_ERROR("OOM dump: localtime failed; skipping filename timestamp");
        std::memset(&tmBuf, 0, sizeof(tmBuf));
        localTime = &tmBuf;
    }
    return localTime;
}

void alloc::AllocatedSizeTracker::Heap::BuildDumpMetadata(
    const std::tm* localTime,
    const std::string& dumpDir,
    std::string& finalDumpPath,
    std::string& timestampStr) noexcept {
    std::ostringstream filename;
    filename << "oom_dump_" << std::put_time(localTime, "%Y%m%d_%H%M%S") << ".dump";
    finalDumpPath = dumpDir + "/" + filename.str();
    std::ostringstream timestamp;
    timestamp << std::put_time(localTime, "%Y-%m-%d %H:%M:%S");
    timestampStr = timestamp.str();
}

bool alloc::AllocatedSizeTracker::Heap::DumpMemoryToFile(const std::string& finalDumpPath) noexcept {
    int fd = open(finalDumpPath.c_str(), O_WRONLY | O_CREAT | O_TRUNC, 0600);
    if (fd < 0) {
        OOM_LOG_ERROR("Failed to open %{public}s for memory dump. errno: %{public}d", finalDumpPath.c_str(), errno);
        return false;
    }
    // Parallel walk/gzip in the child, same path as dumpMemoryAsync.
    OOM_LOG_INFO("Begin memory dump request");
    bool accepted = mm::DumpMemoryAsyncGuarded(fd, /*isStrip=*/true, /*allowParallel=*/true);
    OOM_LOG_INFO("Finish memory dump request");
    if (close(fd) != 0) {
        OOM_LOG_ERROR("Failed to close OOM dump fd, errno: %{public}d", errno);
    }
    if (!accepted) {
        // Fork was not accepted, so nobody is writing this file.
        unlink(finalDumpPath.c_str());
        OOM_LOG_ERROR("Memory dump request failed (sandbox path): %{public}s", finalDumpPath.c_str());
    } else {
        OOM_LOG_INFO("Memory dump request accepted (sandbox path): %{public}s", finalDumpPath.c_str());
    }
    return accepted;
}

void alloc::AllocatedSizeTracker::Heap::MaybeDumpAndReportOom(std::size_t nowAllocated) noexcept {
#ifdef KONAN_OHOS
    // Failed dumps retry at most once per kOomDumpRetryCooldownSeconds, not on
    // every page overflow. Success stays latched until usage drops to threshold.
    const std::int64_t nextNs = nextOomDumpNs_.load(std::memory_order_relaxed);
    if (nextNs != kNoOomDumpCooldownNs && MonotonicNowNs() < nextNs) {
        return;
    }
    if (!ShouldDumpAndMark(nowAllocated)) {
        return;
    }
    const std::string dumpDirectory = ResolveOomDumpDirectory();
    CleanupOldDumpFiles(dumpDirectory, kMaxOomDumpFiles);
    std::time_t now = std::time(nullptr);
    std::tm tmBuffer{};
    std::tm* localTime = ResolveLocalTimeOrFallback(now, tmBuffer);
    std::string dumpPath;
    std::string timestamp;
    BuildDumpMetadata(localTime, dumpDirectory, dumpPath, timestamp);
    // Write the dump before HiAppEvent so dump_path exists for collectors.
    // Do not wait for the forked child. Skip the event when fork was not
    // accepted: the file is empty and must not be reported as a dump.
    if (DumpMemoryToFile(dumpPath)) {
        nextOomDumpNs_.store(kNoOomDumpCooldownNs, std::memory_order_relaxed);
        ReportOomEvent(dumpPath.c_str(), nowAllocated, oomThreshold_, timestamp.c_str());
    } else {
        hasDumped_.store(false, std::memory_order_release);
        nextOomDumpNs_.store(MonotonicNowNs() + kOomDumpRetryCooldownNs, std::memory_order_relaxed);
        OOM_LOG_ERROR(
            "Skipping HiAppEvent: Kotlin OOM dump was not accepted, path=%{public}s", dumpPath.c_str());
    }
#else
    (void)nowAllocated;
#endif
}

void alloc::AllocatedSizeTracker::Heap::NotifyScheduler(std::size_t nowAllocated) noexcept {
    if (schedulerNotificationTestHook) {
        schedulerNotificationTestHook(nowAllocated);
    }
    OnMemoryAllocation(nowAllocated);
}

void alloc::AllocatedSizeTracker::Heap::recordDifferenceAndNotifyScheduler(std::ptrdiff_t diffBytes) noexcept {
    auto nowAllocated = recordDifference(diffBytes);
    MaybeDumpAndReportOom(nowAllocated);
    NotifyScheduler(nowAllocated);
}

void alloc::test_support::setSchedulerNotificationHook(void (*hook)(std::size_t)) noexcept {
    schedulerNotificationTestHook = hook;
}

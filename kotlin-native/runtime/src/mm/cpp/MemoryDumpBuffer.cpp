/*
 * Copyright 2024 JetBrains s.r.o. Use of this source code is governed by the Apache 2.0 license
 * that can be found in the LICENSE file.
 */

#include "MemoryDumpBuffer.hpp"
#include "MemoryDumpInternal.hpp"

#include <algorithm>
#include <cerrno>
#include <chrono>
#include <cstring>
#include <exception>
#include <system_error>
#include <unistd.h>

#ifdef KONAN_OHOS
#include <thread>
#include <zlib.h>
#endif

#include "KAssert.h"
#include "Logging.hpp"

namespace kotlin::mm {

void MemoryBuffer::Write(const void* data, size_t size) {
    const char* ptr = static_cast<const char*>(data);
    data_.insert(data_.end(), ptr, ptr + size);
}

void MemoryBuffer::Reserve(size_t capacity) {
    data_.reserve(capacity);
}

void MemoryBuffer::Append(const MemoryBuffer& other) {
    if (!other.data_.empty()) {
        data_.insert(data_.end(), other.data_.begin(), other.data_.end());
    }
}

size_t MemoryBuffer::FlushToFd(int fd) {
    if (data_.empty()) { return 0; }
    size_t written = data_.size();
    const char* ptr = data_.data();
    size_t remaining = written;
    while (remaining > 0) {
        ssize_t n = write(fd, ptr, remaining);
        if (n < 0) {
            if (errno == EINTR) { continue; }
            throw std::system_error(errno, std::generic_category());
        }
        ptr += n;
        remaining -= static_cast<size_t>(n);
    }
    data_.clear();
    return written;
}

void MemoryBuffer::CompressToFile(int fd, bool allowParallel) const {
#ifdef KONAN_OHOS
    if (data_.empty()) { return; }

    size_t totalSize = data_.size();
    if (totalSize == 0) { return; }

    // Single-threaded path for small dumps, or when the caller forbids threads.
    constexpr size_t kMinParallelSize = 2 * 1024 * 1024;  // 2 MB
    if (!allowParallel || totalSize < kMinParallelSize) {
        CompressSingleThreaded(fd, totalSize);
        return;
    }
    CompressParallel(fd, totalSize);
#else
    (void)fd;
    (void)allowParallel;
    RuntimeFail("gzip memory dump is only supported on OHOS");
#endif
}

#ifdef KONAN_OHOS
void MemoryBuffer::CompressSingleThreaded(int fd, size_t totalSize) const {
    using Clock = std::chrono::high_resolution_clock;
    auto t0 = Clock::now();
    std::vector<char> out;
    CompressChunkToGzip(data_.data(), totalSize, out);
    auto t1 = Clock::now();
    WriteAll(fd, out.data(), out.size());
    auto t2 = Clock::now();
    RuntimeLogInfo({kTagMemDump},
        "  compress/single: deflate=%.2f ms, write=%.2f ms",
        std::chrono::duration<double, std::milli>(t1 - t0).count(),
        std::chrono::duration<double, std::milli>(t2 - t1).count());
}

void MemoryBuffer::CompressParallel(int fd, size_t totalSize) const {
    using Clock = std::chrono::high_resolution_clock;
    if (totalSize == 0) { return; }

    // Determine thread count: clamped to [kMinThreads, kMaxConcurrency].
    size_t numChunks = std::max(kMinThreads, static_cast<size_t>(std::thread::hardware_concurrency()));
    if (numChunks > kMaxConcurrency) { numChunks = kMaxConcurrency; }

    // Ensure each chunk is at least 8 MB to amortize thread-creation cost.
    constexpr size_t kMinChunkSize = 8 * 1024 * 1024;
    size_t maxChunks = totalSize / kMinChunkSize;
    if (maxChunks < 1) { maxChunks = 1; }
    if (numChunks > maxChunks) { numChunks = maxChunks; }
    if (numChunks == 0) { return; }

    size_t chunkSize = (totalSize + numChunks - 1) / numChunks;

    std::vector<std::vector<char>> compressedChunks(numChunks);
    std::vector<std::exception_ptr> errors(numChunks);
    std::vector<std::thread> threads;
    threads.reserve(numChunks);

    auto t0 = Clock::now();
    for (size_t i = 0; i < numChunks; ++i) {
        size_t offset = i * chunkSize;
        size_t size = std::min(chunkSize, totalSize - offset);
        if (size == 0) { continue; }
        threads.emplace_back([this, offset, size, &compressedChunks, &errors, i]() {
            try {
                CompressChunkToGzip(data_.data() + offset, size, compressedChunks[i]);
            } catch (...) {
                errors[i] = std::current_exception();
            }
        });
    }
    auto t1 = Clock::now();

    for (auto& t : threads) {
        t.join();
    }
    for (const auto& err : errors) {
        if (err) {
            std::rethrow_exception(err);
        }
    }
    auto t2 = Clock::now();

    size_t totalCompressed = 0;
    for (const auto& chunk : compressedChunks) {
        if (!chunk.empty()) {
            totalCompressed += chunk.size();
            WriteAll(fd, chunk.data(), chunk.size());
        }
    }
    auto t3 = Clock::now();

    RuntimeLogInfo({kTagMemDump},
        "  compress/parallel: threads=%zu, chunk=%.1f MB, "
        "dispatch=%.2f ms, deflate=%.2f ms, write=%.2f ms, "
        "raw=%zu MB, compressed=%zu MB, ratio=%.1f%%",
        numChunks, chunkSize / kBytesPerMBDouble,
        std::chrono::duration<double, std::milli>(t1 - t0).count(),
        std::chrono::duration<double, std::milli>(t2 - t1).count(),
        std::chrono::duration<double, std::milli>(t3 - t2).count(),
        totalSize / kBytesPerMB, totalCompressed / kBytesPerMB,
        kPercentMultiplier * totalCompressed / totalSize);
}

void MemoryBuffer::CompressChunkToGzip(const char* data, size_t size, std::vector<char>& output) {
    z_stream strm{};

    // MAX_WBITS + 16 = gzip format (header + trailer generated automatically).
    // Z_BEST_SPEED (level 1): dump path prefers latency over ratio.
    int ret = deflateInit2(&strm, Z_BEST_SPEED, Z_DEFLATED,
                           MAX_WBITS + 16, MAX_MEM_LEVEL, Z_DEFAULT_STRATEGY);
    if (ret != Z_OK) {
        throw std::system_error(EIO, std::generic_category(), "gzip deflateInit2 failed");
    }

    strm.next_in = const_cast<Bytef*>(reinterpret_cast<const Bytef*>(data));
    strm.avail_in = static_cast<uInt>(size);

    uLong bound = deflateBound(&strm, static_cast<uLong>(size));
    output.resize(bound);

    strm.next_out = reinterpret_cast<Bytef*>(output.data());
    strm.avail_out = static_cast<uInt>(output.size());

    ret = deflate(&strm, Z_FINISH);
    if (ret != Z_STREAM_END) {
        deflateEnd(&strm);
        throw std::system_error(EIO, std::generic_category(), "gzip deflate failed");
    }
    output.resize(strm.total_out);
    deflateEnd(&strm);
}

void MemoryBuffer::WriteAll(int fd, const void* data, size_t size) {
    const char* ptr = static_cast<const char*>(data);
    while (size > 0) {
        ssize_t written = write(fd, ptr, size);
        if (written < 0) {
            if (errno == EINTR) { continue; }
            throw std::system_error(errno, std::generic_category());
        }
        ptr += written;
        size -= static_cast<size_t>(written);
    }
}

#endif // KONAN_OHOS

} // namespace kotlin::mm

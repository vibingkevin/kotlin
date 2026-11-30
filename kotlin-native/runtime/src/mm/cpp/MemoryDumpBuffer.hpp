/*
 * Copyright 2024 JetBrains s.r.o. Use of this source code is governed by the Apache 2.0 license
 * that can be found in the LICENSE file.
 */

#pragma once

#include <cstddef>
#include <vector>

namespace kotlin::mm {

// Open-addressing set of pointers. Faster insert/lookup than std::unordered_set
// and avoids per-node allocations.
class PointerSet {
public:
    static const size_t kExpansionFactor = 2;
    // One retry after Resize if linear probing filled the table.
    static const int kMaxInsertAttempts = 2;
    explicit PointerSet(size_t capacity = 1024) : size_(0) {
        size_t tableSize = 1;
        while (tableSize < capacity * kExpansionFactor) {
            tableSize <<= 1;
        }
        table_.resize(tableSize, nullptr);
        mask_ = tableSize - 1;
    }

    bool Insert(const void* ptr) {
        if (ptr == nullptr) {
            return false;
        }
        // Linear probing visits every slot of a power-of-two table.
        for (int attempt = 0; attempt < kMaxInsertAttempts; ++attempt) {
            if (NeedsResize()) {
                Resize();
            }
            size_t idx = Hash(ptr);
            for (size_t n = 0; n < table_.size(); ++n) {
                const void*& slot = table_[(idx + n) & mask_];
                if (slot == nullptr) {
                    slot = ptr;
                    ++size_;
                    return true;
                }
                if (slot == ptr) {
                    return false;
                }
            }
            Resize();
        }
        return false;
    }

    bool Contains(const void* ptr) const {
        if (ptr == nullptr) {
            return false;
        }
        size_t idx = Hash(ptr);
        for (size_t n = 0; n < table_.size(); ++n) {
            const void* slot = table_[(idx + n) & mask_];
            if (slot == nullptr) {
                return false;
            }
            if (slot == ptr) {
                return true;
            }
        }
        return false;
    }

    size_t Size() const { return size_; }

    size_t Capacity() const { return table_.size(); }

    void Reserve(size_t capacity) {
        size_t tableSize = 1;
        while (tableSize < capacity * kExpansionFactor) {
            tableSize <<= 1;
        }
        if (tableSize > table_.size()) {
            table_.clear();
            table_.resize(tableSize, nullptr);
            mask_ = tableSize - 1;
            size_ = 0;
        }
    }

    // Iterates all non-null entries. Thread-safe for concurrent reads
    // (no concurrent writes allowed).
    template <typename F>
    void ForEach(F&& fn) const {
        for (const void* ptr : table_) {
            if (ptr != nullptr) {
                fn(ptr);
            }
        }
    }

    // Bulk-insert all entries from |other|. Caller must ensure
    // |this| has enough capacity to avoid mid-merge resizes.
    void MergeFrom(const PointerSet& other) {
        other.ForEach([this](const void* ptr) { Insert(ptr); });
    }

private:
    static constexpr double kMaxLoadFactor = 0.7;
    static constexpr int kShiftBits = 3; // Assuming 8-byte alignment, so lower 3 bits are zero.

    size_t Hash(const void* ptr) const { return (reinterpret_cast<size_t>(ptr) >> kShiftBits) & mask_; }

    bool NeedsResize() const { return static_cast<double>(size_) / table_.size() >= kMaxLoadFactor; }

    void Resize() {
        size_t newTableSize = table_.size() << 1;
        std::vector<const void*> oldTable = std::move(table_);
        table_.clear();
        table_.resize(newTableSize, nullptr);
        mask_ = newTableSize - 1;
        size_ = 0;

        for (const void* ptr : oldTable) {
            if (ptr != nullptr) {
                InsertNoResize(ptr);
            }
        }
    }

    void InsertNoResize(const void* ptr) {
        size_t idx = Hash(ptr);
        for (size_t n = 0; n < table_.size(); ++n) {
            const void*& slot = table_[(idx + n) & mask_];
            if (slot == nullptr) {
                slot = ptr;
                ++size_;
                return;
            }
        }
    }

    std::vector<const void*> table_;
    size_t mask_;
    size_t size_;
};

// Collects dump bytes in memory so dump and compression can be timed separately.
class MemoryBuffer {
public:
    void Write(const void* data, size_t size);
    void Reserve(size_t capacity);
    void Append(const MemoryBuffer& other);
    const char* Data() const { return data_.data(); }
    size_t Size() const { return data_.size(); }
    // Writes the buffer contents to fd and clears the buffer.
    // Returns the number of bytes written. Throws on write failure.
    size_t FlushToFd(int fd);
    // Compresses collected data to fd. Large dumps are split into gzip members
    // compressed in parallel unless |allowParallel| is false.
    // Concatenating members is valid gzip. OHOS only; other targets RuntimeFail.
    void CompressToFile(int fd, bool allowParallel = true) const;

private:
#ifdef KONAN_OHOS
    void CompressSingleThreaded(int fd, size_t totalSize) const;
    void CompressParallel(int fd, size_t totalSize) const;
    static void CompressChunkToGzip(const char* data, size_t size, std::vector<char>& output);
    static void WriteAll(int fd, const void* data, size_t size);
#endif

    std::vector<char> data_;
};

} // namespace kotlin::mm

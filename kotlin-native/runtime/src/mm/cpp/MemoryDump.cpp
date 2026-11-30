/*
 * Copyright 2024 JetBrains s.r.o. Use of this source code is governed by the Apache 2.0 license
 * that can be found in the LICENSE file.
 */

// Heap walk and dump-record serialization (CMS, plus CRT behind ENABLE_CRT).
// Gzip buffering lives in MemoryDumpBuffer.cpp; OHOS fork/async in MemoryDumpAsync.cpp.

#include "MemoryDump.hpp"
#include "MemoryDumpBuffer.hpp"
#include "MemoryDumpInternal.hpp"

#include <unistd.h>
#include <algorithm>
#include <atomic>
#include <cerrno>
#include <cstring>
#include <system_error>
#include <thread>
#include <vector>
#include <queue>
#include <cinttypes>
#include <chrono>
#include "KAssert.h"
#include "Logging.hpp"
#include "Porting.h"
#include "TypeInfo.h"
#include "Types.h"
#include "KString.h"
#include "MemoryManagerSwitch.hpp"
#include "ObjectTraversal.hpp"
#include "ExtraObjectData.hpp"
#include "GlobalData.hpp"
#include "RootSet.hpp"
#include "ThreadData.hpp"
#include "std_support/Span.hpp"

#ifdef ENABLE_CRT
#include "crt/cpp/HeapInterface.hpp"
#include "crt/cpp/KNBaseObject.hpp"
#endif

namespace kotlin::mm {

namespace {
// Global flag ensuring only one dump runs at a time.
std::atomic<bool> g_dumpInProgress{false};
} // namespace

bool tryAcquireDumpExclusive() noexcept {
    bool expected = false;
    return g_dumpInProgress.compare_exchange_strong(expected, true, std::memory_order_acq_rel);
}

void releaseDumpExclusive() noexcept {
    g_dumpInProgress.store(false, std::memory_order_release);
}

bool isDumpExclusiveHeld() noexcept {
    return g_dumpInProgress.load(std::memory_order_acquire);
}

DumpGuard::DumpGuard() noexcept : acquired_(tryAcquireDumpExclusive()) {
    if (!acquired_) {
        RuntimeLogInfo({kTagMemDump}, "Another memory dump is in progress, skipping.");
    }
}

DumpGuard::~DumpGuard() {
    if (acquired_) {
        releaseDumpExclusive();
    }
}

class MemoryDumper {
public:
    static constexpr size_t kInitialObjectSetCapacity = 0x1000000; // 8M objects
    static constexpr size_t kInitialTypeSetCapacity = 4096;

    explicit MemoryDumper(bool isStrip, int streamFd = -1, bool allowParallel = true)
        : isStrip_(isStrip), allowParallel_(allowParallel), streamFd_(streamFd) {
        // Parallel dumps (manual async and OOM) reserve kInitialObjectSetCapacity.
        // Serial dumps (allowParallel=false) keep a small set to cap memory use.
        dumpedObjs_.Reserve(allowParallel ? kInitialObjectSetCapacity : 0x10000);
        dumpedTypes_.Reserve(kInitialTypeSetCapacity);
    }

    using TimePoint = std::chrono::high_resolution_clock::time_point;

    // Per-thread local state for parallel dump.
    struct WorkerState {
        MemoryBuffer buffer;
        std::queue<ObjHeader*> queue;  // safety net, expect empty
#ifdef ENABLE_CRT
        std::vector<uint8_t> dataBuffer;  // thread-local buffer for CRT RefField cleaning
#endif
    };

    // Stages 1-2: global roots and thread roots. Returns end timestamp.
    TimePoint DumpRootsAndThreads(TimePoint startTime) {
        using Clock = std::chrono::high_resolution_clock;
        // Stage 1: global roots.
        int globalRootCount = 0;
        for (auto value : mm::GlobalRootSet()) {
            DumpTransitively(value);
            ++globalRootCount;
        }
        auto t1 = Clock::now();
        RuntimeLogInfo({kTagMemDump},
            "  dump/global_roots: %.2f ms, roots=%d, buffer=%zu MB",
            std::chrono::duration<double, std::milli>(t1 - startTime).count(),
            globalRootCount, memoryBuffer_.Size() / kBytesPerMB);

        // Stage 2: threads and thread roots.
        int threadCount = 0;
        int threadRootCount = 0;
        for (auto& thread : mm::GlobalData::Instance().threadRegistry().LockForIter()) {
            DumpThread(thread);
            ++threadCount;
            for (auto value : mm::ThreadRootSet(thread)) {
                DumpTransitively(thread, value);
                ++threadRootCount;
            }
        }
        auto t2 = Clock::now();
        RuntimeLogInfo({kTagMemDump},
            "  dump/thread_roots: %.2f ms, threads=%d, roots=%d, buffer=%zu MB",
            std::chrono::duration<double, std::milli>(t2 - t1).count(),
            threadCount, threadRootCount, memoryBuffer_.Size() / kBytesPerMB);
        return t2;
    }

    // CMS path: dump heap objects (parallel) + extra objects.
    void DumpHeapAndExtraObjectsCMS(TimePoint t3) {
        using Clock = std::chrono::high_resolution_clock;
        auto timing = DumpHeapObjectsParallel();
        auto t4 = Clock::now();
        RuntimeLogInfo({kTagMemDump},
            "  dump/heap_objects: %.2f ms, objects=%zu, "
            "scan=%.2f ms, parallel=%.2f ms, merge=%.2f ms, buffer=%zu MB",
            std::chrono::duration<double, std::milli>(t4 - t3).count(),
            timing.objectCount,
            timing.scanMs, timing.parallelMs, timing.mergeMs,
            memoryBuffer_.Size() / kBytesPerMB);

        int extraObjCount = 0;
        GlobalData::Instance().allocator().TraverseAllocatedExtraObjects([&](auto extraObj) {
            DumpTransitively(extraObj);
            ++extraObjCount;
        });
        auto t5 = Clock::now();
        RuntimeLogInfo({kTagMemDump},
            "  dump/extra_objects: %.2f ms, count=%d, buffer=%zu MB",
            std::chrono::duration<double, std::milli>(t5 - t4).count(),
            extraObjCount, memoryBuffer_.Size() / kBytesPerMB);
    }

    // Stages 3-4: heap objects and extra objects.
    void DumpHeapAndExtraObjects(TimePoint t3) {
#ifdef ENABLE_CRT
        checkUseCRT<CheckMode::Slow>([&] {
            DumpHeapAndExtraObjectsCRT(t3);
        }, [&] {
            DumpHeapAndExtraObjectsCMS(t3);
        });
#else
        DumpHeapAndExtraObjectsCMS(t3);
#endif
    }

#ifdef ENABLE_CRT
    // CRT scan: collects object pointers via ForEachObject, pre-dumps types,
    // and populates the global object set. Units of EXTRA_OBJECT regions are
    // collected into `extraObjects` instead: they are fixed-size (32-byte)
    // ExtraObjectData meta objects whose typeInfo_ names the *host* type, so
    // scanning them with the host layout (objOffsets_/instanceSize_) reads out
    // of bounds and may dereference wild pointers (see EnqueuePermanentRefs).
    // Returns scan duration in ms.
    double ScanHeapObjectsCRT(std::vector<ObjHeader*>& allObjects,
                              std::vector<ExtraObjectData*>& extraObjects) {
        using Clock = std::chrono::high_resolution_clock;
        allObjects.reserve(kInitialObjectSetCapacity);
        auto scanStart = Clock::now();
        // The CRT dump entry holds STW; an OHOS dump child inherits that snapshot.
        // Heap::ForEachObject waits for GC completion, but a pending GC may be
        // waiting for our STW lock. Traverse the already-stopped allocator directly.
        common::Heap::GetHeap().GetAllocator().ForEachObject([&](common::BaseObject* baseObj) {
            auto* obj = reinterpret_cast<ObjHeader*>(baseObj);
            auto* region = common::RegionDesc::GetRegionDescAt(reinterpret_cast<uintptr_t>(baseObj));
            if (region->IsExtraObjectsRegion()) {
                // Not a regular object; dump via the extra-object path in stage 4.
                // Register it so nothing ever re-dumps it as a regular object.
                extraObjects.push_back(reinterpret_cast<ExtraObjectData*>(baseObj));
                dumpedObjs_.Insert(obj);
                return;
            }
            allObjects.push_back(obj);
            DumpTransitively(obj->type_info());
            dumpedObjs_.Insert(obj);
            }, false);
        auto scanEnd = Clock::now();
        return std::chrono::duration<double, std::milli>(scanEnd - scanStart).count();
    }

    // CRT path: parallel dump similar to CMS.
    void DumpHeapAndExtraObjectsCRT(TimePoint t3) {
        using Clock = std::chrono::high_resolution_clock;

        // Stage 3a: Collect all object pointers via ForEachObject.
        // ExtraObjectData units are separated out (see ScanHeapObjectsCRT).
        std::vector<ObjHeader*> allObjects;
        std::vector<ExtraObjectData*> extraObjects;
        double scanMs = ScanHeapObjectsCRT(allObjects, extraObjects);
        size_t totalObjects = allObjects.size();

        RuntimeLogInfo({kTagMemDump},
            "  dump/crt_scan: %.2f ms, objects=%zu, extras=%zu, buffer=%zu MB",
            scanMs, totalObjects, extraObjects.size(), memoryBuffer_.Size() / kBytesPerMB);

        // Fallback to single-threaded for tiny heaps.
        size_t numThreads = DetermineThreadCount();
        if (!allowParallel_ || totalObjects < kMinParallelObjects || numThreads < kMinThreads) {
            auto singleStart = Clock::now();
            for (auto obj : allObjects) {
                DumpObjectOrArray(obj);
                EnqueuePermanentRefs(obj);
            }
            auto singleEnd = Clock::now();
            RuntimeLogInfo({kTagMemDump},
                "  dump/crt_single: %.2f ms, objects=%zu, buffer=%zu MB",
                std::chrono::duration<double, std::milli>(singleEnd - singleStart).count(),
                totalObjects, memoryBuffer_.Size() / kBytesPerMB);
        } else {
            // Stage 3b: Parallel dispatch + merge.
            // Estimate: typical object dump ~80 bytes (more than CMS due to RefField cleaning).
            constexpr size_t kEstimatedBytesPerObject = 80;
            auto result = DispatchAndMergeWorkers(allObjects, totalObjects,
                kEstimatedBytesPerObject,
                [this](const std::vector<ObjHeader*>& objs, size_t start, size_t end, WorkerState& ws) {
                    ProcessCRTObjectChunk(objs, start, end, ws);
                },
                [](WorkerState& ws, size_t estimatedPerWorker) {
                    // Pre-allocate per-thread dataBuffer for CRT RefField cleaning.
                    ws.dataBuffer.reserve(estimatedPerWorker / 2);
                });

            MaybeFlush();
            RuntimeLogInfo({kTagMemDump},
                "  dump/crt_parallel: threads=%zu, objects=%zu, chunksize=%.1f K, "
                "scan=%.2f ms, parallel=%.2f ms, merge=%.2f ms, total=%.2f ms, "
                "queued=%zu, buffer=%zu MB",
                result.numThreads, totalObjects, result.chunkSize / kBytesPerKBDouble,
                scanMs, result.parallelMs, result.mergeMs,
                std::chrono::duration<double, std::milli>(Clock::now() - t3).count(),
                result.mergedQueued, result.mergedBytes / kBytesPerMB);
        }

        // Stage 4: extra objects (parity with the CMS path). A live extra keeps
        // its base object alive (and vice versa), so every base object was
        // already dumped above; the back-reference is resolved by id.
        auto extraStart = Clock::now();
        for (auto* extraObj : extraObjects) {
            DumpTransitively(extraObj);
        }
        auto extraEnd = Clock::now();
        RuntimeLogInfo({kTagMemDump},
            "  dump/extra_objects: %.2f ms, count=%zu, buffer=%zu MB",
            std::chrono::duration<double, std::milli>(extraEnd - extraStart).count(),
            extraObjects.size(), memoryBuffer_.Size() / kBytesPerMB);
    }

    // Process a chunk of objects in CRT mode (parallel worker).
    void ProcessCRTObjectChunk(const std::vector<ObjHeader*>& allObjects,
                               size_t start, size_t end, WorkerState& ws) {
        for (size_t j = start; j < end; ++j) {
            // Prefetch next object's header to hide memory latency.
            if (j + 1 < end) {
                __builtin_prefetch(static_cast<const void*>(allObjects[j + 1]), 0, 1);
            }
            ObjHeader* obj = allObjects[j];
            DumpObjectOrArrayCRT(obj, &ws.buffer, ws.dataBuffer);
            EnqueuePermanentRefsParallel(obj, ws.queue);
        }
    }

    // Dump object or array in CRT mode with thread-local buffer.
    void DumpObjectOrArrayCRT(ObjHeader* obj, MemoryBuffer* buf, std::vector<uint8_t>& dataBuffer) {
        const TypeInfo* type = obj->type_info();
        if (type->IsArray()) {
            DumpArrayCRT(type, obj->array(), buf, dataBuffer);
        } else {
            DumpObjectCRT(type, obj, buf, dataBuffer);
        }
    }

    // Dump object in CRT mode with thread-local dataBuffer.
    void DumpObjectCRT(const TypeInfo* type, ObjHeader* obj, MemoryBuffer* buf, std::vector<uint8_t>& dataBuffer) {
        DumpU8(TAG_OBJECT, buf);
        DumpId(obj, buf);
        DumpId(type, buf);

        size_t size = type->instanceSize_;
        size_t dataOffset = sizeof(TypeInfo*);
        size_t dataSize = size - dataOffset;
        uint8_t* data = reinterpret_cast<uint8_t*>(obj) + dataOffset;

        // Thread-local buffer: copy the object body and clean CRT tagged references.
        CopyAndCleanObjectFields(type, data, dataSize, dataOffset, dataBuffer);

        DumpU32(dataSize, buf);
        DumpSpan(std_support::span<uint8_t>(dataBuffer.data(), dataSize), buf);
    }

    // Dump array in CRT mode with thread-local dataBuffer.
    void DumpArrayCRT(const TypeInfo* type, ArrayHeader* arr, MemoryBuffer* buf, std::vector<uint8_t>& dataBuffer) {
        DumpU8(TAG_ARRAY, buf);
        DumpId(arr, buf);
        DumpId(type, buf);

        uint32_t count = arr->count_;
        DumpU32(count, buf);

        int32_t elementSize = -type->instanceSize_;
        size_t dataOffset = alignUp(sizeof(ArrayHeader), elementSize);

        if (isStrip_ && (type != theArrayTypeInfo && type != theNativePtrArrayTypeInfo)) {
            DumpU32(0, buf);
        } else {
            size_t dataSize = elementSize * count;
            DumpU32(dataSize, buf);

            uint8_t* data = reinterpret_cast<uint8_t*>(arr) + dataOffset;
            if (type == theArrayTypeInfo) {
                // Only object arrays need CRT reference cleaning; primitive arrays are written as-is.
                CopyAndCleanObjectArray(data, count, elementSize, dataBuffer);
                DumpSpan(std_support::span<uint8_t>(dataBuffer.data(), dataSize), buf);
            } else {
                DumpSpan(std_support::span<uint8_t>(data, dataSize), buf);
            }
        }
    }

    // Enqueue permanent refs in parallel (thread-safe).
    void EnqueuePermanentRefsParallel(ObjHeader* obj, std::queue<ObjHeader*>& queue) {
        auto enqueueRef = [&](ObjHeader* encoded) {
            ObjHeader* refObj = DecodeDumpReference(encoded);
            if (isNullOrMarker(refObj)) return;
            if (common::Heap::IsHeapAddress(reinterpret_cast<void*>(refObj))) return;
            if (!refObj->permanent()) return;
            queue.push(refObj);
        };

        const TypeInfo* type = obj->type_info();
        if (type == theArrayTypeInfo) {
            ArrayHeader* arr = obj->array();
            int32_t elementSize = -type->instanceSize_;
            RuntimeCheck(elementSize == static_cast<int32_t>(sizeof(ObjHeader*)),
                "Kotlin object array element size must match pointer size");
            size_t dataOffset = alignUp(sizeof(ArrayHeader), elementSize);
            const uint8_t* data = reinterpret_cast<const uint8_t*>(arr) + dataOffset;
            for (uint32_t i = 0; i < arr->count_; i++) {
                ObjHeader* encoded = nullptr;
                std::memcpy(&encoded, data + i * sizeof(ObjHeader*), sizeof(encoded));
                enqueueRef(encoded);
            }
        } else {
            for (int32_t i = 0; i < type->objOffsetsCount_; i++) {
                ObjHeader* encoded = nullptr;
                std::memcpy(
                    &encoded,
                    reinterpret_cast<const uint8_t*>(obj) + type->objOffsets_[i],
                    sizeof(encoded));
                enqueueRef(encoded);
            }
        }
    }
#endif

    // Stages 5-6: stable references and enqueued objects. Returns end timestamp.
    TimePoint DumpFinalStages(TimePoint t5) {
        using Clock = std::chrono::high_resolution_clock;
        DumpStableRefs();
        auto t6 = Clock::now();
        RuntimeLogInfo({kTagMemDump},
            "  dump/stable_refs: %.2f ms, buffer=%zu MB",
            std::chrono::duration<double, std::milli>(t6 - t5).count(),
            memoryBuffer_.Size() / kBytesPerMB);

        int queuedCount = static_cast<int>(objQueue_.size());
        DumpEnqueuedObjects();
        auto t7 = Clock::now();
        RuntimeLogInfo({kTagMemDump},
            "  dump/enqueued: %.2f ms, queued=%d, dumped_objs=%zu, dumped_types=%zu, buffer=%zu MB",
            std::chrono::duration<double, std::milli>(t7 - t6).count(),
            queuedCount, dumpedObjs_.Size(), dumpedTypes_.Size(),
            memoryBuffer_.Size() / kBytesPerMB);
        return t7;
    }

    // Dumps the memory into the internal buffer (no compression yet).
    void Dump() {
        using Clock = std::chrono::high_resolution_clock;
        auto totalStart = Clock::now();

#ifdef ENABLE_CRT
        RuntimeLogInfo({kTagMemDump}, "Starting memory dump (CRT mode).");
#else
        RuntimeLogInfo({kTagMemDump}, "Starting memory dump (CMS mode).");
#endif

        DumpStr("Kotlin/Native dump 1.0.10");
        DumpBool(konan::isLittleEndian());
        DumpU8(sizeof(void*));
        auto t1 = Clock::now();
        RuntimeLogInfo({kTagMemDump},
            "  dump/header: %.2f ms",
            std::chrono::duration<double, std::milli>(t1 - totalStart).count());

        if (streamFd_ >= 0) {
            totalDumpSize_ += memoryBuffer_.FlushToFd(streamFd_);
        }

        auto t3 = DumpRootsAndThreads(t1);
        MaybeFlush();
        DumpHeapAndExtraObjects(t3);
        auto t5 = Clock::now();
        MaybeFlush();
        DumpFinalStages(t5);
        auto t7 = Clock::now();
        MaybeFlush();

        double totalMs = std::chrono::duration<double, std::milli>(t7 - totalStart).count();
        RuntimeLogInfo({kTagMemDump}, "  dump/total: %.2f ms", totalMs);
    }

    // Compresses the collected dump data into the given file descriptor.
    void CompressToFile(int fd) {
        memoryBuffer_.CompressToFile(fd, allowParallel_);
    }

    // Writes the collected raw dump data directly to fd (no compression).
    // Throws std::system_error on write failure.
    void WriteRawToFd(int fd) {
        const char* data = memoryBuffer_.Data();
        size_t size = memoryBuffer_.Size();
        const char* ptr = data;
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

    // Returns the size of the raw dump data in bytes.
    size_t GetDumpSize() const { return totalDumpSize_ + memoryBuffer_.Size(); }

    // Flush any remaining buffered data to streamFd_ (streaming mode only).
    void FlushRemaining() {
        if (streamFd_ >= 0 && memoryBuffer_.Size() > 0) {
            totalDumpSize_ += memoryBuffer_.FlushToFd(streamFd_);
        }
    }

private:
    // ---- Dump-record serialization (tag + payload writers) ----
    // All take an optional MemoryBuffer*; when nullptr, write to memoryBuffer_.

    template <typename T>
    void DumpSpan(std_support::span<T> span, MemoryBuffer* buf = nullptr) {
        MemoryBuffer& b = buf ? *buf : memoryBuffer_;
        b.Write(span.data(), span.size() * sizeof(T));
    }

    template <typename T>
    void DumpValue(T value, MemoryBuffer* buf = nullptr) {
        DumpSpan(std_support::span<T>(&value, 1), buf);
    }

    void DumpId(const void* ptr, MemoryBuffer* buf = nullptr) { DumpValue(ptr, buf); }

    void DumpBool(bool b, MemoryBuffer* buf = nullptr) { DumpU8(b ? 1 : 0, buf); }

    void DumpU8(uint8_t i, MemoryBuffer* buf = nullptr) { DumpValue(i, buf); }

    void DumpU32(uint32_t i, MemoryBuffer* buf = nullptr) { DumpValue(i, buf); }

    void DumpStr(const char* str, MemoryBuffer* buf = nullptr) {
        DumpSpan(std_support::span<const char>(str, strlen(str) + 1), buf);
    }

    void DumpString(ObjHeader* obj, MemoryBuffer* buf = nullptr) {
        char* str = CreateCStringFromString(obj);
        DumpStr(str, buf);
        DisposeCString(str);
    }

    void DumpStringOrEmptyIfNull(ObjHeader* obj, MemoryBuffer* buf = nullptr) {
        if (obj) {
            DumpString(obj, buf);
        } else {
            DumpStr("", buf);
        }
    }

    void DumpThread(ThreadData& thread) {
        RuntimeLogDebug({kTagMemDump}, "Dumping thread %" PRIuPTR, thread.threadId());
        DumpU8(TAG_THREAD);
        DumpId(&thread);
    }

    void DumpGlobalRoot(GlobalRootSet::Value& value) {
        RuntimeLogDebug({kTagMemDump}, "Dumping global root: source=%d, object=%p", static_cast<int>(value.source), value.object);
        DumpU8(TAG_GLOBAL_ROOT);
        DumpU8(UInt8(value.source));
        DumpId(value.object);
    }

    void DumpThreadRoot(ThreadData& thread, ThreadRootSet::Value& value) {
        RuntimeLogDebug({kTagMemDump}, "Dumping thread root: source=%d, object=%p", static_cast<int>(value.source), value.object);
        DumpU8(TAG_THREAD_ROOT);
        DumpId(&thread);
        DumpU8(UInt8(value.source));
        DumpId(value.object);
    }

#ifdef ENABLE_CRT
    // Decode a CRT tagged reference for the dump. A freed non-movable object becomes null.
    ObjHeader* DecodeDumpReference(ObjHeader* encoded) {
        common::RefField<false> field(reinterpret_cast<uintptr_t>(encoded));
        uintptr_t cleanValue = reinterpret_cast<uintptr_t>(field.GetTargetObject());
        if (cleanValue > 1 && common::Heap::IsHeapAddress(cleanValue)) {
            auto* region = common::RegionDesc::GetRegionDescAt(cleanValue);
            if (region->IsMonoSizeNonMovableRegion() &&
                    region->IsFreeNonMovableObject(reinterpret_cast<common::BaseObject*>(cleanValue))) {
                cleanValue = 0;
            }
        }
        return reinterpret_cast<ObjHeader*>(cleanValue);
    }

    ObjHeader* DecodeDumpReferenceAt(const uint8_t* address) {
        ObjHeader* encoded = nullptr;
        std::memcpy(&encoded, address, sizeof(encoded));
        return DecodeDumpReference(encoded);
    }

    void CleanDumpReferenceAt(uint8_t* address) {
        ObjHeader* decoded = DecodeDumpReferenceAt(address);
        std::memcpy(address, &decoded, sizeof(decoded));
    }

    void EnsureBufferSize(std::vector<uint8_t>& dataBuffer, size_t dataSize) {
        if (dataBuffer.size() < dataSize) {
            dataBuffer.resize(dataSize);
        }
    }

    void CopyAndCleanObjectFields(
            const TypeInfo* type,
            const uint8_t* data,
            size_t dataSize,
            size_t dataOffset,
            std::vector<uint8_t>& dataBuffer) {
        EnsureBufferSize(dataBuffer, dataSize);
        std::copy(data, data + dataSize, dataBuffer.data());
        for (int32_t i = 0; i < type->objOffsetsCount_; ++i) {
            RuntimeCheck(type->objOffsets_[i] >= static_cast<int32_t>(dataOffset),
                "Invalid CRT memory dump object reference offset");
            size_t fieldOffset = static_cast<size_t>(type->objOffsets_[i]) - dataOffset;
            RuntimeCheck(fieldOffset + sizeof(ObjHeader*) <= dataSize,
                "CRT memory dump object reference offset is outside object data");
            CleanDumpReferenceAt(dataBuffer.data() + fieldOffset);
        }
    }

    void CopyAndCleanObjectArray(
            const uint8_t* data,
            uint32_t count,
            int32_t elementSize,
            std::vector<uint8_t>& dataBuffer) {
        RuntimeCheck(elementSize == static_cast<int32_t>(sizeof(ObjHeader*)),
            "Kotlin object array element size must match pointer size");
        size_t dataSize = static_cast<size_t>(elementSize) * count;
        EnsureBufferSize(dataBuffer, dataSize);
        std::copy(data, data + dataSize, dataBuffer.data());
        for (uint32_t i = 0; i < count; ++i) {
            CleanDumpReferenceAt(dataBuffer.data() + i * sizeof(ObjHeader*));
        }
    }
#else
    ObjHeader* DecodeDumpReference(ObjHeader* encoded) { return encoded; }
#endif

    void DumpObject(const TypeInfo* type, ObjHeader* obj, MemoryBuffer* buf = nullptr) {
        RuntimeLogDebug({kTagMemDump}, "Dumping object %p of type %s", obj, type->fqName().c_str());
        DumpU8(TAG_OBJECT, buf);
        DumpId(obj, buf);
        DumpId(type, buf);

        size_t size = type->instanceSize_;
        size_t dataOffset = sizeof(TypeInfo*);
        size_t dataSize = size - dataOffset;
        uint8_t* data = reinterpret_cast<uint8_t*>(obj) + dataOffset;

        // CRT: copy the object body and clean tagged references. CMS: write the bytes unchanged.
#ifdef ENABLE_CRT
        checkUseCRT<CheckMode::Slow>([&] {
            CopyAndCleanObjectFields(type, data, dataSize, dataOffset, dataBuffer_);
            DumpU32(dataSize, buf);
            DumpSpan(std_support::span<uint8_t>(dataBuffer_.data(), dataSize), buf);
        }, [&] {
            DumpU32(dataSize, buf);
            DumpSpan(std_support::span<uint8_t>(data, dataSize), buf);
        });
#else
        DumpU32(dataSize, buf);
        DumpSpan(std_support::span<uint8_t>(data, dataSize), buf);
#endif
    }

    void DumpArray(const TypeInfo* type, ArrayHeader* arr, MemoryBuffer* buf = nullptr) {
        RuntimeLogDebug({kTagMemDump}, "Dumping array %p", arr);
        DumpU8(TAG_ARRAY, buf);
        DumpId(arr, buf);
        DumpId(type, buf);

        uint32_t count = arr->count_;
        DumpU32(count, buf);

        int32_t elementSize = -type->instanceSize_;
        size_t dataOffset = alignUp(sizeof(ArrayHeader), elementSize);

        if (isStrip_ && (type != theArrayTypeInfo && type != theNativePtrArrayTypeInfo)) {
            DumpU32(0, buf);
        } else {
            // theArrayTypeInfo / theNativePtrArrayTypeInfo array: write raw data.
            size_t dataSize = elementSize * count;
            DumpU32(dataSize, buf);

            uint8_t* data = reinterpret_cast<uint8_t*>(arr) + dataOffset;
#ifdef ENABLE_CRT
            checkUseCRT<CheckMode::Slow>([&] {
                if (type != theArrayTypeInfo) {
                    DumpSpan(std_support::span<uint8_t>(data, dataSize), buf);
                    return;
                }
                CopyAndCleanObjectArray(data, count, elementSize, dataBuffer_);
                DumpSpan(std_support::span<uint8_t>(dataBuffer_.data(), dataSize), buf);
            }, [&] {
                DumpSpan(std_support::span<uint8_t>(data, dataSize), buf);
            });
#else
            DumpSpan(std_support::span<uint8_t>(data, dataSize), buf);
#endif
        }
    }

    void DumpObjectOrArray(ObjHeader* obj, MemoryBuffer* buf = nullptr) {
        const TypeInfo* type = obj->type_info();
        if (type->IsArray()) {
            DumpArray(type, obj->array(), buf);
        } else {
            DumpObject(type, obj, buf);
        }
    }

    void EnqueuePermanentRefs(ObjHeader* obj) {
#ifdef ENABLE_CRT
        checkUseCRT<CheckMode::Slow>([&] {
            auto enqueueRef = [&](ObjHeader* encoded) {
                ObjHeader* refObj = DecodeDumpReference(encoded);
                if (isNullOrMarker(refObj)) return;
                // Heap objects are visited by ForEachObject; only permanent refs are enqueued here.
                if (common::Heap::IsHeapAddress(reinterpret_cast<void*>(refObj))) return;
                if (!refObj->permanent()) return;
                Enqueue(refObj);
            };

            const TypeInfo* type = obj->type_info();
            if (type == theArrayTypeInfo) {
                ArrayHeader* arr = obj->array();
                int32_t elementSize = -type->instanceSize_;
                RuntimeCheck(elementSize == static_cast<int32_t>(sizeof(ObjHeader*)),
                    "Kotlin object array element size must match pointer size");
                size_t dataOffset = alignUp(sizeof(ArrayHeader), elementSize);
                const uint8_t* data = reinterpret_cast<const uint8_t*>(arr) + dataOffset;
                for (uint32_t i = 0; i < arr->count_; i++) {
                    ObjHeader* encoded = nullptr;
                    std::memcpy(&encoded, data + i * sizeof(ObjHeader*), sizeof(encoded));
                    enqueueRef(encoded);
                }
            } else {
                for (int32_t i = 0; i < type->objOffsetsCount_; i++) {
                    ObjHeader* encoded = nullptr;
                    std::memcpy(
                        &encoded,
                        reinterpret_cast<const uint8_t*>(obj) + type->objOffsets_[i],
                        sizeof(encoded));
                    enqueueRef(encoded);
                }
            }
        });
#endif
    }

    void DumpType(const TypeInfo* type, MemoryBuffer* buf = nullptr) {
        RuntimeLogDebug({kTagMemDump}, "Dumping type %s", type->fqName().c_str());
        DumpU8(TAG_TYPE, buf);
        DumpId(type, buf);

        bool isArray = type->IsArray();
        bool isExtended = type->extendedInfo_ != nullptr;
        bool isObjectArray = type == theArrayTypeInfo;
        uint8_t flags =
                (isArray ? TYPE_FLAG_ARRAY : 0) | (isExtended ? TYPE_FLAG_EXTENDED : 0) | (isObjectArray ? TYPE_FLAG_OBJECT_ARRAY : 0);
        DumpU8(flags, buf);

        DumpId(type->superType_, buf);

        DumpStringOrEmptyIfNull(type->packageName_, buf);
        DumpStringOrEmptyIfNull(type->relativeName_, buf);

        if (type->IsArray()) {
            DumpArrayInfo(type, buf);
        } else {
            DumpObjectInfo(type, buf);
        }
    }

    void DumpArrayInfo(const TypeInfo* type, MemoryBuffer* buf = nullptr) {
        int32_t elementSize = -type->instanceSize_;
        DumpU32(elementSize, buf);

        if (type->extendedInfo_ != nullptr) {
            DumpArrayInfo(type->extendedInfo_, buf);
        }
    }

    void DumpArrayInfo(const ExtendedTypeInfo* extendedInfo, MemoryBuffer* buf = nullptr) {
        uint8_t elementType = -extendedInfo->fieldsCount_;
        DumpU8(elementType, buf);
    }

    void DumpObjectInfo(const TypeInfo* type, MemoryBuffer* buf = nullptr) {
        size_t dataOffset = sizeof(TypeInfo*);

        DumpU32(type->instanceSize_ - dataOffset, buf);
        DumpOffsets(type, dataOffset, buf);

        if (type->extendedInfo_ != nullptr) {
            DumpObjectInfo(type->extendedInfo_, dataOffset, buf);
        }
    }

    void DumpOffsets(const TypeInfo* type, size_t dataOffset, MemoryBuffer* buf = nullptr) {
        int32_t count = type->objOffsetsCount_;
        DumpU32(count, buf);
        for (int32_t i = 0; i < count; i++) {
            DumpU32(type->objOffsets_[i] - dataOffset, buf);
        }
    }

    void DumpObjectInfo(const ExtendedTypeInfo* extendedInfo, size_t dataOffset, MemoryBuffer* buf = nullptr) {
        int32_t fieldsCount = extendedInfo->fieldsCount_;
        DumpU32(fieldsCount, buf);
        for (int32_t i = 0; i < fieldsCount; i++) {
            DumpU32(extendedInfo->fieldOffsets_[i] - dataOffset, buf);
            DumpU8(extendedInfo->fieldTypes_[i], buf);
            DumpStr(extendedInfo->fieldNames_[i], buf);
        }
    }

    void DumpTransitively(const TypeInfo* type, MemoryBuffer* buf = nullptr) {
        if (dumpedTypes_.Insert(type)) {
            // Dump super-type recursively, as the depth is not going to be a problem.
            if (type->superType_ != nullptr) {
                DumpTransitively(type->superType_, buf);
            }

            DumpType(type, buf);
        }
    }

    void DumpTransitively(ObjHeader* obj) {
        if (dumpedObjs_.Insert(obj)) {
            DumpTransitively(obj->type_info());

            DumpObjectOrArray(obj);

#ifdef ENABLE_CRT
            checkUseCRT<CheckMode::Slow>([&] {
                EnqueuePermanentRefs(obj);
            }, [&] {
                traverseReferredObjects(obj, [&](auto refObj) { Enqueue(refObj); });
            });
#else
            traverseReferredObjects(obj, [&](auto refObj) { Enqueue(refObj); });
#endif
        }
    }

    void DumpTransitively(ExtraObjectData* extraObj) {
        RuntimeLogDebug({kTagMemDump}, "Dumping extra object %p", extraObj);
        DumpU8(TAG_EXTRA_OBJECT);
        DumpId(extraObj);

        ObjHeader* baseObj = nullptr;
#ifdef ENABLE_CRT
        checkUseCRT<CheckMode::Slow>([&] {
            ObjHeader* encoded = nullptr;
            extraObj->forEachRefField([&](ObjHeader* value) { encoded = value; });
            baseObj = DecodeDumpReference(encoded);
        }, [&] {
            baseObj = extraObj->GetBaseObject();
        });
#else
        baseObj = extraObj->GetBaseObject();
#endif
        DumpId(baseObj);

        if (!isNullOrMarker(baseObj)) {
            Enqueue(baseObj);
        }

        void* associatedObject =
#if defined(KONAN_OBJC_INTEROP) || defined(KONAN_OHOS)
                extraObj->AssociatedObject().load();
#else
                nullptr;
#endif
        DumpId(associatedObject);
    }

    void DumpTransitively(GlobalRootSet::Value& value) {
        ObjHeader* obj = value.object;
        if (isNullOrMarker(obj)) {
            return;
        }

        DumpGlobalRoot(value);

        Enqueue(obj);
    }

    void DumpTransitively(ThreadData& thread, ThreadRootSet::Value& value) {
        ObjHeader* obj = value.object;
        if (isNullOrMarker(obj)) {
            return;
        }

        DumpThreadRoot(thread, value);

        Enqueue(obj);
    }

    void Enqueue(ObjHeader* obj) { objQueue_.push(obj); }

    void DumpEnqueuedObjects() {
        while (!objQueue_.empty()) {
            auto obj = objQueue_.front();
            objQueue_.pop();
            DumpTransitively(obj);
        }
    }

    // ---- Parallel heap-object dump ----
    struct HeapDumpTiming {
        size_t objectCount;
        double scanMs;     // combined collect + type-dump + prefill
        double parallelMs;
        double mergeMs;
    };

    // WorkerState is defined earlier in the class to be accessible by both CMS and CRT functions.

    // Threshold for single-threaded fallback on tiny heaps.
    static constexpr size_t kMinParallelObjects = 10000;

    // Determine thread count clamped to [kMinThreads, kMaxConcurrency].
    static size_t DetermineThreadCount() {
        size_t numThreads = std::max(kMinThreads, static_cast<size_t>(std::thread::hardware_concurrency()));
        if (numThreads > kMaxConcurrency) { numThreads = kMaxConcurrency; }
        return numThreads;
    }

    // Result of a parallel dispatch + merge operation.
    struct DispatchResult {
        size_t numThreads;
        size_t chunkSize;
        double dispatchMs;
        double parallelMs;   // thread run time (join - dispatch)
        double mergeMs;
        size_t mergedBytes;
        size_t mergedQueued;
    };

    // Shared parallel dispatch: sets up workers, spawns threads, waits, merges.
    // workerFn:  void(const std::vector<ObjHeader*>&, size_t start, size_t end, WorkerState&)
    // setupFn:   void(WorkerState&, size_t estimatedPerWorker)
    template <typename WorkerFn, typename SetupFn>
    DispatchResult DispatchAndMergeWorkers(
            const std::vector<ObjHeader*>& allObjects,
            size_t totalObjects,
            size_t estimatedBytesPerObject,
            WorkerFn workerFn,
            SetupFn setupFn) {
        using Clock = std::chrono::high_resolution_clock;

        size_t numThreads = DetermineThreadCount();
        if (numThreads == 0) { return {0, 0, 0.0, 0.0, 0.0, 0, 0}; }

        size_t chunkSize = (totalObjects + numThreads - 1) / numThreads;
        std::vector<WorkerState> workers(numThreads);
        size_t estimatedPerWorker =
                (totalObjects * estimatedBytesPerObject) / numThreads + kBytesPerMB;
        for (auto& w : workers) {
            w.buffer.Reserve(estimatedPerWorker);
            setupFn(w, estimatedPerWorker);
        }

        std::vector<std::thread> threads;
        threads.reserve(numThreads);
        auto dispatchStart = Clock::now();
        for (size_t i = 0; i < numThreads; ++i) {
            size_t start = i * chunkSize;
            size_t end = std::min(start + chunkSize, totalObjects);
            if (start >= end) { break; }
            // Do not capture `this`: workerFn does not use it, and -Werror flags unused captures.
            threads.emplace_back([&allObjects, &workers, &workerFn, start, end, i]() {
                workerFn(allObjects, start, end, workers[i]);
            });
        }
        auto dispatchEnd = Clock::now();

        for (auto& t : threads) { t.join(); }
        auto joinEnd = Clock::now();

        auto mergeStart = Clock::now();
        auto [mergedBytes, mergedQueued] = MergeWorkerBuffers(workers);
        auto mergeEnd = Clock::now();

        return {numThreads, chunkSize,
                std::chrono::duration<double, std::milli>(dispatchEnd - dispatchStart).count(),
                std::chrono::duration<double, std::milli>(joinEnd - dispatchEnd).count(),
                std::chrono::duration<double, std::milli>(mergeEnd - mergeStart).count(),
                mergedBytes, mergedQueued};
    }

    // Single-pass scan: collects object pointers, pre-dumps types,
    // and populates the global object set. Returns scan duration in ms.
    double ScanHeapObjects(std::vector<ObjHeader*>& allObjects) {
        using Clock = std::chrono::high_resolution_clock;
        auto t0 = Clock::now();
        allObjects.reserve(kInitialObjectSetCapacity);
        GlobalData::Instance().allocator().TraverseAllocatedObjects([&](auto obj) {
            allObjects.push_back(obj);
            DumpTransitively(obj->type_info());
            dumpedObjs_.Insert(obj);
        });
        auto t1 = Clock::now();
        return std::chrono::duration<double, std::milli>(t1 - t0).count();
    }

    // Single-threaded fallback for tiny heaps. Returns dump duration in ms.
    double DumpHeapSingleThreaded(const std::vector<ObjHeader*>& allObjects) {
        using Clock = std::chrono::high_resolution_clock;
        auto t0 = Clock::now();
        size_t n = allObjects.size();
        for (size_t j = 0; j < n; ++j) {
            if (j + 1 < n) {
                __builtin_prefetch(static_cast<const void*>(allObjects[j + 1]), 0, 1);
            }
            ObjHeader* obj = allObjects[j];
            DumpObjectOrArray(obj);
            traverseReferredObjects(obj, [this](auto refObj) {
                if (!dumpedObjs_.Contains(refObj)) { Enqueue(refObj); }
            });
        }
        auto t1 = Clock::now();
        return std::chrono::duration<double, std::milli>(t1 - t0).count();
    }

    // Worker body: dumps objects [start, end) from allObjects into ws.buffer.
    void ProcessObjectChunk(const std::vector<ObjHeader*>& allObjects,
                            size_t start, size_t end, WorkerState& ws) {
        for (size_t j = start; j < end; ++j) {
            // Prefetch next object's header to hide memory latency.
            // Objects are accessed in random order (by pointer), so
            // prefetching 1 ahead overlaps memory fetch with current work.
            if (j + 1 < end) {
                __builtin_prefetch(static_cast<const void*>(allObjects[j + 1]), 0, 1);
            }
            ObjHeader* obj = allObjects[j];
            DumpObjectOrArray(obj, &ws.buffer);
            traverseReferredObjects(obj, [this, &ws](auto refObj) {
                // Filter sentinel values: traverseReferredObjects
                // may expose null (0) or marker (1) pointers on
                // some platforms.  Skip them to avoid false enqueues
                // and potential crashes during queue processing.
                if (!isNullOrMarker(refObj) && !dumpedObjs_.Contains(refObj)) {
                    ws.queue.push(refObj);
                }
            });
        }
    }

    // Merges per-thread buffers into the global buffer and transfers
    // leftover queue entries. Returns {mergedBytes, mergedQueued}.
    // In streaming mode (streamFd_ >= 0), writes worker buffers directly
    // to fd, skipping the merge copy (~400 MB saved).
    std::pair<size_t, size_t> MergeWorkerBuffers(std::vector<WorkerState>& workers) {
        size_t mergedBytes = 0;
        size_t mergedQueued = 0;
        for (auto& ws : workers) {
            mergedBytes += ws.buffer.Size();
        }
        if (streamFd_ >= 0) {
            // Streaming: write directly to fd, no merge copy.
            for (auto& ws : workers) {
                totalDumpSize_ += ws.buffer.FlushToFd(streamFd_);
                while (!ws.queue.empty()) {
                    objQueue_.push(ws.queue.front());
                    ws.queue.pop();
                    ++mergedQueued;
                }
            }
        } else {
            // Non-streaming: merge into memoryBuffer_ for later compression.
            memoryBuffer_.Reserve(memoryBuffer_.Size() + mergedBytes);
            for (auto& ws : workers) {
                memoryBuffer_.Append(ws.buffer);
                while (!ws.queue.empty()) {
                    objQueue_.push(ws.queue.front());
                    ws.queue.pop();
                    ++mergedQueued;
                }
            }
        }
        return {mergedBytes, mergedQueued};
    }

    HeapDumpTiming DumpHeapObjectsParallel() {
        // --- Sub-stage 3a: combined scan ---
        std::vector<ObjHeader*> allObjects;
        double scanMs = ScanHeapObjects(allObjects);
        size_t totalObjects = allObjects.size();

        // Fallback to single-threaded for tiny heaps.
        size_t numThreads = DetermineThreadCount();
        if (!allowParallel_ || totalObjects < kMinParallelObjects || numThreads < kMinThreads) {
            double parallelMs = DumpHeapSingleThreaded(allObjects);
            return {totalObjects, scanMs, parallelMs, 0.0};
        }

        // --- Sub-stage 3b: dispatch parallel workers ---
        // Estimate: typical object dump ~60 bytes.
        constexpr size_t kEstimatedBytesPerObject = 60;
        auto result = DispatchAndMergeWorkers(allObjects, totalObjects,
            kEstimatedBytesPerObject,
            [this](const std::vector<ObjHeader*>& objs, size_t start, size_t end, WorkerState& ws) {
                ProcessObjectChunk(objs, start, end, ws);
            },
            [](WorkerState&, size_t) {});

        RuntimeLogInfo({kTagMemDump},
            "  dump/heap_parallel: threads=%zu, objects=%zu, chunksize=%.1f K, "
            "merged_queued=%zu, buffer=%zu MB",
            result.numThreads, totalObjects, result.chunkSize / kBytesPerKBDouble,
            result.mergedQueued, result.mergedBytes / kBytesPerMB);
        MaybeFlush();

        return {totalObjects, scanMs, result.parallelMs, result.mergeMs};
    }

    uint8_t UInt8(GlobalRootSet::Source source) {
        switch (source) {
            case GlobalRootSet::Source::kGlobal:
                return 1;
            case GlobalRootSet::Source::kStableRef:
                return 2;
        }
        return 0;
    }

    uint8_t UInt8(ThreadRootSet::Source source) {
        switch (source) {
            case ThreadRootSet::Source::kStack:
                return 1;
            case ThreadRootSet::Source::kTLS:
                return 2;
            case ThreadRootSet::Source::kHandle:
                return 3;
        }
        return 0;
    }

    void DumpStableRefs() {
        auto& registry = mm::ExternalRCRefRegistry::instance();
        // Keep dumping read-only: disposed refs are reclaimed by the GC thread.
        registry.forEachUndisposedLocked([&](mm::ExternalRCRefImpl* ref, KRef obj) {
            if (obj != nullptr) {
                RuntimeLogDebug({kTagMemDump}, "Dumping stable ref %p -> %p", ref, obj);
                DumpU8(TAG_STABLE_REF);
                DumpId(ref);
                DumpId(obj);

                Enqueue(obj);
            }
        });
    }

    const uint8_t TAG_TYPE = 0x01;
    const uint8_t TAG_OBJECT = 0x02;
    const uint8_t TAG_ARRAY = 0x03;
    const uint8_t TAG_EXTRA_OBJECT = 0x04;
    const uint8_t TAG_THREAD = 0x05;
    const uint8_t TAG_GLOBAL_ROOT = 0x06;
    const uint8_t TAG_THREAD_ROOT = 0x07;
    const uint8_t TAG_STABLE_REF = 0x08;

    const uint8_t TYPE_FLAG_ARRAY = 1 << 0;
    const uint8_t TYPE_FLAG_EXTENDED = 1 << 1;
    const uint8_t TYPE_FLAG_OBJECT_ARRAY = 1 << 2;

    // In-memory buffer that collects all raw dump data before compression.
    MemoryBuffer memoryBuffer_;

    // A set of already dumped type pointers.
    PointerSet dumpedTypes_;

    // A set of already dumped objects.
    PointerSet dumpedObjs_;

    // A queue of objects to dump transitively.
    std::queue<ObjHeader*> objQueue_;

    bool isStrip_ = false;
    bool allowParallel_ = true;

    // Streaming support: when streamFd_ >= 0, the buffer is flushed
    // to this fd periodically during Dump() to avoid holding the full
    // dump in memory. Used by the sync DumpMemory path.
    static constexpr size_t kFlushThreshold = 64 * 1024 * 1024;  // 64 MB
    int streamFd_ = -1;
    size_t totalDumpSize_ = 0;  // bytes already flushed to fd

    // Flush buffer to streamFd_ if it exceeds the threshold.
    void MaybeFlush() {
        if (streamFd_ >= 0 && memoryBuffer_.Size() >= kFlushThreshold) {
            totalDumpSize_ += memoryBuffer_.FlushToFd(streamFd_);
        }
    }

    // Reusable buffer for CRT mode to avoid per-object heap allocation
    // when copying object/array data for pointer cleaning.
    std::vector<uint8_t> dataBuffer_;
};

void PrepareForMemoryDump() {
    mm::GlobalData::Instance().threadRegistry().PublishAll();
}

void DumpMemoryOrThrow(int fd, bool isStrip, bool allowParallel) {
    using Clock = std::chrono::high_resolution_clock;

    // Phase 1: Dump memory into internal buffer (no compression).
    auto dumpStart = Clock::now();
    MemoryDumper dumper(isStrip, /* streamFd = */ -1, allowParallel);
    dumper.Dump();
    auto dumpEnd = Clock::now();

    // Phase 2: Compress collected data into fd.
    RuntimeLogInfo({kTagMemDump},
        "Starting %s compression of %zu bytes",
        allowParallel ? "parallel" : "single-threaded", dumper.GetDumpSize());
    auto compressStart = Clock::now();
    dumper.CompressToFile(fd);
    auto compressEnd = Clock::now();

    // Record precise timing for each phase.
    double dumpMs = std::chrono::duration<double, std::milli>(dumpEnd - dumpStart).count();
    double compressMs = std::chrono::duration<double, std::milli>(compressEnd - compressStart).count();
    double totalMs = std::chrono::duration<double, std::milli>(compressEnd - dumpStart).count();

    RuntimeLogInfo({kTagMemDump},
        ">>> Timing: dump=%.2f ms, compress=%.2f ms, total=%.2f ms, raw_size=%zu bytes",
        dumpMs, compressMs, totalMs, dumper.GetDumpSize());
}

bool DumpMemory(int fd) noexcept {
    PrepareForMemoryDump();

    bool success = true;
    auto dumpStart = std::chrono::high_resolution_clock::now();
    MemoryDumper dumper(false, fd);
    try {
        dumper.Dump();
        dumper.FlushRemaining();
        auto dumpEnd = std::chrono::high_resolution_clock::now();

        double dumpMs = std::chrono::duration<double, std::milli>(dumpEnd - dumpStart).count();
        RuntimeLogInfo({kTagMemDump},
            ">>> DumpMemory: dump=%.2f ms, raw_size=%zu bytes (streamed)",
            dumpMs, dumper.GetDumpSize());
    } catch (const std::system_error& e) {
        success = false;
        try {
            dumper.FlushRemaining();
        } catch (...) {
            RuntimeLogError({kTagMemDump}, "Memory dump FlushRemaining after error also failed");
        }
        RuntimeLogError({kTagMemDump}, "Memory dump error: %s", e.what());
    }
    return success;
}

} // namespace kotlin::mm

/*
 * Copyright (C) 2026 Huawei Device Co., Ltd.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the LICENSE file.
 */

#ifndef RUNTIME_NATIVE_STACK_ANCHOR_H
#define RUNTIME_NATIVE_STACK_ANCHOR_H

#include <array>
#include <atomic>
#include <cstddef>
#include <cstdint>

namespace kotlin {
namespace thread_dump {

constexpr size_t kMaxPrimaryFramesForAnchorFallback = 2;
constexpr size_t kMaxNativeStackAnchorDepth = 64;

struct NativeStackAnchor {
    uintptr_t framePointer = 0;
    uintptr_t programCounter = 0;
};

constexpr bool shouldUseNativeStackAnchorFallback(size_t primaryFrameCount, size_t anchoredFrameCount) noexcept {
    return primaryFrameCount <= kMaxPrimaryFramesForAnchorFallback && anchoredFrameCount > primaryFrameCount;
}

constexpr size_t nativeStackAnchorSavedDepth(size_t depth, size_t overflowDepth) noexcept {
    return overflowDepth == 0 ? depth : kMaxNativeStackAnchorDepth + overflowDepth;
}

class NativeStackAnchorStack final {
public:
    NativeStackAnchor current() const noexcept {
        NativeStackAnchor anchor;
        anchor.framePointer = framePointer_.load(std::memory_order_acquire);
        anchor.programCounter = anchor.framePointer == 0 ? 0 : programCounter_.load(std::memory_order_relaxed);
        return anchor;
    }

    void setCurrent(NativeStackAnchor anchor) noexcept {
        programCounter_.store(anchor.programCounter, std::memory_order_relaxed);
        framePointer_.store(anchor.framePointer, std::memory_order_release);
    }

    size_t savedDepth() const noexcept {
        return nativeStackAnchorSavedDepth(depth_, overflowDepth_);
    }

    void pushCurrent() noexcept {
        if (overflowDepth_ != 0) {
            ++overflowDepth_;
        } else if (depth_ == anchors_.size()) {
            overflowAnchor_ = current();
            overflowDepth_ = 1;
        } else {
            anchors_[depth_++] = current();
        }
        clearCurrent();
    }

    void popCurrent() noexcept {
        clearCurrent();
        if (overflowDepth_ != 0) {
            if (--overflowDepth_ == 0) {
                setCurrent(overflowAnchor_);
                overflowAnchor_ = {};
            }
        } else if (depth_ != 0) {
            setCurrent(anchors_[--depth_]);
        }
    }

    void clearCurrent() noexcept {
        setCurrent({});
    }

    void clearAll() noexcept {
        clearCurrent();
        depth_ = 0;
        overflowDepth_ = 0;
        overflowAnchor_ = {};
    }

private:
    std::atomic<uintptr_t> framePointer_{0};
    std::atomic<uintptr_t> programCounter_{0};
    std::array<NativeStackAnchor, kMaxNativeStackAnchorDepth> anchors_{};
    NativeStackAnchor overflowAnchor_{};
    size_t depth_ = 0;
    size_t overflowDepth_ = 0;
};

void setNativeStackAnchor(uintptr_t framePointer, uintptr_t programCounter) noexcept;
void clearCurrentNativeStackAnchor() noexcept;
void clearNativeStackAnchor() noexcept;
void pushNativeStackAnchor() noexcept;
void popNativeStackAnchor() noexcept;

} // namespace thread_dump
} // namespace kotlin

#endif // RUNTIME_NATIVE_STACK_ANCHOR_H

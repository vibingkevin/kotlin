/*
 * Copyright (C) 2026 Huawei Device Co., Ltd.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the LICENSE file.
 */

#include "thread/ThreadJsonApi.h"

#include <chrono>
#include <vector>

#include "SafePoint.hpp"
#include "StackTrace.hpp"
#include "ThreadDump.hpp"
#include "DfxJson.h"

namespace dfx {
namespace {

constexpr int64_t DUMP_ALL_BUDGET_MS = 2000;
constexpr size_t DUMP_ALL_THREAD_CAP = 100;
constexpr int PARTIAL_RESULT_CODE = 30005;
constexpr size_t BYTES_PER_KIB = 1024;
// Keep serialized thread stacks well below WebSocket::MAX_FRAME_SIZE (1 MiB) so
// envelope fields, stats, and warnings never trigger a 1002 protocol close.
constexpr size_t SINGLE_STACK_MAX_FRAMES_JSON_KIB = 512;
constexpr size_t SINGLE_STACK_MAX_FRAMES_JSON_BYTES = SINGLE_STACK_MAX_FRAMES_JSON_KIB * BYTES_PER_KIB;
constexpr size_t DUMP_ALL_MAX_THREADS_JSON_KIB = 768;
constexpr size_t DUMP_ALL_MAX_THREADS_JSON_BYTES = DUMP_ALL_MAX_THREADS_JSON_KIB * BYTES_PER_KIB;

std::string framesJson(const kotlin::StackTrace<>& frames) {
    std::string out = "[";
    bool first = true;
    size_t emittedFrames = 0;
    for (const auto& part : kotlin::GetStackTraceFrameParts(frames.data())) {
        if (part.inlinedFramesSkipped) {
            continue;
        }
        if (emittedFrames >= kotlin::thread_dump::kMaxUserVisibleStackFrames) {
            break;
        }
        std::string file;
        long line = -1;
        splitLocation(part.location, file, line);
        std::string item = frameJson(part.symbol, file, line, part.image, part.imageOffset, part.inlined);
        if (!first && out.size() + item.size() > SINGLE_STACK_MAX_FRAMES_JSON_BYTES) {
            break;
        }
        if (!first) {
            out += ',';
        }
        first = false;
        out += item;
        ++emittedFrames;
    }
    out += "]";
    return out;
}

std::string threadJson(const kotlin::thread_dump::ThreadInfo& t, const std::string& frames, const char* capture) {
    std::string out = "{\"tid\":";
    out += std::to_string(t.tid);
    out += ",\"name\":\"";
    out += jsonEscape(t.name);
    out += "\",\"domain\":\"";
    out += t.domain;
    out += "\",\"osState\":\"";
    out += t.osState;
    out += "\",\"frames\":";
    out += frames;
    out += ",\"capture\":\"";
    out += capture;
    out += "\"}";
    return out;
}

const kotlin::thread_dump::ThreadInfo* findListedThread(
        const std::vector<kotlin::thread_dump::ThreadInfo>& threads, int64_t tid) {
    for (const auto& thread : threads) {
        if (static_cast<int64_t>(thread.tid) == tid) {
            return &thread;
        }
    }
    return nullptr;
}

const char* captureLabel(kotlin::thread_dump::CaptureStatus status, size_t frameCount) {
    if (status == kotlin::thread_dump::CaptureStatus::CAPTURED) {
        return frameCount == 0 ? "empty" : "ok";
    }
    if (status == kotlin::thread_dump::CaptureStatus::TIMED_OUT) {
        return "timeout";
    }
    if (status == kotlin::thread_dump::CaptureStatus::NOT_REGISTERED) {
        return "gone";
    }
    return "failed";
}

std::string detailWithTid(int64_t tid, const char* reason) {
    return std::string("{\"tid\":") + std::to_string(tid) + ",\"reason\":\"" + reason + "\"}";
}

} // namespace

std::string threadListJson() {
    std::string out = "{\"threads\":[";
    bool first = true;
    for (const auto& t : kotlin::thread_dump::listThreads()) {
        if (!first) {
            out += ',';
        }
        first = false;
        out += "{\"tid\":";
        out += std::to_string(t.tid);
        out += ",\"name\":\"";
        out += jsonEscape(t.name);
        out += "\",\"domain\":\"";
        out += t.domain;
        out += "\",\"osState\":\"";
        out += t.osState;
        out += "\"}";
    }
    out += "]}";
    return out;
}

namespace {

struct WalkCounts {
    size_t expected = 0;
    size_t received = 0;
    size_t timedOut = 0;
    size_t failed = 0;
    size_t gone = 0;
    size_t capped = 0;
};

std::string walkDetail(const WalkCounts& counts) {
    const size_t missing = counts.timedOut + counts.failed + counts.gone + counts.capped;
    const char* reason = "thread-cap";
    if (counts.timedOut > 0) {
        reason = "timeout";
    } else if (counts.failed > 0) {
        reason = "capture-failed";
    } else if (counts.gone > 0) {
        reason = "target-gone";
    }
    std::string detail = "{\"reason\":\"";
    detail += reason;
    detail += "\",\"received\":";
    detail += std::to_string(counts.received);
    detail += ",\"expected\":";
    detail += std::to_string(counts.expected);
    detail += ",\"missing\":";
    detail += std::to_string(missing);
    detail += ",\"timedOut\":";
    detail += std::to_string(counts.timedOut);
    detail += ",\"failed\":";
    detail += std::to_string(counts.failed);
    detail += ",\"capped\":";
    detail += std::to_string(counts.capped);
    detail += "}";
    return detail;
}

StackQuery finishAllStacks(const std::string& threadsJson, const WalkCounts& counts, long long elapsedMs) {
    const size_t missing = counts.timedOut + counts.failed + counts.gone + counts.capped;
    const std::string detail = walkDetail(counts);
    if (counts.received == 0 && counts.expected > 0) {
        const bool onlyGone = counts.timedOut == 0 && counts.failed == 0 && counts.gone > 0;
        const StackQueryKind kind = onlyGone ? StackQueryKind::NOT_FOUND : StackQueryKind::TIMEOUT;
        return StackQuery{kind, detail};
    }
    std::string body = "{\"threads\":";
    body += threadsJson;
    body += ",\"stats\":{\"elapsedMs\":";
    body += std::to_string(elapsedMs);
    body += ",\"threadCount\":";
    body += std::to_string(counts.expected);
    body += ",\"received\":";
    body += std::to_string(counts.received);
    body += ",\"expected\":";
    body += std::to_string(counts.expected);
    body += ",\"timedOut\":";
    body += std::to_string(counts.timedOut);
    body += ",\"failed\":";
    body += std::to_string(counts.failed);
    body += ",\"capped\":";
    body += std::to_string(counts.capped);
    body += "}";
    if (missing > 0) {
        body += ",\"warnings\":[{\"code\":";
        body += std::to_string(PARTIAL_RESULT_CODE);
        body += ",\"detail\":";
        body += detail;
        body += "}]";
    }
    body += "}";
    return StackQuery{StackQueryKind::RESULT, std::move(body)};
}

void recordCapture(kotlin::thread_dump::CaptureStatus status, WalkCounts& counts) {
    if (status == kotlin::thread_dump::CaptureStatus::CAPTURED) {
        ++counts.received;
        return;
    }
    if (status == kotlin::thread_dump::CaptureStatus::TIMED_OUT) {
        ++counts.timedOut;
        return;
    }
    if (status == kotlin::thread_dump::CaptureStatus::NOT_REGISTERED) {
        ++counts.gone;
        return;
    }
    ++counts.failed;
}

} // namespace

StackQuery queryThreadStack(int64_t tid) {
    const auto threads = kotlin::thread_dump::listThreads();
    const auto* info = findListedThread(threads, tid);
    if (info == nullptr) {
        return StackQuery{StackQueryKind::NOT_FOUND, detailWithTid(tid, "unknown")};
    }
    kotlin::thread_dump::ExclusiveDumpGuard exclusive;
    if (!exclusive) {
        return StackQuery{StackQueryKind::BUSY, "{\"reason\":\"exclusive-dump\"}"};
    }
    kotlin::thread_dump::CaptureStatus status = kotlin::thread_dump::CaptureStatus::FAILED;
    const auto frames = kotlin::thread_dump::captureThreadStack(
            static_cast<uint64_t>(tid), kotlin::thread_dump::kSingleCaptureBudgetMs, status);
    if (status == kotlin::thread_dump::CaptureStatus::NOT_REGISTERED) {
        return StackQuery{StackQueryKind::NOT_FOUND, detailWithTid(tid, "unknown")};
    }
    if (status == kotlin::thread_dump::CaptureStatus::TIMED_OUT) {
        return StackQuery{StackQueryKind::TIMEOUT, detailWithTid(tid, "timeout")};
    }
    if (status != kotlin::thread_dump::CaptureStatus::CAPTURED) {
        return StackQuery{StackQueryKind::FAILED, detailWithTid(tid, "capture-failed")};
    }
    const char* capture = frames.size() == 0 ? "empty" : "ok";
    return StackQuery{StackQueryKind::RESULT, threadJson(*info, framesJson(frames), capture)};
}

StackQuery queryAllStacks() {
    const auto start = std::chrono::steady_clock::now();
    const auto deadline = start + std::chrono::milliseconds(DUMP_ALL_BUDGET_MS);
    kotlin::thread_dump::ExclusiveDumpGuard exclusive;
    if (!exclusive) {
        return StackQuery{StackQueryKind::BUSY, "{\"reason\":\"exclusive-dump\"}"};
    }
    const auto listed = kotlin::thread_dump::listThreads();
    WalkCounts counts;
    counts.expected = listed.size();
    const size_t visitLimit = counts.expected < DUMP_ALL_THREAD_CAP ? counts.expected : DUMP_ALL_THREAD_CAP;
    counts.capped = counts.expected - visitLimit;
    std::string threads = "[";
    bool first = true;
    for (size_t index = 0; index < visitLimit; ++index) {
        const auto remaining = std::chrono::duration_cast<std::chrono::milliseconds>(
                deadline - std::chrono::steady_clock::now()).count();
        if (remaining <= 0) {
            counts.timedOut += visitLimit - index;
            break;
        }
        // Same as dumpAllThreadStacks: safePoint between captures to avoid a registry-lock deadlock.
        kotlin::thread_dump::serviceSafePointIfNeeded();
        const int64_t budget = remaining < kotlin::thread_dump::kSingleCaptureBudgetMs
                ? remaining
                : kotlin::thread_dump::kSingleCaptureBudgetMs;
        kotlin::thread_dump::CaptureStatus status = kotlin::thread_dump::CaptureStatus::FAILED;
        const auto frames = kotlin::thread_dump::captureThreadStack(listed[index].tid, budget, status);
        const bool captured = status == kotlin::thread_dump::CaptureStatus::CAPTURED;
        const std::string frameText = captured ? framesJson(frames) : "[]";
        const size_t frameCount = captured ? frames.size() : 0;
        const std::string entry = threadJson(listed[index], frameText, captureLabel(status, frameCount));
        if (!first && threads.size() + entry.size() >= DUMP_ALL_MAX_THREADS_JSON_BYTES) {
            counts.capped += visitLimit - index;
            break;
        }
        if (!first) {
            threads += ',';
        }
        first = false;
        threads += entry;
        recordCapture(status, counts);
    }
    threads += "]";
    const auto elapsedMs = std::chrono::duration_cast<std::chrono::milliseconds>(
            std::chrono::steady_clock::now() - start).count();
    return finishAllStacks(threads, counts, elapsedMs);
}

} // namespace dfx

/*
 * Copyright (C) 2026 Huawei Device Co., Ltd.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the LICENSE file.
 */

#include "LockRegistry.hpp"

#include <algorithm>
#include <atomic>
#include <chrono>
#include <cstdint>
#include <cstring>
#include <mutex>
#include <thread>
#include <vector>

#include "gtest/gtest.h"

#include "Porting.h"

using namespace kotlin;

#if ENABLE_LOCK_REGISTRY

namespace {

constexpr uint64_t kDefaultWatchdogIntervalMs = 1000;
constexpr uint64_t CONTENTION_TIMEOUT_MS = 5000;
constexpr uint64_t SHORT_CONTENTION_TIMEOUT_MS = 40;
constexpr uint64_t FAST_WATCHDOG_INTERVAL_MS = 20;
constexpr size_t EXPECTED_CONCURRENT_THREADS = 2;
constexpr auto HOLDER_LOCK_DURATION = std::chrono::milliseconds(500);
constexpr auto REPORT_POLL_INTERVAL = std::chrono::milliseconds(5);
constexpr auto kLockType = "kotlin.native.concurrent.Lock";
constexpr auto kWorkerMutexType = "pthread_mutex@Worker";
constexpr auto kLockCycleWaitDuration = std::chrono::seconds(2);

enum class TestLockType : uint8_t {
    kOther,
    kKotlinLock,
    kWorkerMutex,
};

struct ReportCopy {
    bool isCycle = false;
    uint64_t holderTid = 0;
    uint64_t waiterTid = 0;
    uint64_t waitMs = 0;
    TestLockType lockType = TestLockType::kOther;
};

std::mutex gReportsMutex;
std::vector<ReportCopy> gReports;

void onReport(const lock_report::LockReport& report, void*) noexcept {
    try {
        ReportCopy copy;
        copy.isCycle = report.isCycle;
        copy.holderTid = report.holderTid;
        copy.waiterTid = report.waiterTid;
        copy.waitMs = report.waitMs;
        if (report.lockType != nullptr && std::strcmp(report.lockType, kWorkerMutexType) == 0) {
            copy.lockType = TestLockType::kWorkerMutex;
        } else if (report.lockType != nullptr && std::strcmp(report.lockType, kLockType) == 0) {
            copy.lockType = TestLockType::kKotlinLock;
        }
        std::lock_guard<std::mutex> guard(gReportsMutex);
        gReports.push_back(copy);
    } catch (...) {
        // Keep allocation failures in the test callback from terminating the process.
    }
}

size_t cycleWaiterCount() {
    std::lock_guard<std::mutex> guard(gReportsMutex);
    std::vector<uint64_t> waiters;
    for (const auto& report : gReports) {
        if (!report.isCycle) {
            continue;
        }
        bool seen = false;
        for (uint64_t waiter : waiters) {
            if (waiter == report.waiterTid) {
                seen = true;
                break;
            }
        }
        if (!seen) {
            waiters.push_back(report.waiterTid);
        }
    }
    return waiters.size();
}

size_t timeoutCount(uint64_t holderTid, uint64_t waiterTid, uint64_t minWaitMs) {
    std::lock_guard<std::mutex> guard(gReportsMutex);
    size_t count = 0;
    for (const auto& report : gReports) {
        if (!report.isCycle && report.holderTid == holderTid && report.waiterTid == waiterTid &&
            report.waitMs >= minWaitMs) {
            ++count;
        }
    }
    return count;
}

size_t cycleWaiterCountForType(TestLockType lockType) {
    std::lock_guard<std::mutex> guard(gReportsMutex);
    std::vector<uint64_t> waiters;
    for (const auto& report : gReports) {
        if (!report.isCycle || report.lockType != lockType) {
            continue;
        }
        if (std::find(waiters.begin(), waiters.end(), report.waiterTid) == waiters.end()) {
            waiters.push_back(report.waiterTid);
        }
    }
    return waiters.size();
}

bool waitForReadyThreads(const std::atomic<size_t>& ready) {
    const auto deadline = std::chrono::steady_clock::now() + kLockCycleWaitDuration;
    while (std::chrono::steady_clock::now() < deadline) {
        if (ready.load(std::memory_order_acquire) == EXPECTED_CONCURRENT_THREADS) {
            return true;
        }
        std::this_thread::yield();
    }
    return ready.load(std::memory_order_acquire) == EXPECTED_CONCURRENT_THREADS;
}

bool waitForCycleWaiterCount(size_t expected) {
    const auto deadline = std::chrono::steady_clock::now() + kLockCycleWaitDuration;
    while (std::chrono::steady_clock::now() < deadline) {
        if (cycleWaiterCount() >= expected) {
            return true;
        }
        std::this_thread::sleep_for(REPORT_POLL_INTERVAL);
    }
    return cycleWaiterCount() >= expected;
}

bool waitForTimeoutReport(uint64_t holderTid, uint64_t waiterTid, uint64_t minWaitMs) {
    const auto deadline = std::chrono::steady_clock::now() + kLockCycleWaitDuration;
    while (std::chrono::steady_clock::now() < deadline) {
        if (timeoutCount(holderTid, waiterTid, minWaitMs) > 0) {
            return true;
        }
        std::this_thread::sleep_for(REPORT_POLL_INTERVAL);
    }
    return timeoutCount(holderTid, waiterTid, minWaitMs) > 0;
}

// Record opposing ownership and wait edges without blocking on the application locks.
void recordObjectLockCycle(uint64_t firstLock, uint64_t secondLock) {
    std::atomic<size_t> ready{0};
    std::atomic<bool> releaseHolders{false};
    std::thread first([&] {
        lock_registry::notifyLockAcquired(firstLock, kLockType);
        ready.fetch_add(1, std::memory_order_acq_rel);
        while (ready.load(std::memory_order_acquire) < EXPECTED_CONCURRENT_THREADS &&
               !releaseHolders.load(std::memory_order_acquire)) {
            std::this_thread::yield();
        }
        if (ready.load(std::memory_order_acquire) == EXPECTED_CONCURRENT_THREADS) {
            lock_registry::notifyBeforeLock(secondLock, kLockType);
        }
        while (!releaseHolders.load(std::memory_order_acquire)) {
            std::this_thread::yield();
        }
        lock_registry::notifyLockReleased(firstLock);
    });
    std::thread second([&] {
        lock_registry::notifyLockAcquired(secondLock, kLockType);
        ready.fetch_add(1, std::memory_order_acq_rel);
        while (ready.load(std::memory_order_acquire) < EXPECTED_CONCURRENT_THREADS &&
               !releaseHolders.load(std::memory_order_acquire)) {
            std::this_thread::yield();
        }
        if (ready.load(std::memory_order_acquire) == EXPECTED_CONCURRENT_THREADS) {
            lock_registry::notifyBeforeLock(firstLock, kLockType);
        }
        while (!releaseHolders.load(std::memory_order_acquire)) {
            std::this_thread::yield();
        }
        lock_registry::notifyLockReleased(secondLock);
    });
    const bool threadsReady = waitForReadyThreads(ready);
    const bool cycleDetected = threadsReady && waitForCycleWaiterCount(EXPECTED_CONCURRENT_THREADS);
    releaseHolders.store(true, std::memory_order_release);
    first.join();
    second.join();
    EXPECT_TRUE(threadsReady);
    EXPECT_TRUE(cycleDetected);
}

class LockRegistryFixture : public ::testing::Test {
protected:
    void SetUp() override {
        {
            std::lock_guard<std::mutex> guard(gReportsMutex);
            gReports.clear();
        }
        lock_registry::setRuntimeEnabled(true);
        lock_registry::setContentionTimeoutMs(CONTENTION_TIMEOUT_MS);
        lock_registry::setWatchdogIntervalMs(kDefaultWatchdogIntervalMs);
        lock_registry::setReportCallback(&onReport, nullptr);
    }

    void TearDown() override {
        lock_registry::setReportCallback(nullptr, nullptr);
        lock_registry::setRuntimeEnabled(false);
    }
};

} // namespace

TEST_F(LockRegistryFixture, ZeroWatchdogIntervalClampsToDefault) {
    lock_registry::setWatchdogIntervalMs(0);
    EXPECT_EQ(lock_registry::getWatchdogIntervalMs(), kDefaultWatchdogIntervalMs);
}

TEST_F(LockRegistryFixture, DisabledSwitchDropsNotifies) {
    lock_registry::setRuntimeEnabled(false);
    EXPECT_FALSE(lock_registry::enabled());
    const uint64_t lock = lock_registry::nextObjectLockToken();
    lock_registry::notifyLockAcquired(lock, kLockType);
    lock_registry::notifyBeforeLock(lock, kLockType);
    std::lock_guard<std::mutex> guard(gReportsMutex);
    EXPECT_TRUE(gReports.empty());
}

TEST_F(LockRegistryFixture, ReenterDoesNotReport) {
    const uint64_t lock = lock_registry::nextObjectLockToken();
    lock_registry::notifyLockAcquired(lock, kLockType);
    lock_registry::notifyLockAcquired(lock, kLockType);
    lock_registry::notifyLockReleased(lock);
    lock_registry::notifyLockReleased(lock);
    std::lock_guard<std::mutex> guard(gReportsMutex);
    EXPECT_TRUE(gReports.empty());
}

TEST_F(LockRegistryFixture, ObjectLockTokensAreDistinctAndNonZero) {
    const uint64_t first = lock_registry::nextObjectLockToken();
    const uint64_t second = lock_registry::nextObjectLockToken();
    EXPECT_NE(first, 0u);
    EXPECT_NE(second, 0u);
    EXPECT_NE(first, second);
}

TEST_F(LockRegistryFixture, ObjectLockCycleGraphReportsBothWaiters) {
    const uint64_t lock1 = lock_registry::nextObjectLockToken();
    const uint64_t lock2 = lock_registry::nextObjectLockToken();
    recordObjectLockCycle(lock1, lock2);
    EXPECT_EQ(cycleWaiterCount(), EXPECTED_CONCURRENT_THREADS);
}

TEST_F(LockRegistryFixture, WorkerMutexCycleReportsBothWaiters) {
    lock_registry::setWatchdogIntervalMs(FAST_WATCHDOG_INTERVAL_MS);
    static pthread_mutex_t workerMutex1 = PTHREAD_MUTEX_INITIALIZER;
    static pthread_mutex_t workerMutex2 = PTHREAD_MUTEX_INITIALIZER;
    std::atomic<size_t> ready{0};
    std::atomic<bool> releaseHolders{false};
    std::atomic<int> mutexErrors{0};
    std::thread first([&] {
        const bool locked = pthread_mutex_lock(&workerMutex1) == 0;
        if (!locked) {
            mutexErrors.fetch_add(1, std::memory_order_relaxed);
        }
        if (locked) {
            lock_registry::notifyLockAcquired(&workerMutex1, kWorkerMutexType);
        }
        ready.fetch_add(1, std::memory_order_acq_rel);
        while (ready.load(std::memory_order_acquire) < EXPECTED_CONCURRENT_THREADS &&
               !releaseHolders.load(std::memory_order_acquire)) {
            std::this_thread::yield();
        }
        if (locked && ready.load(std::memory_order_acquire) == EXPECTED_CONCURRENT_THREADS) {
            lock_registry::notifyBeforeLock(&workerMutex2, kWorkerMutexType);
        }
        if (locked) {
            while (!releaseHolders.load(std::memory_order_acquire)) {
                std::this_thread::yield();
            }
            lock_registry::notifyLockReleased(&workerMutex1);
            if (pthread_mutex_unlock(&workerMutex1) != 0) {
                mutexErrors.fetch_add(1, std::memory_order_relaxed);
            }
        }
    });
    std::thread second([&] {
        const bool locked = pthread_mutex_lock(&workerMutex2) == 0;
        if (!locked) {
            mutexErrors.fetch_add(1, std::memory_order_relaxed);
        }
        if (locked) {
            lock_registry::notifyLockAcquired(&workerMutex2, kWorkerMutexType);
        }
        ready.fetch_add(1, std::memory_order_acq_rel);
        while (ready.load(std::memory_order_acquire) < EXPECTED_CONCURRENT_THREADS &&
               !releaseHolders.load(std::memory_order_acquire)) {
            std::this_thread::yield();
        }
        if (locked && ready.load(std::memory_order_acquire) == EXPECTED_CONCURRENT_THREADS) {
            lock_registry::notifyBeforeLock(&workerMutex1, kWorkerMutexType);
        }
        if (locked) {
            while (!releaseHolders.load(std::memory_order_acquire)) {
                std::this_thread::yield();
            }
            lock_registry::notifyLockReleased(&workerMutex2);
            if (pthread_mutex_unlock(&workerMutex2) != 0) {
                mutexErrors.fetch_add(1, std::memory_order_relaxed);
            }
        }
    });
    const bool threadsReady = waitForReadyThreads(ready);
    const bool cycleDetected = threadsReady && waitForCycleWaiterCount(EXPECTED_CONCURRENT_THREADS);
    releaseHolders.store(true, std::memory_order_release);
    first.join();
    second.join();

    EXPECT_TRUE(threadsReady);
    EXPECT_TRUE(cycleDetected);
    EXPECT_EQ(mutexErrors.load(std::memory_order_relaxed), 0);
    EXPECT_EQ(cycleWaiterCountForType(TestLockType::kWorkerMutex), EXPECTED_CONCURRENT_THREADS);
}

TEST_F(LockRegistryFixture, MixedObjectAndWorkerMutexCycleReportsBothLockTypes) {
    const uint64_t objectLock = lock_registry::nextObjectLockToken();
    static pthread_mutex_t workerMutex = PTHREAD_MUTEX_INITIALIZER;
    std::atomic<size_t> ready{0};
    std::atomic<bool> releaseHolders{false};
    std::atomic<int> mutexErrors{0};
    std::thread objectLockHolder([&] {
        lock_registry::notifyLockAcquired(objectLock, kLockType);
        ready.fetch_add(1, std::memory_order_acq_rel);
        while (ready.load(std::memory_order_acquire) < EXPECTED_CONCURRENT_THREADS &&
               !releaseHolders.load(std::memory_order_acquire)) {
            std::this_thread::yield();
        }
        if (ready.load(std::memory_order_acquire) == EXPECTED_CONCURRENT_THREADS) {
            lock_registry::notifyBeforeLock(&workerMutex, kWorkerMutexType);
        }
        while (!releaseHolders.load(std::memory_order_acquire)) {
            std::this_thread::yield();
        }
        lock_registry::notifyLockReleased(objectLock);
    });
    std::thread workerMutexHolder([&] {
        const bool locked = pthread_mutex_lock(&workerMutex) == 0;
        if (!locked) {
            mutexErrors.fetch_add(1, std::memory_order_relaxed);
        }
        if (locked) {
            lock_registry::notifyLockAcquired(&workerMutex, kWorkerMutexType);
        }
        ready.fetch_add(1, std::memory_order_acq_rel);
        while (ready.load(std::memory_order_acquire) < EXPECTED_CONCURRENT_THREADS &&
               !releaseHolders.load(std::memory_order_acquire)) {
            std::this_thread::yield();
        }
        if (locked && ready.load(std::memory_order_acquire) == EXPECTED_CONCURRENT_THREADS) {
            lock_registry::notifyBeforeLock(objectLock, kLockType);
        }
        if (locked) {
            while (!releaseHolders.load(std::memory_order_acquire)) {
                std::this_thread::yield();
            }
            lock_registry::notifyLockReleased(&workerMutex);
            if (pthread_mutex_unlock(&workerMutex) != 0) {
                mutexErrors.fetch_add(1, std::memory_order_relaxed);
            }
        }
    });
    const bool threadsReady = waitForReadyThreads(ready);
    const bool cycleDetected = threadsReady && waitForCycleWaiterCount(EXPECTED_CONCURRENT_THREADS);
    releaseHolders.store(true, std::memory_order_release);
    objectLockHolder.join();
    workerMutexHolder.join();

    EXPECT_TRUE(threadsReady);
    EXPECT_TRUE(cycleDetected);
    EXPECT_EQ(mutexErrors.load(std::memory_order_relaxed), 0);
    EXPECT_EQ(cycleWaiterCount(), EXPECTED_CONCURRENT_THREADS);
    EXPECT_EQ(cycleWaiterCountForType(TestLockType::kKotlinLock), 1u);
    EXPECT_EQ(cycleWaiterCountForType(TestLockType::kWorkerMutex), 1u);
}

TEST_F(LockRegistryFixture, ReleasedHolderIsNotACycle) {
    const uint64_t lock1 = lock_registry::nextObjectLockToken();
    const uint64_t lock2 = lock_registry::nextObjectLockToken();
    std::atomic<size_t> ready{0};
    std::thread parked([&] {
        lock_registry::notifyLockAcquired(lock1, kLockType);
        lock_registry::notifyLockReleased(lock1);
        ready.fetch_add(1, std::memory_order_acq_rel);
        while (ready.load(std::memory_order_acquire) < EXPECTED_CONCURRENT_THREADS) {
            std::this_thread::yield();
        }
        lock_registry::notifyBeforeLock(lock2, kLockType);
    });
    std::thread other([&] {
        while (ready.load(std::memory_order_acquire) == 0) {
            std::this_thread::yield();
        }
        lock_registry::notifyLockAcquired(lock2, kLockType);
        ready.fetch_add(1, std::memory_order_acq_rel);
        lock_registry::notifyBeforeLock(lock1, kLockType);
    });
    parked.join();
    other.join();
    EXPECT_EQ(cycleWaiterCount(), 0u);
}

TEST_F(LockRegistryFixture, ContentionTimeoutReportsOnce) {
    lock_registry::setContentionTimeoutMs(SHORT_CONTENTION_TIMEOUT_MS);
    lock_registry::setWatchdogIntervalMs(FAST_WATCHDOG_INTERVAL_MS);
    const uint64_t lock = lock_registry::nextObjectLockToken();
    std::atomic<uint64_t> holderTid{0};
    std::atomic<uint64_t> waiterTid{0};
    std::atomic<bool> holderReady{false};
    std::thread holder([&] {
        holderTid.store(static_cast<uint64_t>(konan::currentThreadId()), std::memory_order_release);
        lock_registry::notifyLockAcquired(lock, kLockType);
        holderReady.store(true, std::memory_order_release);
        std::this_thread::sleep_for(HOLDER_LOCK_DURATION);
        lock_registry::notifyLockReleased(lock);
    });
    while (!holderReady.load(std::memory_order_acquire)) {
        std::this_thread::yield();
    }
    std::thread waiter([&] {
        waiterTid.store(static_cast<uint64_t>(konan::currentThreadId()), std::memory_order_release);
        lock_registry::notifyBeforeLock(lock, kLockType);
    });
    waiter.join();
    holder.join();
    const uint64_t holderId = holderTid.load(std::memory_order_acquire);
    const uint64_t waiterId = waiterTid.load(std::memory_order_acquire);
    EXPECT_EQ(timeoutCount(holderId, waiterId, SHORT_CONTENTION_TIMEOUT_MS), 1u);
}

TEST_F(LockRegistryFixture, WorkerMutexContentionReportsWhilePthreadLockIsBlocked) {
    lock_registry::setContentionTimeoutMs(SHORT_CONTENTION_TIMEOUT_MS);
    lock_registry::setWatchdogIntervalMs(FAST_WATCHDOG_INTERVAL_MS);
    pthread_mutex_t workerMutex = PTHREAD_MUTEX_INITIALIZER;
    std::atomic<uint64_t> holderTid{0};
    std::atomic<uint64_t> waiterTid{0};
    std::atomic<bool> holderReady{false};
    std::atomic<bool> holderLockSucceeded{false};
    std::atomic<bool> waiterLockSucceeded{false};
    std::atomic<bool> waiterReady{false};
    std::atomic<bool> releaseHolder{false};
    std::thread holder([&] {
        if (pthread_mutex_lock(&workerMutex) != 0) {
            holderReady.store(true, std::memory_order_release);
            return;
        }
        holderLockSucceeded.store(true, std::memory_order_release);
        holderTid.store(static_cast<uint64_t>(konan::currentThreadId()), std::memory_order_release);
        lock_registry::notifyLockAcquired(&workerMutex, kWorkerMutexType);
        holderReady.store(true, std::memory_order_release);
        while (!releaseHolder.load(std::memory_order_acquire)) {
            std::this_thread::sleep_for(std::chrono::milliseconds(1));
        }
        lock_registry::notifyLockReleased(&workerMutex);
        if (pthread_mutex_unlock(&workerMutex) != 0) {
            holderLockSucceeded.store(false, std::memory_order_release);
        }
    });
    while (!holderReady.load(std::memory_order_acquire)) {
        std::this_thread::yield();
    }
    std::thread waiter([&] {
        if (!holderLockSucceeded.load(std::memory_order_acquire)) {
            waiterReady.store(true, std::memory_order_release);
            return;
        }
        waiterTid.store(static_cast<uint64_t>(konan::currentThreadId()), std::memory_order_release);
        waiterReady.store(true, std::memory_order_release);
        lock_registry::notifyBeforeLock(&workerMutex, kWorkerMutexType);
        if (pthread_mutex_lock(&workerMutex) != 0) {
            return;
        }
        waiterLockSucceeded.store(true, std::memory_order_release);
        lock_registry::notifyLockAcquired(&workerMutex, kWorkerMutexType);
        lock_registry::notifyLockReleased(&workerMutex);
        if (pthread_mutex_unlock(&workerMutex) != 0) {
            waiterLockSucceeded.store(false, std::memory_order_release);
        }
    });
    while (!waiterReady.load(std::memory_order_acquire)) {
        std::this_thread::yield();
    }
    const uint64_t holderId = holderTid.load(std::memory_order_acquire);
    const uint64_t waiterId = waiterTid.load(std::memory_order_acquire);
    const bool timeoutReported = waitForTimeoutReport(holderId, waiterId, SHORT_CONTENTION_TIMEOUT_MS);
    releaseHolder.store(true, std::memory_order_release);
    waiter.join();
    holder.join();

    EXPECT_TRUE(holderLockSucceeded.load(std::memory_order_acquire));
    EXPECT_TRUE(waiterLockSucceeded.load(std::memory_order_acquire));
    EXPECT_TRUE(timeoutReported);
    EXPECT_EQ(timeoutCount(holderId, waiterId, SHORT_CONTENTION_TIMEOUT_MS), 1u);
}

#else

TEST(LockRegistryTest, DisabledBuildIsInert) {
    lock_registry::setRuntimeEnabled(true);
    EXPECT_FALSE(lock_registry::enabled());
    EXPECT_EQ(lock_registry::getContentionTimeoutMs(), 0u);
    const uint64_t lock = lock_registry::nextObjectLockToken();
    EXPECT_EQ(lock, 0u);
    lock_registry::notifyLockAcquired(lock, "kotlin.native.concurrent.Lock");
    lock_registry::notifyBeforeLock(lock, "kotlin.native.concurrent.Lock");
    lock_registry::notifyLockReleased(lock);
    EXPECT_FALSE(lock_registry::enabled());
}

#endif

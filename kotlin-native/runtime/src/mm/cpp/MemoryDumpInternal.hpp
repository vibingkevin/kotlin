/*
 * Copyright 2024 JetBrains s.r.o. Use of this source code is governed by the Apache 2.0 license
 * that can be found in the LICENSE file.
 */

#pragma once

#include <cstddef>

#include "Logging.hpp"

namespace kotlin::mm {

constexpr auto kTagMemDump = kotlin::logging::Tag::kMemoryDump;
constexpr size_t kBytesPerMB = 1024 * 1024;
constexpr double kBytesPerMBDouble = 1024.0 * 1024.0;
constexpr double kBytesPerKBDouble = 1024.0;
constexpr size_t kMaxConcurrency = 16;
constexpr size_t kMinThreads = 2;
constexpr double kPercentMultiplier = 100.0;

void PrepareForMemoryDump();
// allowParallel: false forces a single-threaded walk/gzip (tests or small dumps).
void DumpMemoryOrThrow(int fd, bool isStrip, bool allowParallel = true);

} // namespace kotlin::mm

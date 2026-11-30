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

#ifndef RUNTIME_UTF8_UTILS_H
#define RUNTIME_UTF8_UTILS_H

#include <cstddef>

#include "Common.h"

namespace kotlin {
namespace utf8 {

constexpr unsigned char CONTINUATION_MASK = 0xC0;
constexpr unsigned char CONTINUATION_BITS = 0x80;
constexpr unsigned char TWO_BYTE_MASK = 0xE0;
constexpr unsigned char TWO_BYTE_LEAD = 0xC0;
constexpr unsigned char THREE_BYTE_MASK = 0xF0;
constexpr unsigned char THREE_BYTE_LEAD = 0xE0;
constexpr unsigned char FOUR_BYTE_MASK = 0xF8;
constexpr unsigned char FOUR_BYTE_LEAD = 0xF0;
constexpr size_t TWO_BYTE_LENGTH = 2;
constexpr size_t THREE_BYTE_LENGTH = 3;
constexpr size_t FOUR_BYTE_LENGTH = 4;

// Removes an incomplete trailing sequence from a prefix of valid UTF-8. This does not validate
// arbitrary byte sequences. The caller supplies at least length readable bytes.
inline ALWAYS_INLINE size_t CompleteUtf8PrefixLength(const char* text, size_t length) noexcept
{
    if (length == 0) {
        return 0;
    }
    size_t sequenceStart = length - 1;
    while (sequenceStart > 0 &&
        (static_cast<unsigned char>(text[sequenceStart]) & CONTINUATION_MASK) == CONTINUATION_BITS) {
        --sequenceStart;
    }
    const unsigned char lead = static_cast<unsigned char>(text[sequenceStart]);
    size_t sequenceLength = 1;
    if ((lead & TWO_BYTE_MASK) == TWO_BYTE_LEAD) {
        sequenceLength = TWO_BYTE_LENGTH;
    } else if ((lead & THREE_BYTE_MASK) == THREE_BYTE_LEAD) {
        sequenceLength = THREE_BYTE_LENGTH;
    } else if ((lead & FOUR_BYTE_MASK) == FOUR_BYTE_LEAD) {
        sequenceLength = FOUR_BYTE_LENGTH;
    }
    return length - sequenceStart < sequenceLength ? sequenceStart : length;
}

} // namespace utf8
} // namespace kotlin

#endif // RUNTIME_UTF8_UTILS_H

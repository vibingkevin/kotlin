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

#ifndef KOTLIN_NATIVE_DFX_JSON_READER_H
#define KOTLIN_NATIVE_DFX_JSON_READER_H

#include <cstddef>
#include <cstdint>
#include <string>
#include <unordered_map>

namespace dfx {

enum class JsonType { NULL_VALUE, BOOLEAN, NUMBER, STRING, OBJECT, ARRAY };

struct JsonValue {
    JsonType type = JsonType::NULL_VALUE;
    std::string raw;
    std::string text;

    /** Reads a whole JSON integer without truncation, fractions or exponent conversion. */
    bool ReadInt64(int64_t& out) const noexcept;
};

struct JsonDocument {
    JsonType type = JsonType::NULL_VALUE;
    bool duplicateMembers = false;
    bool duplicateTopLevelMembers = false;
    std::unordered_map<std::string, JsonValue> fields;

    /** Returns only a top-level member; absent members are distinct from null values. */
    const JsonValue* Find(const std::string& name) const noexcept;
};

/** Validates complete JSON, including strings and nested values, without requiring an object root. */
bool ReadJsonDocument(const std::string& input, JsonDocument& out);

/** Validates one JSON object and reads a unique top-level signed 64-bit integer field. */
extern "C" bool RuntimeDfxReadJsonInt64Field(const char* json, size_t size, const char* key, int64_t* out) noexcept;

} // namespace dfx

#endif // KOTLIN_NATIVE_DFX_JSON_READER_H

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

#include "JsonReader.h"

#include <charconv>
#include <string>
#include <string_view>
#include <unordered_set>

namespace dfx {
namespace {
constexpr size_t MAX_JSON_DEPTH = 32;
constexpr size_t MAX_JSON_OBJECT_FIELDS = 4096;
constexpr unsigned HEX_RADIX = 16;
constexpr unsigned HEX_LETTER_OFFSET = 10;
constexpr unsigned HEX_QUAD_LENGTH = 4;
constexpr std::string_view UNICODE_ESCAPE_PREFIX = R"(\u)";
constexpr unsigned HIGH_SURROGATE_MIN = 0xD800;
constexpr unsigned LOW_SURROGATE_MIN = 0xDC00;
constexpr unsigned SURROGATE_MAX = 0xDFFF;
constexpr unsigned SURROGATE_SHIFT = 10;
constexpr unsigned ASTRAL_BASE = 0x10000;
constexpr unsigned UTF8_CONTINUATION_MASK = 0x3F;
constexpr unsigned UTF8_CONTINUATION_LEAD = 0x80;
constexpr unsigned UTF8_TWO_BYTE_LEAD = 0xC0;
constexpr unsigned UTF8_THREE_BYTE_LEAD = 0xE0;
constexpr unsigned UTF8_FOUR_BYTE_LEAD = 0xF0;
constexpr unsigned UTF8_PAYLOAD_BITS = 6;
constexpr unsigned UTF8_TWO_BYTE_CONTINUATIONS = 1;
constexpr unsigned UTF8_THREE_BYTE_CONTINUATIONS = 2;
constexpr unsigned UTF8_FOUR_BYTE_CONTINUATIONS = 3;
constexpr unsigned MAX_CODE_POINT = 0x10FFFF;
constexpr unsigned CONTROL_CHAR_LIMIT = 0x20;
constexpr unsigned UTF8_TWO_BYTE_MIN_LEAD = 0xC2;
constexpr unsigned UTF8_FOUR_BYTE_MAX_LEAD = 0xF4;
constexpr unsigned UTF8_THREE_BYTE_MIN_POINT = 0x800;
constexpr unsigned UTF8_TWO_BYTE_PAYLOAD_MASK = 0x1F;
constexpr unsigned UTF8_THREE_BYTE_PAYLOAD_MASK = 0x0F;
constexpr unsigned UTF8_FOUR_BYTE_PAYLOAD_MASK = 0x07;

bool IsDigit(char value) noexcept
{
    return value >= '0' && value <= '9';
}

int HexDigit(char value) noexcept
{
    if (IsDigit(value)) {
        return value - '0';
    }
    if (value >= 'a' && value <= 'f') {
        return value - 'a' + HEX_LETTER_OFFSET;
    }
    if (value >= 'A' && value <= 'F') {
        return value - 'A' + HEX_LETTER_OFFSET;
    }
    return -1;
}

void AppendCodePoint(std::string* out, unsigned value)
{
    if (out == nullptr) {
        return;
    }
    if (value < UTF8_CONTINUATION_LEAD) {
        out->push_back(static_cast<char>(value));
        return;
    }
    unsigned continuations = UTF8_TWO_BYTE_CONTINUATIONS;
    unsigned lead = UTF8_TWO_BYTE_LEAD;
    if (value >= ASTRAL_BASE) {
        continuations = UTF8_FOUR_BYTE_CONTINUATIONS;
        lead = UTF8_FOUR_BYTE_LEAD;
    } else if (value >= UTF8_THREE_BYTE_MIN_POINT) {
        continuations = UTF8_THREE_BYTE_CONTINUATIONS;
        lead = UTF8_THREE_BYTE_LEAD;
    }
    out->push_back(static_cast<char>(lead | (value >> (UTF8_PAYLOAD_BITS * continuations))));
    while (continuations > 0) {
        --continuations;
        out->push_back(static_cast<char>(UTF8_CONTINUATION_LEAD |
            ((value >> (UTF8_PAYLOAD_BITS * continuations)) & UTF8_CONTINUATION_MASK)));
    }
}

class JsonReader final {
public:
    JsonReader(std::string_view input, JsonDocument& document) : input_(input), document_(document) {}

    bool Read();

private:
    void SkipWhitespace();
    bool Consume(char value);
    bool ReadValue(size_t depth, JsonValue* out = nullptr);
    bool ReadObject(size_t depth);
    bool ReadMember(size_t depth, std::unordered_set<std::string>& keys);
    bool ReadArray(size_t depth);
    bool ReadString(std::string* out);
    bool ReadEscape(std::string* out);
    bool ReadUnicodeEscape(std::string* out);
    bool ReadHexQuad(unsigned& out);
    bool ReadUtf8(unsigned char lead, std::string* out);
    bool ReadNumber();
    bool ReadDigits();
    bool ReadLiteral(std::string_view literal);

    std::string_view input_;
    JsonDocument& document_;
    size_t pos_ = 0;
};

void JsonReader::SkipWhitespace()
{
    while (pos_ < input_.size()) {
        const char value = input_[pos_];
        if (value != ' ' && value != '\t' && value != '\r' && value != '\n') {
            return;
        }
        ++pos_;
    }
}

bool JsonReader::Consume(char value)
{
    SkipWhitespace();
    if (pos_ == input_.size() || input_[pos_] != value) {
        return false;
    }
    ++pos_;
    return true;
}

bool JsonReader::Read()
{
    JsonValue root;
    if (!ReadValue(0, &root)) {
        return false;
    }
    SkipWhitespace();
    document_.type = root.type;
    return pos_ == input_.size();
}

bool JsonReader::ReadObject(size_t depth)
{
    if (depth >= MAX_JSON_DEPTH || !Consume('{')) {
        return false;
    }
    if (Consume('}')) {
        return true;
    }
    std::unordered_set<std::string> keys;
    do {
        if (keys.size() >= MAX_JSON_OBJECT_FIELDS || !ReadMember(depth, keys)) {
            return false;
        }
        if (Consume('}')) {
            return true;
        }
    } while (Consume(','));
    return false;
}

bool JsonReader::ReadMember(size_t depth, std::unordered_set<std::string>& keys)
{
    SkipWhitespace();
    std::string key;
    if (!ReadString(&key) || !Consume(':')) {
        return false;
    }
    if (!keys.insert(key).second) {
        document_.duplicateMembers = true;
        if (depth == 0) {
            document_.duplicateTopLevelMembers = true;
        }
    }
    JsonValue value;
    if (!ReadValue(depth + 1, depth == 0 ? &value : nullptr)) {
        return false;
    }
    if (depth == 0) {
        document_.fields.emplace(std::move(key), std::move(value));
    }
    return true;
}

bool JsonReader::ReadArray(size_t depth)
{
    if (depth >= MAX_JSON_DEPTH || !Consume('[')) {
        return false;
    }
    if (Consume(']')) {
        return true;
    }
    do {
        if (!ReadValue(depth + 1)) {
            return false;
        }
        if (Consume(']')) {
            return true;
        }
    } while (Consume(','));
    return false;
}

bool JsonReader::ReadLiteral(std::string_view literal)
{
    if (input_.substr(pos_, literal.size()) != literal) {
        return false;
    }
    pos_ += literal.size();
    return true;
}

bool JsonReader::ReadValue(size_t depth, JsonValue* out)
{
    SkipWhitespace();
    if (pos_ == input_.size()) {
        return false;
    }
    const size_t start = pos_;
    bool valid = false;
    JsonType type = JsonType::NULL_VALUE;
    switch (input_[pos_]) {
        case '{':
            type = JsonType::OBJECT;
            valid = ReadObject(depth);
            break;
        case '[':
            type = JsonType::ARRAY;
            valid = ReadArray(depth);
            break;
        case '"':
            type = JsonType::STRING;
            valid = ReadString(out == nullptr ? nullptr : &out->text);
            break;
        case 't':
        case 'f':
            type = JsonType::BOOLEAN;
            valid = ReadLiteral(input_[pos_] == 't' ? "true" : "false");
            break;
        case 'n':
            valid = ReadLiteral("null");
            break;
        default:
            type = JsonType::NUMBER;
            valid = ReadNumber();
    }
    if (valid && out != nullptr) {
        out->type = type;
        out->raw.assign(input_.data() + start, pos_ - start);
    }
    return valid;
}

bool JsonReader::ReadDigits()
{
    const size_t start = pos_;
    while (pos_ < input_.size() && IsDigit(input_[pos_])) {
        ++pos_;
    }
    return pos_ != start;
}

bool JsonReader::ReadNumber()
{
    if (input_[pos_] == '-') {
        ++pos_;
    }
    if (pos_ == input_.size()) {
        return false;
    }
    if (input_[pos_] == '0') {
        ++pos_;
    } else if (!ReadDigits()) {
        return false;
    }
    if (pos_ < input_.size() && input_[pos_] == '.') {
        ++pos_;
        if (!ReadDigits()) {
            return false;
        }
    }
    if (pos_ < input_.size() && (input_[pos_] == 'e' || input_[pos_] == 'E')) {
        ++pos_;
        if (pos_ < input_.size() && (input_[pos_] == '+' || input_[pos_] == '-')) {
            ++pos_;
        }
        if (!ReadDigits()) {
            return false;
        }
    }
    return true;
}

bool JsonReader::ReadHexQuad(unsigned& out)
{
    if (input_.size() - pos_ < HEX_QUAD_LENGTH) {
        return false;
    }
    out = 0;
    for (unsigned count = 0; count < HEX_QUAD_LENGTH; ++count) {
        const int digit = HexDigit(input_[pos_++]);
        if (digit < 0) {
            return false;
        }
        out = out * HEX_RADIX + static_cast<unsigned>(digit);
    }
    return true;
}

bool JsonReader::ReadUnicodeEscape(std::string* out)
{
    unsigned point = 0;
    if (!ReadHexQuad(point)) {
        return false;
    }
    if (point >= HIGH_SURROGATE_MIN && point < LOW_SURROGATE_MIN) {
        if (input_.substr(pos_, UNICODE_ESCAPE_PREFIX.size()) != UNICODE_ESCAPE_PREFIX) {
            return false;
        }
        pos_ += UNICODE_ESCAPE_PREFIX.size();
        unsigned low = 0;
        if (!ReadHexQuad(low) || low < LOW_SURROGATE_MIN || low > SURROGATE_MAX) {
            return false;
        }
        point = ASTRAL_BASE + ((point - HIGH_SURROGATE_MIN) << SURROGATE_SHIFT) + low - LOW_SURROGATE_MIN;
    } else if (point >= LOW_SURROGATE_MIN && point <= SURROGATE_MAX) {
        return false;
    }
    AppendCodePoint(out, point);
    return true;
}

bool JsonReader::ReadEscape(std::string* out)
{
    if (pos_ == input_.size()) {
        return false;
    }
    char decoded = input_[pos_++];
    switch (decoded) {
        case '"':
        case '\\':
        case '/':
            break;
        case 'b':
            decoded = '\b';
            break;
        case 'f':
            decoded = '\f';
            break;
        case 'n':
            decoded = '\n';
            break;
        case 'r':
            decoded = '\r';
            break;
        case 't':
            decoded = '\t';
            break;
        case 'u':
            return ReadUnicodeEscape(out);
        default:
            return false;
    }
    if (out != nullptr) {
        out->push_back(decoded);
    }
    return true;
}

bool JsonReader::ReadUtf8(unsigned char lead, std::string* out)
{
    const size_t start = pos_ - 1;
    unsigned count = 0;
    unsigned minimum = 0;
    unsigned point = 0;
    if (lead >= UTF8_TWO_BYTE_MIN_LEAD && lead < UTF8_THREE_BYTE_LEAD) {
        count = UTF8_TWO_BYTE_CONTINUATIONS;
        minimum = UTF8_CONTINUATION_LEAD;
        point = lead & UTF8_TWO_BYTE_PAYLOAD_MASK;
    } else if (lead >= UTF8_THREE_BYTE_LEAD && lead < UTF8_FOUR_BYTE_LEAD) {
        count = UTF8_THREE_BYTE_CONTINUATIONS;
        minimum = UTF8_THREE_BYTE_MIN_POINT;
        point = lead & UTF8_THREE_BYTE_PAYLOAD_MASK;
    } else if (lead >= UTF8_FOUR_BYTE_LEAD && lead <= UTF8_FOUR_BYTE_MAX_LEAD) {
        count = UTF8_FOUR_BYTE_CONTINUATIONS;
        minimum = ASTRAL_BASE;
        point = lead & UTF8_FOUR_BYTE_PAYLOAD_MASK;
    } else {
        return false;
    }
    for (unsigned index = 0; index < count; ++index) {
        if (pos_ == input_.size()) {
            return false;
        }
        const auto next = static_cast<unsigned char>(input_[pos_++]);
        if ((next & UTF8_TWO_BYTE_LEAD) != UTF8_CONTINUATION_LEAD) {
            return false;
        }
        point = (point << UTF8_PAYLOAD_BITS) | (next & UTF8_CONTINUATION_MASK);
    }
    if (point < minimum || point > MAX_CODE_POINT || (point >= HIGH_SURROGATE_MIN && point <= SURROGATE_MAX)) {
        return false;
    }
    if (out != nullptr) {
        out->append(input_.data() + start, pos_ - start);
    }
    return true;
}

bool JsonReader::ReadString(std::string* out)
{
    if (pos_ == input_.size() || input_[pos_] != '"') {
        return false;
    }
    ++pos_;
    while (pos_ < input_.size()) {
        const auto value = static_cast<unsigned char>(input_[pos_++]);
        if (value == '"') {
            return true;
        }
        if (value < CONTROL_CHAR_LIMIT) {
            return false;
        }
        if (value == '\\') {
            if (!ReadEscape(out)) {
                return false;
            }
        } else if (value >= UTF8_CONTINUATION_LEAD) {
            if (!ReadUtf8(value, out)) {
                return false;
            }
        } else if (out != nullptr) {
            out->push_back(static_cast<char>(value));
        }
    }
    return false;
}

} // namespace

bool JsonValue::ReadInt64(int64_t& out) const noexcept
{
    if (type != JsonType::NUMBER) {
        return false;
    }
    int64_t value = 0;
    const auto parsed = std::from_chars(raw.data(), raw.data() + raw.size(), value);
    if (parsed.ec != std::errc() || parsed.ptr != raw.data() + raw.size()) {
        return false;
    }
    out = value;
    return true;
}

const JsonValue* JsonDocument::Find(const std::string& name) const noexcept
{
    const auto it = fields.find(name);
    return it == fields.end() ? nullptr : &it->second;
}

bool ReadJsonDocument(const std::string& input, JsonDocument& out)
{
    JsonDocument parsed;
    JsonReader reader(input, parsed);
    if (!reader.Read()) {
        return false;
    }
    out = std::move(parsed);
    return true;
}

extern "C" bool RuntimeDfxReadJsonInt64Field(const char* json, size_t size, const char* key, int64_t* out) noexcept
{
    if (json == nullptr || key == nullptr || out == nullptr) {
        return false;
    }
    try {
        JsonDocument document;
        if (!ReadJsonDocument(std::string(json, size), document) || document.type != JsonType::OBJECT ||
            document.duplicateMembers) {
            return false;
        }
        const auto* value = document.Find(key);
        return value != nullptr && value->ReadInt64(*out);
    } catch (...) {
        return false;
    }
}

} // namespace dfx

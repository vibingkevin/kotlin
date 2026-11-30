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

#include "CdpDomain.h"

namespace kmp {
namespace debug_agent {
/** Escape a string into the content of a JSON string literal (without the quotes). */
std::string DfxEscapeJsonValue(const std::string& value)
{
    std::string out;
    out.reserve(value.size() + JSON_ESCAPE_RESERVE_BYTES);
    for (const char ch : value) {
        const unsigned char byte = static_cast<unsigned char>(ch);
        switch (ch) {
            case '"':
                out += "\\\"";
                break;
            case '\\':
                out += "\\\\";
                break;
            case '\b':
                out += "\\b";
                break;
            case '\f':
                out += "\\f";
                break;
            case '\n':
                out += "\\n";
                break;
            case '\r':
                out += "\\r";
                break;
            case '\t':
                out += "\\t";
                break;
            default:
                if (byte < CONTROL_CHAR_LIMIT) {
                    static const char* HEX = "0123456789abcdef";
                    out += "\\u00";
                    out += HEX[(byte >> HEX_NIBBLE_SHIFT) & HEX_NIBBLE_MASK];
                    out += HEX[byte & HEX_NIBBLE_MASK];
                } else {
                    out += ch;
                }
        }
    }
    return out;
}

} // namespace debug_agent
} // namespace kmp

/*
 * Copyright (C) 2026 Huawei Device Co., Ltd.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the LICENSE file.
 */

#ifndef DFX_API_CPP_DFX_JSON_H
#define DFX_API_CPP_DFX_JSON_H

#include <cstddef>
#include <cstdint>
#include <string>

namespace dfx {
constexpr size_t JSON_ESCAPE_RESERVE_SLACK = 8;
constexpr unsigned char MIN_PRINTABLE_ASCII = 0x20;
constexpr unsigned int HEX_NIBBLE_SHIFT = 4;
constexpr unsigned int HEX_NIBBLE_MASK = 0x0F;

// Shared JSON escaping/frame helpers for hand-built CDP domain JSON (same approach as LogDomain).
inline std::string jsonEscape(const std::string& s) {
    constexpr char kLowerHexDigits[] = "0123456789abcdef";
    std::string out;
    out.reserve(s.size() + JSON_ESCAPE_RESERVE_SLACK);
    for (char c : s) {
        switch (c) {
            case '"':
                out += "\\\"";
                break;
            case '\\':
                out += "\\\\";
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
            default: {
                const auto byte = static_cast<unsigned char>(c);
                if (byte < MIN_PRINTABLE_ASCII) {
                    out += "\\u00";
                    out.push_back(kLowerHexDigits[(byte >> HEX_NIBBLE_SHIFT) & HEX_NIBBLE_MASK]);
                    out.push_back(kLowerHexDigits[byte & HEX_NIBBLE_MASK]);
                } else {
                    out += c;
                }
                break;
            }
        }
    }
    return out;
}

/**
 * Parse formatFrameLocation output: "(file:<unknown>)" | "(file:line)" | "(file:line:column)".
 * On failure the whole string (parens stripped) goes to file and line stays -1.
 */
inline void splitLocation(const std::string& location, std::string& file, long& line) {
    file.clear();
    line = -1;
    if (location.empty()) {
        return;
    }
    std::string body = location;
    constexpr size_t locationWrapperLength = 2;
    if (body.size() >= locationWrapperLength && body.front() == '(' && body.back() == ')') {
        body = body.substr(1, body.size() - locationWrapperLength);
    }
    auto lastColon = body.rfind(':');
    if (lastColon == std::string::npos) {
        file = body;
        return;
    }
    auto parseNum = [](const std::string& s, long& out) -> bool {
        if (s.empty() || s == "<unknown>") {
            return false;
        }
        try {
            size_t idx = 0;
            out = std::stol(s, &idx);
            return idx == s.size();
        } catch (...) {
            // Non-numeric location suffix; treat as file-only (splitLocation failure path).
            return false;
        }
    };
    long lastNum = -1;
    if (!parseNum(body.substr(lastColon + 1), lastNum)) {
        file = body;
        return;
    }
    auto prevColon = lastColon == 0 ? std::string::npos : body.rfind(':', lastColon - 1);
    long prevNum = -1;
    if (prevColon != std::string::npos &&
        parseNum(body.substr(prevColon + 1, lastColon - prevColon - 1), prevNum)) {
        file = body.substr(0, prevColon);
        line = prevNum; // file:line:column — keep the line, drop column
        return;
    }
    file = body.substr(0, lastColon);
    line = lastNum;
}

/** Six-field stack frame object (one-to-one with the flattened Profiling.StackFrame). line<0 means unknown. */
inline std::string frameJson(
        const std::string& functionName,
        const std::string& sourceFile,
        long lineNumber,
        const std::string& imageName,
        uintptr_t imageOffset,
        bool inlined = false) {
    std::string out = "{\"functionName\":\"";
    out += jsonEscape(functionName);
    out += "\",\"sourceFile\":\"";
    out += jsonEscape(sourceFile);
    out += "\",\"lineNumber\":";
    out += std::to_string(lineNumber);
    out += ",\"column\":-1,\"imageName\":\"";
    out += jsonEscape(imageName);
    out += "\",\"imageOffset\":";
    out += std::to_string(imageOffset);
    if (inlined) {
        out += ",\"inlined\":true";
    }
    out += "}";
    return out;
}

} // namespace dfx

#endif // DFX_API_CPP_DFX_JSON_H

/*
 * Copyright (C) 2026 Huawei Device Co., Ltd.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the LICENSE file.
 */

#include "CdpSession.h"

#include <atomic>
#include <array>
#include <cstdlib>
#include <fstream>
#include <iterator>
#include <string>
#include <thread>
#include <vector>

#include <fcntl.h>
#include <netinet/in.h>
#include <sys/socket.h>
#include <unistd.h>

#include "gtest/gtest.h"

#include "AgentBootstrap.h"
#include "DfxJson.h"
#include "HttpDiscovery.h"
#include "LockRegistry.hpp"
#include "WebSocket.h"
#include "log/LogRingBuffer.h"

using namespace kotlin;

namespace {
constexpr int THREAD_ENABLE_REQUEST_ID = 3;
constexpr int THREAD_DISABLE_REQUEST_ID = 4;
constexpr int THREAD_LIST_REQUEST_ID = 5;
constexpr int THREAD_STACK_MISSING_ID_REQUEST_ID = 2;
constexpr int LOCK_DISABLE_REQUEST_ID = 9;
constexpr int UNKNOWN_TID_REQUEST_ID = 16;
constexpr int MALFORMED_JSON_TRAILING_COMMA_REQUEST_ID = 17;
constexpr int MALFORMED_JSON_TRUNCATED_REQUEST_ID = 18;
constexpr int PLAIN_METHOD_REQUEST_ID = 19;
constexpr int ESCAPED_METHOD_REQUEST_ID = 20;
#if ENABLE_LOCK_REGISTRY
constexpr int EXPECTED_CONCURRENT_THREADS = 2;
#endif
constexpr mode_t PRIVATE_FILE_MODE = 0600;
constexpr uint8_t WEBSOCKET_CLIENT_TEXT_FRAME = 0x81;
constexpr uint8_t WEBSOCKET_CLIENT_TEXT_FRAGMENT = 0x01;
constexpr uint8_t WEBSOCKET_CLIENT_FINAL_CONTINUATION_FRAME = 0x80;
constexpr uint8_t WEBSOCKET_UNMASKED_PAYLOAD_LENGTH = 0x02;
constexpr uint8_t WEBSOCKET_RESERVED_RSV1_TEXT_FRAME = 0xC1;
constexpr uint8_t WEBSOCKET_FRAGMENTED_PING_OPCODE = 0x09;
constexpr uint8_t WEBSOCKET_MASK_BIT = 0x80;
constexpr uint8_t WEBSOCKET_CLOSE_FRAME = 0x88;
constexpr size_t WEBSOCKET_MASK_KEY_SIZE = 4;
constexpr std::array<uint8_t, WEBSOCKET_MASK_KEY_SIZE> WEBSOCKET_MASK_KEY = {0x12, 0x34, 0x56, 0x78};
constexpr uint16_t WEBSOCKET_RESERVED_CLOSE_CODE = 1005;
constexpr uint16_t WEBSOCKET_UNREGISTERED_CLOSE_CODE = 2000;
constexpr char VALID_WEBSOCKET_KEY[] = "dGhlIHNhbXBsZSBub25jZQ==";
// CdpSession accepts this many object members, then rejects the next one.
constexpr size_t MAX_JSON_OBJECT_FIELDS = 4096;
constexpr size_t TOO_MANY_JSON_OBJECT_FIELDS = MAX_JSON_OBJECT_FIELDS + 1;

void WriteMaskedFrame(int fd, const std::string& payload, uint8_t opcode = WEBSOCKET_CLIENT_TEXT_FRAME)
{
    const uint8_t header[] = {opcode,
                              static_cast<uint8_t>(WEBSOCKET_MASK_BIT | payload.size()),
                              WEBSOCKET_MASK_KEY[0], WEBSOCKET_MASK_KEY[1],
                              WEBSOCKET_MASK_KEY[2], WEBSOCKET_MASK_KEY[3]};
    ASSERT_EQ(::write(fd, header, sizeof(header)), static_cast<ssize_t>(sizeof(header)));
    std::string masked = payload;
    for (size_t index = 0; index < masked.size(); ++index) {
        masked[index] ^= static_cast<char>(WEBSOCKET_MASK_KEY[index % WEBSOCKET_MASK_KEY_SIZE]);
    }
    ASSERT_EQ(::write(fd, masked.data(), masked.size()), static_cast<ssize_t>(masked.size()));
}

std::string call(kmp::debug_agent::CdpSession& session, int id, const std::string& method, const std::string& params) {
    return session.HandleMessage(
            "{\"id\":" + std::to_string(id) + ",\"method\":\"" + method + "\",\"params\":" + params + "}");
}

class CdpDomainFixture : public ::testing::Test {
protected:
    void TearDown() override {
        lock_registry::setReportCallback(nullptr, nullptr);
        lock_registry::setRuntimeEnabled(false);
    }

    kmp::debug_agent::CdpSession session_;
};

} // namespace

TEST(WebSocketTest, RejectsUnmaskedClientFrames)
{
    int sockets[2];
    ASSERT_EQ(::socketpair(AF_UNIX, SOCK_STREAM, 0, sockets), 0);
    const uint8_t frame[] = {WEBSOCKET_CLIENT_TEXT_FRAME, WEBSOCKET_UNMASKED_PAYLOAD_LENGTH, 'o', 'k'};
    ASSERT_EQ(::write(sockets[0], frame, sizeof(frame)), static_cast<ssize_t>(sizeof(frame)));
    const auto outcome = kmp::debug_agent::WebSocket::ReadTextFrame(sockets[1]);
    EXPECT_EQ(outcome.result, kmp::debug_agent::WebSocket::ReadResult::K_ERROR);
    ::close(sockets[0]);
    ::close(sockets[1]);
}

TEST(WebSocketTest, RejectsFragmentedControlFrames)
{
    int sockets[2];
    ASSERT_EQ(::socketpair(AF_UNIX, SOCK_STREAM, 0, sockets), 0);
    const uint8_t frame[] = {WEBSOCKET_FRAGMENTED_PING_OPCODE, WEBSOCKET_MASK_BIT,
                             WEBSOCKET_MASK_KEY[0], WEBSOCKET_MASK_KEY[1],
                             WEBSOCKET_MASK_KEY[2], WEBSOCKET_MASK_KEY[3]};
    ASSERT_EQ(::write(sockets[0], frame, sizeof(frame)), static_cast<ssize_t>(sizeof(frame)));
    const auto outcome = kmp::debug_agent::WebSocket::ReadTextFrame(sockets[1]);
    EXPECT_EQ(outcome.result, kmp::debug_agent::WebSocket::ReadResult::K_ERROR);
    ::close(sockets[0]);
    ::close(sockets[1]);
}

TEST(WebSocketTest, RejectsReservedBits)
{
    int sockets[2];
    ASSERT_EQ(::socketpair(AF_UNIX, SOCK_STREAM, 0, sockets), 0);
    const uint8_t frame[] = {WEBSOCKET_RESERVED_RSV1_TEXT_FRAME, WEBSOCKET_MASK_BIT,
                             WEBSOCKET_MASK_KEY[0], WEBSOCKET_MASK_KEY[1],
                             WEBSOCKET_MASK_KEY[2], WEBSOCKET_MASK_KEY[3]};
    ASSERT_EQ(::write(sockets[0], frame, sizeof(frame)), static_cast<ssize_t>(sizeof(frame)));
    const auto outcome = kmp::debug_agent::WebSocket::ReadTextFrame(sockets[1]);
    EXPECT_EQ(outcome.result, kmp::debug_agent::WebSocket::ReadResult::K_ERROR);
    ::close(sockets[0]);
    ::close(sockets[1]);
}

TEST(WebSocketTest, AcceptsMaskedClientTextFrames)
{
    int sockets[2];
    ASSERT_EQ(::socketpair(AF_UNIX, SOCK_STREAM, 0, sockets), 0);
    WriteMaskedFrame(sockets[0], "ok");
    const auto outcome = kmp::debug_agent::WebSocket::ReadTextFrame(sockets[1]);
    EXPECT_EQ(outcome.result, kmp::debug_agent::WebSocket::ReadResult::K_FRAME);
    EXPECT_EQ(outcome.payload, "ok");
    ::close(sockets[0]);
    ::close(sockets[1]);
}

TEST(WebSocketTest, RejectsReservedCloseCodes)
{
    int sockets[2];
    ASSERT_EQ(::socketpair(AF_UNIX, SOCK_STREAM, 0, sockets), 0);
    const std::string payload = {static_cast<char>(WEBSOCKET_RESERVED_CLOSE_CODE >> 8),
                                 static_cast<char>(WEBSOCKET_RESERVED_CLOSE_CODE & 0xFF)};
    WriteMaskedFrame(sockets[0], payload, WEBSOCKET_CLOSE_FRAME);
    const auto outcome = kmp::debug_agent::WebSocket::ReadTextFrame(sockets[1]);
    EXPECT_EQ(outcome.result, kmp::debug_agent::WebSocket::ReadResult::K_ERROR);
    ::close(sockets[0]);
    ::close(sockets[1]);
}

TEST(WebSocketTest, RejectsUnregisteredCloseCodes)
{
    int sockets[2];
    ASSERT_EQ(::socketpair(AF_UNIX, SOCK_STREAM, 0, sockets), 0);
    const std::string payload = {static_cast<char>(WEBSOCKET_UNREGISTERED_CLOSE_CODE >> 8),
                                 static_cast<char>(WEBSOCKET_UNREGISTERED_CLOSE_CODE & 0xFF)};
    WriteMaskedFrame(sockets[0], payload, WEBSOCKET_CLOSE_FRAME);
    const auto outcome = kmp::debug_agent::WebSocket::ReadTextFrame(sockets[1]);
    EXPECT_EQ(outcome.result, kmp::debug_agent::WebSocket::ReadResult::K_ERROR);
    ::close(sockets[0]);
    ::close(sockets[1]);
}

TEST(WebSocketTest, RejectsInvalidUtf8TextMessages)
{
    int sockets[2];
    ASSERT_EQ(::socketpair(AF_UNIX, SOCK_STREAM, 0, sockets), 0);
    WriteMaskedFrame(sockets[0], std::string("\xC0\xAF", 2));
    const auto outcome = kmp::debug_agent::WebSocket::ReadTextFrame(sockets[1]);
    EXPECT_EQ(outcome.result, kmp::debug_agent::WebSocket::ReadResult::K_ERROR);
    ::close(sockets[0]);
    ::close(sockets[1]);
}

TEST(WebSocketTest, AcceptsUtf8CodePointSplitAcrossFragments)
{
    int sockets[2];
    ASSERT_EQ(::socketpair(AF_UNIX, SOCK_STREAM, 0, sockets), 0);
    WriteMaskedFrame(sockets[0], std::string("\xE2", 1), WEBSOCKET_CLIENT_TEXT_FRAGMENT);
    WriteMaskedFrame(sockets[0], std::string("\x82\xAC", 2), WEBSOCKET_CLIENT_FINAL_CONTINUATION_FRAME);
    const auto outcome = kmp::debug_agent::WebSocket::ReadTextFrame(sockets[1]);
    EXPECT_EQ(outcome.result, kmp::debug_agent::WebSocket::ReadResult::K_FRAME);
    EXPECT_EQ(outcome.payload, std::string("\xE2\x82\xAC", 3));
    ::close(sockets[0]);
    ::close(sockets[1]);
}

TEST(WebSocketTest, RejectsInvalidUtf8CloseReason)
{
    int sockets[2];
    ASSERT_EQ(::socketpair(AF_UNIX, SOCK_STREAM, 0, sockets), 0);
    const std::string payload = {static_cast<char>(0x03), static_cast<char>(0xE8),
                                 static_cast<char>(0xC0), static_cast<char>(0xAF)};
    WriteMaskedFrame(sockets[0], payload, WEBSOCKET_CLOSE_FRAME);
    const auto outcome = kmp::debug_agent::WebSocket::ReadTextFrame(sockets[1]);
    EXPECT_EQ(outcome.result, kmp::debug_agent::WebSocket::ReadResult::K_ERROR);
    ::close(sockets[0]);
    ::close(sockets[1]);
}

TEST(HttpDiscoveryTest, AcceptsValidAuthenticatedWebSocketUpgrade)
{
    kmp::debug_agent::HttpRequest request;
    request.method = "GET";
    request.path = kmp::debug_agent::HttpDiscovery::BuildPagePath() + "?session=1";
    request.headers =
            "Upgrade: websocket\r\n"
            "Connection: keep-alive, Upgrade\r\n"
            "Sec-WebSocket-Key: " + std::string(VALID_WEBSOCKET_KEY) + "\r\n"
            "Sec-WebSocket-Version: 13\r\n"
            "Sec-WebSocket-Protocol: kmp-cdp, kmp-token.test-token\r\n";

    EXPECT_TRUE(kmp::debug_agent::HttpDiscovery::IsWebSocketUpgrade(
            request, kmp::debug_agent::HttpDiscovery::BuildPagePath()));
    EXPECT_TRUE(kmp::debug_agent::HttpDiscovery::IsAuthenticatedUpgrade(request, "test-token"));
    EXPECT_FALSE(kmp::debug_agent::HttpDiscovery::IsAuthenticatedUpgrade(request, "wrong-token"));
}

TEST(HttpDiscoveryTest, PreservesBytesReceivedAfterRequestHeaders)
{
    int sockets[2];
    ASSERT_EQ(::socketpair(AF_UNIX, SOCK_STREAM, 0, sockets), 0);
    const std::string firstFrame = "\x81\x82\x12\x34\x56\x78\x7D\x5F";
    const std::string request =
            "GET /devtools/page/1 HTTP/1.1\r\n"
            "Host: localhost\r\n\r\n" + firstFrame;
    ASSERT_EQ(::write(sockets[0], request.data(), request.size()), static_cast<ssize_t>(request.size()));

    kmp::debug_agent::HttpRequest parsed;
    ASSERT_TRUE(kmp::debug_agent::HttpDiscovery::ReadRequest(sockets[1], parsed));
    EXPECT_EQ(parsed.path, "/devtools/page/1");

    const auto frame = kmp::debug_agent::WebSocket::ReadTextFrame(sockets[1]);
    EXPECT_EQ(frame.result, kmp::debug_agent::WebSocket::ReadResult::K_FRAME);
    EXPECT_EQ(frame.payload, "ok");
    ::close(sockets[0]);
    ::close(sockets[1]);
}

TEST_F(CdpDomainFixture, RejectsJsonObjectsWithTooManyFields)
{
    std::string message = "{\"id\":1,\"method\":\"KMPThread.enable\",\"params\":{";
    for (size_t index = 0; index < TOO_MANY_JSON_OBJECT_FIELDS; ++index) {
        if (index != 0) {
            message += ',';
        }
        message += "\"field" + std::to_string(index) + "\":0";
    }
    message += "}}";

    const std::string response = session_.HandleMessage(message);
    EXPECT_NE(response.find("\"code\":-32700"), std::string::npos);
}

TEST_F(CdpDomainFixture, ThreadDomainIsRegistered) {
    const std::string response = call(session_, 1, "KMPThread.enable", "{}");
    EXPECT_NE(response.find("\"result\":{}"), std::string::npos);
}

TEST_F(CdpDomainFixture, LockDomainIsRegistered) {
    const std::string response = call(session_, 2, "KMPLock.getStatus", "{}");
    EXPECT_NE(response.find("\"supported\":"), std::string::npos);
}

TEST_F(CdpDomainFixture, UnknownMethodIsNotFound) {
    const std::string response = call(session_, 3, "KMPThread.missing", "{}");
    EXPECT_NE(response.find("\"code\":-32601"), std::string::npos);
}

TEST_F(CdpDomainFixture, GetStackRequiresTid) {
    const std::string response = call(session_, THREAD_STACK_MISSING_ID_REQUEST_ID, "KMPThread.getStack", "{}");
    EXPECT_NE(response.find("\"code\":-32602"), std::string::npos);
    EXPECT_NE(response.find("\"dfxCode\":20004"), std::string::npos);
    EXPECT_NE(response.find("params.tid is required"), std::string::npos);
}

TEST_F(CdpDomainFixture, GetStackUnknownTidReturnsTargetGone) {
    const std::string response = call(session_, UNKNOWN_TID_REQUEST_ID, "KMPThread.getStack", "{\"tid\":1}");
    EXPECT_NE(response.find("\"code\":-32000"), std::string::npos);
    EXPECT_NE(response.find("\"dfxCode\":30006"), std::string::npos);
    EXPECT_NE(response.find("\"reason\":\"unknown\""), std::string::npos);
}

TEST_F(CdpDomainFixture, GetStackRejectsNestedTidAndNonIntegerTid) {
    const std::string nested = call(session_, 13, "KMPThread.getStack", "{\"nested\":{\"tid\":123}}");
    EXPECT_NE(nested.find("\"code\":-32602"), std::string::npos);
    EXPECT_NE(nested.find("\"dfxCode\":20004"), std::string::npos);
    const std::string fraction = call(session_, 14, "KMPThread.getStack", "{\"tid\":1.5}");
    EXPECT_NE(fraction.find("\"code\":-32602"), std::string::npos);
    EXPECT_NE(fraction.find("\"dfxCode\":20004"), std::string::npos);
    const std::string overflow = call(
            session_, 15, "KMPThread.getStack", "{\"tid\":9223372036854775808}");
    EXPECT_NE(overflow.find("\"code\":-32602"), std::string::npos);
    EXPECT_NE(overflow.find("\"dfxCode\":20004"), std::string::npos);
}

TEST_F(CdpDomainFixture, ThreadEnableDisableAreEmptyResults) {
    const std::string enableResponse = call(session_, THREAD_ENABLE_REQUEST_ID, "KMPThread.enable", "{}");
    const std::string disableResponse = call(session_, THREAD_DISABLE_REQUEST_ID, "KMPThread.disable", "{}");
    EXPECT_NE(enableResponse.find("\"result\":{}"), std::string::npos);
    EXPECT_NE(disableResponse.find("\"result\":{}"), std::string::npos);
}

TEST_F(CdpDomainFixture, GetThreadsReturnsArray) {
    const std::string response = call(session_, THREAD_LIST_REQUEST_ID, "KMPThread.getThreads", "{}");
    EXPECT_NE(response.find("\"threads\":["), std::string::npos);
}

TEST_F(CdpDomainFixture, EscapedMethodNameIsDecoded) {
    const std::string response = session_.HandleMessage("{\"id\":11,\"method\":\"KMPThread\\u002eenable\"}");
    EXPECT_NE(response.find("\"result\":{}"), std::string::npos);
}

TEST_F(CdpDomainFixture, EscapedHexLetterInMethodNameIsDecoded) {
    const std::string response = session_.HandleMessage(
            "{\"id\":" + std::to_string(PLAIN_METHOD_REQUEST_ID) + ",\"method\":\"KMPThread.enable\"}");
    const std::string escapedResponse = session_.HandleMessage(
            "{\"id\":" + std::to_string(ESCAPED_METHOD_REQUEST_ID) +
            ",\"method\":\"KMPThread.\\u0065nable\"}");
    EXPECT_NE(response.find("\"result\":{}"), std::string::npos);
    EXPECT_NE(escapedResponse.find("\"result\":{}"), std::string::npos);
}

TEST_F(CdpDomainFixture, DuplicateKeysInsideParamsAreRejected) {
    const std::string response = session_.HandleMessage(
            "{\"id\":12,\"method\":\"KMPThread.getStack\","
            "\"params\":{\"nested\":{\"tid\":1,\"tid\":2}}}");
    EXPECT_NE(response.find("\"code\":-32700"), std::string::npos);
}

TEST_F(CdpDomainFixture, RejectsTrailingCommaAndTruncatedJson) {
    const std::string trailingComma = session_.HandleMessage(
            "{\"id\":" + std::to_string(MALFORMED_JSON_TRAILING_COMMA_REQUEST_ID) +
            ",\"method\":\"KMPThread.enable\",}");
    EXPECT_NE(trailingComma.find("\"code\":-32700"), std::string::npos);

    const std::string truncatedValue =
            session_.HandleMessage("{\"id\":" +
                                  std::to_string(MALFORMED_JSON_TRUNCATED_REQUEST_ID) +
                                  ",\"method\":\"KMPThread.enable\","
                                  "\"params\":{\"value\":");
    EXPECT_NE(truncatedValue.find("\"code\":-32700"), std::string::npos);
}

TEST(DfxJsonTest, SplitLocationKeepsUnparseableSuffix) {
    std::string file;
    long line = 0;

    dfx::splitLocation("(file:<unknown>)", file, line);
    EXPECT_EQ(file, "file:<unknown>");
    EXPECT_EQ(line, -1);

    dfx::splitLocation("(file:line)", file, line);
    EXPECT_EQ(file, "file:line");
    EXPECT_EQ(line, -1);
}

TEST(DfxJsonTest, JsonEscapeEncodesControlCharacters) {
    const std::string raw = "\x01\t\n\r\"\\ok";
    EXPECT_EQ(dfx::jsonEscape(raw), "\\u0001\\t\\n\\r\\\"\\\\ok");
}

TEST(AgentBootstrapTest, CredentialWriteDoesNotFollowExistingTemporarySymlink) {
    char directory[] = "/tmp/kmp-debug-agent-XXXXXX";
    ASSERT_NE(::mkdtemp(directory), nullptr);
    const std::string targetPath = std::string(directory) + "/target";
    const std::string temporaryPath = std::string(directory) + "/cdp.txt.tmp";
    const std::string credentialPath = std::string(directory) + "/cdp.txt";

    const int targetFd = ::open(targetPath.c_str(), O_WRONLY | O_CREAT | O_EXCL, PRIVATE_FILE_MODE);
    ASSERT_GE(targetFd, 0);
    const std::string originalContents = "preserve";
    ASSERT_EQ(::write(targetFd, originalContents.data(), originalContents.size()),
              static_cast<ssize_t>(originalContents.size()));
    ::close(targetFd);
    ASSERT_EQ(::symlink(targetPath.c_str(), temporaryPath.c_str()), 0);
    const int probeFd = ::socket(AF_INET, SOCK_STREAM, 0);
    ASSERT_GE(probeFd, 0);
    sockaddr_in address{};
    address.sin_family = AF_INET;
    address.sin_addr.s_addr = htonl(INADDR_LOOPBACK);
    address.sin_port = 0;
    ASSERT_EQ(::bind(probeFd, reinterpret_cast<sockaddr*>(&address), sizeof(address)), 0);
    socklen_t addressLength = sizeof(address);
    ASSERT_EQ(::getsockname(probeFd, reinterpret_cast<sockaddr*>(&address), &addressLength), 0);
    const int port = ntohs(address.sin_port);
    ::close(probeFd);

    auto& agent = kmp::debug_agent::AgentBootstrap::Instance();
    agent.Stop();
    agent.SetCredentialDir(directory);
    const auto status = agent.Start(port);
    EXPECT_EQ(status, KMP_DEBUG_AGENT_OK);
    EXPECT_EQ(::access(credentialPath.c_str(), F_OK), 0);
    agent.Stop();
    agent.SetCredentialDir("");

    std::ifstream target(targetPath);
    const std::string contents((std::istreambuf_iterator<char>(target)), std::istreambuf_iterator<char>());
    EXPECT_EQ(contents, originalContents);

    ::unlink(credentialPath.c_str());
    ::unlink(temporaryPath.c_str());
    ::unlink(targetPath.c_str());
    ::rmdir(directory);
}

TEST_F(CdpDomainFixture, DroppedNonErrorDoesNotChangeOldestErrorEviction) {
    auto& buffer = dfx::LogRingBuffer::Instance();
    buffer.ClearPending();
    for (size_t index = 0; index < dfx::LogRingBuffer::Capacity(); ++index) {
        const std::string message = "error-" + std::to_string(index);
        buffer.Append({1, "test", message.c_str(), 0, 0, 0});
    }

    // The full Error-only queue protects its entries and rejects this non-Error record.
    buffer.Append({3, "test", "dropped-info", 0, 0, 0});
    buffer.Append({1, "test", "new-error", 0, 0, 0});

    const auto records = buffer.TakePending(dfx::LogRingBuffer::Capacity());
    ASSERT_EQ(records.size(), dfx::LogRingBuffer::Capacity());
    EXPECT_STREQ(records.front().message, "error-1");
    EXPECT_STREQ(records.back().message, "new-error");
}

TEST_F(CdpDomainFixture, DumpAllStacksReturnsResult) {
    const std::string response = call(session_, 6, "KMPThread.dumpAllStacks", "{}");
    EXPECT_NE(response.find("\"elapsedMs\":"), std::string::npos);
    EXPECT_NE(response.find("\"threads\":["), std::string::npos);
    EXPECT_EQ(response.find("\"error\""), std::string::npos);
}

TEST_F(CdpDomainFixture, LockEnableStaysOffUntilRuntimeSwitch) {
    const std::string response = call(session_, 7, "KMPLock.enable", "{}");
    EXPECT_NE(response.find("\"dfxCode\":20003"), std::string::npos);
    EXPECT_NE(response.find("lock-registry-off"), std::string::npos);
    const std::string status = call(session_, 8, "KMPLock.getStatus", "{}");
    EXPECT_NE(status.find("\"supported\":"), std::string::npos);
    EXPECT_NE(status.find("\"enabled\":false"), std::string::npos);
    const std::string disableResponse = call(session_, LOCK_DISABLE_REQUEST_ID, "KMPLock.disable", "{}");
    EXPECT_NE(disableResponse.find("\"result\":{}"), std::string::npos);
}

#if ENABLE_LOCK_REGISTRY

TEST_F(CdpDomainFixture, LockEnableThenCycleEvent) {
    lock_registry::setRuntimeEnabled(true);
    const std::string enabled = call(session_, 10, "KMPLock.enable", "{}");
    ASSERT_NE(enabled.find("\"supported\":true"), std::string::npos);

    const uint64_t lock1 = lock_registry::nextObjectLockToken();
    const uint64_t lock2 = lock_registry::nextObjectLockToken();
    std::atomic<int> ready{0};
    std::thread first([&] {
        lock_registry::notifyLockAcquired(lock1, "kotlin.native.concurrent.Lock");
        ready.fetch_add(1, std::memory_order_acq_rel);
        while (ready.load(std::memory_order_acquire) < EXPECTED_CONCURRENT_THREADS) {
            std::this_thread::yield();
        }
        lock_registry::notifyBeforeLock(lock2, "kotlin.native.concurrent.Lock");
    });
    std::thread second([&] {
        lock_registry::notifyLockAcquired(lock2, "kotlin.native.concurrent.Lock");
        ready.fetch_add(1, std::memory_order_acq_rel);
        while (ready.load(std::memory_order_acquire) < EXPECTED_CONCURRENT_THREADS) {
            std::this_thread::yield();
        }
        lock_registry::notifyBeforeLock(lock1, "kotlin.native.concurrent.Lock");
    });
    first.join();
    second.join();

    session_.PublishPendingDomainEvents();
    std::vector<std::string> events;
    for (;;) {
        auto batch = session_.DrainEvents(64);
        if (batch.empty()) {
            break;
        }
        events.insert(events.end(), batch.begin(), batch.end());
    }
    bool sawCycle = false;
    for (const auto& event : events) {
        const bool isReport = event.find("KMPLock.report") != std::string::npos;
        const bool isCycle = event.find("\"kind\":\"cycle\"") != std::string::npos;
        if (isReport && isCycle) {
            sawCycle = true;
        }
    }
    EXPECT_TRUE(sawCycle);
}

#endif

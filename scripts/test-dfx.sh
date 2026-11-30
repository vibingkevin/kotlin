#!/bin/sh
# Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
# Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.

# DFX tests: run OHOS DFX black-box tests (HiDebug / OOM dump / backtrace, etc.).
# POSIX sh compatible (run with sh or zsh).
#
# Environment (all optional):
#   DEPLOY_VERSION     Kotlin/Native version Gradle properties (unset = repo default)
#   TEST_TARGET        Native target (default: ohos_arm64)
#   JDK_18             JDK 8 home; on Darwin, discovered via /usr/libexec/java_home if unset
#   HDC_PATH           Path to the hdc binary
#   HARMONY_HDC        SDK root or toolchains dir containing hdc
#   OHOS_SDK_HOME, DEVECO_SDK_HOME, HM_SDK_HOME
#                      Additional SDK roots searched for toolchains/hdc
#   GRADLE_EXTRA_OPTS  Extra Gradle args (default: --dependency-verification=off).
#                      Set to empty to leave verification on.
#   BREAKPAD_GIT_REPO  Breakpad git URL (default: Chromium official source).
#                      Override with a mirror if googlesource is unreachable,
#                      e.g. https://gitee.com/mirrors/breakpad.git
#   BREAKPAD_GIT_REVISION

set -e

SCRIPT_DIR=$(cd "$(dirname "$0")" && pwd)
ROOT_DIR=$(cd "$SCRIPT_DIR/../" && pwd)
cd "$ROOT_DIR"

DEPLOY_VERSION=${DEPLOY_VERSION-}
TEST_TARGET=${TEST_TARGET:-ohos_arm64}
DFX_TEST_DATA_DIR="$ROOT_DIR/native/native.tests/testData/dfx"
DEFAULT_TEST_NAME="ReportBacktraceToOhosLogTest"
BREAKPAD_GIT_REPO=${BREAKPAD_GIT_REPO:-https://chromium.googlesource.com/breakpad/breakpad.git}
BREAKPAD_GIT_REVISION=${BREAKPAD_GIT_REVISION:-v2024.02.16}
# ${var-default} (not :-) so GRADLE_EXTRA_OPTS= disables the default.
GRADLE_EXTRA_OPTS=${GRADLE_EXTRA_OPTS---dependency-verification=off}

GRADLE_VERSION_OPTS=""
if [ -n "$DEPLOY_VERSION" ]; then
  GRADLE_VERSION_OPTS="-PdeployVersion=$DEPLOY_VERSION -Pversions.kotlin-native=$DEPLOY_VERSION -PkonanVersion=$DEPLOY_VERSION"
fi

_is_in_list() { case " $2 " in *" $1 "*) return 0;; *) return 1;; esac; }

_count_words() { set -- $1; echo $#; }

# Minimum API level per test class. Default 17. Extend when adding API-gated tests.
get_min_api() {
  case "$1" in
    ReportBacktraceToOhosLogTest) echo 17 ;;
    OomMemDumpHiAppEventTest|OhosMemDumpListenerTest|CmcOomEventReportTest) echo 26 ;;
    OhosDeadlockTest) echo 17 ;;
    *) echo 17 ;;
  esac
}

# Usage:
#   ./scripts/test-dfx.sh [options] [testName|all]
#   (no args)     run $DEFAULT_TEST_NAME, reuse build cache
#   -c/--compile  clean test cache, force recompile, then run
#   -r            regenerate test sources after adding .kt under testData/dfx
#   -v all | -v XxxTest   emulator mode (must be listed in EMULATOR_SUPPORTED_TESTS)
#   -api<N>       skip tests whose get_min_api > N (N >= 17)

EMULATOR_SUPPORTED_TESTS="ReportBacktraceToOhosLogTest OomMemDumpHiAppEventTest"

if [ "$1" = "--regenerate" ] || [ "$1" = "-r" ] || [ "$1" = "regenerate" ]; then
    echo ""
    echo "Regenerating test files (OhosDFXTestGenerated.java)..."
    echo "  Scans: native/native.tests/testData/dfx"
    echo ""

    if [ -z "$JDK_18" ] && [ "$(uname -s)" = "Darwin" ]; then
      JDK_18=$(/usr/libexec/java_home -v 1.8 2>/dev/null) || true
      export JDK_18
    fi
    if [ -z "$JDK_18" ]; then
      echo "Error: JDK 1.8 is required. export JDK_18=<path_to_jdk_8>"
      exit 1
    fi

    GRADLE_REGEN_OPTS=""
    BOOTSTRAP_LOCAL_OPTS="-Pbootstrap.local=false"
    [ -n "$DEPLOY_VERSION" ] && GRADLE_REGEN_OPTS="-PdeployVersion=$DEPLOY_VERSION -Pversions.kotlin-native=$DEPLOY_VERSION -PkonanVersion=$DEPLOY_VERSION"
    ./gradlew $GRADLE_REGEN_OPTS -Pkotlin.native.enabled=true $BOOTSTRAP_LOCAL_OPTS $GRADLE_EXTRA_OPTS \
        :native:native.tests:generateTests
    echo ""
    echo "Test files regenerated."
    echo "Usage: ./scripts/test-dfx.sh [ -c ] [ all | TestName ] or -r"
    exit 0
fi

SKIP_COMPILE=true
FORCE_COMPILE=false
TEST_INPUT=""
EMULATOR_MODE=false
TARGET_API=""

for arg in "$@"; do
    case $arg in
        --compile|-c)
            FORCE_COMPILE=true
            SKIP_COMPILE=false
            ;;
        --run-only|-o|--skip-compile|-s)
            SKIP_COMPILE=true
            FORCE_COMPILE=false
            ;;
        -v)
            EMULATOR_MODE=true
            ;;
        -api*)
            TARGET_API="${arg#-api}"
            case "$TARGET_API" in
              [0-9]*) [ "$TARGET_API" -lt 17 ] 2>/dev/null && { echo "Error: -api must be >= 17."; exit 1; } ;;
              *) echo "Error: -api must be followed by a number (e.g. -api23)."; exit 1 ;;
            esac
            ;;
        *)
            ;;
    esac
done

TEST_INPUT=""
for arg in "$@"; do
    case $arg in
        -api*) ;;
        *) TEST_INPUT="$arg" ;;
    esac
done

ALL_DFX_TESTS=""
if [ -d "$DFX_TEST_DATA_DIR" ]; then
  for f in "$DFX_TEST_DATA_DIR"/*.kt; do
    [ -f "$f" ] || continue
    name=$(basename "$f" .kt)
    ALL_DFX_TESTS="$ALL_DFX_TESTS $name"
  done
fi

if [ -n "$TEST_INPUT" ]; then
    if [ "$TEST_INPUT" = "all" ] || [ "$TEST_INPUT" = "--all" ] || [ "$TEST_INPUT" = "-a" ]; then
        TEST_FILTER="*OhosDFXTestGenerated*"
        FORCE_STANDALONE=""
        echo "========================================"
        echo "DFX Test Config (All Tests Mode)"
        echo "ROOT_DIR       = $ROOT_DIR"
        echo "DEPLOY_VERSION = ${DEPLOY_VERSION:-(not set)}"
        echo "TEST_TARGET    = $TEST_TARGET"
        echo "TEST_FILTER    = $TEST_FILTER"
        [ -n "$TARGET_API" ] && echo "TARGET_API     = $TARGET_API"
        echo "ARCH           = $(uname -m)"
        echo "========================================"
    else
        TEST_FILE_NAME="$TEST_INPUT"
        TEST_FILTER="*test${TEST_FILE_NAME}*"
        FORCE_STANDALONE="-Pkotlin.internal.native.test.forceStandalone=true"
        echo "========================================"
        echo "DFX Test Config (Single File Mode)"
        echo "ROOT_DIR       = $ROOT_DIR"
        echo "DEPLOY_VERSION = ${DEPLOY_VERSION:-(not set)}"
        echo "TEST_TARGET    = $TEST_TARGET"
        echo "TEST_FILE      = $TEST_FILE_NAME"
        echo "TEST_FILTER    = $TEST_FILTER"
        echo "STANDALONE     = true"
        [ -n "$TARGET_API" ] && echo "TARGET_API     = $TARGET_API"
        echo "ARCH           = $(uname -m)"
        echo "========================================"
    fi
else
    TEST_FILTER="*test${DEFAULT_TEST_NAME}*"
    FORCE_STANDALONE="-Pkotlin.internal.native.test.forceStandalone=true"
    echo "========================================"
    echo "DFX Test Config (default: $DEFAULT_TEST_NAME)"
    echo "ROOT_DIR       = $ROOT_DIR"
    echo "DEPLOY_VERSION = ${DEPLOY_VERSION:-(not set)}"
    echo "TEST_TARGET    = $TEST_TARGET"
    echo "TEST_FILTER    = $TEST_FILTER"
    echo "ARCH           = $(uname -m)"
    echo "========================================"
fi

GRADLE_TESTS_OPTS_STR=""
RUN_ALL=1
[ "$TEST_INPUT" = "all" ] || [ "$TEST_INPUT" = "--all" ] || [ "$TEST_INPUT" = "-a" ] && RUN_ALL=0

if [ "$RUN_ALL" = 0 ]; then
  EFFECTIVE_LIST="$ALL_DFX_TESTS"
  if [ "$EMULATOR_MODE" = true ]; then
    _intersect=""
    for t in $EFFECTIVE_LIST; do
      _is_in_list "$t" "$EMULATOR_SUPPORTED_TESTS" && _intersect="$_intersect $t"
    done
    EFFECTIVE_LIST="$_intersect"
  fi
  if [ -n "$TARGET_API" ]; then
    _filtered=""
    for t in $EFFECTIVE_LIST; do
      min=$(get_min_api "$t")
      [ "$min" -le "$TARGET_API" ] 2>/dev/null && _filtered="$_filtered $t"
    done
    EFFECTIVE_LIST="$_filtered"
  fi
  for t in $EFFECTIVE_LIST; do
    GRADLE_TESTS_OPTS_STR="$GRADLE_TESTS_OPTS_STR --tests '*test${t}*'"
  done
  _eff_count=$(_count_words "$EFFECTIVE_LIST")
  if [ "$_eff_count" -eq 0 ]; then
    echo "Error: no DFX tests to run (EMULATOR_MODE=$EMULATOR_MODE${TARGET_API:+, -api$TARGET_API})."
    exit 1
  fi
  if [ "$EMULATOR_MODE" = true ]; then
    echo "========================================"
    echo "Emulator mode: $_eff_count test(s)"
    echo "========================================"
  fi
else
  if [ -n "$TEST_INPUT" ] && [ "$EMULATOR_MODE" = true ]; then
    _is_in_list "$TEST_INPUT" "$EMULATOR_SUPPORTED_TESTS" || {
      echo "Error: test '$TEST_INPUT' is not in EMULATOR_SUPPORTED_TESTS."
      echo "  Supported: $EMULATOR_SUPPORTED_TESTS"
      exit 1
    }
  fi
  if [ -n "$TEST_INPUT" ] && [ -n "$TARGET_API" ]; then
    min=$(get_min_api "$TEST_INPUT")
    if [ "$min" -gt "$TARGET_API" ] 2>/dev/null; then
      echo "Error: test '$TEST_INPUT' requires API $min, but -api$TARGET_API was specified."
      exit 1
    fi
  fi
  GRADLE_TESTS_OPTS_STR="--tests '$TEST_FILTER'"
fi

if [ -z "$JDK_18" ] && [ "$(uname -s)" = "Darwin" ]; then
  JDK_18=$(/usr/libexec/java_home -v 1.8 2>/dev/null) || true
  export JDK_18
fi
if [ -z "$JDK_18" ]; then
  echo "Error: JDK 1.8 is required. export JDK_18=<path_to_jdk_8>"
  exit 1
fi

# Resolve hdc: explicit path, PATH, then SDK roots (HARMONY_HDC / OHOS_SDK_HOME / ...).
_try_hdc() {
  if [ -n "$1" ] && [ -f "$1" ] && [ -x "$1" ]; then
    HDC_PATH="$1"
    return 0
  fi
  return 1
}

if [ -z "$HDC_PATH" ] || [ ! -x "$HDC_PATH" ]; then
  HDC_PATH=""
  if command -v hdc >/dev/null 2>&1; then
    HDC_PATH=$(command -v hdc)
  fi
  if [ -z "$HDC_PATH" ]; then
    for root in "$HARMONY_HDC" "$OHOS_SDK_HOME" "$DEVECO_SDK_HOME" "$HM_SDK_HOME"; do
      [ -n "$root" ] || continue
      for candidate in "$root/hdc" "$root/toolchains/hdc"; do
        _try_hdc "$candidate" && break
      done
      [ -n "$HDC_PATH" ] && break
      # e.g. $root/20/toolchains/hdc
      for candidate in "$root"/*/toolchains/hdc; do
        _try_hdc "$candidate" && break
      done
      [ -n "$HDC_PATH" ] && break
    done
  fi
  if [ -z "$HDC_PATH" ]; then
    for base in "$HOME/Library/OpenHarmony/Sdk" "$HOME/Library/Huawei/Sdk" \
                "$HOME/OpenHarmony/Sdk" "$HOME/Huawei/Sdk"; do
      [ -d "$base" ] || continue
      for candidate in "$base/toolchains/hdc" "$base"/*/toolchains/hdc; do
        _try_hdc "$candidate" && break
      done
      [ -n "$HDC_PATH" ] && break
    done
  fi
fi

if [ -n "$HDC_PATH" ]; then
  export HDC_PATH
  echo "Using HDC_PATH: $HDC_PATH"
else
  echo "Warning: HDC_PATH not set. OhosExecutor will try to find hdc automatically."
fi

DFX_EXCLUDE_NAPI_OPTS="-Pkotlin.native.runtime.excludeNapi=true"
GRADLE_NATIVE() {
  env JDK_18="$JDK_18" HDC_PATH="$HDC_PATH" HARMONY_HDC="$HARMONY_HDC" \
      BREAKPAD_GIT_REPO="$BREAKPAD_GIT_REPO" BREAKPAD_GIT_REVISION="$BREAKPAD_GIT_REVISION" \
  ./gradlew $GRADLE_VERSION_OPTS \
      -Pkotlin.native.enabled=true \
      -Pbootstrap.local=false \
      $GRADLE_EXTRA_OPTS \
      -PbreakpadGitRepo="$BREAKPAD_GIT_REPO" \
      -PbreakpadGitRevision="$BREAKPAD_GIT_REVISION" \
      $DFX_EXCLUDE_NAPI_OPTS \
      "$@"
}

TEST_EXIT_CODE=0
echo ""
if [ "$SKIP_COMPILE" = "true" ]; then
    echo "Running DFX tests for $TEST_TARGET (use cache; -c to force recompile)..."
    echo ""
    set +e
    eval "GRADLE_NATIVE :native:native.tests:dfxTest $GRADLE_TESTS_OPTS_STR -Pkn.target=\"$TEST_TARGET\" $FORCE_STANDALONE"
    TEST_EXIT_CODE=$?
    set -e
else
    echo "Running DFX tests for $TEST_TARGET (force recompilation)..."
    echo "Cleaning test cache..."
    rm -rf native/native.tests/build/t/bb.out native/native.tests/build/classes
    set +e
    eval "GRADLE_NATIVE :native:native.tests:dfxTest $GRADLE_TESTS_OPTS_STR -Pkn.target=\"$TEST_TARGET\" --no-configuration-cache --rerun-tasks $FORCE_STANDALONE"
    TEST_EXIT_CODE=$?
    set -e
fi

TEST_EXIT_CODE=${TEST_EXIT_CODE:-1}

echo ""
echo "========================================"
echo "DFX Test Summary — exit code: $TEST_EXIT_CODE ($(date))"
echo "========================================"
echo ""
echo "Tips:"
echo "  ./scripts/test-dfx.sh                              # Default: $DEFAULT_TEST_NAME"
echo "  ./scripts/test-dfx.sh all                          # All tests under testData/dfx"
echo "  ./scripts/test-dfx.sh -c OhosDeadlockTest                   # deadlock UT (device; rooted for ELF exec)"
echo "  ./scripts/test-dfx.sh -c ReportBacktraceToOhosLogTest"
echo "  ./scripts/test-dfx.sh -r                           # Regenerate OhosDFXTestGenerated"
echo "  ./scripts/test-dfx.sh -v all                       # Emulator-supported tests only"
if [ -n "$HDC_PATH" ]; then
  echo "  \$HDC_PATH shell \"hilog | grep ReportBacktrace\""
fi

exit $TEST_EXIT_CODE

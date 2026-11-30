#!/bin/bash
#
# OHOS Kotlin build — local (build/repo) or remote Maven.
# Both modes use gradle.properties bootstrap.kotlin.default.version —
# do NOT set bootstrap to DEPLOY_VERSION.
#
# Usage:
#   ./scripts/build-kotlin-ohos.sh
#   ./scripts/build-kotlin-ohos.sh --mode=local
#   ./scripts/build-kotlin-ohos.sh --mode=remote
#   ./scripts/build-kotlin-ohos.sh --mode=local --stage=native --hook_enable=true
#   ./scripts/build-kotlin-ohos.sh --mode=remote --stage=libs
#
# Env:
#   DEPLOY_VERSION, JDK_18
#   --mode=local|remote (default: local)
#   --stage=all|libs|native (default: all)
#   --hook_enable=true|false
#   USE_CN_MIRROR (default: false, Aliyun Maven mirror)
#   BREAKPAD_GIT_REPO (default: atomgit breakpad mirror)
#   KOTLIN_OHOS_JOBS (optional positive integer; limits Gradle workers)
#   remote: MAVEN_REPO_URL, MAVEN_REPO_ID, MAVEN_USERNAME, MAVEN_PASSWORD
#   Windows: VS_ROOT, WINSDK_ROOT (auto-fills INCLUDE/LIB when unset)
#

set -e

MODE=${MODE:-local}
STAGE=all
HOOK_ENABLE=false
KOTLIN_OHOS_JOBS=${KOTLIN_OHOS_JOBS:-}

for arg in "$@"; do
  case "$arg" in
    --mode=*)        MODE="${arg#*=}" ;;
    --stage=*)       STAGE="${arg#*=}" ;;
    --hook_enable=*) HOOK_ENABLE="${arg#*=}" ;;
    --help|-h)
      sed -n '2,24p' "$0" | sed 's/^# \?//'
      exit 0
      ;;
    *)
      echo "Unknown option: $arg" >&2
      echo "Use --help to see valid options." >&2
      exit 1
      ;;
  esac
done

[[ "$MODE" == "local" || "$MODE" == "remote" ]] || {
  echo "❌ Invalid --mode (local|remote)"; exit 1
}
[[ "$STAGE" == "all" || "$STAGE" == "libs" || "$STAGE" == "native" ]] || {
  echo "Invalid --stage (all|libs|native)"; exit 1
}
[[ -z "$KOTLIN_OHOS_JOBS" || "$KOTLIN_OHOS_JOBS" =~ ^[1-9][0-9]*$ ]] || {
  echo "KOTLIN_OHOS_JOBS must be a positive integer" >&2; exit 1
}

START_TIME=$(date +%s)

SCRIPT_DIR=$(cd "$(dirname "$0")" && pwd -P)
ROOT_DIR=$(cd "$SCRIPT_DIR/.." && pwd -P)
cd "$ROOT_DIR"

DEPLOY_VERSION=${DEPLOY_VERSION:-2.4.255-SNAPSHOT}
USE_CN_MIRROR=${USE_CN_MIRROR:-false}
BREAKPAD_GIT_REPO=${BREAKPAD_GIT_REPO:-"https://atomgit.com/gh_mirrors/br/breakpad.git"}
CN_MIRROR_INIT_SCRIPT="$SCRIPT_DIR/cn-mirror.init.gradle.kts"
CN_MAVEN_SETTINGS_FILE="$ROOT_DIR/.mvn/settings-cn-temp.xml"

MAVEN_REPO_URL=${MAVEN_REPO_URL:-"https://maven.eazytec-cloud.com/nexus/repository/maven-inner"}
MAVEN_REPO_ID=${MAVEN_REPO_ID:-"deploy-server"}
MAVEN_USERNAME=${MAVEN_USERNAME:-""}
MAVEN_PASSWORD=${MAVEN_PASSWORD:-""}
MVN_SETTINGS_FILE="$ROOT_DIR/libraries/maven-settings.xml"
MVN="$ROOT_DIR/libraries/mvnw"
POM="$ROOT_DIR/libraries/pom.xml"

if [[ "$MODE" == "remote" ]]; then
  [[ -n "$MAVEN_USERNAME" ]] || { echo "❌ MAVEN_USERNAME is required for --mode=remote."; exit 1; }
  [[ -n "$MAVEN_PASSWORD" ]] || { echo "❌ MAVEN_PASSWORD is required for --mode=remote."; exit 1; }
  [[ -f "$MVN_SETTINGS_FILE" ]] || { echo "❌ Missing $MVN_SETTINGS_FILE"; exit 1; }
fi

# --- JDK 8 ---
if [[ -z "$JDK_18" ]]; then
  if [[ "$(uname -s)" == "Darwin" ]]; then
    export JDK_18=$(/usr/libexec/java_home -v 1.8 2>/dev/null || true)
  else
    for jdk8 in /usr/lib/jvm/java-8-openjdk-* /usr/lib/jvm/java-1.8.0-openjdk-*; do
      if [[ -d "$jdk8" ]]; then
        export JDK_18="$jdk8"
        break
      fi
    done
  fi
fi
[[ -n "$JDK_18" ]] || {
  echo "❌ Error: JDK 1.8 is required."
  echo "   Please install JDK 8 and run: export JDK_18=<path_to_jdk_8>"
  exit 1
}

if ! command -v unzip >/dev/null 2>&1; then
  echo "❌ Error: unzip is required."
  echo "   Please install unzip and re-run."
  exit 1
fi

# --- Windows: lock MSVC / WinSDK include & lib paths ---
if [[ "$(uname -s)" == MINGW* ]] && { [[ -z "${INCLUDE:-}" ]] || [[ -z "${LIB:-}" ]]; }; then
  MSVC_ROOT="$VS_ROOT/VC/Tools/MSVC"
  WINSDK_INCLUDE_ROOT="$WINSDK_ROOT/Include"
  WINSDK_LIB_ROOT="$WINSDK_ROOT/Lib"

  if [[ -d "$MSVC_ROOT" && -d "$WINSDK_INCLUDE_ROOT" && -d "$WINSDK_LIB_ROOT" ]]; then
    MSVC_VER=$(ls -1 "$MSVC_ROOT" 2>/dev/null | sort -V | tail -n 1)
    SDK_VER=$(ls -1 "$WINSDK_INCLUDE_ROOT" 2>/dev/null | sort -V | tail -n 1)

    if [[ -n "$MSVC_VER" && -n "$SDK_VER" ]]; then
      MSVC_INCLUDE=$(cygpath -m "$MSVC_ROOT/$MSVC_VER/include")
      UCRT_INCLUDE=$(cygpath -m "$WINSDK_INCLUDE_ROOT/$SDK_VER/ucrt")
      UM_INCLUDE=$(cygpath -m "$WINSDK_INCLUDE_ROOT/$SDK_VER/um")
      SHARED_INCLUDE=$(cygpath -m "$WINSDK_INCLUDE_ROOT/$SDK_VER/shared")
      WINRT_INCLUDE=$(cygpath -m "$WINSDK_INCLUDE_ROOT/$SDK_VER/winrt")
      CPPWINRT_INCLUDE=$(cygpath -m "$WINSDK_INCLUDE_ROOT/$SDK_VER/cppwinrt")

      if [[ -z "${INCLUDE:-}" ]]; then
        export INCLUDE="$MSVC_INCLUDE;$UCRT_INCLUDE;$UM_INCLUDE;$SHARED_INCLUDE;$WINRT_INCLUDE;$CPPWINRT_INCLUDE"
        echo "Auto-configured INCLUDE for Windows native toolchain."
      fi

      MSVC_LIB=$(cygpath -m "$MSVC_ROOT/$MSVC_VER/lib/x64")
      UCRT_LIB=$(cygpath -m "$WINSDK_LIB_ROOT/$SDK_VER/ucrt/x64")
      UM_LIB=$(cygpath -m "$WINSDK_LIB_ROOT/$SDK_VER/um/x64")

      if [[ -z "${LIB:-}" ]]; then
        export LIB="$MSVC_LIB;$UCRT_LIB;$UM_LIB"
        echo "Auto-configured LIB for Windows native toolchain."
      fi
    else
      echo "Error: Could not detect MSVC/Windows SDK versions. Native compilation may fail."
      exit 1
    fi
  else
    echo "Error: Visual Studio Build Tools MSVC: ${MSVC_ROOT} or "
    echo "  Windows SDK: ${WINSDK_INCLUDE_ROOT} or ${WINSDK_LIB_ROOT} directories not found."
    echo "Please set valid VS_ROOT and WINSDK_ROOT environment variables"
    echo "such as: export VS_ROOT=\"/c/Program Files/Microsoft Visual Studio/2022/Professional\""
    echo "and: export WINSDK_ROOT=\"/c/Program Files (x86)/Windows Kits/10\""
    echo "You can install visual studio build tools from the following links:"
    echo "https://visualstudio.microsoft.com/downloads/"
    echo "and install windows sdk by visual studio installer."
    exit 1
  fi
fi

BOOTSTRAP_DEFAULT=$(grep -E '^bootstrap\.kotlin\.default\.version=' gradle.properties | cut -d= -f2- | tr -d '[:space:]' || true)

if [[ "$MODE" == "local" ]]; then
  if [[ "$(uname -s)" == MINGW* || "$(uname -s)" == MSYS* || "$(uname -s)" == CYGWIN* ]]; then
    ROOT_DIR_WIN=$(cygpath -w "$ROOT_DIR" | sed 's/\\/\//g')
    LOCAL_DEPLOY_URL="file:///$ROOT_DIR_WIN/build/repo"
  else
    LOCAL_DEPLOY_URL="file://$ROOT_DIR/build/repo"
  fi
  EFFECTIVE_DEPLOY_URL="$LOCAL_DEPLOY_URL"
else
  EFFECTIVE_DEPLOY_URL="$MAVEN_REPO_URL"
fi

echo "========================================"
echo "🚀 Build Config ($MODE)"
echo "ROOT_DIR       = $ROOT_DIR"
echo "DEPLOY_VERSION = $DEPLOY_VERSION"
echo "MODE           = $MODE"
echo "STAGE          = $STAGE"
echo "HOOK_ENABLE    = $HOOK_ENABLE"
echo "BOOTSTRAP      = $BOOTSTRAP_DEFAULT  (upstream default, not DEPLOY_VERSION)"
echo "DEPLOY_URL     = $EFFECTIVE_DEPLOY_URL"
echo "USE_CN_MIRROR  = $USE_CN_MIRROR"
[[ -n "$BREAKPAD_GIT_REPO" ]] && echo "BREAKPAD_REPO = $BREAKPAD_GIT_REPO"
if [[ "$MODE" == "remote" ]]; then
  echo "MAVEN_REPO_ID  = $MAVEN_REPO_ID"
fi
echo "ARCH           = $(uname -m)"
echo "USER           = $(whoami)"
echo "========================================"

STEP=1
stepBegin() { echo ""; echo ":::: Step $STEP: $1"; echo "----------------------------------------"; }
stepEnd()   { echo "✅ Step $STEP Completed."; STEP=$((STEP + 1)); }

LOCAL_PROPERTIES_CREATED=false

cleanUp() {
  echo ""
  echo "🧹 Cleanup..."
  if [[ -e "$ROOT_DIR/local.properties.bk" ]]; then
    mv "$ROOT_DIR/local.properties.bk" "$ROOT_DIR/local.properties"
    echo "   Restored local.properties."
  elif [[ "$LOCAL_PROPERTIES_CREATED" == "true" ]]; then
    rm -f "$ROOT_DIR/local.properties"
    echo "   Removed script-created local.properties."
  fi
  if [[ -e "$CN_MAVEN_SETTINGS_FILE" ]]; then
    rm -f "$CN_MAVEN_SETTINGS_FILE"
    echo "   Removed temp maven mirror settings."
  fi
}
trap cleanUp EXIT

# Aliyun Maven mirror for Maven settings (Gradle uses scripts/cn-mirror.init.gradle.kts)
CN_MAVEN_MIRROR="https://maven.aliyun.com/repository/public"

MIRROR_INIT_ARGS=()
if [[ "$USE_CN_MIRROR" == "true" ]]; then
  MIRROR_INIT_ARGS=(--init-script "$CN_MIRROR_INIT_SCRIPT")
  echo "🌐 Enabled CN mirror rewrite via init script (Aliyun)."
fi

prepareCnMirrorMavenSettings() {
  [[ "$USE_CN_MIRROR" == "true" ]] || return 0
  mkdir -p "$(dirname "$CN_MAVEN_SETTINGS_FILE")"
  cat > "$CN_MAVEN_SETTINGS_FILE" <<EOF
<settings xmlns="http://maven.apache.org/SETTINGS/1.0.0"
          xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
          xsi:schemaLocation="http://maven.apache.org/SETTINGS/1.0.0 https://maven.apache.org/xsd/settings-1.0.0.xsd">
  <mirrors>
    <mirror>
      <id>cn-mirror</id>
      <name>CN mirror (aliyun)</name>
      <url>${CN_MAVEN_MIRROR}</url>
      <mirrorOf>*</mirrorOf>
    </mirror>
  </mirrors>
</settings>
EOF
}

# Shared version / bootstrap props (same for local & remote)
common_version_props=(
  -PdeployVersion="$DEPLOY_VERSION"
  -Pbuild.number="$DEPLOY_VERSION"
  -Pversions.kotlin-native="$DEPLOY_VERSION"
  -PkonanVersion="$DEPLOY_VERSION"
  -Pbootstrap.local=false
)

# Mode-specific Gradle deploy credentials / URL
deploy_gradle_props=()
if [[ "$MODE" == "remote" ]]; then
  deploy_gradle_props+=(
    -Pkotlin.build.deploy-url="$MAVEN_REPO_URL"
    -Pdeploy-repo="$MAVEN_REPO_ID"
    -D"kotlin.${MAVEN_REPO_ID}.user=$MAVEN_USERNAME"
    -D"kotlin.${MAVEN_REPO_ID}.password=$MAVEN_PASSWORD"
  )
fi

run_gradle() {
  local args=("${MIRROR_INIT_ARGS[@]}")
  if [[ -n "$BREAKPAD_GIT_REPO" ]]; then
    args+=(-PbreakpadGitRepo="$BREAKPAD_GIT_REPO")
  fi
  if [[ "${1:-}" != "--stop" ]]; then
    args+=(--no-daemon --no-watch-fs)
    if [[ -n "$KOTLIN_OHOS_JOBS" ]]; then
      args+=(--max-workers="$KOTLIN_OHOS_JOBS" --no-parallel)
    fi
  fi
  ./gradlew "${args[@]}" "$@"
}

run_maven() {
  if [[ "$MODE" == "remote" ]]; then
    "$MVN" -s "$MVN_SETTINGS_FILE" "$@"
  elif [[ "$USE_CN_MIRROR" == "true" ]]; then
    "$MVN" -s "$CN_MAVEN_SETTINGS_FILE" "$@"
  else
    "$MVN" "$@"
  fi
}

prepareCnMirrorMavenSettings

if [[ -e "$ROOT_DIR/local.properties" ]]; then
  mv "$ROOT_DIR/local.properties" "$ROOT_DIR/local.properties.bk"
else
  LOCAL_PROPERTIES_CREATED=true
fi
echo "kotlin.build.isObsoleteJdkOverrideEnabled=true" >> "$ROOT_DIR/local.properties"

run_gradle --stop

run_libs() {
  stepBegin "Gradle publish ($MODE)"
  run_gradle \
    "${common_version_props[@]}" \
    "${deploy_gradle_props[@]}" \
    -Pkotlin.native.enabled=false \
    -Pteamcity=true \
    publish publishToMavenLocal
  stepEnd

  stepBegin "Maven deploy ($MODE) → $EFFECTIVE_DEPLOY_URL"
  run_maven -DnewVersion="$DEPLOY_VERSION" -DgenerateBackupPoms=false \
    -DprocessAllModules=true -f "$POM" versions:set

  if [[ "$MODE" == "remote" ]]; then
    run_maven \
      -f "$POM" clean deploy \
      -DskipTests \
      -Dkotlin.build.deploy-username="$MAVEN_USERNAME" \
      -Dkotlin.build.deploy-password="$MAVEN_PASSWORD" \
      -DaltDeploymentRepository="$MAVEN_REPO_ID::default::$MAVEN_REPO_URL"
  else
    run_maven \
      -f "$POM" clean deploy \
      -Ddeploy-url="$LOCAL_DEPLOY_URL" \
      -Ddeploy-snapshot-url="$LOCAL_DEPLOY_URL" \
      -DskipTests
  fi
  stepEnd
}

run_native() {
  stepBegin "Build Kotlin Native and publish ($MODE)"

  # Both publication modes need the pinned common-rt revision and its submodules.
  env -u HTTP_PROXY -u HTTPS_PROXY -u http_proxy -u https_proxy \
      -u ALL_PROXY -u all_proxy \
    git -c http.proxy= -c https.proxy= \
      -c http.https://gitcode.com.proxy= -c core.gitProxy=none \
      submodule update --init --recursive third-party/common-rt

  local native_opts=(--no-configuration-cache -Pkotlin.native.stdlib.useCurrentCompiler=true)
  local native_tasks=(:kotlin-native:clean :kotlin-native:bundle :kotlin-native:publishBundlePrebuiltPublicationToMavenRepository)

  # Keep the default host LLVM on every platform. OHOS targets select CPF via llvmOhos.
  run_gradle --stop
  rm -Rf ./kotlin-native/dist
  run_gradle \
    "${common_version_props[@]}" \
    "${deploy_gradle_props[@]}" \
    "${native_opts[@]}" \
    -Pkotlin.native.enabled=true \
    -Pkotlin.native.hook="$HOOK_ENABLE" \
    "${native_tasks[@]}"
  stepEnd
}

case "$STAGE" in
  all)    run_libs; run_native ;;
  libs)   run_libs ;;
  native) run_native ;;
esac

ELAPSED=$(($(date +%s) - START_TIME))
echo ""
echo "🎉 All build steps SUCCEEDED."
echo "⏱️  Building took: $((ELAPSED / 60)) minutes and $((ELAPSED % 60)) seconds."

#!/usr/bin/env bash
# Copyright (C) 2026 Eazytec. All rights reserved.
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
# http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
cd "$SCRIPT_DIR"

[ -f "$SCRIPT_DIR/def-generator.config" ] && . "$SCRIPT_DIR/def-generator.config"

KONAN_DATA_DIR="${KONAN_DATA_DIR:-$HOME/.konan}"
KONAN_SYSROOT_OHOS="${KONAN_SYSROOT_OHOS:-sysroot-ohos-26.0.0.38-01}"
KONAN_SYSROOT_HMS="${KONAN_SYSROOT_HMS:-sysroot-hms-26.0.0.38-01}"

resolve_sysroot() {
  case "$1" in
    /*) echo "$1" ;;
    *)  echo "$KONAN_DATA_DIR/dependencies/$1" ;;
  esac
}

SOURCE_OHOS="$(resolve_sysroot "$KONAN_SYSROOT_OHOS")"
SOURCE_HMS="$(resolve_sysroot "$KONAN_SYSROOT_HMS")"

if [ ! -d "$SOURCE_OHOS/usr/include" ]; then
  echo "Error: OHOS sysroot include dir not found: $SOURCE_OHOS/usr/include" >&2
  exit 1
fi

ARGS=(--ohos-sysroot "$SOURCE_OHOS/usr/include")
[ -d "$SOURCE_HMS/usr/include" ] && ARGS+=(--ohos-sysroot "$SOURCE_HMS/usr/include")

exec python3 "$SCRIPT_DIR/scan_posix_depends.py" "${ARGS[@]}" "$@"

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
#
# Pack patched OHOS/HMS sysroot archives for Kotlin/Native.

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
cd "$SCRIPT_DIR"

CONFIG="${SYSROOT_PACKAGER_CONFIG:-$SCRIPT_DIR/sysroot-packager.config.json}"

if [ ! -f "$CONFIG" ]; then
  echo "Error: config not found: $CONFIG"
  echo "  cp sysroot-packager.config.example.json sysroot-packager.config.json"
  echo "  # then set source paths and output archive names"
  exit 1
fi

exec python3 "$SCRIPT_DIR/pack_sysroot.py" --config "$CONFIG" "$@"

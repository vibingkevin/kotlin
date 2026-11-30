#!/usr/bin/env bash
# Cross-language dual snapshot orchestration (host side):
#   1) device kdump (CDP KMPHeap.takeHeapDump or the sample scenario, either one)
#   2) hidumper exports the ArkTS heap snapshot (rawheap) and pulls it
#   3) rawheap_translator converts it to heapsnapshot
#   4) kdumputil stableRefs/nativePtrs extracts the Kotlin-side alignment keys
#   5) dual_snapshot_join.py merges the two sides and writes the cross-language chain report
#      (unmatched entries are marked Undetermined)
#
# Usage:   dual-snapshot.sh <device-kdump-path> <out-dir>
# Requires: hdc, rawheap_translator (DevEco SDK toolchains), kdumputil (gradle build of this repo)
set -euo pipefail

HDC=${HDC:-/Applications/DevEco-Studio.app/Contents/sdk/default/openharmony/toolchains/hdc}
RAWHEAP_TRANSLATOR=${RAWHEAP_TRANSLATOR:-/Applications/DevEco-Studio.app/Contents/sdk/default/openharmony/toolchains/rawheap_translator}
BUNDLE_ID=${BUNDLE_ID:-com.eazytec.compose}
DEVICE_USER=${DEVICE_USER:-100}
KDUMP_PATH=$1
OUT=$2
PID=${PID:-$($HDC shell "pidof $BUNDLE_ID" | tr -d '\r')}

mkdir -p "$OUT"
# The report must describe this conversion only: drop the outputs of a previous run first.
rm -f "$OUT"/kotlin-stablerefs.txt "$OUT"/kotlin-nativeptrs.txt \
      "$OUT"/arkts-rawheap.txt "$OUT"/arkts-rawheap.err "$OUT"/arkts.rawheap \
      "$OUT"/arkts.heapsnapshot "$OUT"/arkts-heapsnapshot.txt \
      "$OUT"/rawheap-translator.log "$OUT"/cross-language-report.txt
[ -f "$KDUMP_PATH" ] || { echo "kdump not found: $KDUMP_PATH"; exit 1; }
[ -n "$PID" ] || { echo "cannot get the pid of $BUNDLE_ID (the app must be running in the foreground)"; exit 1; }

echo "== [1/4] Kotlin kdump: $KDUMP_PATH ($(stat -f%z "$KDUMP_PATH") bytes)"
kdumputil=${KDMUTIL_JAR:-}
if [ -z "$kdumputil" ]; then
  echo "-- kdumputil is invoked via gradle run (compiled on first use); or set KDMUTIL_JAR to a fat jar"
  KDUMP_RUN() { (cd "$(dirname "$0")/.." && ./gradlew -q :kotlin-native:tools:kdumputil:run --args="$*"); }
else
  KDUMP_RUN() { java -jar "$KDMUTIL_JAR" "$@"; }
fi
KDUMP_RUN stableRefs "$KDUMP_PATH" > "$OUT/kotlin-stablerefs.txt"
KDUMP_RUN nativePtrs "$KDUMP_PATH" > "$OUT/kotlin-nativeptrs.txt"
echo "  stableRefs=$(wc -l < "$OUT/kotlin-stablerefs.txt") nativePtrs=$(wc -l < "$OUT/kotlin-nativeptrs.txt")"

echo "== [2/4] ArkTS heap snapshot (hidumper export + pull)"
# The heap export arguments of hidumper depend on the device version; the common form is used
# here and a hint is printed when it fails.
$HDC shell "hidumper --heap $PID" > "$OUT/arkts-rawheap.txt" 2>"$OUT/arkts-rawheap.err" || true
RAWHEAP_DEVICE=$(head -1 "$OUT/arkts-rawheap.txt" 2>/dev/null | grep -oE '/[^ ]*rawheap[^ ]*' | head -1 || true)
if [ -z "$RAWHEAP_DEVICE" ]; then
  echo "  warning: hidumper produced no rawheap file (arguments differ between system versions)."
  echo "    Run manually: hdc shell hidumper --help to inspect the heap export arguments;"
  echo "    or use the dual-snapshot panel once DevTools is connected. This round only produces"
  echo "    the Kotlin side and the report skeleton."
  cp /dev/null "$OUT/arkts-heapsnapshot.txt"
else
  $HDC file recv "$RAWHEAP_DEVICE" "$OUT/arkts.rawheap" > /dev/null
  "$RAWHEAP_TRANSLATOR" "$OUT/arkts.rawheap" "$OUT/arkts.heapsnapshot" > "$OUT/rawheap-translator.log" 2>&1
  echo "  translator: $(tail -1 "$OUT/rawheap-translator.log")"
  [ -s "$OUT/arkts.heapsnapshot" ] || { echo "translator produced no heapsnapshot: $OUT/arkts.heapsnapshot"; exit 1; }
  cp "$OUT/arkts.heapsnapshot" "$OUT/arkts-heapsnapshot.txt"
fi

echo "== [3/4] address matching (StableRef direction + napi direction + Undetermined)"
python3 "$(dirname "$0")/dual_snapshot_join.py" \
  --stablerefs "$OUT/kotlin-stablerefs.txt" \
  --nativeptrs "$OUT/kotlin-nativeptrs.txt" \
  --arkts "$OUT/arkts-heapsnapshot.txt" \
  --out "$OUT/cross-language-report.txt"

[ -s "$OUT/cross-language-report.txt" ] || { echo "report was not written: $OUT/cross-language-report.txt"; exit 1; }
echo "== [4/4] report: $OUT/cross-language-report.txt"

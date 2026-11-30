#!/usr/bin/env python3
"""Cross-language reference chain merge (address matching; A9 scope: strict address
equality only in this round).

Inputs:
  --stablerefs  output of kdumputil stableRefs: `stableRefId objectId` (hex)
  --nativeptrs  output of kdumputil nativePtrs: `instanceAddr nativePtrValue` (hex)
  --arkts       ArkTS heap snapshot text (.heapsnapshot from rawheap_translator or raw rawheap text)
Output (--out): unified text report:
  [StableRef direction]      ArkTS holder(address) -> StableRef(id) -> Kotlin object(address)
  [napi_reference direction] Kotlin holder(address) -> napi_reference(addr) -> ArkTS object(address)
  [Undetermined]             entries that could not be matched (manual alignment hints)
"""

import argparse
import re


def parse_pairs(path):
    pairs = []
    try:
        with open(path, errors="replace") as stream:
            for line in stream:
                m = re.match(r"^(0x[0-9a-fA-F]+)\s+(0x[0-9a-fA-F]+)", line.strip())
                if m:
                    pairs.append((m.group(1).lower(), m.group(2).lower()))
    except FileNotFoundError as exc:
        # An empty file is a valid input (nothing to match); a missing file is not: report it
        # instead of silently producing an empty report.
        raise SystemExit(f"input file not found: {path}") from exc
    return pairs


def arkts_addresses(path):
    """Extract every 0x hex address from the ArkTS snapshot text (coarse extraction, used for
    strict equality matching)."""
    addrs = set()
    try:
        with open(path, errors="replace") as stream:
            text = stream.read()
    except FileNotFoundError as exc:
        raise SystemExit(f"input file not found: {path}") from exc
    for m in re.finditer(r"0x([0-9a-fA-F]{6,16})", text):
        addrs.add("0x" + m.group(1).lower().lstrip("0").zfill(1))
        addrs.add("0x" + m.group(1).lower())
    return addrs


def norm(a):
    # Leading zeros carry no value: normalize them away. Keep one digit so that 0x000000 and
    # the empty "0x" cannot collide.
    if not a.startswith("0x"):
        return a
    digits = a[2:].lstrip("0")
    return "0x" + (digits or "0")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--stablerefs", required=True)
    ap.add_argument("--nativeptrs", required=True)
    ap.add_argument("--arkts", required=True)
    ap.add_argument("--out", required=True)
    args = ap.parse_args()

    stablerefs = parse_pairs(args.stablerefs)
    nativeptrs = parse_pairs(args.nativeptrs)
    arkts = arkts_addresses(args.arkts)
    print(f"inputs: stableRefs={len(stablerefs)} nativePtrs={len(nativeptrs)} "
          f"arkts_addresses={len(arkts)}")
    arkts_norm = {norm(a) for a in arkts}

    lines = ["# Cross-language reference chain report (address matching)", ""]

    lines.append("## StableRef direction (ArkTS -> Kotlin)")
    matched = 0
    for ref_id, obj_addr in stablerefs:
        if norm(ref_id) in arkts_norm:
            lines.append(f"  ArkTS holder (with StableRef id={ref_id}) -> StableRef(id={ref_id}) -> Kotlin object({obj_addr})")
            matched += 1
        else:
            lines.append(f"  [Undetermined] StableRef(id={ref_id}) -> Kotlin object({obj_addr}): "
                         f"no reference with the same id found in the ArkTS snapshot "
                         f"(manual alignment: search 0x{ref_id[2:]} in the snapshot and the adjacent holder fields)")
    if not stablerefs:
        lines.append("  (no StableRef entries in the kdump - no cross-language handles in this snapshot)")
    lines.append(f"  matched: {matched}/{len(stablerefs)}")
    lines.append("")

    lines.append("## napi_reference direction (Kotlin -> ArkTS)")
    matched = 0
    for inst, ptr in nativeptrs:
        if norm(ptr) in arkts_norm:
            lines.append(f"  Kotlin holder({inst}) -> napi_reference({ptr}) -> ArkTS object(address {ptr})")
            matched += 1
        else:
            lines.append(f"  [Undetermined] Kotlin holder({inst}) -> nativePtr({ptr}): "
                         f"no napi_reference with the same address found in the ArkTS snapshot "
                         f"(manual alignment: search this address in the rawheap)")
    if not nativeptrs:
        lines.append("  (the kdump exported no NATIVE_PTR fields - either there are no cross-language "
                     "references or the field layout is not covered by the parser)")
    lines.append(f"  matched: {matched}/{len(nativeptrs)}")
    lines.append("")

    lines.append("## Notes")
    lines.append("- Matching rule: strict equality of addresses/ids (hex normalized); unmatched entries are")
    lines.append("  always marked [Undetermined] with manual alignment hints (search key + adjacent fields);")
    lines.append("  no relationship is guessed.")
    lines.append("- The napi_reference 'unreleased detection + creation site reporting' is out of scope for this round.")

    with open(args.out, "w") as f:
        f.write("\n".join(lines) + "\n")
    print("\n".join(lines[:6]))
    print(f"... full report {args.out}")


if __name__ == "__main__":
    main()

#!/usr/bin/env bash
# 驗證 APK 內的輸入法資源完整性、格式及代表性資料。
# 用法：bash scripts/verify-ime-assets.sh path/to/weime.apk
set -euo pipefail

APK="${1:-}"
if [[ -z "$APK" || ! -f "$APK" ]]; then
  echo "ERROR: APK path is required" >&2
  exit 2
fi

TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

unzip -tq "$APK" >/dev/null
unzip -l "$APK" > "$TMP/ziplist.txt"

required_assets=(
  "related.tsv"
  "pinyin.tsv"
  "cangjie5.base.dict.yaml"
  "freq.tsv"
  "stroke.tsv"
)
for asset in "${required_assets[@]}"; do
  if ! grep -Fq "assets/$asset" "$TMP/ziplist.txt"; then
    echo "ERROR: assets/$asset missing from APK" >&2
    exit 1
  fi
  unzip -p "$APK" "assets/$asset" > "$TMP/$asset"
done

related_lines="$(wc -l < "$TMP/related.tsv" | tr -d ' ')"
pinyin_bytes="$(wc -c < "$TMP/pinyin.tsv" | tr -d ' ')"
[[ "$related_lines" -gt 1000 ]] || {
  echo "ERROR: related.tsv too small ($related_lines anchors)" >&2
  exit 1
}
(( pinyin_bytes < 3145728 )) || {
  echo "ERROR: pinyin.tsv exceeds 3 MiB ($pinyin_bytes bytes)" >&2
  exit 1
}

python3 - "$TMP" <<'PY'
import re
import sys
from pathlib import Path

root = Path(sys.argv[1])

def is_cjk(ch):
    cp = ord(ch)
    return (
        cp == 0x3007
        or 0x3400 <= cp <= 0x4DBF
        or 0x4E00 <= cp <= 0x9FFF
        or 0xF900 <= cp <= 0xFAFF
        or 0x20000 <= cp <= 0x2FA1F
    )

def fail(message):
    print(f"ERROR: {message}", file=sys.stderr)
    raise SystemExit(1)

related = (root / "related.tsv").read_text(encoding="utf-8").splitlines()
if not related:
    fail("related.tsv is empty")
for number, line in enumerate(related, 1):
    fields = line.split()
    if len(fields) < 2 or len(fields[0]) != 1 or not is_cjk(fields[0]):
        fail(f"related.tsv invalid line {number}: {line[:100]}")
    if any(not (2 <= len(word) <= 6 and all(is_cjk(ch) for ch in word)) for word in fields[1:]):
        fail(f"related.tsv contains an invalid word on line {number}")

pinyin = (root / "pinyin.tsv").read_text(encoding="utf-8").splitlines()
if not pinyin:
    fail("pinyin.tsv is empty")
for number, line in enumerate(pinyin, 1):
    fields = line.split("\t")
    if len(fields) < 2 or not re.fullmatch(r"[a-zv]+", fields[0]) or any(not field for field in fields[1:]):
        fail(f"pinyin.tsv invalid line {number}: {line[:100]}")

pinyin_text = "\n".join(pinyin)
for code, word in (("nihao", "你好"), ("xianggangren", "香港人"), ("jintiantianqi", "今天天氣")):
    if not any(line.startswith(code + "\t") and word in line for line in pinyin):
        fail(f"pinyin.tsv missing acceptance case {code} -> {word}")
ni_candidates = next((len(line.split("\t")) - 1 for line in pinyin if line.startswith("ni\t")), 0)
if ni_candidates < 20:
    fail(f"pinyin.tsv has fewer than 20 candidates for ni ({ni_candidates})")

freq = (root / "freq.tsv").read_text(encoding="utf-8").splitlines()
if not freq or any(len(line.split("\t")) != 2 or len(line.split("\t")[0]) != 1 or not is_cjk(line.split("\t")[0]) or not line.split("\t")[1].isdigit() for line in freq):
    fail("freq.tsv has invalid format")

stroke = (root / "stroke.tsv").read_text(encoding="utf-8").splitlines()
if not stroke or any(len(line.split("\t")) != 2 or len(line.split("\t")[0]) != 1 or not is_cjk(line.split("\t")[0]) or not re.fullmatch(r"[hspnz]+", line.split("\t")[1]) for line in stroke):
    fail("stroke.tsv has invalid format")

cangjie_lines = (root / "cangjie5.base.dict.yaml").read_text(encoding="utf-8").splitlines()
body = [line for line in cangjie_lines if "\t" in line and not line.lstrip().startswith("#")]
if len(body) <= 1000:
    fail(f"cangjie5.base.dict.yaml has too few entries ({len(body)})")

print(f"OK: related={len(related)} anchors, pinyin={len(pinyin)} rows, freq={len(freq)}, stroke={len(stroke)}, cangjie={len(body)} entries")
PY

#!/bin/sh
# 中英文两份文档只改了一份时提醒，不算没通过。用法：sh docs/check-translations.sh <和哪个提交比>
# 对照表和 docs/翻译.md 里的一样，加了新的英文文档两处都要写。
set -eu
cd "$(dirname "$0")/.."
changed() { ! git diff --quiet "$1" -- "$2"; }
while read -r zh en; do
    if changed "$1" "$zh" && ! changed "$1" "$en"; then echo "::warning file=$zh::改了 $zh，英文的 $en 没跟着改"; fi
    if changed "$1" "$en" && ! changed "$1" "$zh"; then echo "::warning file=$en::改了 $en，中文的 $zh 没跟着改"; fi
done <<'LIST'
README.md README.en.md
CONTRIBUTING.md CONTRIBUTING.en.md
SECURITY.md SECURITY.en.md
docs/使用教程.md docs/en/guide.md
docs/构建.md docs/en/building.md
LIST

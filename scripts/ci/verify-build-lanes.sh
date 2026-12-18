#!/usr/bin/env bash
# Verify that the CI build lanes cover every Gradle subproject exactly once.
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
LANES="$ROOT/scripts/ci/build-lanes.txt"

tmp_modules="$(mktemp)"
tmp_actual="$(mktemp)"
trap 'rm -f "$tmp_modules" "$tmp_actual"' EXIT

while IFS='|' read -r lane workers tasks; do
  [[ -z "$lane" || "$lane" == \#* ]] && continue
  if ! [[ "$workers" =~ ^[1-9][0-9]*$ ]] || [ "$workers" -gt 4 ]; then
    echo "Invalid worker count for lane $lane: $workers" >&2
    exit 1
  fi
  for task in $tasks; do
    if [[ "$task" =~ ^:java:([A-Za-z0-9_:-]+):build$ ]]; then
      printf '%s\n' "${BASH_REMATCH[1]//:/\/}" >> "$tmp_modules"
    else
      echo "Lane $lane contains non-module build task: $task" >&2
      exit 1
    fi
  done
done < "$LANES"

cd "$ROOT"
while IFS= read -r file; do
  module="${file#java/}"
  module="${module%/build.gradle.kts}"
  [ "$module" = "build.gradle.kts" ] && continue
  printf '%s\n' "$module" >> "$tmp_actual"
done < <(find java -name build.gradle.kts -type f | sort)

sort -o "$tmp_actual" "$tmp_actual"
if duplicates="$(sort "$tmp_modules" | uniq -d)" && [ -n "$duplicates" ]; then
  echo "Duplicate lane assignments: $duplicates" >&2
  exit 1
fi
sort -o "$tmp_modules" "$tmp_modules"
if ! missing="$(comm -23 "$tmp_actual" "$tmp_modules")" || [ -n "$missing" ]; then
  echo "Modules missing from CI lanes:" >&2
  printf '%s\n' "$missing" >&2
  exit 1
fi
if ! extra="$(comm -13 "$tmp_actual" "$tmp_modules")" || [ -n "$extra" ]; then
  echo "Lane assignments reference unknown modules:" >&2
  printf '%s\n' "$extra" >&2
  exit 1
fi
count="$(wc -l < "$tmp_modules")"
echo "OK: CI build lanes cover all $count Gradle modules exactly once."

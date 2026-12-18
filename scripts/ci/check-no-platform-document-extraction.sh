#!/usr/bin/env bash
# Fail when platform modules add direct document extraction providers such as Tika.
set -euo pipefail
cd "$(dirname "$0")/../.."

mapfile -t source_offenders < <(
  grep -rlF --include='*.java' 'import org.apache.tika' java 2>/dev/null |
    grep '/src/main/' | sort || true
)
mapfile -t dependency_offenders < <(
  grep -rlE --include='build.gradle.kts' 'org\.apache\.tika|libs\.tika' java 2>/dev/null |
    sort || true
)
mapfile -t offenders < <(
  printf '%s\n' "${source_offenders[@]}" "${dependency_offenders[@]}" |
    sed '/^$/d' | sort -u
)

if [ "${#offenders[@]}" -gt 0 ]; then
  echo "Document extraction must stay behind the Content Extractor contract." >&2
  echo "Direct platform extraction dependencies found:" >&2
  printf '  %s\n' "${offenders[@]}" >&2
  exit 1
fi
echo "OK: platform modules do not depend on direct document extraction providers."

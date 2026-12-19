#!/usr/bin/env bash
# Fail when Platform adds production document extraction providers or parser classes.
# The legacy parser allowlist is intentionally empty after #948; only test/evaluation
# compatibility code (outside src/main) may remain.
set -euo pipefail
cd "$(dirname "$0")/../.."

mapfile -t source_offenders < <(
  grep -rlE --include='*.java' \
    'import (org\.apache\.tika|org\.apache\.pdfbox|org\.opendataloader|org\.synanton\.synflux\.document\.adapter)|class [A-Za-z0-9_]*(DocumentStructureService|DocumentFormatAdapter|PdfDocumentAdapter|MarkdownDocumentAdapter|DocumentParser|PdfParser|MarkdownParser)\b' \
    java 2>/dev/null | grep '/src/main/' | sort || true
  find java -path '*/src/main/java/*/document/adapter/*.java' -type f 2>/dev/null | sort || true
)
mapfile -t dependency_offenders < <(
  grep -rlE --include='build.gradle.kts' \
    'org\.apache\.tika|libs\.tika|org\.apache\.pdfbox|libs\.pdfbox|opendataloader' \
    java 2>/dev/null | sort || true
)
mapfile -t offenders < <(
  printf '%s\n' "${source_offenders[@]}" "${dependency_offenders[@]}" |
    sed '/^$/d' | sort -u
)

if [ "${#offenders[@]}" -gt 0 ]; then
  echo "Document extraction must stay behind the Content Extractor contract." >&2
  echo "Production document parsers or extraction dependencies found:" >&2
  printf '  %s\n' "${offenders[@]}" >&2
  exit 1
fi
echo "OK: platform production sources contain no document parsers or direct extraction provider dependencies."

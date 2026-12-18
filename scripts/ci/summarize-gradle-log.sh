#!/usr/bin/env bash
# Summarize Gradle task outcomes (including build-cache hits) from a CI log.
set -euo pipefail
LOG="${1:?usage: summarize-gradle-log.sh <gradle-log>}"
if [ ! -f "$LOG" ]; then
  echo "Gradle log not found: $LOG" >&2
  exit 1
fi

summary="$(awk '
/^> Task / {
  line = substr($0, 9)
  if (line ~ / FROM-CACHE$/) cached++
  else if (line ~ / UP-TO-DATE$/) upToDate++
  else if (line ~ / NO-SOURCE$/) noSource++
  else if (line ~ / SKIPPED$/) skipped++
  else if (line ~ / FAILED$/) failed++
  else executed++
}
END {
  total = executed + cached + upToDate + noSource + skipped + failed
  printf "Gradle tasks: total=%d executed=%d from_cache=%d up_to_date=%d no_source=%d skipped=%d failed=%d", total, executed, cached, upToDate, noSource, skipped, failed
}
' "$LOG")"
echo "$summary"
if [ -n "${GITHUB_STEP_SUMMARY:-}" ]; then
  {
    echo "### Gradle task summary"
    echo
    echo '```text'
    echo "$summary"
    echo '```'
  } >> "$GITHUB_STEP_SUMMARY"
fi

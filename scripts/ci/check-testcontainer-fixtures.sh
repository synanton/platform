#!/usr/bin/env bash
# Guard against reintroducing per-test-class Testcontainers instances in Synflux/Relix.
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$ROOT"

fail=0
allow_neo4j="java/relix/src/test/java/org/synanton/relix/RelixNeo4jTestSupport.java"
allow_relix_cassandra="java/relix/src/test/java/org/synanton/relix/RelixCassandraTestSupport.java"
allow_synflux_cassandra="java/synflux/src/test/java/org/synanton/synflux/SynfluxCassandraTestSupport.java"

while IFS= read -r match; do
  file="${match%%:*}"
  if [ "$file" != "$allow_neo4j" ]; then
    echo "Unexpected Neo4j container construction: $match" >&2
    fail=1
  fi
done < <(grep -R -n "new Neo4jContainer" java/relix/src/test/java || true)

while IFS= read -r match; do
  file="${match%%:*}"
  if [ "$file" != "$allow_relix_cassandra" ] && [ "$file" != "$allow_synflux_cassandra" ]; then
    echo "Unexpected Cassandra container construction: $match" >&2
    fail=1
  fi
done < <(grep -R -n "new CassandraContainer" java/relix/src/test/java java/synflux/src/test/java || true)

if [ "$fail" -ne 0 ]; then
  exit 1
fi
echo "OK: Synflux and Relix use module-scoped shared Testcontainers fixtures."

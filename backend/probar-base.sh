#!/usr/bin/env bash
# Pruebas contra PostgreSQL real en Docker (local). Uso: bash backend/probar-base.sh [nueva|migrada]
set -euo pipefail
cd "$(dirname "$0")/.."
modo="${1:-nueva}"; base="lukas_prueba_$modo"
bash database/pruebas/preparar.sh "$modo" "$base" 2>/dev/null
fallas="$(docker exec -i lukas-pruebas-pg psql -U postgres -h 127.0.0.1 -d "$base" -At < database/pruebas/privilegios.sql)"
[ -z "$fallas" ] && echo "Privilegios: sin fallas" || { echo "$fallas"; exit 1; }
cd backend
LUKAS_PG_PRUEBA="127.0.0.1:55432/$base" ./mvnw -q -o test -Dtest='*PostgresTest' 2>&1 | grep -E "ERROR|FAIL|expected|Tests run" | head -40 || true
for f in target/surefire-reports/TEST-*PostgresTest.xml; do sed -n 's/.*<testsuite .*name="\([^"]*\)".* tests="\([0-9]*\)" errors="\([0-9]*\)" skipped="\([0-9]*\)" failures="\([0-9]*\)".*/\1: \2 pruebas, \3 errores, \5 fallas, \4 omitidas/p' "$f"; done

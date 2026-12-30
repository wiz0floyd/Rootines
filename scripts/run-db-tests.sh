#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
MIGRATIONS_DIR="$ROOT_DIR/supabase/migrations"
TEST_SQL="$ROOT_DIR/supabase/tests/verify_sync_invariants.sql"
LEDGER_SQL="$ROOT_DIR/supabase/tests/verify_star_ledger.sql"
CONCURRENCY_SH="$ROOT_DIR/supabase/tests/verify_ledger_concurrency.sh"
LOCKOUT_SQL="$ROOT_DIR/supabase/tests/verify_ledger_lockout.sql"
ROLLBACK_SH="$ROOT_DIR/supabase/scripts/rollback_ledger_lockout.sql"
ROLLBACK_SQL="$ROOT_DIR/supabase/tests/verify_ledger_lockout_rollback.sql"

run_against_url() {
  local db_url="$1"
  for migration in "$MIGRATIONS_DIR"/*.sql; do
    echo "Applying migration: $(basename "$migration")"
    psql "$db_url" -v ON_ERROR_STOP=1 -f "$migration"
  done
  echo "Running invariant suite: $(basename "$TEST_SQL")"
  psql "$db_url" -v ON_ERROR_STOP=1 -f "$TEST_SQL"
  psql "$db_url" -v ON_ERROR_STOP=1 -f "$LEDGER_SQL"
  db_psql() { psql "$db_url" -v ON_ERROR_STOP=1; }
  source "$CONCURRENCY_SH"
  db_psql < "$LOCKOUT_SQL"
  db_psql < "$ROLLBACK_SH"
  db_psql < "$ROLLBACK_SQL"
}

if [[ -n "${DATABASE_URL:-}" ]]; then
  run_against_url "$DATABASE_URL"
  exit 0
fi

if ! command -v docker >/dev/null 2>&1; then
  echo "Error: neither DATABASE_URL nor docker is available to run PostgreSQL 16 invariant tests." >&2
  exit 1
fi

CONTAINER_NAME="rootines-pg16-test-$$"
cleanup() {
  docker rm -f "$CONTAINER_NAME" >/dev/null 2>&1 || true
}
trap cleanup EXIT

echo "Starting ephemeral PostgreSQL 16 container ($CONTAINER_NAME)..."
docker run -d --rm \
  --name "$CONTAINER_NAME" \
  -e POSTGRES_USER=postgres \
  -e POSTGRES_PASSWORD=postgres \
  -e POSTGRES_DB=rootines_test \
  postgres:16-alpine >/dev/null

echo "Waiting for PostgreSQL 16 to accept connections..."
for _ in $(seq 1 30); do
  if docker exec "$CONTAINER_NAME" pg_isready -U postgres -d rootines_test >/dev/null 2>&1; then
    break
  fi
  sleep 0.5
done

for migration in "$MIGRATIONS_DIR"/*.sql; do
  echo "Applying migration: $(basename "$migration")"
  docker exec -i "$CONTAINER_NAME" psql -U postgres -d rootines_test -v ON_ERROR_STOP=1 < "$migration"
done

echo "Running invariant suite: $(basename "$TEST_SQL")"
docker exec -i "$CONTAINER_NAME" psql -U postgres -d rootines_test -v ON_ERROR_STOP=1 < "$TEST_SQL"
docker exec -i "$CONTAINER_NAME" psql -U postgres -d rootines_test -v ON_ERROR_STOP=1 < "$LEDGER_SQL"
db_psql() { docker exec -i "$CONTAINER_NAME" psql -U postgres -d rootines_test -v ON_ERROR_STOP=1; }
source "$CONCURRENCY_SH"
db_psql < "$LOCKOUT_SQL"
db_psql < "$ROLLBACK_SH"
db_psql < "$ROLLBACK_SQL"

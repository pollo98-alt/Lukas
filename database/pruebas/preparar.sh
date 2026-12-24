#!/usr/bin/env bash
# Base de datos LOCAL y desechable para las pruebas (nunca toca Supabase). Necesita Docker abierto.
# Uso: bash database/pruebas/preparar.sh [nueva|migrada]
#   nueva   : instala schema.sql completo (por defecto)
#   migrada : instala el schema.sql de la versión 0.9.17 y le aplica las migraciones 018 en adelante, como en producción
# Deja la base "lukas_prueba" en 127.0.0.1:55432. Al terminar: docker rm -f lukas-pruebas-pg
set -euo pipefail
cd "$(dirname "$0")/../.."
modo="${1:-nueva}"; c=lukas-pruebas-pg; base="${2:-lukas_prueba}"
if ! docker ps --format '{{.Names}}' | grep -qx "$c"; then
  docker run -d --name "$c" -e POSTGRES_PASSWORD=solo-pruebas-locales -p 127.0.0.1:55432:5432 public.ecr.aws/supabase/postgres:17.12.0.006 >/dev/null
  for _ in $(seq 60); do docker exec "$c" psql -U postgres -h 127.0.0.1 -Atc 'select 1' >/dev/null 2>&1 && break; sleep 1; done
fi
pg() { docker exec -i "$c" psql -q -v ON_ERROR_STOP=1 -U postgres -h 127.0.0.1 "$@"; }
export PGOPTIONS=''
pg -d postgres -c "drop database if exists $base with (force)" -c "create database $base"
# Lo que Supabase trae de fábrica y usa schema.sql
pg -d "$base" >/dev/null <<'SQL'
create schema if not exists extensions; create schema if not exists storage;
create extension if not exists pgcrypto schema extensions;
grant usage on schema extensions to service_role;
create table storage.buckets (id text primary key, name text, public boolean, file_size_limit bigint, allowed_mime_types text[]);
grant usage on schema public to anon, authenticated, service_role;
alter default privileges for role postgres in schema public grant all on tables to anon, authenticated, service_role;
SQL
if [ "$modo" = migrada ]; then
  git show 39b263d:database/schema.sql | pg -d "$base" >/dev/null 2>&1
  for m in database/migraciones/*.sql; do
    n="$(basename "$m" | cut -c1-3)"; [ "$n" -ge 18 ] && pg -d "$base" >/dev/null 2>&1 < "$m" && echo "aplicada $(basename "$m")"
  done
else
  pg -d "$base" >/dev/null 2>&1 < database/schema.sql
fi
# Usuarios ficticios y una contraseña local para el rol del backend
pg -d "$base" >/dev/null <<'SQL'
insert into public.usuarios (id, nombre) values (2, 'ana_prueba'), (3, 'beto_prueba') on conflict do nothing;
select setval(pg_get_serial_sequence('public.usuarios', 'id'), 3);
alter role gastos_api login password 'solo-pruebas-locales';
SQL
echo "Base $base lista ($modo)"

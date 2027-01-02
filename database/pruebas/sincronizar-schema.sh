#!/usr/bin/env bash
# Copia las migraciones 018 a 022 al final de schema.sql (instalación nueva). Uso: bash database/pruebas/sincronizar-schema.sh
set -euo pipefail
cd "$(dirname "$0")/.."
sed -i '/^-- ---------- Privilegios mínimos (igual que migraciones\/018)/,$d' schema.sql
{ printf -- '-- ---------- Privilegios mínimos (igual que migraciones/018) ----------\n'; sed -n '/^revoke truncate/,$p' migraciones/018_privilegios_minimos.sql
  printf '\n-- ---------- Integridad financiera (igual que migraciones/019) ----------\n'; sed -n '/^-- ---------- 1. Columnas/,$p' migraciones/019_integridad_financiera.sql
  printf '\n-- ---------- Eliminar cuentas y retención (igual que migraciones/020) ----------\n'; sed -n '/^-- Borra a una persona/,$p' migraciones/020_cuentas_y_retencion.sql
  printf '\n-- ---------- Transferencia sin nombre (igual que migraciones/021) ----------\n'; sed -n '/^create or replace/,$p' migraciones/021_transferencia_sin_nombre.sql
  printf '\n-- ---------- Entrar con Google (igual que migraciones/022) ----------\n'; sed -n '/^alter table/,$p' migraciones/022_entrar_con_google.sql; } >> schema.sql

-- 009: saldo real y corrección de montos (app 0.9.0)

-- Saldo base: el monto real de tu cuenta en un momento ("desde"). Una sola fila (id = 1).
-- Saldo actual = monto + ingresos − gastos registrados después de "desde".
create table if not exists public.saldo_base (
  id     smallint primary key default 1 check (id = 1),
  monto  numeric(14,2) not null,
  desde  timestamptz not null default now()
);
alter table public.saldo_base enable row level security;

-- Monto que informó el banco, guardado la primera vez que corriges un monto a mano (para no perderlo)
alter table public.transacciones add column if not exists monto_original numeric(14,2);

-- Permisos del backend (rol gastos_api); anon y authenticated siguen sin acceso
revoke all on public.saldo_base from anon, authenticated;
grant select, insert, update on public.saldo_base to gastos_api;
grant select (monto_original), update (monto, monto_original) on public.transacciones to gastos_api;

drop policy if exists api_saldo on public.saldo_base;
create policy api_saldo on public.saldo_base for all to gastos_api using (true) with check (true);

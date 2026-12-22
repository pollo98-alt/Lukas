-- 013: restricciones de integridad en transacciones (los datos existentes ya las cumplen; se verificó antes de aplicar).
-- Evitan que un error en n8n, el backend o la app guarde un movimiento imposible.
alter table public.transacciones drop constraint if exists transacciones_origen_check;
alter table public.transacciones add constraint transacciones_origen_check
  check (origen in ('notificacion', 'gmail', 'comprobante', 'manual'));

alter table public.transacciones drop constraint if exists transacciones_moneda_check;
alter table public.transacciones add constraint transacciones_moneda_check check (moneda in ('CLP', 'USD'));

-- Un movimiento de $0 no existe (antes se permitía monto >= 0)
alter table public.transacciones drop constraint if exists transacciones_monto_positivo;
alter table public.transacciones add constraint transacciones_monto_positivo check (monto > 0);

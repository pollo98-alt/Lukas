-- Aplicada el 2026-11-18: la misma transferencia puede llegar por notificación (app del banco) y por correo.
-- El filtro de duplicados ahora vale para gastos e ingresos (mismo tipo, monto y moneda, < 10 min, otra vía).
create or replace function public.evitar_compra_duplicada()
returns trigger
language plpgsql
set search_path = public
as $$
begin
  if exists (
    select 1 from public.transacciones t
    where t.tipo = new.tipo
      and t.monto = new.monto
      and t.moneda = new.moneda
      and abs(extract(epoch from (t.fecha - new.fecha))) <= 600
      and coalesce(t.app_origen, '') <> coalesce(new.app_origen, '')
  ) then
    return null;  -- mismo movimiento avisado por otra vía: no se inserta
  end if;
  return new;
end;
$$;

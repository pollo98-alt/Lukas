-- Aplicada el 2026-11-18: soporte para Google Wallet sin contar dos veces la misma compra.
alter table public.transacciones add column if not exists app_origen text;
comment on column public.transacciones.app_origen is 'App que generó el aviso (paquete Android) o ''gmail''';

-- Una misma compra puede avisarse dos veces (Google Wallet + app del banco).
-- Si ya existe un gasto con el mismo monto, a menos de 10 minutos y desde OTRA app, se descarta el nuevo.
create or replace function public.evitar_compra_duplicada()
returns trigger
language plpgsql
set search_path = public
as $$
begin
  if new.tipo = 'gasto' and exists (
    select 1 from public.transacciones t
    where t.tipo = 'gasto'
      and t.monto = new.monto
      and t.moneda = new.moneda
      and abs(extract(epoch from (t.fecha - new.fecha))) <= 600
      and coalesce(t.app_origen, '') <> coalesce(new.app_origen, '')
  ) then
    return null;  -- no se inserta
  end if;
  return new;
end;
$$;

drop trigger if exists trg_evitar_compra_duplicada on public.transacciones;
create trigger trg_evitar_compra_duplicada
  before insert on public.transacciones
  for each row execute function public.evitar_compra_duplicada();

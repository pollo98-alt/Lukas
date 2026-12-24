-- Deshace 019 y 020 sin borrar movimientos. ANTES de usarla hay que volver a la versión anterior del backend y de n8n.
-- Los traspasos y devoluciones vuelven al tipo con que llegaron (las devoluciones detectadas quedan como ingreso).
begin;
drop trigger if exists trg_anotar_cambio on public.transacciones;
update public.transacciones set tipo = case when tipo_original in ('gasto', 'ingreso') then tipo_original else 'ingreso' end,
  categoria = case when tipo_original = 'gasto' then 'Transferencias' else 'Ingresos' end
  where tipo in ('traspaso', 'reembolso');
drop function if exists public.registrar_movimiento(jsonb), public.resolver_duplicado(integer, bigint, boolean),
  public.separar_aviso(integer, bigint), public.cambiar_tipo(integer, bigint, text), public.anotar_cambio(),
  public.eliminar_usuario(text, text), public.borrar_textos_antiguos(integer);
create or replace function public.evitar_compra_duplicada()
returns trigger
language plpgsql
security invoker
set search_path = public
as $$
begin
  if exists (
    select 1 from public.transacciones t
    where t.usuario_id = new.usuario_id
      and t.tipo = new.tipo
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

create or replace function public.asignar_categoria()
returns trigger
language plpgsql
set search_path = public
as $$
declare
  v_aprendida text;
begin
  if new.tipo = 'ingreso' then
    new.categoria := 'Ingresos';
  elsif new.tipo = 'pago_tarjeta' then
    new.categoria := 'Pago de tarjeta';
  else
    -- Lo aprendido de tus cambios manda sobre la IA y las reglas (salvo en lo que agregas tú a mano)
    if new.origen is distinct from 'manual' and new.usuario_id is not null then
      v_aprendida := public.categoria_aprendida(new.usuario_id, public.clave_comercio(new.comercio));
    end if;
    if v_aprendida is not null then
      new.categoria := v_aprendida;
    elsif new.categoria is null then
      select r.categoria into new.categoria
      from public.reglas_categoria r
      where new.comercio ilike '%' || r.patron || '%'
      order by r.prioridad, length(r.patron) desc
      limit 1;
      new.categoria := coalesce(new.categoria, 'Otros');
    end if;
  end if;
  return new;
end;
$$;

create or replace function public.recordar_borrado()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
begin
  if old.origen_id is not null and old.origen is distinct from 'manual' then
    insert into public.movimientos_borrados (origen_id, usuario_id) values (old.origen_id, old.usuario_id)
    on conflict (origen_id) do nothing;
  end if;
  return null;
end;
$$;

drop function if exists public.compra_de_reembolso(integer, text, numeric, text, timestamptz), public.comercios_parecidos(text, text);
drop table if exists public.avisos_recibidos, public.cambios_movimiento;
alter table public.transacciones drop constraint if exists transacciones_tipo_check;
alter table public.transacciones add constraint transacciones_tipo_check check (tipo in ('gasto', 'ingreso', 'pago_tarjeta'));
alter table public.transacciones drop column if exists posible_duplicado_de, drop column if exists reembolso_de,
  drop column if exists tipo_original, drop column if exists tipo_manual;
delete from public.categorias where nombre in ('Traspaso propio', 'Devoluciones');
commit;

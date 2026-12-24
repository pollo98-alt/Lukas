-- 017: borrar cualquier movimiento (no solo los manuales) y saber la categoría de un comercio antes de preguntarle a la IA.

-- ---------- 1. Movimientos borrados ----------
-- El correo se relee cada 15 minutos y la app puede reenviar un aviso: sin esta lista, lo que borras volvería a aparecer.
-- Solo se guarda el id del aviso (no el monto ni el comercio). Sin permisos para nadie: la usan solo los triggers.
create table if not exists public.movimientos_borrados (
  origen_id  text primary key,
  usuario_id integer,          -- sin clave foránea: al eliminar un usuario sus movimientos se borran en cascada
  borrado_en timestamptz not null default now()
);
alter table public.movimientos_borrados enable row level security;
revoke all on public.movimientos_borrados from public, anon, authenticated, service_role;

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
drop trigger if exists trg_recordar_borrado on public.transacciones;
create trigger trg_recordar_borrado
  after delete on public.transacciones
  for each row execute function public.recordar_borrado();

create or replace function public.omitir_borrado()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
begin
  if exists (select 1 from public.movimientos_borrados b where b.origen_id = new.origen_id) then
    return null;  -- lo borraste: no vuelve a entrar
  end if;
  return new;
end;
$$;
drop trigger if exists trg_omitir_borrado on public.transacciones;
create trigger trg_omitir_borrado
  before insert on public.transacciones
  for each row execute function public.omitir_borrado();

-- El rol del backend puede borrar movimientos de cualquier origen (el backend siempre filtra por usuario_id)
drop policy if exists api_borra_manual on public.transacciones;
drop policy if exists api_borra_movimientos on public.transacciones;
create policy api_borra_movimientos on public.transacciones for delete to gastos_api using (true);

-- ---------- 2. Categoría que ya se conoce de un comercio ----------
-- La llama n8n (service_role). Orden: lo aprendido de tus cambios, las reglas y la última compra tuya en ese comercio
-- que no quedó en "Otros". Si nada la conoce responde {"categoria": null} y n8n le pregunta a la IA.
create or replace function public.categoria_conocida(p_usuario integer, p_comercio text)
returns json
language sql
stable
security definer
set search_path = public
as $$
  select json_build_object('categoria', coalesce(
    public.categoria_aprendida(p_usuario, public.clave_comercio(p_comercio)),
    (select r.categoria from public.reglas_categoria r
     where p_comercio ilike '%' || r.patron || '%'
     order by r.prioridad, length(r.patron) desc limit 1),
    (select t.categoria from public.transacciones t
     where t.usuario_id = p_usuario and t.tipo = 'gasto' and t.categoria <> 'Otros'
       and t.comercio_clave = public.clave_comercio(p_comercio)
     order by t.categoria_manual desc, t.fecha desc limit 1)));
$$;

revoke all on function public.recordar_borrado(), public.omitir_borrado() from public, anon, authenticated;
revoke all on function public.categoria_conocida(integer, text) from public, anon, authenticated;
grant execute on function public.omitir_borrado() to service_role, gastos_api;
grant execute on function public.recordar_borrado() to gastos_api;
grant execute on function public.categoria_conocida(integer, text) to service_role;

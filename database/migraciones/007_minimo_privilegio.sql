-- 007: mínimo privilegio
--
-- 1. anon y authenticated no usan la base de datos (la app no habla con Supabase directamente):
--    se les quita todo, incluido TRUNCATE, que se salta RLS.
-- 2. Rol gastos_api para el backend (Render), en lugar del usuario postgres: solo lee movimientos
--    y categorías, y cambia la categoría de un movimiento y el presupuesto de una categoría.
--    Se crea SIN contraseña (NOLOGIN); el administrador la asigna a mano (ver README > Seguridad):
--      alter role gastos_api with login password '...';
-- 3. Índices de las claves foráneas (advisor de rendimiento).

-- ---------- 1. Sin permisos para anon / authenticated ----------
revoke all on all tables    in schema public from anon, authenticated;
revoke all on all sequences in schema public from anon, authenticated;
revoke all on all functions in schema public from public, anon, authenticated;
grant execute on function public.asignar_categoria(), public.evitar_compra_duplicada() to service_role;

-- Lo que se cree en el futuro tampoco les da permisos (Supabase se los da por defecto)
alter default privileges for role postgres in schema public revoke all on tables    from anon, authenticated;
alter default privileges for role postgres in schema public revoke all on sequences from anon, authenticated;
alter default privileges for role postgres in schema public revoke all on functions from public, anon, authenticated;

-- ---------- 2. Rol del backend ----------
do $$
begin
  if not exists (select 1 from pg_roles where rolname = 'gastos_api') then
    create role gastos_api nologin noinherit;
  end if;
end
$$;
alter role gastos_api set statement_timeout = '15s';
alter role gastos_api set search_path = public;

grant usage on schema public to gastos_api;
grant select (id, fecha, monto, moneda, comercio, categoria, tarjeta, tipo) on public.transacciones to gastos_api;
grant update (categoria, categoria_manual) on public.transacciones to gastos_api;
grant select (nombre, presupuesto_mensual, es_esencial) on public.categorias to gastos_api;
grant update (presupuesto_mensual) on public.categorias to gastos_api;

-- RLS sigue activo: gastos_api solo ve filas a través de estas políticas.
-- anon y authenticated siguen sin políticas, así que no ven nada (intencional, advisor 0008).
drop policy if exists api_lee_transacciones on public.transacciones;
create policy api_lee_transacciones on public.transacciones for select to gastos_api using (true);
drop policy if exists api_recategoriza on public.transacciones;
create policy api_recategoriza on public.transacciones for update to gastos_api using (true) with check (true);
drop policy if exists api_lee_categorias on public.categorias;
create policy api_lee_categorias on public.categorias for select to gastos_api using (true);
drop policy if exists api_cambia_presupuesto on public.categorias;
create policy api_cambia_presupuesto on public.categorias for update to gastos_api using (true) with check (true);

comment on table public.reglas_categoria is
  'RLS activo sin políticas a propósito: solo service_role (n8n, vía trigger) y postgres acceden.';

-- ---------- 3. Índices de claves foráneas ----------
create index if not exists idx_transacciones_categoria on public.transacciones (categoria);
create index if not exists idx_reglas_categoria_categoria on public.reglas_categoria (categoria);

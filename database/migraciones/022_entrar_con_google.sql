-- 022: entrar a la app con Google (en vez de pegar 3 claves) y autorizar personas por su Gmail.
-- No cambia movimientos ni anula claves existentes. El backend (gastos_api) sigue sin poder leer la tabla usuarios:
-- solo ejecuta estas funciones. Las claves las genera el backend y aquí llega únicamente su hash.
-- Volver atrás: drop function de las 5 funciones; drop index usuarios_correo_unico; alter table usuarios drop column correo, drop column google_sub;

alter table public.usuarios add column if not exists correo text;
alter table public.usuarios add column if not exists google_sub text unique;
alter table public.usuarios drop constraint if exists usuarios_correo_check;
alter table public.usuarios add constraint usuarios_correo_check
  check (correo ~ '^[a-z0-9][a-z0-9.]{0,63}@gmail\.com$');
-- Para Gmail, ana.perez@ y anaperez@ son la misma cuenta
create unique index if not exists usuarios_correo_unico on public.usuarios (replace(split_part(correo, '@', 1), '.', ''));

-- Entra quien ya vinculó esa cuenta de Google, o quien tiene el Gmail autorizado y aún no la vincula.
-- Devuelve 0 filas si no está autorizado. Entrar anula las claves anteriores de esa persona (otro teléfono).
create or replace function public.entrar_con_google(p_correo text, p_sub text, p_api text, p_notificaciones text, p_chat text)
returns table (usuario_id integer, nombre text)
language plpgsql
security definer
set search_path = public
as $$
declare
  v_id integer;
  v_nombre text;
begin
  if coalesce(p_sub, '') = '' then return; end if;
  select u.id, u.nombre into v_id, v_nombre from public.usuarios u where u.google_sub = p_sub for update;
  if v_id is null then
    select u.id, u.nombre into v_id, v_nombre from public.usuarios u
      where u.google_sub is null and p_correo like '%@gmail.com'
        and replace(split_part(u.correo, '@', 1), '.', '') = replace(split_part(p_correo, '@', 1), '.', '')
      for update;
    if v_id is null then return; end if;
    update public.usuarios set google_sub = p_sub where id = v_id;
  end if;
  update public.claves_usuario c set revocada = true where c.usuario_id = v_id and not c.revocada;
  insert into public.claves_usuario (usuario_id, tipo, hash)
    values (v_id, 'api', p_api), (v_id, 'notificaciones', p_notificaciones), (v_id, 'chat', p_chat);
  return query select v_id, v_nombre;
end;
$$;

-- Alguien que ya usa la app con claves une su cuenta de Google. false si ya tenía una.
create or replace function public.vincular_google(p_usuario integer, p_correo text, p_sub text)
returns boolean
language sql
security definer
set search_path = public
as $$
  with u as (update public.usuarios set correo = p_correo, google_sub = p_sub
             where id = p_usuario and google_sub is null and coalesce(p_sub, '') <> '' returning 1)
  select exists (select 1 from u);
$$;

create or replace function public.listar_personas()
returns table (id integer, nombre text, correo text, vinculada boolean, con_acceso boolean)
language sql
stable
security definer
set search_path = public
as $$
  select u.id, u.nombre, u.correo, u.google_sub is not null,
         u.id = 1 or exists (select 1 from public.claves_usuario c where c.usuario_id = u.id and c.tipo = 'api' and not c.revocada)
  from public.usuarios u order by u.id;
$$;

create or replace function public.agregar_persona(p_nombre text, p_correo text)
returns integer
language sql
security definer
set search_path = public
as $$
  insert into public.usuarios (nombre, correo) values (p_nombre, p_correo) returning id;
$$;

-- p_correo null = quitar el acceso (los movimientos quedan). Cambiar el correo de alguien ya vinculado también corta
-- el acceso de la cuenta anterior. La cuenta del dueño no se toca desde aquí.
create or replace function public.cambiar_correo_persona(p_id integer, p_correo text)
returns boolean
language plpgsql
security definer
set search_path = public
as $$
declare
  v_vinculada boolean;
begin
  select google_sub is not null into v_vinculada from public.usuarios where id = p_id and id <> 1 for update;
  if not found then return false; end if;
  if p_correo is null or v_vinculada then
    update public.claves_usuario set revocada = true where usuario_id = p_id and not revocada;
  end if;
  update public.usuarios set correo = p_correo, google_sub = null where id = p_id;
  return true;
end;
$$;

revoke all on function public.entrar_con_google(text, text, text, text, text), public.vincular_google(integer, text, text),
  public.listar_personas(), public.agregar_persona(text, text), public.cambiar_correo_persona(integer, text)
  from public, anon, authenticated, service_role;
grant execute on function public.entrar_con_google(text, text, text, text, text), public.vincular_google(integer, text, text),
  public.listar_personas(), public.agregar_persona(text, text), public.cambiar_correo_persona(integer, text)
  to gastos_api;

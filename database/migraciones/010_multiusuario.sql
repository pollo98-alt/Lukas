-- 010: multiusuario. Cada persona tiene sus movimientos, presupuestos y saldo, y sus propias claves.
-- Todo lo existente queda a nombre del usuario 1 (el dueño). Las claves se guardan SOLO como hash SHA-256.

-- ---------- Usuarios y claves ----------
create table if not exists public.usuarios (
  id         serial primary key,
  nombre     text not null unique check (nombre ~ '^[a-z0-9_]{2,30}$'),
  creado_en  timestamptz not null default now()
);
insert into public.usuarios (id, nombre) values (1, 'usuario1') on conflict (id) do nothing;
select setval(pg_get_serial_sequence('public.usuarios', 'id'), greatest((select max(id) from public.usuarios), 1));

-- tipo: 'api' (backend), 'notificaciones' y 'chat' (webhooks de n8n)
create table if not exists public.claves_usuario (
  id          serial primary key,
  usuario_id  integer not null references public.usuarios(id) on delete cascade,
  tipo        text not null check (tipo in ('api', 'notificaciones', 'chat')),
  hash        text not null unique,
  creada_en   timestamptz not null default now(),
  revocada    boolean not null default false
);
create index if not exists idx_claves_usuario_usuario on public.claves_usuario (usuario_id);

-- ---------- Datos por usuario ----------
alter table public.transacciones add column if not exists usuario_id integer not null default 1 references public.usuarios(id);
create index if not exists idx_transacciones_usuario_fecha on public.transacciones (usuario_id, fecha desc);

create table if not exists public.presupuestos (
  usuario_id  integer not null references public.usuarios(id) on delete cascade,
  categoria   text not null references public.categorias(nombre) on update cascade on delete cascade,
  monto       numeric(14,2) not null check (monto > 0),
  primary key (usuario_id, categoria)
);
create index if not exists idx_presupuestos_categoria on public.presupuestos (categoria);
insert into public.presupuestos (usuario_id, categoria, monto)
  select 1, nombre, presupuesto_mensual from public.categorias where presupuesto_mensual is not null
  on conflict do nothing;

-- saldo_base pasa de "una fila" a "una fila por usuario" (se conserva el saldo existente para el usuario 1)
alter table public.saldo_base add column if not exists usuario_id integer references public.usuarios(id) on delete cascade;
update public.saldo_base set usuario_id = 1 where usuario_id is null;
alter table public.saldo_base alter column usuario_id set not null;
alter table public.saldo_base drop constraint if exists saldo_base_id_check;
alter table public.saldo_base drop constraint if exists saldo_base_pkey;
alter table public.saldo_base drop column if exists id;
alter table public.saldo_base add primary key (usuario_id);

-- Duplicados: solo entre movimientos del MISMO usuario (dos personas pueden pagar lo mismo a la misma hora)
create or replace function public.evitar_compra_duplicada()
returns trigger
language plpgsql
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

-- ---------- Funciones ----------
-- n8n: ¿de quién es este token? (la llama con la secret key; nadie más puede ejecutarla)
-- Devuelve {"usuario_id": N} o {"usuario_id": null}
create or replace function public.usuario_por_token(p_token text, p_tipo text)
returns json
language sql
stable
security definer
set search_path = public, extensions
as $$
  select json_build_object('usuario_id', (
    select c.usuario_id from public.claves_usuario c
    where c.hash = encode(extensions.digest(coalesce(p_token, ''), 'sha256'), 'hex')
      and c.tipo = p_tipo and not c.revocada
    limit 1));
$$;

-- Para el administrador, desde el SQL Editor: crea (o renueva) las 3 claves de una persona y las muestra UNA vez.
-- Las anteriores de esa persona quedan revocadas. Ej: select * from public.crear_claves_usuario('companero');
create or replace function public.crear_claves_usuario(p_nombre text)
returns table (tipo text, clave text)
language plpgsql
security definer
set search_path = public, extensions
as $$
declare
  v_usuario integer;
  v_tipo text;
  v_clave text;
begin
  insert into public.usuarios (nombre) values (p_nombre) on conflict (nombre) do nothing;
  select id into v_usuario from public.usuarios where nombre = p_nombre;
  update public.claves_usuario set revocada = true where usuario_id = v_usuario and not revocada;
  foreach v_tipo in array array['api', 'notificaciones', 'chat'] loop
    v_clave := encode(extensions.gen_random_bytes(32), 'hex');
    insert into public.claves_usuario (usuario_id, tipo, hash)
      values (v_usuario, v_tipo, encode(extensions.digest(v_clave, 'sha256'), 'hex'));
    tipo := v_tipo; clave := v_clave;
    return next;
  end loop;
end;
$$;

-- ---------- Permisos (mínimo privilegio) ----------
alter table public.usuarios enable row level security;
alter table public.claves_usuario enable row level security;
alter table public.presupuestos enable row level security;
revoke all on public.usuarios, public.claves_usuario, public.presupuestos from anon, authenticated;
revoke all on function public.usuario_por_token(text, text) from public, anon, authenticated;
revoke all on function public.crear_claves_usuario(text) from public, anon, authenticated, service_role;
grant execute on function public.usuario_por_token(text, text) to service_role;

-- Backend (gastos_api): identifica al usuario por el hash de su API key y solo toca sus propios datos
grant select (usuario_id, tipo, hash, revocada) on public.claves_usuario to gastos_api;
grant select (usuario_id) on public.transacciones to gastos_api;
grant select, insert, update, delete on public.presupuestos to gastos_api;
drop policy if exists api_claves on public.claves_usuario;
create policy api_claves on public.claves_usuario for select to gastos_api using (true);
drop policy if exists api_presupuestos on public.presupuestos;
create policy api_presupuestos on public.presupuestos for all to gastos_api using (true) with check (true);
-- n8n (service_role) ya tiene select/insert sobre transacciones a nivel de tabla: incluye usuario_id.

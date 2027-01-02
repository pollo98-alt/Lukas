-- =====================================================================
-- Esquema Supabase - Seguimiento de Gastos
-- Ejecutar en: Supabase > SQL Editor > New query > Run
-- =====================================================================

-- ---------- Categorías ----------
create table if not exists public.categorias (
  nombre               text primary key,
  presupuesto_mensual  numeric(14,0),            -- opcional, en CLP
  es_esencial          boolean not null default false
);

insert into public.categorias (nombre, es_esencial) values
  ('Supermercado',      true),
  ('Salud',             true),
  ('Servicios básicos', true),
  ('Educación',         true),
  ('Transporte',        true),
  ('Comida y delivery', false),
  ('Suscripciones',     false),
  ('Compras y retail',  false),
  ('Entretenimiento',   false),
  ('Viajes',            false),
  ('Otros',             false)
on conflict (nombre) do nothing;

-- ---------- Reglas de categorización (palabra clave -> categoría) ----------
-- prioridad: número menor gana (ej. "uber eats" antes que "uber")
create table if not exists public.reglas_categoria (
  id         bigserial primary key,
  patron     text not null unique,
  categoria  text not null references public.categorias(nombre) on update cascade,
  prioridad  int  not null default 100
);

insert into public.reglas_categoria (patron, categoria, prioridad) values
  -- Comida y delivery
  ('uber eats','Comida y delivery',10), ('rappi','Comida y delivery',100), ('pedidosya','Comida y delivery',100),
  ('mcdonald','Comida y delivery',100), ('burger king','Comida y delivery',100), ('starbucks','Comida y delivery',100),
  ('domino','Comida y delivery',100), ('telepizza','Comida y delivery',100), ('juan maestro','Comida y delivery',100),
  ('doggis','Comida y delivery',100), ('kfc','Comida y delivery',100), ('papa john','Comida y delivery',100),
  ('subway','Comida y delivery',100), ('dunkin','Comida y delivery',100), ('restaurant','Comida y delivery',100),
  ('sushi','Comida y delivery',100), ('cafe','Comida y delivery',150),
  -- Supermercado
  ('lider','Supermercado',100), ('jumbo','Supermercado',100), ('unimarc','Supermercado',100),
  ('santa isabel','Supermercado',100), ('tottus','Supermercado',100), ('acuenta','Supermercado',100),
  ('mayorista 10','Supermercado',100), ('oxxo','Supermercado',100), ('ok market','Supermercado',100),
  -- Transporte
  ('uber','Transporte',50), ('didi','Transporte',100), ('cabify','Transporte',100), ('copec','Transporte',100),
  ('shell','Transporte',100), ('aramco','Transporte',100), ('petrobras','Transporte',100),
  ('metro de santiago','Transporte',100), ('tarjeta bip','Transporte',100), ('autopista','Transporte',100),
  ('estacionamiento','Transporte',100),
  -- Suscripciones
  ('netflix','Suscripciones',100), ('spotify','Suscripciones',100), ('disney','Suscripciones',100),
  ('hbo','Suscripciones',100), ('prime video','Suscripciones',100), ('youtube','Suscripciones',100),
  ('apple.com','Suscripciones',100), ('google','Suscripciones',120), ('openai','Suscripciones',100),
  ('chatgpt','Suscripciones',100), ('anthropic','Suscripciones',100), ('crunchyroll','Suscripciones',100),
  ('paramount','Suscripciones',100), ('microsoft','Suscripciones',100), ('smart fit','Suscripciones',100),
  -- Compras y retail
  ('falabella','Compras y retail',100), ('sodimac','Compras y retail',100), ('homecenter','Compras y retail',100),
  ('paris','Compras y retail',100), ('ripley','Compras y retail',100), ('mercadolibre','Compras y retail',100),
  ('mercado libre','Compras y retail',100), ('aliexpress','Compras y retail',100), ('temu.com','Compras y retail',100),
  ('shein','Compras y retail',100), ('amazon','Compras y retail',110), ('h&m','Compras y retail',100),
  ('zara','Compras y retail',100), ('pc factory','Compras y retail',100),
  -- Salud
  ('cruz verde','Salud',100), ('salcobrand','Salud',100), ('ahumada','Salud',100), ('farmacia','Salud',100),
  ('clinica','Salud',100), ('isapre','Salud',100),
  -- Servicios básicos
  ('enel','Servicios básicos',100), ('aguas andinas','Servicios básicos',100), ('metrogas','Servicios básicos',10),
  ('entel','Servicios básicos',100), ('movistar','Servicios básicos',100), ('wom','Servicios básicos',100),
  ('claro','Servicios básicos',100), ('vtr','Servicios básicos',100), ('mundo pacifico','Servicios básicos',100),
  -- Entretenimiento
  ('cinemark','Entretenimiento',100), ('cinepolis','Entretenimiento',100), ('steam','Entretenimiento',100),
  ('playstation','Entretenimiento',100), ('nintendo','Entretenimiento',100), ('xbox','Entretenimiento',100),
  ('ticketmaster','Entretenimiento',100), ('puntoticket','Entretenimiento',100),
  -- Viajes
  ('latam','Viajes',100), ('sky airline','Viajes',100), ('jetsmart','Viajes',100), ('booking','Viajes',100),
  ('airbnb','Viajes',100), ('turbus','Viajes',100), ('pullman','Viajes',100)
on conflict (patron) do nothing;

-- ---------- Transacciones (las inserta n8n: notificaciones de la app o correos) ----------
create table if not exists public.transacciones (
  id                    bigserial primary key,
  origen_id             text unique,                 -- id de la notificación o del correo: evita duplicados
  origen                text not null default 'notificacion',  -- 'notificacion' (app) o 'gmail'
  tipo                  text not null default 'gasto' check (tipo in ('gasto', 'ingreso', 'pago_tarjeta')),  -- pago_tarjeta: no suma como gasto
  app_origen            text,                        -- paquete Android que avisó, o 'gmail'
  fecha                 timestamptz not null,
  monto                 numeric(14,2) not null check (monto >= 0),
  moneda                text not null default 'CLP',
  comercio              text not null,               -- comercio (gasto) o quien transfirió (ingreso)
  categoria             text references public.categorias(nombre) on update cascade,
  categoria_manual      boolean not null default false,
  tarjeta               text,                        -- últimos 4 dígitos
  banco                 text not null default 'Banco Falabella',
  descripcion_original  text,
  creado_en             timestamptz not null default now()
);

create index if not exists idx_transacciones_fecha on public.transacciones (fecha desc);
create index if not exists idx_transacciones_tipo_fecha on public.transacciones (tipo, fecha desc);

-- Categoría para el dinero recibido (fuera de la lista de categorías de gasto)
insert into public.categorias (nombre, es_esencial) values ('Ingresos', false) on conflict (nombre) do nothing;
-- Transferencias que tú envías (comprobante compartido con la app)
insert into public.categorias (nombre, es_esencial) values ('Transferencias', false) on conflict (nombre) do nothing;
-- Pago de la tarjeta de crédito (tipo 'pago_tarjeta'): sus compras ya cuentan como gasto
insert into public.categorias (nombre, es_esencial) values ('Pago de tarjeta', false) on conflict (nombre) do nothing;

-- ---------- Categorización automática al insertar ----------
create or replace function public.asignar_categoria()
returns trigger
language plpgsql
set search_path = public
as $$
begin
  if new.tipo = 'ingreso' then
    new.categoria := 'Ingresos';
  elsif new.tipo = 'pago_tarjeta' then
    new.categoria := 'Pago de tarjeta';
  elsif new.categoria is null then
    select r.categoria into new.categoria
    from public.reglas_categoria r
    where new.comercio ilike '%' || r.patron || '%'
    order by r.prioridad, length(r.patron) desc
    limit 1;

    new.categoria := coalesce(new.categoria, 'Otros');
  end if;
  return new;
end;
$$;

drop trigger if exists trg_asignar_categoria on public.transacciones;
create trigger trg_asignar_categoria
  before insert on public.transacciones
  for each row execute function public.asignar_categoria();

-- ---------- Evitar duplicados (Wallet + banco, o notificación + correo) ----------
-- Una misma compra puede avisarse dos veces (Google Wallet + app del banco).
-- Si ya existe un gasto con el mismo monto, a menos de 10 minutos y desde OTRA app, se descarta el nuevo.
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
    return null;  -- no se inserta
  end if;
  return new;
end;
$$;

drop trigger if exists trg_evitar_compra_duplicada on public.transacciones;
create trigger trg_evitar_compra_duplicada
  before insert on public.transacciones
  for each row execute function public.evitar_compra_duplicada();

-- ---------- Seguridad ----------
-- RLS activado SIN políticas: la clave pública (anon) no puede leer nada.
-- Solo acceden el backend (rol gastos_api, con políticas propias) y n8n (clave service_role / secret).
alter table public.categorias       enable row level security;
alter table public.reglas_categoria enable row level security;
alter table public.transacciones    enable row level security;

-- Permisos para la secret key (service_role) que usa n8n. Solo este rol: anon no tiene acceso.
grant usage on schema public to service_role;
grant select, insert, update on public.transacciones to service_role;
grant usage, select on sequence public.transacciones_id_seq to service_role;
grant select on public.categorias, public.reglas_categoria to service_role;

-- ---------- Mínimo privilegio (igual que migraciones/007_minimo_privilegio.sql) ----------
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

-- ---------- Saldo real y corrección de montos (igual que migraciones/009) ----------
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

-- ---------- Multiusuario (igual que migraciones/010) ----------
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

-- ---------- El asistente de IA lee el saldo (igual que migraciones/011) ----------
-- n8n (service_role) solo LEE el saldo base, siempre filtrando por usuario_id; el saldo lo cambia solo el backend.
grant select on public.saldo_base to service_role;

-- ---------- Movimientos agregados a mano (igual que migraciones/012) ----------
-- El backend puede agregar y borrar SOLO movimientos con origen 'manual'.
grant insert (usuario_id, origen_id, origen, tipo, app_origen, fecha, monto, moneda,
              comercio, categoria, categoria_manual, banco, descripcion_original) on public.transacciones to gastos_api;
grant select (origen, app_origen) on public.transacciones to gastos_api;
grant delete on public.transacciones to gastos_api;
grant usage, select on sequence public.transacciones_id_seq to gastos_api;
drop policy if exists api_agrega_manual on public.transacciones;
create policy api_agrega_manual on public.transacciones for insert to gastos_api with check (origen = 'manual');
drop policy if exists api_borra_manual on public.transacciones;
create policy api_borra_manual on public.transacciones for delete to gastos_api using (origen = 'manual');

-- ---------- Restricciones de integridad (igual que migraciones/013) ----------
alter table public.transacciones drop constraint if exists transacciones_origen_check;
alter table public.transacciones add constraint transacciones_origen_check
  check (origen in ('notificacion', 'gmail', 'comprobante', 'manual'));
alter table public.transacciones drop constraint if exists transacciones_moneda_check;
alter table public.transacciones add constraint transacciones_moneda_check check (moneda in ('CLP', 'USD'));
alter table public.transacciones drop constraint if exists transacciones_monto_positivo;
alter table public.transacciones add constraint transacciones_monto_positivo check (monto > 0);

-- ---------- Actualizaciones de la app (igual que migraciones/015) ----------
create table if not exists public.version_app (
  id            smallint primary key default 1 check (id = 1),
  version_code  integer not null check (version_code > 0),
  version_name  text not null check (length(version_name) between 1 and 20),
  url           text not null check (url ~ '^https://[a-z0-9]+\.supabase\.co/storage/v1/object/public/app/[A-Za-z0-9._-]+\.apk$'),
  sha256        text not null check (sha256 ~ '^[0-9a-f]{64}$'),
  notas         text check (length(notas) <= 500),
  publicada     timestamptz not null default now()
);
alter table public.version_app enable row level security;
revoke all on public.version_app from anon, authenticated;
grant select on public.version_app to gastos_api;
drop policy if exists api_lee_version on public.version_app;
create policy api_lee_version on public.version_app for select to gastos_api using (true);

-- Bucket público solo para APK (la URL exacta descarga; sin políticas de listado)
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values ('app', 'app', true, 62914560, array['application/vnd.android.package-archive'])
on conflict (id) do update set public = true, file_size_limit = excluded.file_size_limit,
  allowed_mime_types = excluded.allowed_mime_types;

-- ---------- Categorías aprendidas de tus cambios (igual que migraciones/016) ----------
create or replace function public.clave_comercio(c text)
returns text
language sql
immutable
parallel safe
set search_path = ''
as $$
  select nullif(btrim(regexp_replace(
    regexp_replace(translate(lower(coalesce(c, '')), 'áéíóúüñ', 'aeiouun'), '^\s*(paypal|payu)\s*\*?\s*', ''),
    '[^a-z]+', ' ', 'g')), '')
$$;

alter table public.transacciones
  add column if not exists comercio_clave text generated always as (public.clave_comercio(comercio)) stored;
create index if not exists idx_transacciones_aprendidas
  on public.transacciones (usuario_id, comercio_clave, fecha desc) where categoria_manual;

-- Categoría aprendida para (usuario, comercio): la de sus 2 últimos cambios manuales si coinciden; si no, null.
-- SECURITY DEFINER: la usa el trigger (n8n inserta con service_role) y el backend, sin darles más permisos.
create or replace function public.categoria_aprendida(p_usuario integer, p_clave text)
returns text
language sql
stable
security definer
set search_path = public
as $$
  select case when count(*) = 2 and count(distinct categoria) = 1 then min(categoria) end
  from (
    select categoria from public.transacciones
    where usuario_id = p_usuario and comercio_clave = p_clave and categoria_manual and tipo = 'gasto'
    order by fecha desc, id desc
    limit 2
  ) ultimos
$$;

-- Después de un cambio manual: si ya aprendió, corrige las otras compras de ese comercio que el usuario no tocó.
-- Devuelve la categoría aprendida (o null) y cuántas compras corrigió.
create or replace function public.aprender_categoria(p_usuario integer, p_id bigint)
returns table (aprendida text, corregidas integer)
language plpgsql
security definer
set search_path = public
as $$
declare
  v_clave text;
  v_cat   text;
  v_n     integer := 0;
begin
  select t.comercio_clave into v_clave from public.transacciones t
  where t.id = p_id and t.usuario_id = p_usuario and t.tipo = 'gasto';
  if v_clave is null then return query select null::text, 0; return; end if;
  v_cat := public.categoria_aprendida(p_usuario, v_clave);
  if v_cat is not null then
    update public.transacciones t set categoria = v_cat
    where t.usuario_id = p_usuario and t.comercio_clave = v_clave and t.tipo = 'gasto'
      and not t.categoria_manual and t.categoria is distinct from v_cat;
    get diagnostics v_n = row_count;
  end if;
  return query select v_cat, v_n;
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

revoke all on function public.categoria_aprendida(integer, text) from public, anon, authenticated;
revoke all on function public.aprender_categoria(integer, bigint) from public, anon, authenticated;
grant execute on function public.categoria_aprendida(integer, text) to service_role, gastos_api;
grant execute on function public.aprender_categoria(integer, bigint) to gastos_api;

-- ---------- Borrar movimientos y categoría conocida (igual que migraciones/017) ----------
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

-- ---------- Privilegios mínimos (igual que migraciones/018) ----------
revoke truncate, references, trigger, update, delete on
  public.categorias, public.claves_usuario, public.presupuestos, public.reglas_categoria, public.saldo_base,
  public.transacciones, public.usuarios, public.version_app, public.movimientos_borrados
  from service_role;

-- Desde el multiusuario (010) los presupuestos viven en su propia tabla: el backend ya no escribe en categorias
drop policy if exists api_cambia_presupuesto on public.categorias;
revoke update on public.categorias from gastos_api;
revoke update (presupuesto_mensual) on public.categorias from gastos_api;

-- El backend usa 3 conexiones; 10 deja margen para un despliegue (la versión nueva y la vieja a la vez)
alter role gastos_api connection limit 10;

-- Lo que se cree en el futuro tampoco llega con permisos de más para n8n
alter default privileges for role postgres in schema public
  revoke truncate, references, trigger, update, delete on tables from service_role;

-- ---------- Integridad financiera (igual que migraciones/019) ----------
-- ---------- 1. Columnas y tablas ----------
alter table public.transacciones
  add column if not exists posible_duplicado_de bigint references public.transacciones(id) on delete set null,
  add column if not exists reembolso_de bigint references public.transacciones(id) on delete set null,
  add column if not exists tipo_original text,                              -- cómo llegó, si después se cambió el tipo
  add column if not exists tipo_manual boolean not null default false;      -- lo cambiaste tú
create index if not exists idx_transacciones_reembolso on public.transacciones (reembolso_de) where reembolso_de is not null;
create index if not exists idx_transacciones_posible on public.transacciones (posible_duplicado_de) where posible_duplicado_de is not null;
create index if not exists idx_transacciones_monto on public.transacciones (usuario_id, monto, fecha);

-- traspaso: entre cuentas tuyas (no es ingreso ni gasto). reembolso: vuelve la plata de una compra (no es ingreso)
alter table public.transacciones drop constraint if exists transacciones_tipo_check;
alter table public.transacciones add constraint transacciones_tipo_check
  check (tipo in ('gasto', 'ingreso', 'pago_tarjeta', 'traspaso', 'reembolso'));
insert into public.categorias (nombre, es_esencial) values ('Traspaso propio', false), ('Devoluciones', false)
  on conflict (nombre) do nothing;

-- Todo aviso que llega deja una fila aquí, también los que se unen a otro: antes desaparecían sin rastro.
-- estado: guardado | posible_duplicado | unido | distinto (dijiste que son dos) | borrado | sin_compra (anulación de algo no registrado)
create table if not exists public.avisos_recibidos (
  id              bigserial primary key,
  usuario_id      integer not null references public.usuarios(id) on delete cascade,
  origen_id       text not null unique,
  transaccion_id  bigint,          -- sin clave foránea: el aviso se anota antes que el movimiento
  estado          text not null check (estado in ('guardado','posible_duplicado','unido','distinto','borrado','sin_compra')),
  datos           jsonb,           -- lo necesario para volver a separarlo; se vacía si borras el movimiento
  app_origen      text,
  recibido_en     timestamptz not null default now()
);
create index if not exists idx_avisos_transaccion on public.avisos_recibidos (transaccion_id);
create index if not exists idx_avisos_usuario on public.avisos_recibidos (usuario_id);

-- Historial de correcciones (monto, categoría y tipo). Se va junto con el movimiento si lo borras.
create table if not exists public.cambios_movimiento (
  id              bigserial primary key,
  transaccion_id  bigint not null references public.transacciones(id) on delete cascade,
  campo           text not null,
  antes           text,
  despues         text,
  cambiado_en     timestamptz not null default now()
);
create index if not exists idx_cambios_transaccion on public.cambios_movimiento (transaccion_id);

alter table public.avisos_recibidos enable row level security;
alter table public.cambios_movimiento enable row level security;
-- Nadie entra directo: solo las funciones de abajo. El backend puede contar avisos unidos (sin ver su contenido)
revoke all on public.avisos_recibidos, public.cambios_movimiento from public, anon, authenticated, service_role, gastos_api;
revoke all on sequence public.avisos_recibidos_id_seq, public.cambios_movimiento_id_seq from public, anon, authenticated, service_role, gastos_api;
grant select (usuario_id, transaccion_id, estado, app_origen) on public.avisos_recibidos to gastos_api;
drop policy if exists api_lee_avisos on public.avisos_recibidos;
create policy api_lee_avisos on public.avisos_recibidos for select to gastos_api using (true);
grant select (posible_duplicado_de, reembolso_de, tipo_original) on public.transacciones to gastos_api;

-- ---------- 2. ¿Dos nombres son el mismo comercio? ----------
-- Wallet dice "Lider Express" y el banco "LIDER EXPRESS MAIPU CHL" o "MERPAGO*LIDER". Ante la duda: false (se pregunta).
create or replace function public.comercios_parecidos(a text, b text)
returns boolean
language plpgsql
immutable
set search_path = public
as $$
declare
  ka text := public.clave_comercio(regexp_replace(coalesce(a, ''), '^\s*(merpago|mercado\s?pago|mercpago|sumup|tuu|dp|webpay|flow|khipu|getnet|transbank)\s*[*-]\s*', '', 'i'));
  kb text := public.clave_comercio(regexp_replace(coalesce(b, ''), '^\s*(merpago|mercado\s?pago|mercpago|sumup|tuu|dp|webpay|flow|khipu|getnet|transbank)\s*[*-]\s*', '', 'i'));
  pa text;
  pb text;
  -- Palabras que comparten muchos comercios distintos: no prueban nada por sí solas
  comunes constant text[] := array['comercial','sociedad','restaurant','restaurante','farmacia','supermercado','minimarket','almacen',
    'botilleria','panaderia','carniceria','cafe','cafeteria','bar','tienda','hotel','clinica','centro','servicio','servicios','empresa',
    'inversiones','transferencia','compra','pago','retiro','santa','santo','san','los','las','del','the','casa','plaza','parque','mall',
    'santiago','chile','desconocido','distribuidora','importadora','estacion','estacionamiento','enviada','recibida','google','apple','amazon'];
begin
  if ka is null or kb is null then return false; end if;
  if ka = kb then return true; end if;
  if length(ka) >= 4 and not ka = any(comunes) and (' ' || kb || ' ') like ('% ' || ka || ' %') then return true; end if;
  if length(kb) >= 4 and not kb = any(comunes) and (' ' || ka || ' ') like ('% ' || kb || ' %') then return true; end if;
  pa := split_part(ka, ' ', 1);
  pb := split_part(kb, ' ', 1);
  return length(pa) >= 4 and pa = pb and not pa = any(comunes);
end;
$$;

-- ---------- 3. Compra a la que corresponde una devolución ----------
-- Misma persona, moneda y comercio, hasta 120 días antes, y con saldo por devolver. Prefiere el monto exacto y la más reciente.
create or replace function public.compra_de_reembolso(p_usuario integer, p_comercio text, p_monto numeric, p_moneda text, p_fecha timestamptz)
returns bigint
language sql
stable
set search_path = public
as $$
  select t.id from public.transacciones t
  where t.usuario_id = p_usuario and t.tipo = 'gasto' and t.moneda = p_moneda
    and t.fecha between p_fecha - interval '120 days' and p_fecha + interval '10 minutes'
    and t.monto - coalesce((select sum(r.monto) from public.transacciones r where r.reembolso_de = t.id), 0) >= p_monto
    and public.comercios_parecidos(t.comercio, p_comercio)
  order by (t.monto = p_monto) desc, t.fecha desc, t.id desc
  limit 1
$$;

-- ---------- 4. Categoría y tipo al insertar ----------
-- Igual que en 016, más: traspasos, devoluciones y lo que aprendió de "es un traspaso entre mis cuentas"
create or replace function public.asignar_categoria()
returns trigger
language plpgsql
set search_path = public
as $$
declare
  v_aprendida text;
  v_tipo      text;
begin
  -- Si el último movimiento que clasificaste a mano con ese nombre es un traspaso, los siguientes también lo son
  if new.origen is distinct from 'manual' and new.usuario_id is not null
     and (new.tipo = 'ingreso' or (new.tipo = 'gasto' and new.categoria = 'Transferencias'))
     and public.clave_comercio(new.comercio) not in ('transferencia recibida', 'transferencia enviada') then
    select t.tipo into v_tipo from public.transacciones t
    where t.usuario_id = new.usuario_id and t.comercio_clave = public.clave_comercio(new.comercio) and t.tipo_manual
    order by t.fecha desc, t.id desc limit 1;
    if v_tipo = 'traspaso' then
      new.tipo_original := new.tipo;
      new.tipo := 'traspaso';
    end if;
  end if;

  if new.tipo = 'ingreso' then
    new.categoria := 'Ingresos';
  elsif new.tipo = 'pago_tarjeta' then
    new.categoria := 'Pago de tarjeta';
  elsif new.tipo = 'traspaso' then
    new.categoria := 'Traspaso propio';
  elsif new.tipo = 'reembolso' then
    new.categoria := 'Devoluciones';
  else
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

-- ---------- 5. Duplicados ----------
-- Antes: mismo monto, otra app y menos de 10 minutos = se descartaba en silencio, aunque fuera otra compra.
-- Ahora: se une solo si además el comercio coincide. Si hay duda se GUARDA marcado y la app pregunta.
create or replace function public.evitar_compra_duplicada()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
declare
  v_otro    record;
  v_estado  text := 'guardado';
  v_id      bigint;
  v_datos   jsonb;
begin
  if new.usuario_id is null then return new; end if;
  -- Un aviso a la vez por persona: si Wallet y el banco llegan juntos, el segundo espera y ve al primero
  perform pg_advisory_xact_lock(7301, new.usuario_id);

  if new.origen_id is null then new.origen_id := 'sin-id:' || gen_random_uuid(); end if;
  -- El mismo aviso otra vez (la app reintenta, el correo se relee): ya se decidió, no cambia nada
  if exists (select 1 from public.avisos_recibidos where origen_id = new.origen_id)
     or exists (select 1 from public.transacciones where origen_id = new.origen_id)
     or exists (select 1 from public.movimientos_borrados where origen_id = new.origen_id) then
    return null;
  end if;

  -- "En realidad eran dos" (separar_aviso): se crea aparte sin volver a comparar
  if coalesce(current_setting('lukas.separar', true), '') = 'si' then
    v_estado := 'distinto';
  else
  -- Un movimiento que ya absorbió un aviso de ESTA app no puede absorber otro: son dos compras iguales
  select t.id, abs(extract(epoch from (t.fecha - new.fecha))) as segundos,
         public.comercios_parecidos(t.comercio, new.comercio) as parecido
    into v_otro
  from public.transacciones t
  where t.usuario_id = new.usuario_id
    and coalesce(t.tipo_original, t.tipo) = coalesce(new.tipo_original, new.tipo)
    and t.monto = new.monto and t.moneda = new.moneda
    and t.fecha between new.fecha - interval '60 minutes' and new.fecha + interval '60 minutes'
    and coalesce(t.app_origen, '') <> coalesce(new.app_origen, '')
    and not exists (select 1 from public.avisos_recibidos a
                    where a.transaccion_id = t.id and a.estado = 'unido' and coalesce(a.app_origen, '') = coalesce(new.app_origen, ''))
    and not exists (select 1 from public.transacciones p where p.posible_duplicado_de = t.id
                    and coalesce(p.app_origen, '') = coalesce(new.app_origen, ''))
  order by (abs(extract(epoch from (t.fecha - new.fecha))) <= 600) desc,
           public.comercios_parecidos(t.comercio, new.comercio) desc,
           abs(extract(epoch from (t.fecha - new.fecha))), t.id
  limit 1;

  if v_otro.id is not null then
    -- Lo agregado a mano que ya estaba: la app responde "ya estaba registrado" (no es un aviso, no se anota)
    if v_otro.segundos <= 600 and v_otro.parecido and new.origen = 'manual' then return null; end if;
    if v_otro.segundos <= 600 and v_otro.parecido then
      v_estado := 'unido';
    elsif v_otro.segundos <= 600 or v_otro.parecido then
      v_estado := 'posible_duplicado';
      new.posible_duplicado_de := v_otro.id;
    end if;
  end if;
  end if;

  if new.tipo = 'reembolso' and v_estado <> 'unido' then
    new.reembolso_de := public.compra_de_reembolso(new.usuario_id, new.comercio, new.monto, new.moneda, new.fecha);
  end if;

  v_id := new.id;
  if v_estado = 'unido' then v_id := v_otro.id; end if;
  v_datos := jsonb_build_object('origen', new.origen, 'tipo', new.tipo, 'fecha', new.fecha, 'monto', new.monto, 'moneda', new.moneda,
    'comercio', new.comercio, 'categoria', new.categoria, 'tarjeta', new.tarjeta, 'banco', new.banco);
  insert into public.avisos_recibidos (usuario_id, origen_id, transaccion_id, estado, datos, app_origen)
    values (new.usuario_id, new.origen_id, v_id, v_estado, v_datos, new.app_origen);
  if v_estado = 'unido' then return null; end if;
  return new;
end;
$$;

-- ---------- 6. Guardar desde n8n con respuesta real ----------
-- Devuelve {"estado", "id", "tipo", "categoria", "posible_duplicado"}. Repetir la llamada con el mismo origen_id da lo mismo.
create or replace function public.registrar_movimiento(p_fila jsonb)
returns json
language plpgsql
security definer
set search_path = public
as $$
declare
  v_usuario integer := (p_fila->>'usuario_id')::integer;
  v_origen  text := p_fila->>'origen_id';
  v_nuevo   bigint;
  v_aviso   public.avisos_recibidos;
  v_t       public.transacciones;
begin
  if v_usuario is null or coalesce(v_origen, '') = '' then raise exception 'Falta usuario_id u origen_id'; end if;

  -- Una compra anulada que nunca se registró no es plata que vuelve: se anota y no suma nada
  if coalesce((p_fila->>'anulacion')::boolean, false) then
    perform pg_advisory_xact_lock(7301, v_usuario);
    if not exists (select 1 from public.avisos_recibidos where origen_id = v_origen)
       and public.compra_de_reembolso(v_usuario, p_fila->>'comercio', (p_fila->>'monto')::numeric,
             coalesce(p_fila->>'moneda', 'CLP'), (p_fila->>'fecha')::timestamptz) is null then
      insert into public.avisos_recibidos (usuario_id, origen_id, estado, app_origen)
        values (v_usuario, v_origen, 'sin_compra', p_fila->>'app_origen');
    end if;
  end if;

  insert into public.transacciones (usuario_id, origen_id, origen, tipo, app_origen, fecha, monto, moneda, comercio, categoria,
                                    tarjeta, banco, descripcion_original)
  values (v_usuario, v_origen, coalesce(p_fila->>'origen', 'notificacion'), coalesce(p_fila->>'tipo', 'gasto'), p_fila->>'app_origen',
          (p_fila->>'fecha')::timestamptz, (p_fila->>'monto')::numeric, coalesce(p_fila->>'moneda', 'CLP'), p_fila->>'comercio',
          p_fila->>'categoria', p_fila->>'tarjeta', coalesce(p_fila->>'banco', 'Banco Falabella'), p_fila->>'descripcion_original')
  on conflict (origen_id) do nothing
  returning id into v_nuevo;

  select * into v_aviso from public.avisos_recibidos where origen_id = v_origen and usuario_id = v_usuario;
  select * into v_t from public.transacciones
    where usuario_id = v_usuario and id = coalesce(v_nuevo, v_aviso.transaccion_id,
      (select x.id from public.transacciones x where x.origen_id = v_origen and x.usuario_id = v_usuario));
  return json_build_object(
    'estado', coalesce(v_aviso.estado, case when v_t.id is not null then 'guardado' else 'borrado' end),
    'nuevo', v_nuevo is not null,
    'id', v_t.id, 'tipo', v_t.tipo, 'categoria', v_t.categoria, 'comercio', v_t.comercio,
    'compra_devuelta', (select c.comercio from public.transacciones c where c.id = v_t.reembolso_de));
end;
$$;

-- ---------- 7. Lo que decides en la app ----------
-- "¿Es la misma compra?"  Sí: queda una sola y el aviso se anota como unido.  No: las dos quedan y no se vuelve a preguntar.
create or replace function public.resolver_duplicado(p_usuario integer, p_id bigint, p_misma boolean)
returns boolean
language plpgsql
security definer
set search_path = public
as $$
declare
  v_t public.transacciones;
begin
  perform pg_advisory_xact_lock(7301, p_usuario);
  select * into v_t from public.transacciones where id = p_id and usuario_id = p_usuario and posible_duplicado_de is not null;
  if v_t.id is null then return false; end if;
  if p_misma then
    update public.avisos_recibidos set estado = 'unido', transaccion_id = v_t.posible_duplicado_de
      where usuario_id = p_usuario and transaccion_id = p_id;
    update public.transacciones set reembolso_de = v_t.posible_duplicado_de where reembolso_de = p_id;
    delete from public.transacciones where id = p_id;
  else
    update public.transacciones set posible_duplicado_de = null where id = p_id;
    update public.avisos_recibidos set estado = 'distinto' where usuario_id = p_usuario and transaccion_id = p_id and estado = 'posible_duplicado';
  end if;
  return true;
end;
$$;

-- "En realidad eran dos": vuelve a crear el movimiento del último aviso que se unió a este
create or replace function public.separar_aviso(p_usuario integer, p_id bigint)
returns bigint
language plpgsql
security definer
set search_path = public
as $$
declare
  v_a  public.avisos_recibidos;
  v_id bigint;
begin
  perform pg_advisory_xact_lock(7301, p_usuario);
  select * into v_a from public.avisos_recibidos
    where usuario_id = p_usuario and transaccion_id = p_id and estado = 'unido' and datos is not null
    order by id desc limit 1;
  if v_a.id is null then return null; end if;
  -- Se quita la anotación para que el control de repetidos lo deje pasar; al insertarlo se vuelve a anotar ("distinto")
  delete from public.movimientos_borrados where origen_id = v_a.origen_id;
  delete from public.avisos_recibidos where id = v_a.id;
  perform set_config('lukas.separar', 'si', true);
  insert into public.transacciones (usuario_id, origen_id, origen, tipo, app_origen, fecha, monto, moneda, comercio, categoria, tarjeta, banco)
  select p_usuario, v_a.origen_id, d->>'origen', d->>'tipo', v_a.app_origen, (d->>'fecha')::timestamptz, (d->>'monto')::numeric,
         d->>'moneda', d->>'comercio', d->>'categoria', d->>'tarjeta', d->>'banco' from (select v_a.datos d) x
  returning id into v_id;
  perform set_config('lukas.separar', '', true);
  return v_id;
end;
$$;

-- "Es un traspaso entre mis cuentas" / "es una devolución", y volver atrás. Solo cambios que respetan el sentido de la plata:
-- lo que salió no puede pasar a ingreso ni devolución, y lo que entró no puede pasar a gasto.
create or replace function public.cambiar_tipo(p_usuario integer, p_id bigint, p_tipo text)
returns boolean
language plpgsql
security definer
set search_path = public
as $$
declare
  v_t     public.transacciones;
  v_base  text;
begin
  perform pg_advisory_xact_lock(7301, p_usuario);
  select * into v_t from public.transacciones where id = p_id and usuario_id = p_usuario;
  v_base := coalesce(v_t.tipo_original, v_t.tipo);
  if v_t.id is null or not (p_tipo = any(case v_base
      when 'gasto' then array['gasto', 'traspaso']
      when 'ingreso' then array['ingreso', 'traspaso', 'reembolso']
      when 'reembolso' then array['ingreso', 'traspaso', 'reembolso']
      when 'traspaso' then array['gasto', 'ingreso', 'traspaso']
      else array[]::text[] end)) then
    return false;
  end if;
  update public.transacciones set
    tipo = p_tipo, tipo_original = v_base, tipo_manual = true,
    reembolso_de = case when p_tipo = 'reembolso'
      then public.compra_de_reembolso(p_usuario, v_t.comercio, v_t.monto, v_t.moneda, v_t.fecha) end,
    categoria = case p_tipo when 'traspaso' then 'Traspaso propio' when 'reembolso' then 'Devoluciones' when 'ingreso' then 'Ingresos'
      else case when v_t.categoria in ('Traspaso propio', 'Devoluciones', 'Ingresos') then 'Transferencias' else v_t.categoria end end
  where id = p_id;
  return true;
end;
$$;

-- ---------- 8. Historial de correcciones y borrados ----------
create or replace function public.anotar_cambio()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
begin
  if new.monto is distinct from old.monto then
    insert into public.cambios_movimiento (transaccion_id, campo, antes, despues) values (new.id, 'monto', old.monto::text, new.monto::text);
  end if;
  if new.categoria is distinct from old.categoria then
    insert into public.cambios_movimiento (transaccion_id, campo, antes, despues) values (new.id, 'categoria', old.categoria, new.categoria);
  end if;
  if new.tipo is distinct from old.tipo then
    insert into public.cambios_movimiento (transaccion_id, campo, antes, despues) values (new.id, 'tipo', old.tipo, new.tipo);
  end if;
  return null;
end;
$$;
drop trigger if exists trg_anotar_cambio on public.transacciones;
create trigger trg_anotar_cambio
  after update of monto, categoria, tipo on public.transacciones
  for each row execute function public.anotar_cambio();

-- Al borrar, además de recordar el id (017), se vacía lo que se guardó de sus avisos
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
  update public.avisos_recibidos set estado = 'borrado', datos = null where transaccion_id = old.id;
  return null;
end;
$$;

-- ---------- 9. Permisos ----------
revoke all on function public.comercios_parecidos(text, text), public.compra_de_reembolso(integer, text, numeric, text, timestamptz),
  public.registrar_movimiento(jsonb), public.resolver_duplicado(integer, bigint, boolean), public.separar_aviso(integer, bigint),
  public.cambiar_tipo(integer, bigint, text), public.anotar_cambio(), public.recordar_borrado(), public.evitar_compra_duplicada()
  from public, anon, authenticated;
grant execute on function public.registrar_movimiento(jsonb) to service_role;
grant execute on function public.resolver_duplicado(integer, bigint, boolean), public.separar_aviso(integer, bigint),
  public.cambiar_tipo(integer, bigint, text) to gastos_api;

-- ---------- Eliminar cuentas y retención (igual que migraciones/020) ----------
-- Borra a una persona y TODO lo suyo. No se puede deshacer. Hay que escribir el nombre dos veces:
--   select * from public.eliminar_usuario('nombre', 'nombre');
create or replace function public.eliminar_usuario(p_nombre text, p_confirmar text)
returns table (dato text, borrados bigint)
language plpgsql
security definer
set search_path = public
as $$
declare
  v_id integer;
begin
  if p_nombre is distinct from p_confirmar then raise exception 'Escribe el mismo nombre dos veces para confirmar'; end if;
  select id into v_id from public.usuarios where nombre = p_nombre;
  if v_id is null then raise exception 'No existe el usuario %', p_nombre; end if;
  if v_id = 1 then raise exception 'La cuenta del dueño no se elimina con esta función'; end if;
  delete from public.transacciones where usuario_id = v_id;
  get diagnostics borrados = row_count; dato := 'movimientos'; return next;
  delete from public.avisos_recibidos where usuario_id = v_id;
  get diagnostics borrados = row_count; dato := 'avisos'; return next;
  delete from public.movimientos_borrados where usuario_id = v_id;
  get diagnostics borrados = row_count; dato := 'ids borrados'; return next;
  delete from public.usuarios where id = v_id;   -- en cascada: claves, presupuestos y saldo
  get diagnostics borrados = row_count; dato := 'cuenta'; return next;
end;
$$;

-- Vacía el texto original del banco de los movimientos con más de p_dias (mínimo 30). Los movimientos no cambian.
--   select public.borrar_textos_antiguos(180);
create or replace function public.borrar_textos_antiguos(p_dias integer)
returns bigint
language plpgsql
security definer
set search_path = public
as $$
declare
  v_n bigint;
begin
  if p_dias is null or p_dias < 30 then raise exception 'Mínimo 30 días'; end if;
  update public.transacciones set descripcion_original = null
    where descripcion_original is not null and origen <> 'manual' and creado_en < now() - make_interval(days => p_dias);
  get diagnostics v_n = row_count;
  return v_n;
end;
$$;

revoke all on function public.eliminar_usuario(text, text), public.borrar_textos_antiguos(integer)
  from public, anon, authenticated, service_role, gastos_api;

-- ---------- Transferencia sin nombre (igual que migraciones/021) ----------
create or replace function public.evitar_compra_duplicada()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
declare
  v_otro    record;
  v_estado  text := 'guardado';
  v_id      bigint;
  v_datos   jsonb;
begin
  if new.usuario_id is null then return new; end if;
  -- Un aviso a la vez por persona: si Wallet y el banco llegan juntos, el segundo espera y ve al primero
  perform pg_advisory_xact_lock(7301, new.usuario_id);

  if new.origen_id is null then new.origen_id := 'sin-id:' || gen_random_uuid(); end if;
  -- El mismo aviso otra vez (la app reintenta, el correo se relee): ya se decidió, no cambia nada
  if exists (select 1 from public.avisos_recibidos where origen_id = new.origen_id)
     or exists (select 1 from public.transacciones where origen_id = new.origen_id)
     or exists (select 1 from public.movimientos_borrados where origen_id = new.origen_id) then
    return null;
  end if;

  -- "En realidad eran dos" (separar_aviso): se crea aparte sin volver a comparar
  if coalesce(current_setting('lukas.separar', true), '') = 'si' then
    v_estado := 'distinto';
  else
  -- Un movimiento que ya absorbió un aviso de ESTA app no puede absorber otro: son dos compras iguales
  select t.id, abs(extract(epoch from (t.fecha - new.fecha))) as segundos,
         public.comercios_parecidos(t.comercio, new.comercio) as parecido,
         -- La misma transferencia: el aviso del banco no dice quién la envió y el correo sí
         new.tipo = 'ingreso' and 'transferencia recibida' in (lower(trim(t.comercio)), lower(trim(new.comercio))) as sin_nombre
    into v_otro
  from public.transacciones t
  where t.usuario_id = new.usuario_id
    and coalesce(t.tipo_original, t.tipo) = coalesce(new.tipo_original, new.tipo)
    and t.monto = new.monto and t.moneda = new.moneda
    and t.fecha between new.fecha - interval '60 minutes' and new.fecha + interval '60 minutes'
    and coalesce(t.app_origen, '') <> coalesce(new.app_origen, '')
    and not exists (select 1 from public.avisos_recibidos a
                    where a.transaccion_id = t.id and a.estado = 'unido' and coalesce(a.app_origen, '') = coalesce(new.app_origen, ''))
    and not exists (select 1 from public.transacciones p where p.posible_duplicado_de = t.id
                    and coalesce(p.app_origen, '') = coalesce(new.app_origen, ''))
  order by (abs(extract(epoch from (t.fecha - new.fecha))) <= 600) desc,
           public.comercios_parecidos(t.comercio, new.comercio) desc,
           abs(extract(epoch from (t.fecha - new.fecha))), t.id
  limit 1;

  if v_otro.id is not null then
    -- Lo agregado a mano que ya estaba: la app responde "ya estaba registrado" (no es un aviso, no se anota)
    if v_otro.segundos <= 600 and v_otro.parecido and new.origen = 'manual' then return null; end if;
    if v_otro.segundos <= 600 and (v_otro.parecido or v_otro.sin_nombre) then
      v_estado := 'unido';
    elsif v_otro.segundos <= 600 or v_otro.parecido then
      v_estado := 'posible_duplicado';
      new.posible_duplicado_de := v_otro.id;
    end if;
  end if;
  end if;

  if new.tipo = 'reembolso' and v_estado <> 'unido' then
    new.reembolso_de := public.compra_de_reembolso(new.usuario_id, new.comercio, new.monto, new.moneda, new.fecha);
  end if;

  v_id := new.id;
  if v_estado = 'unido' then v_id := v_otro.id; end if;
  v_datos := jsonb_build_object('origen', new.origen, 'tipo', new.tipo, 'fecha', new.fecha, 'monto', new.monto, 'moneda', new.moneda,
    'comercio', new.comercio, 'categoria', new.categoria, 'tarjeta', new.tarjeta, 'banco', new.banco);
  insert into public.avisos_recibidos (usuario_id, origen_id, transaccion_id, estado, datos, app_origen)
    values (new.usuario_id, new.origen_id, v_id, v_estado, v_datos, new.app_origen);
  if v_estado = 'unido' then return null; end if;
  return new;
end;
$$;

-- ---------- Entrar con Google (igual que migraciones/022) ----------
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

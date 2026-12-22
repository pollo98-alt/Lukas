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

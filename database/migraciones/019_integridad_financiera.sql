-- 019: duplicados con trazabilidad, traspasos entre cuentas propias y devoluciones (hallazgos F1 a F7 y F19).
--
-- No borra ni cambia movimientos existentes: agrega columnas vacías, tres tablas nuevas y reemplaza funciones.
-- Es compatible con el backend, los flujos de n8n y la app que estén corriendo (se aplica ANTES de desplegarlos).
--
-- Volver atrás: ejecutar database/migraciones/reversa/019_reversa.sql (conserva los movimientos).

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

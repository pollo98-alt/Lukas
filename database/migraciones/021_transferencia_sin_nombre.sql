-- 021: una transferencia recibida que avisan la app del banco (sin nombre) y el correo (con nombre) cuenta una vez.
-- La 019 las dejaba como "posible duplicado" porque los nombres no se parecen, y el ingreso aparecía dos veces hasta confirmarlo.
-- Solo ingresos, mismo monto, otra fuente y hasta 10 minutos. Las compras no cambian. No modifica movimientos ya guardados.
-- Reversa: volver a ejecutar la función evitar_compra_duplicada de la 019.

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

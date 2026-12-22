-- 016: la app aprende de tus cambios de categoría.
-- Si cambias a mano la categoría de un comercio y tus 2 últimos cambios para ese comercio coinciden
-- (p. ej. "PAYU JET SHR SANTIAGO CHL" → Transporte), las compras nuevas de ese comercio llegan con esa categoría,
-- aunque la IA o las reglas digan otra cosa, y se corrigen también las anteriores que no tocaste.
-- Es por usuario: lo que aprende con tus cambios no afecta a los demás.

-- Nombre del comercio comparable: minúsculas, sin tildes, sin el intermediario de pago (PayPal/PayU), sin números ni
-- signos. "PAYU *JET SHR 123" y "payu jet shr" dan "jet shr".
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

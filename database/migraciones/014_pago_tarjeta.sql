-- 014: pagos de la tarjeta de crédito como un tipo aparte ('pago_tarjeta').
-- Las compras con la tarjeta de crédito ya se registran como gasto. Pagar la tarjeta salda esas mismas compras,
-- así que el pago se guarda para verlo en el historial, pero NO se suma como gasto ni se resta del saldo
-- (los totales filtran por tipo = 'gasto' / 'ingreso').

alter table public.transacciones drop constraint if exists transacciones_tipo_check;
alter table public.transacciones add constraint transacciones_tipo_check
  check (tipo in ('gasto', 'ingreso', 'pago_tarjeta'));

insert into public.categorias (nombre, es_esencial) values ('Pago de tarjeta', false) on conflict (nombre) do nothing;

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

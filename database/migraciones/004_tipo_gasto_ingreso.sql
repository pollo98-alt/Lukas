-- Aplicada el 2026-11-18: registrar también el dinero recibido por transferencias.
alter table public.transacciones
  add column if not exists tipo text not null default 'gasto' check (tipo in ('gasto', 'ingreso'));
comment on column public.transacciones.comercio is 'Comercio (gasto) o quien transfirió (ingreso)';
create index if not exists idx_transacciones_tipo_fecha on public.transacciones (tipo, fecha desc);

insert into public.categorias (nombre, es_esencial) values ('Ingresos', false) on conflict (nombre) do nothing;

-- El trigger ahora asigna "Ingresos" a todo lo que sea tipo = 'ingreso'
create or replace function public.asignar_categoria()
returns trigger
language plpgsql
set search_path = public
as $$
begin
  if new.tipo = 'ingreso' then
    new.categoria := 'Ingresos';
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

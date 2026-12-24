-- 020: eliminar una cuenta completa y borrar textos antiguos del banco (hallazgo F13 y retención).
-- Solo crea funciones; por sí sola no borra nada. Las ejecuta el administrador desde el SQL Editor (nadie más tiene permiso).
-- Volver atrás: drop function public.eliminar_usuario(text, text); drop function public.borrar_textos_antiguos(integer);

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

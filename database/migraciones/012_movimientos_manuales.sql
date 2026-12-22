-- 012: movimientos agregados a mano desde la app (efectivo, transferencias que no llegan por notificación).
-- El backend (rol gastos_api) puede AGREGAR y BORRAR solo movimientos con origen 'manual';
-- los que llegaron del banco, de Gmail o de un comprobante no se pueden borrar desde la app.

grant insert (usuario_id, origen_id, origen, tipo, app_origen, fecha, monto, moneda,
              comercio, categoria, categoria_manual, banco, descripcion_original) on public.transacciones to gastos_api;
-- origen: para listar y borrar solo los manuales; app_origen: lo lee el trigger que evita duplicados
grant select (origen, app_origen) on public.transacciones to gastos_api;
grant delete on public.transacciones to gastos_api;
grant usage, select on sequence public.transacciones_id_seq to gastos_api;

drop policy if exists api_agrega_manual on public.transacciones;
create policy api_agrega_manual on public.transacciones for insert to gastos_api with check (origen = 'manual');
drop policy if exists api_borra_manual on public.transacciones;
create policy api_borra_manual on public.transacciones for delete to gastos_api using (origen = 'manual');

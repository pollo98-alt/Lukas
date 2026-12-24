-- 018: privilegios mínimos de verdad (hallazgo F10). No cambia datos ni tablas; se puede repetir.
-- Solo toca las tablas de Lukas, nombradas una por una: las de otros proyectos de la misma base (meteostream_*) no cambian.
--
-- 1) service_role (n8n) podía VACIAR (TRUNCATE) cualquier tabla: Supabase lo da por defecto. n8n solo lee e inserta.
-- 2) gastos_api (rol del backend) queda listo para usarse: sin permisos antiguos y con un tope de conexiones.
--    Para que Render lo use, el administrador le pone contraseña (README, "Rol del backend"). La migración no lleva contraseñas.
--
-- Volver atrás: grant truncate, references, trigger on <tablas> to service_role;
--               grant update on public.transacciones to service_role;
--               grant update (presupuesto_mensual) on public.categorias to gastos_api; (y recrear api_cambia_presupuesto)
--               alter role gastos_api connection limit -1;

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

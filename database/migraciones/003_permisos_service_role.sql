-- Aplicada el 2026-11-18. Los proyectos nuevos de Supabase no dan permisos automáticos sobre las tablas,
-- así que la secret key (rol service_role) que usa n8n recibía "permission denied".
-- Solo service_role: anon/authenticated siguen sin acceso.
grant usage on schema public to service_role;
grant select, insert, update on public.transacciones to service_role;
grant usage, select on sequence public.transacciones_id_seq to service_role;
grant select on public.categorias, public.reglas_categoria to service_role;

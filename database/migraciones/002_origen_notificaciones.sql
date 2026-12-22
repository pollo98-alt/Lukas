-- Aplicada el 2026-11-18 al proyecto Supabase (ya incluida en schema.sql para instalaciones nuevas).
-- Pasa de "solo Gmail" a "notificaciones de la app + Gmail opcional".
alter table public.transacciones rename column gmail_message_id to origen_id;
alter table public.transacciones rename constraint transacciones_gmail_message_id_key to transacciones_origen_id_key;
alter table public.transacciones add column if not exists origen text not null default 'notificacion';

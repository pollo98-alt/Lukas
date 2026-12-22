-- 011: el asistente de IA (n8n, clave service_role) puede LEER el saldo base de quien pregunta.
-- Sin esto la IA no conocía el saldo real y confundía el "neto del mes" con el saldo disponible.
-- Solo lectura: el saldo lo cambia únicamente el backend (rol gastos_api). n8n filtra siempre por usuario_id.
grant select on public.saldo_base to service_role;

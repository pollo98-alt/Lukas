-- 008: transferencias que TÚ envías (se registran compartiendo el comprobante del banco con la app).
-- Categoría propia, fuera de la lista que usa la IA para clasificar compras (CATEGORIAS en n8n).
insert into public.categorias (nombre, es_esencial) values ('Transferencias', false) on conflict (nombre) do nothing;

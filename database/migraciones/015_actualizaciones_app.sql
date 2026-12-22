-- 015: la app se actualiza sola.
-- version_app guarda la última versión publicada (una sola fila). La app la consulta con GET /api/app/version y,
-- si es más nueva que la instalada, descarga el APK del bucket público "app" de Supabase Storage y abre el
-- instalador de Android. El APK no lleva claves (se escriben en la pantalla "Conexión"), así que puede ser público.
-- La app comprueba el SHA-256 del archivo, y Android rechaza un APK firmado con otra llave.

create table if not exists public.version_app (
  id            smallint primary key default 1 check (id = 1),
  version_code  integer not null check (version_code > 0),
  version_name  text not null check (length(version_name) between 1 and 20),
  url           text not null check (url ~ '^https://[a-z0-9]+\.supabase\.co/storage/v1/object/public/app/[A-Za-z0-9._-]+\.apk$'),
  sha256        text not null check (sha256 ~ '^[0-9a-f]{64}$'),
  notas         text check (length(notas) <= 500),
  publicada     timestamptz not null default now()
);
alter table public.version_app enable row level security;

revoke all on public.version_app from anon, authenticated;
grant select on public.version_app to gastos_api;
drop policy if exists api_lee_version on public.version_app;
create policy api_lee_version on public.version_app for select to gastos_api using (true);

-- Bucket público solo para APK (máx. 60 MB). Sin políticas de listado: se descarga solo con la URL exacta.
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values ('app', 'app', true, 62914560, array['application/vnd.android.package-archive'])
on conflict (id) do update set public = true, file_size_limit = excluded.file_size_limit,
  allowed_mime_types = excluded.allowed_mime_types;

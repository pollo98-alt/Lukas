-- Cada fila que devuelve es una falla: el resultado correcto es "0 filas".
with t(tabla) as (values ('categorias'),('claves_usuario'),('movimientos_borrados'),('presupuestos'),('reglas_categoria'),
  ('saldo_base'),('transacciones'),('usuarios'),('version_app'))
select 'service_role puede '||p||' en '||tabla falla from t, unnest(array['TRUNCATE','REFERENCES','TRIGGER','UPDATE','DELETE']) p
  where has_table_privilege('service_role', 'public.'||tabla, p)
union all select r||' puede '||p||' en '||tabla from t, unnest(array['anon','authenticated']) r, unnest(array['SELECT','INSERT','UPDATE','DELETE','TRUNCATE']) p
  where has_table_privilege(r, 'public.'||tabla, p)
union all select 'gastos_api puede '||p||' en '||tabla from t, unnest(array['TRUNCATE','REFERENCES','TRIGGER']) p
  where has_table_privilege('gastos_api', 'public.'||tabla, p)
union all select 'gastos_api cambia categorias.presupuesto_mensual' where has_any_column_privilege('gastos_api', 'public.categorias', 'UPDATE')
union all select 'gastos_api lee '||tabla from t where tabla in ('usuarios','movimientos_borrados','reglas_categoria')
  and has_any_column_privilege('gastos_api', 'public.'||tabla, 'SELECT')
union all select 'gastos_api lee descripcion_original' where has_column_privilege('gastos_api','public.transacciones','descripcion_original','SELECT')
union all select 'gastos_api es administrador' from pg_roles where rolname='gastos_api' and (rolsuper or rolbypassrls or rolcreaterole or rolcreatedb)
union all select 'gastos_api sin limite de conexiones' from pg_roles where rolname='gastos_api' and rolconnlimit = -1
union all select 'sin RLS: '||relname from pg_class where relnamespace='public'::regnamespace and relkind='r' and not relrowsecurity
union all select f||' la ejecuta '||r from unnest(array['gastos_api','service_role','anon','authenticated']) r,
  unnest(array['public.crear_claves_usuario(text)']) f where has_function_privilege(r, f, 'EXECUTE')
union all select f||' la ejecuta '||r from unnest(array['service_role','anon','authenticated']) r,
  unnest(array['public.entrar_con_google(text,text,text,text,text)','public.vincular_google(integer,text,text)','public.listar_personas()',
    'public.agregar_persona(text,text)','public.cambiar_correo_persona(integer,text)']) f where has_function_privilege(r, f, 'EXECUTE');

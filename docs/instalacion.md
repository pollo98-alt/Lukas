# Instalación y operación


App personal que captura las **notificaciones de compra de Banco Falabella** en tu celular, las analiza con IA, las guarda en Supabase y te dice **en qué gastas y qué te conviene recortar**.

```
Notificación Falabella ──► App Android (lee la notificación y la guarda en una cola local)
                                 │ POST + X-Webhook-Token (reintenta si no hay internet)
                                 ▼
                     n8n ──► Gemini (extrae monto, comercio, categoría)
                                 │
                                 ▼
                     Supabase (PostgreSQL, Free)
                                 ▲
         Spring Boot API (Render Free) ◄── ping /health cada 10 min desde n8n
                                 ▲ HTTPS + X-API-Key
                     App Android: Resumen · Consejos · Movimientos · Capturas
```

| Carpeta | Contenido |
|---|---|
| `database/schema.sql` | Tablas, categorías, reglas de categorización (respaldo de la IA), RLS y permisos (`migraciones/` para bases ya creadas) |
| `n8n/` | Workflows importables, generados con `generar-workflow.js`: **`notificaciones-ia.json`** (principal), `asistente-ia.json`, `keep-alive.json` e `importar-compras.json` (respaldo por Gmail). Lógica en `*.js` con tests |
| `backend/` | API Spring Boot 3.5 / Java 21: resumen mensual y recomendaciones |
| `mobile/` | App Android: captura de notificaciones y las pantallas de análisis |
| `render.yaml` | Despliegue en Render con un clic |

---

## 1. Supabase
1. **SQL Editor → New query**: pega `database/schema.sql` y presiona **Run**. Si la base ya existía, aplica en orden los archivos de `database/migraciones/` que falten.
2. Crea la contraseña del rol del backend, que tiene **solo** los permisos que necesita (leer movimientos y categorías, cambiar una categoría o un presupuesto):
   ```sql
   alter role gastos_api with login password 'UNA-CONTRASEÑA-LARGA-Y-ALEATORIA';
   ```
3. **Connect → Session pooler**: anota el host. Usa el *pooler*: la conexión directa solo funciona por IPv6 y Render no la soporta.
4. **Project Settings → API Keys**: crea una **secret key** (`sb_secret_...`) para n8n. No la pegues en chats ni en archivos.

## 2. GitHub + Render
1. Sube esta carpeta a un repositorio en GitHub.
2. En Render: **New → Blueprint**, elige el repo y Render leerá `render.yaml`.
3. Completa las variables:
   - `DATABASE_URL` = `jdbc:postgresql://<host-del-pooler>:5432/postgres?sslmode=require`
   - `DATABASE_USER` = `gastos_api.<ref>` (no uses `postgres`: tiene acceso a todo)
   - `DATABASE_PASSWORD` = la contraseña del paso 1.2
   - `API_KEY` se genera sola; la escribes en la app (pantalla *Conexión*).
   - `API_KEY_ANTERIOR`: vacía. Solo se usa mientras rotas la clave (ver *Seguridad*).
4. Cuando termine el deploy, abre `https://<tu-app>.onrender.com/health` y debería responder `{"status":"ok"}`.

## 3. n8n
1. **Credenciales** (*Credentials → Add credential*). Los valores secretos se escriben **solo** aquí, nunca en un nodo:
   | Nombre exacto | Tipo | Name | Value |
   |---|---|---|---|
   | `Supabase secret key` | Header Auth | `apikey` | la secret key de Supabase |
   | `Token app gastos - notificaciones` | Header Auth | `X-Webhook-Token` | texto aleatorio de 32+ caracteres (`openssl rand -hex 32`) |
   | `Token app gastos - chat` | Header Auth | `X-Webhook-Token` | otro texto aleatorio distinto |
   | `Google Gemini(PaLM) Api account` | Google Gemini (PaLM) API | — | API key de [Google AI Studio](https://aistudio.google.com/apikey) |
2. Genera los workflows con los ids de esas credenciales (se ven en la URL de cada credencial):
   ```bash
   node n8n/generar-workflow.js   # en otra instancia de n8n: N8N_CRED_SUPABASE=... N8N_CRED_TOKEN_NOTIF=... N8N_CRED_TOKEN_CHAT=...
   ```
   E impórtalos con **Workflows → Import from File** (o con el MCP de n8n, y luego `publish_workflow`).
3. Activa los workflows. La *Production URL* del webhook es `https://tu-n8n.example.com/webhook/gastos-notificacion`.

**Sobre la IA:** las notificaciones claras se entienden con reglas, sin gastar cuota. Lo dudoso va a Gemini Flash Lite (`MODELOS_CLASIFICAR` en `n8n/ia-notificacion.js`) con salida JSON forzada por un esquema. El asistente usa la cadena de `MODELOS_CHAT` en `n8n/ia-chat.js`. Si Google retira un modelo, cámbialo ahí y regenera los workflows.

## 4. App Android
1. Abre la carpeta `mobile/` en Android Studio.
2. Completa `mobile/local.properties` (usa `local.properties.example` como guía). **Ahí solo van URLs**, nunca claves:
   - `API_URL`: la URL de Render.
   - `N8N_WEBHOOK_URL`: la Production URL del webhook.
3. Activa la **depuración USB** en tu celular, conéctalo y presiona **Run ▶**.
4. La primera vez se abre la pantalla **Conexión**: pega la `API_KEY` de Render y los dos tokens de n8n. Quedan cifrados en el teléfono con el Android Keystore. Para cambiarlas después: pestaña **Capturas → Conexión**.
5. En la app aparece **"Activa el acceso a notificaciones"**: tócalo y habilita *Mis Gastos*. Si Android dice "ajuste restringido": ve a *Ajustes → Apps → Mis Gastos → ⋮ → Permitir ajustes restringidos* y vuelve a intentarlo.
6. **Desactiva la optimización de batería** para *Mis Gastos* (*Ajustes → Apps → Mis Gastos → Batería → Sin restricciones*). En Xiaomi, Samsung y Huawei, si no lo haces el sistema puede cerrar el servicio que escucha las notificaciones.

**APK release (firmado, con R8):** crea un keystore (*Build → Generate Signed Bundle / APK*) y un `mobile/keystore.properties` (no se sube a git) con `storeFile`, `storePassword`, `keyAlias` y `keyPassword`. Luego ejecuta `./gradlew assembleRelease`. Guarda el keystore y sus contraseñas fuera del repo: sin ellos no podrás actualizar la app instalada. Como el APK no lleva claves, se puede instalar en otro teléfono, y cada uno escribe las suyas.

**Actualizaciones (la app se actualiza sola, desde la 0.9.13):** al abrir la app, Lukas pregunta a `GET /api/app/version` si hay una versión nueva. Si la hay, muestra "Hay una versión nueva", descarga el APK del bucket público `app` de Supabase Storage, comprueba su SHA-256 y abre el instalador de Android (el usuario toca *Instalar*; la primera vez Android pide permitir "instalar apps desconocidas" para Lukas). Para publicar una versión:
1. Sube `versionCode`/`versionName`, compila (`./gradlew assembleDebug`) y copia el APK como `apk/Lukas-X.Y.Z.apk`.
2. Súbelo en Supabase → *Storage* → bucket `app` (arrastrar el archivo).
3. Registra la versión (`sha256` = `sha256sum apk/Lukas-X.Y.Z.apk`):
   `insert into version_app (id, version_code, version_name, url, sha256, notas) values (1, 26, '0.9.14', 'https://tuproyectosupabase.supabase.co/storage/v1/object/public/app/Lukas-0.9.14.apk', '<sha256>', 'Qué trae') on conflict (id) do update set version_code = excluded.version_code, version_name = excluded.version_name, url = excluded.url, sha256 = excluded.sha256, notas = excluded.notas, publicada = now();`

Android solo acepta la actualización si el APK está firmado con **la misma llave** que la app instalada. Hoy la app se instala como *debug*, firmada con la llave de depuración de Android Studio (`~/.android/debug.keystore`): **guarda una copia de ese archivo** (no en el repo). Si se pierde, hay que desinstalar la app en cada teléfono para instalar la nueva.

**Versión demo (para capturas y videos):** `./gradlew assembleDemo` genera `app/build/outputs/apk/demo/app-demo.apk`, que se instala **aparte** de la app real (se llama "Lukas demo"). Muestra datos inventados (`data/DatosDemo.kt`), no usa internet, no pide claves ni huella y no captura notificaciones. Úsala para mostrar la app sin exponer datos reales; desinstálala al terminar.

**Comprobar que funciona:** haz una compra pequeña. En la pestaña **Capturas** la notificación aparece como *Pendiente* y en segundos pasa a *Guardada* (o *No era compra*, con el motivo). Si no aparece nada, toca **"¿Qué apps tienen notificaciones ahora?"** mientras la notificación de Falabella esté visible.

**Qué se envía:** la app solo lee notificaciones de Banco Falabella (`cl.android`), Google Wallet y las apps de Falabella (`com.falabella.*`, `cl.falabella.*`, `com.bancofalabella.*`) que mencionen `$`, compra, cargo, pago o transacción. Nada más sale del teléfono. La lista está en `n8n/comun.js` y en `NotificacionListener.kt`, y un test comprueba que coincidan.

## 5. Personalizar
```sql
-- Presupuesto mensual por categoría (activa las alertas de "te pasaste")
update categorias set presupuesto_mensual = 60000 where nombre = 'Comida y delivery';

-- Regla de respaldo: si la IA no asigna categoría, todo lo que contenga "kiosko" va a Comida y delivery
insert into reglas_categoria (patron, categoria) values ('kiosko', 'Comida y delivery');
```
**La app aprende de tus cambios (migración 016):** si cambias a mano la categoría de un comercio y tus 2 últimos cambios para ese comercio coinciden, las compras nuevas de ese comercio llegan con esa categoría (manda sobre la IA y las reglas) y se corrigen las anteriores que no tocaste. Es por usuario. El comercio se compara sin mayúsculas, tildes, números ni el prefijo `PAYU`/`PAYPAL` (`clave_comercio()`).

Si agregas una categoría en SQL, agrégala también a `CATEGORIAS` en `n8n/ia-notificacion.js` y regenera el workflow. Un test verifica que ambas listas coincidan.

## Recomendaciones que calcula la API
| Tipo | Cuándo aparece |
|---|---|
| `PRESUPUESTO` | La categoría superó su presupuesto mensual |
| `PROYECCION` | A este ritmo cerrarás el mes más de 10% sobre el mes anterior |
| `AUMENTO` | Una categoría no esencial subió más de 25% sobre tu promedio de 3 meses |
| `HORMIGA` | 8 o más compras pequeñas (menos de $5.000) no esenciales |
| `FRECUENCIA` | 8 o más compras en el mismo comercio no esencial |
| `CONCENTRACION` | Una categoría no esencial es el 30% o más de tu gasto |
| `SUSCRIPCION` | Un cobro único mensual, de monto similar, durante 3 o más meses |

## Endpoints
Todas las rutas requieren la cabecera `X-API-Key`, salvo `GET /health`. Los errores responden `{"error": "..."}` sin detalles internos.

- `GET /health` (público, para el keep-alive)
- `GET /api/resumen?mes=2026-11`
- `GET /api/recomendaciones?mes=2026-11`
- `GET /api/transacciones?mes=2026-11`
- `GET /api/historial?mes=2026-11&meses=6`
- `GET /api/categorias`
- `GET /api/app/version`: última versión publicada de la app (204 si no hay ninguna)
- `PATCH /api/transacciones/{id}/categoria` con body `{"categoria":"Supermercado"}`
- `PUT /api/categorias/{nombre}/presupuesto` con body `{"presupuestoMensual":60000}` (`null` lo quita)
- `POST /api/transacciones` con body `{"tipo":"gasto","monto":8500,"comercio":"Feria","categoria":"Supermercado","fecha":null}`: movimiento agregado a mano (solo pesos; `fecha` null = ahora). Responde 409 si ya estaba registrado por otra vía.
- `DELETE /api/transacciones/{id}`: borra un movimiento agregado a mano (los del banco no se pueden borrar).

## Funciones de la app que corren en el teléfono (sin costo)
- **Metas de ahorro** (máx. 5) y **chats con el asistente** (máx. 2): se guardan solo en el teléfono.
- **Cobros fijos**: se detectan con los movimientos de los últimos 4 meses (mismo comercio, monto y día parecidos).
- **TareasDiarias** (cada ~6 h): widget de saldo, alertas de presupuesto, resumen del mes el día 1 y aviso 2 días antes de un cobro fijo. Se pueden apagar en Ajustes.
- **Comprobantes**: se comparten como imagen o PDF (BCI y otros); el texto se lee en el teléfono.
- **Exportar a Excel**: Historial → "Exportar … a Excel" guarda un CSV del mes.

## Desarrollo local
```bash
cd backend && ./mvnw test          # Maven Wrapper: no necesitas instalar Maven
node --test n8n/*.test.js
node n8n/generar-workflow.js
cd mobile && ./gradlew assembleDebug
```

## Ingresos por transferencias
- Las transferencias **recibidas** (y abonos o depósitos) se guardan con `tipo = 'ingreso'`, la categoría *Ingresos* y quien te transfirió en `comercio`. Las que **tú envías** se ignoran.
- Lo detectan la IA (notificaciones) y el parser de Gmail.
- `GET /api/resumen` incluye `totalIngresos`, `ingresosMesAnterior`, `balance` (ingresos − gastos) e `ingresosPorRemitente`. Los ingresos nunca cuentan como gasto.
- La app muestra la tarjeta **"Recibido por transferencias"** con el balance y los ingresos en verde con "+" en Movimientos. Si gastas más de lo que recibes, aparece la recomendación `BALANCE`.

## Seguridad

| Capa | Medida |
|---|---|
| App | Las claves no van en el APK: se escriben en *Conexión* y se guardan cifradas (AES-GCM, Android Keystore) |
| App | Solo HTTPS y solo certificados del sistema (`network_security_config`); sin respaldos ni transferencia de datos a otro teléfono |
| App | Release con R8 y firma propia; sin permisos de más; servicio de notificaciones no exportado |
| App | Se desbloquea con huella, rostro o patrón/PIN del teléfono (al abrirla y tras 1 min fuera); no aparece en Recientes ni muestra montos con el teléfono bloqueado |
| Backend | `X-API-Key` en todas las rutas salvo `GET /health`, comparada en tiempo constante; 429 tras 10 intentos fallidos por IP |
| Backend | Errores sin detalles internos, cabeceras de seguridad, cuerpo de 16 KB como máximo, validación de entradas |
| Base de datos | El backend usa el rol `gastos_api` (solo lo necesario); RLS activo; `anon` y `authenticated` sin permisos |
| n8n | Token propio en cada webhook (`X-Webhook-Token`); claves solo en credenciales, nunca en nodos |
| n8n | Límite de peticiones (429) en los dos webhooks; validación estricta (`validarEntrada`, `validarPregunta`) |
| n8n | Lo inválido no llega a Gemini ni a Supabase; el texto del banco va marcado como datos y la respuesta de la IA se fuerza a un esquema |
| n8n | No se guardan los datos de las ejecuciones exitosas; en los webhooks tampoco los de las fallidas (llevan el token). Los errores llegan por correo |

### Agregar a otra persona (multiusuario)
Cada persona ve solo sus movimientos, presupuestos y saldo. Para darle acceso a alguien:
1. En Supabase → SQL Editor: `select * from public.crear_claves_usuario('nombre');` (minúsculas, sin espacios ni tildes).
   Muestra **una sola vez** sus 3 claves (`api`, `notificaciones`, `chat`); en la base de datos solo queda su hash.
2. Instálale la app y pega sus 3 claves en la pantalla **Conexión**. Activa el acceso a notificaciones.
3. Para revocarle el acceso o renovar sus claves, vuelve a ejecutar la misma consulta: las anteriores dejan de servir al instante.

La importación de Gmail y la exportación mensual a Drive son solo del usuario 1 (el dueño).

### Rotar una clave (si se filtró o cada cierto tiempo)
- **API key del backend:** en Render copia `API_KEY` a `API_KEY_ANTERIOR` y genera una `API_KEY` nueva. Escríbela en la app (*Conexión*) y, cuando todo funcione, borra `API_KEY_ANTERIOR`.
- **Token de n8n:** cambia el *Value* de la credencial `Token app gastos - notificaciones` (o `- chat`) y escribe el nuevo en la app. Los webhooks quedan protegidos en cuanto guardas la credencial.
- **Secret key de Supabase:** crea una nueva en *API Keys*, actualiza la credencial `Supabase secret key` en n8n y luego elimina la anterior.
- **Contraseña de la base de datos:** `alter role gastos_api with password '...'` y actualiza `DATABASE_PASSWORD` en Render.

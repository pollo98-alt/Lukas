# Instalación y operación


App personal que captura las **notificaciones de compra de los bancos y billeteras de Chile** en tu celular, las analiza con IA, las guarda en Supabase y te dice **en qué gastas y qué te conviene recortar**.

```
Notificación del banco ──► App Android (lee la notificación y la guarda en una cola local)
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
   - `API_KEY` se genera sola; la escribes en la app (*Tengo claves*).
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
2. Completa `mobile/local.properties` (usa `local.properties.example` como guía). **Ahí solo van datos públicos**, nunca claves:
   - `API_URL`: la URL de Render.
   - `N8N_WEBHOOK_URL`: la Production URL del webhook.
   - `GOOGLE_CLIENT_ID` (opcional): para entrar con Google. Ver [Entrar con Google](#entrar-con-google-opcional).
3. Activa la **depuración USB** en tu celular, conéctalo y presiona **Run ▶**.
4. La primera vez se abre la pantalla de entrada. El dueño toca **Tengo claves** y pega la `API_KEY` de Render y los dos tokens de n8n, que quedan cifrados en el teléfono con el Android Keystore. Si configuraste Google, toca después **Ajustes → Vincular mi Google**; las demás personas entran con **Continuar con Google**. Para salir: **Ajustes → Cambiar de cuenta o cerrar sesión**.
5. En la app aparece **"Activa el acceso a notificaciones"**: tócalo y habilita *Lukas*. Si Android dice "ajuste restringido": toca **Permitirlo** en ese mismo aviso (abre *Ajustes → Apps → Lukas*), luego *⋮ → Permitir ajustes restringidos*, y vuelve a intentarlo.
6. **Desactiva la optimización de batería** para *Lukas* (*Ajustes → Apps → Lukas → Batería → Sin restricciones*). En Xiaomi, Samsung y Huawei, si no lo haces el sistema puede cerrar el servicio que escucha las notificaciones.

**APK release (firmado, con R8):** crea un keystore (*Build → Generate Signed Bundle / APK*) y un `mobile/keystore.properties` (no se sube a git) con `storeFile`, `storePassword`, `keyAlias` y `keyPassword`. Luego ejecuta `./gradlew assembleRelease`. Guarda el keystore y sus contraseñas fuera del repo: sin ellos no podrás actualizar la app instalada. Como el APK no lleva claves, el mismo sirve para todos: cada persona entra con su cuenta. No repartas el APK *debug*: permite leer sus datos por cable.

**Actualizaciones (la app se actualiza sola, desde la 0.9.13):** al abrir la app, Lukas pregunta a `GET /api/app/version` si hay una versión nueva. Si la hay, muestra "Hay una versión nueva", descarga el APK del bucket público `app` de Supabase Storage, comprueba su SHA-256 y abre el instalador de Android (el usuario toca *Instalar*; la primera vez Android pide permitir "instalar apps desconocidas" para Lukas). Para publicar una versión:
1. Sube `versionCode`/`versionName`, compila (`./gradlew assembleRelease`), copia el APK como `apk/Lukas-X.Y.Z.apk` y revísalo con `bash mobile/verificar-apk.sh apk/Lukas-X.Y.Z.apk apk/Lukas-<anterior>.apk`.
2. Súbelo en Supabase → *Storage* → bucket `app` (arrastrar el archivo).
3. Registra la versión (`sha256` = `sha256sum apk/Lukas-X.Y.Z.apk`):
   `insert into version_app (id, version_code, version_name, url, sha256, notas) values (1, 26, '0.9.14', 'https://tuproyectosupabase.supabase.co/storage/v1/object/public/app/Lukas-0.9.14.apk', '<sha256>', 'Qué trae') on conflict (id) do update set version_code = excluded.version_code, version_name = excluded.version_name, url = excluded.url, sha256 = excluded.sha256, notas = excluded.notas, publicada = now();`

Android solo acepta la actualización si el APK está firmado con **la misma llave** que la app instalada. Sin `keystore.properties` se usa la llave de depuración de Android Studio (`~/.android/debug.keystore`): **guarda una copia de la llave que uses** (no en el repo). Si se pierde, hay que desinstalar la app en cada teléfono para instalar la nueva.

**Versión demo (para capturas y videos):** `./gradlew assembleDemo` genera `app/build/outputs/apk/demo/app-demo.apk`, que se instala **aparte** de la app real (se llama "Lukas demo"). Muestra datos inventados (`data/DatosDemo.kt`), no usa internet, no pide claves ni huella y no captura notificaciones. Úsala para mostrar la app sin exponer datos reales; desinstálala al terminar.

**Comprobar que funciona:** haz una compra pequeña. En la pestaña **Capturas** la notificación aparece como *Pendiente* y en segundos pasa a *Guardada* (o *No era compra*, con el motivo). Si no aparece nada, toca **"¿Qué apps tienen notificaciones ahora?"** mientras la notificación de Falabella esté visible.

**Qué se envía:** la app solo lee notificaciones de una lista cerrada de 28 bancos, tarjetas y billeteras de Chile, y de las apps de Falabella (`com.falabella.*`, `cl.falabella.*`, `com.bancofalabella.*`), que mencionen `$`, compra, cargo, pago o transacción. Las demás no salen del teléfono. La lista es el mapa `BANCOS`, igual en `n8n/comun.js` y en `NotificacionListener.kt`; un test comprueba que coincidan.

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
Todas las rutas requieren la cabecera `X-API-Key`, salvo `GET /health` y `POST /api/entrar`. Los errores responden `{"error": "..."}` sin detalles internos.

- `GET /health` (público, para el keep-alive)
- `POST /api/entrar` con body `{"idToken":"<comprobante de Google>"}` (público): entrega las 3 claves de ese teléfono y anula las anteriores. 401 si Google no lo confirma, 403 si el Gmail no está autorizado
- `GET /api/yo` (quién soy) y `POST /api/yo/google` (vincular mi cuenta de Google)
- Solo el dueño: `GET /api/personas`, `POST /api/personas` con body `{"nombre":"Ana","correo":"ana@gmail.com"}`, `PUT /api/personas/{id}/correo` y `DELETE /api/personas/{id}/acceso`
- `GET /api/resumen?mes=2026-11`
- `GET /api/recomendaciones?mes=2026-11`
- `GET /api/transacciones?mes=2026-11`
- `GET /api/historial?mes=2026-11&meses=6`
- `GET /api/categorias`
- `GET /api/app/version`: última versión publicada de la app (204 si no hay ninguna)
- `PATCH /api/transacciones/{id}/categoria` con body `{"categoria":"Supermercado"}`
- `PUT /api/categorias/{nombre}/presupuesto` con body `{"presupuestoMensual":60000}` (`null` lo quita)
- `POST /api/transacciones` con body `{"tipo":"gasto","monto":8500,"comercio":"Feria","categoria":"Supermercado","fecha":null}`: movimiento agregado a mano (solo pesos; `fecha` null = ahora). Responde 409 si ya estaba registrado por otra vía.
- `DELETE /api/transacciones/{id}`: borra un movimiento propio, también los del banco. La base recuerda los borrados del banco (`movimientos_borrados`, migración 017) para que no vuelvan a aparecer.

## Funciones de la app que corren en el teléfono (sin costo)
- **Metas de ahorro** (máx. 5) y **chats con el asistente** (máx. 2): se guardan solo en el teléfono.
- **Cobros fijos**: se detectan con los movimientos de los últimos 4 meses (mismo comercio, monto y día parecidos).
- **TareasDiarias** (cada ~6 h): widget de saldo, alertas de presupuesto, resumen del mes el día 1 y aviso 2 días antes de un cobro fijo. Se pueden apagar en Ajustes.
- **Comprobantes**: se comparten como imagen o PDF (BCI y otros); el texto se lee en el teléfono.
- **Exportar a Excel**: Historial → "Exportar … a Excel" guarda un CSV del mes.

## Desarrollo local
```bash
cd backend && ./mvnw test          # Maven Wrapper: no necesitas instalar Maven
bash backend/probar-base.sh        # contra PostgreSQL en Docker
node --test n8n/*.test.js
node n8n/generar-workflow.js
cd mobile && ./gradlew assembleDebug
```

## Ingresos por transferencias
- Las transferencias **recibidas** (y abonos o depósitos) se guardan con `tipo = 'ingreso'`, la categoría *Ingresos* y quien te transfirió en `comercio`. Las que **tú envías** se ignoran.
- Lo detectan la IA (notificaciones) y el parser de Gmail.
- `GET /api/resumen` incluye `totalIngresos`, `ingresosMesAnterior`, `balance` (ingresos − gastos) e `ingresosPorRemitente`. Los ingresos nunca cuentan como gasto.
- La app muestra la tarjeta **"Recibido por transferencias"** con el balance y los ingresos en verde con "+" en Movimientos. Si gastas más de lo que recibes, aparece la recomendación `BALANCE`.

## Duplicados, traspasos y devoluciones
- **Mismo gasto por dos vías** (banco y Google Wallet): si el monto y el comercio calzan a menos de 10 min, cuenta una vez. Si hay duda, se guardan los dos y la app pregunta "¿Es la misma compra?". Una unión se puede separar.
- **Traspasos entre cuentas propias** (`tipo = 'traspaso'`): se ven, pero no son gasto ni ingreso.
- **Devoluciones** (`tipo = 'reembolso'`): se descuentan de su compra.
- n8n guarda siempre con `registrar_movimiento()`; cada aviso queda en `avisos_recibidos` y cada corrección en `cambios_movimiento`.

## Seguridad

| Capa | Medida |
|---|---|
| App | Las claves no van en el APK: se reciben al entrar con Google (o se pegan) y se guardan cifradas (AES-GCM, Android Keystore) |
| App | Solo HTTPS y solo certificados del sistema (`network_security_config`); sin respaldos ni transferencia de datos a otro teléfono |
| App | Release con R8 y firma propia; sin permisos de más; servicio de notificaciones no exportado |
| App | Se desbloquea con huella, rostro o patrón/PIN del teléfono (al abrirla y tras 1 min fuera); no aparece en Recientes ni muestra montos con el teléfono bloqueado |
| Backend | `X-API-Key` en todas las rutas salvo `GET /health` y `POST /api/entrar` (exige un comprobante válido de Google y un Gmail autorizado), comparada en tiempo constante; 429 tras 10 intentos fallidos por IP. Los fallos al entrar con Google se cuentan aparte |
| Backend | Errores sin detalles internos, cabeceras de seguridad, cuerpo de 16 KB como máximo, validación de entradas |
| Base de datos | El backend usa el rol `gastos_api` (solo lo necesario); RLS activo; `anon` y `authenticated` sin permisos |
| n8n | Token propio en cada webhook (`X-Webhook-Token`); claves solo en credenciales, nunca en nodos |
| n8n | Límite de peticiones (429) en los dos webhooks; validación estricta (`validarEntrada`, `validarPregunta`) |
| n8n | Lo inválido no llega a Gemini ni a Supabase; el texto del banco va marcado como datos y la respuesta de la IA se fuerza a un esquema |
| n8n | No se guardan los datos de las ejecuciones exitosas; en los webhooks tampoco los de las fallidas (llevan el token). Los errores llegan por correo |

### Agregar a otra persona (multiusuario)
Cada persona ve solo sus movimientos, presupuestos y saldo. Para darle acceso a alguien:
1. En Lukas → **Ajustes → Personas** (solo lo ve el dueño): escribe su nombre y su Gmail.
2. Instálale la app y que toque **Continuar con Google**. Después activa el acceso a notificaciones.
3. **Quitar acceso** corta su app de inmediato sin borrar sus movimientos. Entrar en otro teléfono cierra el anterior.

El servidor revisa el comprobante de Google (`GoogleTokens`), crea las 3 claves de ese teléfono y guarda solo su hash (migración 022). Si en un teléfono entra otra persona, la app borra de ese teléfono los avisos, chats, metas y el widget de la anterior.

**Sin Google:** ejecuta `select * from public.crear_claves_usuario('nombre');` en Supabase → SQL Editor (minúsculas, sin espacios ni tildes). Muestra **una sola vez** sus 3 claves, que se pegan en **Tengo claves**. Volver a ejecutarla anula las anteriores.

**Borrar a una persona y todos sus datos:** `select public.eliminar_usuario('nombre', 'nombre');`. No se puede deshacer.

La importación de Gmail y la exportación mensual a Drive son solo del usuario 1 (el dueño).

### Entrar con Google (opcional)
Es gratis y se configura una sola vez en Google Cloud:
1. En *Google Auth Platform*, registra la app con público **Externo** y déjala en estado **Prueba**. A las apps que solo usan "Acceder con Google", Google [no les exige](https://support.google.com/cloud/answer/15549945) una lista de usuarios de prueba. No elijas *Personal*: solo dejaría entrar a quien creó el proyecto.
2. En *Clientes*, crea dos:
   - **Android**: paquete `cl.gastos.app` y la huella SHA-1 con que se firma el APK (`apksigner verify --print-certs`).
   - **Aplicación web** (sin URLs): su *ID de cliente* va en `backend/src/main/resources/application.yml` (`google-client-id`) y, el mismo, como `GOOGLE_CLIENT_ID` en `mobile/local.properties`. Es público; el *secreto* no se usa.
3. Vuelve a desplegar el backend y a compilar la app. En tu teléfono, toca **Ajustes → Vincular mi Google**.

Con el identificador vacío, la app solo muestra la opción de pegar claves. Si al elegir la cuenta aparece un código 16 o 28444, falta el cliente **Android**, o su paquete o huella no coinciden con el APK instalado; los cambios en Google pueden tardar unas horas. Google borra los clientes que pasan 6 meses sin usarse y avisa antes por correo.

### Rotar una clave (si se filtró o cada cierto tiempo)
- **API key del backend:** en Render copia `API_KEY` a `API_KEY_ANTERIOR` y genera una `API_KEY` nueva. Escríbela en la app (*Tengo claves*) y, cuando todo funcione, borra `API_KEY_ANTERIOR`.
- **Token de n8n:** cambia el *Value* de la credencial `Token app gastos - notificaciones` (o `- chat`) y escribe el nuevo en la app. Los webhooks quedan protegidos en cuanto guardas la credencial.
- **Secret key de Supabase:** crea una nueva en *API Keys*, actualiza la credencial `Supabase secret key` en n8n y luego elimina la anterior.
- **Contraseña de la base de datos:** `alter role gastos_api with password '...'` y actualiza `DATABASE_PASSWORD` en Render.

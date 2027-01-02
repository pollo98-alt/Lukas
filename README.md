# Lukas 💸

**App Android que registra tus gastos sola.** Lee las notificaciones de compra del banco, una IA las clasifica y te muestra en qué se va tu plata y qué te conviene recortar.

| Inicio | Gráficos | Asistente | Historial |
|:---:|:---:|:---:|:---:|
| <img src="capturas/inicio.png" width="200" alt="Pantalla de inicio con el total del mes, el saldo y consejos"> | <img src="capturas/graficos.png" width="200" alt="Gráfico de gasto por categoría y ritmo del mes"> | <img src="capturas/asistente.png" width="200" alt="Chat donde el asistente sugiere qué gastos recortar"> | <img src="capturas/historial.png" width="200" alt="Lista de movimientos agrupados por día"> |

<p align="center"><a href="capturas/Lukas-promo.mp4"><img src="capturas/avance.gif" width="270" alt="Avance del video: la app registrando una compra, ocultando montos y respondiendo preguntas"></a><br>▶️ <a href="capturas/Lukas-promo.mp4"><b>Ver el video completo (40 s)</b></a></p>

<sub>Las capturas y el video son de la versión demo: todos los datos son inventados.</sub>

## Qué hace
- **Registro automático** de compras, transferencias recibidas y pagos de tarjeta desde las notificaciones del banco. Si no hay internet, quedan en una cola y se envían después.
- **Clasificación con IA** en categorías, con la **API de Gemini** de Google. Las notificaciones claras se resuelven con reglas, sin gastar cuota de IA.
- **Aprende de ti:** si corriges dos veces la categoría de un comercio, la aplica sola desde entonces y arregla las compras anteriores.
- **Consejos y proyección:** avisa de gastos hormiga, categorías que suben, suscripciones y presupuestos por superar.
- **Cobros fijos:** reconoce suscripciones y cuentas que se repiten, y avisa dos días antes de cada cobro.
- **Asistente** al que le preguntas por tus gastos en lenguaje normal, también con la API de Gemini.
- **Comprobantes de transferencia:** compartes la imagen y el texto se lee en el propio teléfono (OCR).
- **Se entra con Google:** el dueño autoriza a cada persona por su Gmail y cada una ve solo sus datos.
- **Se actualiza sola**, comprobando la huella SHA-256 de cada versión antes de instalar.

## Cómo está armada
```mermaid
flowchart LR
  B[Notificación del banco] --> A[App Android<br/>cola local]
  A -- token por usuario --> N[n8n<br/>validación y límites]
  N -- solo lo dudoso --> G[API de Gemini]
  N --> S[(Supabase<br/>PostgreSQL)]
  S --> J[API Spring Boot<br/>análisis y consejos]
  J -- API key por usuario --> A
```

| Parte | Tecnologías | Carpeta |
|---|---|---|
| App | Kotlin, Jetpack Compose, Credential Manager, WorkManager, ML Kit, Android Keystore | [`mobile/`](mobile) |
| API | Java 21, Spring Boot 3.5, JDBC, Docker | [`backend/`](backend) |
| Automatización e IA | n8n, JavaScript, API de Gemini | [`n8n/`](n8n) |
| Base de datos | PostgreSQL (Supabase), funciones y triggers SQL | [`database/`](database) |

## Uso de la API de Gemini
La app no llama a Gemini directamente: lo hace n8n, así la clave de la API nunca llega al teléfono.

| Para qué | Modelo principal | Modelos de respaldo |
|---|---|---|
| Leer avisos dudosos y elegir la categoría | `gemini-3.5-flash-lite` | `gemini-3.1-flash-lite` |
| Asistente de preguntas | `gemini-3-flash-preview` | `gemini-3.5-flash-lite`, `gemini-3.1-flash-lite` |

- **Solo cuando hace falta:** los avisos claros se leen con reglas, sin llamar a la API.
- **Respuesta controlada:** al clasificar, Gemini debe responder con un esquema JSON y sus datos se validan antes de guardarlos.
- **Con respaldo:** si un modelo falla o no tiene cupo, se prueba con el siguiente.
- **Si se llega al límite de uso,** el asistente lo explica y los avisos claros se siguen registrando.

## Decisiones de diseño
- **El texto del banco es un dato, nunca una instrucción.** Se envía delimitado a la IA y la respuesta se fuerza a un esquema JSON, para que una notificación falsa no pueda darle órdenes al modelo.
- **El APK no lleva secretos.** Al entrar, el servidor crea claves solo para ese teléfono, que quedan cifradas con Android Keystore; en la base de datos solo se guarda su hash. Entrar en otro teléfono anula las anteriores.
- **La identidad se comprueba en el servidor.** Revisa la firma, el destinatario y el vencimiento del comprobante de Google, y liga la cuenta a su identificador, no solo al correo. Un Gmail sin autorizar no entra.
- **Mínimo privilegio.** El backend tiene un rol de base de datos propio que solo puede hacer lo que necesita, con RLS activo.
- **Sin duplicados.** Una misma compra puede llegar por el banco, Google Wallet y el correo: se cuenta una vez.
- **Los workflows de n8n se generan desde código** con tests, en vez de editarse a mano.

La seguridad se revisó con OWASP MASVS (app) y OWASP API Security Top 10 (backend y webhooks).

## Probarla
La versión demo usa datos inventados y no necesita servidor, claves ni internet:

```bash
cd mobile
./gradlew assembleDemo   # app/build/outputs/apk/demo/app-demo.apk
```

Para montar el sistema completo: [guía de instalación](docs/instalacion.md).

## Tests
```bash
cd backend && ./mvnw test
node --test n8n/*.test.js
cd mobile && ./gradlew testDebugUnitTest
```

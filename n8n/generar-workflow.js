// Genera los workflows importables en n8n a partir de parser-falabella.js
// Uso: node n8n/generar-workflow.js
// Luego en n8n: Workflows > Import from File.
const fs = require('fs');
const path = require('path');

const SUPABASE_URL = 'https://tuproyectosupabase.supabase.co';
const RENDER_URL = 'https://tu-app.onrender.com';

// Credenciales de n8n (ids de la instancia propia; en otra instancia se cambian con N8N_CRED_*).
// Los valores secretos viven SOLO en n8n: aquí nunca va una clave.
const CREDENCIALES = {
  // Header Auth, Name "apikey", Value = secret key de Supabase
  supabase: { id: process.env.N8N_CRED_SUPABASE || 'ID_CRED_SUPABASE', name: 'Supabase secret key' },
  // Header Auth, Name "X-Webhook-Token": un token distinto para cada webhook (se revocan por separado)
  tokenNotificaciones: { id: process.env.N8N_CRED_TOKEN_NOTIF || 'ID_CRED_TOKEN_NOTIF', name: 'Token app gastos - notificaciones' },
  tokenChat: { id: process.env.N8N_CRED_TOKEN_CHAT || 'ID_CRED_TOKEN_CHAT', name: 'Token app gastos - chat' },
  gemini: { id: 'ID_CRED_GEMINI', name: 'Google Gemini(PaLM) Api account' },
  gmail: { id: 'ID_CRED_GMAIL', name: 'Gmail account' },
  drive: { id: process.env.N8N_CRED_DRIVE || 'ID_CRED_DRIVE', name: 'Google Drive account' },
};
// Workflow "Gastos - Avisos de error": manda un correo cuando falla cualquiera de estos
const WORKFLOW_ERRORES = 'ID_WORKFLOW_ERRORES';
// Carpeta "Lukas" de Google Drive donde se guarda cada mes (no es un secreto: sin la credencial no sirve)
const CARPETA_DRIVE = process.env.N8N_CARPETA_DRIVE || 'ID_CARPETA_DRIVE';

/**
 * Ajustes comunes. Seguridad: las ejecuciones exitosas no se guardan (llevan movimientos y textos del banco).
 * En los webhooks tampoco las fallidas: n8n guarda las cabeceras de la petición, con el X-Webhook-Token.
 * Los fallos igual llegan por correo (nodo y mensaje) gracias a errorWorkflow.
 */
const ajustes = ({ guardarErrores }) => ({
  executionOrder: 'v1',
  timezone: 'America/Santiago',
  saveDataSuccessExecution: 'none',
  saveDataErrorExecution: guardarErrores ? 'all' : 'none',
  errorWorkflow: WORKFLOW_ERRORES,
});

/** Quita el bloque EXPORT (solo para Node) de un archivo de lógica. */
const sinExport = (codigo) => codigo.replace(/\/\/ EXPORT-START[\s\S]*?\/\/ EXPORT-END\n?/, '');
const comun = sinExport(fs.readFileSync(path.join(__dirname, 'comun.js'), 'utf8'));
/** Código para un nodo Code: el archivo sin EXPORT y con comun.js en lugar de su bloque IMPORT. */
function logica(archivo) {
  const codigo = sinExport(fs.readFileSync(path.join(__dirname, archivo), 'utf8'));
  return codigo.replace(/\/\/ IMPORT-START[\s\S]*?\/\/ IMPORT-END\n?/, () => comun);
}

/** Quita los comentarios de línea completa: en n8n solo ocupan espacio (la explicación vive en n8n/*.js). */
const sinComentarios = (codigo) => codigo.replace(/^[ \t]*\/\*\*[\s\S]*?\*\/[ \t]*\n/gm, '').replace(/^[ \t]*\/\/.*\n/gm, '');

/**
 * Quita de un nodo Code las funciones y constantes de primer nivel que no usa (ni directa ni indirectamente).
 * Es conservador: si el nombre aparece en cualquier parte del código que sí queda, se conserva.
 */
function soloUsado(codigo) {
  const partes = codigo.split(/^(?=(?:async function|function|const|let) [A-Za-z_$]|return |if \(|for \()/m)
    .map((texto) => ({ texto, nombre: (texto.match(/^(?:async function|function|const|let) ([\w$]+)\b(?! *,)/) || [])[1] }));
  const cola = partes.length - 1;
  const queda = new Set(partes.map((p, i) => (p.nombre && i !== cola && /^(?:async function|function|const [\w$]+ = )/.test(p.texto) && terminaSola(p.texto) ? null : i)).filter((i) => i !== null));
  for (let cambio = true; cambio;) {
    cambio = false;
    const usado = [...queda].map((i) => partes[i].texto).join('\n');
    partes.forEach((p, i) => {
      if (!queda.has(i) && new RegExp('(?<![\\w$])' + p.nombre.replace(/\$/g, '\\$') + '(?![\\w$])').test(usado)) { queda.add(i); cambio = true; }
    });
  }
  return partes.filter((_, i) => queda.has(i)).map((p) => p.texto).join('');
}
/** true si el trozo es solo una declaración completa (nada suelto después que se ejecute). */
const terminaSola = (texto) => {
  try { new Function(texto); } catch { return false; }
  return !/^(?:if|for|while|return|try|await|[\w$.]+\(|[\w$.]+ ?=(?!=))/m.test(texto.replace(/^.*\n?/, ''));
};

/** Código con SOLO estas constantes y funciones: los nodos chicos no necesitan llevar toda la lógica. */
const soloEsto = (cosas) => Object.entries(cosas)
  .map(([nombre, v]) => `const ${nombre} = ${typeof v === 'function' ? v.toString() : JSON.stringify(v)};`).join('\n');

/**
 * Nodo "Preparar respuesta": lo que de verdad pasó en la base (guardado, unido a otro aviso, posible duplicado...).
 * intento: código que obtiene lo que se quiso guardar. entrada: nodo que trae "codigo" (401/429) si no se aceptó.
 */
const nodoRespuesta = (id, position, intento, entrada) => ({
  id, name: 'Preparar respuesta', type: 'n8n-nodes-base.code', typeVersion: 2, position,
  parameters: {
    mode: 'runOnceForEachItem',
    jsCode: `${soloEsto({ respuestaApp: require('./ia-notificacion.js').respuestaApp })}
const intento = ${intento};
const guardado = $('Guardar en Supabase').isExecuted ? $json : null;
return { json: { codigo: $('${entrada}').item.json.codigo || 200, respuesta: respuestaApp(intento, guardado) } };
`,
  },
});
/** Nodo final de los webhooks. 429 si se pasó el límite: la app reintenta más tarde (con 200 la daría por descartada). */
const nodoResponder = (id, position) => ({
  id, name: 'Responder a la app', type: 'n8n-nodes-base.respondToWebhook', typeVersion: 1.1, position,
  parameters: {
    respondWith: 'json', responseBody: '={{ JSON.stringify($json.respuesta) }}',
    options: { responseCode: '={{ $json.codigo }}' },
  },
});

/**
 * Nodo que guarda en Supabase con la función registrar_movimiento (migración 019): responde el estado real.
 * fila: expresión con el movimiento. La secret key va en la credencial Header Auth "Supabase secret key"
 * (Name: apikey), nunca escrita en el nodo: así no queda en los logs de ejecución ni en exportaciones.
 */
function nodoSupabase(id, position, fila) {
  return {
    id, name: 'Guardar en Supabase', type: 'n8n-nodes-base.httpRequest', typeVersion: 4.2,
    position,
    parameters: {
      method: 'POST',
      url: `${SUPABASE_URL}/rest/v1/rpc/registrar_movimiento`,
      authentication: 'genericCredentialType',
      genericAuthType: 'httpHeaderAuth',
      sendHeaders: true,
      headerParameters: {
        parameters: [
          { name: 'Content-Type', value: 'application/json' },
        ],
      },
      sendBody: true,
      specifyBody: 'json',
      jsonBody: `={{ JSON.stringify({ p_fila: ${fila} }) }}`,
      options: {},
    },
    credentials: { httpHeaderAuth: CREDENCIALES.supabase },
    retryOnFail: true,
    maxTries: 5,
    waitBetweenTries: 5000,   // Supabase a veces tarda unos segundos en responder (error 555)
  };
}

const { parsearMonto, elegirMonto, ocultarDatos } = require('./comun.js');
// Del código común, el lector de correos solo usa estas funciones
const parser = soloEsto({ parsearMonto, elegirMonto, ocultarDatos }) + '\n' + sinComentarios(
  sinExport(fs.readFileSync(path.join(__dirname, 'parser-falabella.js'), 'utf8')).replace(/\/\/ IMPORT-START[\s\S]*?\/\/ IMPORT-END\n?/, ''));

const jsCode = `${parser}
// ---------------- n8n ----------------
const salida = [];
for (const item of $input.all()) {
  const c = item.json;
  const r = parsearFalabella(c.html || c.text || c.textAsHtml || c.snippet || '', c.date);
  if (r.error) {
    console.log('Correo ignorado (' + r.error + '):', c.subject);
    continue;
  }
  salida.push({ json: { origen_id: 'gmail:' + c.id, origen: 'gmail', app_origen: 'gmail', usuario_id: 1, ...r } });   // el correo es solo del dueño
}
return salida;
`;

const importarCompras = {
  name: 'Gastos - Importar compras Falabella',
  nodes: [
    {
      id: 'a1', name: 'Cada 15 minutos', type: 'n8n-nodes-base.scheduleTrigger', typeVersion: 1.2,
      position: [0, 0],
      parameters: { rule: { interval: [{ field: 'minutes', minutesInterval: 15 }] } },
    },
    {
      id: 'a2', name: 'Correos Falabella', type: 'n8n-nodes-base.gmail', typeVersion: 2.1,
      position: [220, 0],
      parameters: {
        operation: 'getAll',
        limit: 50,
        simple: false,
        // Para importar el historial: cambia a newer_than:365d y limit 500, ejecuta una vez y vuelve a 2d
        filters: { q: 'from:falabella newer_than:2d' },
        options: {},
      },
      credentials: { gmailOAuth2: CREDENCIALES.gmail },
      // Gmail a veces responde 500 por un problema momentáneo de Google: se reintenta antes de mandar el correo de error
      retryOnFail: true,
      maxTries: 3,
      waitBetweenTries: 5000,
    },
    {
      id: 'a3', name: 'Extraer compra', type: 'n8n-nodes-base.code', typeVersion: 2,
      position: [440, 0],
      parameters: { jsCode },
    },
    nodoSupabase('a4', [660, 0], '$json'),
  ],
  connections: {
    'Cada 15 minutos': { main: [[{ node: 'Correos Falabella', type: 'main', index: 0 }]] },
    'Correos Falabella': { main: [[{ node: 'Extraer compra', type: 'main', index: 0 }]] },
    'Extraer compra': { main: [[{ node: 'Guardar en Supabase', type: 'main', index: 0 }]] },
  },
  // Sin datos de ejecuciones fallidas: llevarían los correos del banco. El fallo igual avisa por correo.
  settings: ajustes({ guardarErrores: false }),
};

const keepAlive = {
  name: 'Gastos - Mantener API despierta',
  nodes: [
    {
      id: 'b1', name: 'Cada 10 minutos', type: 'n8n-nodes-base.scheduleTrigger', typeVersion: 1.2,
      position: [0, 0],
      parameters: { rule: { interval: [{ field: 'minutes', minutesInterval: 10 }] } },
    },
    {
      // /health hace "select 1" en Supabase: mantiene despiertos Render Y la base de datos
      id: 'b2', name: 'Ping /health', type: 'n8n-nodes-base.httpRequest', typeVersion: 4.2,
      position: [220, 0],
      parameters: { url: `${RENDER_URL}/health`, options: { timeout: 90000 } },
      retryOnFail: true,
      maxTries: 3,
      waitBetweenTries: 5000,
    },
  ],
  connections: {
    'Cada 10 minutos': { main: [[{ node: 'Ping /health', type: 'main', index: 0 }]] },
  },
  settings: ajustes({ guardarErrores: true }),
};

// ---------------------------------------------------------------------------
// Utilidades comunes de los flujos con IA
// ---------------------------------------------------------------------------
const siVerdadero = (id, name, expr, position) => ({
  id, name, type: 'n8n-nodes-base.if', typeVersion: 2, position,
  parameters: {
    conditions: {
      options: { caseSensitive: true, leftValue: '', typeValidation: 'strict' },
      conditions: [{ id, leftValue: `={{ ${expr} }}`, rightValue: true,
        operator: { type: 'boolean', operation: 'true', singleValue: true } }],
      combinator: 'and',
    },
    options: {},
  },
});

/**
 * Llamada a Gemini con la credencial de n8n. Con "respaldo" activado, si falla (p. ej. 429: cupo diario agotado)
 * el error sale por la 2.ª salida y se conecta al siguiente modelo de la cadena.
 */
const nodoGemini = (id, name, modelo, position, cuerpo, respaldo, timeout = 60000) => ({
  id, name, type: 'n8n-nodes-base.httpRequest', typeVersion: 4.2, position,
  parameters: {
    method: 'POST',
    url: `https://generativelanguage.googleapis.com/v1beta/models/${modelo}:generateContent`,
    authentication: 'predefinedCredentialType',
    nodeCredentialType: 'googlePalmApi',
    sendBody: true, specifyBody: 'json', jsonBody: `={{ JSON.stringify(${cuerpo}) }}`,
    options: { timeout },
  },
  credentials: { googlePalmApi: CREDENCIALES.gemini },
  ...(respaldo ? { onError: 'continueErrorOutput' } : { retryOnFail: true, maxTries: 2, waitBetweenTries: 3000 }),
});

/** El último de una cadena de modelos: si también falla, su error sigue por la salida normal (no corta el flujo). */
const nodoUltimoRecurso = ({ retryOnFail, maxTries, waitBetweenTries, ...nodo }) => ({ ...nodo, onError: 'continueRegularOutput' });

const a = (node, index = 0) => ({ node, type: 'main', index });

/**
 * MULTIUSUARIO: ¿de quién es el X-Webhook-Token? Supabase lo compara por hash SHA-256 (función usuario_por_token)
 * y responde {"usuario_id": N} o {"usuario_id": null}. Cada persona tiene sus propios tokens (crear_claves_usuario).
 */
const nodoIdentificar = (id, webhook, tipo, position) => ({
  id, name: 'Identificar usuario', type: 'n8n-nodes-base.httpRequest', typeVersion: 4.2, position,
  parameters: {
    method: 'POST',
    url: `${SUPABASE_URL}/rest/v1/rpc/usuario_por_token`,
    authentication: 'genericCredentialType',
    genericAuthType: 'httpHeaderAuth',
    sendBody: true,
    specifyBody: 'json',
    jsonBody: `={{ JSON.stringify({ p_token: String($('${webhook}').item.json.headers['x-webhook-token'] || ''), p_tipo: '${tipo}' }) }}`,
    options: {},
  },
  credentials: { httpHeaderAuth: CREDENCIALES.supabase },
  retryOnFail: true, maxTries: 3, waitBetweenTries: 2000,
});

// ---------------------------------------------------------------------------
// Notificaciones de la app Android → (reglas o Gemini Flash Lite) → Supabase  (flujo principal)
// ---------------------------------------------------------------------------
const logicaIA = sinComentarios(logica('ia-notificacion.js'));
const ia = require('./ia-notificacion.js');
const { MODELOS_CLASIFICAR, CATEGORIAS, detalleDe, limpiarComercio, construirFila, armarTransaccion, completarCategoria } = ia;
const { BANCOS, nombreBanco } = require('./comun.js');

const notificacionesIA = {
  name: 'Gastos - Notificaciones con IA',
  nodes: [
    {
      id: 'c1', name: 'Recibir notificación', type: 'n8n-nodes-base.webhook', typeVersion: 2, position: [0, 0],
      parameters: {
        // Sin credencial de n8n: el token se valida por usuario en "Identificar usuario"
        httpMethod: 'POST', path: 'gastos-notificacion', responseMode: 'responseNode', options: {},
      },
    },
    nodoIdentificar('c11', 'Recibir notificación', 'notificaciones', [110, 160]),
    {
      // Valida la entrada, intenta leer la notificación SIN IA y, si hace falta, arma la consulta a Gemini
      id: 'c2', name: 'Preparar consulta', type: 'n8n-nodes-base.code', typeVersion: 2, position: [220, 0],
      // (antes que nada, el límite de peticiones)
      parameters: {
        mode: 'runOnceForEachItem',
        jsCode: `${logicaIA}
const usuario = $json.usuario_id;
if (!usuario) return { json: { valida: false, codigo: 401, detalle: 'No autorizado' } };
const limite = revisarLimite($getWorkflowStaticData('global'), limitesDe(LIMITES_NOTIFICACION, usuario));
if (!limite.permitido) return { json: { valida: false, codigo: 429, detalle: limite.detalle } };
const r = preparar($('Recibir notificación').item.json.body);
if (r.fila) r.fila.usuario_id = usuario;
return { json: { ...r, usuario_id: usuario } };
`,
      },
    },
    // Seguridad: nada inválido llega a Gemini ni a Supabase
    siVerdadero('c8', '¿Entrada válida?', '$json.valida', [440, 0]),
    // Ahorro de cuota: lo que el lector entendió va directo a Supabase, sin gastar consultas de Gemini
    siVerdadero('c9', '¿Se entendió sin IA?', '$json.directo', [660, -100]),
    // Se entendió la compra pero no qué vende el comercio: primero lo que la base ya sabe y, si no, la IA.
    // Si algo de esto falla, la compra se guarda igual (la base le pone "Otros").
    siVerdadero('c12', '¿Falta la categoría?', '$json.faltaCategoria === true', [880, -300]),
    {
      id: 'c13', name: 'Buscar categoría', type: 'n8n-nodes-base.httpRequest', typeVersion: 4.2, position: [1100, -400],
      parameters: {
        method: 'POST',
        url: `${SUPABASE_URL}/rest/v1/rpc/categoria_conocida`,
        authentication: 'genericCredentialType',
        genericAuthType: 'httpHeaderAuth',
        sendBody: true,
        specifyBody: 'json',
        jsonBody: '={{ JSON.stringify({ p_usuario: $json.usuario_id, p_comercio: $json.fila.comercio }) }}',
        options: { timeout: 10000 },
      },
      credentials: { httpHeaderAuth: CREDENCIALES.supabase },
      onError: 'continueRegularOutput',
    },
    siVerdadero('c14', '¿Comercio conocido?', '!!$json.categoria', [1320, -400]),
    nodoGemini('c15', 'Preguntar categoría', MODELOS_CLASIFICAR[0], [1540, -300],
      "$('Preparar consulta').item.json.consultaCategoria", true, 15000),
    nodoUltimoRecurso(nodoGemini('c16', 'Preguntar categoría (respaldo)', MODELOS_CLASIFICAR[1], [1760, -200],
      "$('Preparar consulta').item.json.consultaCategoria", false, 15000)),
    {
      id: 'c17', name: 'Completar categoría', type: 'n8n-nodes-base.code', typeVersion: 2, position: [1980, -400],
      parameters: {
        mode: 'runOnceForEachItem',
        jsCode: `${soloEsto({ CATEGORIAS, detalleDe, completarCategoria })}
return { json: completarCategoria($('Preparar consulta').item.json.fila, $json) };
`,
      },
    },
    nodoGemini('c3', 'Analizar con Gemini', MODELOS_CLASIFICAR[0], [880, 0], '$json.consulta', true),
    nodoGemini('c10', 'Analizar (respaldo)', MODELOS_CLASIFICAR[1], [1100, 160],
      "$('Preparar consulta').item.json.consulta", false),
    {
      id: 'c4', name: 'Armar transacción', type: 'n8n-nodes-base.code', typeVersion: 2, position: [1320, 0],
      parameters: {
        mode: 'runOnceForEachItem',
        jsCode: `${soloEsto({ CATEGORIAS, BANCOS, nombreBanco, limpiarComercio, ocultarDatos, construirFila, detalleDe, armarTransaccion })}
const r = armarTransaccion($('Preparar consulta').item.json.notificacion, $json);
if (r.fila) r.fila.usuario_id = $('Preparar consulta').item.json.usuario_id;
return { json: r };
`,
      },
    },
    siVerdadero('c5', '¿Es compra?', '$json.guardar', [1540, 0]),
    nodoSupabase('c6', [1760, -100], '$json.fila'),
    nodoRespuesta('c18', [1980, 0], "$('Armar transacción').isExecuted ? $('Armar transacción').item.json"
      + " : $('Completar categoría').isExecuted ? $('Completar categoría').item.json : $('Preparar consulta').item.json", 'Preparar consulta'),
    nodoResponder('c7', [2200, 0]),
  ],
  connections: {
    'Recibir notificación': { main: [[a('Identificar usuario')]] },
    'Identificar usuario': { main: [[a('Preparar consulta')]] },
    'Preparar consulta': { main: [[a('¿Entrada válida?')]] },
    '¿Entrada válida?': { main: [[a('¿Se entendió sin IA?')], [a('Preparar respuesta')]] },
    '¿Se entendió sin IA?': { main: [[a('¿Falta la categoría?')], [a('Analizar con Gemini')]] },
    '¿Falta la categoría?': { main: [[a('Buscar categoría')], [a('Guardar en Supabase')]] },
    'Buscar categoría': { main: [[a('¿Comercio conocido?')]] },
    '¿Comercio conocido?': { main: [[a('Completar categoría')], [a('Preguntar categoría')]] },
    'Preguntar categoría': { main: [[a('Completar categoría')], [a('Preguntar categoría (respaldo)')]] },
    'Preguntar categoría (respaldo)': { main: [[a('Completar categoría')]] },
    'Completar categoría': { main: [[a('Guardar en Supabase')]] },
    'Analizar con Gemini': { main: [[a('Armar transacción')], [a('Analizar (respaldo)')]] },
    'Analizar (respaldo)': { main: [[a('Armar transacción')]] },
    'Armar transacción': { main: [[a('¿Es compra?')]] },
    '¿Es compra?': { main: [[a('Guardar en Supabase')], [a('Preparar respuesta')]] },
    'Guardar en Supabase': { main: [[a('Preparar respuesta')]] },
    'Preparar respuesta': { main: [[a('Responder a la app')]] },
  },
  settings: ajustes({ guardarErrores: false }),
};

// ---------------------------------------------------------------------------
// Asistente IA: la app le pregunta a Gemini sobre tus gastos (cadena de modelos para no quedarse sin cupo)
// ---------------------------------------------------------------------------
const logicaChat = logica('ia-chat.js');
const { MODELOS_CHAT, MAX_FILAS_CHAT } = require('./ia-chat.js');
const NOMBRES_CHAT = ['Preguntar a Gemini', 'Gemini respaldo 1', 'Gemini respaldo 2'];
const nodosChat = MODELOS_CHAT.map((modelo, i) => {
  const ultimo = i === MODELOS_CHAT.length - 1;
  const nodo = nodoGemini(`d6${i}`, NOMBRES_CHAT[i], modelo, [1100 + i * 220, -100 + i * 120],
    "$('Preparar consulta').item.json.consulta", !ultimo, 30000);
  // El último: si también falla, su error llega a "Extraer respuesta" para avisar que se llegó al límite
  if (ultimo) { delete nodo.retryOnFail; delete nodo.maxTries; delete nodo.waitBetweenTries; nodo.onError = 'continueRegularOutput'; }
  return nodo;
});
const conexionesChat = Object.fromEntries(NOMBRES_CHAT.map((n, i) => [n, {
  main: i < NOMBRES_CHAT.length - 1 ? [[a('Extraer respuesta')], [a(NOMBRES_CHAT[i + 1])]] : [[a('Extraer respuesta')]],
}]));

const chatIA = {
  name: 'Gastos - Asistente IA',
  nodes: [
    {
      id: 'd1', name: 'Recibir pregunta', type: 'n8n-nodes-base.webhook', typeVersion: 2, position: [0, 0],
      // Sin credencial de n8n: el token (propio del asistente) se valida por usuario en "Identificar usuario"
      parameters: { httpMethod: 'POST', path: 'gastos-chat', responseMode: 'responseNode', options: {} },
    },
    nodoIdentificar('d11', 'Recibir pregunta', 'chat', [110, 160]),
    {
      id: 'd2', name: 'Validar pregunta', type: 'n8n-nodes-base.code', typeVersion: 2, position: [220, 0],
      parameters: {
        mode: 'runOnceForEachItem',
        jsCode: `${logicaChat}
const usuario = $json.usuario_id;
if (!usuario) return { json: { valida: false, codigo: 401, detalle: 'No autorizado' } };
const limite = revisarLimite($getWorkflowStaticData('global'), limitesDe(LIMITES_CHAT, usuario));
if (!limite.permitido) return { json: { valida: false, codigo: 429, detalle: 'Hiciste muchas preguntas seguidas. Espera un rato y vuelve a intentar.' } };
return { json: { ...validarPregunta($('Recibir pregunta').item.json.body), usuario_id: usuario } };
`,
      },
    },
    siVerdadero('d3', '¿Pregunta válida?', '$json.valida', [440, 0]),
    {
      // Saldo base del usuario (el mismo de la tarjeta "Saldo disponible"): sin él la IA confundía el neto del mes con el saldo
      id: 'd41', name: 'Leer saldo', type: 'n8n-nodes-base.httpRequest', typeVersion: 4.2, position: [550, -100],
      parameters: {
        url: `=${SUPABASE_URL}/rest/v1/saldo_base?select=monto,desde`
          + '&usuario_id=eq.{{ Number($json.usuario_id) }}',   // solo el saldo de quien pregunta
        authentication: 'genericCredentialType',
        genericAuthType: 'httpHeaderAuth',
        options: {},
      },
      credentials: { httpHeaderAuth: CREDENCIALES.supabase },
      alwaysOutputData: true,   // sin saldo configurado igual se responde
      retryOnFail: true,
      maxTries: 5,
      waitBetweenTries: 5000,
    },
    {
      id: 'd4', name: 'Leer movimientos', type: 'n8n-nodes-base.httpRequest', typeVersion: 4.2, position: [770, -100],
      parameters: {
        // Desde hace 90 días o desde la fecha del saldo base, lo que sea más antiguo (para calcular el saldo completo)
        url: `=${SUPABASE_URL}/rest/v1/transacciones?select=id,fecha,tipo,monto,moneda,comercio,categoria,reembolso_de`
          + "&usuario_id=eq.{{ Number($('Validar pregunta').item.json.usuario_id) }}"   // solo los movimientos de quien pregunta
          + "&fecha=gte.{{ encodeURIComponent([$('Validar pregunta').item.json.desde, $json.desde ? new Date($json.desde).toISOString() : null].filter(Boolean).sort()[0]) }}"
          + `&order=fecha.desc&limit=${MAX_FILAS_CHAT}`,
        authentication: 'genericCredentialType',
        genericAuthType: 'httpHeaderAuth',
        options: {},
      },
      credentials: { httpHeaderAuth: CREDENCIALES.supabase },
      alwaysOutputData: true,   // sin movimientos igual se responde
      retryOnFail: true,
      maxTries: 5,
      waitBetweenTries: 5000,   // Supabase a veces tarda unos segundos en responder (error 555)
    },
    {
      id: 'd5', name: 'Preparar consulta', type: 'n8n-nodes-base.code', typeVersion: 2, position: [880, -100],
      parameters: {
        mode: 'runOnceForAllItems',
        jsCode: `${logicaChat}
const entrada = $('Validar pregunta').first().json;
const filas = $input.all().map((i) => i.json).filter((f) => f && f.fecha);
const base = $('Leer saldo').first().json;
return [{ json: { consulta: prepararChat(entrada, filas, new Date(), base, filas.length < MAX_FILAS_CHAT) } }];
`,
      },
    },
    ...nodosChat,
    {
      id: 'd7', name: 'Extraer respuesta', type: 'n8n-nodes-base.code', typeVersion: 2, position: [2100, -100],
      parameters: { mode: 'runOnceForEachItem', jsCode: `${logicaChat}\nreturn { json: extraerRespuesta($json) };\n` },
    },
    {
      id: 'd8', name: 'Responder a la app', type: 'n8n-nodes-base.respondToWebhook', typeVersion: 1.1, position: [2320, 0],
      parameters: {
        respondWith: 'json',
        responseBody: "={{ JSON.stringify($json.respuesta ? { ok: $json.ok, respuesta: $json.respuesta } : { ok: false, respuesta: $json.detalle }) }}",
        options: { responseCode: "={{ $('Validar pregunta').item.json.codigo || 200 }}" },
      },
    },
  ],
  connections: {
    'Recibir pregunta': { main: [[a('Identificar usuario')]] },
    'Identificar usuario': { main: [[a('Validar pregunta')]] },
    'Validar pregunta': { main: [[a('¿Pregunta válida?')]] },
    '¿Pregunta válida?': { main: [[a('Leer saldo')], [a('Responder a la app')]] },
    'Leer saldo': { main: [[a('Leer movimientos')]] },
    'Leer movimientos': { main: [[a('Preparar consulta')]] },
    'Preparar consulta': { main: [[a(NOMBRES_CHAT[0])]] },
    ...conexionesChat,
    'Extraer respuesta': { main: [[a('Responder a la app')]] },
  },
  // Las preguntas, tus movimientos y el token no quedan guardados en el historial de ejecuciones
  settings: ajustes({ guardarErrores: false }),
};

// ---------------------------------------------------------------------------
// Comprobantes de transferencia: la app comparte el texto del comprobante (leído en el teléfono) → reglas → Supabase
// ---------------------------------------------------------------------------
const logicaComprobante = logica('comprobante.js');

const comprobantes = {
  name: 'Gastos - Comprobantes de transferencia',
  nodes: [
    {
      id: 'e1', name: 'Recibir comprobante', type: 'n8n-nodes-base.webhook', typeVersion: 2, position: [0, 0],
      // Mismo token que las notificaciones (lo envía la misma cola de la app), validado por usuario
      parameters: { httpMethod: 'POST', path: 'gastos-comprobante', responseMode: 'responseNode', options: {} },
    },
    nodoIdentificar('e11', 'Recibir comprobante', 'notificaciones', [110, 160]),
    {
      id: 'e2', name: 'Leer comprobante', type: 'n8n-nodes-base.code', typeVersion: 2, position: [220, 0],
      parameters: {
        mode: 'runOnceForEachItem',
        jsCode: `${logicaComprobante}
const usuario = $json.usuario_id;
if (!usuario) return { json: { guardar: false, codigo: 401, detalle: 'No autorizado' } };
const limite = revisarLimite($getWorkflowStaticData('global'), limitesDe(LIMITES_COMPROBANTE, usuario));
if (!limite.permitido) return { json: { guardar: false, codigo: 429, detalle: limite.detalle } };
const r = procesarComprobante($('Recibir comprobante').item.json.body);
if (r.fila) r.fila.usuario_id = usuario;
return { json: r };
`,
      },
    },
    siVerdadero('e3', '¿Guardar?', '$json.guardar', [440, 0]),
    nodoSupabase('e4', [660, -100], '$json.fila'),
    nodoRespuesta('e6', [880, 0], "$('Leer comprobante').item.json", 'Leer comprobante'),
    nodoResponder('e5', [1100, 0]),
  ],
  connections: {
    'Recibir comprobante': { main: [[a('Identificar usuario')]] },
    'Identificar usuario': { main: [[a('Leer comprobante')]] },
    'Leer comprobante': { main: [[a('¿Guardar?')]] },
    '¿Guardar?': { main: [[a('Guardar en Supabase')], [a('Preparar respuesta')]] },
    'Guardar en Supabase': { main: [[a('Preparar respuesta')]] },
    'Preparar respuesta': { main: [[a('Responder a la app')]] },
  },
  settings: ajustes({ guardarErrores: false }),
};

// ---------------------------------------------------------------------------
// Exportar el mes a Google Drive: el día 1 de cada mes, el mes anterior (respaldo + dataset para ML)
// ---------------------------------------------------------------------------
const logicaExportar = logica('exportar-mes.js');
const archivoMes = (id, nombre, position, operacion, archivo, hoja) => [
  {
    id: `${id}a`, name: `Filas ${nombre}`, type: 'n8n-nodes-base.code', typeVersion: 2, position,
    parameters: {
      mode: 'runOnceForAllItems',
      // Un archivo vacío también se sube (así se ve que ese mes no hubo movimientos)
      jsCode: `const filas = $('Preparar archivos').first().json.${nombre};\nreturn (filas.length ? filas : [{ sin_movimientos: true }]).map((f) => ({ json: f }));\n`,
    },
  },
  {
    id: `${id}b`, name: `Archivo ${nombre}`, type: 'n8n-nodes-base.convertToFile', typeVersion: 1.1,
    position: [position[0] + 220, position[1]],
    parameters: {
      operation: operacion, binaryPropertyName: 'data',
      options: { fileName: archivo, ...(hoja ? { sheetName: hoja } : { addBOM: true }) },
    },
  },
  {
    id: `${id}c`, name: `Subir ${nombre}`, type: 'n8n-nodes-base.googleDrive', typeVersion: 3,
    position: [position[0] + 440, position[1]],
    parameters: {
      resource: 'file', operation: 'upload', inputDataFieldName: 'data', name: archivo,
      driveId: { __rl: true, mode: 'list', value: 'My Drive' },
      folderId: { __rl: true, mode: 'id', value: "={{ $('Crear carpeta del mes').first().json.id }}" },
      options: {},
    },
    credentials: { googleDriveOAuth2Api: CREDENCIALES.drive },
    retryOnFail: true, maxTries: 3, waitBetweenTries: 5000,
  },
];

const exportarMes = {
  name: 'Gastos - Exportar mes a Drive',
  nodes: [
    {
      id: 'f1', name: 'El día 1 a las 8:00', type: 'n8n-nodes-base.scheduleTrigger', typeVersion: 1.2, position: [0, 0],
      parameters: { rule: { interval: [{ field: 'cronExpression', expression: '0 8 1 * *' }] } },
    },
    {
      id: 'f2', name: 'Mes a exportar', type: 'n8n-nodes-base.code', typeVersion: 2, position: [220, 0],
      parameters: { mode: 'runOnceForAllItems', jsCode: `${logicaExportar}\nreturn [{ json: mesAExportar() }];\n` },
    },
    {
      id: 'f3', name: 'Leer movimientos del mes', type: 'n8n-nodes-base.httpRequest', typeVersion: 4.2, position: [440, 0],
      parameters: {
        url: `=${SUPABASE_URL}/rest/v1/transacciones?select=id,fecha,tipo,monto,moneda,comercio,categoria,categoria_manual,tarjeta,origen,app_origen,reembolso_de`
          + '&usuario_id=eq.1'   // la exportación a tu Drive es solo de tus movimientos
          + '&fecha=gte.{{ encodeURIComponent($json.desde) }}&fecha=lt.{{ encodeURIComponent($json.hasta) }}&order=fecha.asc&limit=10000',
        authentication: 'genericCredentialType',
        genericAuthType: 'httpHeaderAuth',
        options: {},
      },
      credentials: { httpHeaderAuth: CREDENCIALES.supabase },
      alwaysOutputData: true,   // un mes sin movimientos igual genera sus archivos
      retryOnFail: true, maxTries: 5, waitBetweenTries: 5000,
    },
    {
      id: 'f4', name: 'Preparar archivos', type: 'n8n-nodes-base.code', typeVersion: 2, position: [660, 0],
      parameters: {
        mode: 'runOnceForAllItems',
        jsCode: `${logicaExportar}
const rango = $('Mes a exportar').first().json;
const filas = $input.all().map((i) => i.json);
return [{ json: { ...rango, ...prepararExportacion(filas, rango) } }];
`,
      },
    },
    {
      id: 'f5', name: 'Crear carpeta del mes', type: 'n8n-nodes-base.googleDrive', typeVersion: 3, position: [880, 0],
      parameters: {
        resource: 'folder', operation: 'create', name: '={{ $json.etiqueta }}',
        driveId: { __rl: true, mode: 'list', value: 'My Drive' },
        folderId: { __rl: true, mode: 'id', value: CARPETA_DRIVE },
        options: {},
      },
      credentials: { googleDriveOAuth2Api: CREDENCIALES.drive },
      retryOnFail: true, maxTries: 3, waitBetweenTries: 5000,
    },
    ...archivoMes('g', 'movimientos', [1100, -200], 'xlsx', 'movimientos.xlsx', 'Movimientos'),
    ...archivoMes('h', 'resumen', [1100, 0], 'xlsx', 'resumen.xlsx', 'Resumen'),
    ...archivoMes('i', 'dataset', [1100, 200], 'csv', 'dataset.csv', null),
  ],
  connections: {
    'El día 1 a las 8:00': { main: [[a('Mes a exportar')]] },
    'Mes a exportar': { main: [[a('Leer movimientos del mes')]] },
    'Leer movimientos del mes': { main: [[a('Preparar archivos')]] },
    'Preparar archivos': { main: [[a('Crear carpeta del mes')]] },
    'Crear carpeta del mes': { main: [[a('Filas movimientos'), a('Filas resumen'), a('Filas dataset')]] },
    ...Object.fromEntries(['movimientos', 'resumen', 'dataset'].flatMap((n) => [
      [`Filas ${n}`, { main: [[a(`Archivo ${n}`)]] }],
      [`Archivo ${n}`, { main: [[a(`Subir ${n}`)]] }],
    ])),
  },
  // No guarda datos de ejecuciones (ni las manuales): llevan todos tus movimientos del mes. Si falla, llega el correo.
  settings: { ...ajustes({ guardarErrores: false }), saveManualExecutions: false },
};

for (const [archivo, wf] of [
  ['notificaciones-ia.json', notificacionesIA],
  ['asistente-ia.json', chatIA],
  ['importar-compras.json', importarCompras],
  ['keep-alive.json', keepAlive],
  ['comprobantes.json', comprobantes],
  ['exportar-mes.json', exportarMes],
]) {
  for (const n of wf.nodes) {
    if (n.parameters.jsCode) n.parameters.jsCode = soloUsado(sinComentarios(n.parameters.jsCode)).replace(/\n{3,}/g, '\n\n').trimStart();
  }
  fs.writeFileSync(path.join(__dirname, archivo), JSON.stringify(wf, null, 2) + '\n');
  console.log('Generado n8n/' + archivo);
}

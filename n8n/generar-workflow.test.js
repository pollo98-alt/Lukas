// Ejecutar: node --test n8n/*.test.js
// Comprueba los workflows generados: sin secretos, con credenciales, ajustes seguros y nodos Code que funcionan.
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const { execFileSync } = require('child_process');

execFileSync(process.execPath, [path.join(__dirname, 'generar-workflow.js')], { stdio: 'ignore' });
const leer = (f) => JSON.parse(fs.readFileSync(path.join(__dirname, f), 'utf8'));
const WF = {
  notificaciones: leer('notificaciones-ia.json'),
  asistente: leer('asistente-ia.json'),
  importar: leer('importar-compras.json'),
  keepAlive: leer('keep-alive.json'),
  comprobantes: leer('comprobantes.json'),
  exportar: leer('exportar-mes.json'),
};
const nodo = (wf, nombre) => wf.nodes.find((n) => n.name === nombre);

/**
 * Ejecuta el código de un nodo Code como lo haría n8n (modo "una vez por ítem"), después de "Identificar usuario":
 * $json = { usuario_id } (null si el token no es de nadie) y el cuerpo llega desde el nodo webhook.
 */
function ejecutarCode(wf, nombre, usuario, body, estadoGlobal) {
  const fn = new Function('$json', '$', '$getWorkflowStaticData', nodo(wf, nombre).parameters.jsCode);
  return fn({ usuario_id: usuario }, () => ({ item: { json: { body } } }), () => estadoGlobal).json;
}

test('ningún workflow lleva claves escritas a mano', () => {
  for (const [nombre, wf] of Object.entries(WF)) {
    const texto = JSON.stringify(wf);
    assert.doesNotMatch(texto, /sb_secret_|sb_publishable_|eyJhbGci/, nombre);
    for (const n of wf.nodes) {
      const cabeceras = (n.parameters.headerParameters && n.parameters.headerParameters.parameters) || [];
      assert.ok(!cabeceras.some((h) => /apikey|authorization|token/i.test(h.name)), `${nombre}/${n.name}`);
    }
  }
});

test('Supabase con credencial; cada webhook identifica al usuario por su propio tipo de token', () => {
  for (const [wf, nombre] of [[WF.notificaciones, 'Guardar en Supabase'], [WF.importar, 'Guardar en Supabase'],
    [WF.asistente, 'Leer movimientos'], [WF.notificaciones, 'Identificar usuario']]) {
    const n = nodo(wf, nombre);
    assert.equal(n.parameters.authentication, 'genericCredentialType');
    assert.equal(n.credentials.httpHeaderAuth.name, 'Supabase secret key');
  }
  for (const [wf, webhook, tipo] of [[WF.notificaciones, 'Recibir notificación', 'notificaciones'],
    [WF.asistente, 'Recibir pregunta', 'chat'], [WF.comprobantes, 'Recibir comprobante', 'notificaciones']]) {
    // El webhook pasa SIEMPRE por "Identificar usuario" antes de hacer cualquier cosa
    assert.deepEqual(wf.connections[webhook].main[0].map((c) => c.node), ['Identificar usuario']);
    const id = nodo(wf, 'Identificar usuario').parameters;
    assert.match(id.url, /rpc\/usuario_por_token$/);
    assert.match(id.jsonBody, new RegExp(`p_tipo: '${tipo}'`));
    assert.match(id.jsonBody, new RegExp(`\\$\\('${webhook}'\\)`));
  }
  // El asistente solo lee los movimientos de quien pregunta; la exportación, solo los del dueño
  assert.match(nodo(WF.asistente, 'Leer movimientos').parameters.url,
    /usuario_id=eq\.\{\{ Number\(\$\('Validar pregunta'\)\.item\.json\.usuario_id\) \}\}/);
  // ...y solo el saldo base de quien pregunta
  assert.match(nodo(WF.asistente, 'Leer saldo').parameters.url, /saldo_base\?.*usuario_id=eq\.\{\{ Number\(\$json\.usuario_id\) \}\}/);
  assert.equal(nodo(WF.asistente, 'Leer saldo').credentials.httpHeaderAuth.name, 'Supabase secret key');
  assert.match(nodo(WF.exportar, 'Leer movimientos del mes').parameters.url, /usuario_id=eq\.1&/);
});

test('sin usuario (token desconocido) los webhooks responden 401 sin hacer nada', () => {
  assert.deepEqual(pick(ejecutarCode(WF.notificaciones, 'Preparar consulta', null, {}, {})), [false, 401]);
  assert.deepEqual(pick(ejecutarCode(WF.asistente, 'Validar pregunta', null, { pregunta: 'hola' }, {})), [false, 401]);
  const c = ejecutarCode(WF.comprobantes, 'Leer comprobante', null, {}, {});
  assert.deepEqual([c.guardar, c.codigo], [false, 401]);
});

const pick = (r) => [r.valida, r.codigo];

test('ajustes: sin datos de ejecuciones exitosas, webhooks sin datos de errores y aviso de errores por correo', () => {
  for (const wf of Object.values(WF)) {
    assert.equal(wf.settings.saveDataSuccessExecution, 'none', wf.name);
    assert.equal(wf.settings.errorWorkflow, 'ID_WORKFLOW_ERRORES', wf.name);
  }
  assert.equal(WF.notificaciones.settings.saveDataErrorExecution, 'none');
  assert.equal(WF.asistente.settings.saveDataErrorExecution, 'none');
  assert.equal(WF.comprobantes.settings.saveDataErrorExecution, 'none');
});

test('webhook de comprobantes: token, límite de peticiones y fila de transferencia', () => {
  assert.equal(nodo(WF.comprobantes, 'Recibir comprobante').parameters.path, 'gastos-comprobante');
  assert.equal(nodo(WF.comprobantes, 'Guardar en Supabase').credentials.httpHeaderAuth.name, 'Supabase secret key');
  const estado = {};
  const hoy = new Date();
  const f = `${hoy.getDate()}/${hoy.getMonth() + 1}/${hoy.getFullYear()}`;
  const texto = `Transferencia Realizada
$5.000
Origen | ANA ROJAS
Destinatario | juan diaz
Fecha | ${f}
Hora | 10:00:00
Nº de operación | 123456789`;
  const body = { id: 'comp:' + 'd'.repeat(32), texto, recibida_en: hoy.toISOString() };
  const r = ejecutarCode(WF.comprobantes, 'Leer comprobante', 2, body, estado);
  assert.equal(r.guardar, true, r.detalle);
  assert.equal(r.fila.categoria, 'Transferencias');
  assert.equal(r.fila.usuario_id, 2);   // se guarda a nombre de quien la compartió
  estado.limites['comp-10min-u2'].n = 1e6;
  const limitado = ejecutarCode(WF.comprobantes, 'Leer comprobante', 2, body, estado);
  assert.deepEqual([limitado.guardar, limitado.codigo], [false, 429]);
  // El límite es por usuario: el usuario 1 no se ve afectado
  assert.equal(ejecutarCode(WF.comprobantes, 'Leer comprobante', 1, body, estado).guardar, true);
});

test('importar compras marca el origen gmail (necesario para descartar duplicados)', () => {
  const r = ejecutarCodeTodos(WF.importar, 'Extraer compra', [{
    id: 'abc', date: '2026-11-18T12:00:00Z',
    text: 'Compra por $8.490 en STARBUCKS COSTANERA con tu tarjeta terminada en 4321 el 18/11/2026 a las 10:15',
  }]);
  assert.equal(r.length, 1);
  assert.equal(r[0].json.app_origen, 'gmail');
  assert.equal(r[0].json.origen_id, 'gmail:abc');
});

function ejecutarCodeTodos(wf, nombre, items) {
  const fn = new Function('$input', 'console', nodo(wf, nombre).parameters.jsCode);
  return fn({ all: () => items.map((json) => ({ json })) }, { log() {} });
}

test('webhook de notificaciones: limita las peticiones y responde 429', () => {
  const estado = {};
  const body = { id: 'notif:' + 'b'.repeat(32), paquete: 'cl.android', titulo: 'Compra', texto: 'Compraste $1.000 en LIDER',
    recibida_en: new Date().toISOString() };
  const ok = ejecutarCode(WF.notificaciones, 'Preparar consulta', 2, body, estado);
  assert.equal(ok.valida, true);
  assert.equal(ok.fila.usuario_id, 2);     // la compra queda a nombre del dueño del token
  assert.equal(ok.usuario_id, 2);          // y "Armar transacción" lo hereda si pasa por Gemini
  estado.limites['notif-10min-u2'].n = 1e6;
  const limitado = ejecutarCode(WF.notificaciones, 'Preparar consulta', 2, body, estado);
  assert.deepEqual([limitado.valida, limitado.codigo], [false, 429]);
  assert.equal(ejecutarCode(WF.notificaciones, 'Preparar consulta', 1, body, estado).valida, true);
  const rechazo = responder(WF.notificaciones, { 'Preparar consulta': limitado });
  assert.deepEqual([rechazo.codigo, rechazo.respuesta.guardada], [429, false]);
  // Una app no permitida se rechaza dentro del workflow
  const ajena = ejecutarCode(WF.notificaciones, 'Preparar consulta', 1, { ...body, paquete: 'com.evil.falabella' }, {});
  assert.equal(ajena.valida, false);
});

test('webhook del asistente: limita las preguntas y responde 429', () => {
  const estado = {};
  const ok = ejecutarCode(WF.asistente, 'Validar pregunta', 2, { pregunta: '¿Cuánto gasté?' }, estado);
  assert.deepEqual([ok.valida, ok.usuario_id], [true, 2]);
  estado.limites['chat-10min-u2'].n = 1e6;
  const r = ejecutarCode(WF.asistente, 'Validar pregunta', 2, { pregunta: '¿Cuánto gasté?' }, estado);
  assert.deepEqual([r.valida, r.codigo], [false, 429]);
  assert.match(nodo(WF.asistente, 'Responder a la app').parameters.options.responseCode, /codigo \|\| 200/);
});

test('exportar mes: programado el día 1, carpeta del mes en "Lukas" y tres archivos', () => {
  assert.equal(nodo(WF.exportar, 'El día 1 a las 8:00').parameters.rule.interval[0].expression, '0 8 1 * *');
  assert.equal(nodo(WF.exportar, 'Crear carpeta del mes').parameters.folderId.value, 'ID_CARPETA_DRIVE');
  assert.deepEqual(['movimientos', 'resumen', 'dataset'].map((n) => nodo(WF.exportar, `Subir ${n}`).parameters.name),
    ['movimientos.xlsx', 'resumen.xlsx', 'dataset.csv']);
  const mes = new Function(nodo(WF.exportar, 'Mes a exportar').parameters.jsCode)();
  assert.match(mes[0].json.etiqueta, /^\d{4}-\d{2}$/);
  // Una fecha dentro del mes exportado (el día 1 se exporta el mes anterior, así que "hoy" no sirve)
  const dentroDelMes = new Date(Date.parse(mes[0].json.desde) + 10 * 24 * 3600e3).toISOString();
  // "Preparar archivos" funciona con las filas que devuelve Supabase
  const prep = new Function('$', '$input', nodo(WF.exportar, 'Preparar archivos').parameters.jsCode);
  const r = prep(() => ({ first: () => ({ json: mes[0].json }) }),
    { all: () => [{ json: { id: 1, fecha: dentroDelMes, tipo: 'gasto', monto: '1000', moneda: 'CLP', comercio: 'PAYU UBER TRIP', categoria: 'Transporte' } }] });
  assert.equal(r[0].json.dataset[0].comercio_normalizado, 'uber trip');
  assert.equal(WF.exportar.settings.saveDataErrorExecution, 'none');
});

test('si la compra pasa por Gemini, "Armar transacción" la guarda a nombre del mismo usuario', () => {
  const n = { id: 'notif:' + 'e'.repeat(32), paquete: 'cl.android', titulo: 'x', texto: 'y', recibida_en: new Date().toISOString() };
  const gemini = { candidates: [{ finishReason: 'STOP', content: { parts: [{ text: JSON.stringify({
    tipo: 'compra', monto: 1000, moneda: 'CLP', comercio: 'LIDER', tarjeta: null, categoria: 'Supermercado', motivo: 'ok' }) }] } }] };
  const fn = new Function('$json', '$', nodo(WF.notificaciones, 'Armar transacción').parameters.jsCode);
  const r = fn(gemini, () => ({ item: { json: { notificacion: n, usuario_id: 2 } } })).json;
  assert.equal(r.fila.usuario_id, 2);
});

/** Ejecuta "Preparar respuesta" con las salidas simuladas de los nodos anteriores. guardado: respuesta de Supabase. */
function responder(wf, nodos, guardado) {
  const todos = guardado ? { ...nodos, 'Guardar en Supabase': guardado } : nodos;
  const fn = new Function('$json', '$', nodo(wf, 'Preparar respuesta').parameters.jsCode);
  return fn(guardado || {}, (n) => ({ isExecuted: n in todos, item: { json: todos[n] || {} } })).json;
}

test('la respuesta a la app trae el movimiento completo (monto y nombre entero del comercio) para el aviso', () => {
  const fila = { tipo: 'gasto', monto: 64570, moneda: 'CLP', comercio: 'RESTAURANTE EJEMPLO SANTIAGO CHL',
    categoria: 'Comida y delivery', tarjeta: '1111', banco: 'Banco Falabella', descripcion_original: 'texto del banco' };
  const guardado = { estado: 'guardado', id: 9, tipo: 'gasto', categoria: 'Comida y delivery' };
  const wf = WF.notificaciones;
  const conIA = responder(wf, { 'Armar transacción': { guardar: true, detalle: 'x', fila }, 'Preparar consulta': {} }, guardado);
  assert.equal(conIA.codigo, 200);
  assert.deepStrictEqual(conIA.respuesta.movimiento, { tipo: 'gasto', monto: 64570, moneda: 'CLP',
    comercio: 'RESTAURANTE EJEMPLO SANTIAGO CHL', categoria: 'Comida y delivery', tarjeta: '1111', banco: 'Banco Falabella' });
  const sinIA = responder(wf, { 'Preparar consulta': { directo: true, detalle: 'x', fila } }, guardado).respuesta;
  assert.deepStrictEqual([sinIA.guardada, sinIA.id, sinIA.estado], [true, 9, 'guardado']);
  const unida = responder(wf, { 'Preparar consulta': { directo: true, detalle: 'x', fila } }, { estado: 'unido', id: 3, comercio: 'RESTAURANTE EJEMPLO' }).respuesta;
  assert.deepStrictEqual([unida.guardada, unida.movimiento], [false, null]);
  const descartada = responder(wf, { 'Armar transacción': { guardar: false, detalle: 'Publicidad' }, 'Preparar consulta': {} }).respuesta;
  assert.deepStrictEqual([descartada.movimiento, descartada.detalle], [null, 'Publicidad']);
  const invalida = responder(wf, { 'Preparar consulta': { valida: false, detalle: 'App no permitida' } }).respuesta;
  assert.deepStrictEqual([invalida.ok, invalida.guardada], [false, false]);
  const comp = (r, g) => responder(WF.comprobantes, { 'Leer comprobante': r }, g).respuesta;
  assert.strictEqual(comp({ guardar: true, detalle: 'x', fila }, guardado).movimiento.monto, 64570);
  assert.strictEqual(comp({ guardar: false, detalle: 'no' }).movimiento, null);
});

test('categoría desconocida: base de datos → IA → respaldo, y siempre termina guardando la compra', () => {
  const wf = WF.notificaciones;
  const salidas = (n) => wf.connections[n].main.map((s) => s.map((c) => c.node));
  assert.deepEqual(salidas('¿Falta la categoría?'), [['Buscar categoría'], ['Guardar en Supabase']]);
  assert.deepEqual(salidas('¿Comercio conocido?'), [['Completar categoría'], ['Preguntar categoría']]);
  assert.deepEqual(salidas('Preguntar categoría'), [['Completar categoría'], ['Preguntar categoría (respaldo)']]);
  assert.deepEqual(salidas('Completar categoría'), [['Guardar en Supabase']]);
  assert.equal(nodo(wf, 'Buscar categoría').onError, 'continueRegularOutput');
  assert.equal(nodo(wf, 'Preguntar categoría (respaldo)').onError, 'continueRegularOutput');
  // Todas las conexiones apuntan a nodos que existen
  for (const c of Object.values(wf.connections)) for (const s of c.main) for (const d of s) assert.ok(nodo(wf, d.node), d.node);
  // El nodo Code funciona con el error de Gemini y conserva al dueño de la compra
  const fila = { tipo: 'gasto', monto: 100, comercio: 'X', categoria: null, usuario_id: 4 };
  const fn = new Function('$json', '$', nodo(wf, 'Completar categoría').parameters.jsCode);
  const r = fn({ error: { message: '429' } }, () => ({ item: { json: { fila } } })).json;
  assert.deepEqual([r.fila.usuario_id, r.fila.categoria, r.guardar], [4, null, true]);
});

test('los nodos Code solo llevan la lógica que usan', () => {
  // Leer la pregunta no necesita el prompt de armar la respuesta, y viceversa
  const validar = nodo(WF.asistente, 'Validar pregunta').parameters.jsCode;
  const extraer = nodo(WF.asistente, 'Extraer respuesta').parameters.jsCode;
  assert.match(extraer, /function extraerRespuesta/);
  assert.doesNotMatch(extraer, /function validarPregunta|function prepararChat/);
  assert.doesNotMatch(validar, /function extraerRespuesta/);
});

test('ningún nodo Code llama a una función propia que no lleva dentro', () => {
  const propias = new Set();
  for (const f of fs.readdirSync(__dirname).filter((x) => /\.js$/.test(x) && !/test|generar/.test(x))) {
    for (const m of fs.readFileSync(path.join(__dirname, f), 'utf8').matchAll(/^(?:async function|function|const|let) ([\w$]+)/gm)) propias.add(m[1]);
  }
  assert.ok(propias.size > 30);
  for (const [w, wf] of Object.entries(WF)) for (const n of wf.nodes) {
    const c = n.parameters.jsCode;
    if (!c) continue;
    new Function('$json', '$', '$input', '$getWorkflowStaticData', `return async () => {${c}\n}`);   // sintaxis válida
    for (const p of propias) {
      if (new RegExp(`(?<![\\w$.'"\`])${p.replace(/\$/g, '\\$')}\\(`).test(c)) {
        assert.match(c, new RegExp(`(?:function|const|let) ${p.replace(/\$/g, '\\$')}\\b|\\(.*\\b${p}\\b.*\\) =>|[{,] ?${p}\\b`), `${w}/${n.name} usa ${p}`);
      }
    }
  }
});

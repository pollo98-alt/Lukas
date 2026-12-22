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
  assert.match(nodo(WF.notificaciones, 'Responder a la app').parameters.options.responseCode, /codigo \|\| 200/);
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
  // "Preparar archivos" funciona con las filas que devuelve Supabase
  const prep = new Function('$', '$input', nodo(WF.exportar, 'Preparar archivos').parameters.jsCode);
  const r = prep(() => ({ first: () => ({ json: mes[0].json }) }),
    { all: () => [{ json: { id: 1, fecha: new Date().toISOString(), tipo: 'gasto', monto: '1000', moneda: 'CLP', comercio: 'PAYU UBER TRIP', categoria: 'Transporte' } }] });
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

test('la respuesta a la app trae el movimiento completo (monto y nombre entero del comercio) para el aviso', () => {
  const fs = require('node:fs');
  const path = require('node:path');
  const leer = (f) => JSON.parse(fs.readFileSync(path.join(__dirname, f), 'utf8'));
  // Evalúa la expresión "={{ ... }}" como lo haría n8n, con salidas de nodos simuladas
  const evaluar = (body, nodos) => {
    const $ = (n) => ({ isExecuted: n in nodos, item: { json: nodos[n] || {} } });
    return JSON.parse(new Function('$', `return ${body.replace(/^=\{\{\s*/, '').replace(/\s*\}\}$/, '')};`)($));
  };
  const fila = { tipo: 'gasto', monto: 64570, moneda: 'CLP', comercio: 'RESTAURANTE EJEMPLO SANTIAGO CHL',
    categoria: 'Comida y delivery', tarjeta: '1111', banco: 'Banco Falabella', descripcion_original: 'texto del banco' };
  const notif = leer('notificaciones-ia.json').nodes.find((n) => n.name === 'Responder a la app').parameters.responseBody;

  const conIA = evaluar(notif, { 'Armar transacción': { guardar: true, detalle: 'x', fila }, 'Preparar consulta': {} });
  assert.deepStrictEqual(conIA.movimiento, { tipo: 'gasto', monto: 64570, moneda: 'CLP',
    comercio: 'RESTAURANTE EJEMPLO SANTIAGO CHL', categoria: 'Comida y delivery', tarjeta: '1111', banco: 'Banco Falabella' });
  assert.ok(!('descripcion_original' in conIA.movimiento), 'el texto original del banco no vuelve a la app');

  const sinIA = evaluar(notif, { 'Preparar consulta': { directo: true, detalle: 'x', fila } });
  assert.strictEqual(sinIA.movimiento.comercio, 'RESTAURANTE EJEMPLO SANTIAGO CHL');
  assert.strictEqual(sinIA.guardada, true);

  const descartada = evaluar(notif, { 'Armar transacción': { guardar: false, detalle: 'Publicidad' }, 'Preparar consulta': {} });
  assert.strictEqual(descartada.movimiento, null);
  const invalida = evaluar(notif, { 'Preparar consulta': { directo: false, detalle: 'App no permitida' } });
  assert.strictEqual(invalida.guardada, false);

  const comp = leer('comprobantes.json').nodes.find((n) => n.name === 'Responder a la app').parameters.responseBody;
  assert.strictEqual(evaluar(comp, { 'Leer comprobante': { guardar: true, detalle: 'x', fila } }).movimiento.monto, 64570);
  assert.strictEqual(evaluar(comp, { 'Leer comprobante': { guardar: false, detalle: 'no' } }).movimiento, null);
});

// Ejecutar: node --test n8n/*.test.js
// Datos inventados con el mismo formato que el comprobante real de Banco Falabella (texto ya ordenado por la app).
const test = require('node:test');
const assert = require('node:assert');
const { validarComprobante, leerComprobante, procesarComprobante, esPropia } = require('./comprobante.js');

const AHORA = Date.parse('2026-11-21T12:00:00Z');
const ID = 'comp:' + 'c'.repeat(32);
const TEXTO = [
  'Banco Falabella',
  'Transferencia Realizada',
  '$2.750',
  'Transferencia',
  'Origen | PEDRO PABLO SOTO R..',
  'Nº de Cuenta | 11111111111',
  'Destinatario | maria perez',
  'Banco | Banco Falabella',
  'Nº de cuenta | 22222222222',
  'Email | maria@example.com',
  'Fecha | 19/11/2026',
  'Hora | 23:14:19',
  'Nº de operación | 000123456789',
].join('\n');
const body = (texto = TEXTO) => ({ id: ID, texto, recibida_en: '2026-11-19T23:15:00-03:00' });

test('lee monto, destinatario, fecha y n.º de operación', () => {
  const r = procesarComprobante(body(), AHORA);
  assert.equal(r.guardar, true, r.detalle);
  assert.deepEqual(r.fila, {
    origen_id: 'transferencia:000123456789', origen: 'comprobante', tipo: 'gasto', app_origen: 'comprobante',
    fecha: '2026-11-19 23:14:19 America/Santiago', monto: 2750, moneda: 'CLP', comercio: 'Maria Perez',
    categoria: 'Transferencias', tarjeta: null, banco: 'Banco Falabella', descripcion_original: 'Transferencia a Maria Perez',
  });
  assert.match(r.detalle, /Maria Perez/);
  // No guarda el email ni las cuentas del destinatario
  assert.doesNotMatch(JSON.stringify(r.fila), /example\.com|22222222222/);
});

test('tolera errores típicos del OCR: "$" leído como "S" y "N°" en vez de "Nº"', () => {
  const t = TEXTO.replace('$2.750', 'S2.750').replace('Nº de operación', 'N° de operacion');
  const r = procesarComprobante(body(t), AHORA);
  assert.equal(r.guardar, true, r.detalle);
  assert.equal(r.fila.monto, 2750);
  assert.equal(r.fila.origen_id, 'transferencia:000123456789');
});

test('montos grandes y sin n.º de operación usa el id del comprobante', () => {
  const t = TEXTO.replace('$2.750', '$1.250.000').replace(/Nº de operación.*$/m, '');
  const r = procesarComprobante(body(t), AHORA);
  assert.equal(r.fila.monto, 1250000);
  assert.equal(r.fila.origen_id, 'comprobante:' + 'c'.repeat(32));
});

test('una transferencia a ti mismo no se cuenta como gasto', () => {
  const t = TEXTO.replace('maria perez', 'Pedro Soto');
  const r = procesarComprobante(body(t), AHORA);
  assert.deepEqual([r.guardar, r.fila.tipo, r.fila.categoria, r.fila.comercio], [true, 'traspaso', null, 'Traspaso entre mis cuentas']);
  assert.match(r.detalle, /propia cuenta/);
  assert.equal(esPropia('PEDRO PABLO SOTO S..', 'pedro soto'), true);
  assert.equal(esPropia('PEDRO PABLO SOTO S..', 'pedro perez'), false);
  assert.equal(esPropia(null, 'javier alvarez'), false);
});

test('rechaza lo que no es un comprobante de transferencia realizada', () => {
  assert.match(procesarComprobante(body('Hola\nfoto cualquiera'), AHORA).detalle, /No parece/);
  assert.match(procesarComprobante(body(TEXTO.replace('Realizada', 'Rechazada')), AHORA).detalle, /No parece|no aparece/);
  assert.match(procesarComprobante(body(TEXTO.replace('$2.750', '')), AHORA).detalle, /monto/);
  assert.match(procesarComprobante(body(TEXTO.replace('19/11/2026', '19/11/2020')), AHORA).detalle, /fuera de rango/);
});

test('valida el cuerpo del webhook', () => {
  assert.equal(validarComprobante(null).valida, false);
  assert.equal(validarComprobante({ ...body(), id: 'notif:' + 'c'.repeat(32) }).valida, false);
  assert.equal(validarComprobante({ ...body(), texto: '   ' }).valida, false);
  assert.equal(validarComprobante({ ...body(), recibida_en: 'ayer' }).valida, false);
  assert.equal(validarComprobante({ ...body(), texto: 'x'.repeat(10000) }).comprobante.texto.length, 3000);
});

// ---------------------------------------------------------------- otros bancos (Banco Edwards / Banco de Chile)
// Formato aproximado del comprobante de la app de Banco Edwards (datos inventados): título de sección
// "Destinatario" con "Nombre" debajo, "Monto transferido" y "Fecha y hora" en la misma fila.
// TODO: reemplazar por el texto real cuando haya un ejemplo (con los datos tapados).
const EDWARDS = [
  'Banco Edwards',
  '¡Transferencia exitosa!',
  'Monto transferido | $20.000',
  'Origen',
  'Nombre | DIEGO ANDRES PEREZ ROJAS',
  'Cuenta Corriente | 00-123-45678-09',
  'Destinatario',
  'Nombre | Maria Jose Gonzalez',
  'RUT | 11.111.111-1',
  'Banco | Banco Santander',
  'Tipo de cuenta | Cuenta Vista',
  'N° de cuenta | 0000222333',
  'Fecha y hora | 21/11/2026 14:35',
  'N° de comprobante | 98765432',
].join('\n');

test('Banco Edwards: lee monto, destinatario de la sección, fecha y hora juntas, y n.º de comprobante', () => {
  const r = procesarComprobante(body(EDWARDS), AHORA);
  assert.equal(r.guardar, true, r.detalle);
  assert.equal(r.fila.monto, 20000);
  assert.equal(r.fila.comercio, 'Maria Jose Gonzalez');
  assert.equal(r.fila.fecha, '2026-11-21 14:35:00 America/Santiago');
  assert.equal(r.fila.origen_id, 'transferencia:98765432');
  assert.equal(r.fila.banco, 'Banco Edwards');
  assert.equal(r.fila.tipo, 'gasto');
  assert.doesNotMatch(JSON.stringify(r.fila), /11\.111\.111|0000222333/);
});

test('Banco Edwards: variantes (valor debajo de la etiqueta, fecha con nombre del mes, transferencia propia)', () => {
  const debajo = EDWARDS.replace('Nombre | Maria Jose Gonzalez', 'Nombre\nMaria Jose Gonzalez')
    .replace('Fecha y hora | 21/11/2026 14:35', 'Fecha | 21 de noviembre de 2026\nHora | 14:35');
  const r = procesarComprobante(body(debajo), AHORA);
  assert.equal(r.guardar, true, r.detalle);
  assert.equal(r.fila.comercio, 'Maria Jose Gonzalez');
  assert.equal(r.fila.fecha, '2026-11-21 14:35:00 America/Santiago');
  const propia = EDWARDS.replace('Maria Jose Gonzalez', 'Diego Perez');
  assert.match(procesarComprobante(body(propia), AHORA).detalle, /propia cuenta/);
  assert.match(procesarComprobante(body(EDWARDS.replace('exitosa', 'rechazada')), AHORA).detalle, /No parece|no aparece/);
});

// ---------------------------------------------------------------- BCI (comprobante en PDF)
// Formato aproximado (datos inventados) del PDF de BCI leído en el teléfono: logo "bci" arriba, monto, fecha y hora
// por separado y la sección "Datos del destinatario". TODO: reemplazar por un ejemplo real (con los datos tapados).
const BCI = [
  'bci',
  'Comprobante de transferencia',
  'Transferencia realizada con éxito',
  'Monto | $35.000',
  'Fecha | 23/11/2026',
  'Hora | 17:15',
  'Datos del destinatario',
  'Nombre | Pedro Soto Rivas',
  'RUT | 12.345.678-9',
  'Banco | Banco de Chile',
  'N° de operación | 55443322',
].join('\n');

test('BCI (PDF): reconoce el banco, el monto, el destinatario y la fecha', () => {
  const r = procesarComprobante(body(BCI), AHORA);
  assert.equal(r.guardar, true, r.detalle);
  assert.equal(r.fila.monto, 35000);
  assert.equal(r.fila.comercio, 'Pedro Soto Rivas');
  assert.equal(r.fila.banco, 'BCI');
  assert.equal(r.fila.fecha, '2026-11-23 17:15:00 America/Santiago');
  assert.doesNotMatch(JSON.stringify(r.fila), /12\.345\.678/);
});

test('el banco oculta el destinatario (Edwards): se guarda como "Transferencia enviada", no se descarta', () => {
  const sinNombre = EDWARDS.replace('Nombre | Maria Jose Gonzalez\n', '');
  const r = procesarComprobante(body(sinNombre), AHORA);
  assert.equal(r.guardar, true, r.detalle);
  assert.equal(r.fila.comercio, 'Transferencia enviada');
  assert.equal(r.fila.categoria, 'Transferencias');
  assert.equal(r.fila.monto, 20000);
  assert.equal(r.fila.banco, 'Banco Edwards');
  assert.match(r.detalle, /no muestra a quién/);
  // Otro banco sin ninguna fila de destinatario: igual se guarda
  assert.equal(procesarComprobante(body(TEXTO.replace(/Destinatario.*$/m, '')), AHORA).fila.comercio, 'Transferencia enviada');
});

test('reconoce "Nro. de operación" de Banco Falabella', () => {
  const t = TEXTO.replace('Nº de operación', 'Nro. de operación');
  assert.equal(procesarComprobante(body(t), AHORA).fila.origen_id, 'transferencia:000123456789');
});

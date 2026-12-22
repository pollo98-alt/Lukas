// Ejecutar: node --test n8n/*.test.js   (datos inventados)
const test = require('node:test');
const assert = require('node:assert');
const { partesChile, mesAnterior, mesAExportar, rangoMes, normalizarComercio, hashCorto, prepararExportacion } = require('./exportar-mes.js');

test('el mes anterior se calcula en hora de Chile, también en enero', () => {
  // 1 de diciembre 08:00 en Chile (UTC-3) → noviembre
  assert.equal(mesAnterior(Date.parse('2026-12-01T11:00:00Z')).etiqueta, '2026-11');
  assert.equal(mesAnterior(Date.parse('2026-12-01T11:00:00Z')).nombre, 'noviembre 2026');
  // 1 de enero → diciembre del año anterior
  assert.equal(mesAnterior(Date.parse('2027-01-01T11:00:00Z')).etiqueta, '2026-12');
  // 1 de diciembre 01:00 UTC todavía es 30 de noviembre en Chile → octubre
  assert.equal(mesAnterior(Date.parse('2026-12-01T01:00:00Z')).etiqueta, '2026-10');
});

test('el día 1 exporta el mes anterior; otro día (a mano), el mes en curso', () => {
  assert.equal(mesAExportar(Date.parse('2026-12-01T11:00:00Z')).etiqueta, '2026-11');
  assert.equal(mesAExportar(Date.parse('2026-11-21T15:00:00Z')).etiqueta, '2026-11');
});

test('partes de fecha en Chile y día de la semana (0 = lunes)', () => {
  const t = partesChile('2026-11-20T23:09:35Z');   // viernes 20, 20:09 en Chile
  assert.deepEqual([t.anio, t.mes, t.dia, t.hora, t.minuto, t.diaSemana], [2026, 11, 20, 20, 9, 4]);
});

test('normaliza el nombre del comercio para el modelo', () => {
  assert.equal(normalizarComercio('PAYU UBER TRIP SANTIAGO CHL'), 'uber trip');
  assert.equal(normalizarComercio('MERPAGO SUSHIEJEMPLO'), 'sushiejemplo');
  assert.equal(normalizarComercio('HIP LIDER PROVIDENCIA SANTIAGO CHL'), 'hip lider providencia');
  assert.equal(normalizarComercio('DL GOOGLE YOUTUBE SANTIAGO CHL'), 'google youtube');
  assert.equal(normalizarComercio('ANTHROPIC SAN FRANCISCO USA'), 'anthropic');
  assert.equal(normalizarComercio('Café Brasil #123'), 'cafe brasil');
});

test('arma movimientos, resumen y dataset solo del mes, con personas anonimizadas', () => {
  const filas = [
    { id: 1, fecha: '2026-11-20T23:09:35Z', tipo: 'gasto', monto: '4976.00', moneda: 'CLP', comercio: 'PAYU UBER TRIP SANTIAGO CHL', categoria: 'Transporte', categoria_manual: false, origen: 'notificacion', app_origen: 'cl.android' },
    { id: 2, fecha: '2026-11-19T02:40:23Z', tipo: 'ingreso', monto: '150000', moneda: 'CLP', comercio: 'Maria Perez', categoria: 'Ingresos', origen: 'gmail', app_origen: 'gmail' },
    { id: 3, fecha: '2026-11-21T04:06:59Z', tipo: 'gasto', monto: '1000', moneda: 'CLP', comercio: 'Juan Diaz', categoria: 'Transferencias', origen: 'comprobante', app_origen: 'comprobante' },
    { id: 4, fecha: '2026-11-10T15:00:00Z', tipo: 'gasto', monto: '20000', moneda: 'CLP', comercio: 'LIDER', categoria: 'Supermercado', categoria_manual: true },
    { id: 5, fecha: '2026-12-01T02:30:00Z', tipo: 'gasto', monto: '999', moneda: 'CLP', comercio: 'FUERA', categoria: 'Otros' },  // 30-nov 23:30 en Chile (UTC-3 en verano): sí entra
    { id: 6, fecha: '2026-12-01T03:30:00Z', tipo: 'gasto', monto: '777', moneda: 'CLP', comercio: 'DICIEMBRE', categoria: 'Otros' }, // 1-dic: no
  ];
  const r = prepararExportacion(filas, rangoMes(2026, 11));

  assert.deepEqual(r.movimientos.map((m) => m.comercio), ['LIDER', 'Maria Perez', 'PAYU UBER TRIP SANTIAGO CHL', 'Juan Diaz', 'FUERA']);
  assert.equal(r.movimientos[0].fecha, '2026-11-10 12:00');

  const d = Object.fromEntries(r.dataset.map((x) => [x.id, x]));
  assert.equal(d[1].comercio_normalizado, 'uber trip');
  assert.equal(d[1].fin_de_semana, 0);
  assert.equal(d[4].categoria_manual, 1);
  assert.match(d[2].comercio, /^persona_[0-9a-f]{6}$/);
  assert.match(d[3].comercio_normalizado, /^persona_[0-9a-f]{6}$/);
  assert.doesNotMatch(JSON.stringify(r.dataset), /Maria|Juan/);
  assert.equal(d[3].comercio, `persona_${hashCorto('juan diaz')}`);   // estable entre meses

  assert.deepEqual(r.totales, { gastos: 4976 + 1000 + 20000 + 999, ingresos: 150000, balance: 150000 - 26975, movimientos: 5 });
  assert.equal(r.resumen[0].concepto, 'Supermercado');
  assert.equal(r.resumen.at(-1).total_clp, 150000 - 26975);
});

test('mes sin movimientos: tablas vacías y totales en cero', () => {
  const r = prepararExportacion([], rangoMes(2026, 10));
  assert.deepEqual([r.movimientos.length, r.dataset.length, r.totales.gastos], [0, 0, 0]);
});

test('el pago de la tarjeta queda en movimientos pero no en el total de gastos', () => {
  const { prepararExportacion } = require('./exportar-mes.js');
  const filas = [
    { id: 1, fecha: '2026-11-10T15:00:00Z', tipo: 'gasto', monto: '5000', moneda: 'CLP', comercio: 'LIDER', categoria: 'Supermercado' },
    { id: 2, fecha: '2026-11-11T15:00:00Z', tipo: 'pago_tarjeta', monto: '90000', moneda: 'CLP', comercio: 'Pago tarjeta CMR', categoria: 'Pago de tarjeta' },
  ];
  const r = prepararExportacion(filas, { anio: 2026, mes: 11 });
  assert.equal(r.movimientos.length, 2);
  assert.equal(r.totales.gastos, 5000);
});

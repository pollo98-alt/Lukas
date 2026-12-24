// Ejecutar: node --test n8n/*.test.js
// Integridad financiera (auditoría 23-12-2026): F5 traspasos, F6 montos, F7 devoluciones, F15 datos personales y
// estados reales hacia la app. Todos los avisos son inventados.
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const { elegirMonto, ocultarDatos, netearDevoluciones } = require('./comun.js');
const { preparar, armarTransaccion, prepararConsulta, respuestaApp } = require('./ia-notificacion.js');
const { parsearFalabella } = require('./parser-falabella.js');
const { resumirMovimientos, calcularSaldo } = require('./ia-chat.js');
const { prepararExportacion } = require('./exportar-mes.js');

const AHORA = Date.parse('2026-11-18T16:45:10Z');
const aviso = (titulo, texto, paquete = 'cl.android') => preparar(
  { id: 'notif:' + 'a'.repeat(32), paquete, titulo, texto, recibida_en: '2026-11-18T13:45:10-03:00' }, AHORA);
const gemini = (d) => ({ candidates: [{ finishReason: 'STOP', content: { parts: [{ text: JSON.stringify({
  moneda: 'CLP', tarjeta: null, categoria: 'Otros', motivo: 'x', ...d }) }] } }] });

// ---------------------------------------------------------------- F6: monto de la compra con varios montos

test('F6: el saldo, el cupo o la comisión no se confunden con el monto de la compra', () => {
  for (const texto of [
    'Saldo disponible $500.000. Compra por $9.990 en COMERCIO PRUEBA',
    'Compra por $9.990 en COMERCIO PRUEBA. Saldo disponible: $500.000',
    'Cupo disponible $1.200.000. Compra por $9.990 en COMERCIO PRUEBA',
    'Compra por $9.990 en COMERCIO PRUEBA. Te quedan $500.000 disponibles',
    'Compra por $9.990 en COMERCIO PRUEBA. Comisión $120',
  ]) {
    const r = aviso('Compra', texto);
    assert.equal(r.directo, true, texto);
    assert.deepEqual([r.fila.monto, r.fila.comercio], [9990, 'COMERCIO PRUEBA'], texto);
  }
});

test('F6: el mismo monto repetido en título y texto sigue sin gastar IA', () => {
  const r = aviso('Recibiste $20.000', 'Te transfirieron $20.000 a tu Cuenta Banco Falabella 2655.');
  assert.deepEqual([r.directo, r.fila.monto, r.fila.tipo], [true, 20000, 'ingreso']);
});

test('F6: con dos montos posibles no adivina: decide la IA', () => {
  assert.equal(aviso('Compra', 'Compra por $9.990 en COMERCIO PRUEBA. Total $10.990').directo, false);
  assert.equal(elegirMonto('Tu saldo es $500.000'), null);
  assert.deepEqual(elegirMonto('Compra por US$12,99 en X'), { monto: 12.99, moneda: 'USD' });
});

test('F6: el correo tampoco toma el saldo', () => {
  const r = parsearFalabella('Tu saldo disponible es $500.000. Se realizó una compra por $9.990 en COMERCIO PRUEBA el 18/11/2026', null);
  assert.equal(r.monto, 9990);
});

// ---------------------------------------------------------------- F5: traspasos entre cuentas propias

test('F5: mover plata entre cuentas propias no es ingreso ni gasto', () => {
  for (const texto of [
    'Transferencia entre tus cuentas por $50.000 realizada',
    'Traspasaste $50.000 a tu propia cuenta',
    'Recibiste $50.000 desde tu cuenta de ahorro',
  ]) {
    const r = aviso('Transferencia', texto);
    assert.deepEqual([r.directo, r.fila.tipo, r.fila.monto, r.fila.comercio], [true, 'traspaso', 50000, 'Traspaso entre mis cuentas'], texto);
  }
  // Recibir plata de otra persona "en tu cuenta" sigue siendo ingreso
  assert.equal(aviso('Transferencia', 'Recibiste $50.000 de PERSONA FICTICIA en tu cuenta').fila.tipo, 'ingreso');
});

test('F5: el correo "entre mis cuentas" es traspaso en ambos sentidos', () => {
  const correo = (o, d) => `Aviso de transferencia de fondos entre mis cuentas. Cuenta de origen Producto ${o} Cuenta de destino Producto ${d} ` +
    'Monto transferido $50.000 Fecha 11-12-2026 Hora 08:32';
  for (const [o, d] of [['Cuenta de Ahorro', 'Cuenta Corriente'], ['Cuenta Corriente', 'Cuenta de Ahorro']]) {
    const r = parsearFalabella(correo(o, d), null);
    assert.deepEqual([r.tipo, r.monto, r.comercio], ['traspaso', 50000, 'Traspaso entre mis cuentas']);
  }
});

// ---------------------------------------------------------------- F7: devoluciones y anulaciones

test('F7: una devolución es "reembolso", nunca ingreso ni gasto', () => {
  for (const texto of [
    'Devolución por $9.990 en COMERCIO PRUEBA',
    'Se reversó tu compra por $9.990 en COMERCIO PRUEBA',
    'Recibiste un reembolso de $9.990 de COMERCIO PRUEBA',
  ]) {
    const r = aviso('Aviso', texto);
    assert.deepEqual([r.directo, r.fila.tipo, r.fila.monto, r.fila.comercio, r.fila.anulacion],
      [true, 'reembolso', 9990, 'COMERCIO PRUEBA', false], texto);
  }
});

test('F7: una compra anulada busca su compra; una rechazada se descarta', () => {
  const r = aviso('Compra anulada', 'Compra anulada por $5.000 en COMERCIO PRUEBA');
  assert.deepEqual([r.fila.tipo, r.fila.anulacion], ['reembolso', true]);
  assert.equal(aviso('Compra rechazada', 'Tu compra por $5.000 en COMERCIO PRUEBA fue rechazada').valida, false);
});

test('F7: una devolución prometida o sin datos claros la decide la IA', () => {
  assert.equal(aviso('Aviso', 'Tu solicitud de devolución por $9.990 en COMERCIO PRUEBA está en proceso').directo, false);
  assert.equal(aviso('Aviso', 'Tienes una devolución de $9.990').directo, false);
  const n = aviso('Aviso', 'Tienes una devolución de $9.990').notificacion;
  assert.equal(armarTransaccion(n, gemini({ tipo: 'reembolso', monto: 9990, comercio: 'TIENDA' })).fila.tipo, 'reembolso');
  assert.equal(armarTransaccion(n, gemini({ tipo: 'traspaso', monto: 9990, comercio: 'Traspaso' })).fila.tipo, 'traspaso');
});

test('F7: el correo de compra anulada busca su compra y la publicidad con "devoluciones" se ignora', () => {
  const r = parsearFalabella('Tu compra fue anulada. Se anuló la compra por $9.990 en COMERCIO PRUEBA el 18/11/2026', null);
  assert.deepEqual([r.tipo, r.monto, r.anulacion], ['reembolso', 9990, true]);
  assert.ok(parsearFalabella('Cambios y devoluciones gratis. Compra desde $9.990 en toda la tienda', null).error);
});

test('F7: la devolución descuenta su compra en el asistente y en la exportación, sin contar dos veces', () => {
  const filas = [
    { id: 1, fecha: '2026-11-10T15:00:00Z', tipo: 'gasto', monto: 20000, moneda: 'CLP', comercio: 'TIENDA', categoria: 'Otros' },
    { id: 2, fecha: '2026-11-11T15:00:00Z', tipo: 'reembolso', monto: 5000, moneda: 'CLP', comercio: 'TIENDA', categoria: 'Devoluciones', reembolso_de: 1 },
    { id: 3, fecha: '2026-11-12T15:00:00Z', tipo: 'traspaso', monto: 90000, moneda: 'CLP', comercio: 'Traspaso', categoria: 'Traspaso propio' },
  ];
  assert.equal(netearDevoluciones(filas).find((f) => f.id === 1).monto, 15000);
  assert.equal(filas[0].monto, 20000, 'no modifica la lista original');
  assert.match(resumirMovimientos(filas).texto, /gastos \$15\.000 en 1 compras · ingresos \$0/);
  assert.equal(calcularSaldo({ monto: 100000, desde: '2026-11-01T00:00:00Z' }, filas).saldo, 85000);
  const e = prepararExportacion(filas, { anio: 2026, mes: 11 });
  assert.deepEqual([e.totales.gastos, e.totales.ingresos], [15000, 0]);
});

// ---------------------------------------------------------------- F15: datos personales

test('F15: RUT, correos, teléfonos y cuentas no llegan a la IA; el monto y los 4 dígitos sí', () => {
  const s = 'PERSONA RUT 12.345.678-5 correo ana@example.com fono +56 9 1234 5678 cuenta 001234567890 tarjeta 4321 por $1.234.567 o CLP 12345678';
  const r = ocultarDatos(s);
  for (const dato of ['12.345.678-5', 'ana@example.com', '1234 5678', '001234567890']) assert.ok(!r.includes(dato), dato);
  for (const util of ['4321', '$1.234.567', 'CLP 12345678']) assert.ok(r.includes(util), util);
  const consulta = JSON.stringify(prepararConsulta({ titulo: 'x', texto: s, paquete: 'cl.android', recibida_en: 'hoy' }));
  assert.ok(!consulta.includes('12.345.678-5'));
  const fila = aviso('Compra', 'Compra por $9.990 en COMERCIO PRUEBA. RUT 12.345.678-5').fila;
  assert.ok(!fila.descripcion_original.includes('12.345.678-5'));
});

// ---------------------------------------------------------------- estados reales hacia la app

const fila = { tipo: 'gasto', monto: 9990, moneda: 'CLP', comercio: 'COMERCIO PRUEBA', categoria: 'Otros', tarjeta: null, banco: 'B', descripcion_original: 'secreto' };
test('la app recibe lo que de verdad pasó en la base de datos', () => {
  const con = (estado, extra) => respuestaApp({ fila, detalle: 'd' }, { estado, id: 7, tipo: 'gasto', categoria: 'Otros', comercio: 'COMERCIO PRUEBA', ...extra });
  assert.deepEqual([con('guardado').guardada, con('guardado').id, con('guardado').estado], [true, 7, 'guardado']);
  assert.equal(con('posible_duplicado').guardada, true);
  assert.match(con('posible_duplicado').detalle, /misma compra/i);
  assert.deepEqual([con('unido').guardada, con('unido').movimiento], [false, null]);
  assert.match(con('unido').detalle, /ya estaba registrad/i);
  assert.equal(con('sin_compra').guardada, false);
  assert.equal(con('borrado').guardada, false);
  assert.equal(con('guardado', { tipo: 'traspaso', categoria: 'Traspaso propio' }).movimiento.tipo, 'traspaso');
  assert.ok(!JSON.stringify(con('guardado')).includes('secreto'));
});

test('si Supabase responde algo inesperado, falla (la app reintenta) en vez de decir "guardada"', () => {
  assert.throws(() => respuestaApp({ fila, detalle: 'd' }, {}));
  assert.throws(() => respuestaApp({ fila, detalle: 'd' }, { error: 'x' }));
});

// ---------------------------------------------------------------- workflows

test('los flujos guardan con registrar_movimiento y ninguno conserva datos de ejecuciones fallidas con movimientos', () => {
  const leer = (f) => JSON.parse(fs.readFileSync(path.join(__dirname, f), 'utf8'));
  for (const f of ['notificaciones-ia.json', 'comprobantes.json', 'importar-compras.json']) {
    const wf = leer(f);
    const n = wf.nodes.find((x) => x.name === 'Guardar en Supabase');
    assert.match(n.parameters.url, /\/rpc\/registrar_movimiento$/, f);
    assert.match(n.parameters.jsonBody, /p_fila/, f);
    assert.equal(wf.settings.saveDataErrorExecution, 'none', f);
    assert.equal(wf.settings.saveDataSuccessExecution, 'none', f);
  }
  for (const f of ['notificaciones-ia.json', 'comprobantes.json']) {
    const wf = leer(f);
    assert.equal(wf.connections['Guardar en Supabase'].main[0][0].node, 'Preparar respuesta', f);
  }
});

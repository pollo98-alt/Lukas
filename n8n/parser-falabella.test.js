// Ejecutar: node --test n8n/
// Los ejemplos son formatos PROBABLES; reemplázalos por correos reales (sin datos sensibles).
const test = require('node:test');
const assert = require('node:assert');
const { parsearFalabella } = require('./parser-falabella.js');

test('frase típica de compra CMR', () => {
  const r = parsearFalabella(
    'Hola Pedro, te informamos que se realizó una compra por $15.990 con tu Tarjeta CMR Mastercard ' +
    'terminada en 4321 en UBER EATS el 18/11/2026 a las 13:45 hrs.', '2026-11-18T16:50:00Z');
  assert.equal(r.monto, 15990);
  assert.equal(r.moneda, 'CLP');
  assert.equal(r.tarjeta, '4321');
  assert.equal(r.comercio, 'UBER EATS');
  assert.equal(r.fecha, '2026-11-18 13:45:00 America/Santiago');
});

test('formato tabla HTML con etiquetas', () => {
  const html = '<table><tr><td>Comercio:</td><td>LIDER EXPRESS PROVIDENCIA</td></tr>' +
    '<tr><td>Monto:</td><td>$ 42.380</td></tr><tr><td>Fecha:</td><td>03/11/2026 09:12</td></tr>' +
    '<tr><td>Tarjeta:</td><td>**** 9876</td></tr></table><p>Compra realizada con tu tarjeta</p>';
  const r = parsearFalabella(html, '2026-11-03T12:15:00Z');
  assert.equal(r.monto, 42380);
  assert.equal(r.comercio, 'LIDER EXPRESS PROVIDENCIA');
  assert.equal(r.tarjeta, '9876');
  assert.equal(r.fecha, '2026-11-03 09:12:00 America/Santiago');
});

test('compra internacional en dólares', () => {
  const r = parsearFalabella('Compra internacional por US$ 12,99 en NETFLIX.COM con tu tarjeta terminada en 1111',
    '2026-11-05T10:00:00Z');
  assert.equal(r.monto, 12.99);
  assert.equal(r.moneda, 'USD');
  assert.equal(r.comercio, 'NETFLIX.COM');
  assert.equal(r.fecha, '2026-11-05T10:00:00.000Z');   // sin fecha en el texto → fecha del correo
});

test('transferencia recibida → ingreso con remitente, monto y hora (aunque el HTML diga "compras")', () => {
  const html = '<p>Le informamos que hoy, 18-11-2026, nuestro(a) cliente JUAN PEREZ SOTO ha instruido una ' +
    'transferencia de fondos a su cuenta con el siguiente detalle:</p><p>Cuenta de destino Cuenta Corriente 12345678</p>' +
    '<p>Monto transferencia $55.000</p><p>Fecha 18-11-2026 Hora 14:12</p>' +
    '<footer><a href="#">Revisa tus compras</a></footer>';
  const r = parsearFalabella(html, '2026-11-18T17:12:00Z');
  assert.equal(r.tipo, 'ingreso');
  assert.equal(r.monto, 55000);
  assert.equal(r.comercio, 'JUAN PEREZ SOTO');
  assert.equal(r.fecha, '2026-11-18 14:12:00 America/Santiago');
});

test('transferencia que tú envías → se ignora', () => {
  const r = parsearFalabella('Has realizado una transferencia a terceros por $20.000 a MARIA LOPEZ', '2026-11-18T17:12:00Z');
  assert.equal(r.error, 'transferencia enviada');
});

test('las compras quedan como tipo gasto', () => {
  assert.equal(parsearFalabella('Compra por $3.000 en COPEC el 18/11/2026', null).tipo, 'gasto');
});

test('ignora compras rechazadas y correos que no son compras', () => {
  assert.ok(parsearFalabella('Tu compra por $5.000 fue rechazada').error);
  assert.ok(parsearFalabella('Conoce nuestras nuevas promociones CMR').error);
});

test('correo de publicidad con precios de oferta → se ignora', () => {
  const r = parsearFalabella(
    'Complementa tu compra y renueva tu closet. Pedro, lleva ese producto que tanto quieres Doo Australia Pantalón Hombre ' +
    '$ 24.990 $ 29.990 Precio Normal VER PRODUCTO > - 17 %. Para recibir nuestros emails agrega novedades@cl.falabella.com', '2026-12-12T18:28:38Z');
  assert.equal(r.error, 'publicidad');
});

test('la cartola mensual no es un ingreso (guardó uno falso de $300.000)', () => {
  const r = parsearFalabella('Hola, Carlos. Adjunto en este mail encontrarás tu Cartola del mes de noviembre. Transfiere solo con el ' +
    'n&#xFA;mero de celular. Si recibes tu sueldo con un abono sobre $300.000 en tu Cuenta tienes beneficios. Debes hacer al menos una compra', null);
  assert.equal(r.error, 'cartola');
});

test('publicidad que habla de abonos sin decir que llegó plata → no es ingreso', () => {
  assert.ok(parsearFalabella('Abre tu cuenta y haz una transferencia. Gana $5.000 al mes', null).error);
});

test('transferencia entre mis cuentas: es traspaso (ni ingreso ni gasto) en ambos sentidos', () => {
  const correo = (o, d) => `Aviso de transferencia de fondos entre mis cuentas CARLOS, De acuerdo a tu instrucción se ha realizado la siguiente ` +
    `transferencia de fondos: Cuenta de origen Producto ${o} Nº de cuenta 1 Cuenta de destino Producto ${d} 2 Monto transferido $50.000 Fecha 11-12-2026 Hora 08:32`;
  const r = parsearFalabella(correo('Cuenta de Ahorro', 'Cuenta Corriente'), null);
  assert.deepEqual([r.tipo, r.monto, r.comercio], ['traspaso', 50000, 'Traspaso entre mis cuentas']);
  assert.equal(parsearFalabella(correo('Cuenta Corriente', 'Cuenta de Ahorro'), null).tipo, 'traspaso');
});

test('transferencia recibida con "instruído" (así lo escribe el banco): saca el nombre', () => {
  const r = parsearFalabella('Aviso de transferencia de fondos recibida. Le informamos que hoy, nuestro(a) cliente JUAN PEREZ SOTO ha instruído ' +
    'una transferencia de fondos a su cuenta con el siguiente detalle: Monto transferencia: $50.000', null);
  assert.equal(r.comercio, 'JUAN PEREZ SOTO');
});

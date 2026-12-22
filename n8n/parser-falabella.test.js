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

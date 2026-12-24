// Ejecutar: node --test n8n/*.test.js
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const {
  esPaqueteBanco, parsearMonto, limpiarComercio, revisarLimite, GOOGLE_WALLET, BANCO_FALABELLA, BANCO_ESTADO, BANCO_RIPLEY, BANCOS, PREFIJO_FALABELLA, nombreBanco,
} = require('./comun.js');

test('apps permitidas: Banco Falabella, Google Wallet y apps con prefijo de Falabella', () => {
  for (const p of ['cl.android', GOOGLE_WALLET, BANCO_ESTADO, BANCO_RIPLEY, 'com.falabella.bancoapp', 'cl.falabella.cmr', 'com.bancofalabella.app']) {
    assert.equal(esPaqueteBanco(p), true, p);
  }
});

test('apps no permitidas, aunque contengan "falabella" en otra parte del nombre', () => {
  for (const p of ['com.whatsapp', 'com.evil.falabella', 'com.falabellafalsa.app', 'falabella', 'cl.android.otra', '', null, 42]) {
    assert.equal(esPaqueteBanco(p), false, String(p));
  }
});

test('la app Android usa la misma lista de apps que n8n', () => {
  const kt = fs.readFileSync(path.join(__dirname, '..', 'mobile', 'app', 'src', 'main', 'java', 'cl', 'gastos', 'app',
    'notificaciones', 'NotificacionListener.kt'), 'utf8');
  assert.ok(kt.includes(`"${GOOGLE_WALLET}"`), 'GOOGLE_WALLET distinto en Kotlin');
  assert.ok(kt.includes(`"${BANCO_FALABELLA}"`), 'BANCO_FALABELLA distinto en Kotlin');
  assert.ok(kt.includes('"com.falabella.falabellaApp"'), 'la tienda Falabella debe estar excluida también en Kotlin');
  // Lista BANCOS: mismos paquetes y mismos nombres en los dos lados
  const bloque = kt.match(/val BANCOS[^=]*= mapOf\(([\s\S]*?)\n {8}\)/);
  assert.ok(bloque, 'No encontré BANCOS en NotificacionListener.kt');
  const constantes = { BANCO_FALABELLA, GOOGLE_WALLET, BANCO_ESTADO, BANCO_RIPLEY };
  const enKotlin = Object.fromEntries([...bloque[1].matchAll(/(?:"([^"]+)"|([A-Z_]+)) to "([^"]+)"/g)]
    .map((m) => [m[1] || constantes[m[2]], m[3]]));
  assert.deepEqual(enKotlin, BANCOS);
  assert.equal(nombreBanco(BANCO_RIPLEY), 'Banco Ripley');
  assert.ok(kt.includes(`Regex("""${PREFIJO_FALABELLA.source}"""`), 'PREFIJO_FALABELLA distinto en Kotlin');
});

test('montos en pesos y dólares', () => {
  assert.deepEqual(parsearMonto('$', '15.990'), { monto: 15990, moneda: 'CLP' });
  assert.deepEqual(parsearMonto('$', '15.990,00'), { monto: 15990, moneda: 'CLP' });
  assert.deepEqual(parsearMonto('US$', '12,99'), { monto: 12.99, moneda: 'USD' });
  assert.deepEqual(parsearMonto('USD', '1,234.50'), { monto: 1234.5, moneda: 'USD' });
  assert.equal(parsearMonto('$', '0'), null);
  // Google Wallet escribe los pesos con coma de miles: "CLP 5,600"
  assert.deepEqual(parsearMonto('CLP', '5,600'), { monto: 5600, moneda: 'CLP' });
  assert.deepEqual(parsearMonto('CLP', '1,250,000'), { monto: 1250000, moneda: 'CLP' });
  assert.deepEqual(parsearMonto('$', '1.250.000'), { monto: 1250000, moneda: 'CLP' });
});

test('limpia el nombre del comercio', () => {
  assert.equal(limpiarComercio('PAYPAL *HOSTING.'), 'HOSTING');
  assert.equal(limpiarComercio('  UBER   EATS  '), 'UBER EATS');
  assert.equal(limpiarComercio('x'.repeat(200)).length, 80);
});

test('límite de peticiones: deja pasar hasta el máximo y luego responde con cuánto esperar', () => {
  const limites = [{ nombre: 'corto', max: 3, ms: 60e3 }, { nombre: 'dia', max: 5, ms: 24 * 3600e3 }];
  const estado = {};
  const t0 = Date.parse('2026-11-18T12:00:00Z');
  for (let i = 0; i < 3; i++) assert.equal(revisarLimite(estado, limites, t0 + i).permitido, true);
  const no = revisarLimite(estado, limites, t0 + 10e3);
  assert.equal(no.permitido, false);
  assert.equal(no.reintentarEnSeg, 50);
  assert.equal(estado.limites.corto.n, 3, 'una petición rechazada no se cuenta');

  // Pasa el minuto: vuelve a haber cupo en la ventana corta, pero el tope diario (5) manda
  assert.equal(revisarLimite(estado, limites, t0 + 61e3).permitido, true);
  assert.equal(revisarLimite(estado, limites, t0 + 62e3).permitido, true);
  const dia = revisarLimite(estado, limites, t0 + 63e3);
  assert.equal(dia.permitido, false);
  assert.ok(dia.reintentarEnSeg > 3600);
});

test('límite de peticiones: tolera un estado vacío o corrupto y relojes que retroceden', () => {
  const limites = [{ nombre: 'x', max: 1, ms: 1000 }];
  assert.equal(revisarLimite({ limites: 'basura' }, limites, 5000).permitido, true);
  const estado = { limites: { x: { inicio: 9000, n: 99 } } };   // inicio en el "futuro"
  assert.equal(revisarLimite(estado, limites, 5000).permitido, true);
});

test('el filtro de la app deja pasar los pagos de Google Wallet (vienen sin "$" ni "compra")', () => {
  const kt = fs.readFileSync(path.join(__dirname, '..', 'mobile', 'app', 'src', 'main', 'java', 'cl', 'gastos', 'app',
    'notificaciones', 'NotificacionListener.kt'), 'utf8');
  const m = kt.match(/PISTAS_COMPRA = Regex\("""(.+?)"""/);
  assert.ok(m, 'No encontré PISTAS_COMPRA en NotificacionListener.kt');
  const pistas = new RegExp(m[1], 'i');
  for (const aviso of [
    'JUMBO LA REINA CLP 5,600 con Débito Banco Edwards ••1234',   // Wallet (antes se descartaba)
    'SPOTIFY USD 9.99 with Visa ••1234',
    'Compraste $10.000 en COPEC',
    'Recibiste $20.000',
  ]) assert.ok(pistas.test(aviso), aviso);
  assert.equal(pistas.test('Tu tarjeta se agregó a Google Wallet'), false);
});

test('nombre del banco según la app que avisó', () => {
  assert.equal(nombreBanco(BANCO_ESTADO), 'BancoEstado');
  assert.equal(nombreBanco(GOOGLE_WALLET), 'Google Wallet');
  assert.equal(nombreBanco('cl.android'), 'Banco Falabella');
});

test('bancos de Chile: se aceptan y se guardan con su nombre; las apps de claves no', () => {
  assert.equal(nombreBanco('cl.santander.smartphone'), 'Santander');
  assert.equal(nombreBanco('com.falabella.bancoapp'), 'Banco Falabella');
  for (const p of Object.keys(BANCOS)) assert.equal(esPaqueteBanco(p), true, p);
  for (const p of ['cl.bci.pass', 'cl.santander.santanderpasschile', 'cl.bci.app.personas.falsa', 'es.bancosantander.apps', 'toString']) {
    assert.equal(esPaqueteBanco(p), false, p);
  }
});

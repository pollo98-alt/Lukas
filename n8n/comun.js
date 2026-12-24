// Lógica compartida por los nodos Code de los workflows. generar-workflow.js la incrusta en lugar del
// bloque IMPORT de cada archivo (n8n no permite require de archivos locales).
// Pruebas: node --test n8n/*.test.js

// ---------------------------------------------------------------- apps permitidas
// Debe coincidir con NotificacionListener.kt (un test lo comprueba).
const GOOGLE_WALLET = 'com.google.android.apps.walletnfcrel';
// La app de Banco Falabella Chile se llama internamente "cl.android" (no contiene "falabella")
const BANCO_FALABELLA = 'cl.android';
// App de BancoEstado (la hace la empresa Veritran, por eso el nombre interno no dice "bancoestado")
const BANCO_ESTADO = 'net.veritran.becl.prod';
// App de Banco Ripley Chile (tarjeta de crédito Ripley)
const BANCO_RIPLEY = 'cl.bancoripley.appbanco';
// Bancos y billeteras de Chile: nombre interno de la app (verificado en Google Play el 23-12-2026) → nombre visible.
// Lista cerrada a propósito: solo estas apps pueden registrar movimientos. No van las apps de claves (Pass) ni las
// de empresas. Para agregar un banco: aquí y en BANCOS de NotificacionListener.kt (un test compara ambas listas).
const BANCOS = {
  [BANCO_FALABELLA]: 'Banco Falabella',
  [GOOGLE_WALLET]: 'Google Wallet',
  [BANCO_ESTADO]: 'BancoEstado',
  'cl.bancoestado.cirrus.prod': 'Rutpay BancoEstado',
  [BANCO_RIPLEY]: 'Banco Ripley',
  'cl.bancochile.mi_banco': 'Banco de Chile',
  'cl.bancochile.mi_edwards': 'Banco Edwards',
  'cl.santander.smartphone': 'Santander',
  'cl.bci.app.personas': 'Bci',
  'cl.bci.sismo.mach': 'MACH',
  'cl.bci.ssff': 'Lider Bci',
  'com.konylabs.ItauMobileBank': 'Itaú',
  'cl.itau.itu': 'itu (Itaú)',
  'cl.scotiabank.go': 'Scotiabank',
  'com.sec.retail': 'Banco Security',
  'cl.bice.apppersonas': 'Banco BICE',
  'cl.bconsorcio.bmoderno': 'Banco Consorcio',
  'com.internacionalcl.app': 'Banco Internacional',
  'com.coopeuchapp': 'Coopeuch',
  'cl.coopeuchdale': 'Dale Coopeuch',
  'com.krealo.tenpo': 'Tenpo',
  'com.mercadopago.wallet': 'Mercado Pago',
  'air.PrexChile': 'Prex',
  'paytechholding.prepagolosheroes': 'Los Héroes Prepago',
  'cl.tapp': 'Tapp',
  'com.global66.cards': 'Global66',
  'com.cencosud.cencopay': 'CencoPay',
  'cl.abcdin.tarjetaabc': 'Tarjeta abc',
};
const PAQUETES_EXACTOS = Object.keys(BANCOS);

/** Nombre del banco que se guarda en la transacción según la app que avisó. */
function nombreBanco(paquete) {
  return Object.hasOwn(BANCOS, paquete) ? BANCOS[paquete] : 'Banco Falabella';   // el resto: prefijo de Falabella
}
// Otras apps de Falabella: solo con prefijo de Falabella (antes bastaba con *contener* "falabella",
// así que una app cualquiera llamada p. ej. "com.x.falabella" podía inventar movimientos)
const PREFIJO_FALABELLA = /^(com|cl)\.(banco)?falabella(\.|$)/i;

// La app de la TIENDA Falabella (falabella.com) solo manda publicidad: no es un banco aunque tenga el prefijo
const PAQUETES_EXCLUIDOS = ['com.falabella.falabellaApp'];

function esPaqueteBanco(paquete) {
  return typeof paquete === 'string' && !PAQUETES_EXCLUIDOS.includes(paquete) &&
    (PAQUETES_EXACTOS.includes(paquete) || PREFIJO_FALABELLA.test(paquete));
}

// ---------------------------------------------------------------- montos y comercios

/**
 * "$15.990" → 15990 CLP; "US$ 12,99" o "US$12.99" → 12.99 USD. null si no es un monto positivo.
 * Google Wallet escribe los pesos como "CLP 5,600" (coma de miles): también es 5600 CLP.
 */
function parsearMonto(simbolo, valor) {
  const usd = /US|USD/i.test(simbolo);
  let v = String(valor).trim();
  if (usd) v = /,\d{2}$/.test(v) ? v.replace(/\./g, '').replace(',', '.') : v.replace(/,/g, '');
  // Pesos: sin decimales. Se quitan los centavos (",50" o ".00") y luego los separadores de miles (punto o coma)
  else v = v.replace(/[.,]\d{1,2}$/, '').replace(/[.,]/g, '');
  const n = Number(v);
  return Number.isFinite(n) && n > 0 ? { monto: n, moneda: usd ? 'USD' : 'CLP' } : null;
}

/**
 * El monto del movimiento cuando el aviso trae varios ("Saldo disponible $500.000. Compra por $9.990 en X" → 9.990).
 * Descarta los que son saldo, cupo, deuda, comisión...; si aun así quedan dos distintos devuelve null: no se adivina.
 */
function elegirMonto(texto) {
  const noEs = /(?:saldo|disponible|cupo|l[ií]mite|deuda|m[ií]nimo|comisi[oó]n|puntos|cashback|ahorraste|quedan?)(?![a-záéíóúñ])[^.;|]*$/i;
  const noEsDespues = /^\s*(?:de\s+)?(?:saldo|disponibles?|cupo|puntos)/i;
  const elegidos = [];
  let fin = 0;
  for (const m of String(texto || '').matchAll(/(US\$|USD|CLP|\$)\s?([\d.,]*\d)/g)) {
    const antes = texto.slice(fin, m.index).slice(-60);
    fin = m.index + m[0].length;
    const monto = parsearMonto(m[1], m[2]);
    if (monto && !noEs.test(antes) && !noEsDespues.test(texto.slice(fin, fin + 25))) elegidos.push(monto);
  }
  const [primero] = elegidos;
  return primero && elegidos.every((x) => x.monto === primero.monto && x.moneda === primero.moneda) ? primero : null;
}

/** Quita RUT, correos, teléfonos y números de cuenta: ni la IA ni la base los necesitan. Deja montos y los 4 dígitos de la tarjeta. */
function ocultarDatos(s) {
  return String(s || '')
    .replace(/[\w.+-]+@[\w-]+(?:\.[\w-]+)+/g, '[correo]')
    .replace(/\b\d{1,2}\.?\d{3}\.?\d{3}\s?-\s?[\dkK]\b/g, '[rut]')
    .replace(/\+?56\s?9[\s-]?\d{4}[\s-]?\d{4}\b/g, '[teléfono]')
    .replace(/(US\$|USD|CLP|\$)?(\s?)(\b\d{8,}\b)/g, (todo, moneda, esp) => (moneda ? todo : esp + '[número]'));
}

/** Resta de cada compra lo que te devolvieron de ella (reembolso_de). No cambia la lista original. */
function netearDevoluciones(filas) {
  const devuelto = {};
  for (const f of filas) if (f && f.tipo === 'reembolso' && f.reembolso_de != null) devuelto[f.reembolso_de] = (devuelto[f.reembolso_de] || 0) + Number(f.monto);
  return filas.map((f) => (f && f.tipo === 'gasto' && f.id != null && devuelto[f.id]
    ? { ...f, monto: Math.max(0, Number(f.monto) - devuelto[f.id]) } : f));
}

/** "PAYPAL *HOSTING" o "PAYU *UBER" (intermediarios de pago) → "HOSTING" / "UBER"; quita espacios y puntuación sobrante; máximo 80 caracteres. */
function limpiarComercio(c) {
  return String(c || '').replace(/^(?:PAYPAL|PAYU)\s*\*\s*/i, '').replace(/\s+/g, ' ').replace(/[.,;:]+$/, '').trim().slice(0, 80);
}

// ---------------------------------------------------------------- límite de peticiones (OWASP API4)

/**
 * Ventanas fijas guardadas en el "static data" del workflow (persiste entre ejecuciones de producción).
 * limites: [{ nombre, max, ms }]. Solo cuenta la petición si TODAS las ventanas tienen cupo.
 * Devuelve { permitido: true } o { permitido: false, reintentarEnSeg, detalle }.
 */
function revisarLimite(estado, limites, ahora = Date.now()) {
  estado.limites = estado.limites && typeof estado.limites === 'object' ? estado.limites : {};
  const ventanas = limites.map((l) => {
    const v = estado.limites[l.nombre];
    return v && ahora - v.inicio < l.ms && ahora >= v.inicio ? { ...v } : { inicio: ahora, n: 0 };
  });
  const llena = limites.findIndex((l, i) => ventanas[i].n >= l.max);
  if (llena >= 0) {
    const seg = Math.ceil((ventanas[llena].inicio + limites[llena].ms - ahora) / 1000);
    return { permitido: false, reintentarEnSeg: seg, detalle: `Demasiadas peticiones; reintenta en ${seg} s` };
  }
  limites.forEach((l, i) => { estado.limites[l.nombre] = { inicio: ventanas[i].inicio, n: ventanas[i].n + 1 }; });
  return { permitido: true };
}

/** Los mismos límites, pero contados por separado para cada usuario (uno no le gasta el cupo al otro). */
function limitesDe(limites, usuario) {
  return limites.map((l) => ({ ...l, nombre: `${l.nombre}-u${usuario}` }));
}

// ---------------------------------------------------------------- fechas en hora de Chile
// Supabase devuelve las fechas en UTC ("2026-11-21T01:30:00+00:00" es el 20 a las 22:30 en Chile): nunca se corta
// el texto de la fecha para sacar el día, el mes o la hora; siempre se pasa por estas funciones.
const ZONA = 'America/Santiago';

/** Fecha y hora en Chile de un instante: { anio, mes, dia, hora, minuto, diaSemana (0 = lunes) }. */
function partesChile(fecha) {
  const p = Object.fromEntries(new Intl.DateTimeFormat('en-CA', {
    timeZone: ZONA, year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit',
    weekday: 'short', hourCycle: 'h23',
  }).formatToParts(new Date(fecha)).map((x) => [x.type, x.value]));
  const dias = { Mon: 0, Tue: 1, Wed: 2, Thu: 3, Fri: 4, Sat: 5, Sun: 6 };
  return {
    anio: Number(p.year), mes: Number(p.month), dia: Number(p.day),
    hora: Number(p.hour), minuto: Number(p.minute), diaSemana: dias[p.weekday],
  };
}

/** "AAAA-MM-DD HH:MM" en hora de Chile ("AAAA-MM-DD" si sinHora). */
function fechaChile(fecha, sinHora = false) {
  const t = partesChile(fecha);
  const p = (n) => String(n).padStart(2, '0');
  const dia = `${t.anio}-${p(t.mes)}-${p(t.dia)}`;
  return sinHora ? dia : `${dia} ${p(t.hora)}:${p(t.minuto)}`;
}

// EXPORT-START (se elimina al generar el workflow)
module.exports = {
  esPaqueteBanco, nombreBanco, parsearMonto, elegirMonto, ocultarDatos, netearDevoluciones, limpiarComercio, revisarLimite, limitesDe, partesChile, fechaChile, ZONA,
  GOOGLE_WALLET, BANCO_FALABELLA, BANCO_ESTADO, BANCO_RIPLEY, BANCOS, PAQUETES_EXACTOS, PAQUETES_EXCLUIDOS, PREFIJO_FALABELLA,
};
// EXPORT-END

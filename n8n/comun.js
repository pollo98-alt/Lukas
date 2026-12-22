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
const PAQUETES_EXACTOS = [BANCO_FALABELLA, GOOGLE_WALLET, BANCO_ESTADO, BANCO_RIPLEY];

/** Nombre del banco que se guarda en la transacción según la app que avisó. */
function nombreBanco(paquete) {
  if (paquete === GOOGLE_WALLET) return 'Google Wallet';
  if (paquete === BANCO_ESTADO) return 'BancoEstado';
  if (paquete === BANCO_RIPLEY) return 'Banco Ripley';
  return 'Banco Falabella';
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
  esPaqueteBanco, nombreBanco, parsearMonto, limpiarComercio, revisarLimite, limitesDe, partesChile, fechaChile, ZONA,
  GOOGLE_WALLET, BANCO_FALABELLA, BANCO_ESTADO, BANCO_RIPLEY, PAQUETES_EXACTOS, PAQUETES_EXCLUIDOS, PREFIJO_FALABELLA,
};
// EXPORT-END

// Lógica del workflow "Gastos - Comprobantes de transferencia".
// La app comparte el comprobante (imagen) del banco, lo lee en el teléfono (ML Kit) y envía SOLO el
// texto, ordenado en filas "Etiqueta | Valor". Aquí se lee con reglas, sin IA.
// Formatos: Banco Falabella ("Transferencia Realizada", "Destinatario", "Fecha", "Hora") y los de otros bancos
// como Banco Edwards / Banco de Chile ("Transferencia exitosa", "Nombre", "Fecha y hora", "Monto transferido").
// Se incrusta en el workflow con generar-workflow.js; se prueba con: node --test n8n/*.test.js

// IMPORT-START (generar-workflow.js incrusta aquí comun.js)
const { parsearMonto, limpiarComercio, revisarLimite, limitesDe } = require('./comun.js');
// IMPORT-END

const MAX_TEXTO_COMPROBANTE = 3000;
const DIAS_ATRAS_COMPROBANTE = 60;
// Holgado: es una acción manual (compartir), pero se protege igual la tabla si se filtra el token
const LIMITES_COMPROBANTE = [
  { nombre: 'comp-10min', max: 30, ms: 10 * 60e3 },
  { nombre: 'comp-dia', max: 200, ms: 24 * 3600e3 },
];

/** Valida lo que llega al webhook. Devuelve { valida: true, comprobante } o { valida: false, detalle }. */
function validarComprobante(body) {
  const no = (detalle) => ({ valida: false, detalle });
  if (!body || typeof body !== 'object' || Array.isArray(body)) return no('Cuerpo inválido');
  const { id, texto, recibida_en: recibidaEn } = body;
  if (typeof id !== 'string' || !/^comp:[0-9a-f]{32}$/.test(id)) return no('id inválido');
  if (typeof texto !== 'string' || !texto.trim()) return no('El comprobante no tiene texto legible');
  if (typeof recibidaEn !== 'string' || Number.isNaN(Date.parse(recibidaEn))) return no('fecha inválida');
  return { valida: true, comprobante: { id, texto: texto.slice(0, MAX_TEXTO_COMPROBANTE), recibida_en: recibidaEn } };
}

/**
 * Valor de la fila "Etiqueta | Valor" (o "Etiqueta: Valor"). Si la etiqueta está sola en su fila (el banco puso el
 * valor debajo), usa la fila siguiente. desde: índice de la primera fila donde buscar.
 */
function valorDe(lineas, etiqueta, desde = 0) {
  const conValor = new RegExp('^\\s*(?:' + etiqueta + ')\\s*[|:]\\s*(.+?)\\s*$', 'i');
  const sola = new RegExp('^\\s*(?:' + etiqueta + ')\\s*:?\\s*$', 'i');
  for (let i = desde; i < lineas.length; i++) {
    const m = lineas[i].match(conValor);
    if (m) return m[1];
    if (sola.test(lineas[i]) && i + 1 < lineas.length && !/[|:]/.test(lineas[i + 1])) return lineas[i + 1];
  }
  return null;
}

// Etiquetas que usan los distintos bancos (el OCR a veces pierde las tildes o lee "N°" en vez de "Nº")
const ETQ_DESTINATARIO = 'destinatario|nombre (?:del )?destinatario|nombre (?:del )?beneficiario|beneficiario|para';
const ETQ_NOMBRE = 'nombre(?: y apellido)?|titular';
const ETQ_ORIGEN = 'origen|cuenta de origen|nombre (?:del )?(?:origen|remitente)|remitente';
const ETQ_FECHA = 'fecha(?: y hora)?(?: de (?:la )?(?:operaci[oó]n|transferencia))?';
const ETQ_HORA = 'hora(?: de (?:la )?(?:operaci[oó]n|transferencia))?';
const ETQ_OPERACION = 'n(?:ro\\.?|\\S{0,2})\\s*de\\s*operaci[oó]n|n[uú]mero de operaci[oó]n|n(?:ro\\.?|\\S{0,2})\\s*de\\s*comprobante|' +
  'n[uú]mero de comprobante|c[oó]digo de (?:transacci[oó]n|operaci[oó]n|transferencia)|folio|id de transacci[oó]n';
const ETQ_MONTO = 'monto(?: transferido| de la transferencia| a transferir)?|total transferido|importe';
// Título de sección: "Destinatario" u "Origen" solos en su fila, con los datos (Nombre, RUT...) debajo
const SECCION_DESTINATARIO = /^\s*(?:datos (?:del )?)?(?:destinatario|beneficiario)\s*:?\s*$/i;
const SECCION_ORIGEN = /^\s*(?:datos (?:de )?(?:la )?)?(?:origen|cuenta de origen|remitente)\s*:?\s*$/i;

const MESES = { ene: 1, feb: 2, mar: 3, abr: 4, may: 5, jun: 6, jul: 7, ago: 8, sep: 9, set: 9, oct: 10, nov: 11, dic: 12 };

/** "19/11/2026", "19-11-2026", "22 de noviembre de 2026" o "22 nov 2026" → { dia, mes, anio } o null. */
function leerFecha(texto) {
  const s = String(texto || '');
  const n = s.match(/(\d{1,2})[/-](\d{1,2})[/-](\d{4})/);
  if (n) return { dia: Number(n[1]), mes: Number(n[2]), anio: Number(n[3]) };
  const t = s.match(/(\d{1,2})\s*(?:de\s+)?([a-záéíóú]{3})[a-záéíóú]*\.?\s*(?:de\s+|del\s+)?(\d{4})/i);
  const mes = t && MESES[sinTildes(t[2]).slice(0, 3)];
  return mes ? { dia: Number(t[1]), mes, anio: Number(t[3]) } : null;
}

/** Banco desde el que se hizo la transferencia: el logo o encabezado que aparece antes de los datos. */
function bancoDe(lineas) {
  const encabezado = lineas.slice(0, 4).join(' ');
  if (/edwards/i.test(encabezado)) return 'Banco Edwards';
  if (/banco de chile/i.test(encabezado)) return 'Banco de Chile';
  // BCI y otros: el comprobante en PDF trae el nombre del banco arriba
  for (const [patron, nombre] of [[/\bbci\b/i, 'BCI'], [/banco\s*estado/i, 'BancoEstado'], [/santander/i, 'Santander'],
    [/scotiabank/i, 'Scotiabank'], [/ita[uú]/i, 'Itaú'], [/banco\s+security/i, 'Banco Security'], [/mercado\s*pago/i, 'Mercado Pago'],
    [/\btenpo\b/i, 'Tenpo'], [/\bmach\b/i, 'MACH']]) {
    if (patron.test(encabezado)) return nombre;
  }
  return 'Banco Falabella';
}

const sinTildes = (s) => String(s || '').normalize('NFD').replace(/\p{Diacritic}/gu, '').toLowerCase()
  .replace(/[^a-z\s]/g, ' ').replace(/\s+/g, ' ').trim();

/** ¿El destinatario eres tú? (traspaso a otra cuenta propia: no es un gasto). Compara nombre + primer apellido. */
function esPropia(origen, destinatario) {
  const o = sinTildes(origen).split(' ').filter((p) => p.length > 1);
  const d = sinTildes(destinatario).split(' ').filter((p) => p.length > 1);
  if (o.length < 2 || d.length < 2) return false;
  // Origen suele venir completo ("PEDRO PABLO SOTO S.."); el destinatario puede venir sin segundo nombre
  return d[0] === o[0] && d.slice(1).some((p) => o.slice(1).includes(p));
}

const titulo = (s) => String(s).toLowerCase().replace(/(^|\s)\S/g, (c) => c.toUpperCase());

/**
 * Lee el texto del comprobante. Devuelve { guardar: true, fila, detalle } o { guardar: false, detalle }.
 * ahora: para rechazar fechas imposibles.
 */
function leerComprobante(c, ahora = Date.now()) {
  const no = (detalle) => ({ guardar: false, detalle });
  const lineas = c.texto.split(/\r?\n/).map((l) => l.trim()).filter(Boolean);
  const plano = lineas.join(' ');

  // Falabella: "Transferencia Realizada". Edwards / Banco de Chile y otros: "Transferencia exitosa",
  // "Comprobante de transferencia", "Transferencia enviada", "realizada con éxito"...
  const exitosa = /transferiste|transferencia\s+(?:realizada|exitosa|enviada|efectuada|completada|aprobada)|comprobante\s+de\s+transferencia|(?:realizada|efectuada)\s+con\s+[eé]xito/i;
  if (!exitosa.test(plano)) return no('No parece un comprobante de transferencia realizada');
  if (/rechazad|fallid|no realizada|no se pudo|pendiente/i.test(plano)) return no('La transferencia no aparece como realizada');

  // Monto: primero la fila "Monto" (si existe), si no el primer "$". El OCR a veces lee el "$" como "S"; en ese caso
  // se exige el formato de miles con punto. Algunos bancos escriben "$ 20.000" o "CLP 20.000".
  const RE_MONTO = /(?:\$|\bCLP)\s?(\d{1,3}(?:[.,]\d{3})+|\d+)(?:,\d{1,2})?/i;
  const filaMonto = valorDe(lineas, ETQ_MONTO);
  const m = (filaMonto && filaMonto.match(RE_MONTO)) || plano.match(RE_MONTO) || plano.match(/\bS\s?(\d{1,3}(?:\.\d{3})+)\b/);
  const monto = m && parsearMonto('$', m[1]);
  if (!monto) return no('No encontré el monto en el comprobante');

  // Destinatario: "Destinatario | Nombre". Si "Destinatario" es un título de sección (Edwards), el nombre viene en la
  // fila "Nombre" que le sigue. Igual con el origen.
  const secDest = lineas.findIndex((l) => SECCION_DESTINATARIO.test(l));
  const secOrig = lineas.findIndex((l) => SECCION_ORIGEN.test(l));
  const destinatario = (secDest >= 0 && valorDe(lineas, ETQ_NOMBRE, secDest + 1)) || valorDe(lineas, ETQ_DESTINATARIO);
  // Algunos bancos (p. ej. Edwards) ocultan el nombre del destinatario por política: la transferencia igual es plata que
  // sale, así que se guarda como "Transferencia enviada" en vez de descartarla.
  const conNombre = destinatario && /[a-záéíóúñ]{2}/i.test(destinatario) ? destinatario : null;
  const origen = (secOrig >= 0 && valorDe(lineas, ETQ_NOMBRE, secOrig + 1)) || valorDe(lineas, ETQ_ORIGEN);
  // A otra cuenta tuya: se guarda como traspaso (se ve en el historial, no es gasto)
  const propia = Boolean(conNombre && esPropia(origen, conNombre));

  const textoFecha = valorDe(lineas, ETQ_FECHA) || '';
  const f = leerFecha(textoFecha) || leerFecha(plano);
  if (!f) return no('No encontré la fecha en el comprobante');
  // La hora puede venir en su propia fila o junto a la fecha ("22/11/2026 14:35")
  const h = (valorDe(lineas, ETQ_HORA) || '').match(/(\d{1,2}):(\d{2})(?::(\d{2}))?/)
    || textoFecha.match(/\b(\d{1,2}):(\d{2})(?::(\d{2}))?/);
  const p = (n) => String(n).padStart(2, '0');
  const { dia, mes, anio } = f;
  if (mes < 1 || mes > 12 || dia < 1 || dia > 31) return no('Fecha del comprobante inválida');
  const aprox = Date.UTC(anio, mes - 1, dia);
  if (aprox > ahora + 2 * 24 * 3600e3 || aprox < ahora - DIAS_ATRAS_COMPROBANTE * 24 * 3600e3) {
    return no('La fecha del comprobante está fuera de rango');
  }
  // Postgres interpreta la zona horaria por nombre (maneja el horario de verano)
  const fecha = `${anio}-${p(mes)}-${p(dia)} ${h ? `${p(h[1])}:${h[2]}:${h[3] || '00'}` : '12:00:00'} America/Santiago`;

  // N.º de operación: identifica la transferencia (compartirla dos veces no la duplica)
  const op = (valorDe(lineas, ETQ_OPERACION) || '').replace(/\D/g, '');
  const origenId = op.length >= 6 ? `transferencia:${op}` : `comprobante:${c.id.slice(5)}`;

  const nombre = propia ? 'Traspaso entre mis cuentas' : conNombre ? limpiarComercio(titulo(conNombre.replace(/\.{2,}$/, ''))) : 'Transferencia enviada';
  const fila = {
    origen_id: origenId,
    origen: 'comprobante',
    tipo: propia ? 'traspaso' : 'gasto',
    app_origen: 'comprobante',
    fecha,
    monto: monto.monto,
    moneda: 'CLP',
    comercio: nombre,
    categoria: propia ? null : 'Transferencias',
    tarjeta: null,
    banco: bancoDe(lineas),
    descripcion_original: (propia ? nombre : conNombre ? `Transferencia a ${nombre}` : 'Transferencia (el banco no muestra el destinatario)').slice(0, 500),
  };
  const detalle = propia ? 'Transferencia a tu propia cuenta: no cuenta como gasto' : conNombre ? `Transferencia a ${nombre} · Transferencias`
    : 'Transferencia enviada (el banco no muestra a quién) · Transferencias';
  return { guardar: true, fila, detalle };
}

/** Nodo "Leer comprobante": valida y lee. */
function procesarComprobante(body, ahora = Date.now()) {
  const v = validarComprobante(body);
  if (!v.valida) return { guardar: false, detalle: v.detalle };
  return leerComprobante(v.comprobante, ahora);
}

// EXPORT-START (se elimina al generar el workflow)
module.exports = { validarComprobante, leerComprobante, procesarComprobante, esPropia, leerFecha, LIMITES_COMPROBANTE };
// EXPORT-END

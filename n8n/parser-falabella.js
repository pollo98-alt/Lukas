// Parser de correos de compra de Banco Falabella (CMR / Débito).
// Se incrusta en el nodo "Code" del workflow (ver generar-workflow.js).
// Si un correo real no se reconoce, ajusta las expresiones de abajo y vuelve a generar.

// IMPORT-START (generar-workflow.js incrusta aquí comun.js)
const { parsearMonto, elegirMonto, ocultarDatos } = require('./comun.js');
// IMPORT-END

function limpiarTexto(s) {
  return String(s || '')
    .replace(/<style[\s\S]*?<\/style>/gi, ' ')
    .replace(/<br\s*\/?>|<\/(p|div|tr|td|li|h\d)>/gi, '\n')
    .replace(/<[^>]+>/g, ' ')
    .replace(/&nbsp;/gi, ' ').replace(/&amp;/gi, '&').replace(/&#36;/g, '$')
    .replace(/&aacute;/gi, 'á').replace(/&eacute;/gi, 'é').replace(/&iacute;/gi, 'í')
    .replace(/&oacute;/gi, 'ó').replace(/&uacute;/gi, 'ú').replace(/&ntilde;/gi, 'ñ')
    // "n&#xFA;mero" → "número"
    .replace(/&#x([0-9a-f]{1,5});/gi, (_, h) => String.fromCodePoint(parseInt(h, 16)))
    .replace(/&#(\d{1,6});/g, (_, d) => String.fromCodePoint(Math.min(Number(d), 0x10ffff)))
    .replace(/[ \t\r\f\v]+/g, ' ')
    .replace(/\n\s*/g, '\n')
    .trim();
}

function parsearFalabella(textoCrudo, fechaCorreo) {
  const texto = limpiarTexto(textoCrudo);
  const plano = texto.replace(/\n/g, ' ');

  if (/rechazad|no (fue|ha sido) aprobad/i.test(plano)) return { error: 'rechazada' };
  // "Se anuló/reversó tu compra", "devolución de tu compra": la base la descuenta de esa compra si la encuentra.
  // La publicidad también habla de devoluciones ("cambios y devoluciones gratis"): sin una de estas frases se ignora.
  const anulada = /se (?:ha )?(?:revers[oó]|anul[oó])|(?:devoluci[oó]n|reversa|anulaci[oó]n) de (?:tu|su|la|una) (?:compra|transacci[oó]n)|compra (?:ha sido |fue )?(?:anulada|reversada)/i.test(plano);
  if (!anulada && /anulad|revers|devoluci/i.test(plano)) return { error: 'anulación o devolución sin compra clara' };

  // La cartola mensual trae saldos, sumas y publicidad: no es un movimiento (una entró como ingreso de $300.000)
  if (/\b(?:tu|su) cartola\b|cartola (?:del? mes|mensual)|adjunto en este (?:mail|correo)/i.test(plano)) return { error: 'cartola' };

  // Transferencias y abonos van antes que el filtro de compras: el HTML puede decir "compra" en el pie o en enlaces
  if (!anulada && /transferencia|abono|dep[oó]sito|transferido/i.test(plano)) {
    if (/entre mis cuentas/i.test(plano)) {
      // En cualquier sentido es la misma plata: se ve en el historial, pero no es ingreso ni gasto
      const r = parsearIngreso(plano, fechaCorreo);
      return r.error ? r : { ...r, tipo: 'traspaso', comercio: 'Traspaso entre mis cuentas' };
    }
    // Se pide una frase que diga que la plata LLEGÓ; palabras sueltas ("abono", "tu cuenta") aparecen en la publicidad
    const recibida = new RegExp([
      '(?:transferencia|transferido|abono|dep[oó]sito)[^.$]{0,80}\\ba (?:su|tu) cuenta',
      'transferencia de fondos recibida', 'has recibido', 'recibiste', 'te (?:ha|han) transferido',
      '(?:abono|dep[oó]sito)[^$]{0,60}\\$',
    ].join('|'), 'i').test(plano);
    // Las que tú envías no se cuentan (ni gasto ni ingreso); ante la duda también se ignoran
    return recibida ? parsearIngreso(plano, fechaCorreo) : { error: 'transferencia enviada' };
  }

  // Publicidad de la tienda (ofertas con precios): nunca es un cobro
  if (/precio normal|ver producto|para recibir nuestros emails|cancelar suscripci[oó]n|ver en el navegador/i.test(plano)) return { error: 'publicidad' };

  if (!/compra|cargo|transacci[oó]n|pago en/i.test(plano)) return { error: 'no parece compra' };

  const monto = extraerMonto(plano);
  if (!monto) return { error: 'sin monto' };

  // ---- Tarjeta (últimos 4)
  const t = plano.match(/(?:terminad[ao]|terminaci[oó]n|termina|finalizad[ao])\s+en\s*[*xX•·]*\s*(\d{4})/i)
         || plano.match(/[*xX•]{2,}\s?(\d{4})\b/);
  const tarjeta = t ? t[1] : null;

  // ---- Comercio: con etiqueta ("Comercio: XYZ") o en la frase ("... en XYZ el 18/11/2026")
  let comercio = null;
  const etiqueta = texto.match(/comercio\s*:?\s*([^\n]+)/i);
  if (etiqueta) {
    comercio = etiqueta[1].split(/\s+(?:fecha|monto|hora|tarjeta|cuotas?)\b/i)[0];
  } else {
    // Quitar "terminada en 1234" para que su "en" no se confunda con el del comercio
    const sinTarjeta = plano.replace(/(?:terminad[ao]|terminaci[oó]n|termina|finalizad[ao])\s+en\s*[*xX•·]*\s*\d{4}/gi, ' ');
    const fin = '(?=\\s+(?:el\\s+(?:d[ií]a\\s+)?\\d|con\\s+(?:fecha|tu|su|cargo)\\b|por\\s+(?:un\\s+)?(?:monto|US|\\$)|a\\s+las|\\d{1,2}[/-]\\d{1,2})|[.,;]\\s|[.,;]?$)';
    const re = new RegExp('\\ben\\s+(?:el\\s+comercio\\s+)?([A-Za-z0-9][^\\n]{1,60}?)' + fin, 'gi');
    for (const x of sinTarjeta.matchAll(re)) {
      const cand = x[1].trim();
      if (/^\d+$/.test(cand) || /^(tu|su|la|el|los|las|cuotas?|l[ií]nea|pesos|d[oó]lares)\b/i.test(cand)) continue;
      comercio = cand;
      break;
    }
  }
  comercio = (comercio || 'Desconocido').replace(/\s+/g, ' ').replace(/[.,;:]+$/, '').trim().slice(0, 80);

  if (anulada && comercio === 'Desconocido') return { error: 'anulación sin comercio' };

  return {
    tipo: anulada ? 'reembolso' : 'gasto',
    ...(anulada ? { anulacion: true } : {}),
    fecha: extraerFecha(plano, fechaCorreo),
    monto: monto.monto,
    moneda: monto.moneda,
    comercio,
    tarjeta,
    banco: 'Banco Falabella',
    descripcion_original: ocultarDatos(plano).slice(0, 500),
  };
}

/** Transferencia o abono recibido: comercio = quien te transfirió. */
function parsearIngreso(plano, fechaCorreo) {
  const monto = extraerMonto(plano);
  if (!monto) return { error: 'transferencia sin monto' };
  const r = plano.match(/cliente\s+(.+?)\s+ha\s+(?:instru[ií]do|realizado)/i)
         || plano.match(/(?:de|desde)\s+([A-ZÁÉÍÓÚÑ][A-ZÁÉÍÓÚÑ.\s]{2,60}?)\s+(?:te|ha|por)\b/)
         || plano.match(/(?:remitente|origen|nombre)\s*:?\s*([A-ZÁÉÍÓÚÑa-záéíóúñ.\s]{3,60}?)(?=\s+(?:rut|banco|cuenta|monto)\b)/i);
  const remitente = (r ? r[1] : 'Transferencia recibida').replace(/\s+/g, ' ').trim().slice(0, 80);
  return {
    tipo: 'ingreso',
    fecha: extraerFecha(plano, fechaCorreo),
    monto: monto.monto,
    moneda: monto.moneda,
    comercio: remitente,
    tarjeta: null,
    banco: 'Banco Falabella',
    descripcion_original: ocultarDatos(plano).slice(0, 500),
  };
}

/** Monto: el único que no es saldo, cupo ni comisión; si hay varios, el que está junto a "compra/cargo/monto/total", si no, el primero del texto. */
function extraerMonto(plano) {
  const claro = elegirMonto(plano);
  if (claro) return claro;
  const reMonto = /(US\$|USD|\$)\s?([\d.,]*\d)/;
  const cerca = plano.match(new RegExp('(?:compra|cargo|monto|total)[^$]{0,40}?' + reMonto.source, 'i'));
  const m = cerca ? [cerca[0], cerca[1], cerca[2]] : plano.match(reMonto);
  return m && parsearMonto(m[1], m[2]);
}

/** Fecha en hora de Chile. Prefiere una fecha seguida de hora ("18-11-2026 Hora 14:12"); si no hay, la del correo. */
function extraerFecha(plano, fechaCorreo) {
  const p = (n) => String(n).padStart(2, '0');
  const f = plano.match(/(\d{1,2})[/-](\d{1,2})[/-](\d{4})\D{1,15}?(\d{1,2}):(\d{2})/)
         || plano.match(/(\d{1,2})[/-](\d{1,2})[/-](\d{4})/);
  if (!f) return fechaCorreo ? new Date(fechaCorreo).toISOString() : new Date().toISOString();
  // Postgres interpreta la zona horaria por nombre (maneja horario de verano)
  return `${f[3]}-${p(f[2])}-${p(f[1])} ${p(f[4] || 12)}:${p(f[5] || 0)}:00 America/Santiago`;
}

// EXPORT-START (se elimina al generar el workflow)
module.exports = { parsearFalabella, limpiarTexto };
// EXPORT-END

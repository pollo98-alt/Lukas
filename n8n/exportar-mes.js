// Lógica del workflow "Gastos - Exportar mes a Drive" (el día 1 de cada mes, el mes anterior).
// Genera tres tablas: movimientos (legible), resumen (por categoría) y dataset (normalizado para ML).
// Se incrusta en el workflow con generar-workflow.js; se prueba con: node --test n8n/*.test.js

// IMPORT-START (generar-workflow.js incrusta aquí comun.js)
const { partesChile, netearDevoluciones } = require('./comun.js');
// IMPORT-END

const MESES = ['enero', 'febrero', 'marzo', 'abril', 'mayo', 'junio', 'julio', 'agosto', 'septiembre', 'octubre',
  'noviembre', 'diciembre'];

/**
 * El mes anterior (en hora de Chile) a "ahora". Devuelve la etiqueta "AAAA-MM", el nombre legible y un rango UTC
 * amplio (±1 día) para la consulta a Supabase; el filtro exacto por mes se hace después con partesChile.
 */
function mesAnterior(ahora = Date.now()) {
  const hoy = partesChile(ahora);
  const anio = hoy.mes === 1 ? hoy.anio - 1 : hoy.anio;
  const mes = hoy.mes === 1 ? 12 : hoy.mes - 1;
  return rangoMes(anio, mes);
}

/**
 * Mes a exportar: el día 1 (ejecución programada) es el mes anterior; cualquier otro día (ejecución a mano) es el
 * mes en curso hasta hoy, para poder revisar el avance sin esperar a fin de mes.
 */
function mesAExportar(ahora = Date.now()) {
  const hoy = partesChile(ahora);
  return hoy.dia === 1 ? mesAnterior(ahora) : rangoMes(hoy.anio, hoy.mes);
}

function rangoMes(anio, mes) {
  const p = (n) => String(n).padStart(2, '0');
  const desde = new Date(Date.UTC(anio, mes - 1, 1) - 24 * 3600e3).toISOString();
  const hasta = new Date(Date.UTC(mes === 12 ? anio + 1 : anio, mes === 12 ? 0 : mes, 1) + 24 * 3600e3).toISOString();
  return { anio, mes, etiqueta: `${anio}-${p(mes)}`, nombre: `${MESES[mes - 1]} ${anio}`, desde, hasta };
}

// Intermediarios de pago que ensucian el nombre del comercio
const PREFIJOS_PAGO = /^(payu|merpago|mercadopago|mercado pago|paypal|dl|sumup|getnet|flow|payscan|transbank|webpay)\s+/;

/** "PAYU UBER TRIP SANTIAGO CHL" → "uber trip"; "MERPAGO SUSHIEJEMPLO" → "sushiejemplo". */
function normalizarComercio(c) {
  let s = String(c || '').normalize('NFD').replace(/\p{Diacritic}/gu, '').toLowerCase()
    .replace(/[^a-z0-9\s]/g, ' ').replace(/\d+/g, ' ').replace(/\s+/g, ' ').trim();
  for (let i = 0; i < 2; i++) s = s.replace(PREFIJOS_PAGO, '');
  // Ciudad y país al final ("santiago chl", "las condes chl", "san francisco usa")
  s = s.replace(/\s+(chl|chile|usa|us|cl)$/, '').replace(/\s+(santiago|las condes|providencia|vitacura|nunoa|san francisco)$/, '');
  return s.trim();
}

/** Hash corto y estable (FNV-1a) para anonimizar nombres de personas sin poder revertirlo a simple vista. */
function hashCorto(s) {
  let h = 0x811c9dc5;
  for (const ch of String(s).toLowerCase().trim()) { h ^= ch.codePointAt(0); h = Math.imul(h, 0x01000193) >>> 0; }
  return h.toString(16).padStart(8, '0').slice(0, 6);
}

/** ¿El "comercio" es una persona? (quien te transfiere o a quien le transfieres) */
const esPersona = (f) => f.tipo === 'ingreso' || f.tipo === 'traspaso' || f.categoria === 'Transferencias';

/**
 * Arma las tres tablas a partir de las filas de Supabase. Solo incluye las del mes indicado (hora de Chile).
 * Devuelve { movimientos, resumen, dataset, totales }.
 */
function prepararExportacion(filas, rango) {
  const p = (n) => String(n).padStart(2, '0');
  const delMes = (filas || [])
    .filter((f) => f && f.fecha && Number.isFinite(Number(f.monto)))
    .map((f) => ({ ...f, monto: Number(f.monto), t: partesChile(f.fecha) }))
    .filter((f) => f.t.anio === rango.anio && f.t.mes === rango.mes)
    .sort((a, b) => new Date(a.fecha) - new Date(b.fecha));

  const movimientos = delMes.map((f) => ({
    fecha: `${f.t.anio}-${p(f.t.mes)}-${p(f.t.dia)} ${p(f.t.hora)}:${p(f.t.minuto)}`,
    tipo: f.tipo,
    comercio: f.comercio,
    categoria: f.categoria || 'Otros',
    monto: f.monto,
    moneda: f.moneda || 'CLP',
    tarjeta: f.tarjeta || '',
    origen: f.origen || '',
  }));

  const dataset = delMes.map((f) => ({
    id: f.id,
    fecha_utc: new Date(f.fecha).toISOString(),
    fecha_local: `${f.t.anio}-${p(f.t.mes)}-${p(f.t.dia)} ${p(f.t.hora)}:${p(f.t.minuto)}`,
    anio: f.t.anio,
    mes: f.t.mes,
    dia: f.t.dia,
    dia_semana: f.t.diaSemana,
    hora: f.t.hora,
    fin_de_semana: f.t.diaSemana >= 5 ? 1 : 0,
    tipo: f.tipo,
    monto: f.monto,
    moneda: f.moneda || 'CLP',
    comercio: esPersona(f) ? `persona_${hashCorto(f.comercio)}` : f.comercio,
    comercio_normalizado: esPersona(f) ? `persona_${hashCorto(f.comercio)}` : normalizarComercio(f.comercio),
    categoria: f.categoria || 'Otros',
    categoria_manual: f.categoria_manual ? 1 : 0,
    origen: f.origen || '',
    app_origen: f.app_origen || '',
  }));

  const clp = delMes.filter((f) => (f.moneda || 'CLP') === 'CLP');
  const gastos = netearDevoluciones(clp).filter((f) => f.tipo === 'gasto' && f.monto > 0);   // el pago de la tarjeta no es gasto (sus compras ya están)
  const ingresos = clp.filter((f) => f.tipo === 'ingreso');
  const suma = (l) => l.reduce((s, f) => s + f.monto, 0);
  const totalGastos = suma(gastos);
  const porCategoria = {};
  for (const f of gastos) {
    const c = f.categoria || 'Otros';
    porCategoria[c] = porCategoria[c] || { total: 0, cantidad: 0 };
    porCategoria[c].total += f.monto; porCategoria[c].cantidad += 1;
  }
  const resumen = Object.entries(porCategoria).sort((a, b) => b[1].total - a[1].total).map(([categoria, v]) => ({
    concepto: categoria, tipo: 'gasto', cantidad: v.cantidad, total_clp: Math.round(v.total),
    porcentaje: totalGastos ? Math.round((v.total / totalGastos) * 1000) / 10 : 0,
  }));
  const totales = {
    gastos: Math.round(totalGastos), ingresos: Math.round(suma(ingresos)),
    balance: Math.round(suma(ingresos) - totalGastos), movimientos: delMes.length,
  };
  resumen.push(
    { concepto: 'TOTAL GASTOS', tipo: 'total', cantidad: gastos.length, total_clp: totales.gastos, porcentaje: 100 },
    { concepto: 'TOTAL INGRESOS', tipo: 'total', cantidad: ingresos.length, total_clp: totales.ingresos, porcentaje: null },
    { concepto: 'BALANCE (ingresos - gastos)', tipo: 'total', cantidad: null, total_clp: totales.balance, porcentaje: null },
  );
  return { movimientos, resumen, dataset, totales };
}

// EXPORT-START (se elimina al generar el workflow)
module.exports = { partesChile, mesAnterior, mesAExportar, rangoMes, normalizarComercio, hashCorto, prepararExportacion };
// EXPORT-END

import React from "react";
import { AbsoluteFill, interpolate, spring, useCurrentFrame, useVideoConfig } from "remotion";
import { CapturaApp, Telefono } from "../componentes/Telefono";
import { IconoLukas } from "../componentes/Icono";
import { Titular } from "../componentes/Titular";
import { AZUL, AZUL_CLARO, INTER, SUAVE } from "../marca";

const ANCHO_PANTALLA = 610;

// Tramos de la demo (frames relativos a la escena). Cada cambio cae en un golpe de música.
const TRAMOS = [
  { desde: 0, hasta: 120, texto: "Registra tus|compras sola" },
  { desde: 120, hasta: 240, texto: "Tu saldo,|siempre al día" },
  { desde: 240, hasta: 360, texto: "Oculta tus montos|con un toque" },
  { desde: 360, hasta: 480, texto: "Entiende tus hábitos" },
  { desde: 480, hasta: 600, texto: "Pregúntale a la IA" },
];

const limitar = { extrapolateLeft: "clamp", extrapolateRight: "clamp" } as const;

/** Pantalla que entra deslizándose desde la derecha (como al cambiar de pestaña en la app). */
const Diapositiva: React.FC<{ desde: number; hasta: number; children: React.ReactNode }> = ({ desde, hasta, children }) => {
  const frame = useCurrentFrame();
  if (frame < desde - 1 || frame > hasta + 16) return null;
  const entra = interpolate(frame, [desde, desde + 16], [1, 0], { ...limitar, easing: SUAVE });
  const sale = interpolate(frame, [hasta, hasta + 16], [0, 1], { ...limitar, easing: SUAVE });
  return (
    <div style={{ position: "absolute", inset: 0, transform: `translateX(${entra * 100 - sale * 30}%)`, opacity: desde === 0 ? 1 : 1 - sale * 0.6 }}>
      {children}
    </div>
  );
};

// Zona que se desliza (px de captura): el encabezado y la barra de pestañas quedan quietos, como en la app
const CUERPO_DESDE = 168;
const CUERPO_HASTA = 2063;

/** Desliza la pantalla hacia arriba. `salto`: cuántos píxeles separan ambas capturas, para que calcen sin repetirse. */
const Desliza: React.FC<{ arriba: string; abajo: string; en: number; salto: number }> = ({ arriba, abajo, en, salto }) => {
  const frame = useCurrentFrame();
  const k = interpolate(frame, [en, en + 24], [0, 1], { ...limitar, easing: SUAVE });
  const s = ANCHO_PANTALLA / 1080;
  const alto = (CUERPO_HASTA - CUERPO_DESDE) * s;
  const cuerpo = (archivo: string, y: number) => (
    <div style={{ position: "absolute", left: 0, right: 0, top: y, height: alto, overflow: "hidden" }}>
      {/* CapturaApp deja 96 px para la barra de estado: se descuentan aquí */}
      <div style={{ position: "absolute", left: 0, right: 0, top: -(CUERPO_DESDE + 96) * s, height: 2378 * s }}>
        <CapturaApp archivo={archivo} ancho={ANCHO_PANTALLA} />
      </div>
    </div>
  );
  return (
    <>
      <CapturaApp archivo={arriba} ancho={ANCHO_PANTALLA} />
      <div style={{ position: "absolute", left: 0, right: 0, top: (CUERPO_DESDE + 96) * s, height: alto, overflow: "hidden", background: "#F4F4F1" }}>
        {cuerpo(arriba, -k * salto * s)}
        {cuerpo(abajo, (1 - k) * salto * s)}
      </div>
    </>
  );
};

/** Notificación estilo Android que baja dentro del teléfono. Mismos textos que usan el banco y la app. */
const Aviso: React.FC<{ aparece: number; icono: React.ReactNode; app: string; titulo: string; texto: string; desplazarY?: number }> = ({
  aparece, icono, app, titulo, texto, desplazarY = 0,
}) => {
  const frame = useCurrentFrame();
  const { fps } = useVideoConfig();
  const v = spring({ frame: frame - aparece, fps, config: { damping: 14, stiffness: 120 } });
  return (
    <div
      style={{
        position: "absolute", left: 22, right: 22, top: 90 + desplazarY,
        transform: `translateY(${(1 - v) * -260}px)`, opacity: v,
        background: "rgba(255,255,255,0.97)", borderRadius: 30, padding: "22px 24px",
        boxShadow: "0 18px 40px rgba(0,0,0,0.25)", fontFamily: INTER, display: "flex", gap: 16,
      }}
    >
      <div style={{ width: 54, height: 54, borderRadius: 999, overflow: "hidden", flexShrink: 0, display: "flex", alignItems: "center", justifyContent: "center" }}>
        {icono}
      </div>
      <div style={{ flex: 1, minWidth: 0 }}>
        <div style={{ fontSize: 19, color: "#6b6f78", fontWeight: 600 }}>{app} · ahora</div>
        <div style={{ fontSize: 26, color: "#121211", fontWeight: 800, marginTop: 2 }}>{titulo}</div>
        <div style={{ fontSize: 22, color: "#44474e", marginTop: 2, lineHeight: 1.25 }}>{texto}</div>
      </div>
    </div>
  );
};

/** Círculo que marca dónde se toca la pantalla (x, y en píxeles de la captura). */
const Toque: React.FC<{ en: number; x: number; y: number }> = ({ en, x, y }) => {
  const frame = useCurrentFrame();
  const s = ANCHO_PANTALLA / 1080;
  const k = interpolate(frame, [en - 12, en, en + 16], [0, 0.5, 1], limitar);
  return (
    <div
      style={{
        position: "absolute", left: x * s - 45, top: (y + 96) * s - 45, width: 90, height: 90, borderRadius: 999,
        background: "rgba(255,255,255,0.55)", border: "3px solid #fff",
        opacity: Math.sin(k * Math.PI), transform: `scale(${0.6 + k * 0.8})`,
      }}
    />
  );
};

/** Escena 4 (0:14–0:34): la app en acción, con capturas reales de la versión demo (datos inventados). */
export const Escena4Demo: React.FC = () => {
  const frame = useCurrentFrame();
  const { fps } = useVideoConfig();
  const llegada = spring({ frame, fps, config: { damping: 16, stiffness: 90 } });
  const flota = Math.sin(frame / 22) * 10;
  const giro = Math.sin(frame / 40) * 3;
  const brilloFondo = interpolate(frame, [0, 615], [0, 360]);

  return (
    <AbsoluteFill style={{ background: `linear-gradient(${160 + Math.sin(frame / 60) * 10}deg, #0f3a73 0%, ${AZUL} 45%, ${AZUL_CLARO} 100%)` }}>
      {/* Halo verde agua que gira lentamente detrás del teléfono */}
      <AbsoluteFill style={{ background: "radial-gradient(circle at 50% 62%, rgba(27,175,122,0.45), transparent 45%)", transform: `rotate(${brilloFondo}deg)` }} />

      {/* Textos de cada tramo */}
      {TRAMOS.map((t) =>
        frame >= t.desde && frame < t.hasta ? (
          <div key={t.texto} style={{ position: "absolute", top: 120, left: 70, right: 70 }}>
            <Titular texto={t.texto} desde={t.desde + 4} cada={4} tamano={86} hasta={t.hasta} />
          </div>
        ) : null
      )}

      {/* Teléfono con las pantallas reales */}
      <div
        style={{
          position: "absolute", left: "50%", top: 440,
          transform: `translateX(-50%) translateY(${(1 - llegada) * 900 + flota}px) perspective(2000px) rotateY(${giro}deg) rotateX(4deg)`,
        }}
      >
        <Telefono ancho={ANCHO_PANTALLA}>
          {/* 4a: llega el aviso del banco y Lukas lo registra */}
          <Diapositiva desde={0} hasta={120}>
            <CapturaApp archivo="inicio.png" ancho={ANCHO_PANTALLA} opacidad={0.5} />
            <Aviso
              aparece={24}
              icono={<div style={{ width: 54, height: 54, background: "#007A33", color: "#fff", fontSize: 30, fontWeight: 800, display: "flex", alignItems: "center", justifyContent: "center" }}>B</div>}
              app="Banco Falabella"
              titulo="Compraste $4.350 en STARBUCKS COSTANERA"
              texto="Con tu Débito Banco Falabella."
            />
            <Aviso
              aparece={54}
              desplazarY={190}
              icono={<IconoLukas tamano={54} />}
              app="Lukas"
              titulo="✅ Compra registrada"
              texto="STARBUCKS COSTANERA · Comida y delivery"
            />
          </Diapositiva>

          {/* 4b: Inicio: gasto del mes y saldo disponible → en qué gastas, con presupuestos */}
          <Diapositiva desde={120} hasta={240}>
            <Desliza arriba="inicio.png" abajo="inicio_2.png" en={178} salto={1018} />
          </Diapositiva>

          {/* 4c: el botón del ojo cambia los montos por puntos */}
          <Diapositiva desde={240} hasta={360}>
            <CapturaApp archivo="inicio.png" ancho={ANCHO_PANTALLA} />
            <CapturaApp archivo="oculto.png" ancho={ANCHO_PANTALLA} opacidad={interpolate(frame, [300, 308], [0, 1], limitar)} />
            <Toque en={300} x={937} y={373 - 63} />
          </Diapositiva>

          {/* 4d: Gráficos: dona por categoría → ritmo del mes */}
          <Diapositiva desde={360} hasta={480}>
            <Desliza arriba="graficos.png" abajo="graficos_2.png" en={418} salto={1004} />
          </Diapositiva>

          {/* 4e: Asistente IA: escribiendo… → respuesta */}
          <Diapositiva desde={480} hasta={600}>
            <CapturaApp archivo="asistente_pensando.png" ancho={ANCHO_PANTALLA} />
            <CapturaApp archivo="asistente_respuesta.png" ancho={ANCHO_PANTALLA}
              opacidad={interpolate(frame, [536, 546], [0, 1], limitar)} />
          </Diapositiva>
        </Telefono>
      </div>
    </AbsoluteFill>
  );
};

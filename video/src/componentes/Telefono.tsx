import React from "react";
import { Img, staticFile } from "remotion";

// Capturas reales de la app en su versión DEMO (datos inventados, build "demo" de mobile/), tomadas en el emulador
// (1080×2400) y recortadas sin la barra de estado ni la barra de gestos: 1080×2282.
// La barra de estado se dibuja aparte (limpia, con la hora 9:41) para no mostrar los íconos del teléfono de nadie.
const CAP_ANCHO = 1080;
const CAP_ALTO = 2282;
const BARRA_ESTADO = 96;
export const PANTALLA_ALTO = CAP_ALTO + BARRA_ESTADO; // 2378
const FONDO_APP = "#F4F4F1"; // fondo del tema claro de la app
const TINTA = "#121211";

/** Captura de la app. `desplazar` mueve el contenido hacia arriba (px de captura); `y` lo mueve en % del alto. */
export const CapturaApp: React.FC<{ archivo: string; ancho: number; desplazar?: number; opacidad?: number; y?: number }> = ({
  archivo,
  ancho,
  desplazar = 0,
  opacidad = 1,
  y = 0,
}) => {
  const s = ancho / CAP_ANCHO;
  return (
    <div style={{ position: "absolute", left: 0, right: 0, top: BARRA_ESTADO * s, bottom: 0, overflow: "hidden", opacity: opacidad }}>
      <Img
        src={staticFile(`pantallas/${archivo}`)}
        style={{ position: "absolute", left: 0, top: -desplazar * s, width: ancho, height: CAP_ALTO * s, transform: `translateY(${y}%)` }}
      />
    </div>
  );
};

/** Barra de estado limpia (hora, señal, batería) del mismo color que la app. */
const BarraEstado: React.FC<{ ancho: number }> = ({ ancho }) => {
  const s = ancho / CAP_ANCHO;
  return (
    <div
      style={{
        position: "absolute", top: 0, left: 0, right: 0, height: BARRA_ESTADO * s, background: FONDO_APP,
        display: "flex", alignItems: "center", justifyContent: "space-between", padding: `0 ${70 * s}px`,
        color: TINTA, fontFamily: "Inter, sans-serif", fontWeight: 600, fontSize: 40 * s,
      }}
    >
      <span>9:41</span>
      <span style={{ display: "flex", alignItems: "center", gap: 14 * s }}>
        <svg width={44 * s} height={34 * s} viewBox="0 0 22 17">
          {[0, 1, 2, 3].map((i) => (
            <rect key={i} x={i * 6} y={13 - i * 4} width={4} height={4 + i * 4} rx={1} fill={TINTA} />
          ))}
        </svg>
        <svg width={64 * s} height={32 * s} viewBox="0 0 32 16">
          <rect x={0.75} y={0.75} width={27} height={14.5} rx={4} fill="none" stroke={TINTA} strokeOpacity={0.6} strokeWidth={1.5} />
          <rect x={3} y={3} width={19} height={10} rx={2} fill={TINTA} />
          <rect x={29.5} y={5} width={2.5} height={6} rx={1} fill={TINTA} fillOpacity={0.6} />
        </svg>
      </span>
    </div>
  );
};

/** Marco de teléfono moderno (bordes finos, isla de cámara, sombra suave). */
export const Telefono: React.FC<{ ancho: number; children: React.ReactNode; style?: React.CSSProperties }> = ({
  ancho,
  children,
  style,
}) => {
  const alto = (ancho / CAP_ANCHO) * PANTALLA_ALTO;
  const borde = ancho * 0.035;
  return (
    <div
      style={{
        width: ancho + borde * 2,
        height: alto + borde * 2,
        borderRadius: ancho * 0.13,
        background: "linear-gradient(145deg, #2b2f38, #0d0f14)",
        padding: borde,
        boxShadow: "0 60px 120px rgba(0,0,0,0.45), 0 0 0 2px rgba(255,255,255,0.08) inset",
        ...style,
      }}
    >
      <div style={{ position: "relative", width: ancho, height: alto, borderRadius: ancho * 0.1, overflow: "hidden", background: FONDO_APP }}>
        {children}
        <BarraEstado ancho={ancho} />
        {/* Isla de cámara */}
        <div
          style={{
            position: "absolute", top: ancho * 0.022, left: "50%", transform: "translateX(-50%)",
            width: ancho * 0.24, height: ancho * 0.062, borderRadius: 999, background: "#05060a",
          }}
        />
      </div>
    </div>
  );
};

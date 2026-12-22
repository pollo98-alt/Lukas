import React from "react";
import { AbsoluteFill, interpolate, spring, useCurrentFrame, useVideoConfig } from "remotion";
import { Titular } from "../componentes/Titular";
import { INTER, ROJO_TENSION, SUAVE } from "../marca";

// Compras pequeñas de ejemplo (ilustrativas: muestran el problema, no la app)
const COMPRAS = [
  { e: "☕", n: "Café", m: "$2.500" },
  { e: "🍔", n: "Delivery", m: "$8.990" },
  { e: "🚗", n: "Uber", m: "$4.200" },
  { e: "📺", n: "Streaming", m: "$5.096" },
  { e: "🛒", n: "Minimarket", m: "$3.480" },
  { e: "☕", n: "Café", m: "$2.500" },
  { e: "🎮", n: "Juego", m: "$1.990" },
  { e: "🍕", n: "Delivery", m: "$9.990" },
];
const CADA = 15; // una compra por golpe de música
const TOTAL = 187430;

const fmt = (n: number) => "$" + Math.round(n).toLocaleString("es-CL");

/** Escena 2 (0:04–0:10): los gastos pequeños se acumulan. */
export const Escena2Acumulacion: React.FC = () => {
  const frame = useCurrentFrame();
  const { fps } = useVideoConfig();
  const tension = interpolate(frame, [0, 150], [0, 1], { extrapolateRight: "clamp" });
  const absorber = interpolate(frame, [154, 180], [0, 1], { extrapolateLeft: "clamp", extrapolateRight: "clamp", easing: SUAVE });
  const temblor = Math.sin(frame * 1.7) * 3 * tension * (1 - absorber);
  const contador = interpolate(frame, [15, 150], [0, TOTAL], { extrapolateLeft: "clamp", extrapolateRight: "clamp", easing: SUAVE });

  return (
    <AbsoluteFill style={{ background: "radial-gradient(circle at 50% 55%, #141b2b 0%, #070a12 70%)" }}>
      {/* Viñeta roja que crece con la presión */}
      <AbsoluteFill style={{ boxShadow: `inset 0 0 ${200 + 160 * tension}px ${40 * tension}px rgba(227,73,72,${0.45 * tension})` }} />

      <div style={{ position: "absolute", top: 170, left: 0, right: 0, opacity: 1 - absorber }}>
        <Titular texto="Lo pequeño se acumula." desde={4} cada={4} tamano={88} />
      </div>

      {/* Contador del mes */}
      <div style={{ position: "absolute", top: 400, left: 0, right: 0, textAlign: "center", fontFamily: INTER, opacity: interpolate(frame, [8, 22], [0, 1], { extrapolateLeft: "clamp", extrapolateRight: "clamp" }) * (1 - absorber) }}>
        <div style={{ fontSize: 40, color: "#9aa6bd", fontWeight: 600 }}>Este mes</div>
        <div style={{ fontSize: 150, fontWeight: 800, color: tension > 0.6 ? ROJO_TENSION : "#ffffff", letterSpacing: -5, transform: `translateX(${temblor}px)` }}>
          {fmt(contador)}
        </div>
      </div>

      {/* Tarjetas que caen y se apilan; al final son absorbidas hacia el centro */}
      <div style={{ position: "absolute", left: 0, right: 0, top: 760, height: 980 }}>
        {COMPRAS.map((c, i) => {
          const v = spring({ frame: frame - 9 - i * CADA, fps, config: { damping: 12, stiffness: 140, mass: 0.7 } });
          const fila = i % 4;
          const col = Math.floor(i / 4);
          const x = (col === 0 ? -212 : 212) + ((i * 37) % 16) - 8;
          const y = fila * 225;
          const giro = ((i * 53) % 14) - 7;
          // absorción hacia el punto central de la escena 3
          const ax = x * (1 - absorber);
          const ay = (y + 40) * (1 - absorber) + (-260) * absorber;
          return (
            <div
              key={i}
              style={{
                position: "absolute", left: "50%", top: 0,
                transform: `translate(calc(-50% + ${ax}px), ${ay - (1 - v) * 700}px) rotate(${giro * (1 - absorber)}deg) scale(${(0.6 + 0.4 * v) * (1 - absorber * 0.95)})`,
                opacity: Math.min(1, v * 1.5) * (1 - absorber * 0.6),
                width: 410, padding: "24px 20px", borderRadius: 26,
                background: "rgba(255,255,255,0.08)", border: "1px solid rgba(255,255,255,0.14)",
                backdropFilter: "blur(10px)", display: "flex", alignItems: "center", gap: 14,
                fontFamily: INTER, color: "#fff", boxShadow: "0 20px 50px rgba(0,0,0,0.4)",
              }}
            >
              <span style={{ fontSize: 46 }}>{c.e}</span>
              <span style={{ flex: 1, fontSize: 29, fontWeight: 600, whiteSpace: "nowrap" }}>{c.n}</span>
              <span style={{ fontSize: 31, fontWeight: 800, whiteSpace: "nowrap" }}>{c.m}</span>
            </div>
          );
        })}
      </div>

      {/* Punto de luz donde todo se concentra (anticipa la transición) */}
      <div
        style={{
          position: "absolute", left: "50%", top: 760 - 260 + 60, width: 40, height: 40, borderRadius: 999,
          transform: `translate(-50%, -50%) scale(${absorber * 3})`, background: "#86B6EF",
          boxShadow: "0 0 80px 40px rgba(42,120,214,0.8)", opacity: absorber,
        }}
      />
    </AbsoluteFill>
  );
};

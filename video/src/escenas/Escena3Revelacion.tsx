import React from "react";
import { AbsoluteFill, interpolate, spring, useCurrentFrame, useVideoConfig } from "remotion";
import { IconoLukas } from "../componentes/Icono";
import { Titular } from "../componentes/Titular";
import { AZUL, AZUL_CLARO, SUAVE } from "../marca";

/** Escena 3 (0:10–0:14): el punto de luz estalla y aparece la app. Aquí cambia la música a optimista. */
export const Escena3Revelacion: React.FC = () => {
  const frame = useCurrentFrame();
  const { fps } = useVideoConfig();
  const circulo = interpolate(frame, [0, 30], [0, 1500], { extrapolateRight: "clamp", easing: SUAVE });
  const destello = interpolate(frame, [0, 6, 26], [0, 1, 0], { extrapolateRight: "clamp" });
  const icono = spring({ frame, fps, config: { damping: 9, stiffness: 120, mass: 0.8 } });
  const barras = interpolate(frame, [15, 45], [0, 1], { extrapolateLeft: "clamp", extrapolateRight: "clamp", easing: SUAVE });
  // Al final el ícono se achica y sube, dejando lugar al teléfono
  const salida = interpolate(frame, [106, 128], [0, 1], { extrapolateLeft: "clamp", extrapolateRight: "clamp", easing: SUAVE });

  return (
    <AbsoluteFill style={{ backgroundColor: "#070a12" }}>
      {/* Barrido circular: de la oscuridad al azul de la marca */}
      <AbsoluteFill
        style={{
          background: `radial-gradient(circle at 50% 45%, ${AZUL_CLARO} 0%, ${AZUL} 55%, #123f78 100%)`,
          clipPath: `circle(${circulo}px at 50% 32%)`,
        }}
      />
      {/* Rayos de luz suaves */}
      <AbsoluteFill
        style={{
          background: "repeating-conic-gradient(from 0deg at 50% 32%, rgba(255,255,255,0.07) 0deg 6deg, transparent 6deg 18deg)",
          opacity: interpolate(frame, [10, 40, 90], [0, 0.9, 0.4], { extrapolateRight: "clamp" }),
          transform: `rotate(${frame * 0.25}deg) scale(1.6)`,
        }}
      />
      <AbsoluteFill style={{ background: "radial-gradient(circle at 50% 32%, rgba(255,255,255,0.95), transparent 40%)", opacity: destello }} />

      <div
        style={{
          position: "absolute", left: "50%", top: "32%",
          transform: `translate(-50%, -50%) translateY(${-salida * 420}px) scale(${(0.2 + 0.8 * icono) * (1 - salida * 0.55)})`,
          filter: "drop-shadow(0 30px 60px rgba(0,0,0,0.35))",
        }}
      >
        <IconoLukas tamano={420} barras={barras} />
      </div>

      <div style={{ position: "absolute", top: 1180, left: 0, right: 0, opacity: 1 - salida }}>
        <Titular texto="Hasta ahora." desde={39} cada={15} tamano={120} />
      </div>
    </AbsoluteFill>
  );
};

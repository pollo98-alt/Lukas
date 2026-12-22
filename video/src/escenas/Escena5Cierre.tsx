import React from "react";
import { AbsoluteFill, interpolate, spring, useCurrentFrame, useVideoConfig } from "remotion";
import { IconoLukas } from "../componentes/Icono";
import { Titular } from "../componentes/Titular";
import { INTER } from "../marca";

/** Escena 5 (0:34–0:40): mensaje final y nombre de la app. */
export const Escena5Cierre: React.FC = () => {
  const frame = useCurrentFrame();
  const { fps } = useVideoConfig();
  const icono = spring({ frame, fps, config: { damping: 12, stiffness: 110 } });
  const respira = 1 + Math.sin(frame / 14) * 0.02;
  const nombre = spring({ frame: frame - 84, fps, config: { damping: 200 } });
  const onda = interpolate(frame, [0, 180], [-300, 500]);

  return (
    <AbsoluteFill style={{ background: `linear-gradient(135deg, #1C5CAB ${onda * 0.02}%, #2A78D6 50%, #1BAF7A 140%)` }}>
      <AbsoluteFill style={{ background: "radial-gradient(circle at 50% 36%, rgba(255,255,255,0.25), transparent 45%)" }} />

      <div style={{ position: "absolute", left: "50%", top: 520, transform: `translate(-50%, -50%) scale(${icono * respira})`, filter: "drop-shadow(0 30px 60px rgba(0,0,0,0.3))" }}>
        <IconoLukas tamano={340} />
      </div>

      <div style={{ position: "absolute", top: 820, left: 80, right: 80 }}>
        <Titular texto="Toma el control|de tu dinero." desde={24} cada={7} tamano={96} />
      </div>

      <div
        style={{
          position: "absolute", top: 1180, left: 0, right: 0, textAlign: "center", fontFamily: INTER,
          color: "#fff", fontSize: 140, fontWeight: 800, letterSpacing: -5,
          opacity: nombre, transform: `translateY(${(1 - nombre) * 40}px)`, filter: `blur(${(1 - nombre) * 12}px)`,
        }}
      >
        Lukas
      </div>
    </AbsoluteFill>
  );
};

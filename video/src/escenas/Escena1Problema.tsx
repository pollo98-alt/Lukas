import React from "react";
import { AbsoluteFill, Img, interpolate, staticFile, useCurrentFrame } from "remotion";
import { Titular } from "../componentes/Titular";
import { INTER, existe } from "../marca";

// Filas de una cartola bancaria que pasan borrosas (no se alcanzan a leer: esa es la sensación)
const MOVIMIENTOS = [
  "COMPRA NAC  -$2.500", "TRASPASO  -$15.000", "COMPRA INT  -$5.096", "PAGO AUTOM  -$12.990",
  "COMPRA NAC  -$8.990", "COMPRA NAC  -$3.480", "CARGO  -$1.290", "COMPRA NAC  -$4.200",
  "COMPRA NAC  -$6.750", "PAGO  -$29.990", "COMPRA NAC  -$2.500", "COMPRA NAC  -$9.990",
];

/** Escena 1 (0:00–0:04): persona confundida revisando sus gastos. */
export const Escena1Problema: React.FC = () => {
  const frame = useCurrentFrame();
  const zoom = interpolate(frame, [0, 120], [1, 1.09]);
  const scroll = interpolate(frame, [0, 120], [0, -900]);
  const conFoto = existe("escena1.jpg");

  return (
    <AbsoluteFill style={{ backgroundColor: "#05070d" }}>
      {conFoto ? (
        <Img
          src={staticFile("escena1.jpg")}
          style={{
            width: "100%", height: "100%", objectFit: "cover", transform: `scale(${zoom})`,
            // Gradación fría y apagada: el "antes"
            filter: "saturate(0.65) brightness(0.72) contrast(1.08) hue-rotate(-8deg)",
          }}
        />
      ) : (
        // Respaldo si aún no está la foto: brillo de pantalla en la oscuridad
        <AbsoluteFill style={{ background: "radial-gradient(circle at 50% 42%, #2a3a5c 0%, #0b1220 45%, #05070d 75%)", transform: `scale(${zoom})` }} />
      )}

      {/* Cartola bancaria pasando rápido y borrosa */}
      <div style={{ position: "absolute", right: -40, top: 260, width: 520, height: 900, overflow: "hidden", opacity: 0.55, transform: "rotate(-6deg)" }}>
        <div style={{ transform: `translateY(${scroll}px)`, filter: "blur(2.5px)" }}>
          {[...MOVIMIENTOS, ...MOVIMIENTOS, ...MOVIMIENTOS].map((m, i) => (
            <div key={i} style={{ fontFamily: INTER, fontSize: 34, color: "#cfd8ea", padding: "18px 26px", borderBottom: "1px solid rgba(255,255,255,0.12)" }}>
              {m}
            </div>
          ))}
        </div>
      </div>

      {/* Viñeta y degradado para que el texto se lea */}
      <AbsoluteFill style={{ background: "linear-gradient(180deg, rgba(5,7,13,0.15) 0%, rgba(5,7,13,0.1) 45%, rgba(5,7,13,0.92) 82%)" }} />
      <AbsoluteFill style={{ boxShadow: "inset 0 0 260px 80px rgba(0,0,0,0.75)" }} />

      <AbsoluteFill style={{ justifyContent: "flex-end", padding: "0 90px 300px" }}>
        <Titular texto="¿En qué se fue|mi plata?" desde={9} cada={15} tamano={104} />
      </AbsoluteFill>
    </AbsoluteFill>
  );
};

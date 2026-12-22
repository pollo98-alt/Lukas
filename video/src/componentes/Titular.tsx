import React from "react";
import { interpolate, spring, useCurrentFrame, useVideoConfig } from "remotion";
import { INTER } from "../marca";

/**
 * Titular que aparece palabra por palabra (sube y se enfoca desde un leve desenfoque).
 * `desde`: frame (relativo a la escena) en que empieza. `cada`: frames entre palabras.
 * Una "|" en el texto marca dónde cortar la línea (así no queda una palabra sola abajo).
 */
export const Titular: React.FC<{
  texto: string;
  desde?: number;
  cada?: number;
  tamano?: number;
  color?: string;
  peso?: number;
  hasta?: number; // frame en que se desvanece (opcional)
  style?: React.CSSProperties;
}> = ({ texto, desde = 0, cada = 4, tamano = 92, color = "#fff", peso = 800, hasta, style }) => {
  const frame = useCurrentFrame();
  const { fps } = useVideoConfig();
  const salida = hasta === undefined ? 1 : interpolate(frame, [hasta - 10, hasta], [1, 0], { extrapolateLeft: "clamp", extrapolateRight: "clamp" });
  let indice = 0; // las palabras siguen apareciendo en orden aunque cambien de línea
  return (
    <div
      style={{
        fontFamily: INTER, fontWeight: peso, fontSize: tamano, lineHeight: 1.08, letterSpacing: -tamano * 0.03,
        color, textAlign: "center", opacity: salida, ...style,
      }}
    >
      {texto.split("|").map((linea, l) => (
        <div key={l} style={{ display: "flex", flexWrap: "wrap", justifyContent: "center", gap: `0 ${tamano * 0.28}px` }}>
          {linea.trim().split(" ").map((p) => {
            const i = indice++;
            const v = spring({ frame: frame - desde - i * cada, fps, config: { damping: 200, mass: 0.6 } });
            return (
              <span
                key={i}
                style={{
                  display: "inline-block", opacity: v,
                  transform: `translateY(${(1 - v) * tamano * 0.5}px)`,
                  filter: `blur(${(1 - v) * 10}px)`,
                }}
              >
                {p}
              </span>
            );
          })}
        </div>
      ))}
    </div>
  );
};

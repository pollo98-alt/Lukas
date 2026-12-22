import React from "react";

/**
 * Ícono real de Lukas (mismos trazados que mobile/app/src/main/res/drawable/ic_launcher_*.xml).
 * `barras` (0→1) permite animar las barras verdes subiendo.
 */
export const IconoLukas: React.FC<{ tamano: number; barras?: number; conFondo?: boolean }> = ({
  tamano,
  barras = 1,
  conFondo = true,
}) => {
  const b = Math.max(0, Math.min(1, barras));
  const barra = (x: number, alto: number) => {
    const h = alto * b;
    return <rect x={x} y={71 - h} width={6} height={h} rx={1.5} fill="#1BAF7A" />;
  };
  return (
    <svg width={tamano} height={tamano} viewBox="0 0 108 108">
      {conFondo && (
        <>
          <defs>
            <clipPath id="redondo">
              <rect width="108" height="108" rx="26" />
            </clipPath>
          </defs>
          <g clipPath="url(#redondo)">
            <rect width="108" height="108" fill="#1C5CAB" />
            <path d="M0,0h108v40l-108,40z" fill="#2A78D6" />
          </g>
        </>
      )}
      <path d="M34,33 h34 a4,4 0 0 1 4,4 v5 h-42 v-5 a4,4 0 0 1 4,-4z" fill="#CDE2FB" />
      <path d="M30,41 h44 a6,6 0 0 1 6,6 v24 a6,6 0 0 1 -6,6 h-44 a6,6 0 0 1 -6,-6 v-24 a6,6 0 0 1 6,-6z" fill="#FFFFFF" />
      <path d="M64,53 h16 v12 h-16 a6,6 0 0 1 0,-12z" fill="#86B6EF" />
      <circle cx="69" cy="59" r="2.5" fill="#1C5CAB" />
      {barra(33, 7.5)}
      {barra(42, 12.5)}
      {barra(51, 18.5)}
    </svg>
  );
};

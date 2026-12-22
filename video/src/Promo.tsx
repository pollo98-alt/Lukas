import React from "react";
import { Audio } from "@remotion/media";
import { TransitionSeries, linearTiming } from "@remotion/transitions";
import { fade } from "@remotion/transitions/fade";
import { AbsoluteFill, staticFile } from "remotion";
import { Escena1Problema } from "./escenas/Escena1Problema";
import { Escena2Acumulacion } from "./escenas/Escena2Acumulacion";
import { Escena3Revelacion } from "./escenas/Escena3Revelacion";
import { Escena4Demo } from "./escenas/Escena4Demo";
import { Escena5Cierre } from "./escenas/Escena5Cierre";
import { existe } from "./marca";

// Duraciones según STORYBOARD.md. Total = suma de escenas − transiciones = 1235 − 35 = 1200 frames (40 s a 30 fps).
// Ritmo: 120 pulsos por minuto = un golpe cada 15 frames. Las escenas empiezan en 0, 120, 300, 420 y 1020 (inicio de compás)
// y musica/generar.py usa los mismos golpes: si mueves algo aquí, muévelo también allá.
export const DURACION_TOTAL = 1200;

export const Promo: React.FC = () => {
  const conMusica = existe("musica.mp3");
  return (
    <AbsoluteFill style={{ backgroundColor: "#000" }}>
      <TransitionSeries>
        {/* Corte seco 1→2 en el primer golpe de la música */}
        <TransitionSeries.Sequence name="1 · El problema" durationInFrames={120}>
          <Escena1Problema />
        </TransitionSeries.Sequence>
        <TransitionSeries.Sequence name="2 · Lo pequeño se acumula" durationInFrames={188}>
          <Escena2Acumulacion />
        </TransitionSeries.Sequence>
        <TransitionSeries.Transition presentation={fade()} timing={linearTiming({ durationInFrames: 8 })} />
        <TransitionSeries.Sequence name="3 · Hasta ahora" durationInFrames={132}>
          <Escena3Revelacion />
        </TransitionSeries.Sequence>
        <TransitionSeries.Transition presentation={fade()} timing={linearTiming({ durationInFrames: 12 })} />
        <TransitionSeries.Sequence name="4 · La app en acción" durationInFrames={615}>
          <Escena4Demo />
        </TransitionSeries.Sequence>
        <TransitionSeries.Transition presentation={fade()} timing={linearTiming({ durationInFrames: 15 })} />
        <TransitionSeries.Sequence name="5 · Cierre" durationInFrames={180}>
          <Escena5Cierre />
        </TransitionSeries.Sequence>
      </TransitionSeries>

      {/*
        Música propia, generada con musica/generar.py (sin problemas de derechos). Dura lo mismo que el video y ya trae
        su propio volumen: tensa al principio y alegre desde el segundo 10, cuando aparece Lukas.
      */}
      {conMusica && <Audio src={staticFile("musica.mp3")} volume={0.9} />}
    </AbsoluteFill>
  );
};

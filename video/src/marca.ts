import { loadFont } from "@remotion/google-fonts/Inter";
import { Easing, getStaticFiles } from "remotion";

// Tipografía moderna del video
export const { fontFamily: INTER } = loadFont("normal", {
  weights: ["400", "600", "800"],
  subsets: ["latin"],
});

// Colores de la app Lukas (mismos que la app Android)
export const AZUL = "#1C5CAB";
export const AZUL_CLARO = "#2A78D6";
export const VERDE_AGUA = "#1BAF7A";
export const NOCHE = "#0B1220";
export const ROJO_TENSION = "#E34948";

export const FPS = 30;
export const ANCHO = 1080;
export const ALTO = 1920;

/** Curva suave (desacelera al final), igual que en la app. */
export const SUAVE = Easing.bezier(0.2, 0, 0, 1);

/** ¿Existe un archivo en public/? (para la música y la foto de la escena 1; son opcionales). */
export const existe = (nombre: string) => getStaticFiles().some((f) => f.name === nombre);

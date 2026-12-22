# Video de presentación

Video vertical de 40 segundos hecho con [Remotion](https://www.remotion.dev): cada escena es un componente de React en `src/escenas/`.
Las pantallas son capturas de la versión demo de la app, con datos inventados.

```bash
npm ci
npm run dev                                          # vista previa
npx remotion render LukasPromo Lukas-promo.mp4 --crf=26       # generar el video
```

La música es original: la compone el programa `musica/generar.py`, con un sonido para cada acción de la pantalla. Video y música comparten el mismo pulso (120 por minuto, un golpe cada 15 cuadros).

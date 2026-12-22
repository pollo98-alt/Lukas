"""Música original del video de Lukas, compuesta sobre los cortes del video.

Uso: python musica/generar.py salida.wav   (solo necesita numpy)
120 pulsos por minuto: un golpe cada 0,5 s = 15 cuadros. Las escenas empiezan en los golpes 0, 8, 20, 28 y 68, y cada
acción de la pantalla (palabra, tarjeta, aviso, toque, cambio de pantalla) tiene su sonido en el mismo golpe.
"""
import sys
import wave

import numpy as np

SR = 44100
G = 0.5                      # segundos por golpe
DUR = 40.0
N = int(SR * DUR)
azar = np.random.default_rng(5)
seco, sala, fondo = np.zeros((N, 2)), np.zeros((N, 2)), np.zeros((N, 2))


def hz(n):
    return 440 * 2 ** ((n - 69) / 12)


def tiempo(dur):
    return np.arange(int(SR * dur)) / SR


def poner(onda, golpe, vol, pan=0.0, eco=0.25, capa=None):
    i = int(golpe * G * SR)
    onda = onda[: max(0, N - i)]
    c = np.stack([onda * np.sqrt((1 - pan) / 2), onda * np.sqrt((1 + pan) / 2)], axis=1) * vol
    (seco if capa is None else capa)[i : i + len(onda)] += c
    sala[i : i + len(onda)] += c * eco


def filtrar(x, desde, hasta):
    fr = np.fft.rfftfreq(len(x), 1 / SR)
    banda = 1 / (1 + (desde / np.maximum(fr, 1)) ** 4) / (1 + (fr / hasta) ** 4)
    return np.fft.irfft(np.fft.rfft(x) * banda, len(x))


# ---------------------------------------------------------------- instrumentos
def marimba(n, dur=0.7):
    t, f = tiempo(dur), hz(n)
    return (np.sin(2 * np.pi * f * t) * np.exp(-t * 6) + 0.30 * np.sin(2 * np.pi * f * 4 * t) * np.exp(-t * 22)
            + 0.10 * np.sin(2 * np.pi * f * 2 * t) * np.exp(-t * 9)) * (1 - np.exp(-t * 900)) * np.minimum(1, (dur - t) / 0.05)


def tecla(n, dur=1.0):
    """Piano eléctrico suave."""
    t, f = tiempo(dur), hz(n)
    return np.sin(2 * np.pi * f * t + 0.9 * np.exp(-t * 5) * np.sin(2 * np.pi * f * 2 * t)) * np.exp(-t * 2.2) \
        * (1 - np.exp(-t * 400)) * np.minimum(1, (dur - t) / 0.08)


def bajo(n, dur):
    t, f = tiempo(dur), hz(n)
    return (np.sin(2 * np.pi * f * t) + 0.25 * np.sin(4 * np.pi * f * t) * np.exp(-t * 6)) \
        * (1 - np.exp(-t * 200)) * np.exp(-t * 1.5) * np.minimum(1, (dur - t) / 0.05) * 0.55


def colchon(n, dur, sube=0.25):
    t, f = tiempo(dur), hz(n)
    s = sum(np.sin(2 * np.pi * f * k * d * t + k) / k**1.7 for k in (1, 2, 3, 4) for d in (0.997, 1.003))
    return s * np.minimum(1, t / sube) * np.minimum(1, (dur - t) / 0.3)


def bombo():
    t = tiempo(0.28)
    return np.sin(2 * np.pi * (48 * t + 70 / 30 * (1 - np.exp(-t * 30)))) * np.exp(-t * 13) * np.minimum(1, (0.28 - t) / 0.03) * 0.5


def chasquido():
    t = tiempo(0.16)
    return filtrar(azar.normal(size=len(t)), 1200, 4500) * (np.exp(-t * 38) + 0.5 * np.exp(-np.abs(t - 0.012) * 400))


def platillo():
    t = tiempo(0.06)
    return filtrar(azar.normal(size=len(t)), 6000, 13000) * np.exp(-t * 70) * 1.8


def soplo(dur, sube=True):
    """Viento que acompaña un cambio de pantalla (o crece hacia la revelación)."""
    t = tiempo(dur) / dur
    r = azar.normal(size=len(t))
    grave, agudo = filtrar(r, 300, 1200), filtrar(r, 1500, 6000)
    m = t if sube else 1 - t
    forma = t**2.2 * np.minimum(1, (1 - t) / 0.03) if sube else np.sin(np.pi * t) ** 2
    return (grave * (1 - m) + agudo * m) * forma


def burbuja(n):
    """Pop corto que sube de tono."""
    t = tiempo(0.12)
    f = hz(n)
    return np.sin(2 * np.pi * f * (t + 1.8 * t**2)) * np.exp(-t * 32) * (1 - np.exp(-t * 900))


# ---------------------------------------------------------------- 1 · El problema (golpes 0–8): una nota por palabra
for d in (0, 4):
    for j, n in enumerate((45, 52, 57)):
        poner(colchon(n, 2.3, 0.8), d, 0.018, (j - 1) * 0.4, 0.4, fondo)
for g, n in zip(range(1, 7), (69, 72, 71, 67, 69, 64)):
    poner(marimba(n), g, 0.20, 0.1, 0.6)
for k in range(16):
    poner(platillo(), k / 2, 0.018 if k % 2 == 0 else 0.010, 0.3 * (-1) ** k, 0.1)

# ---------------------------------------------------------------- 2 · Se acumula (8–20): cada tarjeta suma una nota más alta
for d, acorde in ((8, (45, 57, 60)), (12, (41, 57, 60)), (16, (43, 59, 62))):
    for j, n in enumerate(acorde):
        poner(colchon(n, 2.2), d, 0.020 + 0.003 * (d - 8) / 4, (j - 1) * 0.4, 0.3, fondo)
    for k in range(8):
        crece = (d - 8 + k / 2) / 12
        if d + k / 2 < 19:
            poner(bajo(acorde[0], 0.24), d + k / 2, 0.10 + 0.08 * crece, 0, 0.05)
for i, n in enumerate((64, 67, 69, 72, 74, 76, 79, 81)):
    g = 9 + i
    poner(marimba(n), g, 0.17 + 0.008 * i, -0.35 if i < 4 else 0.35, 0.4)
    poner(burbuja(n - 5), g, 0.12, -0.35 if i < 4 else 0.35, 0.2)
    poner(bombo(), g, 0.14 + 0.015 * i, 0, 0.05)
for k in range(4):
    poner(marimba(83), 17 + k / 2, 0.07 + 0.02 * k, 0.2 * (-1) ** k, 0.5)
poner(soplo(1.5), 17, 0.16, 0, 0.3)

# ---------------------------------------------------------------- 3 · Hasta ahora (20–28): se abre el acorde
C, SOL, LAM, FA = (48, (60, 64, 67, 74)), (43, (59, 62, 67, 74)), (45, (60, 64, 69, 72)), (41, (60, 65, 69, 72))
poner(bombo(), 20, 0.42, 0, 0.2)
poner(bajo(36, 1.8), 20, 0.22, 0, 0.1)
for j, n in enumerate((60, 64, 67, 72, 76, 79, 84)):
    poner(tecla(n, 2.2), 20 + j * 0.03, 0.085, (j - 3) * 0.2, 0.6)
for j, n in enumerate((72, 76, 79)):          # las tres barras del ícono suben
    poner(marimba(n + 12), 21 + j / 2, 0.10, 0.3, 0.6)
for g, notas in ((23, (71, 74, 79)), (24, (72, 76, 84))):   # "Hasta" · "ahora."
    for n in notas:
        poner(tecla(n, 1.4), g, 0.085, 0, 0.5)
poner(bajo(43, 0.45), 23, 0.16)
poner(bajo(48, 1.4), 24, 0.18)
poner(bombo(), 24, 0.30)
for k in range(8):
    poner(platillo(), 24 + k / 2, 0.02 + 0.004 * k, 0.3 * (-1) ** k, 0.1)
for k, n in enumerate((67, 71, 74, 79)):
    poner(marimba(n), 26 + k / 2, 0.12, 0, 0.4)
poner(soplo(0.5), 27, 0.08, 0, 0.3)
for d, a in ((20, C), (24, FA)):
    for j, n in enumerate(a[1][:3]):
        poner(colchon(n, 2.2), d, 0.022, (j - 1) * 0.5, 0.4, fondo)

# ---------------------------------------------------------------- 4 · La app (28–68): cada pantalla dura 2 compases
MOTIVO = {                                    # melodía de cada pantalla: (golpe, nota); deja aire donde suena una acción
    28: ((0, 79), (0.75, 76), (1.5, 72), (5, 74), (5.75, 76), (6.5, 79)),
    36: ((0, 76), (0.75, 72), (1.5, 69), (2, 72), (5, 72), (5.75, 74), (6.5, 77)),
    44: ((0, 79), (0.75, 76), (1.5, 72), (2, 76), (5.5, 74), (6, 71), (7, 74)),
    52: ((0, 76), (0.75, 72), (1.5, 69), (2, 72), (5, 72), (5.75, 74), (6.5, 77)),
    60: ((0, 81), (0.75, 77), (1.5, 72), (5, 74), (6, 79), (7, 83)),
}
for ini, par in ((28, (C, SOL)), (36, (LAM, FA)), (44, (C, SOL)), (52, (LAM, FA)), (60, (FA, SOL))):
    for c, (b, notas) in enumerate(par):
        g0 = ini + 4 * c
        for j, n in enumerate(notas[:3]):
            poner(colchon(n, 2.15), g0, 0.020, (j - 1) * 0.6, 0.3, fondo)
        for d, largo in ((0, 0.7), (1.5, 0.22), (2, 0.45), (3.5, 0.22)):
            poner(bajo(b, largo), g0 + d, 0.19, 0, 0.03)
        for d in (0.5, 1.5, 2.5, 3):                       # acordes a contratiempo: dan el balanceo
            for j, n in enumerate(notas):
                poner(tecla(n, 0.32), g0 + d, 0.030, (j - 1.5) * 0.3, 0.3)
        for d in (0, 2):
            poner(bombo(), g0 + d, 0.34 if d == 0 else 0.27, 0, 0.04)
        for d in (1, 3):
            poner(chasquido(), g0 + d, 0.075, 0.1, 0.35)
        for k in range(8):
            poner(platillo(), g0 + k / 2, 0.022 if k % 2 else 0.012, 0.35, 0.08)
    for d, n in MOTIVO[ini]:
        poner(marimba(n), ini + d, 0.17 if d == 0 else 0.13, -0.15, 0.45)
    if ini > 28:
        poner(soplo(0.45, False), ini - 0.25, 0.07, 0, 0.3)   # cambio de pantalla

for d, n in ((0, 81), (0.16, 88)):                            # llega el aviso del banco
    poner(marimba(n), 30 + d, 0.16, 0.25, 0.6)
for d, n in ((0, 79), (0.2, 84), (0.4, 91)):                  # "Compra registrada"
    poner(marimba(n), 32 + d, 0.16, 0.25, 0.6)
poner(soplo(0.6, False), 40 - 0.1, 0.07, 0, 0.3)              # se desliza Inicio
poner(burbuja(72), 48, 0.30, 0.3, 0.3)                        # toque en el ojo
for j, n in enumerate((88, 84, 79, 76)):                      # los montos se vuelven puntos
    poner(marimba(n, 0.4), 48.25 + j * 0.125, 0.09, 0.3, 0.5)
poner(soplo(0.6, False), 56 - 0.1, 0.07, 0, 0.3)              # se desliza Gráficos
for k in range(4):                                            # la IA está escribiendo
    poner(burbuja(76 + 2 * (k % 2)), 62 + k / 2, 0.09, 0.25, 0.3)
for d, n in ((0, 77), (0.125, 81), (0.25, 84), (0.375, 89)):  # llega la respuesta
    poner(marimba(n), 64 + d, 0.14, 0.2, 0.6)
poner(soplo(1.0), 66, 0.09, 0, 0.3)

# ---------------------------------------------------------------- 5 · Cierre (68–80): acorde abierto y el nombre en el golpe 74
poner(bombo(), 68, 0.40, 0, 0.2)
poner(bajo(41, 1.9), 68, 0.20)
for j, n in enumerate((60, 65, 69, 72, 76, 81)):
    poner(tecla(n, 2.4), 68 + j * 0.03, 0.08, (j - 2.5) * 0.2, 0.6)
for d, n in enumerate((72, 76, 77, 79, 81, 83)):              # una nota por palabra
    poner(marimba(n), 70 + d * 7 / 15, 0.13, 0, 0.5)
poner(bajo(43, 0.9), 72, 0.17)
for n in (59, 62, 67):
    poner(tecla(n, 1.2), 72, 0.06, 0, 0.4)
poner(bombo(), 74, 0.42, 0, 0.25)
poner(bajo(36, 2.6), 74, 0.22)
for j, n in enumerate((60, 64, 67, 72, 76, 79, 84)):
    poner(tecla(n, 2.9), 74 + j * 0.04, 0.095, (j - 3) * 0.2, 0.7)
for d, n in ((0, 84), (1, 79), (1.5, 84), (2, 91)):
    poner(marimba(n, 1.0), 74 + d, 0.13, 0.2, 0.7)
for d, a, largo in ((68, FA, 2.2), (72, SOL, 1.2), (74, C, 2.9)):
    for j, n in enumerate(a[1][:3]):
        poner(colchon(n, largo), d, 0.022, (j - 1) * 0.5, 0.4, fondo)

# ---------------------------------------------------------------- mezcla
t = np.arange(N) / SR
duck = np.ones(N)                                             # el fondo respira con el bombo
for g in range(28, 68, 2):
    dt = t - g * G
    duck -= np.where((dt >= 0) & (dt < 0.6), 0.45 * np.exp(-dt * 9), 0)
m = int(SR * 1.4)
imp = np.stack([filtrar(azar.normal(size=m) * np.exp(-np.arange(m) / SR * 5), 250, 5000) for _ in range(2)], axis=1)
imp /= np.sqrt((imp**2).sum(axis=0))
L = N + m
eco = np.fft.irfft(np.fft.rfft(sala, L, axis=0) * np.fft.rfft(imp, L, axis=0), L, axis=0)[:N]
mezcla = seco + fondo * duck[:, None] + eco * 0.55
mezcla *= (np.minimum(1, t / 0.05) * np.clip((DUR - t) / 1.6, 0, 1) ** 1.3)[:, None]
mezcla = np.tanh(mezcla / np.abs(mezcla).max() * 1.3)         # redondea los picos
mezcla *= 0.6 / np.abs(mezcla).max()
with wave.open(sys.argv[1], "wb") as w:
    w.setnchannels(2)
    w.setsampwidth(2)
    w.setframerate(SR)
    w.writeframes((mezcla * 32767).astype("<i2").tobytes())

"""
Gera o som da abertura (intro_som.ogg), sincronizado com a animação do Intro.kt.
Tudo é sintetizado aqui (nenhum áudio de terceiros): traços de desenho, bipes das etiquetas,
"whoosh" das peças indo para os cantos, partida do motor na pintura e batida grave no "FIESTA".

Uso: python som.py saida.wav   (depois: ffmpeg -i saida.wav -c:a libvorbis -q:a 4 intro_som.ogg)
"""
import sys, wave
import numpy as np

SR = 44100
END = 9.2                      # a animação acaba em 8,55 s e some em 0,6 s
N = int(SR * END)
rng = np.random.default_rng(7)
t = np.arange(N) / SR
L = np.zeros(N); R = np.zeros(N)

# tempos do Intro.kt (segundos)
START, STEP, DRAW, MOVE = .45, .90, .80, .52
MAIN_S, MAIN_D = START + 4 * STEP, 1.10
CAR_IN, PAINT = MAIN_S + MAIN_D + .25, 1.30
WORD_IN = CAR_IN + PAINT + .15


def seg(a, b):
    i0, i1 = int(a * SR), min(N, int(b * SR))
    return i0, i1, t[i0:i1] - a


def lowpass(x, fc):
    # filtro de um polo, aplicado duas vezes (suave)
    a = np.exp(-2 * np.pi * np.asarray(fc) / SR)
    a = np.broadcast_to(a, x.shape)
    y = np.empty_like(x)
    for _ in range(2):
        acc = 0.0
        for i in range(len(x)):
            acc = a[i] * acc + (1 - a[i]) * x[i]
            y[i] = acc
        x = y.copy()
    return y


def bandnoise(n, lo, hi):
    X = np.fft.rfft(rng.standard_normal(n))
    f = np.fft.rfftfreq(n, 1 / SR)
    lo = np.broadcast_to(lo, f.shape); hi = np.broadcast_to(hi, f.shape)
    X[(f < lo) | (f > hi)] = 0
    y = np.fft.irfft(X, n)
    return y / (np.abs(y).max() + 1e-9)


def add(i0, x, pan=0.0, g=1.0):
    i1 = min(N, i0 + len(x)); x = x[: i1 - i0] * g
    L[i0:i1] += x * np.sqrt(.5 * (1 - pan)); R[i0:i1] += x * np.sqrt(.5 * (1 + pan))


def env(n, att, rel):
    e = np.ones(n); a = int(att * SR); r = int(rel * SR)
    if a: e[:a] = np.linspace(0, 1, a)
    if r: e[-r:] *= np.linspace(1, 0, r)
    return e


# 1) fundo: acorde grave suave que cresce até a pintura
i0, i1, tt = seg(0, CAR_IN + .6)
pad = np.zeros(i1 - i0)
for f, g in ((55, 1), (82.4, .6), (110, .5), (164.8, .25)):
    for det in (-.35, .35):
        pad += g * np.sin(2 * np.pi * (f + det) * tt)
pad *= np.clip(tt / 1.2, 0, 1) * np.clip((CAR_IN + .6 - tt) / .8, 0, 1) * (0.5 + 0.5 * tt / CAR_IN)
add(i0, pad / 6, 0, .22)

# 2) cada peça: traço de lápis técnico, bipe da etiqueta e whoosh para o canto
pans = (-.6, .6, -.6, .6)
for k in range(5):
    s = START + k * STEP
    d = MAIN_D if k == 4 else DRAW
    pan = 0 if k == 4 else pans[k]
    n = int(d * SR)
    scr = bandnoise(n, 2500, 7000)
    tick = (np.sin(2 * np.pi * 38 * np.arange(n) / SR) > .55).astype(float)      # granulado de "plotter"
    scr *= (.35 + .65 * lowpass(tick, 60)) * env(n, .05, .15)
    add(int(s * SR), scr, pan * .5, .13)
    # bipe da etiqueta
    nb = int(.16 * SR); tb = np.arange(nb) / SR
    fb = 1760 if k < 4 else 1318.5
    bip = (np.sin(2 * np.pi * fb * tb) + .3 * np.sin(2 * np.pi * fb * 2 * tb)) * np.exp(-tb * 28)
    add(int((s + .15) * SR), bip, pan, .13)
    if k < 4:   # whoosh indo para o canto
        nw = int(MOVE * SR); tw = np.arange(nw) / SR
        w = bandnoise(nw, 300, 3000) * np.sin(np.pi * tw / MOVE) ** 2
        add(int((s + d + .04) * SR), w, pans[k], .10)

# 3) subida antes da pintura
i0, i1, tt = seg(MAIN_S + MAIN_D - .1, CAR_IN + .05)
rise = bandnoise(i1 - i0, 200, 6000) * (tt / tt[-1]) ** 2
add(i0, rise, 0, .12)

# 4) pintura: varredura de ar da esquerda para a direita
n = int(PAINT * SR); tp = np.arange(n) / SR
sw = bandnoise(n, 400, 5000) * np.sin(np.pi * tp / PAINT) ** 1.5
pan = np.linspace(-.8, .8, n)
i0 = int(CAR_IN * SR)
L[i0:i0 + n] += sw * np.sqrt(.5 * (1 - pan)) * .11; R[i0:i0 + n] += sw * np.sqrt(.5 * (1 + pan)) * .11

# 5) partida do motor: arranque (0,55 s), pega, acelera e volta para a marcha lenta
st = CAR_IN + .1
n = int(.55 * SR); ts = np.arange(n) / SR
crank = (np.sin(2 * np.pi * 7.5 * ts) * .5 + .5) ** 3                               # compressões
whine = np.sin(2 * np.pi * 210 * ts) + .4 * np.sin(2 * np.pi * 420 * ts)
starter = (whine * .25 + bandnoise(n, 80, 900) * .9) * crank * env(n, .03, .05)
add(int(st * SR), starter, 0, .22)

e0 = st + .5
i0, i1, te = seg(e0, END)
rpm = np.full(len(te), 850.0)
up = (te > .05) & (te < .55); rpm[up] = 850 + 2700 * np.sin(np.pi / 2 * (te[up] - .05) / .5)
down = (te >= .55) & (te < 1.5); rpm[down] = 850 + 2700 * np.exp(-(te[down] - .55) * 4.2)
rpm[te < .05] = 600 + 5000 * te[te < .05]
ff = rpm / 60 * 2                                    # 4 cilindros: 2 explosões por volta
ph = 2 * np.pi * np.cumsum(ff) / SR
eng = np.zeros(len(te))
for k in range(1, 14):
    eng += np.sin(k * ph + rng.uniform(0, 6.28)) / k ** .75
jit = 1 + .18 * lowpass(rng.standard_normal(len(te)), 30) * 3
eng *= jit
rum = bandnoise(len(te), 30, 400) * (.5 + .5 * np.sin(ph) ** 2)
eng = eng / np.abs(eng).max() + .35 * rum
eng = lowpass(eng, 300 + rpm * .45)
amp = np.clip(te / .04, 0, 1) * (.55 + .45 * (rpm - 850) / 2700)
amp *= np.clip((END - .5 - te - e0 + e0) / 1.0, 0, 1)                    # some no fim
add(i0, eng * amp, .1, .32)

# 6) "FIESTA": batida grave e brilho
nb = int(1.6 * SR); tb = np.arange(nb) / SR
boom = np.sin(2 * np.pi * (48 + 40 * np.exp(-tb * 9)) * tb) * np.exp(-tb * 3.2)
add(int(WORD_IN * SR), boom, 0, .45)
shim = np.zeros(nb)
for f in (1318.5, 1975.5, 2637):
    shim += np.sin(2 * np.pi * f * tb) * np.exp(-tb * 2.2)
add(int((WORD_IN + .05) * SR), shim / 3 * env(nb, .02, .3), 0, .06)

# mixagem final
mix = np.stack([L, R], 1)
mix *= np.clip((END - t) / .6, 0, 1)[:, None]
mix = np.tanh(mix * 1.4) / np.tanh(1.4)
mix /= np.abs(mix).max() / .89
out = (mix * 32767).astype(np.int16)
with wave.open(sys.argv[1], 'wb') as w:
    w.setnchannels(2); w.setsampwidth(2); w.setframerate(SR); w.writeframes(out.tobytes())
print('ok', END, 's')

"""
Gera o som da abertura (intro_som.ogg), sincronizado com a animação do Intro.kt.
Tudo é sintetizado aqui (nenhum áudio de terceiros): traços de desenho, bipes das etiquetas,
"whoosh" das peças indo para os cantos, partida do motor na pintura e batida grave no "FIESTA".

Uso: python som.py saida.wav   (depois: ffmpeg -i saida.wav -c:a libvorbis -q:a 4 intro_som.ogg)
"""
import sys, wave
import numpy as np

SR = 44100
# tempos do Intro.kt (segundos)
START, STEP, DRAW, MOVE = .45, .85, .75, .52
MAIN_S, MAIN_D = START + 4 * STEP, 2.40
CAR_IN, PAINT = MAIN_S + MAIN_D + .30, 2.00
WORD_IN = CAR_IN + PAINT + .20
END = WORD_IN + 1.7 + .6       # a animação some 0,6 s depois do fim
N = int(SR * END)
rng = np.random.default_rng(7)
t = np.arange(N) / SR
L = np.zeros(N); R = np.zeros(N)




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

# 5) motor esportivo: arranque curto, pega, duas aceleradas secas com estalos do escape,
#    alívio da válvula (pssh) e marcha lenta grossa
st = CAR_IN + .15
n = int(.38 * SR); ts = np.arange(n) / SR
crank = (np.sin(2 * np.pi * 9 * ts) * .5 + .5) ** 3
starter = (np.sin(2 * np.pi * 240 * ts) * .2 + bandnoise(n, 90, 1100)) * crank * env(n, .02, .03)
add(int(st * SR), starter, 0, .2)

e0 = st + .36
i0, i1, te = seg(e0, END)
def blip(t0, peak, up, down):
    r = np.zeros(len(te)); m = te >= t0
    x = te[m] - t0
    r[m] = np.where(x < up, peak * np.sin(np.pi / 2 * np.minimum(x / up, 1)) ** 1.4, peak * np.exp(-(x - up) * down))
    return r
rpm = 950 + blip(.0, 1400, .08, 9) + blip(.55, 5600, .17, 5.5) + blip(1.25, 6200, .15, 4.8)
ff = rpm / 60 * 2
ph = 2 * np.pi * np.cumsum(ff) / SR
eng = np.zeros(len(te))
for k in range(1, 18):
    g = 1 / k ** .6 * (1.35 if k % 2 else .8)                 # ímpares mais fortes: som mais "rasgado"
    eng += g * np.sin(k * ph + rng.uniform(0, 6.28))
eng += .55 * np.sin(ph / 2 + 1.1)                               # ronco grave (meia ordem)
eng = np.tanh(eng * .9)
rum = bandnoise(len(te), 40, 900) * (.4 + .6 * np.sin(ph) ** 2)
eng = eng + .3 * rum
eng = lowpass(eng, 380 + rpm * .9)
thr = np.clip((rpm - 950) / 6000, 0, 1)
amp = np.clip(te / .03, 0, 1) * (.5 + .5 * thr)
amp *= np.clip((END - e0 - .4 - te) / 1.2, 0, 1)
add(i0, eng * amp, .1, .36)

# estalos do escape quando solta o acelerador
for t0 in (.8, 1.45):
    tt0 = t0
    while tt0 < t0 + .55:
        nb = int(.03 * SR); tb = np.arange(nb) / SR
        pop = bandnoise(nb, 250, 3500) * np.exp(-tb * 120)
        add(int((e0 + tt0) * SR), pop, rng.uniform(-.3, .3), rng.uniform(.12, .3))
        tt0 += rng.uniform(.035, .11)

# pssh da válvula de alívio depois da segunda acelerada
n = int(.45 * SR); tp = np.arange(n) / SR
pssh = bandnoise(n, 1800, 9000) * np.exp(-tp * 7) * np.clip(tp / .01, 0, 1)
add(int((e0 + 1.48) * SR), pssh, .2, .14)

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

#!/usr/bin/env python3
"""Generate CARE's original layered weapon/action sounds by synthesis.

No samples and no commercial-game audio are used. Each weapon combines a
different crack, sub-body, mechanical cycle, energy layer and echo tail so the
four guns are recognisable by ear. Output: 44100 Hz mono 16-bit WAV.
"""
import math, os, random, struct, wave

SR = 44100
OUT = os.path.join(os.path.dirname(__file__), '..', 'app', 'src', 'main', 'assets', 'sounds')
random.seed(20261223)

def write(name, samples):
    peak = max(0.001, max(abs(s) for s in samples))
    norm = 0.94 / peak
    os.makedirs(OUT, exist_ok=True)
    with wave.open(os.path.join(OUT, name), 'wb') as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(SR)
        w.writeframes(b''.join(struct.pack('<h', int(max(-1, min(1, s * norm)) * 32767)) for s in samples))
    print(name, round(len(samples) / SR, 2), 's')

def blank(dur): return [0.0] * int(SR * dur)

def add(dst, src, at=0.0, gain=1.0):
    start = int(at * SR)
    for i, s in enumerate(src):
        if 0 <= start + i < len(dst):
            dst[start + i] += s * gain
    return dst

def echo(samples, delay=0.085, gain=0.22, taps=3):
    out = samples[:]
    d = int(delay * SR)
    for tap in range(1, taps + 1):
        g = gain ** tap
        for i in range(len(samples) - d * tap):
            out[i + d * tap] += samples[i] * g
    return out

def shot(dur, body_hz, body_decay, crack, tail_hz, energy_hz, mech_at, mech_hz):
    n = int(SR * dur); out = []
    lp = lp2 = prev = 0.0; phase = 0.0
    for i in range(n):
        t = i / SR
        noise = random.uniform(-1, 1)
        lp += crack * (noise - lp)
        lp2 += 0.055 * (noise - lp2)
        hp = noise - prev; prev = noise
        pitch = body_hz * (1.0 - 0.45 * min(1.0, t * 7))
        phase += 2 * math.pi * pitch / SR
        body = math.sin(phase) * math.exp(-t * body_decay)
        tail = math.sin(2 * math.pi * tail_hz * t) * math.exp(-t * 13) * 0.30
        energy = math.sin(2 * math.pi * (energy_hz + 900 * math.exp(-t * 45)) * t) * math.exp(-t * 38) * 0.16
        env = math.exp(-t * (24 if dur < 0.45 else 11))
        out.append(hp * 0.85 * math.exp(-t * 95) + lp * 1.45 * env + body * 1.05 +
                   lp2 * 0.85 * math.exp(-t * 8) + tail + energy)
    # Mechanical cycle after the shot: slide / bolt / pump / charging handle.
    mech = blank(0.16)
    for at, amp in [(0.0, 0.55), (0.055, 0.85), (0.105, 0.45)]:
        for i in range(int(SR * 0.028)):
            t = i / SR
            mech[int(at * SR) + i] += amp * (random.uniform(-1, 1) * 0.65 +
                math.sin(2 * math.pi * mech_hz * t) * 0.35) * math.exp(-t * 190)
    add(out, mech, mech_at, 0.75)
    # Shell tink.
    tink = [math.sin(2 * math.pi * 5200 * (i / SR)) * math.exp(-(i / SR) * 90) * 0.22
            for i in range(int(SR * 0.09))]
    add(out, tink, mech_at + 0.13, 0.8)
    return echo(out, 0.075, 0.20, 3)

def clicks(events, dur=0.6, base_hz=2200):
    out = blank(dur)
    for at, amp, hz in events:
        start = int(at * SR)
        for i in range(int(SR * 0.045)):
            if start + i < len(out):
                t = i / SR
                out[start + i] += amp * (random.uniform(-1, 1) * 0.62 +
                    math.sin(2 * math.pi * (hz or base_hz) * t) * 0.38) * math.exp(-t * 165)
    return out

def scrape(dur=0.22, hz=900):
    out = []; lp = 0.0
    for i in range(int(SR * dur)):
        t = i / SR
        noise = random.uniform(-1, 1)
        lp += 0.16 * (noise - lp)
        out.append((lp * 0.8 + math.sin(2 * math.pi * hz * t) * 0.08) *
                   math.sin(math.pi * i / max(1, len(out) + 1)) if False else
                   (lp * 0.8 + math.sin(2 * math.pi * hz * t) * 0.08) * math.sin(math.pi * t / dur))
    return out

def tone(dur, hz0, hz1, amp=0.65, decay=7):
    out = []; phase = 0.0; n = int(SR * dur)
    for i in range(n):
        hz = hz0 + (hz1 - hz0) * (i / n)
        phase += 2 * math.pi * hz / SR
        out.append(math.sin(phase) * amp * math.exp(-(i / SR) * decay))
    return out

# --- Fire: four unmistakable signatures -------------------------------------
write('fire_rifle.wav',   shot(0.42, 105, 30, 0.58, 58, 1450, 0.055, 2600))
write('fire_sniper.wav',  shot(1.05, 58, 13, 0.44, 34, 820, 0.34, 1500))
write('fire_pistol.wav',  shot(0.30, 145, 42, 0.72, 76, 1900, 0.045, 3300))
write('fire_shotgun.wav', shot(0.72, 68, 19, 0.34, 40, 620, 0.22, 1100))

# --- Reload: phased, different for every weapon ------------------------------
def reload_rifle():
    out = blank(1.15)
    add(out, clicks([(0.02, .8, 1800), (0.16, .55, 1300)], .35), 0, 1)      # mag release/out
    add(out, scrape(.18, 700), .34, .55)                                     # mag handling
    add(out, clicks([(0.0, 1.0, 1050), (0.09, .7, 1500)], .25), .58, 1)     # mag in + slap
    add(out, clicks([(0.0, .75, 2400), (0.13, 1.0, 2900)], .3), .86, 1)     # charging handle
    return out

def reload_sniper():
    out = blank(1.55)
    add(out, clicks([(0.02, .8, 1500), (0.18, .6, 1100)], .4), 0, 1)
    add(out, scrape(.24, 520), .42, .5)
    add(out, clicks([(0.0, 1.0, 900), (0.12, .75, 1250)], .3), .78, 1)
    add(out, clicks([(0.0, .7, 1700), (0.20, .9, 2100), (0.42, 1.0, 2400)], .65), 1.02, 1)  # bolt
    return out

def reload_pistol():
    out = blank(0.85)
    add(out, clicks([(0.01, .85, 2600), (0.13, .6, 1900)], .3), 0, 1)       # slide lock + mag out
    add(out, scrape(.14, 1000), .28, .45)
    add(out, clicks([(0.0, 1.0, 1400)], .2), .45, 1)                        # mag in
    add(out, clicks([(0.0, .8, 3200), (0.08, 1.0, 3600)], .25), .62, 1)     # slide release
    return out

def reload_shotgun():
    out = blank(1.45)
    for i in range(3):                                                       # shells inserted
        add(out, clicks([(0.0, .85, 1200 + i * 180), (0.10, .65, 900)], .25), .08 + i * .34, 1)
        add(out, scrape(.13, 620), .20 + i * .34, .4)
    add(out, clicks([(0.0, .9, 1000), (0.16, 1.0, 1350)], .35), 1.12, 1)    # pump rack
    return out

write('reload_rifle.wav', reload_rifle())
write('reload_sniper.wav', reload_sniper())
write('reload_pistol.wav', reload_pistol())
write('reload_shotgun.wav', reload_shotgun())
write('reload.wav', reload_rifle())  # legacy fallback

# --- Draw / inspect -----------------------------------------------------------
for name, hz, dur in [('rifle', 2100, .42), ('sniper', 1500, .58), ('pistol', 3000, .32), ('shotgun', 1250, .5)]:
    out = blank(dur)
    add(out, scrape(dur * .55, hz * .35), 0, .5)
    add(out, clicks([(0.0, .75, hz), (dur * .45, 1.0, hz * 1.25)], dur * .6), dur * .35, 1)
    write(f'draw_{name}.wav', out)
    out = blank(dur + .25)
    add(out, clicks([(0.0, .65, hz), (dur * .4, .8, hz * .8), (dur * .75, 1.0, hz * 1.15)], dur + .2), 0, 1)
    add(out, scrape(.2, hz * .3), dur * .25, .35)
    write(f'inspect_{name}.wav', out)

# --- Actions / feedback --------------------------------------------------------
write('empty.wav', clicks([(0.0, .95, 3400), (0.045, .45, 2600)], .16))
write('switch.wav', clicks([(0.0, .7, 2300), (0.09, .95, 3000)], .24))
write('ads_in.wav', clicks([(0.0, .45, 2800)], .12))
write('ads_out.wav', clicks([(0.0, .4, 2100)], .12))
hit = blank(.22); add(hit, tone(.18, 1180, 760, .55, 12), 0, 1); add(hit, clicks([(0, .5, 3600)], .08), 0, 1)
write('hit.wav', hit)
elim = blank(.55)
for i, hz in enumerate([523, 784, 1046]): add(elim, tone(.34, hz, hz * 1.01, .5, 6), i * .09, 1)
write('elim.wav', elim)
throw = blank(.55); add(throw, clicks([(0, .9, 3200), (.07, .6, 2400)], .2), 0, 1); add(throw, scrape(.34, 480), .1, .5)
write('grenade_throw.wav', throw)
write('grenade.wav', echo(shot(1.0, 44, 10, 0.28, 28, 300, 0.5, 700), .11, .28, 4))
heal_start = blank(.5); add(heal_start, clicks([(0, .6, 1800)], .15), 0, 1); add(heal_start, tone(.42, 392, 587, .42, 5), .05, 1)
write('heal_start.wav', heal_start)
heal = blank(.65)
for i, hz in enumerate([392, 523, 784]): add(heal, tone(.42, hz, hz, .42, 5), i * .11, 1)
write('heal.wav', heal)

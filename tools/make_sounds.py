"""Синтезирует звуковые эффекты приложения (оригинальные, без чужих записей)."""
import math, random, struct, wave, os

R = 22050
random.seed(3)
OUT = os.path.join(os.path.dirname(__file__), '..', 'app', 'src', 'main', 'res', 'raw')

def buf(sec): return [0.0] * int(R * sec)

def noise(sec, cutoff, decay, attack=0.002, highpass=False):
    out, low = buf(sec), 0.0
    for i in range(len(out)):
        t = i / R
        c = cutoff(t) if callable(cutoff) else cutoff
        a = 1 - math.exp(-2 * math.pi * c / R)
        x = random.uniform(-1, 1)
        low += a * (x - low)
        out[i] = (x - low if highpass else low) * min(1, t / attack) * math.exp(-t * decay)
    return out

def tone(sec, f0, f1, decay):
    out, ph = buf(sec), 0.0
    for i in range(len(out)):
        t = i / R
        ph += 2 * math.pi * (f0 + (f1 - f0) * t / sec) / R
        out[i] = math.sin(ph) * min(1, t / 0.003) * math.exp(-t * decay)
    return out

def mix(sec, *parts):
    out = buf(sec)
    for sound, start, gain in parts:
        peak = max(map(abs, sound)) or 1
        for i, v in enumerate(sound):
            j = i + int(start * R)
            if j < len(out): out[j] += v / peak * gain
    return out

def save(name, data):
    peak = max(map(abs, data)) or 1
    n = len(data)
    with wave.open(os.path.join(OUT, name + '.wav'), 'wb') as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(R)
        w.writeframes(b''.join(struct.pack('<h', int(v / peak * 28000 * min(1, (n - i) / 400)))
                               for i, v in enumerate(data)))

save('sfx_explosion', mix(1.4, (noise(1.4, lambda t: 2500*math.exp(-t*4)+90, 2.8), 0, 1), (tone(1.0, 90, 30, 3.5), 0, .8)))
save('sfx_hit', mix(.35, (noise(.2, 1800, 22), 0, .8), (tone(.35, 180, 60, 14), 0, 1)))
save('sfx_fall', mix(.9, (tone(.45, 700, 180, 1.5), 0, .35), (tone(.4, 110, 40, 10), .45, 1), (noise(.4, 600, 12), .45, .8)))
save('sfx_slash', mix(.45, (noise(.3, lambda t: 800+t*18000, 8, .09, True), 0, 1), (tone(.3, 2600, 1800, 14), .12, .2)))
save('sfx_thunder', mix(2.0, (noise(2.0, 220, 1.4, .05), 0, 1), (noise(.5, 3000, 9), 0, .5), (noise(1.2, 160, 2, .2), .5, .8)))
knock = mix(.15, (tone(.12, 260, 190, 35), 0, 1), (noise(.06, 1200, 60), 0, .5))
save('sfx_knock', mix(.55, (knock, 0, 1), (knock, .28, .9)))
step = mix(.15, (noise(.12, 500, 35), 0, 1), (tone(.1, 100, 60, 30), 0, .6))
save('sfx_steps', mix(.9, (step, 0, 1), (step, .25, .8), (step, .5, 1), (step, .72, .8)))
drops = [(tone(.07, f, f*1.8, 40), s, .35) for f, s in ((500, .15), (750, .27), (620, .4), (900, .52))]
save('sfx_water', mix(.9, (noise(.6, lambda t: 4000*math.exp(-t*3)+500, 6, .01), 0, 1), *drops))

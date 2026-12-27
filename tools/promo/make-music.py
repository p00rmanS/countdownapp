"""A short, gentle music-box tune generated from sine waves, so the promo video needs no licensed music.
python make-music.py out.wav seconds
"""
import math
import struct
import sys
import wave

RATE = 44100
out, seconds = sys.argv[1], float(sys.argv[2])
buf = [0.0] * int(RATE * seconds)


def note(freq, start, length, vol):
    a = int(start * RATE)
    for i in range(int(length * RATE)):
        if a + i >= len(buf):
            break
        t = i / RATE
        env = min(1.0, t / 0.008) * math.exp(-t * 3.2)
        buf[a + i] += vol * env * (math.sin(2 * math.pi * freq * t) + 0.25 * math.sin(2 * math.pi * freq * 3 * t) * math.exp(-t * 6))


def hz(n):                     # semitones from A4
    return 440.0 * 2 ** (n / 12)


# C - G - Am - F, one bar each at 108 bpm
beat = 60 / 108
chords = [(-9, -5, -2, 3), (-14, -10, -7, -2), (-12, -9, -5, 0), (-16, -12, -9, -4)]
t, bar = 0.0, 0
while t < seconds:
    c = chords[bar % 4]
    note(hz(c[0] - 12), t, beat * 4, 0.20)
    for i, k in enumerate([0, 1, 2, 3, 2, 1, 3, 2]):
        note(hz(c[k] + 12), t + i * beat / 2, 1.2, 0.13)
    t += beat * 4
    bar += 1

# a soft chime as each scene changes
for s in (3, 7, 11, 15, 19):
    for i, n in enumerate((15, 19, 22)):
        note(hz(n), s + i * 0.07, 0.9, 0.09)

peak = max(abs(x) for x in buf) or 1
fade = int(RATE * 1.5)
with wave.open(out, 'wb') as w:
    w.setnchannels(1)
    w.setsampwidth(2)
    w.setframerate(RATE)
    w.writeframes(b''.join(struct.pack('<h', int(32767 * 0.7 * x / peak * min(1.0, (len(buf) - i) / fade))) for i, x in enumerate(buf)))

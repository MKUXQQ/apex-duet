"""Render the mod's original Vantage foley and optional private sound overrides.

Bake: python bake_vantage_audio.py --ffmpeg PATH
Pack already-cleared files: python bake_vantage_audio.py --pack SOURCE_FOLDER NEW.zip --ffmpeg PATH
"""
import argparse
import json
import math
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import zipfile

RATE = 44100
ROOT = Path(__file__).resolve().parents[1] / "src/main/resources/assets/apexduet/sounds/vantage"
VOICE = "\u4e07\u8482\u5947\u5df2\u5c31\u4f4d\u3002\u827e\u514b\uff0c\u51c6\u5907\u51fa\u53d1\u3002"
KEYS = ("select", "rifle_draw", "rifle_holster", "rifle_ads", "rifle_fire", "rifle_bolt", "spot",
        "echo_deploy", "echo_recall", "echo_launch", "echo_double_jump", "echo_whistle")


def time(length):
    return np.arange(round(length * RATE), dtype=float) / RATE


def env(t, attack, release):
    return np.clip(t / max(attack, .0002), 0, 1) * np.clip((t[-1] - t) / max(release, .0002), 0, 1)


def band_noise(length, rng, low, high):
    n = len(time(length))
    f = np.fft.rfftfreq(n, 1 / RATE)
    gains = 1 / np.sqrt((1 + (low / np.maximum(f, 1))**6) * (1 + (f / high)**8))
    gains[0] = 0
    sig = np.fft.irfft(np.fft.rfft(rng.standard_normal(n)) * gains, n)
    return sig / (np.sqrt(np.mean(sig * sig)) + 1e-9)


def sweep(t, frequencies):
    f = np.interp(t / max(t[-1], .0002), np.linspace(0, 1, len(frequencies)), frequencies)
    return np.sin(2 * math.pi * np.cumsum(f) / RATE)


class Cue:
    def __init__(self, length, seed):
        self.buf = np.zeros(len(time(length)))
        self.rng = np.random.default_rng(seed)

    def add(self, at, sig, gain=1):
        begin = round(at * RATE)
        n = min(len(self.buf) - begin, len(sig))
        if n > 0:
            self.buf[begin:begin+n] += sig[:n] * gain
        return self

    def breath(self, at, length, low, high, gain, attack=.012, release=.06, decay=0, flutter=0):
        t = time(length)
        sig = band_noise(length, self.rng, low, high) * env(t, attack, release) * np.exp(-decay*t)
        if flutter:
            sig *= .74 + .26*np.sin(2*math.pi*flutter*t + 1.7*np.sin(10*t))
        return self.add(at, sig, gain)

    def tone(self, at, length, freqs, gain, attack, release, decay=0):
        t = time(length)
        return self.add(at, sweep(t, freqs)*env(t, attack, release)*np.exp(-decay*t), gain)

    def contact(self, at, pitch, weight=1, ring=.085):
        t = time(ring)
        modes = sum(a*np.sin(2*math.pi*pitch*k*t)*np.exp(-t*d) for k, a, d in
                    ((1, .52, 48), (1.47, .36, 68), (2.38, .22, 97), (3.91, .14, 132)))
        self.add(at, modes*env(t, .0011, .011), weight)
        return self.breath(at, min(.042, ring), 700, 5700, .47*weight, .0004, .011, 155)

    def wing(self, at, n, weight, spread):
        for i in range(n):
            start = at + i * spread
            g = weight * (.84**i)
            self.breath(start, .113, 180, 1560, .49*g, .024, .065)
            self.breath(start+.015, .072, 1550, 4600, .19*g, .012, .043)
        return self

    def chirp(self, at, length, frequencies, weight, trilling=0):
        t = time(length)
        pitch = np.interp(t / t[-1], np.linspace(0, 1, len(frequencies)), frequencies)
        pitch *= 1 + .012*np.sin(2*math.pi*52*t)
        phase = 2*math.pi*np.cumsum(pitch)/RATE
        sig = np.sin(phase) + .21*np.sin(2*phase+.4) + .055*np.sin(3*phase)
        amp = env(t, .009, .034)
        if trilling:
            amp *= .85 + .15*np.cos(2*math.pi*trilling*t)
        self.add(at, sig*amp, weight)
        return self.breath(at, length, 2400, 6900, .045*weight, .012, .032)


def whistle(c):
    # Breath enters ahead of the open note, then the second note bends gently downward.
    c.breath(0, .112, 1400, 3800, .095, .038, .037)
    for at, points, length, level in ((.071, (1160, 1530, 1780, 1715), .135, .52),
                                      (.223, (1350, 1800, 2070, 1930, 1480), .355, .71)):
        t = time(length)
        f = np.interp(t/t[-1], np.linspace(0, 1, len(points)), points)
        f += 10*np.sin(2*math.pi*5.1*t) + 2.8*np.sin(2*math.pi*17*t)
        phase = 2*math.pi*np.cumsum(f)/RATE
        c.add(at, env(t, .021, .061)*(np.sin(phase) + .065*np.sin(2*phase)), level)
        c.breath(at, length, 1650, 4300, .047*level, .022, .069)
    return c


def burn(c, at, length, strength, quick=False):
    t = time(length)
    # A distinct starter crack precedes the nozzle rumble; the booster decays rather than abruptly looping.
    c.breath(at, .048, 680, 7200, .39*strength, .001, .023, 26)
    texture = band_noise(length, c.rng, 85 if quick else 55, 1350)
    texture += .42*band_noise(length, c.rng, 1250, 4800)
    shape = np.interp(t/t[-1], [0,.03,.15,.43,.73,1], [0,.56,1,.86,.75,0])
    rumble = sweep(t, [105, 129, 108, 82] if quick else [59, 79, 96, 68])
    c.add(at, (.44*texture + .22*rumble)*shape*(.83+.17*np.sin(2*math.pi*31*t)), strength)
    c.tone(at+.018, length*.65, (260, 460 if quick else 355, 194), .10*strength, .025, .10)
    return c


def render(key, spoken=None):
    seed = 8240 + 97*KEYS.index(key)
    if key == "select":
        speech = np.array([], dtype=float) if spoken is None else spoken
        c = Cue(max(1.27, .23+len(speech)/RATE+.14), seed)
        c.contact(.015, 920, .23).tone(.033, .15, (635, 657), .18, .012, .07)
        c.tone(.137, .23, (912, 913, 890), .24, .014, .125)
        c.chirp(.40+len(speech)/RATE*.86, .089, (2810, 2350, 3060), .135)
        if len(speech):
            speech = speech / max(.02, np.max(abs(speech)))
            c.add(.208, speech, .95)
    elif key in ("rifle_draw", "rifle_holster"):
        up = key == "rifle_draw"
        c = Cue(.651 if up else .491, seed)
        c.breath(.0, .26, 220, 2200, .15 if up else .18, .02, .076, flutter=19)
        c.contact(.052, 1460 if up else 1090, .29)
        c.breath(.102, .229 if up else .155, 880, 5700, .14, .035, .05, flutter=43)
        c.tone(.107, .18, (620, 880, 1090) if up else (790, 624, 377), .061, .026, .05)
        for i in range(4):
            c.contact(.153 + i*.021, 1690-65*i, .066)
        c.contact(.343 if up else .272, 390 if up else 325, .67)
        c.contact(.369 if up else .294, 1450 if up else 882, .31)
    elif key == "rifle_ads":
        c = Cue(.252, seed)
        c.contact(.005, 886, .27).tone(.013, .12, (425, 1025, 1080), .25, .012, .041)
        c.tone(.077, .119, (1220, 1180), .15, .005, .069)
    elif key == "rifle_fire":
        c = Cue(1.18, seed)
        c.contact(.001, 604, .41)
        c.breath(.003, .102, 600, 9500, .96, .0005, .034, 31)
        c.breath(.008, .23, 100, 1680, .73, .002, .075, 12)
        c.tone(.004, .43, (130, 83, 61, 43), .85, .0016, .12, 7.8)
        c.tone(.009, .18, (1010, 690, 255), .25, .0018, .055, 14)
        c.breath(.045, .78, 68, 920, .34, .007, .21, 5.0)
        dry = c.buf.copy()
        for at, gain in ((.068,.13),(.128,.085),(.208,.043)):
            c.add(at, dry, gain)
    elif key == "rifle_bolt":
        c = Cue(.45, seed)
        c.contact(.004, 760, .36).breath(.028, .133, 780, 4600, .24, .026, .053, flutter=53)
        c.contact(.128, 1290, .41).breath(.166, .134, 560, 3650, .20, .025, .037, flutter=38)
        c.contact(.28, 475, .74).contact(.301, 1570, .25)
    elif key == "spot":
        c = Cue(.326, seed)
        c.tone(.002,.083,(895,897),.23,.005,.035).tone(.091,.201,(1350,1338),.39,.008,.102)
        c.tone(.101,.129,(1788,1758),.095,.006,.097)
    elif key == "echo_deploy":
        c = Cue(.76, seed)
        c.chirp(.024,.094,(2330,3360,2620),.46,23).chirp(.148,.143,(2650,3390,2230),.52)
        c.wing(.054,4,.65,.151)
    elif key == "echo_recall":
        c = Cue(.72, seed)
        c.chirp(.018,.153,(2800,2340,1870),.49).chirp(.232,.112,(2390,2830,2140),.37,24)
        c.wing(.073,3,.51,.147)
    elif key == "echo_launch":
        c = burn(Cue(1.26, seed), .042, 1.16, .86)
        c.contact(.002,555,.33).tone(.001,.111,(157,300,420),.18,.008,.031)
    elif key == "echo_double_jump":
        c = burn(Cue(.69, seed), .006, .61, .72, True)
        c.tone(.029,.223,(380,699,307),.18,.013,.112)
    else:
        c = whistle(Cue(.64, seed))
    # Keep brief peaks without hard clipping, then normalize each asset once.
    peak = np.max(np.abs(c.buf))
    shaped = np.tanh(c.buf * (1.39/max(.01, peak)))
    return (shaped * (.91/max(.01, np.max(np.abs(shaped))))).astype("<f4")


def command(*args, **kwargs):
    return subprocess.run([str(s) for s in args], check=True, **kwargs)


def terminal_voice(ffmpeg, tmp, supplied):
    src = supplied
    if src is None and os.name == "nt":
        src = tmp/"terminal.wav"
        cmd = """
        $ErrorActionPreference='Stop'
        Add-Type -AssemblyName System.Speech
        $s=New-Object System.Speech.Synthesis.SpeechSynthesizer
        try {
            $voice=$s.GetInstalledVoices() | ForEach-Object { $_.VoiceInfo } |
                Where-Object { $_.Culture.Name -eq 'zh-CN' } | Select-Object -First 1
            if (-not $voice) { throw 'No Mandarin system voice available; supply --voice' }
            $s.SelectVoice($voice.Name)
            $s.Rate=2
            $s.SetOutputToWaveFile($env:APEX_TERMINAL_WAV)
            $s.Speak($env:APEX_TERMINAL_LINE)
        } finally { $s.Dispose() }
        """
        command("powershell", "-NoProfile", "-NonInteractive", "-Command", cmd,
                env={**os.environ, "APEX_TERMINAL_WAV": str(src), "APEX_TERMINAL_LINE": VOICE})
    if src is None:
        raise SystemExit("Supply an original Mandarin terminal recording with --voice on non-Windows platforms.")
    buf = command(ffmpeg, "-nostdin", "-v", "error", "-i", src, "-vn",
                  "-af", "highpass=f=125,lowpass=f=6200,acompressor=threshold=.12:ratio=2:attack=12:release=90",
                  "-ac", "1", "-ar", RATE, "-f", "f32le", "pipe:1", stdout=subprocess.PIPE).stdout
    buf = np.frombuffer(buf, dtype="<f4")
    nonzero = np.flatnonzero(abs(buf) > .009)
    if len(nonzero) == 0:
        raise ValueError("Selection voice has no audible samples")
    # Desktop synthesis includes leading/trailing silence. Never trim the interior of speech.
    return buf[max(0, nonzero[0]-441):nonzero[-1]+884]


def pack(ffmpeg, source, output):
    if not source.is_dir() or output.exists():
        raise SystemExit("Specify an existing source directory and a new output ZIP.")
    media = {}
    for p in source.iterdir():
        if not p.is_file() or p.stem not in KEYS or p.suffix.lower() not in (".wav", ".ogg", ".flac", ".mp3", ".m4a"):
            continue
        if p.stem in media:
            raise SystemExit(f"Two files are named {p.stem}; keep one source for each cue.")
        media[p.stem] = p
    if not media:
        raise SystemExit("No named cues matched. See VANTAGE-AUDIO.md for the filenames.")
    with tempfile.TemporaryDirectory(prefix="vantage-pack-") as work:
        tmp = Path(work)
        for key, p in media.items():
            command(ffmpeg, "-nostdin", "-v", "error", "-i", p, "-map", "0:a:0", "-ac", 1, "-ar", RATE,
                    "-map_metadata", -1, "-c:a", "libvorbis", "-q:a", 5, tmp/(key+".ogg"))
        with zipfile.ZipFile(output, "x") as z:
            z.writestr("pack.mcmeta", json.dumps({"pack":{"min_format":[97,1], "max_format":[97,1],
                                                        "description":"Private Vantage audio overrides (26.3)"}}))
            for k in sorted(media):
                z.write(tmp/(k+".ogg"), "assets/apexduet/sounds/vantage/"+k+".ogg")
    print(f"{output}: {len(media)} replacement(s); other events keep their included audio")


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--ffmpeg", default=shutil.which("ffmpeg"))
    p.add_argument("--voice", type=Path, help="original recording to use instead of the Windows Mandarin terminal TTS")
    p.add_argument("--pack", nargs=2, type=Path, metavar=("SOURCE_FOLDER", "NEW_ZIP"))
    opts = p.parse_args()
    if not opts.ffmpeg:
        p.error("Pass --ffmpeg or add ffmpeg to PATH")
    if opts.pack:
        pack(opts.ffmpeg, *opts.pack)
        return
    global np
    import numpy as np
    ROOT.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="vantage-foley-") as work:
        voice = terminal_voice(opts.ffmpeg, Path(work), opts.voice)
        for key in KEYS:
            track = render(key, voice if key == "select" else None)
            command(opts.ffmpeg, "-v", "error", "-nostdin", "-y", "-f", "f32le", "-ar", RATE, "-ac", 1,
                    "-i", "pipe:0", "-map_metadata", -1, "-c:a", "libvorbis", "-q:a", 5,
                    ROOT/(key+".ogg"), input=track.tobytes())
            print(f"{key}: {len(track)/RATE:.2f}s")


if __name__ == "__main__":
    main()

"""Mix the native RSEQ event timelines for all ten Veloform inspections."""

import argparse
from array import array
from collections import OrderedDict
import contextlib
import io
import json
import math
from pathlib import Path
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[2]
CHECKS = ROOT / "CAR-Checks"
WORK = CHECKS / "heirloom-motion/duet210"
PREVIOUS = CHECKS / "heirloom-motion/fx29/audio"
ASSETS = ROOT / "fabric-26.3/src/main/resources/assets/apexduet"
SOUND_DIR = ASSETS / "sounds/duet_retail"
BANK = Path("D:/steam/steamapps/common/Apex Legends/audio/ship/general.mbnk")


def main():
    args = argparse.ArgumentParser(description=__doc__)
    args.add_argument("--ffmpeg", default="ffmpeg")
    ffmpeg = args.parse_args().ffmpeg
    sys.path.insert(0, str(CHECKS / "octane/fx29/pad"))
    from event_sources import inspect
    sys.path.insert(0, str(CHECKS / "octane/fx29/markers"))
    import read_retail_markers as markers

    names = ["inspect_basic", "inspect_2_Ben", "inspect_bottle", "inspect_bottle_on_kill"]
    names += ["inspect_3_crouch_sushi_angle%02d" % n for n in (1, 2, 3)]
    names += ["inspect_3_crouch_sushi_variant_" + who for who in ("ash", "pathfinder", "revenant")]
    group = "heirloom_agnostic_v25_veloform_v_animrig"
    markers.wanted = lambda: {group: set(names)}
    markers.dec()
    tracks = markers.read()[group]
    assert set(names) == set(tracks)
    (WORK / "duet-inspect-markers.json").write_text(json.dumps(tracks, indent=2), encoding="utf-8")
    by_style = ["basic", "ben", "bottle", "bottle", "sushi_1", "sushi_2", "sushi_3",
                "sushi_robot", "sushi_robot", "sushi_robot"]
    bank_events = {}
    for i, name in enumerate(names):
        raw = [e for e in tracks[name]["events"] if e["event"].startswith("AE_CL_PLAYSOUND")]
        bank_events[name] = [((("Robot_" if i >= 7 else "Human_") if e["event"].endswith("FOR_ARCHETYPE")
                               else "") + e["options"], e["seconds"]) for e in raw]
    buf = io.StringIO()
    with contextlib.redirect_stdout(buf):
        inspect(BANK, {event for events in bank_events.values() for event, _ in events})
    leaves = {}
    event = None
    for line in buf.getvalue().splitlines()[1:]:
        if line[:1].isspace():
            leaves[event].append(line.split()[-1])
        else:
            event = line.strip()
            leaves[event] = []

    events = OrderedDict()
    manifest = {}
    for i, name in enumerate(names):
        key = "blade_retail_" + by_style[i]
        span = (tracks[name]["frames"] - 1) / tracks[name]["fps"]
        layers = []
        for event, at in bank_events[name]:
            sources = leaves[event]
            # All three human sushi clips share a selector with three recorded takes.
            # Associate one legal take with each angle. The Minecraft avatar is human;
            # the three baked robot performances use the bank's robot foley explicitly.
            pick = i - 4 if i in (4, 5, 6) else 0
            source = sources[pick]
            gain = .30 if "Generic_01_Foley" in event else .65 if "Foley" in event else 1.
            layers.append((event, source, at, gain))
        entry = {"duration": span, "layers": layers}
        if key in events:
            assert entry == events[key], name
        events[key] = entry
        manifest[name] = {"id": "heirloom." + key, **entry}
    SOUND_DIR.mkdir(parents=True, exist_ok=True)
    registry = json.loads((ASSETS / "sounds.json").read_text(encoding="utf-8"))
    proc = [ffmpeg, "-nostdin", "-hide_banner", "-loglevel", "error"]
    for key, entry in events.items():
        target = SOUND_DIR / (key + ".ogg")
        assert registry["heirloom." + key]["sounds"] == ["apexduet:duet_retail/" + key]
        duration = entry["duration"]
        pcm = None
        import numpy as np
        for event, source, offset, gain in entry["layers"]:
            candidates = [p for p in [PREVIOUS / (source + ".wav"), WORK / "audio" / (source + ".wav")] if p.is_file()]
            assert candidates, (key, event, source)
            raw = subprocess.check_output(proc + ["-i", str(candidates[0]), "-ac", "1", "-ar", "48000",
                                                  "-f", "f32le", "pipe:1"])
            samples = np.frombuffer(raw, dtype="<f4")
            if pcm is None:
                pcm = np.zeros(round(duration * 48000), dtype="<f4")
            start = round(offset * 48000)
            n = min(len(samples), len(pcm) - start)
            pcm[start:start+n] += samples[:n] * gain
        fade = 1200
        pcm[:96] *= np.linspace(0, 1, 96)
        pcm[-fade:] *= np.linspace(1, 0, fade)
        pcm *= min(1., .86 / float(np.max(np.abs(pcm))))
        subprocess.run(proc + ["-y", "-f", "f32le", "-ar", "48000", "-ac", "1", "-i", "pipe:0",
                               "-c:a", "libvorbis", "-q:a", "6", str(target)], input=pcm.tobytes(), check=True)
        samples = array("f", subprocess.check_output(proc + ["-i", str(target), "-f", "f32le", "pipe:1"]))
        peak = max(map(abs, samples))
        rms = math.sqrt(sum(x*x for x in samples) / len(samples))
        assert len(samples) == len(pcm) and .02 < peak < 1 and rms > .001, (key, len(samples), peak, rms)
        entry["peak"] = peak
        entry["rms"] = rms
    (WORK / "duet-inspect-audio.json").write_text(json.dumps(dict(
        bank=str(BANK), styles=manifest, encoded=events), indent=2) + "\n", encoding="utf-8")
    print(f"{len(names)} animation mappings, {len(events)} decoded mono Vorbis files")


if __name__ == "__main__":
    main()

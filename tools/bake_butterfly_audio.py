"""Bake Octane's first-person foley from RSX WAV exports of the installed Apex neutral audio bank."""
import argparse
import json
from pathlib import Path

import numpy as np
import soundfile as sf


KNIFE = "Heirloom_ButterflyKnife_Octane_"
RETHEME = "Heirloom_ButterflyKnifeRetheme_Octane_"
RATE = 48000


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("wav_root", type=Path)
    parser.add_argument("markers", type=Path, help="Retail first-person sequence event export (JSON)")
    args = parser.parse_args()
    recorded = {f.stem: f for f in args.wav_root.rglob("*.wav")}
    folder = Path(__file__).resolve().parents[1] / "src/main/resources/assets/apexduet/sounds/octane_fx"
    folder.mkdir(parents=True, exist_ok=True)
    manifest = {}
    sequences = json.loads(args.markers.read_text(encoding="utf8"))["ptpov_knife_octane"]

    def tagged(clip, sources):
        seq = sequences[clip]
        assert seq["fps"] == 30
        events = {e["options"]: round(e["frame"]) for e in seq["events"] if e["event"] == "AE_CL_PLAYSOUND"}
        return sorted((events[k], v) for k, v in sources.items()), (seq["frames"] - 1) / 30

    def write(name, pieces, duration=None):
        audio = []
        for frame, source in pieces:
            data, rate = sf.read(recorded[source], dtype="float32", always_2d=True)
            if rate != RATE:
                raise ValueError(f"{source}: expected {RATE} Hz, got {rate}")
            audio.append((round(frame * RATE / 30), data.mean(axis=1)))
        length = round(duration * RATE) if duration else max(at + len(track) for at, track in audio)
        mix = np.zeros(length, dtype=np.float32)
        for at, track in audio:
            n = min(length - at, len(track))
            if n > 0:
                mix[at:at + n] += track[:n]
        peak = np.max(np.abs(mix))
        if peak < .001:
            raise ValueError(f"{name}: silent source")
        mix *= min(1., .92 / peak)
        mix[-240:] *= np.linspace(1, 0, 240)
        with sf.SoundFile(folder / f"{name}.ogg", "w", RATE, 1, format="OGG", subtype="VORBIS") as output:
            for at in range(0, len(mix), 8192):
                output.write(mix[at:at + 8192])
        manifest[name] = [{"frame_30fps": at, "source": src} for at, src in pieces]

    write("knife_draw", *tagged("draw_thumbroll", {"Octane_Mvmt_HeirloomRetheme_Draw_ThumbRoll": RETHEME + "Draw_ThumbRoll_2ch_v1_01"}))
    write("knife_balansiong", *tagged("inspect_balansiong", {
        RETHEME + f"Inspect_Balansiong_fr{suffix}": RETHEME + f"Inspect_Balansiong_fr{suffix}_2ch_v1_01" for suffix in (0,54,149)}))
    name = "Octane_Mvmt_Heirloom_Inspect_"
    long_sounds = {name + f"P{part}": KNIFE + f"Inspect_V{2 if part <= 2 else 3}_2ch_p{part}" for part in range(1, 6)}
    long_sounds[name + "Squirt"] = KNIFE + "Inspect_Squirt_V1_2ch_01"
    # Octane's localized inspection dialogue is played separately at the Diag marker.
    write("knife_showcase", *tagged("inspect_showcase", long_sounds))
    for index in (1, 2):
        write(f"knife_sprint_{index}", [(0, KNIFE + f"Idle2Sprint_V2_2ch_0{index}")])
    for index in range(1, 5):
        write(f"knife_swing_{index}", [(0, KNIFE + f"Melee_Stand_01_V1_2ch_0{index}")])
    (args.wav_root / "knife_foley_manifest.json").write_text(json.dumps(manifest, indent=2) + "\n")


if __name__ == "__main__":
    main()

"""Archive reference-video samples. Production assets use bake_heirloom_bank_audio.py."""
import argparse
import json
from pathlib import Path
import subprocess


def numbered(prefix, starts, durations):
    return [(prefix + str(i), start, duration) for i, (start, duration)
            in enumerate(zip(starts, durations, strict=True))]


BLADES = [
    ("blade_look", 112.86, 11.05), ("blade_trial", 125.00, 13.05),
    ("blade_toast", 139.65, 9.53), ("blade_food", 154.38, 2.16),
    ("blade_low_spin", 24.74, 1.15), ("blade_run_spin", 30.02, 1.12),
    ("blade_palm_spin", 27.86, 1.46), ("blade_cross_pass", 130.60, 2.82),
    ("blade_high_catch", 135.38, 2.54),
] + numbered("blade_draw_", [40.35, 44.81, 47.41, 50.08, 52.96, 56.36, 60.25, 64.31, 68.32],
             [3.03, 1.13, .92, 1.27, 1.18, .81, 1.01, 1.25, 1.28]) + numbered(
    "blade_attack_", [72.63, 75.32, 78.31, 80.98, 84.02, 87.80, 90.59, 93.41, 96.47, 109.73],
    [1.12, 1.21, 1.15, 1.24, 1.11, 1.17, 1.06, 1.17, 1.13, 1.07])

# Draw/strike footage sheets begin at 40s; inspection sheets at 124s.
BAT = [
    ("bat_look", 125.62, 12.85), ("bat_can", 140.10, 7.62),
    ("bat_flyer", 150.48, 9.20), ("bat_refuel", 162.30, 18.05),
    ("bat_cards", 183.72, 16.94), ("bat_spin_a", 30.76, .76),
    ("bat_spin_b", 32.86, .79), ("bat_slide_grip", 129.10, .57),
    ("bat_turn", 134.72, .78), ("bat_catch", 52.62, .38),
    ("bat_tap", 66.59, .22),
] + numbered("bat_draw_", [42.75, 46.78, 49.59, 52.17, 55.39, 58.74, 62.72, 66.24, 70.17, 74.79, 81.95],
             [1.82, .80, 1, .86, 1.04, 1.10, .78, .69, .71, .99, .81]) + numbered(
    "bat_attack_", [85.76, 88.45, 90.91, 93.57, 96.61, 99.65, 103.55, 106.45, 109.98,
                    113.60, 117.27, 123.91], [.69] * 12)


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("ffmpeg", type=Path)
    p.add_argument("blades", type=Path)
    p.add_argument("bat", type=Path)
    opt = p.parse_args()
    root = Path(__file__).resolve().parents[1]
    dest = root.parent / "CAR-Checks/heirloom-motion/video-reference-audio"
    dest.mkdir(parents=True, exist_ok=True)
    manifest = {}
    for source, cuts in ((opt.blades, BLADES), (opt.bat, BAT)):
        for label, start, duration in cuts:
            # Keep transient attack, gate the continuous practice-range bed, then fade clip edges.
            filters = ("highpass=f=52,agate=threshold=0.008:ratio=1.6:range=0.24:attack=2:release=75,"
                       f"afade=t=in:d=0.012,afade=t=out:st={duration-.046:.3f}:d=0.046")
            subprocess.run([str(opt.ffmpeg), "-nostdin", "-v", "error", "-y", "-ss", str(start),
                            "-i", str(source), "-t", str(duration), "-map", "0:a:0", "-vn",
                            "-ac", "1", "-ar", "44100", "-af", filters, "-c:a", "libvorbis",
                            "-q:a", "4", "-map_metadata", "-1", str(dest / (label + ".ogg"))], check=True)
            manifest["heirloom." + label] = {"sounds": ["apexduet:heirloom/" + label]}
    (dest / "reference_manifest.json").write_text(
        json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    print(f"{len(manifest)} heirloom clips encoded")


if __name__ == "__main__":
    main()

"""Bake verified Pathfinder Mandarin game VO WAV exports into mono Ogg Vorbis."""
from __future__ import annotations

import argparse
import hashlib
import json
import sys
from pathlib import Path

import numpy as np

ROOT = Path(__file__).resolve().parents[1]
try:
    import soundfile as sf
except ImportError:
    sys.path.append(str(ROOT / "_work/pathfinder-voice-tool-deps"))
    import soundfile as sf

MANIFEST = ROOT / "tools/pathfinder_voice_manifest.json"
SOURCE_DIR = ROOT / "_work/pathfinder-mandarin-audit/export/audio"
DEST = ROOT / "src/main/resources/assets/apexduet/sounds/voice/pathfinder"
RATE = 48_000


def digest(path: Path) -> str:
    hasher = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            hasher.update(chunk)
    return hasher.hexdigest()


def read_source(source: Path, clip: dict) -> np.ndarray:
    if source.stat().st_size != clip["source_bytes"] or digest(source) != clip["source_sha256"]:
        raise ValueError(f"Source WAV does not match the recorded Steam/RSX export: {source.name}")
    with sf.SoundFile(source, mode="r") as stream:
        if stream.format != "WAV" or stream.samplerate != RATE or stream.channels != 1:
            raise ValueError(f"Unexpected source WAV format for {source.name}: {stream.format}/{stream.samplerate}/{stream.channels}")
        samples = stream.read(dtype="float32", always_2d=True)[:, 0]
        if len(samples) != clip["source_samples"]:
            raise ValueError(f"Unexpected source WAV length for {source.name}: {len(samples)}")
    return samples


def valid_ogg(target: Path, clip: dict) -> bool:
    if not target.is_file() or target.stat().st_size != clip.get("ogg_bytes"):
        return False
    if digest(target) != clip.get("ogg_sha256"):
        return False
    with sf.SoundFile(target, mode="r") as check:
        return (check.format == "OGG" and check.subtype == "VORBIS" and check.samplerate == RATE
                and check.channels == 1 and check.frames == clip["source_samples"])


def bake(samples: np.ndarray, target: Path) -> tuple[int, str, int]:

    temporary = target.with_name(target.stem + ".tmp.ogg")
    sf.write(temporary, samples, RATE, format="OGG", subtype="VORBIS")
    with sf.SoundFile(temporary, mode="r") as check:
        if check.format != "OGG" or check.subtype != "VORBIS" or check.samplerate != RATE or check.channels != 1:
            temporary.unlink(missing_ok=True)
            raise ValueError(f"Unexpected output stream for {target.name}: {check.format}/{check.subtype}/{check.samplerate}/{check.channels}")
        decoded = check.read(dtype="float32", always_2d=True)
        if decoded.shape != (len(samples), 1):
            temporary.unlink(missing_ok=True)
            raise ValueError(f"Ogg sample count differs from source for {target.name}: {decoded.shape}")
    temporary.replace(target)
    return len(samples), digest(target), target.stat().st_size


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source-dir", type=Path, default=SOURCE_DIR,
                        help="Directory containing the hash-verified Mandarin WAVs exported by RSX")
    args = parser.parse_args()
    source_dir = args.source_dir.resolve(strict=True)
    manifest = json.loads(MANIFEST.read_text(encoding="utf-8"))
    if manifest["source"].get("language") != "zh_cn":
        raise ValueError("Pathfinder voice source manifest must identify Simplified Chinese")
    clips = manifest["clips"]
    if len(clips) != 15 or len({clip["output"] for clip in clips}) != 15:
        raise ValueError("Expected 15 unique Pathfinder VO resources")

    DEST.mkdir(parents=True, exist_ok=True)
    for clip in clips:
        source = source_dir / clip["source_file"]
        target = DEST / f"{clip['output']}.ogg"
        samples = read_source(source, clip)
        if valid_ogg(target, clip):
            print(f"{clip['output']}: existing Ogg matches the recorded hash and length")
            continue
        sample_count, output_hash, output_bytes = bake(samples, target)
        clip["ogg_file"] = target.name
        clip["ogg_sha256"] = output_hash
        clip["ogg_bytes"] = output_bytes
        clip["output_rate_hz"] = RATE
        clip["output_channels"] = 1
        clip["output_samples"] = sample_count
        print(f"{clip['output']}: source_sha256={clip['source_sha256']}, ogg_sha256={output_hash}, samples={sample_count}")

    manifest["encoding"] = {"container": "Ogg", "codec": "Vorbis", "sample_rate_hz": RATE,
                            "channels": 1, "encoder": f"libsndfile {sf.__libsndfile_version__}"}
    MANIFEST.write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()

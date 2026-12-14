"""Bake indexed Pathfinder Wwise source clips into Minecraft Vorbis resources."""

import argparse
import hashlib
import json
from pathlib import Path
import struct
import subprocess


ROOT = Path(__file__).resolve().parents[1]
MANIFEST_PATH = ROOT / "tools/pathfinder_audio_manifest.json"
SOUNDS_PATH = ROOT / "src/main/resources/assets/apexduet/sounds.json"


def sha256(path):
    digest = hashlib.sha256()
    with path.open("rb") as source:
        for chunk in iter(lambda: source.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def wav_info(path):
    raw = path.read_bytes()
    if raw[:4] != b"RIFF" or raw[8:12] != b"WAVE":
        raise ValueError(f"Not a RIFF/WAVE source: {path}")
    pos = 12
    fmt = None
    data_size = None
    while pos + 8 <= len(raw):
        tag = raw[pos:pos + 4]
        size = struct.unpack_from("<I", raw, pos + 4)[0]
        body = pos + 8
        if body + size > len(raw):
            raise ValueError(f"Truncated WAV chunk: {path}")
        if tag == b"fmt ":
            fmt = struct.unpack_from("<HHIIHH", raw, body)
        elif tag == b"data":
            data_size = size
        pos = body + size + (size & 1)
    if fmt is None or data_size is None:
        raise ValueError(f"Missing WAV format or sample data: {path}")
    format_tag, channels, rate, byte_rate, block_align, bits = fmt
    if channels < 1 or rate < 1 or block_align < 1 or data_size % block_align:
        raise ValueError(f"Invalid WAV stream geometry: {path}: {fmt}, data={data_size}")
    return {"format_tag": format_tag, "channels": channels, "rate": rate,
            "bits": bits, "frames": data_size // block_align}


def ogg_info(path):
    raw = path.read_bytes()
    pos = 0
    packet = bytearray()
    identification = None
    last_granule = 0
    while pos < len(raw):
        if pos + 27 > len(raw) or raw[pos:pos + 4] != b"OggS":
            raise ValueError(f"Invalid Ogg page: {path}")
        segment_count = raw[pos + 26]
        table_end = pos + 27 + segment_count
        if table_end > len(raw):
            raise ValueError(f"Truncated Ogg segment table: {path}")
        laces = raw[pos + 27:table_end]
        body = table_end
        for length in laces:
            if body + length > len(raw):
                raise ValueError(f"Truncated Ogg packet: {path}")
            packet.extend(raw[body:body + length])
            body += length
            if length < 255:
                if identification is None:
                    identification = bytes(packet)
                packet.clear()
        granule = int.from_bytes(raw[pos + 6:pos + 14], "little")
        if granule != (1 << 64) - 1:
            last_granule = granule
        pos = body
    if identification is None or identification[:7] != b"\x01vorbis":
        raise ValueError(f"Ogg stream is not Vorbis: {path}")
    channels = identification[11]
    rate = struct.unpack_from("<I", identification, 12)[0]
    return {"channels": channels, "rate": rate, "frames": last_granule}


def append_sound_events(events):
    raw = SOUNDS_PATH.read_bytes()
    newline = b"\r\n" if b"\r\n" in raw else b"\n"
    current = raw.decode("utf-8")
    existing = json.loads(current)
    additions = {}
    for event in events:
        key = event["key"]
        sounds = []
        for output in event["outputs"]:
            name = "apexduet:pathfinder/" + output.removesuffix(".ogg")
            sound = {"name": name, "weight": 1}
            if event.get("stream"):
                sound["stream"] = True
            sounds.append(sound)
        value = {"sounds": sounds}
        if key in existing:
            if existing[key] != value:
                raise ValueError(f"Existing sound event differs from manifest: {key}")
        else:
            additions[key] = value
    if not additions:
        return
    if not current.rstrip().endswith("}"):
        raise ValueError("sounds.json has no final object delimiter")
    inner = json.dumps(additions, ensure_ascii=False, indent=2)[1:-1].strip("\n")
    inner = inner.replace("\n", newline.decode("ascii"))
    trimmed = current.rstrip()
    updated = trimmed[:-1].rstrip() + "," + newline.decode("ascii") + inner + newline.decode("ascii") + "}" + newline.decode("ascii")
    SOUNDS_PATH.write_bytes(updated.encode("utf-8"))


def bake(ffmpeg, manifest):
    source_root = ROOT / manifest["source_root"]
    destination_root = ROOT / manifest["destination_root"]
    destination_root.mkdir(parents=True, exist_ok=True)
    changed_manifest = False
    records = []
    for event in manifest["events"]:
        if len(event["sources"]) != len(event["outputs"]):
            raise ValueError(f"Source/output count differs for {event['key']}")
        for source_name, output_name in zip(event["sources"], event["outputs"]):
            source = source_root / source_name
            output = destination_root / output_name
            if not source.is_file():
                raise FileNotFoundError(source)
            digest = sha256(source)
            expected = event.setdefault("source_sha256", {}).get(source_name)
            if expected is None:
                event["source_sha256"][source_name] = digest
                changed_manifest = True
            elif digest != expected:
                raise ValueError(f"Source hash differs from manifest: {source}")
            source_info = wav_info(source)
            output.parent.mkdir(parents=True, exist_ok=True)
            subprocess.run([
                str(ffmpeg), "-nostdin", "-hide_banner", "-loglevel", "error", "-y",
                "-i", str(source), "-vn", "-map_metadata", "-1", "-ac", "1",
                "-c:a", manifest["encoding"]["codec"], "-q:a", str(manifest["encoding"]["quality"]),
                str(output)
            ], check=True)
            output_info = ogg_info(output)
            subprocess.run([str(ffmpeg), "-nostdin", "-hide_banner", "-loglevel", "error",
                            "-i", str(output), "-f", "null", "-"], check=True)
            if output_info["channels"] != manifest["encoding"]["channels"]:
                raise ValueError(f"Expected mono Vorbis: {output}: {output_info}")
            if output_info["rate"] != source_info["rate"]:
                raise ValueError(f"Source rate changed during encoding: {source} -> {output_info}")
            if output_info["frames"] != source_info["frames"]:
                raise ValueError(f"Source duration changed during encoding: {source_info} -> {output_info}")
            records.append({"event": event["key"], "source": source_name,
                            "source_sha256": digest, "source_frames": source_info["frames"],
                            "sample_rate": source_info["rate"], "output": output.relative_to(ROOT).as_posix(),
                            "output_sha256": sha256(output)})
            print(f"{event['key']}: {source_name} -> {output_name} ({source_info['frames'] / source_info['rate']:.3f}s)")
    if changed_manifest:
        MANIFEST_PATH.write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    append_sound_events(manifest["events"])
    print(f"PASS: {len(records)} official clips baked and checked; {len(manifest['events'])} events registered")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--ffmpeg", type=Path, required=True)
    args = parser.parse_args()
    if not args.ffmpeg.is_file():
        parser.error(f"FFmpeg not found: {args.ffmpeg}")
    manifest = json.loads(MANIFEST_PATH.read_text(encoding="utf-8"))
    bake(args.ffmpeg.resolve(), manifest)


if __name__ == "__main__":
    main()

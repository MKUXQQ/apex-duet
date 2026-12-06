"""Encode isolated Dorsal Dagger weapon sources from the official local game.

Inputs were decoded read-only from Steam Apex audio/ship/general.mbnk v50 and
general_stream_patch_1.mstr using portable reSource Xtractor 2.4.1. Only the
mapped Hopscotch_Mvmt_Blade_IP_* weapon WAVs are used. No video mix, BGM, level
ambience or shield-break sources, denoising, positive gain, synthesized sound,
pitch change or time stretching is used.
Every event retains its complete original source length, independent of video
timing or animation duration. R uses the isolated Spam_05 source; spin_enter
uses Idle_To_Spam. DrawBase selects Sprint_To_Crouch in the official bank.
"""

import argparse
import hashlib
import io
import json
from pathlib import Path
import subprocess
import wave

import numpy as np


RATE = 48000
# One complete official weapon source per event; no artificial onset alignment.
SOURCES = {
    "draw_0": "Hopscotch_Mvmt_Blade_IP_Draw_First_2ch_v1_01.wav",
    "draw_1": "Hopscotch_Mvmt_Blade_IP_Draw_SprintingBase_2ch_v1_02.wav",
    "draw_2": "Hopscotch_Mvmt_Blade_IP_Draw01_2ch_v1_02.wav",
    "draw_3": "Hopscotch_Mvmt_Blade_IP_Draw03_2ch_v1_02.wav",
    "draw_4": "Hopscotch_Mvmt_Blade_IP_Draw02_2ch_v1_03.wav",
    # The DrawBase bank selector resolves to these Sprint_To_Crouch takes.
    "draw_5": "Hopscotch_Mvmt_Blade_IP_Sprint_To_Crouch_2ch_v1_01.wav",
    "draw_6": "Hopscotch_Mvmt_Blade_IP_Draw_Sprinting01_2ch_v1_02.wav",
    "draw_7": "Hopscotch_Mvmt_Blade_IP_Draw_Sprinting03_2ch_v1_01.wav",
    "draw_8": "Hopscotch_Mvmt_Blade_IP_Draw_Sprinting02_2ch_v1_01.wav",
    "spin": "Hopscotch_Mvmt_Blade_IP_Spam_2ch_v1_05.wav",
    "spin_enter": "Hopscotch_Mvmt_Blade_IP_Idle_To_Spam_2ch_v1_01.wav",
    "inspect_0": "Hopscotch_Mvmt_Blade_IP_Inspect02_2ch_v1_01.wav",
    "inspect_1": "Hopscotch_Mvmt_Blade_IP_Inspect03_2ch_v1_01.wav",
    "inspect_2": "Hopscotch_Mvmt_Blade_IP_Inspect01_2ch_v1_01.wav",
    "swing0": "Hopscotch_Mvmt_Blade_IP_Melee_Idle_First_2ch_v1_02.wav",
    "swing1": "Hopscotch_Mvmt_Blade_IP_Melee_Idle_Second_2ch_v1_01.wav",
    "swing2": "Hopscotch_Mvmt_Blade_IP_Melee_Idle_Third_2ch_v1_03.wav",
    "swing3": "Hopscotch_Mvmt_Blade_IP_Melee_Jump_2ch_v1_02.wav",
    "swing4": "Hopscotch_Mvmt_Blade_IP_Melee_Door_2ch_v1_01.wav",
    "swing5": "Hopscotch_Mvmt_Blade_IP_Melee_Crouch_2ch_v1_01.wav",
    "swing6": "Hopscotch_Mvmt_Blade_IP_Melee_Sprint01_2ch_v1_01.wav",
    "swing7": "Hopscotch_Mvmt_Blade_IP_Melee_Sprint02_2ch_v1_02.wav",
    "swing8": "Hopscotch_Mvmt_Blade_IP_Melee_Sprint03_2ch_v1_01.wav",
    "sheathe": "Hopscotch_Mvmt_Blade_IP_Holster_2ch_v1_04.wav",
}


def run_audio(ffmpeg, *args, data=None):
    return subprocess.run(
        [str(ffmpeg), "-nostdin", "-v", "error", *args],
        input=data, stdout=subprocess.PIPE, check=True,
    ).stdout


def fade(samples, fade_in=.006, fade_out=.008):
    samples = samples.copy()
    for seconds, reverse in ((fade_in, False), (fade_out, True)):
        count = min(round(seconds * RATE), len(samples))
        ramp = np.linspace(0, 1, count, dtype=np.float32)
        if reverse:
            samples[-count:] *= ramp[::-1]
        else:
            samples[:count] *= ramp
    return samples


def envelope(samples):
    count = len(samples) // 960
    return np.sqrt(np.mean(samples[:count * 960].reshape(count, 960) ** 2, axis=1))


def db(value):
    return float(20 * np.log10(max(float(value), 1e-12)))


def levels(samples):
    values = envelope(samples)
    return {"peak_dbfs": db(np.max(np.abs(samples))),
            "rms_dbfs": db(np.sqrt(np.mean(samples * samples))),
            "env20ms_p20_p50_p95_dbfs": [db(v) for v in np.percentile(values, [20, 50, 95])],
            "env20ms_peak_time": float(np.argmax(values) * .020)}


def timing_check(source, saved):
    a, b = envelope(source), envelope(saved)
    size = min(len(a), len(b))
    correlations = []
    for lag in range(-3, 4):
        left = a[max(0, -lag):min(size, size - lag)]
        right = b[max(0, lag):min(size, size + lag)]
        correlations.append((float(np.corrcoef(left, right)[0, 1]), lag))
    correlation, lag = max(correlations)
    if abs(lag) > 1 or correlation < .90:
        raise ValueError(f"Recorded event envelope changed: lag={lag * .020}s, corr={correlation}")
    return {"envelope_20ms_best_lag_seconds": lag * .020,
            "envelope_correlation": correlation}


def prepare(samples):
    # Preserve original weapon recordings. Only attenuation and edge fades.
    attenuation = min(1.0, .65 / max(float(np.max(np.abs(samples))), 1e-12))
    fade_in, fade_out = .003, .006
    result = fade(samples * attenuation, fade_in, fade_out)
    return result, {
        "attenuation_only": attenuation, "positive_gain": False,
        "denoise": False, "pitch_or_time_transform": False,
        "fade_in_seconds": fade_in, "fade_out_seconds": fade_out,
    }


def decode_saved(ffmpeg, path):
    # Do not force rate/channels here: read back the properties actually encoded.
    data = run_audio(ffmpeg, "-i", str(path), "-map", "0:a:0",
                     "-c:a", "pcm_s16le", "-f", "wav", "pipe:1")
    with wave.open(io.BytesIO(data), "rb") as wav:
        rate, channels = wav.getframerate(), wav.getnchannels()
        pcm = np.frombuffer(wav.readframes(wav.getnframes()), dtype="<i2")
    samples = pcm.astype(np.float32) / 32768
    return rate, channels, samples


def ogg_samples(path):
    data = path.read_bytes()
    position, last = 0, 0
    while position < len(data):
        if data[position:position + 4] != b"OggS":
            raise ValueError(f"Invalid OGG page: {path}")
        count = data[position + 26]
        granule = int.from_bytes(data[position + 6:position + 14], "little")
        if granule != (1 << 64) - 1:
            last = granule
        position += 27 + count + sum(data[position + 27:position + 27 + count])
    return last


def main():
    root = Path(__file__).resolve().parents[1]
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--ffmpeg", type=Path, required=True)
    parser.add_argument("--bank-source-dir", type=Path,
                        default=root / "_work/dorsal-audio-2.33/official-bank-export/audio")
    parser.add_argument("--only", nargs="+", choices=list(SOURCES))
    args = parser.parse_args()
    if not args.ffmpeg.is_file():
        parser.error(f"FFmpeg does not exist: {args.ffmpeg}")
    events = [name for name in SOURCES if args.only is None or name in args.only]
    sources = {}
    for name in events:
        filename = SOURCES[name]
        path = args.bank_source_dir / filename
        if not path.is_file() or path.suffix.lower() != ".wav":
            parser.error(f"Required isolated official weapon WAV missing: {path}")
        if path in sources:
            continue
        stereo = np.frombuffer(run_audio(
            args.ffmpeg, "-i", str(path), "-map", "0:a:0",
            "-ac", "2", "-ar", str(RATE), "-f", "f32le", "pipe:1",
        ), dtype="<f4").reshape(-1, 2)
        pcm = stereo.mean(axis=1)
        if not len(pcm) or not np.isfinite(pcm).all():
            raise ValueError(f"Invalid official source PCM: {path}")
        sources[path] = pcm
    dest = root / "src/main/resources/assets/apexduet/sounds/dorsal_dagger"
    dest.mkdir(parents=True, exist_ok=True)
    report = []
    for name in events:
        filename = SOURCES[name]
        source_path = args.bank_source_dir / filename
        raw = sources[source_path]
        count = len(raw)
        duration = count / RATE
        samples, processing = prepare(raw)
        path = dest / f"{name}.ogg"
        run_audio(args.ffmpeg, "-y", "-f", "f32le", "-ar", str(RATE),
                  "-ac", "1", "-i", "pipe:0", "-c:a", "libvorbis",
                  "-q:a", "5", "-map_metadata", "-1", str(path),
                  data=samples.astype("<f4").tobytes())
        rate, channels, saved = decode_saved(args.ffmpeg, path)
        container_duration = ogg_samples(path) / rate
        decoded_duration = len(saved) / (rate * channels)
        peak = float(np.max(np.abs(saved)))
        # FFmpeg can emit an extra long Vorbis block for a short quiet clip.
        # Accept it only when the exact OGG end granule is correct and every
        # decoded sample beyond that end is digital silence (not a sound tail).
        extra = len(saved) - len(samples)
        silent_padding = 0 < extra <= 2048 and not np.any(saved[len(samples):])
        if (rate != RATE or channels != 1 or not np.isfinite(saved).all()
                or abs(container_duration - duration) > 1 / RATE
                or not (-129 <= extra <= 0 or silent_padding) or peak >= .99):
            raise ValueError(f"Saved OGG failed: {name}")
        report.append({
            "name": name, "source_asset": filename,
            "source_sha256": hashlib.sha256(source_path.read_bytes()).hexdigest(),
            "source_frames": count, "copied_source_seconds": duration,
            "complete_source": True, "duration": container_duration,
            "decoded_duration": decoded_duration, "rate": rate, "channels": channels,
            "decoded_silent_padding_frames": max(0, extra),
            "peak": peak, "processing": processing,
            "timing": timing_check(samples, saved),
        })
        print(f"{name}: isolated official bank source, {container_duration:.6f}s, peak={peak:.4f}")
    work = root / "_work/dorsal-audio-2.33"
    work.mkdir(parents=True, exist_ok=True)
    # Partial runs preserve the existing validation of untouched official clips.
    previous_path = work / "audio-validation.json"
    previous = json.loads(previous_path.read_text(encoding="utf-8")) if previous_path.is_file() else {}
    saved_reports = {clip["name"]: clip for clip in previous.get("clips", [])}
    saved_reports.update({clip["name"]: clip for clip in report})
    all_reports = [saved_reports[name] for name in SOURCES if name in saved_reports]
    for clip in all_reports:
        clip.pop("source_onset_seconds", None)
        clip.pop("visual_reference_start", None)
        if clip.get("complete_source"):
            clip["source_frames"] = round(clip["copied_source_seconds"] * RATE)
    (work / "audio-validation.json").write_text(json.dumps({
        "source_kind": "Isolated original weapon assets from official locally installed Steam game",
        "installed_bank": "D:/steam/steamapps/common/Apex Legends/audio/ship/general.mbnk",
        "installed_stream": "general_stream_patch_1.mstr", "bank_version": 50,
        "steam_appid": 1172470, "steam_buildid": "26772072",
        "decoder": "reSource Xtractor 2.4.1 portable, headless; game not started",
        "method": "One complete original weapon WAV per event; mono average, attenuation only, 3ms/6ms edge fades, Vorbis encode. No video onset alignment, action-duration padding, truncation or tail cutting.",
        "video_audio_used_in_products": False,
        "trusted_event_names": [clip["name"] for clip in all_reports],
        "blocked_event_names": [],
        "limitations": "No subjective audition or game-client verification. Source provenance is isolated weapon resources, not a video mixture. Offline alignment does not prove exact random take or perceptual sync. Audio asset length does not determine native animation length, looping or event timing.",
        "clips": all_reports,
    }, ensure_ascii=False, indent=2) + chr(10), encoding="utf-8")
    print(f"PASS: saved and decoded {len(events)} complete isolated official OGG files")


if __name__ == "__main__":
    main()

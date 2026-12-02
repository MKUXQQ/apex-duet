"""Rebuild the twelve hero/supply cues from a local Apex installation (RSX CLI and FFmpeg).

Example: python bake_apex_audio.py --bank .../audio/ship/general.mbnk --rsx .../rsx_nogui.exe
Pass an existing RSX export directory as --wav to reuse its non-localised WAVs.
For the optional Mandarin selection line, --staging must be on the same volume as --bank.
"""
import argparse
from dataclasses import dataclass
import os
from pathlib import Path
import shutil
import subprocess
import tempfile


SAMPLES = {
    "raise_shield": "ShieldBattery_20_Raise_V4_fr02_2ch_01",
    "raise_tech": "Shield_Battery_Heal_Raise_Tech_V2_2ch_01",
    "charge_cell": "ShieldBattery_20_Charge_Short_V3_2ch_01",
    "charge_battery": "ShieldBattery_20_Charge_Original_V1_2ch_01",
    "shield_done": "ShieldBattery_20_Fire_V1_2ch_01",
    "raise_med": "HealthKit20_Raise_fr0_2ch_V4_2ch_01",
    "insert_med": "HealthKit20_Raise_ClipInsert_2ch_V2_2ch_01",
    "charge_syringe": "HealthKit20_Charge_Short_V1_2ch_01",
    "charge_kit": "HealthKit20_Charge_Long_V2_2ch_01",
    "med_done": "HealthKit20_Heal_Primary_2ch_V1_01",
    "select": "MadMaggie_Mvmt_CharacterSelect_Short_2ch_v04",
    "launcher": "Maggie_Tac_Fire_1p_Merge_01",
    "drill_hit": "Maggie_Tac_Projectile_Impact_Self_HardSurface_v1_2ch_01",
    "drilling": "Maggie_Tac_Drill_Exit_Drilling_Close_Merge_Short_2ch_01",
    "pull": "Maggie_Ult_Ball_Throw_PullChain_Only_v1_2ch_01",
    "throw": "Maggie_Ult_Ball_Throw_Whoosh_v1_2ch_01",
    "bounce_synth": "Maggie_Ult_Ball_Bounce_Synth2_v1_2ch_01",
    "bounce_impact": "Maggie_Ultimate_Phys_Imp_Lootball_Hard_Default_Merge_01",
    "blast": "Maggie_Ult_Ball_Explode_Close_Merge_01",
    "shatter": "Maggie_Ult_Ball_SidesPopOff_v1_2ch_01",
    "boost": "Maggie_Ult_SpeedBoost_1P_v1_2ch_01",
}
VOICE = "diag_mp_madmaggie_menu_selectReady_01_01_3p"
SOUNDS = Path(__file__).resolve().parents[1] / "src/main/resources/assets/apexduet/sounds"


@dataclass(frozen=True)
class Clip:
    key: str
    at: float
    span: float
    gain: float = 1
    start: float = 0
    source_span: float | None = None
    fade: float = .04


def export(rsx, bank, names, dest):
    dest.mkdir(parents=True, exist_ok=True)
    subprocess.run([str(rsx), "-nogui", "-export", "--exporttypes", "asrc",
                    "--exportfilter", ",".join(names), "--exportthreads", "1",
                    "--exportdir", str(dest), str(bank)], check=True, cwd=dest, stdout=subprocess.DEVNULL)


def mandarin(rsx, bank, staging, dest):
    # RSX can emit identically named WAVs for multiple languages. Give it a read-only
    # view containing only the neutral and Mandarin streams, never rename an installed bank.
    ship = bank.parent
    if not (ship / f"{bank.stem}_mandarin.mstr").exists():
        return None
    with tempfile.TemporaryDirectory(prefix="apexduet-localised-", dir=staging) as tmp:
        linkdir = Path(tmp)
        sources = [bank, ship / "audio.mprj", *ship.glob(f"{bank.stem}_stream*.mstr"),
                   *ship.glob(f"{bank.stem}_mandarin*.mstr")]
        try:
            for src in sources:
                os.link(src, linkdir / src.name)
        except OSError:
            print("No same-volume hardlink staging; selection uses the original movement cue without VO.")
            return None
        export(rsx, linkdir / bank.name, [VOICE, "-_L2"], dest)
        return next(dest.rglob(VOICE + ".wav"), None)


def mix(ffmpeg, samples, key, duration, clips):
    output = SOUNDS / (key + ".ogg")
    output.parent.mkdir(parents=True, exist_ok=True)
    command = [str(ffmpeg), "-hide_banner", "-nostdin", "-loglevel", "error", "-y"]
    graph = []
    for i, clip in enumerate(clips):
        command.extend(["-i", str(samples[clip.key])])
        original = clip.source_span if clip.source_span is not None else clip.span
        tempo = original / clip.span
        fade = min(clip.span / 3, clip.fade)
        chain = [f"atrim=start={clip.start:.5f}:duration={original:.5f}", "asetpts=PTS-STARTPTS",
                 "aformat=sample_rates=48000:channel_layouts=mono", f"atempo={tempo:.8f}",
                 f"atrim=duration={clip.span:.5f}", f"afade=t=in:d={min(.004,fade):.5f}",
                 f"afade=t=out:st={clip.span-fade:.5f}:d={fade:.5f}", f"volume={clip.gain}",
                 f"adelay={round(clip.at*1000)}:all=1"]
        graph.append(f"[{i}:a]" + ",".join(chain) + f"[c{i}]")
    graph.append("".join(f"[c{i}]" for i in range(len(clips))) +
                 f"amix=inputs={len(clips)}:duration=longest:normalize=0,"
                 f"alimiter=limit=0.93:level=0:latency=1,apad,atrim=duration={duration:.5f}[out]")
    command.extend(["-filter_complex", ";".join(graph), "-map", "[out]", "-map_metadata", "-1",
                    "-c:a", "libvorbis", "-q:a", "5", "-ac", "1", str(output)])
    subprocess.run(command, check=True)
    print(f"{key}: {duration:.2f}s")


def duration(path, ffprobe):
    result = subprocess.check_output([str(ffprobe), "-v", "error", "-show_entries", "format=duration",
                                      "-of", "default=noprint_wrappers=1:nokey=1", str(path)], text=True)
    return float(result.strip())


def bake(samples, ffmpeg, ffprobe):
    C = Clip
    for name, seconds, tracks in [
        ("supply/shield_cell", 2.5, [C("raise_shield", 0, .50, .91, source_span=.64),
            C("raise_tech", .12, .42, .31, .16), C("charge_cell", .32, 2.01, .93, .02, 2.13, .14),
            C("shield_done", 2.29, .21, .94, .008, .30, .032)]),
        ("supply/shield_battery", 5, [C("raise_shield", 0, .79, .88),
            C("raise_tech", .12, .80, .50, .11), C("charge_battery", .72, 4.12, 1, .01, 3.96, .14),
            C("shield_done", 4.78, .22, 1, .008, .36, .038)]),
        ("supply/syringe", 4, [C("raise_med", 0, .66, .89),
            C("insert_med", .30, .42, .70, source_span=.60), C("charge_syringe", .53, 3.30, .91, .12, 4.92, .14),
            C("med_done", 3.79, .21, .97, .018, .33, .032)]),
        ("supply/med_kit", 8, [C("raise_med", 0, .85, .90),
            C("insert_med", .62, .63, .92), C("charge_kit", .92, 6.93, 1, .12, 9.23, .14),
            C("med_done", 7.78, .22, 1, .018, .37, .038)]),
        ("maggie/drill_fire", 2.32, [C("launcher", 0, 2.32, 1, fade=.25)]),
        ("maggie/drill_impact", .8, [C("drill_hit", 0, .57, 1), C("drilling", .13, .67, .41, .16, fade=.18)]),
        ("maggie/drill_burn", 2, [C("drilling", 0, 2, .93, 1.80, fade=.028)]),
        ("maggie/ball_throw", 1.40, [C("pull", 0, 1.40, .85), C("throw", .19, .63, 1)]),
        ("maggie/ball_bounce", .68, [C("bounce_impact", 0, .68, .86, fade=.10),
                                       C("bounce_synth", .018, .64, .91, fade=.13)]),
        ("maggie/ball_explode", 2.58, [C("blast", 0, 2.58, 1, fade=.13),
                                        C("shatter", .11, 1.37, .91)]),
        ("maggie/pad_boost", 2.35, [C("boost", 0, 2.35, 1, fade=.17)]),
    ]:
        mix(ffmpeg, samples, name, seconds, tracks)
    tracks = [C("select", 0, 3.06, .77 if "voice" in samples else 1)]
    seconds = 3.06
    if "voice" in samples:
        length = duration(samples["voice"], ffprobe)
        tracks.append(C("voice", .32, length, 1, fade=.045))
        seconds = max(seconds, .32 + length)
    mix(ffmpeg, samples, "maggie/select", seconds, tracks)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--bank", type=Path, required=True)
    parser.add_argument("--rsx", type=Path, required=True)
    parser.add_argument("--ffmpeg", default=shutil.which("ffmpeg"))
    parser.add_argument("--wav", type=Path, help="existing export directory of non-localised WAVs")
    parser.add_argument("--staging", type=Path,
                        help="writable staging directory on the same volume as --bank")
    opts = parser.parse_args()
    if not opts.ffmpeg:
        parser.error("supply --ffmpeg or put ffmpeg on PATH")
    bank, rsx, ffmpeg = opts.bank.resolve(strict=True), opts.rsx.resolve(strict=True), Path(opts.ffmpeg).resolve(strict=True)
    ffprobe = ffmpeg.with_name("ffprobe" + ffmpeg.suffix)
    with tempfile.TemporaryDirectory(prefix="apexduet-rsx-") as tmp:
        work = Path(tmp)
        wav = opts.wav.resolve() if opts.wav else work / "fx"
        if not opts.wav:
            export(rsx, bank, SAMPLES.values(), wav)
        samples = {key: next(wav.rglob(stem + ".wav")) for key, stem in SAMPLES.items()}
        voice = mandarin(rsx, bank, opts.staging or work, work / "voice")
        if voice is not None:
            samples["voice"] = voice
            print("Using Mandarin selection VO:", voice.name)
        bake(samples, ffmpeg, ffprobe)


if __name__ == "__main__":
    main()

"""Make a private 26.3 sound pack from an existing Apex installation. Never edits the game or mod."""
import argparse
from dataclasses import dataclass
import os
from pathlib import Path
import subprocess
import tempfile
import zipfile

from bake_apex_audio import export
from bake_vantage_audio import KEYS, pack


@dataclass(frozen=True)
class Layer:
    name: str
    delay_ms: int = 0
    gain: float = 1


L = Layer
VOICE = "diag_mp_vantage_menu_selectReady_01_01_3p"
EVENTS = {
    "select": [L(VOICE)],
    "rifle_draw": [L("Vantage_Ult_Sniper_Equip_2ch_v1_02")],
    "rifle_holster": [L("Vantage_Ult_Sniper_UnEquip_2ch_v1_01")],
    "rifle_ads": [L("Vantage_Ult_Sniper_ADS_In_2ch_v2_02")],
    "rifle_fire": [L("Vantage_Ult_Shot_ASS_Attack_2ch_v1_01"),
                   L("Vantage_Ult_Sniper_Boom_2ch_v5_02", 5, .82),
                   L("Vantage_Ult_Sniper_Shot_Tail_2ch_v5_01", 20, .68)],
    "rifle_bolt": [L("Vantage_Ult_Sniper_Reload_BoltBack_2ch_v1_01"),
                   L("Vantage_Ult_Sniper_Reload_BoltFront_2ch_v1_01", 216, .93)],
    "spot": [L("Vantage_Passive_Lock_Target_v2"),
             L("Vantage_Passive_UI_BulletAcquired_2ch_V1_01", 145, .78)],
    "echo_deploy": [L("Vantage_Echo_Tac_Draw_EchoLaunch_Foley_1ch_01", 0, .78),
                    L("Vantage_Echo_Tac_Draw_EchoLaunch_VOX_1ch_01", 20)],
    "echo_recall": [L("Vantage_Echo_Tac_EchoRecall_VOX_1ch_01"),
                    L("Vantage_Echo_Tac_Holster_Echo_Foley_1ch_v1_01", 150, .65)],
    "echo_launch": [L("Vantage_Tac_JetPack_Launch_2ch_v2_01"),
                    L("Vantage_Tac_JetPack_LaunchBurst_2ch_v1_01", 12, .72)],
    "echo_double_jump": [L("Vantage_Tac_Wrist_DoubleJump_2ch_v3_01"),
                         L("Vantage_JetPack_Thrust_Start_2ch_v1_01", 14, .63)],
    "echo_whistle": [L("Vantage_Tac_OnlyGear_Whistle_Center_MERGE_1ch_v1_01", 0, .63),
                     L("Whistle_Alt_Chirp_1_1ch_v2_01", 68)],
}


def mix(ffmpeg, samples, layers, dest):
    cmd = [ffmpeg, "-nostdin", "-v", "error"]
    filters = []
    for i, layer in enumerate(layers):
        cmd.extend(["-i", samples[layer.name]])
        filters.append(f"[{i}:a]aresample=44100,aformat=channel_layouts=mono,"
                       f"volume={layer.gain},adelay={layer.delay_ms}:all=1[s{i}]")
    inputs = "".join(f"[s{i}]" for i in range(len(layers)))
    filters.append(f"{inputs}amix=inputs={len(layers)}:duration=longest:normalize=0,"
                   "alimiter=limit=0.94:level=0:latency=1[out]")
    cmd.extend(["-filter_complex", ";".join(filters), "-map", "[out]", "-c:a", "pcm_s24le", dest])
    subprocess.run(cmd, check=True)


def main():
    p = argparse.ArgumentParser(description=__doc__)
    for arg in ("bank", "staging", "rsx", "ffmpeg", "output"):
        p.add_argument("--"+arg, type=Path, required=True)
    opts = p.parse_args()
    bank, ffmpeg, rsx = [p.resolve(strict=True) for p in (opts.bank, opts.ffmpeg, opts.rsx)]
    staging = opts.staging.resolve(strict=True)
    output = opts.output.resolve()
    if output.exists() or not output.parent.is_dir():
        p.error("Give the path of a new ZIP outside the game installation.")
    if output.is_relative_to(bank.parent) or staging.is_relative_to(bank.parent):
        p.error("Use a staging directory and an output outside the installed audio folder.")
    ship = bank.parent
    if not (ship / f"{bank.stem}_mandarin.mstr").is_file():
        p.error("The Mandarin stream is required for Vantage's selection recording.")
    if staging.drive.lower() != ship.drive.lower():
        p.error("Staging must be a writable folder on the same volume as the audio bank.")
    with (tempfile.TemporaryDirectory(prefix="vantage-bank-", dir=staging) as stage,
          tempfile.TemporaryDirectory(prefix="vantage-local-audio-") as work):
        view, tmp = Path(stage), Path(work)
        # Excluding English prevents collisions between identically named voice assets.
        for src in [bank, ship/"audio.mprj", *ship.glob(f"{bank.stem}_stream*.mstr"),
                    *ship.glob(f"{bank.stem}_mandarin*.mstr")]:
            os.link(src, view/src.name)
        names = {layer.name for layers in EVENTS.values() for layer in layers}
        export(rsx, view/bank.name, [*sorted(names), "-_L2"], tmp/"decoded")
        samples = {p.stem: p for p in (tmp/"decoded").rglob("*.wav") if p.stem in names}
        missing = names.difference(samples)
        if missing:
            raise SystemExit("Source recording(s) not decoded: " + ", ".join(sorted(missing)))
        cues = tmp/"cues"
        cues.mkdir()
        for key in KEYS:
            mix(ffmpeg, samples, EVENTS[key], cues/(key+".wav"))
        pack(ffmpeg, cues, output)
        text = ["Local private resource pack for Vantage, Minecraft 26.3.",
                "Source: original recordings from the installed Apex Legends audio bank.",
                "Voice: Mandarin. Layer offsets and gameplay triggers are mod arrangements,",
                "not exports of the original game event mix or timing.",
                "Do not redistribute this private pack.", ""]
        for key, layers in EVENTS.items():
            text.append(key + ":")
            for layer in layers:
                stream = "mandarin" if layer.name == VOICE else "stream"
                text.append(f"  {bank.stem}_{stream}.mstr | {layer.name} | "
                            f"delay={layer.delay_ms}ms gain={layer.gain}")
        with zipfile.ZipFile(output, "a") as z:
            z.writestr("VANTAGE-SOURCES.txt", "\n".join(text)+"\n")


if __name__ == "__main__":
    main()

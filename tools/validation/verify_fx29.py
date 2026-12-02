"""Check the shipped sound graph and decoded recordings; export a small offline audition page."""
import argparse
import base64
import html
import io
import json
from pathlib import Path
import zipfile

import numpy as np
import soundfile as sf

ASSETS = "assets/apexduet/"
NEED = set("stim surge stim_end surge_end pad_throw pad_land pad_launch pad_double pad_launch_upgraded pad_double_upgraded pad_third knife_draw knife_balansiong knife_showcase knife_sprint knife_swing".split())
GROUPS = [
    ("动力小子 · 兴奋剂", [
        ("普通扎针", "octane_fx.stim"), ("第二针激增", "octane_fx.surge"), ("旋转收针", "octane_fx.stim_end"), ("激增后抛针", "octane_fx.surge_end")]),
    ("动力小子 · 跳板", [
        ("投掷", "octane_fx.pad_throw"), ("落地展开", "octane_fx.pad_land"), ("踩板弹射", "octane_fx.pad_launch"),
        ("空中再跳", "octane_fx.pad_double"), ("天赋弹射", "octane_fx.pad_launch_upgraded"),
        ("天赋第二跳", "octane_fx.pad_double_upgraded"), ("天赋第三跳", "octane_fx.pad_third")]),
    ("动力小子 · 蝴蝶刀", [
        ("亮刀", "octane_fx.knife_draw"), ("翻转检视", "octane_fx.knife_balansiong"), ("长检视", "octane_fx.knife_showcase"),
        ("冲刺", "octane_fx.knife_sprint"), ("挥击", "octane_fx.knife_swing")]),
    ("双刀", [("拔刀", "heirloom.blade_draw_0"), ("挥击", "heirloom.blade_attack_0"), ("检视", "heirloom.blade_look")]),
    ("棒球棍", [("出棍", "heirloom.bat_draw_0"), ("挥棒", "heirloom.bat_attack_0"), ("检视", "heirloom.bat_look")]),
]


def require(value, detail):
    if not value:
        raise ValueError(detail)


def unique(pairs):
    obj = {}
    for name, val in pairs:
        require(name not in obj, f"duplicate key {name}")
        obj[name] = val
    return obj


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("jar", type=Path)
    p.add_argument("previous", type=Path)
    p.add_argument("report", type=Path)
    p.add_argument("audition", type=Path)
    a = p.parse_args()
    with zipfile.ZipFile(a.jar) as z, zipfile.ZipFile(a.previous) as old:
        files = set(z.namelist())
        meta = json.loads(z.read("fabric.mod.json"))
        require(meta["id"] == "apexduet" and meta["version"] == "2.9.0+26.3", "unexpected mod or version")
        events = json.loads(z.read(ASSETS + "sounds.json"), object_pairs_hook=unique)
        require(all("octane_fx." + e in events for e in NEED), "missing required event")
        require("voice.octane.knife_inspect" in events, "missing knife voice")
        prior = set(old.namelist())
        takes, decoded = {}, {}
        for event, value in events.items():
            paths = []
            for item in value["sounds"]:
                name = item if isinstance(item, str) else item["name"]
                require(name.startswith("apexduet:"), f"external sound {name}")
                path = ASSETS + "sounds/" + name.split(":", 1)[1] + ".ogg"
                require(path in files, f"{event}: missing {path}")
                paths.append(path)
                if not event.startswith(("octane_fx.", "heirloom.")) or path in decoded:
                    continue
                raw = z.read(path)
                require(path not in prior or raw != old.read(path), f"still the 2.8 recording: {path}")
                with sf.SoundFile(io.BytesIO(raw)) as f:
                    require(f.format == "OGG" and f.subtype == "VORBIS", f"{path}: wrong codec")
                    waveform = f.read(dtype="float32", always_2d=True)
                    rms = float(np.sqrt(np.mean(waveform ** 2)))
                    peak = float(abs(waveform).max())
                    require(np.isfinite(waveform).all() and peak > .01 and rms > .0005, f"silent or corrupt: {path}")
                    decoded[path] = {"seconds": round(f.frames / f.samplerate, 3), "channels": f.channels,
                                     "peak": round(peak, 5), "rms": round(rms, 5)}
            takes[event] = paths
        unseen = {n for n in files if n.startswith(ASSETS + "sounds/octane_fx/") and n.endswith(".ogg")} - decoded.keys()
        require(not unseen, f"unmapped Octane foley: {sorted(unseen)}")
        report = {"version": meta["version"], "sound_events_resolved": len(takes),
                  "foley_events": {e: paths for e, paths in takes.items() if e.startswith(("heirloom.", "octane_fx."))},
                  "decoded_recordings": decoded}
        a.report.parent.mkdir(parents=True, exist_ok=True)
        a.report.write_text(json.dumps(report, indent=2, ensure_ascii=False), encoding="utf8")
        groups = []
        for title, items in GROUPS:
            cards = []
            for label, event in items:
                path = takes[event][0]
                data = base64.b64encode(z.read(path)).decode("ascii")
                cards.append(f'<label>{html.escape(label)} <small>{decoded[path]["seconds"]:.1f} 秒</small>'
                             f'<audio controls preload="none" src="data:audio/ogg;base64,{data}"></audio></label>')
            groups.append(f'<section><h2>{html.escape(title)}</h2><div>{"".join(cards)}</div></section>')
        intro = """<!DOCTYPE html><html lang="zh-CN"><meta charset=utf-8><meta name=viewport content="width=device-width,initial-scale=1">
<title>Apex 2.9 · 音效试听</title><style>*{box-sizing:border-box}body{background:#13191c;color:#f3f5eb;font:16px system-ui,sans-serif;margin:0}main{max-width:960px;margin:auto;padding:32px 18px}h1{margin:0;font-size:32px}h2{margin:26px 0 10px;font-size:19px}p,small{color:#bdc9c7}section div{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,240px),1fr));gap:8px}label{padding:12px;background:#222c2e;border-radius:8px;color:#c7f690}audio{display:block;width:100%;height:36px;margin-top:9px}small{float:right}</style>
<main><h1>Apex 2.9 · 音效试听</h1><p>直接播放模组里的声音。每项选取一个变体；游戏里根据动作播放。</p>"""
        a.audition.write_text(intro + "".join(groups) + '</main><script>document.addEventListener("play",e=>{document.querySelectorAll("audio").forEach(a=>{if(a!==e.target)a.pause()})},true)</script></html>', encoding="utf8")
        print(f"Validated {len(takes)} events; decoded {len(decoded)} new or replaced recordings.")


if __name__ == "__main__":
    main()

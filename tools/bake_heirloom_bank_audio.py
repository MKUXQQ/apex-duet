"""Build first-person Grand Slam and Serpent's Sting cues from the local Apex audio bank."""
import argparse
import csv
from fractions import Fraction
import json
from pathlib import Path
import re
import shutil
import subprocess
import sys

import av
import numpy as np
try:
    import soundfile as sf
except ImportError:
    sys.path.append("D:/ApexEventResearch/pydeps")
    import soundfile as sf

ROOT = Path(__file__).resolve().parents[2]
WORK = ROOT / "CAR-Checks/heirloom-motion/fx29"
TOOL = ROOT / "CAR-Checks/octane/tools/rsx_2.4.1"
ASSETS = ROOT / "fabric-26.3/src/main/resources/assets/apexduet"
BANK = Path("D:/steam/steamapps/common/Apex Legends/audio/ship/general.mbnk")
RATE = 48000
BAT = "Bat_Generic_Mvmt_"
HIT = "Bat_Heirloom_Mvmt_Melee_"
GB = "Bat_Gameplay_Mvmt_Melee_"
BLADE = "DualKatanas_Mvmt_Blade_"
FOLEY = "DualKatanas_Mvmt_Inspect_"


def tempo(data, speed):
    """Fit a retail take to a retimed animation without transposing the metal."""
    if abs(speed - 1) < .005:
        return data
    frame = av.AudioFrame.from_ndarray(data[None, :].astype("float32"), format="flt", layout="mono")
    frame.sample_rate = RATE
    frame.pts, frame.time_base = 0, Fraction(1,RATE)
    g=av.filter.Graph()
    src=g.add_abuffer(sample_rate=RATE,format="flt",layout="mono",time_base=frame.time_base)
    g.link_nodes(src,g.add("atempo",str(speed)),g.add("abuffersink"))
    g.configure()
    g.push(frame)
    g.push(None)
    frames=[]
    try:
        while True:
            frames.append(g.pull().to_ndarray().flatten())
    except av.error.EOFError:
        pass
    return np.concatenate(frames)


def cues():
    defs={}
    def add(name, duration, source, *, speed=1., offset=0., start=0.):
        defs[name]=(duration, [(source,1.)] if isinstance(source,str) else source, speed, offset, start)
    def series(root,names,times,native=None):
        for i,(name,t) in enumerate(zip(names,times,strict=True)):
            add(root+str(i), t, name, speed=native[i]/t if native is not None else 1.)
    series("bat_draw_", [BAT+"Draw"+s for s in ("_First","","_Arm_Roll","_SpinPoint","_Spin_Catch","_Yeehaw",
           "_Sprint_Ben","_Sprint_Doubletap","_Sprint_RoundTheWorld","_Sprint_Charge","_Sprint_Base")],
           [3,1,2,37/30,2,2,1,49/30,1.6,58/30,20/30])
    series("bat_attack_",[HIT+"Idle_Swing_Right",HIT+"Idle_Swing_Left",HIT+"Idle_Bunt",HIT+"Idle_Bonk",
           GB+"Idle_Swing_Right_GB","Bat_Heirloom_Melee_Crouch",HIT+"Sprinting_SwingRightHold",
           GB+"Idle_Swing_Left_GB",HIT+"Sprinting","Bat_Heirloom_Melee_Sliding",HIT+"Jump",HIT+"Door_Hammer"],
           [25/30]*7+[20/30,25/30,25/30,22/30,35/30])
    add("bat_look",380/30,BAT+"Inspect_Test")
    add("bat_can",7.60,BAT+"Inspect_Juggle")
    add("bat_flyer",278/30,[(BAT+"Inspect_Drone_Drone",.74),(BAT+"Inspect_Drone_PlayerShotsImpsSwings",1.)])
    add("bat_refuel",18.,BAT+"Inspect_Battery")
    add("bat_cards",524/30,BAT+"Inspect_Crouch_TCG")
    # Both body rigs play the same drone action, so both share the two drone stems.
    series("blade_draw_",[BLADE+s for s in ("DrawFirst","Draw_01_Sophie","Draw_FingerSpin","Draw_4_Melissa",
           "Draw_DoubleFlip","Draw_Sprint_Scrape","Draw_03_Sophie","Draw_Sprint_SpinToss","Draw_Sprint_Spin")],
           [3.03,1.13,.92,1.27,1.18,.81,1.01,1.25,1.28],[2.7,29/30,26/30,1.5,1.3,11/7,.8,26/30,28/30])
    series("blade_attack_",[BLADE+"Melee_"+s for s in ("Idle_1","Idle_2","Idle_3","Finisher_DualThrust",
           "Finisher_Sushi","Crouch","Sprint_1","Sprint_2")]+["Pilot_Mvmt_Melee_AirKick","mvmt_human_1p_meleekick"],
           [1.12,1.21,1.15,1.24,1.11,1.17,1.06,1.17,1.13,1.07],[.8,25/30,25/30,25/30,25/30,.8,.8,.8,22/30,1.2])
    def layers(action, foley):
        return [(BLADE+"Inspect_"+action,1.), (FOLEY+foley+"_Foley_Human",.65)]
    add("blade_look",11.05,layers("Basic","Basic"),speed=11/11.05)
    ben=layers("02_Ben","Ben")
    ratio=(395/30)/13.05
    add("blade_trial",13.05,ben,speed=ratio)
    add("blade_toast",9.53,layers("Bottle","Bottle"))
    add("blade_food",2.16,layers("Crouch_Sushi","Sushi"))
    add("blade_cross_pass",2.82,ben,start=5.60*ratio,speed=ratio)
    add("blade_high_catch",2.54,ben,start=10.38*ratio,speed=ratio)
    # Standalone short flourishes use matching production spin stems with their attack
    # onsets shifted to the active spin window in Motion.bladePose().
    add("blade_low_spin",1.15,BLADE+"Draw_DoubleFlip",offset=.09)
    add("blade_run_spin",1.12,BLADE+"Draw_Sprint_Spin",offset=.07)
    add("blade_palm_spin",1.46,BLADE+"Draw_FingerSpin",offset=.16)
    for i,bs,ds in [
        ("stand_run","Idle_To_Sprint","Idle_To_Sprint"), ("stand_low","Idle_To_Crouch","Crouch_Lower"),
        ("low_run","Crouch_to_Sprint","Crouch_To_Sprint"), ("low_stand","Crouch_to_Idle","Crouch_To_Idle"),
        ("run_low","Sprintslide","Crouch_Lower"), ("run_stand","Sprint_to_Idle","IdleRaise")]:
        add("bat_"+i,.68,BAT+bs)
        add("blade_"+i,.68,BLADE+ds)
    return defs


def bake(export=False):
    defs=cues()
    with (TOOL/"general-mbnk-list2.csv").open(encoding="utf-8") as f:
        idx={row["asset_name"]:row for row in csv.DictReader(f)
             if row["type"]=="asrc" and row["file_name"]=="general_stream.mstr"}
    def resolve(p):
        expr=re.compile(re.escape(p)+r"_(?:1[pP]_)?(?:2ch_)?[vV]\d+_01",re.I)
        candidates=[key for key in idx if key.lower().startswith(p.lower()+"_") and expr.fullmatch(key)]
        assert len(candidates)==1,(p,candidates)
        return candidates[0]
    names={key:resolve(key) for _,layers,_,_,_ in defs.values() for key,_ in layers}
    if export:
        WORK.mkdir(parents=True,exist_ok=True)
        with (WORK/"heirloom-bake-export.log").open("wb") as log:
            subprocess.run([str(TOOL/"rsx_nogui.exe"),"-nogui","-export","--exporttypes","asrc","--exportfilter",
                ",".join(sorted(set(names.values()))),"--exportdir",str(WORK),str(BANK)],cwd=WORK,stdout=log,stderr=subprocess.STDOUT,check=True)
    dest=ASSETS/"sounds/heirloom"
    manifest={}
    for name,(duration,layers,speed,offset,start) in defs.items():
        all_audio=[]
        for source,gain in layers:
            data,sr=sf.read(WORK/"audio"/(names[source]+".wav"),always_2d=True,dtype="float32")
            assert data.shape[1] in (1,2)
            mono=data.mean(1)
            if sr!=RATE:
                frame=av.AudioFrame.from_ndarray(mono[None,:],format="flt",layout="mono")
                frame.sample_rate=sr
                resampler=av.AudioResampler(format="flt",layout="mono",rate=RATE)
                mono=np.concatenate([f.to_ndarray().ravel() for f in resampler.resample(frame)+resampler.resample(None)])
            all_audio.append(mono*gain)
        mix=np.zeros(max(map(len,all_audio)),dtype="float32")
        for data in all_audio:
            mix[:len(data)]+=data
        # Original timed performance for the visible portion; retain naturally shorter tails.
        src_start=round(start*RATE)
        part=tempo(mix[src_start:src_start+round((duration-offset)*RATE*speed)],speed)
        part=part[:round((duration-offset)*RATE)]
        part[:96]*=np.linspace(0,1,96)
        n=min(len(part)//2,round(RATE*(.03 if duration<2 else .08)))
        part[-n:]*=np.linspace(1,0,n)
        # Modest crest control keeps quiet foley in proportion to stronger metal accents.
        gain=np.clip(.81/np.max(np.abs(part)),.50,2.40)
        part*=gain
        out=np.pad(part,(round(offset*RATE),0))
        target=dest/(name+".ogg")
        # The Windows libsndfile Vorbis encoder allocates a single input block
        # on the stack. Feed bounded blocks even for a 20-second inspection.
        with sf.SoundFile(target,"w",samplerate=RATE,channels=1,format="OGG",subtype="VORBIS") as stream:
            for at in range(0,len(out),8192):
                stream.write(out[at:at+8192])
        decoded,sr=sf.read(target,always_2d=True)
        peak=float(np.abs(decoded).max())
        assert sr==RATE and decoded.shape==(len(out),1) and .035<peak<1.03,(name,peak)
        manifest[name]={"layers":[dict(**idx[names[key]],gain=weight) for key,weight in layers],
            "source_start_s":round(start,5),"cue_delay_s":offset,"tempo":round(speed,5),
            "duration_s":round(len(out)/RATE,5),"decoded_peak":round(peak,5)}
    (WORK/"heirloom-bank-manifest.json").write_text(json.dumps(manifest,ensure_ascii=False,indent=2)+"\n",encoding="utf-8")
    events={"heirloom."+key:{"sounds":["apexduet:heirloom/"+key]} for key in defs}
    (ROOT/"fabric-26.3/tools/heirloom_sounds.json").write_text(json.dumps(events,indent=2)+"\n",encoding="utf-8")
    registry=ASSETS/"sounds.json"
    original=registry.read_text(encoding="utf-8")
    # Preserve concurrent edits and formatting of unrelated registrations.
    others={k:v for k,v in json.loads(original).items()
            if not k.startswith("heirloom.") or k.startswith("heirloom.blade_retail_")}
    merged=others|events
    compact=lambda value:json.dumps(value,ensure_ascii=False,separators=(",",":"))
    body="{\n"+",\n".join("  "+json.dumps(k)+": "+compact(v) for k,v in merged.items())+"\n}\n"
    registry.write_text(body,encoding="utf-8")
    # Preserve superseded model-only video cues as development material, outside the JAR.
    for legacy in ("bat_spin_a","bat_spin_b","bat_slide_grip","bat_turn","bat_catch","bat_tap"):
        file=dest/(legacy+".ogg")
        if file.is_file():
            history=WORK/"legacy_video";history.mkdir(exist_ok=True)
            shutil.copy2(file,history/file.name)
            file.unlink()
    assert set(defs)=={p.stem for p in dest.glob("*.ogg")}
    print(f"{len(manifest)} cues, {len(set(names.values()))} retail sources; decoded mono Vorbis at {RATE} Hz.")


if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--export",action="store_true",help="Extract named sources before encoding.")
    bake(p.parse_args().export)

"""Encode complete, isolated HookSword weapon WAVs from the installed Apex bank.

The official general.mbnk v50 source selectors were read directly. Source
identity is selected by the native weapon event and reference-video band-energy
matching. No video audio, Foley, voice, ambience, shield or other weapon asset
is encoded. Sources retain original speed and complete length. Native R regrip
legs have their own Crouch_To_Idle and Idle_To_Crouch sources; the old spin
event remains only as a labelled legacy Idle_To_Sprint fallback.
"""

import argparse
import hashlib
import json
from pathlib import Path
import struct

import numpy as np

from extract_dorsal_audio import (RATE, run_audio, prepare, decode_saved,
                                  ogg_samples, timing_check, levels)


# (complete WAV basename, native event, video-matched source start, pose t0).
# Native event identity does not establish a native animation notification time.
SOURCES = {
    'draw_0': ('Hooksword_Mvmt_Draw_FirstDraw_Blade_2ch_v1_01', 'Draw_FirstDraw',39.96,40.10),
    'draw_1': ('Hooksword_Mvmt_Draw_LeftHook_Blade_2ch_v1_03', 'Draw_LeftHook',43.74,43.65),
    'draw_2': ('Hooksword_Mvmt_Draw_Basic01_Blade_2ch_v1_01', 'Draw_Basic',46.49,46.65),
    'draw_3': ('Hooksword_Mvmt_Draw_Gui_Blade_2ch_v1_01', 'Draw_Gui',48.96,48.95),
    'draw_4': ('Hooksword_Mvmt_Draw_GuardFlip_Blade_2ch_v1_01', 'Draw_GuardFlip',51.72,51.90),
    'draw_5': ('Hooksword_Mvmt_Draw_SideSpin_Blade_2ch_v1_02', 'Draw_SideSpin',54.44,54.25),
    'draw_6': ('Hooksword_Mvmt_Draw_SwingUp_Blade_2ch_v1_03', 'Draw_Swingup',57.22,57.10),
    # The native Sprinting_VerticalSwing selector really selects Basic01.
    'draw_7': ('Hooksword_Mvmt_Draw_Basic01_Blade_2ch_v1_03', 'Draw_Sprinting_VerticalSwing',60.27,60.30),
    'draw_8': ('Hooksword_Mvmt_Draw_Sprinting_Unsheash_Blade_2ch_v1_01', 'Draw_Sprinting_Unsheath',64.08,64.10),
    'inspect_0': ('Hooksword_Mvmt_Inspect_CheckItOut_BladesSFXs_2ch_v1_01', 'Inspect_CheckItOut',103.50,103.55),
    'inspect_1': ('Hooksword_Mvmt_Inspect_Blade_BladesSFXs_2ch_v1_01', 'Inspect_Blade',116.48,116.75),
    'inspect_2': ('Hooksword_Mvmt_Inspect_CellSplit_BladesSFXs_2ch_v1_01', 'Inspect_CellSplit',129.22,129.50),
    'inspect_3': ('Hooksword_Mvmt_Inspect_Bounty_BladesSFXs_2ch_v1_01', 'Inspect_Bounty',140.58,140.80),
    'swing0': ('Hooksword_Melee_Idle_UpLeftSlash_2ch_v1_04', 'Melee_Idle_UpleftSlash',67.55,67.35),
    'swing1': ('Hooksword_Melee_Idle_UpRightSlash_2ch_v1_04', 'Melee_Idle_UprightSlash',70.23,70.05),
    'swing2': ('Hooksword_Melee_Idle_SideSlash_2ch_v1_02', 'Melee_Idle_Sideslash',73.17,72.85),
    'swing3': ('Hooksword_Melee_Crouch_01_2ch_v1_04', 'Melee_Crouch01',75.95,75.65),
    'swing4': ('Hooksword_Melee_Crouch_02_2ch_v1_04', 'Melee_Crouch02',78.63,78.35),
    'swing5': ('Hooksword_Melee_Crouch_Hookrake_2ch_v1_03', 'Melee_Crouch_Hookrake',81.09,80.95),
    # Native Sprinting01 selects Jump; Sliding selects SideSlash.
    'swing6': ('Hooksword_Melee_Jump_2ch_v1_04', 'Melee_Sprinting01',84.27,84.05),
    'swing7': ('Hooksword_Melee_Sprinting_02_2ch_v1_03', 'Melee_Sprinting02',87.46,87.25),
    'swing8': ('Hooksword_Melee_Idle_SideSlash_2ch_v1_04', 'Melee_Sliding',90.87,90.65),
    'swing9': ('Hooksword_Melee_Jump_2ch_v1_03', 'Melee_Jump',94.11,93.75),
    'swing10': ('Hooksword_Melee_Door_01_2ch_v1_01', 'Melee_Door',100.43,100.15),
    'spin': ('Hooksword_Mvmt_Idle_To_Sprint_Blade_2ch_v1_02', 'Idle_To_Sprint',31.15,31.10),
    'sheathe': ('Hooksword_Mvmt_Holster01_Blade_2ch_v1_01', 'Holster_01',None,None),
    'regrip_0': ('Hooksword_Mvmt_Crouch_To_Idle_Blade_2ch_v1_01', 'Crouch_To_Idle',None,None),
    'regrip_1': ('Hooksword_Mvmt_Idle_To_Crouch_Blade_2ch_v1_01', 'Idle_To_Crouch',None,None),
}
REGRIP_LEG_SECONDS = {'regrip_0': 23/30, 'regrip_1': 27/30}


def read_source(path):
    raw=path.read_bytes()
    if raw[:4]!=b'RIFF' or raw[8:12]!=b'WAVE':
        raise ValueError(f'Invalid official WAV: {path}')
    pos=12;fmt=None;data=None
    while pos+8<=len(raw):
        tag=raw[pos:pos+4];size=struct.unpack_from('<I',raw,pos+4)[0]
        body=raw[pos+8:pos+8+size]
        if tag==b'fmt ':fmt=struct.unpack_from('<HHIIHH',body)
        if tag==b'data':data=body
        pos+=8+size+(size&1)
    if fmt is None or data is None:
        raise ValueError(f'Missing WAV chunks: {path}')
    encoding,channels,rate,_,_,bits=fmt
    if (encoding,channels,rate,bits)!=(3,2,RATE,32):
        raise ValueError(f'Unexpected native source format: {path}: {fmt}')
    stereo=np.frombuffer(data,dtype='<f4').reshape(-1,channels)
    if not len(stereo) or not np.isfinite(stereo).all():
        raise ValueError(f'Invalid native source samples: {path}')
    return stereo.mean(axis=1)


def main():
    root=Path(__file__).resolve().parents[1]
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--ffmpeg',type=Path,required=True)
    parser.add_argument('--bank-source-dir',type=Path,default=root/'_work/serpent-audio-rebuild/official-bank-export/audio')
    parser.add_argument('--only',nargs='+',choices=SOURCES,help='Encode only these events; leave all other products untouched')
    args=parser.parse_args()
    if not args.ffmpeg.is_file():parser.error('FFmpeg does not exist')
    work=root/'_work/serpent-audio-rebuild';work.mkdir(parents=True,exist_ok=True)
    native=json.loads((work/'native-event-selectors.json').read_text('utf-8'))
    selector={event['name']:event['sources'] for event in native}
    match_path=work/'reference-source-match.json'
    matches={row['event']:row['matches'] for row in json.loads(match_path.read_text('utf-8'))}
    dest=root/'src/main/resources/assets/apexduet/sounds/serpent_sting'
    dest.mkdir(parents=True,exist_ok=True)
    report=[]
    selected=SOURCES if args.only is None else {name:SOURCES[name] for name in dict.fromkeys(args.only)}
    for name,(source,event,source_start,pose_start) in selected.items():
        native_event=f'HookSword_Mvmt_{event}_1p'
        if source not in selector[native_event]:
            raise ValueError(f'Source not selected by official event: {name}')
        if any(token in source.lower() for token in ('foley','hunted','3p')):
            raise ValueError(f'Forbidden non-weapon source: {name}')
        source_path=args.bank_source_dir/f'{source}.wav'
        raw=read_source(source_path);samples,processing=prepare(raw)
        path=dest/f'{name}.ogg'
        run_audio(args.ffmpeg,'-y','-f','f32le','-ar',str(RATE),'-ac','1','-i','pipe:0',
                  '-c:a','libvorbis','-q:a','5','-map_metadata','-1',str(path),
                  data=samples.astype('<f4').tobytes())
        rate,channels,saved=decode_saved(args.ffmpeg,path)
        frames=ogg_samples(path);extra=len(saved)-len(samples)
        # FFmpeg may expose its final Vorbis overlap block after the exact OGG
        # end granule. Permit only one PCM16 quantization step there.
        postgranule_peak=float(np.max(np.abs(saved[len(samples):]))) if extra>0 else 0.
        codec_padding=0<extra<=2048 and postgranule_peak<=1/32768
        if (rate!=RATE or channels!=1 or not np.isfinite(saved).all()
                or abs(frames-len(raw))>1
                or not (-129<=extra<=0 or codec_padding)
                or float(np.max(np.abs(saved)))>=.99):
            raise ValueError(f'Saved OGG validation failed: {name}')
        match=next((row for row in matches.get(name,[]) if row['source']==source+'.wav'),None)
        signed=None if source_start is None else round(source_start-pose_start,3)
        # Suggested scheduling is a video-derived integration choice, not notify proof.
        delay=0 if signed is None else max(0,signed)
        report.append(dict(event='serpent.'+name,source_asset=source+'.wav',
            source_sha256=hashlib.sha256(source_path.read_bytes()).hexdigest(),
            native_selector=native_event,native_source_membership_verified=True,
            source_frames=len(raw),duration_seconds=frames/RATE,complete_source=True,
            decoded_frames=len(saved),decoded_rate=rate,decoded_channels=channels,
            decoder_postgranule_frames=max(0,extra),decoder_postgranule_peak=postgranule_peak,
            output_sha256=hashlib.sha256(path.read_bytes()).hexdigest(),
            output_peak=float(np.max(np.abs(saved))),processing=processing,
            timing=timing_check(samples,saved),levels=levels(saved),
            reference_source_start=source_start,reference_motion_start=pose_start,
            signed_reference_offset_seconds=signed,suggested_nonnegative_delay_seconds=delay,
            reference_match=match,native_animation_notify_seconds=None,
            animation_leg_duration_seconds=REGRIP_LEG_SECONDS.get(name),
            confidence=('fallback_not_dedicated_R' if name=='spin' else
                        'native_regrip_selector_original_speed_complete_source' if name in REGRIP_LEG_SECONDS else
                        'native_event_family_take_and_delay_uncertain' if name.startswith('swing') or name=='sheathe' else
                        'native_event_family_with_strong_reference_match'))
        )
        print(f'{name}: {frames/RATE:.6f}s, peak={np.max(np.abs(saved)):.4f}, delay={delay:.3f}')
    sounds_path=root/'src/main/resources/assets/apexduet/sounds.json'
    old=json.loads(sounds_path.read_text('utf-8'))
    selected_events={'serpent.'+name for name in selected}
    before={key:value for key,value in old.items() if key not in selected_events}
    (work/'non-serpent-events-before.json').write_text(json.dumps(before,ensure_ascii=False,indent=2)+'\n','utf-8')
    for name in selected:
        old['serpent.'+name]={'sounds':[f'apexduet:serpent_sting/{name}']}
    sounds_path.write_text(json.dumps(old,ensure_ascii=False,indent=2)+'\n','utf-8')
    saved_events=json.loads(sounds_path.read_text('utf-8'))
    if {key:value for key,value in saved_events.items() if key not in selected_events}!=before:
        raise ValueError('Unrelated sounds.json events changed')
    validation_path=work/'audio-validation.json'
    if args.only and validation_path.is_file():
        previous=json.loads(validation_path.read_text('utf-8')).get('clips',[])
        report=[row for row in previous if row['event'] not in selected_events]+report
    (work/'audio-validation.json').write_text(json.dumps(dict(
        source_kind='Isolated official local installed game weapon WAVs, not video mixes',
        installed_bank='D:/steam/steamapps/common/Apex Legends/audio/ship/general.mbnk',
        bank_version=50,decoder='reSource Xtractor 2.4.1 headless; game not started',
        source_selectors_read_from_native_bank=True,video_audio_used_in_products=False,
        speed_change=False,concatenation=False,cut_or_pad_source=False,positive_gain=False,
        unrelated_sound_events_unchanged=True,event_count=len(report),clips=report,
        limitations=[
            'Native event selector proves source membership, not rseq notification timing.',
            'Attack take and delay are uncertain against noisy video; bank family mapping takes precedence.',
            'Legacy spin is an unused Idle_To_Sprint fallback; native R uses the two verified regrip event families.',
            'Regrip source length is retained exactly and need not equal the animation leg duration; no padding, crop, or retiming is applied.',
            'Negative video offsets are reported but not achieved by truncating or seeking sources.',
            'Complete inspect source length exceeds some visible motion windows; do not time-stretch or crop it.',
            'No subjective audition or game-client playback verification was performed.'
        ]),ensure_ascii=False,indent=2)+'\n','utf-8')
    print(f'PASS: {len(selected)} selected complete official source OGGs saved and decoded; unrelated events unchanged')


if __name__=='__main__':main()

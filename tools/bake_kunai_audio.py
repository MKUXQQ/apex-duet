"""Encode complete classic Kunai bank sources and emit stateless audio cues.

Only stereo-to-mono averaging and one shared attenuation are applied. Native
bank selectors establish source membership/layers, not animation notifications.
The frNN timings below remain filename-derived candidates at 30fps. No audio
is cropped, concatenated, faded, normalized per take, or stretched to a clip.
"""

import argparse
import hashlib
import json
from pathlib import Path
import re
import struct
import subprocess

import numpy as np


RATE = 48000
GAIN = .45
ROOT = Path(__file__).resolve().parents[1]
WORK = ROOT / '_work/kunai-audio-2.48-worker3'
DEST = ROOT / 'src/main/resources/assets/apexduet/sounds/kunai'
JAVA = ROOT / 'src/client/java/dev/apexduet/client/KunaiAudio.java'

# This is a clip-family association, not a recovered animation-notify table.
CLIPS = {
    'drawfirst': ('drawfirst', 'Wraith_Mvmt_Kunai_FirstDraw'),
    'regrip_to_crouch': ('regrip_to_crouch', 'Wraith_Mvmt_Kunai_Grip_Standard2Reverse'),
    'regrip_to_idle': ('regrip_to_idle', 'Wraith_Mvmt_Kunai_Grip_Reverse2Standard'),
    'idle': ('idle', 'Wraith_Kunai_IdleSparks_1P'),
    'melee_idle_swipe': ('melee_idle_swipe', 'Wraith_Mvmt_Melee_Kunai_Swipe_1P'),
    'melee_idle': ('melee_idle', 'Wraith_Mvmt_Melee_Kunai_Stab_1P'),
}
FAMILIES = {
    'draw_asl': 'Draw_ASL_',
    'draw_braceScrape': 'Draw_BraceScrape',
    'draw_pinkySpin': 'Draw_PinkySpin',
    'draw_slamDown': 'Draw_SlamDown_',
    'drawsprint_voidwalker': 'DrawSprint_',
    'inspect': 'Inspect_Basic_',
    'inspect_file': 'Inspect_File_',
    'inspect_fly': 'Inspect_Fly_',
    'inspect_insignia': 'Inspect_Insignia_',
    'inspect_portal': 'Inspect_PortalCatch_',
    'inspect_sweaty': 'Inspect_Sweaty_',
}
UNMAPPED = {
    'draw': 'No dedicated verified classic draw selector/notify; no unrelated fallback.',
    'draw_sprinting': 'No dedicated verified selector; original motion is 32fps, not assumed 30fps.',
    'drawsprint_twirl': 'No dedicated verified selector/notify; no invented spin source.',
    'melee_crouch': 'CAST contains no sound notify; Stab/Swipe choice not confirmed.',
    'melee_sprinting': 'CAST contains no sound notify; Stab/Swipe choice not confirmed.',
    'melee_sliding': 'CAST contains no sound notify; Stab/Swipe choice not confirmed.',
    'melee_jump': 'CAST contains no sound notify; weapon sound vs kick not confirmed.',
    'melee_jump_airsprint': 'CAST contains no sound notify; weapon sound vs kick not confirmed.',
    'melee_doorKick': 'No Kunai sound substituted for unconfirmed kick event.',
}


def audio(ffmpeg, *args, data=None):
    return subprocess.run([str(ffmpeg), '-nostdin', '-v', 'error', *args], input=data,
                          stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=True).stdout


def decode_saved(args, path):
    # Use the existing Minecraft STB library: FFmpeg's raw Vorbis decoder can
    # expose overlap samples outside the final granule for short source clips.
    result = subprocess.run(
        [str(args.java), '--enable-native-access=ALL-UNNAMED',
         '--sun-misc-unsafe-memory-access=allow', '-cp', args.stb_classpath,
         'StbDecode', str(path), '-'],
        stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=True)
    info = json.loads(result.stderr.decode('utf-8').strip().splitlines()[-1])
    samples = np.frombuffer(result.stdout, dtype='<f4')
    return info, samples


def read_source(path):
    raw = path.read_bytes()
    if raw[:4] != b'RIFF' or raw[8:12] != b'WAVE':
        raise ValueError(f'Not a native WAV: {path}')
    pos, fmt, pcm = 12, None, None
    while pos+8 <= len(raw):
        tag, size = raw[pos:pos+4], struct.unpack_from('<I', raw, pos+4)[0]
        body = raw[pos+8:pos+8+size]
        if tag == b'fmt ': fmt = struct.unpack_from('<HHIIHH', body)
        if tag == b'data': pcm = body
        pos += 8+size+(size & 1)
    if fmt is None or pcm is None or (fmt[0], fmt[1], fmt[2], fmt[5]) != (3, 2, RATE, 32):
        raise ValueError(f'Unexpected native format: {path}: {fmt}')
    stereo = np.frombuffer(pcm, dtype='<f4').reshape(-1, 2)
    if not len(stereo) or not np.isfinite(stereo).all():
        raise ValueError(f'Invalid source samples: {path}')
    return stereo.mean(axis=1, dtype=np.float32)


def ogg_info(path):
    raw = path.read_bytes()
    pos, packet, first, last = 0, bytearray(), None, 0
    while pos < len(raw):
        if raw[pos:pos+4] != b'OggS': raise ValueError(f'Invalid OGG: {path}')
        count = raw[pos+26]
        laces = raw[pos+27:pos+27+count]
        body = pos+27+count
        for length in laces:
            packet.extend(raw[body:body+length]);body += length
            if length < 255:
                if first is None: first = bytes(packet)
                packet.clear()
        granule = int.from_bytes(raw[pos+6:pos+14], 'little')
        if granule != (1 << 64)-1: last = granule
        pos = body
    if first is None or first[:7] != b'\x01vorbis': raise ValueError(path)
    return struct.unpack_from('<I', first, 12)[0], first[11], last


def leaves(node):
    if node['type'] == 0:
        return [node['source']] if node.get('source') else []
    return [source for child in node.get('children', []) for source in leaves(child)]


def event_key(native):
    if native == 'Wraith_Kunai_IdleSparks_1P': return 'kunai.idle_sparks'
    if native == 'Wraith_Mvmt_Melee_Kunai_Stab_1P': return 'kunai.melee_stab'
    if native == 'Wraith_Mvmt_Melee_Kunai_Swipe_1P': return 'kunai.melee_swipe'
    return 'kunai.' + native.removeprefix('Wraith_Mvmt_Kunai_').lower()


def groups(mapping, native):
    result = {}
    for event in native:
        if event['name'] not in mapping['events']: continue
        allowed = set(mapping['events'][event['name']])
        roots = []
        for action in event['actions']:
            for root in action.get('declared_selector_forest', []):
                selected = [name for name in leaves(root) if name in allowed]
                if selected:
                    roots.append((root, selected))
        assert set(name for _, selected in roots for name in selected) == allowed, event['name']
        output = []
        for i, (root, selected) in enumerate(roots):
            kinds = {('foley' if '_FOLEY_' in name else 'sfx' if '_SFX_' in name else 'source') for name in selected}
            if len(roots) == 1:
                suffix = ''
            elif all('ImpactLayer' in name for name in selected):
                suffix = '.impact'
            elif all('GhostBG' in name for name in selected):
                suffix = '.background'
            elif len(kinds) == 1 and 'source' not in kinds:
                suffix = '.' + next(iter(kinds))
            else:
                suffix = '.layer' + str(i+1)
            product = event_key(event['name'])+suffix
            assert product not in {row['event'] for row in output}, product
            frames = {int(value) for name in selected for value in re.findall(r'_fr(\d+)', name, re.I)}
            frame = next(iter(frames)) if len(frames) == 1 else None
            output.append(dict(event=product, native_event=event['name'], sources=selected,
                               selector_type=root['type'], weights=[child['weight'] for child in root.get('children', [])],
                               candidate_frame=frame,
                               seconds=None if frame is None else frame/30,
                               timing_basis='source_filename_fr_at_30fps_candidate' if frame is not None else 'unconfirmed',
                               native_notify_verified=False))
        event_frames = {row['candidate_frame'] for row in output if row['candidate_frame'] is not None}
        if len(event_frames) == 1:
            frame = next(iter(event_frames))
            for row in output:
                if row['seconds'] is None:
                    row.update(candidate_frame=frame, seconds=frame/30,
                               timing_basis='shared_native_event_layer_filename_frame_candidate')
        result[event['name']] = output
    return result


def cues_and_java(grouped):
    cues = {}
    for clip, (_, native) in CLIPS.items():
        rows = [dict(row) for row in grouped[native]]
        for row in rows:
            row.update(seconds=0., timing_basis='clip_family_start_candidate_not_native_notify')
        cues[clip] = rows
    for clip, family in FAMILIES.items():
        rows = [dict(row) for native, entries in grouped.items() if family in native for row in entries]
        # Ambient/open/fade selector names do not prove an animation time.
        cues[clip] = sorted([row for row in rows if row['seconds'] is not None],
                            key=lambda row: (row['seconds'], row['event']))
    # These two CASTs have exactly the same 392 curve properties and duration.
    cues['inspect_generic'] = cues['inspect']
    # Native endpoints establish crouch first, then idle; neither leg is retimed.
    cues['kunai_spin'] = [
        dict(row, seconds=row['seconds'] + offset,
             timing_basis='native_regrip_leg_boundary_clip_start_candidate_not_native_notify')
        for clip, offset in [('regrip_to_crouch', 0.), ('regrip_to_idle', 28/30)]
        for row in cues[clip]
    ]
    assert cues['inspect']
    lines = ['package dev.apexduet.client;', '',
             '/** Stateless complete-source cues. frNN times are candidates, not recovered notifies. */',
             'final class KunaiAudio {',
             '    public record Cue(float seconds, String event) {}',
             '    private static final Cue[] NONE = new Cue[0];', '',
             '    static Cue[] cues(String clipName) {',
             '        if (clipName == null) return NONE;',
             '        return switch (clipName) {']
    for clip, rows in cues.items():
        if not rows: continue
        lines.append(f'            case "{clip}" -> new Cue[]{{')
        for i, row in enumerate(rows):
            comma = ',' if i < len(rows)-1 else ''
            lines.append('                new Cue(' + f'{row["seconds"]:.6f}f, "{row["event"]}"){comma}')
        lines.append('            };')
    lines.extend(['            // No guessed sounds for unverified draws or kicks.',
                  '            default -> NONE;', '        };', '    }', '',
                  '    /** First layer only for legacy callers; cues() retains timing and parallel layers. */',
                  '    static String event(String clipName) {',
                  '        Cue[] cues = cues(clipName);',
                  '        return cues.length == 0 ? null : cues[0].event();',
                  '    }', '', '    private KunaiAudio() {}', '}', ''])
    JAVA.write_text('\n'.join(lines), encoding='utf-8')
    return cues


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--ffmpeg', type=Path, required=True)
    parser.add_argument('--java', type=Path, required=True)
    parser.add_argument('--stb-classpath', required=True,
                        help='Compiled WORK/StbDecode and existing LWJGL/STB jars including native jars')
    args = parser.parse_args()
    if not args.ffmpeg.is_file(): parser.error('FFmpeg does not exist')
    if not args.java.is_file(): parser.error('Java does not exist')
    mapping = json.loads((WORK/'mapping.json').read_text(encoding='utf-8'))
    native = json.loads((WORK/'native-selectors.json').read_text(encoding='utf-8'))
    grouped = groups(mapping, native)
    DEST.mkdir(parents=True, exist_ok=True)
    before_sounds = hashlib.sha256((ROOT/'src/main/resources/assets/apexduet/sounds.json').read_bytes()).hexdigest()
    reports = []
    for name, info in mapping['sources'].items():
        source = WORK/info['wav']
        assert hashlib.sha256(source.read_bytes()).hexdigest() == info['sha256'], source
        mono = read_source(source)
        assert len(mono) == info['frames']
        prepared = mono * GAIN
        output = DEST/(name.lower()+'.ogg')
        audio(args.ffmpeg, '-y', '-f', 'f32le', '-ar', str(RATE), '-ac', '1', '-i', 'pipe:0',
              '-c:a', 'libvorbis', '-q:a', '5', '-map_metadata', '-1', str(output),
              data=prepared.astype('<f4').tobytes())
        rate, channels, frames = ogg_info(output)
        decoded, saved = decode_saved(args, output)
        delta = len(saved)-len(prepared)
        peak = float(np.abs(saved).max()) if len(saved) else float('nan')
        if (rate != RATE or channels != 1 or frames != len(prepared) or not np.isfinite(saved).all()
                or not len(saved) or peak >= .99 or delta != 0
                or decoded['rate'] != RATE or decoded['channels'] != 1
                or decoded['declared_frames'] != frames or decoded['decoded_frames'] != frames
                or not decoded['finite'] or decoded['error'] != 0):
            raise ValueError(f'OGG read-back failed: {name}: {rate, channels, frames, len(saved), peak, decoded}')
        count = min(len(prepared), len(saved))
        correlation = float(np.corrcoef(prepared[:count], saved[:count])[0, 1])
        windows = count//960
        expected_envelope = np.sqrt(np.mean(prepared[:windows*960].reshape(-1, 960)**2, axis=1))
        saved_envelope = np.sqrt(np.mean(saved[:windows*960].reshape(-1, 960)**2, axis=1))
        envelope_correlation = float(np.corrcoef(expected_envelope, saved_envelope)[0, 1])
        # Vorbis changes noisy high-frequency phase; onset/decay is checked by energy instead.
        if not np.isfinite(envelope_correlation) or envelope_correlation < .90:
            raise ValueError(f'Saved event envelope changed: {name}: corr={envelope_correlation}')
        reports.append(dict(source=name, source_sha256=info['sha256'], output=output.relative_to(ROOT).as_posix(),
                            output_sha256=hashlib.sha256(output.read_bytes()).hexdigest(),
                            source_frames=len(mono), ogg_end_granule=frames, source_seconds=len(mono)/RATE,
                            decoded_frames=len(saved), decoder_frame_delta=delta, decoder_error=decoded['error'],
                            decoded_rate=rate, decoded_channels=channels, finite=True,
                            uniform_gain=GAIN, decoded_peak=peak, waveform_correlation=correlation,
                            envelope_20ms_correlation=envelope_correlation))
        print(f'{name}: {frames/RATE:.6f}s, peak={peak:.6f}, decodedDelta={delta}', flush=True)
    snippet = {}
    for entries in grouped.values():
        for row in entries:
            snippet[row['event']] = {'sounds': [{'name':'apexduet:kunai/'+name.lower(), 'weight':1}
                                              for name in row['sources']]}
    assert len({path.stem for path in DEST.glob('*.ogg')}) == len(reports) == 67
    snippet_sources = {sound['name'].split('/')[-1] for value in snippet.values() for sound in value['sounds']}
    assert snippet_sources == {name.lower() for name in mapping['sources']}
    cues = cues_and_java(grouped)
    (WORK/'sounds-fragment.json').write_text(json.dumps(snippet, ensure_ascii=False, indent=2)+'\n', encoding='utf-8')
    cue_report = dict(
        clip_cues=cues, event_layers=grouped, unmapped_clips=UNMAPPED,
        alias={'inspect_generic':'inspect; exact CAST curve identity, not a new sound notification'},
        unplaced_events=[row for entries in grouped.values() for row in entries if row['seconds'] is None
                         and 'Inspect_Insignia_W_' in row['native_event']],
        limitations=[
            'All frNN seconds are filename-derived 30fps candidates, not recovered animation notifies or video-verified timings.',
            'Voidwalker Portal_Closes fr83 implies 2.766667s, beyond the exported 2.733333s clip; retained as a candidate without clamping. Controller completion may prevent it firing until timing is confirmed.',
            'clip-start cues for FirstDraw/regrip/basic melee/IdleSparks are family-level integration candidates.',
            'FadesOut random takes and ImpactLayer have separate events; controller route is unresolved, so not automatically co-triggered.',
            'Portal_Open has independent Appears/GhostBG cues at the same candidate native-event start; intra-action delays remain unconfirmed.',
            'Insignia Appears/FadesOut/Shimmer have no confirmed frame and are available in the fragment but not guessed into cues.',
            'Only exact named idle Stab/Swipe candidates are scheduled; no unsupported weapon source is applied to kicks or other attacks.',
            'R native endpoints confirm regrip_to_crouch then regrip_to_idle, each 28/30 seconds. Cues use these leg starts; exact sound notify timing remains unconfirmed.',
            'No subjective audition or game-client sound/timing verification. No other weapon audio changed.',
            'Saved files are decoded to float32 with existing LWJGL STBVorbis; container granule, declared length and actual decoded sample count must all equal the complete source.',
        ])
    (WORK/'cue-mapping.json').write_text(json.dumps(cue_report, ensure_ascii=False, indent=2)+'\n', encoding='utf-8')
    after_sounds = hashlib.sha256((ROOT/'src/main/resources/assets/apexduet/sounds.json').read_bytes()).hexdigest()
    assert before_sounds == after_sounds, 'Global sounds.json changed during bake'
    report = dict(status='PASS',source_count=len(reports),sound_event_count=len(snippet),
                  gain=GAIN,rate=RATE,channels=1,complete_original_speed=True,
                  cropped=False,padded=False,faded=False,mixed_sources=False,normalized_per_source=False,
                  decoder='Existing LWJGL STBVorbis 3.4.3; strict float32 read-back',
                  saved_files_decoded=True,max_decoded_peak=max(r['decoded_peak'] for r in reports),
                  min_waveform_correlation=min(r['waveform_correlation'] for r in reports),
                  min_envelope_20ms_correlation=min(r['envelope_20ms_correlation'] for r in reports),
                  global_sounds_sha256=after_sounds,global_sounds_unchanged=True,
                  clips=reports,limitations=cue_report['limitations'])
    (WORK/'encoding-validation.json').write_text(json.dumps(report, ensure_ascii=False, indent=2)+'\n', encoding='utf-8')
    print(f'PASS: {len(reports)} complete 48k mono OGGs; {len(snippet)} independent events; stateless KunaiAudio saved')


if __name__ == '__main__':
    main()

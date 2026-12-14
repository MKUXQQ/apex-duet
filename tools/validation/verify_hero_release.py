"""Verify the shipped hero meshes, textures, animation provenance and client entry points."""
import argparse
import csv
import hashlib
import json
from pathlib import Path
import re
import struct
import subprocess
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[2]
RESOURCES = ROOT / "src/main/resources"
ASSETS = RESOURCES / "assets/apexduet"
HEROES = {"pathfinder", "mad_maggie", "vantage", "octane"}
ACTIONS = {
    "idle", "walk", "walk_left", "walk_right", "run", "run_left", "run_right",
    "sprint", "sprint_left", "sprint_right", "jump", "land", "crouch", "slide",
    "melee", "ability", "ultimate",
}
PATHFINDER_EXTRA_ACTIONS = {
    "zipline_mount", "zipline_idle", "zipline_mount_vertical", "zipline_idle_vertical", "grapple_idle",
}
TRAVERSAL_ACTIONS = {"zipline_mount", "zipline_idle", "zipline_mount_vertical", "zipline_idle_vertical"}
CARRY_ACTIONS = {f"carry_{kind}_{action}" for kind in ("dual", "bat", "knife")
                 for action in ("idle", "walk", "run", "sprint", "crouch")}
PATHFINDER_GAME_ICONS = {
    "pathfinder_passive", "pathfinder_grapple", "pathfinder_zipline",
    "pathfinder_field_research", "pathfinder_ringmaster", "pathfinder_landing_gear",
    "pathfinder_feeling_zippy",
}


def require(condition, details):
    if not condition:
        raise ValueError(details)


def ogg_info(data, label):
    pos = 0
    packet = bytearray()
    identification = None
    last_granule = 0
    while pos < len(data):
        require(pos + 27 <= len(data) and data[pos:pos + 4] == b"OggS", f"Invalid Ogg page: {label}")
        require(data[pos + 4] == 0, f"Unsupported Ogg page version: {label}")
        count = data[pos + 26]
        table_end = pos + 27 + count
        require(table_end <= len(data), f"Truncated Ogg segment table: {label}")
        body = table_end
        for length in data[pos + 27:table_end]:
            require(body + length <= len(data), f"Truncated Ogg packet: {label}")
            packet.extend(data[body:body + length])
            body += length
            if length < 255:
                if identification is None:
                    identification = bytes(packet)
                packet.clear()
        granule = int.from_bytes(data[pos + 6:pos + 14], "little")
        if granule != (1 << 64) - 1:
            last_granule = granule
        pos = body
    require(identification is not None and identification[:7] == b"\x01vorbis",
            f"Ogg stream has no Vorbis identification header: {label}")
    return {"channels": identification[11], "rate": struct.unpack_from("<I", identification, 12)[0],
            "frames": last_granule}


def verify(jar_path, ffmpeg=None):
    with ZipFile(jar_path) as jar:
        entries = jar.namelist()
        require(len(entries) == len(set(entries)), "Duplicate entries in release")

        def packed(path):
            name = path.relative_to(RESOURCES).as_posix()
            data = jar.read(name)
            require(data == path.read_bytes(), f"Release differs from workspace: {name}")
            return data

        mod = json.loads(jar.read("fabric.mod.json"))
        require(mod["id"] == "apexduet", "Wrong mod")
        mixins = json.loads(packed(RESOURCES / "apexduet.client.mixins.json"))
        require({"config": "apexduet.client.mixins.json", "environment": "client"} in mod["mixins"]
                and "HeroAvatarModel" in mixins["client"], "Hero body mixin is not active in client configuration")
        classes = {"client/HeroAvatarRenderer", "client/HeroAnimationAssets", "client/HeroModelAssets",
                   "client/HeroClient", "client/PathfinderAudioClient", "client/LegendVoiceClient", "client/LegendRosterScreen",
                   "client/HeroSelectScreen", "client/PathfinderCableClient", "client/PathfinderNativeProps",
                   "client/HeirloomThirdPerson", "client/KunaiThirdPerson", "hero/PathfinderAbilities",
                   "hero/HeroModelPreference", "hero/ApexAudio",
                   "hero/ApexCommands"}
        classes.update("client/mixin/" + name for name in mixins["client"])
        for cls in classes:
            name = "dev/apexduet/" + cls + ".class"
            source_set = "client" if cls.startswith("client/") else "main"
            require(jar.read(name) == (ROOT / "build/classes/java" / source_set / name).read_bytes(),
                    f"Class differs from this build: {name}")

        manifest = json.loads(packed(ASSETS / "animations/hero_animation_manifest.json"))
        require(len(manifest["heroes"]) == 4 and {h["hero"] for h in manifest["heroes"]} == HEROES,
                "Incomplete hero roster")
        count = texture_count = 0
        for hero in manifest["heroes"]:
            hero_id = hero["hero"]
            packed(ASSETS / "geometry" / f"hero_{hero_id}.bin")
            textures = list((ASSETS / "textures/hero" / hero_id).rglob("*.png"))
            require(textures, f"No textures for {hero_id}")
            for texture in textures:
                packed(texture)
            texture_count += len(textures)
            clips = hero["clips"]
            expected_actions = ACTIONS | CARRY_ACTIONS | (PATHFINDER_EXTRA_ACTIONS if hero_id == "pathfinder" else TRAVERSAL_ACTIONS)
            require(len(clips) == len(expected_actions) and {c["action"] for c in clips} == expected_actions,
                    f"Incomplete action list for {hero_id}")
            for clip in clips:
                data = packed(ASSETS / clip["asset"])
                require(len(data) == clip["bytes"] and hashlib.sha256(data).hexdigest() == clip["sha256"],
                        f"Manifest digest mismatch: {clip['asset']}")
                count += 1
        for language in ("zh_cn", "en_us"):
            packed(ASSETS / "lang" / (language + ".json"))
        for icon in PATHFINDER_GAME_ICONS:
            packed(ASSETS / "textures/gui" / (icon + ".png"))
        pathfinder_portrait = packed(ASSETS / "textures/gui/pathfinder_portrait.png")
        require(pathfinder_portrait.startswith(b"\x89PNG\r\n\x1a\n"), "Pathfinder EA color portrait is missing or invalid")
        pathfinder_hud_plate = packed(ASSETS / "textures/gui/evo_plate_pathfinder.png")
        require(pathfinder_hud_plate.startswith(b"\x89PNG\r\n\x1a\n"), "Pathfinder-specific HUD plate is missing or invalid")
        voice_manifest = json.loads((ROOT / "tools/pathfinder_voice_manifest.json").read_text(encoding="utf-8"))
        clips = voice_manifest["clips"]
        require(len(clips) == 15, "Pathfinder voice source manifest must contain 15 checked recordings")
        source = voice_manifest["source"]
        require(source["language"] == "zh_cn" and source["language_label"] == "简体中文"
                and source["source_type"] == "official_local_steam_install"
                and source["steam_app_id"] == 1172470 and source["steam_language"] == "schinese",
                "Pathfinder voice provenance must identify the installed Simplified Chinese Apex stream")
        wav_root = Path(source["extractor"]["exported_wav_directory"])
        require(not wav_root.is_absolute() and ".." not in wav_root.parts,
                "Pathfinder source WAV directory must stay within the project")
        expected_stream = Path(source["stream"]).name
        require(expected_stream == "general_mandarin.mstr", "Pathfinder source stream is not the Mandarin MSTR")
        voice_events = json.loads(packed(ASSETS / "sounds.json"))
        for clip in clips:
            output = clip["output"]
            require(clip["source_stream"] == expected_stream
                    and clip["source_asset_type"] == "asrc"
                    and clip["source_file"] == clip["source_asset_name"] + ".wav"
                    and len(clip["source_guid"]) == 16,
                    f"Pathfinder ASRC source path/identity is inconsistent: {output}")
            source_path = ROOT / wav_root / clip["source_file"]
            require(source_path.parent == (ROOT / wav_root).resolve()
                    and source_path.name == clip["source_file"],
                    f"Pathfinder source WAV path escapes or disagrees with the manifest: {output}")
            if source_path.is_file():
                require(source_path.stat().st_size == clip["source_bytes"]
                        and hashlib.sha256(source_path.read_bytes()).hexdigest() == clip["source_sha256"],
                        f"Pathfinder source WAV digest mismatch: {clip['source_file']}")
            require(clip["ogg_file"] == output + ".ogg"
                    and clip["output_rate_hz"] == 48000 and clip["output_channels"] == 1
                    and clip["output_samples"] == clip["source_samples"],
                    f"Pathfinder Vorbis path or length metadata mismatch: {output}")
            resource = packed(ASSETS / "sounds/voice/pathfinder" / clip["ogg_file"])
            require(resource.startswith(b"OggS"), f"Invalid Pathfinder Vorbis container: {output}")
            require(len(resource) == clip["ogg_bytes"]
                    and hashlib.sha256(resource).hexdigest() == clip["ogg_sha256"],
                    f"Pathfinder Ogg size/hash mismatch: {output}")
            category, _, suffix = output.partition("_")
            event = "voice.pathfinder." + ("quip_" + suffix if category == "quip" else category)
            require(event in voice_events, f"Missing Pathfinder sound event: {event}")
            sound_paths = voice_events[event]["sounds"]
            require("apexduet:voice/pathfinder/" + output in sound_paths,
                    f"Pathfinder sound event does not reference {output}")
        sfx_manifest = json.loads((ROOT / "tools/pathfinder_audio_manifest.json").read_text(encoding="utf-8"))
        sfx_events = sfx_manifest["events"]
        sfx_keys = {event["key"] for event in sfx_events}
        audio_source = (ROOT / "src/main/java/dev/apexduet/hero/ApexAudio.java").read_text(encoding="utf-8")
        registered_sfx = set(re.findall(r'"(pathfinder\.(?:grapple|zipline)\.[a-z_]+)"', audio_source))
        require(registered_sfx == sfx_keys, "Pathfinder sound manifest and Java event registration differ")
        sfx_resources = json.loads(packed(ASSETS / "sounds.json"))
        source_root = Path(sfx_manifest["source_root"])
        require(not source_root.is_absolute() and ".." not in source_root.parts,
                "Pathfinder SFX source directory must stay within the project")
        asset_csv = ROOT / "_work/pathfinder-mandarin-audit/mandarin-assets.csv"
        asrc_streams = {}
        native_events = set()
        with asset_csv.open(encoding="utf-8", newline="") as source_index:
            for row in csv.reader(source_index):
                if len(row) < 4:
                    continue
                if row[0] == "asrc":
                    asrc_streams.setdefault(row[3], set()).add(row[2])
                elif row[0] == "aevt":
                    native_events.add(row[3])
        sfx_clip_count = 0
        for event in sfx_events:
            key = event["key"]
            require(event["native_event"] in native_events, f"Unknown Pathfinder native event: {event['native_event']}")
            require(len(event["sources"]) == len(event["outputs"]), f"SFX source/output count differs: {key}")
            source_hashes = event["source_sha256"]
            require(set(source_hashes) == set(event["sources"]), f"SFX source hashes are incomplete: {key}")
            event_data = sfx_resources.get(key)
            require(event_data is not None, f"Missing Pathfinder sound event: {key}")
            referenced = []
            for sound in event_data["sounds"]:
                referenced.append(sound if isinstance(sound, str) else sound["name"])
            expected_refs = ["apexduet:pathfinder/" + Path(output).with_suffix("").as_posix()
                             for output in event["outputs"]]
            require(referenced == expected_refs, f"Pathfinder sound event references differ from manifest: {key}")
            if event.get("stream"):
                require(all(isinstance(sound, dict) and sound.get("stream") is True for sound in event_data["sounds"]),
                        f"Pathfinder stream event is not marked for streaming: {key}")
            for source_name, output in zip(event["sources"], event["outputs"]):
                source_asset = Path(source_name).stem
                require("general_stream.mstr" in asrc_streams.get(source_asset, set()),
                        f"Pathfinder source is not indexed in the official stream: {source_name}")
                source_path = (ROOT / source_root / source_name).resolve()
                require(source_path.parent == (ROOT / source_root).resolve() and source_path.is_file(),
                        f"Pathfinder source WAV is missing or escapes the project: {source_name}")
                require(hashlib.sha256(source_path.read_bytes()).hexdigest() == source_hashes[source_name],
                        f"Pathfinder source WAV digest mismatch: {source_name}")
                output_path = Path(output)
                require(not output_path.is_absolute() and ".." not in output_path.parts and output_path.suffix == ".ogg",
                        f"Invalid Pathfinder Ogg path: {output}")
                resource = packed(ASSETS / "sounds/pathfinder" / output_path)
                info = ogg_info(resource, output)
                require(info["channels"] == sfx_manifest["encoding"]["channels"] and info["frames"] > 0,
                        f"Unreadable Pathfinder Vorbis stream: {output}")
                if ffmpeg is not None:
                    subprocess.run([str(ffmpeg), "-nostdin", "-hide_banner", "-loglevel", "error",
                                    "-i", "pipe:0", "-f", "null", "-"],
                                   input=resource, stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=True)
                sfx_clip_count += 1
        unavailable_hit = sfx_manifest["unavailable"]["pathfinder.grapple.hit"]
        require(unavailable_hit["native_event"] in native_events
                and unavailable_hit["native_event"] not in asrc_streams
                and "pathfinder.grapple.hit" not in registered_sfx
                and "pathfinder.grapple.hit" not in sfx_resources,
                "Grapple hit source is incorrectly represented as an available audio clip")
        retired_custom_assets = {
            "assets/apexduet/geometry/pathfinder_grapple.bin",
            "assets/apexduet/geometry/pathfinder_zipline.bin",
            "assets/apexduet/textures/item/pathfinder_grapple.png",
            "assets/apexduet/textures/item/pathfinder_zipline.png",
            "assets/apexduet/textures/effect/pathfinder_cable.png",
            "assets/apexduet/textures/gui/pathfinder_zipline_mastery.png",
            "assets/apexduet/textures/gui/pathfinder_perk_field_research.png",
            "assets/apexduet/textures/gui/pathfinder_perk_ringmaster.png",
            "assets/apexduet/textures/gui/pathfinder_perk_landing_gear.png",
        }
        require(not (retired_custom_assets & set(entries)), "Retired custom Pathfinder artwork is packaged")
        props = json.loads(packed(ASSETS / "geometry/pathfinder_native_manifest.json"))
        require(len(props["models"]) == 6, "Incomplete native Pathfinder ability props")
        require({c['kind'] for c in props['cables']} == {'zipline', 'grapple'}, "Missing original cable materials")
        for cable in props['cables']:
            require(hashlib.sha256(packed(ASSETS / cable['asset'])).hexdigest() == cable['sha256']
                    and hashlib.sha256((ROOT / cable['source']).read_bytes()).hexdigest() == cable['sha256'],
                    "Original cable albedo changed")
            if cable['kind'] == 'zipline':
                overlay = cable['energized_overlay']
                require(hashlib.sha256(packed(ASSETS / overlay['asset'])).hexdigest() == overlay['sha256'],
                        "Energized Zipline effect is missing or inconsistent")
        for prop in props["models"]:
            data = packed(ASSETS / prop["geometry"])
            require(hashlib.sha256(data).hexdigest() == prop["geometry_sha256"], "Native prop geometry mismatch")
            require(hashlib.sha256((ROOT / prop["source"]).read_bytes()).hexdigest() == prop["source_sha256"],
                    "Native prop source changed")
            for texture in prop["textures"].values():
                packed(ASSETS / texture["path"])
            for clip in prop["clips"]:
                require(hashlib.sha256(packed(ASSETS / clip["asset"])).hexdigest() == clip["sha256"],
                        "Native deployment animation mismatch")
                require(hashlib.sha256((ROOT / clip["source_path"]).read_bytes()).hexdigest() == clip["source_sha256"],
                        "Native ability animation source mismatch")
        print(f"{mod['version']}: matched four hero meshes, {texture_count} textures, {count} animation hashes, "
              f"{len(clips)} Pathfinder voice files, and {sfx_clip_count} official Pathfinder SFX clips")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("jar", type=Path)
    parser.add_argument("--ffmpeg", type=Path)
    arguments = parser.parse_args()
    if arguments.ffmpeg is not None and not arguments.ffmpeg.is_file():
        parser.error(f"FFmpeg does not exist: {arguments.ffmpeg}")
    verify(arguments.jar, arguments.ffmpeg)

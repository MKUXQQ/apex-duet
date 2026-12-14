"""Convert native game CAST props and original deployment curves; no replacement geometry."""
from pathlib import Path
import hashlib
import json
import shutil
import numpy as np
from PIL import Image, ImageOps
import bake_hero_models as meshes
import bake_hero_animations as animations

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "models/source/pathfinder-props-original"
ASSETS = ROOT / "src/main/resources/assets/apexduet"
MODELS = {
    "pathfinder_zipline_stand": "pathfinder_zipline",
    "pathfinder_zipline_gun": "w_pathfinder_zipline",
    "pathfinder_zipline_view": "ptpov_pathfinder_zipline_held",
    "pathfinder_grapple_hook": "pathfinder_grapplehook",
    "pathfinder_grapple_bolt": "projectile_grapple_hook_anchor_bolt",
    "pathfinder_grapple_launcher": "pilot_heavy_pathfinder",
}


def bake_zipline_energized():
    source = ASSETS / 'textures/effect/pathfinder_zipline_cable_col.png'
    target = ASSETS / 'textures/effect/pathfinder_zipline_cable_energized.png'
    with Image.open(source) as original:
        value = ImageOps.grayscale(original)
        blue = Image.merge('RGBA', (value.point(lambda x: round(x * .12)),
                                  value.point(lambda x: round(x * .60)), value, original.convert('RGBA').getchannel('A')))
        blue.save(target)
    return {'asset': target.relative_to(ASSETS).as_posix(),
            'sha256': hashlib.sha256(target.read_bytes()).hexdigest(),
            'derivation': 'Mod energized effect: original cable luminance tinted blue; native base albedo is unchanged'}


def main():
    reports = []
    for model_id, name in MODELS.items():
        launcher = model_id.endswith("launcher")
        source = meshes.find_model(name) if launcher else next(SOURCE.rglob(name + "_LOD0.cast"))
        part_bones = {"def_l_grapplehook_base", "def_l_grapple_teeth_base", "def_l_grapple_top",
                      "def_l_grapple_teeth_top", "def_l_grapple_teeth_bot"} if launcher else None
        report = meshes.pack_hero(model_id, name, source, part_bones)
        report["clips"] = []
        if model_id in {"pathfinder_zipline_stand", "pathfinder_zipline_view", "pathfinder_grapple_launcher"}:
            model = next(n for r in meshes.cast.Cast.load(str(source)).Roots()
                         for n in meshes.walk(r) if isinstance(n, meshes.cast.Model))
            bones = model.Skeleton().Bones()
            bind = {b.Name(): {"index": i, "parent": b.ParentIndex(), "position": b.LocalPosition(),
                              "rotation": b.LocalRotation(), "scale": b.Scale() or (1, 1, 1)}
                    for i, b in enumerate(bones)}
            root = next(b.Name() for b in bones if b.ParentIndex() < 0)
            sequences = ({"idle": "idle", "expand": "prop_pathfinder_zipline_expand_up"}
                         if model_id.endswith("stand") else {"deploy": "ptpov_pathfinder_zipline_deploy",
                             "grapple_fire": "ptpov_cloudcity_grapple_fire", "grapple_idle": "ptpov_cloudcity_grapple_idle"})
            if launcher:
                del sequences["deploy"]
            idle_sequence = "idle" if model_id.endswith("stand") else "ptpov_pathfinder_zipline_deploy_idle"
            idle = animations.read_animation(animations.find_animation(SOURCE / "animseq", idle_sequence))
            curves, _, _ = animations.curve_rows(idle)
            # Absolute RSX sequences use Z-up; meshes and their bind skeleton use Y-up.
            root_axis = animations.sample_curve(curves[(root, "rq")], 0, True)
            for action, sequence in sequences.items():
                source_idle = idle
                axis = root_axis
                if action.startswith("grapple_"):
                    source_idle = animations.read_animation(animations.find_animation(SOURCE / "animseq", "ptpov_cloudcity_grapple_idle"))
                    source_curves, _, _ = animations.curve_rows(source_idle)
                    axis = animations.sample_curve(source_curves[(root, "rq")], 0, True)
                report["clips"].append(animations.encode_clip(model_id, action, SOURCE / "animseq", sequence,
                                                              bind, len(bones), root, axis, source_idle, curves))
            if model_id.endswith("stand"):
                skeleton = []
                def global_bone(i):
                    b = bones[i]
                    q = np.asarray(b.LocalRotation())
                    x, y, z, w = q
                    m = np.eye(4)
                    m[:3, :3] = [[1-2*(y*y+z*z), 2*(x*y-z*w), 2*(x*z+y*w)],
                                 [2*(x*y+z*w), 1-2*(x*x+z*z), 2*(y*z-x*w)],
                                 [2*(x*z-y*w), 2*(y*z+x*w), 1-2*(x*x+y*y)]]
                    m[:3, 3] = b.LocalPosition()
                    return global_bone(b.ParentIndex()) @ m if b.ParentIndex() >= 0 else m
                top = global_bone(next(i for i, b in enumerate(bones) if b.Name() == "def_c_start_trigger"))[:3, 3]
                report["cable_socket_native"] = top.tolist()
                report["stand_scale_for_cable_height"] = 2.70 / float(top[1])
        reports.append(report)
        print(model_id, report["triangles"], "triangles", len(report["clips"]), "native clips")
    target = ASSETS / "geometry/pathfinder_native_manifest.json"
    cables = []
    for reference in json.loads((SOURCE / 'cables/sources.json').read_text(encoding='utf8')):
        source = ROOT / reference['source']
        asset = ASSETS / f"textures/effect/pathfinder_{reference['kind']}_cable_col.png"
        shutil.copy2(source, asset)
        digest = hashlib.sha256(source.read_bytes()).hexdigest()
        assert hashlib.sha256(asset.read_bytes()).hexdigest() == digest
        cable = {**reference, 'asset': asset.relative_to(ASSETS).as_posix(), 'sha256': digest,
            'runtime_surface': '8-sided cylinder; unmodified original 64x128 albedo repeated along the cable'}
        if reference['kind'] == 'zipline':
            cable['energized_overlay'] = bake_zipline_energized()
        cables.append(cable)
    target.write_text(json.dumps({"source": "Installed Apex common.rpak/common(01).rpak and common_early.rpak exported with RSX 2.4.1", "models": reports, "cables": cables},
                                 ensure_ascii=False, indent=2) + "\n", encoding="utf8")


if __name__ == "__main__":
    main()

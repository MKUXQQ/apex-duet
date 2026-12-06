"""Convert the original rigged Dorsal dagger, preserving its mesh, UVs and color.

One DUET stream per original group; rotations live in DorsalDaggerItemModel.
Only the original MER green channel is used for an optional emissive overlay.
Normal/metalness/roughness are not supported by the current Mesh renderer.
"""
import argparse
import base64
import hashlib
import io
import json
import math
import struct
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / 'src/main/resources/assets/apexduet'
WORK = ROOT / '_work/dorsal-assets'
DEFAULT_SOURCE = Path('D:/codex项目/其他/Apex_背鳍匕首_刀具重制/背鳍匕首_分骨重制.bbmodel')
GRIP = np.array([7.5, -2.8, .001953125])
SCALE = .010324662230288365
AXES = np.array([-1., -1., 1.])
VERTEX = np.dtype([('v', '>f4', (8,)), ('glow', 'u1')])
NAMES = ['blade_core', *[f'spine_{i}' for i in range(4)], *[f'blade_panel_{i}' for i in range(7)]]
# Degrees from the original, closed zero pose; original pivots are never moved.
SPREAD = [(0, 0), (0, 15), (0, 7), (0, -3), (0, -12),
          (0, 5), (0, -2), (14, 0), (-14, 0), (-23, 0), (23, 0), (8, 0)]


def local(points):
    return (np.asarray(points, dtype=float) - GRIP) * AXES * SCALE


def write_json(path, value):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(value, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')


def rotation(x, z):
    x, z = np.radians([x, z])
    cx, sx, cz, sz = math.cos(x), math.sin(x), math.cos(z), math.sin(z)
    # Same order as PoseStack.rotateDegrees(Z), then rotateDegrees(X).
    return np.array([[cz, -sz, 0], [sz, cz, 0], [0, 0, 1]]) @ np.array([[1, 0, 0], [0, cx, -sx], [0, sx, cx]])


def posed(data, pivot, spread, unfold):
    a = unfold * unfold * (3 - 2 * unfold)
    rot = rotation(spread[0] * a, spread[1] * a)
    return (data[..., :3] - pivot) @ rot.T + pivot, data[..., 5:8] @ rot.T


def render(parts, texture, size=(1100, 420), unfold=0, turn=(0, 0), angle=0, label=None):
    """Orthographic CPU view of the saved DUET streams, with source-color UVs."""
    w, h = size
    rgba = np.zeros((h, w, 4), np.uint8)
    depth = np.full((h, w), -np.inf)
    rx, ry = np.radians(turn)
    view = np.array([[math.cos(ry), 0, math.sin(ry)], [0, 1, 0], [-math.sin(ry), 0, math.cos(ry)]]) @ rotation(math.degrees(rx), angle)
    shapes = []
    for data, pivot, spread in parts:
        p, n = posed(data, pivot, spread, unfold)
        shapes.append((p @ view.T, n @ view.T, data[..., 3:5]))
    allp = np.concatenate([p.reshape(-1, 3) for p, _, _ in shapes])
    lo, hi = allp.min(0), allp.max(0)
    factor = min((w - 64) / (hi[0] - lo[0]), (h - 70) / (hi[1] - lo[1]))
    center = (hi + lo) * .5
    def screen(p):
        return (p[..., :2] - center[:2]) * [factor, -factor] + [w * .5, h * .5]
    for points, normals, uvs in shapes:
        for p, n, uv in zip(points[:, :3], normals[:, 0], uvs[:, :3]):
            xy = screen(p)
            a, b, c = xy
            ab, ac = b - a, c - a
            det = ab[0] * ac[1] - ab[1] * ac[0]
            if abs(det) < 1e-8:
                continue
            x0, y0 = np.maximum(0, np.floor(xy.min(0)).astype(int))
            x1, y1 = np.minimum([w, h], np.ceil(xy.max(0)).astype(int) + 1)
            if x1 <= x0 or y1 <= y0:
                continue
            yy, xx = np.mgrid[y0:y1, x0:x1]
            dx, dy = xx + .5 - a[0], yy + .5 - a[1]
            vb = (dx * ac[1] - dy * ac[0]) / det
            vc = (ab[0] * dy - ab[1] * dx) / det
            va = 1 - vb - vc
            z = va * p[0, 2] + vb * p[1, 2] + vc * p[2, 2]
            mask = (va >= 0) & (vb >= 0) & (vc >= 0) & (z > depth[y0:y1, x0:x1])
            if not mask.any():
                continue
            sampled = va[mask, None] * uv[0] + vb[mask, None] * uv[1] + vc[mask, None] * uv[2]
            tx, ty = np.clip(np.floor(sampled * 2048).astype(int), 0, 2047).T
            texels = texture[ty, tx].copy()
            texels[:, :3] = (texels[:, :3] * (.64 + .36 * abs(n @ [.16, .42, .89]))).clip(0, 255).astype(np.uint8)
            opaque = texels[:, 3] > 0
            rows, cols = np.where(mask)
            rgba[y0 + rows[opaque], x0 + cols[opaque]] = texels[opaque]
            depth[y0 + rows[opaque], x0 + cols[opaque]] = z[mask][opaque]
    image = Image.fromarray(rgba)
    if label:
        bg = Image.new('RGBA', size, '#272d35')
        bg.alpha_composite(image)
        image = bg.convert('RGB')
        draw = ImageDraw.Draw(image)
        origin = screen(np.zeros(3))
        draw.ellipse((origin[0]-5, origin[1]-5, origin[0]+5, origin[1]+5), outline='#ff64dc', width=2)
        draw.text((12, 12), label + ' | magenta circle = grip (0,0,0)', fill='white')
    return image


def java_source(metadata, bounds):
    lines = []
    for part, spread in zip(metadata, SPREAD):
        p = ', '.join(f'{v:.9f}f' for v in part['pivot'])
        lines.append(f'        new Part(new Mesh("dorsal_{part["name"]}", "dorsal_dagger"), {p}, {spread[0]}f, {spread[1]}f)')
    parts = ',\n'.join(lines)
    b = [[float(x) + .5 for x in row] for row in bounds]
    return '''package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.mojang.serialization.MapCodec;
import dev.apexduet.Duet;
import java.util.function.Consumer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.special.NoDataSpecialModelRenderer;
import net.minecraft.client.renderer.special.SpecialModelRenderer;
import net.minecraft.resources.Identifier;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/** Original 12-part Dorsal mesh, in grip-local coordinates; generated by bake_dorsal_dagger.py. */
public final class DorsalDaggerItemModel implements NoDataSpecialModelRenderer {
    public static final float TIP_X=.5488862f, TIP_Y=.04492518f, BLADE_START=.10840895f;
    private static final Identifier EMISSIVE=Duet.id("textures/item/dorsal_dagger_emissive.png");
    private record Part(Mesh mesh,float x,float y,float z,float spreadX,float spreadZ) {}
    private static final Part[] PARTS={
''' + parts + '''
    };

    /** unfold 0 = original rest shape, 1 = fins spread about their original pivots. */
    public static void submit(PoseStack poses,SubmitNodeCollector collector,int light,int overlay,
                              float unfold,float energy,float clock) {
        float t=Math.max(0,Math.min(1,unfold));
        t=t*t*(3-2*t);
        final float glow=Math.max(0,Math.min(1,energy))*(.94f+.06f*(float)Math.sin(clock*3.1f));
        for(Part part:PARTS) {
            poses.pushPose();
            poses.translate(part.x,part.y,part.z);
            poses.rotateDegrees(Axis.ZP,part.spreadZ*t);
            poses.rotateDegrees(Axis.XP,part.spreadX*t);
            poses.translate(-part.x,-part.y,-part.z);
            part.mesh.submit(poses,collector,light,overlay);
            if(glow>0)part.mesh.overlayStrip(poses,collector,0xf000f0,overlay,EMISSIVE,1,u->glow);
            poses.popPose();
        }
    }

    public record Definition() implements SpecialModelRenderer.Unbaked<Void> {
        public static final MapCodec<Definition> CODEC=MapCodec.unit(new Definition());
        public MapCodec<Definition> type(){return CODEC;}
        public SpecialModelRenderer<Void> bake(SpecialModelRenderer.BakingContext context){return new DorsalDaggerItemModel();}
    }

    public void submit(PoseStack poses,SubmitNodeCollector collector,int light,int overlay,boolean foil,int outline){
        var mc=net.minecraft.client.Minecraft.getInstance();
        float clock=mc.level==null?0:(mc.level.getGameTime()%24000L+mc.getDeltaTracker().getGameTimeDeltaPartialTick(false))*.05f;
        poses.pushPose();
        poses.translate(.5f,.5f,.5f);
        submit(poses,collector,light,overlay,0,1,clock);
        poses.popPose();
    }

    public void getExtents(Consumer<Vector3fc> output){
''' + f'        for(float x:new float[]{{{b[0][0]:.9f}f,{b[1][0]:.9f}f}})\n' + f'            for(float y:new float[]{{{b[0][1]:.9f}f,{b[1][1]:.9f}f}})\n' + f'                for(float z:new float[]{{{b[0][2]:.9f}f,{b[1][2]:.9f}f}})output.accept(new Vector3f(x,y,z));\n' + '''    }
}
'''


def bake(source):
    WORK.mkdir(parents=True, exist_ok=True)
    model = json.loads(source.read_bytes())
    groups = {g['uuid']: g for g in model['groups']}
    by_name = {}
    def walk(nodes):
        for node in nodes:
            if isinstance(node, dict):
                group = groups[node['uuid']]
                for child in node.get('children', []):
                    if isinstance(child, str):
                        by_name[group['name']] = (child, local(group['origin']))
                walk(node.get('children', []))
    walk(model['outliner'])
    elements = {e['uuid']: e for e in model['elements']}
    assert len(elements) == len(by_name) == len(NAMES) == 12
    assert not model.get('animations'), 'Do not discard source animations'
    colors = None
    payloads = []
    for entry in model['textures']:
        raw = base64.b64decode(entry['source'].split(',', 1)[1])
        image = Image.open(io.BytesIO(raw)).convert('RGBA')
        assert image.size == (2048, 2048)
        payloads.append((raw, image))
        if entry.get('pbr_channel') == 'color':
            colors = np.asarray(image)
    assert colors is not None and model['textures'][0]['pbr_channel'] == 'color'
    assert model['textures'][2]['pbr_channel'] == 'mer'
    textures = ASSETS / 'textures/item'
    textures.mkdir(parents=True, exist_ok=True)
    color_path = textures / 'dorsal_dagger.png'
    color_path.write_bytes(payloads[0][0])
    # Leave the source color untouched; emission is independent of normal/metalness/roughness.
    mer = np.asarray(payloads[2][1])
    emission = colors.copy()
    emission[..., 3] = np.rint(colors[..., 3].astype(float) * (mer[..., 1] / 255.)).astype(np.uint8)
    emission[emission[..., 3] == 0, :3] = 0
    Image.fromarray(emission).save(textures / 'dorsal_dagger_emissive.png')
    for channel, (_, image) in zip(('color', 'normal', 'mer'), payloads):
        image.save(WORK / f'extracted-{channel}.png')
    metadata, parts = [], []
    geometry = ASSETS / 'geometry'
    geometry.mkdir(parents=True, exist_ok=True)
    removed = []
    source_faces = 0
    max_position_error = 0.
    wrapped = 0
    for name, spread in zip(NAMES, SPREAD):
        uuid, pivot = by_name[name]
        element = elements[uuid]
        assert not any(element.get('rotation', [0, 0, 0])), 'Unexpected nonzero mesh rotation'
        source_vertices = {k: np.asarray(v) + element['origin'] for k, v in element['vertices'].items()}
        vertices = {k: local(v) for k, v in source_vertices.items()}
        rows, expected = [], []
        for face_id, face in element['faces'].items():
            source_faces += 1
            ids = face['vertices']
            assert len(ids) == 3 and face['texture'] == 0
            points = np.array([vertices[i] for i in ids])
            normal = np.cross(points[1] - points[0], points[2] - points[0])
            magnitude = np.linalg.norm(normal)
            if magnitude < 1e-14:
                removed.append([name, face_id])
                continue
            normal /= magnitude
            uv = np.array([face['uv'][i] for i in ids]) / 2048
            tile = np.floor(uv.min(0))
            assert np.all(np.floor(uv.max(0)) == tile), 'A repeat seam needs explicit triangle splitting'
            wrapped += int(np.any(tile != 0))
            uv -= tile
            assert np.all((uv >= 0) & (uv <= 1))
            for i in (0, 1, 2, 2):
                rows.append([*points[i], *uv[i], *normal])
                expected.append(points[i])
        data = np.asarray(rows, dtype=float).reshape(-1, 4, 8)
        assert np.isfinite(data).all()
        packed = np.zeros(data.shape[:2], VERTEX)
        packed['v'] = data
        path = geometry / f'dorsal_{name}.bin'
        path.write_bytes(struct.pack('>II', 0x44554554, packed.size) + packed.tobytes())
        raw = path.read_bytes()
        assert struct.unpack('>II', raw[:8]) == (0x44554554, packed.size)
        assert len(raw) == 8 + 33 * packed.size
        saved = np.frombuffer(raw, VERTEX, offset=8).reshape(-1, 4)
        v = saved['v'].astype(float)
        assert np.isfinite(v).all() and np.all(saved['glow'] == 0)
        error = float(np.max(np.abs(v[..., :3] - np.asarray(expected).reshape(-1, 4, 3))))
        max_position_error = max(max_position_error, error)
        assert error < 5e-8
        assert np.max(np.abs(np.linalg.norm(v[..., 5:8], axis=-1) - 1)) < 1e-6
        assert np.array_equal(v[:, 2], v[:, 3]), 'The fourth DUET vertex must duplicate triangle vertex 2'
        metadata.append({'name': name, 'pivot': pivot.tolist(), 'spread_xz_degrees': list(spread),
                         'faces': len(v), 'vertices': packed.size, 'bytes': len(raw),
                         'bounds': [v[..., :3].min((0, 1)).tolist(), v[..., :3].max((0, 1)).tolist()]})
        parts.append((v, pivot, spread))
    assert source_faces == 27302 and len(removed) == 4
    # Bounds cover the complete independent-part unfold, without geometry copies.
    samples = [posed(data, p, s, t)[0].reshape(-1, 3) for data, p, s in parts for t in np.linspace(0, 1, 33)]
    low = np.min([p.min(0) for p in samples], 0) - .001
    high = np.max([p.max(0) for p in samples], 0) + .001
    java = ROOT / 'src/client/java/dev/apexduet/client/DorsalDaggerItemModel.java'
    java.write_text(java_source(metadata, [low, high]), encoding='utf-8')
    views = []
    for label, unfold, turn in [('Original rest / +Z', 0, (0, 0)), ('Spread / +Z', 1, (0, 0)),
                                ('Original rest / oblique', 0, (24, -22)), ('Spread / oblique', 1, (24, -22))]:
        views.append(render(parts, colors, unfold=unfold, turn=turn, label=label))
    sheet = Image.new('RGB', (2200, 840))
    for i, image in enumerate(views):
        sheet.paste(image, ((i % 2) * 1100, (i // 2) * 420))
    sheet.save(WORK / 'saved-mesh-views.png')
    icon = render(parts, colors, size=(512, 512), angle=35).resize((256, 256), Image.Resampling.LANCZOS)
    icon.save(textures / 'dorsal_dagger_icon.png')
    write_json(ASSETS / 'models/item/dorsal_dagger_icon.json', {
        'parent': 'minecraft:item/generated', 'textures': {'layer0': 'apexduet:item/dorsal_dagger_icon'}})
    write_json(ASSETS / 'models/item/dorsal_dagger.json', {
        'textures': {'particle': 'apexduet:item/dorsal_dagger'}, 'display': {
            'gui': {'rotation': [0, 0, 35], 'scale': [.95, .95, .95]},
            'ground': {'rotation': [0, 0, -18], 'translation': [0, 3, 0], 'scale': [.8, .8, .8]},
            'fixed': {'rotation': [0, 180, -35], 'scale': [1.1, 1.1, 1.1]},
            'thirdperson_righthand': {'rotation': [0, 90, 35], 'translation': [0, 1, 0], 'scale': [1.1, 1.1, 1.1]},
            'thirdperson_lefthand': {'rotation': [0, 90, 35], 'translation': [0, 1, 0], 'scale': [1.1, 1.1, 1.1]},
            'firstperson_righthand': {'rotation': [0, 45, 25], 'translation': [0, 1, -2]},
            'firstperson_lefthand': {'rotation': [0, 45, 25], 'translation': [0, 1, -2]}}})
    write_json(ASSETS / 'items/dorsal_dagger.json', {'model': {
        'type': 'minecraft:select', 'property': 'minecraft:display_context',
        'cases': [{'when': 'gui', 'model': {'type': 'minecraft:model', 'model': 'apexduet:item/dorsal_dagger_icon'}}],
        'fallback': {'type': 'minecraft:special', 'base': 'apexduet:item/dorsal_dagger',
                     'model': {'type': 'apexduet:dorsal_dagger'}}}, 'hand_animation_on_swap': False})
    assert color_path.read_bytes() == payloads[0][0], 'Original embedded color must remain byte-identical'
    for name in ('dorsal_dagger', 'dorsal_dagger_emissive'):
        image = Image.open(textures / (name + '.png'))
        assert image.size == (2048, 2048) and image.mode == 'RGBA'
    result = {'source': str(source), 'source_sha256': hashlib.sha256(source.read_bytes()).hexdigest(),
              'source_grip': GRIP.tolist(), 'axis_signs': AXES.tolist(), 'scale': SCALE,
              'tip': [.5488861989, .0449251755, -.0000201654], 'blade_start': .1084089534,
              'source_faces': source_faces, 'export_faces': sum(p['faces'] for p in metadata),
              'zero_area_source_faces_removed': removed, 'repeat_uv_faces_wrapped': wrapped,
              'source_color_byte_identical': True, 'max_float32_position_error': max_position_error,
              'mesh_count': len(metadata), 'geometry_bytes': sum(p['bytes'] for p in metadata),
              'emissive_alpha_nonzero_fraction': float(np.mean(emission[..., 3] > 0)),
              'emissive_alpha_mean': float(emission[..., 3].mean()),
              'unfold_bounds': [low.tolist(), high.tolist()], 'groups': metadata,
              'limitations': ['No normal/metalness/roughness shading channel in Mesh',
                               'Independent hinge spread is authored from original pivots; source has no animation',
                               'No build, game launch, client visual test or install performed',
                               'Special renderer and item registration are integrated by the controller']}
    write_json(WORK / 'conversion-check.json', result)
    print(json.dumps({k: v for k, v in result.items() if k != 'groups'}, ensure_ascii=False, indent=2))


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--source', type=Path, default=DEFAULT_SOURCE)
    bake(parser.parse_args().source)

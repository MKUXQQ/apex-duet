"""Violet/white fox effects redrawn from the new 59.85s reference video.

Reference: E:/视频素材/2026-12-03 18-19-24.mp4 at 26--32 / 41--46 / 56--59s.
Redrawn contours, not extracted game textures. Pillow + NumPy only.
U crosses width; V runs root-to-tip / old-to-new. Ink roots and edge at U=.5,
swing lip at U=.735; FACE U=0 edge, U=1 spine; PLUME U=0 edge, U=1 out.
FACE/PLUME are 32-frame one-shots with transparent endpoints, not loops.
Shader controls the action clock; no mcmeta animation.
"""
from pathlib import Path
import json
import math
import numpy as np
from PIL import Image, ImageDraw, ImageFilter

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / 'src/main/resources/assets/apexduet/textures/item'
WORK = ROOT / '_work/fox-texture-2.26'
SIZE, FRAMES = 256, 32
TAU = math.tau
V, U = np.mgrid[0:SIZE, 0:SIZE].astype(np.float32) / (SIZE - 1)
KINDS = ('ink', 'edge', 'swing', 'face', 'plume')


def smooth(a, b, x):
    t = np.clip((x - a) / (b - a), 0, 1)
    return t * t * (3 - 2 * t)


def loop_noise(u, v, time, frequency, seed):
    grid = np.random.default_rng(seed).random((frequency, frequency), dtype=np.float32)
    x, y = u * frequency, (v - time) * frequency
    xi, yi = np.floor(x).astype(np.int32), np.floor(y).astype(np.int32)
    xf, yf = smooth(0, 1, x - xi), smooth(0, 1, y - yi)
    a, b = grid[yi % frequency, xi % frequency], grid[yi % frequency, (xi + 1) % frequency]
    c, d = grid[(yi + 1) % frequency, xi % frequency], grid[(yi + 1) % frequency, (xi + 1) % frequency]
    return (a * (1 - xf) + b * xf) * (1 - yf) + (c * (1 - xf) + d * xf) * yf


def field(time, seed):
    return (.66 * loop_noise(U, V, time, 5, seed)
            + .25 * loop_noise(U, V, time, 13, seed + 1)
            + .09 * loop_noise(U, V, time, 31, seed + 2))


def over(rgb, alpha, added_rgb, added_alpha):
    """Layer covered color, unpremultiply once for straight-alpha storage."""
    added_alpha = np.clip(added_alpha, 0, 1)
    result_alpha = added_alpha + alpha * (1 - added_alpha)
    result_rgb = (added_rgb * added_alpha[..., None]
                  + rgb * (alpha * (1 - added_alpha))[..., None])
    return result_rgb / np.maximum(result_alpha[..., None], 1e-8), result_alpha


def polygon(points):
    """Antialias vector edges; root smoke softness is authored separately."""
    image = Image.new('L', (SIZE * 3, SIZE * 3))
    ImageDraw.Draw(image).polygon([(round(x * (SIZE - 1) * 3), round(y * (SIZE - 1) * 3))
                                  for x, y in points], fill=255)
    return np.asarray(image.resize((SIZE, SIZE), Image.Resampling.LANCZOS), dtype=np.float32) / 255


def flow_film(root_u, root_v, side, reach, sweep, width, bend, phase):
    """An open, swept flame with unequal shoulders and exterior-connected cuts."""
    s = np.clip(side * (U - root_u) / max(reach, .01), 0, 1)
    raw = side * (U - root_u) / max(reach, .01)
    center = root_v + sweep * s ** 1.14 + bend * np.sin(math.pi * s)
    center += .018 * np.sin(TAU * s + phase) * np.sin(math.pi * s)
    envelope = (.63 + 1.32 * np.maximum(0, np.sin(math.pi * s)) ** .8) * (1 - s) ** 1.12
    # Cut the outside silhouette rather than punching detached black holes.
    cut_a = np.exp(-((s - (.40 + .045 * math.sin(phase))) / .085) ** 2)
    cut_b = np.exp(-((s - .72) / .057) ** 2)
    upper = width * envelope * (1 - .77 * cut_a)
    lower = width * envelope * (.67 + .12 * np.sin(math.pi * s)) * (1 - .67 * cut_b)
    depth = V - center
    w = np.maximum(np.where(depth >= 0, upper, lower), .0001)
    q = depth / w
    mask = 1 - smooth(w - .0025, w + .0035, np.abs(depth))
    mask *= smooth(-.01, .035, raw) * (1 - smooth(.985, 1, raw))
    return mask, q, s


def ink_frame(time):
    noise = field(time, 731)
    spine = .5 + .012 * (loop_noise(U, V, time, 4, 18) - .5)
    root_width = .018 + .010 * noise
    root_phase = V * 5.2 + .8 * np.sin(V * 11 + time * TAU) + .65 * (noise - .5)
    root_width *= .72 + .28 * np.sin(root_phase) ** 2
    root = np.exp(-((U - spine) / root_width) ** 2)
    # A broken, tapered root (not a full-length backing strip) joins the main tongues.
    base_gate = (np.maximum(0, np.sin(math.pi * np.clip(V, 0, 1))) ** .42)
    base_gate *= .30 + .70 * np.maximum(0, np.sin(V * 7.1 + .8 * np.sin(V * 13 + time * TAU)))
    base_gate *= 1 - .82 * np.exp(-((V - (.34 + .025 * math.sin(TAU * time))) / .028) ** 2)
    base_gate *= 1 - .76 * np.exp(-((V - .71) / .023) ** 2)
    low = root * base_gate * (.33 + .16 * noise)
    fog = np.exp(-((U - spine) / (root_width * 2.5)) ** 2) * base_gate * (.055 + .055 * noise)
    # Two unequal sweeping tongues and one short torn echo share the ragged root.
    events = ((.047,-1,.34,-.31,.098), (.418,1,.25,-.23,.076),
              (.806,-1,.15,-.18,.047))
    plates, veils = np.zeros_like(U), np.zeros_like(U)
    for i, (offset, side, reach, sweep, width) in enumerate(events):
        age = (time + offset) % 1
        life = smooth(.018,.18,age) * (1 - smooth(.71,.99,age))
        # Keep the established travel speed exactly; contour wobble is spatial only.
        root_v = -.04 + 1.32 * age
        root_u = .5 + .009 * math.sin(TAU * age + i * 1.7)
        growth = .58 + .42 * math.sin(math.pi * age)
        bend = .032 * math.sin(TAU * age + i * 2.1)
        mask, q, s = flow_film(root_u,root_v,side,reach*growth,sweep*(.76+.24*age),width,bend,TAU*age+i)
        film = mask * life * (.94 - .26 * s) * (.90 + .10 * noise)
        # Small wedges open to the outside edge, producing transparent tears.
        tear = np.exp(-((s - (.52 + .07 * math.sin(TAU * age + i))) / .075) ** 2)
        tear *= smooth(.10,.48,np.abs(q))
        film *= 1 - .92 * tear
        plates = np.maximum(plates,film)
        veil_mask, _, _ = flow_film(root_u,root_v-.018,side,reach*growth*1.08,sweep*1.13,width*.20,bend*.7,TAU*age+i+.4)
        veils = np.maximum(veils,veil_mask*life*(.18+.10*noise)*(1-.75*tear))
    alpha = 1 - (1 - plates) * (1 - low) * (1 - fog) * (1 - veils)
    alpha *= smooth(.015,.085,V) * (1 - smooth(.90,.986,V))
    rgb = np.empty((SIZE,SIZE,3),dtype=np.float32)
    rgb[...,0] = 5 + 6 * noise + 42 * veils
    rgb[...,1] = 4 + 4 * noise + 13 * veils
    rgb[...,2] = 9 + 7 * noise + 59 * veils
    return rgb, alpha


def moving_glints(time, noise):
    result = np.zeros_like(U)
    for offset, power, length in ((.035,1,.11),(.463,.38,.17),(.806,.24,.07)):
        age = (time + offset) % 1
        live = smooth(.015,.16,age) * (1 - smooth(.82,.995,age))
        center = -.10 + 1.20 * age - (U - .5) * .30 + .020 * (noise - .5)
        center += .021 * np.sin(TAU * (V - time) + offset * 5)
        result += np.exp(-((V - center) / length) ** 2) * power * live
    return np.clip(result,0,1)


def edge_frame(time):
    noise = field(time, 422)
    glint = moving_glints(time,noise)
    along = smooth(.016,.085,V) * (1 - smooth(.945,.992,V))
    dist = np.abs(U - .5)
    tip = np.exp(-((V - .91) / .095) ** 2) * (.35 + .65 * math.sin(math.pi * time) ** 2)
    light = np.clip(glint + tip * .78,0,1)
    packet = .20 + .80 * smooth(.12,.78,glint + .30 * noise)
    # Keep the edge colored and alive; white is confined to moving short highlights.
    halo = np.exp(-(dist / (.039 + .009 * noise)) ** 1.35) * along * (.14 + .31 * packet)
    core = np.exp(-(dist / .0048) ** 2) * along * (.48 * light)
    body = np.exp(-((U - .462) / .070) ** 2) * along * (.13 + .30 * glint)
    rgb = np.broadcast_to(np.array([121,48,157],np.float32),(SIZE,SIZE,3)).copy()
    rgb, alpha = over(rgb,halo,np.array([211,112,194],np.float32),body)
    rgb, alpha = over(rgb,alpha,np.array([232,154,218],np.float32),halo * light * .55)
    return over(rgb,alpha,np.array([255,247,241],np.float32),core)


def flame_ribbon(points, width, end=1, offset=0, feather=0):
    """Sweep a tapered, asymmetric film along a densely sampled cubic curve."""
    t = np.linspace(0, end, 96)
    s = t / end
    p = np.asarray(points, dtype=np.float32)
    curve = ((1-t)[:,None] ** 3 * p[0] + 3 * ((1-t)**2*t)[:,None] * p[1]
             + 3 * ((1-t)*t*t)[:,None] * p[2] + (t**3)[:,None] * p[3])
    tangent = np.gradient(curve, axis=0)
    norm = np.maximum(np.linalg.norm(tangent, axis=1),1e-6)
    normal = np.column_stack((-tangent[:,1],tangent[:,0])) / norm[:,None]
    curve += normal * offset
    w = width * (1-s) ** .72 * (.78 + .50 * np.sin(math.pi*s))
    first = curve + normal * w[:,None]
    second = curve - normal * (w * .59)[:,None]
    mask = polygon(np.concatenate((first,second[::-1])))
    if feather:
        image = Image.fromarray(np.uint8(np.clip(mask*255,0,255)))
        mask = np.asarray(image.filter(ImageFilter.GaussianBlur(feather)),dtype=np.float32)/255
    return mask


def face_frame(time):
    progress = smooth(.025,.88,time)
    center = 1.13 - 1.29 * progress
    life = smooth(0,.13,time) * (1 - smooth(.72,1,time))
    roll = math.sin(math.pi * progress)
    flutter = math.sin(TAU * (time * 1.35 + .08))
    fold = math.sin(TAU * (time * .72 + .31))
    points = ((.012,center-.018),(.19,center-.12-.032*roll+.015*flutter),
              (.39,center+.126+.018*fold),(.91,center+.018-.046*roll+.012*flutter))
    fork = ((.08,center+.018),(.25,center+.112+.014*flutter),
            (.51,center+.074+.041*roll-.012*fold),(.70,center-.040))
    echo = ((.19,center+.080),(.27,center+.171+.014*fold),
            (.43,center+.177-.012*flutter),(.57,center+.106))
    # A broad flowing shoulder with an edge-open bite, rather than parallel crescents.
    shoulder = np.maximum(flame_ribbon(points,.078,feather=.9),
                          flame_ribbon(fork,.041,feather=.8)*.68)
    shoulder = np.maximum(shoulder,flame_ribbon(echo,.024,feather=.7)*.40)
    bite = np.exp(-((U-(.34+.025*flutter))/.055)**2) * smooth(.20,.36,V-center)
    shoulder *= 1 - .80 * bite
    pink = flame_ribbon(points,.053,offset=-.012,feather=1.4)
    hot = flame_ribbon(points,.032,end=.48,offset=-.028,feather=.7)
    noise = field(time*.65,196)
    alpha = shoulder * life * (.47 + .16*noise)
    rgb = np.broadcast_to(np.array([132,52,169],np.float32),(SIZE,SIZE,3)).copy()
    rgb,alpha = over(rgb,alpha,np.array([211,103,184],np.float32),pink*life*.35)
    return over(rgb,alpha,np.array([255,244,235],np.float32),hot*life*.91)


def plume_frame(time):
    rgb = np.broadcast_to(np.array([23,10,35],np.float32),(SIZE,SIZE,3)).copy()
    alpha = np.zeros_like(U)
    # One dominant asymmetric flame, one short side tongue and sparse detached tips.
    for root,reach,width,delay,side in ((.19,.98,.088,0,1),(.49,.69,.055,.045,1),
                                        (.76,.43,.031,.105,-1)):
        age = np.clip((time-delay)/(1-delay),0,1)
        life = smooth(0,.095,age) * (1-smooth(.48,1,age))
        growth = .06 + .94*smooth(0,.22,age)
        turn = smooth(.15,.53,age)
        retract = 1-.30*smooth(.55,1,age)
        length = reach*growth*retract
        flutter = math.sin(TAU * (age*.82 + root))
        # S-curve leans backward; unequal widths and a cut that reaches the outer lip
        # prevent the repeated closed crescent silhouette from the rejected atlas.
        points = ((.006,root),(.12*growth,root+.10*turn+.027*flutter),
                  (length*.81,root+.18*turn-.045-.034*flutter),
                  (length,root-.12*turn-.060+.023*flutter))
        thickness = width*(1-.91*smooth(.40,1,age))
        body = flame_ribbon(points,thickness,feather=.65)
        pink = flame_ribbon(points,thickness*.58,end=.80,offset=-thickness*.24,feather=1.2)
        hot = flame_ribbon(points,thickness*.17,end=.42,offset=-thickness*.43,feather=.55)
        # Tear an irregular wedge through the outer edge to leave transparent notches.
        notch = np.exp(-((U-(.34+.028*math.sin(TAU*age+root)))/.052)**2)
        notch *= np.exp(-((V-(root+.04+.025*flutter))/.074)**2)
        body *= 1-.88*notch
        pink *= 1-.90*notch
        hot *= 1-.92*notch
        root_light = 1-smooth(.16,.93,U/length)
        color = np.empty((SIZE,SIZE,3),dtype=np.float32)
        color[...,0] = 25+111*root_light
        color[...,1] = 10+43*root_light
        color[...,2] = 37+123*root_light
        rgb,alpha = over(rgb,alpha,color,body*life*.60)
        rgb,alpha = over(rgb,alpha,np.array([232,130,204],np.float32),pink*life*.48)
        rgb,alpha = over(rgb,alpha,np.array([255,243,235],np.float32),hot*life*.84)
    return rgb,alpha


def swing_frame(time):
    noise = field(time, 588)
    coarse = loop_noise(U,V,time,6,602)
    glint = moving_glints(time,noise)
    lip = .735
    width = (.35 + .15 * np.maximum(np.sin(math.pi * V), 0) ** .75) * (.94 + .09 * noise)
    across = (lip - U) / width
    depth = np.clip(across,0,1)
    length = smooth(.012,.17,V) * (1 - smooth(.951,.991,V))
    tail = .77 + .10 * (coarse - .5) + .06 * (noise - .5)
    sheet_mask = smooth(-.015,.020,across) * (1 - smooth(tail - .12,tail + .035,across))
    alpha = sheet_mask * length * (.30 + .30 * (1 - depth)) * (.78 + .22 * noise)
    alpha *= .94 + .06 * np.sin(TAU * (V * 1.15 - time) + U * 3.2)
    for offset, width_v in ((.13,.023),(.67,.034)):
        age = (time + offset) % 1
        live = smooth(.06,.19,age) * (1 - smooth(.78,.98,age))
        q = V - age + .39 * (U - .3) + .018 * (noise - .5)
        tear = np.exp(-(q / width_v) ** 2) * (1 - smooth(.31,.48,U))
        alpha *= 1 - .93 * tear * live
    darkness = smooth(.10,.88,depth)
    rgb = np.empty((SIZE,SIZE,3),dtype=np.float32)
    rgb[...,0] = 194 * (1 - darkness) + 10 * darkness
    rgb[...,1] = 91 * (1 - darkness) + 6 * darkness
    rgb[...,2] = 199 * (1 - darkness) + 17 * darkness
    reflection, white = np.zeros_like(U), np.zeros_like(U)
    for offset,power,stroke_width in ((.16,.66,.022),(.64,.48,.015)):
        q = V + .24 * depth + .060 * depth ** 2 + .012 * (noise - .5)
        distance = np.abs(((q - time - offset + .5) % 1) - .5)
        stroke = np.exp(-(distance / stroke_width) ** 2)
        # Each interior trail forks into a finer, fading branch in the black belly.
        branch_offset = .12 * smooth(.23,.78,depth)
        branch_distance = np.abs(((q - branch_offset - time - offset + .5) % 1) - .5)
        branch = np.exp(-(branch_distance / (stroke_width * .56)) ** 2)
        branch *= smooth(.23,.45,depth) * (1 - smooth(.69,.96,depth))
        envelope = sheet_mask * length * smooth(.07,.20,depth) * (1 - smooth(.76,.99,depth))
        reflection += (stroke + branch * .56) * power * envelope
        white += (stroke * .30 + branch * .13) * power * envelope
    rgb, alpha = over(rgb,alpha,np.array([242,171,224],np.float32),reflection)
    rgb, alpha = over(rgb,alpha,np.array([255,240,237],np.float32),white)
    rim = np.exp(-((U - lip) / .017) ** 2) * length * (.36 + .30 * glint)
    rgb, alpha = over(rgb,alpha,np.array([230,147,216],np.float32),rim)
    hot = np.exp(-((U - lip) / .0048) ** 2) * length * (.30 + .65 * glint)
    return over(rgb,alpha,np.array([255,247,240],np.float32),hot)


def frame(kind, index):
    time = np.clip(index/(FRAMES-1),0,1) if kind in ('face','plume') else (index/FRAMES)%1
    rgb, alpha = {'ink':ink_frame,'edge':edge_frame,'swing':swing_frame,
                  'face':face_frame,'plume':plume_frame}[kind](time)
    if not np.isfinite(rgb).all() or not np.isfinite(alpha).all():
        raise ValueError(f'Non-finite {kind} frame {index}')
    guard = smooth(2 / 255,8 / 255,U) * (1 - smooth(247 / 255,253 / 255,U))
    guard *= smooth(2 / 255,8 / 255,V) * (1 - smooth(247 / 255,253 / 255,V))
    a = np.uint8(np.clip(np.rint(alpha * guard * 255),0,255))
    c = np.uint8(np.clip(np.rint(rgb),0,255))
    c[a == 0] = 0
    return np.dstack((c,a))


def inspect(kind, frames):
    alpha = frames[...,3]
    boundary = np.concatenate((alpha[:,:2,:].ravel(),alpha[:,-2:,:].ravel(),
                               alpha[:,:,:2].ravel(),alpha[:,:,-2:].ravel()))
    delta = np.abs(alpha.astype(np.float32) - np.roll(alpha,-1,axis=0)).mean(axis=(1,2))
    endpoint = frame(kind,FRAMES)
    assert frames.shape == (FRAMES,SIZE,SIZE,4)
    assert boundary.max() == 0, f'{kind}: opaque two-pixel border'
    assert np.all(frames[...,:3][alpha == 0] == 0), f'{kind}: hidden RGB'
    oneshot = kind in ('face','plume')
    if oneshot:
        assert alpha[0].max() == 0 and alpha[-1].max() == 0, f'{kind}: one-shot endpoints'
        assert alpha[1:-1].max() > 128, f'{kind}: missing ignition'
    else:
        assert np.array_equal(endpoint,frames[0]), f'{kind}: loop endpoint drift'
        assert np.all(alpha.max(axis=(1,2)) > 2), f'{kind}: empty frame'
        assert len({a.tobytes() for a in alpha}) == FRAMES, f'{kind}: duplicate frames'
        assert delta[-1] <= np.median(delta[:-1]) * 1.75, f'{kind}: loop discontinuity'
    bright = ((frames[...,:3].min(axis=3) > 190) & (alpha > 75)).sum(axis=(1,2))
    report = {'mode':'RGBA / straight alpha','width':SIZE,'height':SIZE * FRAMES,'frames':FRAMES,
              'playback':'one-shot' if oneshot else 'loop',
              'unique_alpha_frames':len({a.tobytes() for a in alpha}),
              'boundary_alpha_max':int(boundary.max()),'transparent_border_texels':2,
              'transparent_rgb_nonzero':0,'exact_loop_endpoint_max_rgba_error':int(np.abs(endpoint.astype(int)-frames[0]).max()),
              'adjacent_alpha_mae_min_median_max_255':[round(float(f(delta)),5) for f in (np.min,np.median,np.max)],
              'seam_31_to_0_alpha_mae_255':round(float(delta[-1]),5),
              'seam_to_interior_median_ratio':round(float(delta[-1] / np.median(delta[:-1])),5),
              'bright_area_peak_frame':int(bright.argmax()),'bright_pixel_counts':bright.tolist(),
              'saved_png_verified':True,'per_frame':[]}
    for i,a in enumerate(alpha):
        yy,xx = np.nonzero(a)
        report['per_frame'].append({'frame':i,'alpha_max':int(a.max()),'alpha_mean':round(float(a.mean()),4),
                                   'coverage_alpha_gt_8':round(float((a > 8).mean()),6),
                                   'bbox':[int(xx.min()),int(yy.min()),int(xx.max()),int(yy.max())] if len(xx) else None,
                                   'next_alpha_mae_255':round(float(delta[i]),5)})
    return report


def previews(all_frames):
    indices = (0,4,9,16,24,31)
    for theme,bg,fg in (('dark',(28,30,36),(231,231,238)),('light',(217,219,216),(30,31,38))):
        canvas = Image.new('RGB',(len(indices) * SIZE + 32,len(all_frames) * (SIZE + 36) + 36),bg)
        draw = ImageDraw.Draw(canvas)
        draw.text((16,10),'FINAL SAVED PNG / offline only | FACE and PLUME: one-shot, frames 0/31 transparent',fill=fg)
        for row,(kind,frames) in enumerate(all_frames.items()):
            for column,index in enumerate(indices):
                x,y = 16 + column * SIZE,36 + row * (SIZE + 36)
                draw.text((x + 4,y),f'{kind.upper()} / frame {index:02d}',fill=fg)
                base = Image.new('RGBA',(SIZE,SIZE),(*bg,255))
                composite = Image.alpha_composite(base,Image.fromarray(frames[index])).convert('RGB')
                canvas.paste(composite,(x,y + 20))
        canvas.save(WORK / f'texture-check-{theme}.png')


if __name__ == '__main__':
    OUT.mkdir(parents=True,exist_ok=True)
    WORK.mkdir(parents=True,exist_ok=True)
    all_frames, report = {}, {}
    for kind in KINDS:
        frames = np.stack([frame(kind,index) for index in range(FRAMES)])
        name = f'fox_{kind}_flow.png'
        Image.fromarray(frames.reshape(SIZE * FRAMES,SIZE,4)).save(OUT / name,optimize=True)
        with Image.open(OUT / name) as saved:
            assert saved.mode == 'RGBA' and saved.size == (SIZE,SIZE * FRAMES)
            frames = np.asarray(saved).reshape(FRAMES,SIZE,SIZE,4).copy()
        report[kind] = inspect(kind,frames)
        all_frames[kind] = frames
        mode = 'one-shot' if kind in ('face','plume') else 'loop'
        print(f'{name}: saved RGBA {SIZE}x{SIZE * FRAMES}; border/hidden RGB/{mode} PASS',flush=True)
    previews(all_frames)
    (WORK / 'fluid-texture-validation.json').write_text(json.dumps(report,indent=2) + '\n',encoding='utf-8')
    print('All five flow textures saved and reloaded; metadata untouched.',flush=True)

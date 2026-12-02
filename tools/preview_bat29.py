"""Render selected shipped bat poses offline. The block arms and camera use the POV preview conventions."""
import argparse
import io
import struct
import zipfile
import numpy as np
from PIL import Image, ImageDraw, ImageFont
from preview_heirloom_hands import model, pov
from bake_octane_pov import matrices


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("jar")
    parser.add_argument("image")
    args = parser.parse_args()
    geom, lit, tex = model("grand_slam", "grand_slam")
    with zipfile.ZipFile(args.jar) as jar:
        for name in ("geometry/grand_slam.bin", "textures/item/grand_slam.png"):
            assert jar.read("assets/apexduet/" + name) == (pov.assets / name).read_bytes()
        f = io.BytesIO(jar.read("assets/apexduet/animations/bat_retail.bin"))
    assert f.read(4) == b"BRT1"
    groups = []
    for expected in (11, 12, 6, 8):
        count, = struct.unpack(">i", f.read(4))
        assert count == expected
        clips = []
        for index in range(count):
            n, fps, stride = struct.unpack(">ifi", f.read(12))
            arr = np.frombuffer(f.read(n * stride * 4), dtype=">f4").reshape(n, stride)
            assert n > 0 and 0 < fps <= 120 and stride >= 13 and np.isfinite(arr).all()
            assert np.max(abs(np.linalg.norm(arr[:, 9:13], axis=1) - 1)) < .0005
            clips.append((arr, fps))
        groups.append(clips)
    assert not f.read(1)
    w, h = pov.W, pov.H
    board = Image.new("RGB", (w * 3, 2 * (h + 32)), "#182124")
    d = ImageDraw.Draw(board)
    font = ImageFont.truetype("msyh.ttc", 16)
    poses = [(3, 0, .45, "站姿持棍"), (0, 2, .50, "出棍"), (2, 0, .47, "双手检视"),
             (1, 0, .15, "挥棒 · 起手"), (1, 0, .40, "挥棒 · 出手"), (1, 0, .85, "挥棒 · 收回")]
    for i, (group, index, portion, label) in enumerate(poses):
        arr, fps = groups[group][index]
        frame = round(portion * (len(arr) - 1))
        row = arr[frame]
        mat = matrices(row[6:9], row[9:13])[0]
        pts = ((geom[:, :, :3] - [.5, 5/48, .5]) * 1.90) @ mat[:3, :3].T + mat[:3, 3]
        visible = np.max(-pts[:, :, 2], axis=1) > .045
        img = np.zeros((h, w, 3), dtype="uint8"); img[:] = [45, 57, 64]; img[h//2:] = [54, 64, 63]
        depth = np.zeros((h, w))
        for hand in range(2):
            pov.arm(img, depth, row[3 * hand:3 * hand + 3], 1 if hand == 0 else -1)
        pov.raster(img, depth, pts[visible], tex, geom[visible, :, 3:5], lit[visible])
        x, y = i % 3 * w, i // 3 * (h+32)
        board.paste(Image.fromarray(img), (x, y))
        d.text((x+10, y+h+4), f"{label}   {frame/fps:.2f} s", font=font, fill="#dfead8")
    board.save(args.image)
    print("Validated and sampled", sum(map(len,groups)), "retail clips from jar.")


if __name__ == "__main__":
    main()

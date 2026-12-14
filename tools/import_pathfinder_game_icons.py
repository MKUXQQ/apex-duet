"""Import Pathfinder's Season 31 ability and upgrade icons extracted from game assets.

Reference index: https://apex.source.gs/legends/pathfinder/
The index identifies its data as Season 31.0, extracted 2026-11-25. It is an
unofficial viewer; the WebP images are converted without redrawing or recoloring.
"""
from __future__ import annotations

from io import BytesIO
from pathlib import Path
from urllib.request import Request, urlopen

from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
OUTPUT = ROOT / "src/main/resources/assets/apexduet/textures/gui"
CDN = "https://cdn.source.gs/apex-legends/img/"
ICONS = {
    "pathfinder_passive": "ability-pathfinder-pas-pathfinder-38327d-128.webp",
    "pathfinder_grapple": "ability-pathfinder-tac-grapple-dd0576-128.webp",
    "pathfinder_zipline": "ability-pathfinder-ult-zipline-3da96b-128.webp",
    "pathfinder_field_research": "upgrade-upgrade-pathfinder-recon-perk-2542ac-128.webp",
    "pathfinder_ringmaster": "upgrade-upgrade-pathy-controller-perk-f00417-128.webp",
    "pathfinder_landing_gear": "upgrade-upgrade-pathfinder-pas-soft-landing-2e02ea-128.webp",
    "pathfinder_feeling_zippy": "upgrade-upgrade-pathfinder-zipline-charges-02fd0a-128.webp",
}


def main() -> None:
    OUTPUT.mkdir(parents=True, exist_ok=True)
    for name, filename in ICONS.items():
        request = Request(CDN + filename, headers={"User-Agent": "apexduet-source-asset-import/1"})
        with urlopen(request, timeout=30) as response:
            image = Image.open(BytesIO(response.read())).convert("RGBA")
        target = OUTPUT / f"{name}.png"
        image.save(target, format="PNG", optimize=True)
        print(f"{target.relative_to(ROOT)}: {image.width}x{image.height}")


if __name__ == "__main__":
    main()

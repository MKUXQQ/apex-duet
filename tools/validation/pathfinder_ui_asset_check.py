"""Check Pathfinder's official color portrait wiring and hero/HUD identity mapping."""
from pathlib import Path

from PIL import Image


ROOT = Path(__file__).resolve().parents[2]
GUI = ROOT / "src/main/resources/assets/apexduet/textures/gui"


def require(condition: bool, message: str) -> None:
    if not condition:
        raise SystemExit("FAIL: " + message)


portrait_path = GUI / "pathfinder_portrait.png"
portrait = Image.open(portrait_path).convert("RGBA")
require(portrait.size == (512, 512), "EA Pathfinder portrait must be 512x512")
pixels = list(portrait.get_flattened_data())
visible = [pixel for pixel in pixels if pixel[3] > 16]
chromatic = [pixel for pixel in visible if max(pixel[:3]) - min(pixel[:3]) > 40]
require(len(visible) > 30_000, "Pathfinder portrait is unexpectedly transparent or empty")
require(len(chromatic) > 5_000, "Pathfinder portrait must retain the official artwork colors")

atlas = Image.open(GUI / "legend_roster.png").convert("RGB")
require(atlas.size == (448, 256), "Legend roster atlas must remain 7x4 tiles")
pathfinder_tile = atlas.crop((5 * 64, 0, 6 * 64, 64))
tile_chromatic = sum(1 for r, g, b in pathfinder_tile.get_flattened_data()
                     if max(r, g, b) - min(r, g, b) > 40)
require(tile_chromatic > 400, "Pathfinder roster tile must display the color artwork")

select = (ROOT / "src/client/java/dev/apexduet/client/HeroSelectScreen.java").read_text(encoding="utf-8")
roster = (ROOT / "src/client/java/dev/apexduet/client/LegendRosterScreen.java").read_text(encoding="utf-8")
evo = (ROOT / "src/client/java/dev/apexduet/client/EvoHud.java").read_text(encoding="utf-8")
avatar = (ROOT / "src/client/java/dev/apexduet/client/HeroAvatarRenderer.java").read_text(encoding="utf-8")
state = (ROOT / "src/main/java/dev/apexduet/hero/HeroState.java").read_text(encoding="utf-8")
require('"pathfinder_portrait"' in select, "Hero selection card must use the EA portrait asset")
require("PATHFINDER_PORTRAIT" in roster and "Legend.PATHFINDER.rosterIndex" in roster,
        "Roster must use the same dedicated Pathfinder portrait")
require("Legend.current(s)" in evo and "forId(state.legend())" in select,
        "EVO HUD plate must resolve from the selected legend attachment")
require("player instanceof LocalPlayer ? Heroes.state(player).legend()" in avatar,
        "Local third-person avatar and HUD must use the same selected legend state")
require("PATHFINDER=4" in state, "Pathfinder state id must remain stable")
require((GUI / "evo_plate_pathfinder.png").is_file(), "Pathfinder EVO HUD plate is missing")

print("PASS: EA Pathfinder color portrait, roster tile, and HUD/model legend binding")

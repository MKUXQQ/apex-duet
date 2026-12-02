package dev.apexduet.client;

import com.mojang.logging.LogUtils;
import dev.apexduet.hero.HudConfigMessage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Properties;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;

record ApexHudLayout(float scale, int x, int y) {
    static final ApexHudLayout DEFAULT = new ApexHudLayout(1, 0, 0);
    private static final Path CONFIG = FabricLoader.getInstance().getConfigDir().resolve("apexduet-hud.properties");
    private static final Logger LOGGER = LogUtils.getLogger();
    private static ApexHudLayout current = load();

    ApexHudLayout {
        scale = Float.isFinite(scale) ? Math.clamp(scale, HudConfigMessage.MIN_SCALE, HudConfigMessage.MAX_SCALE) : 1f;
        x = Math.clamp(x, -HudConfigMessage.MAX_OFFSET, HudConfigMessage.MAX_OFFSET);
        y = Math.clamp(y, -HudConfigMessage.MAX_OFFSET, HudConfigMessage.MAX_OFFSET);
    }

    static ApexHudLayout current() { return current; }

    private static ApexHudLayout load() {
        Properties props = new Properties();
        try (var reader = Files.newBufferedReader(CONFIG, StandardCharsets.UTF_8)) {
            props.load(reader);
            return new ApexHudLayout(Float.parseFloat(props.getProperty("scale", "1")),
                    Integer.parseInt(props.getProperty("offsetX", "0")), Integer.parseInt(props.getProperty("offsetY", "0")));
        } catch (NoSuchFileException ignored) {
            return DEFAULT;
        } catch (IOException | IllegalArgumentException e) {
            LOGGER.warn("Cannot read Apex HUD layout from {}; using defaults", CONFIG, e);
            return DEFAULT;
        }
    }

    boolean apply() {
        current = this;
        Properties props = new Properties();
        props.setProperty("scale", Float.toString(scale));
        props.setProperty("offsetX", Integer.toString(x));
        props.setProperty("offsetY", Integer.toString(y));
        Path temporary = null;
        try {
            Files.createDirectories(CONFIG.getParent());
            temporary = Files.createTempFile(CONFIG.getParent(), "apexduet-hud-", ".tmp");
            try (var writer = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8)) {
                props.store(writer, "Scale relative to default; offsets in physical pixels, right and up positive.");
            }
            try {
                Files.move(temporary, CONFIG, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temporary, CONFIG, StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (IOException e) {
            LOGGER.warn("Cannot save Apex HUD layout to {}", CONFIG, e);
            return false;
        } finally {
            if (temporary != null) {
                try { Files.deleteIfExists(temporary); }
                catch (IOException e) { LOGGER.debug("Cannot remove temporary HUD config {}", temporary, e); }
            }
        }
    }

    record Placement(float unit, float left, float bottom, float ultimateX, float ultimateBottom) {}

    Placement placement(Minecraft mc, int w, int h) {
        var window = mc.getWindow();
        float gui = Math.max(1, window.getGuiScale());
        float baseline = 1.6f * Math.clamp(1.06f * Math.min(window.getWidth() / 1920f,
                window.getHeight() / 1080f), .85f, 2.15f) / gui;
        float edge = 3 / gui;
        int groupWidth = EvoHud.WIDTH + 5 + 49;
        float hotbarTop = h - 22;
        float unit = Math.max(.01f, Math.min(baseline * scale, Math.min(
                (w - 2 * edge) / groupWidth, (hotbarTop - 2 * edge) / (EvoHud.HEIGHT + 63 + 9))));
        float left = Math.clamp(10 * baseline + x / gui, edge, Math.max(edge, w - edge - groupWidth * unit));
        float right = left + groupWidth * unit;
        float bottom = Math.min(h - edge, h - 7 * baseline - y / gui);
        float gap = 3 * unit, center = w / 2, ultimateBottom = hotbarTop - gap;
        int half = mc.player.getOffhandItem().isEmpty() ? 91 : 121;
        if (left < center + half + gap && right > center - half - gap)
            bottom = Math.min(bottom, hotbarTop - gap);
        float ultimateX = center - 32 * unit;
        if (left < center + 32 * unit + gap && right > ultimateX - gap)
            bottom = Math.min(bottom, ultimateBottom - 63 * unit - gap);
        bottom = Math.max(edge + EvoHud.HEIGHT * unit, bottom);
        return new Placement(unit, left, bottom, ultimateX, ultimateBottom);
    }
}

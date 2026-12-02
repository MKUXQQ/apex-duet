package dev.apexduet.client;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;

public class StimHudCheck {
    public static void main(String[] args) throws Exception {
        var normal = new float[121];
        var surge = new float[121];
        for (int t = 0; t < normal.length; t++) {
            normal[t] = OctaneStimHud.strength(t, 120 - t, false);
            surge[t] = OctaneStimHud.strength(t, 120 - t, true);
            check(normal[t] >= 0 && surge[t] >= normal[t] && surge[t] <= 1);
        }
        check(normal[0] == 0 && normal[4] == 0 && normal[8] > 0 && normal[10] > normal[30]);
        check(surge[0] == normal[50] && surge[12] > surge[30] && surge[30] > normal[30]);
        check(normal[109] > normal[115] && normal[115] > normal[119] && normal[120] == 0);
        check(surge[109] > surge[115] && surge[115] > surge[119] && surge[120] == 0);
        try (InputStream mask = StimHudCheck.class.getResourceAsStream("/assets/apexduet/textures/gui/octane_stim_edges.png")) {
            var image = ImageIO.read(mask);
            check(image.getWidth() == 384 && image.getHeight() == 216);
            for (int y = 54; y < 162; y++)
                for (int x = 96; x < 288; x++) check(image.getRGB(x, y) >>> 24 == 0);
            check(image.getRGB(0, 0) >>> 24 > 240 && image.getRGB(192, 0) >>> 24 > 140);
        }
        var samples = new StringBuilder("tick,normal,surge\n");
        for (int t = 0; t < normal.length; t++)
            samples.append(t).append(',').append(normal[t]).append(',').append(surge[t]).append('\n');
        Files.writeString(Path.of(args[0]), samples);
        System.out.println("PASS: ordinary dose, continuous second dose, two fade-outs, four edges and transparent center.");
    }

    private static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }
}

package dev.apexduet.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;

/** Original skinned props use the same native clip time as the main knife. */
final class KunaiEffects {
    // The Voidwalker hand is a giver, not the player's hand. The reference
    // sequence shows it enter for the transfer, then leave while the player
    // keeps the knife. Keep this window tied to the native clip clock.
    private static final float VOIDWALKER_HAND_START = .5f;
    private static final float VOIDWALKER_HAND_END = 1.5f;

    private static final class Props {
        static final KunaiItemModel.FileProp WHITE_HAND = KunaiItemModel.FileProp.load(
                "kunai_voidwalker_hand", "kunai_voidwalker_hand");
        static final KunaiItemModel.FileProp TOWEL = KunaiItemModel.FileProp.load(
                "kunai_towel", "kunai_towel");
    }

    static boolean nativeRightHand(KunaiMotion.Clip clip, float time) {
        return clip != null && clip.name().equals("drawsprint_voidwalker")
                && time >= VOIDWALKER_HAND_START && time < VOIDWALKER_HAND_END;
    }

    static void draw(PoseStack poses, SubmitNodeCollector out, KunaiMotion.Sample sample,
                     KunaiMotion.Clip clip, float time, int light) {
        if (clip == null || time < 0
                || time > dev.apexduet.hero.KunaiNetwork.presentationDuration(clip.name())) return;
        if (nativeRightHand(clip, time)) Props.WHITE_HAND.submit(poses, out, light, time);
        if (clip.name().equals("inspect_sweaty") && time <= clip.duration()) Props.TOWEL.submit(poses, out, light, time);
        KunaiNativeFx.draw(poses, out, sample, clip, time);
    }

    private KunaiEffects() {}
}

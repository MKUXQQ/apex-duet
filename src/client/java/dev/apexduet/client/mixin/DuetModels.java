package dev.apexduet.client.mixin;

import com.mojang.serialization.MapCodec;
import dev.apexduet.Duet;
import dev.apexduet.client.BladeItemModel;
import dev.apexduet.client.GrandSlamItemModel;
import dev.apexduet.client.MaggieItemModel;
import dev.apexduet.client.OctanePadModel;
import net.minecraft.client.renderer.special.SpecialModelRenderer;
import net.minecraft.client.renderer.special.SpecialModelRenderers;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ExtraCodecs;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SpecialModelRenderers.class)
abstract class DuetModels {
    @Shadow @Final private static ExtraCodecs.LateBoundIdMapper<Identifier, MapCodec<? extends SpecialModelRenderer.Unbaked<?>>> ID_MAPPER;
    @Inject(method="bootstrap", at=@At("TAIL"))
    private static void registerDuet(CallbackInfo ci) {
        ID_MAPPER.put(Identifier.fromNamespaceAndPath("apexduet","twin_blades"), BladeItemModel.Definition.CODEC);
        ID_MAPPER.put(Duet.id("fox_blades"), dev.apexduet.client.FoxBladeItemModel.Definition.CODEC);
        ID_MAPPER.put(Identifier.fromNamespaceAndPath("apexduet","grand_slam"), GrandSlamItemModel.Definition.CODEC);
        ID_MAPPER.put(Duet.id("maggie_equipment"), MaggieItemModel.Definition.CODEC);
        ID_MAPPER.put(Duet.id("maggie_field"), dev.apexduet.client.MaggieFieldModel.Definition.CODEC);
        ID_MAPPER.put(Duet.id("supply"), dev.apexduet.client.SupplyItemModel.Definition.CODEC);
        ID_MAPPER.put(Duet.id("vantage_echo"), dev.apexduet.client.VantageEchoModel.Definition.CODEC);
        ID_MAPPER.put(Duet.id("vantage_rifle"), dev.apexduet.client.VantageRifleModel.Definition.CODEC);
        ID_MAPPER.put(Duet.id("octane_pad"), OctanePadModel.Definition.CODEC);
        ID_MAPPER.put(Duet.id("butterfly_knife"), dev.apexduet.client.ButterflyKnifeItemModel.Definition.CODEC);
        ID_MAPPER.put(Duet.id("dorsal_dagger"), dev.apexduet.client.DorsalDaggerItemModel.Definition.CODEC);
        ID_MAPPER.put(Duet.id("raptor_claw"), dev.apexduet.client.RaptorClawItemModel.Definition.CODEC);
        ID_MAPPER.put(Duet.id("serpent_sting"), dev.apexduet.client.SerpentStingItemModel.Definition.CODEC);
        ID_MAPPER.put(Duet.id("wraith_kunai"), dev.apexduet.client.KunaiItemModel.Definition.CODEC);
        if (dev.apexduet.hero.HeroActionCatalog.Weapon.PRISM_KUNAI.available())
            ID_MAPPER.put(Duet.id("prism_kunai"), dev.apexduet.client.PrismKunaiItemModel.Definition.CODEC);
        if (dev.apexduet.hero.HeroActionCatalog.Weapon.GREATSWORD.available())
            ID_MAPPER.put(Duet.id("greatsword"), dev.apexduet.client.GreatswordItemModel.Definition.CODEC);
        if (dev.apexduet.hero.HeroActionCatalog.Weapon.RAIKIRI.available())
            ID_MAPPER.put(Duet.id("raikiri"), dev.apexduet.client.RaikiriItemModel.Definition.CODEC);
        if (dev.apexduet.hero.HeroActionCatalog.Weapon.SHADOW_HOOK.available())
            ID_MAPPER.put(Duet.id("shadow_hook"), dev.apexduet.client.ShadowHookItemModel.Definition.CODEC);
    }
}

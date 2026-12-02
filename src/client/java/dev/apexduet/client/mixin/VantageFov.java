package dev.apexduet.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.apexduet.client.VantageClient;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Camera.class)
abstract class VantageFov {
    @ModifyReturnValue(method="calculateFov",at=@At("RETURN"))
    private float apexduet$scopedZoom(float original,float partial) { return VantageClient.fov(original,partial); }
}

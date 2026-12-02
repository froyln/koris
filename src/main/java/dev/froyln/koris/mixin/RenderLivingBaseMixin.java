package dev.froyln.koris.mixin;

import dev.froyln.koris.render.WorldPostProcess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.RenderLivingBase;
import net.minecraft.client.renderer.entity.layers.LayerEnderDragonEyes;
import net.minecraft.client.renderer.entity.layers.LayerEndermanEyes;
import net.minecraft.client.renderer.entity.layers.LayerRenderer;
import net.minecraft.client.renderer.entity.layers.LayerSpiderEyes;
import net.minecraft.entity.EntityLivingBase;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(RenderLivingBase.class)
abstract class RenderLivingBaseMixin {
    @Redirect(method = "renderLayers(Lnet/minecraft/entity/EntityLivingBase;FFFFFFF)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/entity/layers/LayerRenderer;doRenderLayer(Lnet/minecraft/entity/EntityLivingBase;FFFFFFF)V"),
            require = 1)
    private <T extends EntityLivingBase> void koris$drawEntityLayer(LayerRenderer<T> layer, T entity,
                                                                    float limbSwing, float limbSwingAmount,
                                                                    float partialTicks, float ageInTicks,
                                                                    float netHeadYaw, float headPitch, float scale) {
        Runnable draw = () -> layer.doRenderLayer(entity, limbSwing, limbSwingAmount, partialTicks,
                ageInTicks, netHeadYaw, headPitch, scale);
        if (layer instanceof LayerSpiderEyes || layer instanceof LayerEndermanEyes
                || layer instanceof LayerEnderDragonEyes) {
            WorldPostProcess.drawSpiderEyes(Minecraft.getMinecraft(), draw);
        } else {
            draw.run();
        }
    }
}

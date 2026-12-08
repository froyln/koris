package dev.froyln.koris.mixin;

import dev.froyln.koris.render.WorldPostProcess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.effect.EntityLightningBolt;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(RenderManager.class)
abstract class RenderManagerMixin {
    @Shadow private boolean renderOutlines;

    @Redirect(method = "renderEntityStatic", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/RenderManager;renderEntity(Lnet/minecraft/entity/Entity;DDDFFZ)V"),
            require = 1)
    private void koris$drawEntity(RenderManager manager, Entity entity, double x, double y, double z,
                                  float yaw, float partialTicks, boolean hideDebugBox) {
        Minecraft client = Minecraft.getMinecraft();
        Runnable draw = () -> manager.renderEntity(entity, x, y, z, yaw, partialTicks, hideDebugBox);
        if (entity instanceof EntityLightningBolt && !this.renderOutlines) {
            WorldPostProcess.drawLightning(client, entity, draw);
        } else {
            WorldPostProcess.drawEntity(client, entity, this.renderOutlines, partialTicks, draw);
        }
    }

    @Redirect(method = "renderMultipass", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/Render;renderMultipass(Lnet/minecraft/entity/Entity;DDDFF)V"),
            require = 1)
    private <T extends Entity> void koris$drawMultipass(Render<T> renderer, T entity, double x, double y, double z,
                                                        float yaw, float partialTicks) {
        Minecraft client = Minecraft.getMinecraft();
        Runnable draw = () -> renderer.renderMultipass(entity, x, y, z, yaw, partialTicks);
        if (entity instanceof EntityLightningBolt && !this.renderOutlines) {
            WorldPostProcess.drawLightning(client, entity, draw);
        } else {
            WorldPostProcess.drawEntity(client, entity, this.renderOutlines, partialTicks, draw);
        }
    }
}

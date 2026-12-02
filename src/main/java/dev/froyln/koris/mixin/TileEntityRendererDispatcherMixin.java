package dev.froyln.koris.mixin;

import dev.froyln.koris.render.WorldPostProcess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer;
import net.minecraft.tileentity.TileEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(TileEntityRendererDispatcher.class)
abstract class TileEntityRendererDispatcherMixin {
    @Redirect(method = "render(Lnet/minecraft/tileentity/TileEntity;DDDFIF)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/tileentity/TileEntitySpecialRenderer;render(Lnet/minecraft/tileentity/TileEntity;DDDFIF)V"),
            require = 1)
    private <T extends TileEntity> void koris$drawBlockEntity(TileEntitySpecialRenderer<T> renderer, T tileEntity,
                                                              double x, double y, double z, float partialTicks,
                                                              int destroyStage, float alpha) {
        WorldPostProcess.drawBlockEntity(Minecraft.getMinecraft(), tileEntity,
                () -> renderer.render(tileEntity, x, y, z, partialTicks, destroyStage, alpha));
    }
}

package dev.froyln.koris.mixin;

import dev.froyln.koris.render.WorldPostProcess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.tileentity.TileEntityBeaconRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(TileEntityBeaconRenderer.class)
abstract class TileEntityBeaconRendererMixin {
    @Redirect(method = "renderBeacon", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/tileentity/TileEntityBeaconRenderer;renderBeamSegment(DDDDDDII[F)V"),
            require = 1)
    private void koris$drawBeam(double x, double y, double z, double partialTicks, double textureScale,
                                double worldTime, int yOffset, int height, float[] colors) {
        WorldPostProcess.drawBeaconBeam(Minecraft.getMinecraft(), () -> TileEntityBeaconRenderer.renderBeamSegment(
                x, y, z, partialTicks, textureScale, worldTime, yOffset, height, colors));
    }
}

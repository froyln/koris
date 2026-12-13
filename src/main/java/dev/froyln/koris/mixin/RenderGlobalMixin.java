package dev.froyln.koris.mixin;

import dev.froyln.koris.render.WorldPostProcess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.vertex.VertexBuffer;
import net.minecraft.client.renderer.Tessellator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Slice;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RenderGlobal.class)
abstract class RenderGlobalMixin {
    @Shadow private int glSkyList;
    @Shadow private VertexBuffer skyVBO;
    @Shadow private int starGLCallList;
    @Shadow private VertexBuffer starVBO;
    @Inject(method = "renderSky(FI)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/GlStateManager;rotate(FFFF)V", ordinal = 4), require = 1)
    private void koris$rotateCelestialPath(float partialTicks, int pass, CallbackInfo callback) {
        GlStateManager.rotate(WorldPostProcess.sunPathRotation(Minecraft.getMinecraft()), 0, 0, 1);
    }

    @Redirect(method = "renderSky(FI)V", slice = @Slice(from = @At(value = "FIELD",
            target = "Lnet/minecraft/client/renderer/RenderGlobal;SUN_TEXTURES:Lnet/minecraft/util/ResourceLocation;")),
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/Tessellator;draw()V", ordinal = 0),
            require = 1)
    private void koris$drawSun(Tessellator tessellator) {
        koris$drawCelestialTexture(tessellator, true);
    }

    @Redirect(method = "renderSky(FI)V", slice = @Slice(from = @At(value = "FIELD",
            target = "Lnet/minecraft/client/renderer/RenderGlobal;MOON_PHASES_TEXTURES:Lnet/minecraft/util/ResourceLocation;")),
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/Tessellator;draw()V", ordinal = 0),
            require = 1)
    private void koris$drawMoon(Tessellator tessellator) {
        koris$drawCelestialTexture(tessellator, false);
    }

    @Redirect(method = "renderSky(FI)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GlStateManager;callList(I)V"),
            require = 1)
    private void koris$drawSkyList(int list) {
        Minecraft client = Minecraft.getMinecraft();
        boolean isStars = list == this.starGLCallList;
        if (isStars ? !WorldPostProcess.showStars(client) : !WorldPostProcess.showSky(client)) {
            return;
        }
        if (list == this.glSkyList) WorldPostProcess.drawHorizon(client);
        WorldPostProcess.drawSky(client, false, () -> GlStateManager.callList(list));
    }

    @Redirect(method = "renderSky(FI)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/vertex/VertexBuffer;drawArrays(I)V"),
            require = 1)
    private void koris$drawSkyBuffer(VertexBuffer buffer, int mode) {
        Minecraft client = Minecraft.getMinecraft();
        boolean isStars = buffer == this.starVBO;
        if (isStars ? !WorldPostProcess.showStars(client) : !WorldPostProcess.showSky(client)) {
            return;
        }
        if (buffer == this.skyVBO) WorldPostProcess.drawHorizon(client);
        WorldPostProcess.drawSky(client, false, () -> buffer.drawArrays(mode));
    }

    @Redirect(method = "renderSkyEnd()V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/Tessellator;draw()V"),
            require = 1)
    private void koris$drawEndSky(Tessellator tessellator) {
        Minecraft client = Minecraft.getMinecraft();
        if (!WorldPostProcess.showSky(client)) {
            BufferBuilder buffer = tessellator.getBuffer();
            buffer.finishDrawing();
            buffer.reset();
            return;
        }
        WorldPostProcess.drawSky(client, true, tessellator::draw);
    }

    @Redirect(method = "renderSky(FI)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/Tessellator;draw()V", ordinal = 0), require = 1)
    private void koris$drawSunrise(Tessellator tessellator) {
        Minecraft client = Minecraft.getMinecraft();
        if (!WorldPostProcess.showSky(client)) {
            BufferBuilder buffer = tessellator.getBuffer();
            buffer.finishDrawing();
            buffer.reset();
            return;
        }
        WorldPostProcess.drawSky(client, false, tessellator::draw);
    }

    @Redirect(method = "renderSky(FI)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/Tessellator;draw()V", ordinal = 3), require = 1)
    private void koris$drawUnderHorizon(Tessellator tessellator) {
        Minecraft client = Minecraft.getMinecraft();
        if (!WorldPostProcess.showSky(client)) {
            BufferBuilder buffer = tessellator.getBuffer();
            buffer.finishDrawing();
            buffer.reset();
            return;
        }
        WorldPostProcess.drawSky(client, false, tessellator::draw);
    }

    private static void koris$drawCelestialTexture(Tessellator tessellator, boolean sun) {
        if (WorldPostProcess.showCelestialTexture(Minecraft.getMinecraft(), sun)) {
            WorldPostProcess.drawSky(Minecraft.getMinecraft(), true, tessellator::draw);
        } else {
            BufferBuilder buffer = tessellator.getBuffer();
            buffer.finishDrawing();
            buffer.reset();
        }
    }
}

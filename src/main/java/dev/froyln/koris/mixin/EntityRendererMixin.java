package dev.froyln.koris.mixin;

import dev.froyln.koris.render.TerrainDiagnostic;
import dev.froyln.koris.render.WorldPostProcess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.ParticleManager;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.EntityRenderer;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.renderer.ItemRenderer;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.culling.ICamera;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.BlockRenderLayer;
import org.apache.logging.log4j.LogManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityRenderer.class)
abstract class EntityRendererMixin {
    @Unique
    private boolean koris$loggedWorldRender;

    @Inject(method = "renderWorldPass(IFJ)V", at = @At("HEAD"), require = 1)
    private void koris$verifyWorldRenderHook(int pass, float partialTicks, long finishTimeNano,
                                             CallbackInfo ci) {
        WorldPostProcess.beginWorldPass(Minecraft.getMinecraft());
        if (!this.koris$loggedWorldRender) {
            this.koris$loggedWorldRender = true;
            LogManager.getLogger("Koris").info("Koris world render hook reached");
        }
    }

    @Inject(method = "setupFog(IF)V", at = @At("TAIL"), require = 1)
    private void koris$applyPackFog(int startCoords, float partialTicks, CallbackInfo ci) {
        WorldPostProcess.applyFog(Minecraft.getMinecraft());
    }

    @Inject(method = "updateCameraAndRender(FJ)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/EntityRenderer;renderWorld(FJ)V",
            shift = At.Shift.AFTER), require = 1)
    private void koris$compositeWorld(float partialTicks, long nanoTime, CallbackInfo ci) {
        WorldPostProcess.render(Minecraft.getMinecraft());
    }

    @Inject(method = "updateCameraAndRender(FJ)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiIngame;renderGameOverlay(F)V"), require = 1)
    private void koris$beginHud(float partialTicks, long nanoTime, CallbackInfo ci) {
        WorldPostProcess.beginHud(Minecraft.getMinecraft());
    }

    @Inject(method = "renderWorldPass(IFJ)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/RenderGlobal;setupTerrain(Lnet/minecraft/entity/Entity;DLnet/minecraft/client/renderer/culling/ICamera;IZ)V"),
            require = 1)
    private void koris$captureCamera(int pass, float partialTicks, long finishTimeNano, CallbackInfo ci) {
        WorldPostProcess.captureCamera(Minecraft.getMinecraft(), pass, partialTicks, false);
    }

    @Inject(method = "renderWorldPass(IFJ)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/RenderGlobal;setupTerrain(Lnet/minecraft/entity/Entity;DLnet/minecraft/client/renderer/culling/ICamera;IZ)V",
            shift = At.Shift.AFTER), require = 1)
    private void koris$drawShadowDepth(int pass, float partialTicks, long finishTimeNano, CallbackInfo ci) {
        if (pass == 2) {
            WorldPostProcess.renderShadow(Minecraft.getMinecraft(), partialTicks);
        }
    }

    @Inject(method = "renderWorldPass(IFJ)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/EntityRenderer;setupCameraTransform(FI)V",
            shift = At.Shift.AFTER), require = 1)
    private void koris$beginCloudFrame(int pass, float partialTicks, long finishTimeNano, CallbackInfo ci) {
        WorldPostProcess.captureCamera(Minecraft.getMinecraft(), pass, partialTicks, true);
    }

    @Redirect(method = "renderCloudsCheck(Lnet/minecraft/client/renderer/RenderGlobal;FIDDD)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/RenderGlobal;renderClouds(FIDDD)V"),
            require = 1)
    private void koris$drawClouds(RenderGlobal renderer, float partialTicks, int pass, double x, double y, double z) {
        WorldPostProcess.drawClouds(Minecraft.getMinecraft(), () -> renderer.renderClouds(partialTicks, pass, x, y, z));
    }

    @Shadow protected abstract void renderRainSnow(float partialTicks);

    @Redirect(method = "renderWorldPass(IFJ)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/EntityRenderer;renderRainSnow(F)V"), require = 1)
    private void koris$drawWeather(EntityRenderer renderer, float partialTicks) {
        WorldPostProcess.drawWeather(Minecraft.getMinecraft(), () -> this.renderRainSnow(partialTicks));
    }

    @Redirect(method = "renderWorldPass(IFJ)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/particle/ParticleManager;renderParticles(Lnet/minecraft/entity/Entity;F)V"),
            require = 1)
    private void koris$drawParticles(ParticleManager manager, Entity viewer, float partialTicks) {
        Minecraft client = Minecraft.getMinecraft();
        WorldPostProcess.drawParticles(client, false, () -> manager.renderParticles(viewer, partialTicks));
        if (WorldPostProcess.particlesBeforeDeferred(client)) {
            WorldPostProcess.renderDeferred(client);
        }
    }

    @Redirect(method = "renderWorldPass(IFJ)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/RenderGlobal;drawBlockDamageTexture(Lnet/minecraft/client/renderer/Tessellator;Lnet/minecraft/client/renderer/BufferBuilder;Lnet/minecraft/entity/Entity;F)V"),
            require = 1)
    private void koris$drawDamagedBlock(RenderGlobal renderer, Tessellator tessellator, BufferBuilder buffer,
                                        Entity entity, float partialTicks) {
        WorldPostProcess.drawDamagedBlock(Minecraft.getMinecraft(),
                () -> renderer.drawBlockDamageTexture(tessellator, buffer, entity, partialTicks));
    }

    @Redirect(method = "renderWorldPass(IFJ)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/particle/ParticleManager;renderLitParticles(Lnet/minecraft/entity/Entity;F)V"),
            require = 1)
    private void koris$drawLitParticles(ParticleManager manager, Entity viewer, float partialTicks) {
        Minecraft client = Minecraft.getMinecraft();
        if (!WorldPostProcess.particlesBeforeDeferred(client)) {
            WorldPostProcess.renderDeferred(client);
        }
        WorldPostProcess.drawParticles(client, true, () -> manager.renderLitParticles(viewer, partialTicks));
    }

    @Redirect(method = "renderHand(FI)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/ItemRenderer;renderItemInFirstPerson(F)V"), require = 1)
    private void koris$drawHand(ItemRenderer renderer, float partialTicks) {
        WorldPostProcess.drawHand(Minecraft.getMinecraft(), () -> renderer.renderItemInFirstPerson(partialTicks));
    }

    @Inject(method = "renderWorldPass(IFJ)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/GlStateManager;clear(I)V", ordinal = 1), require = 1)
    private void koris$capturePreHandDepth(int pass, float partialTicks, long finishTimeNano, CallbackInfo ci) {
        WorldPostProcess.captureBeforeHand(Minecraft.getMinecraft());
    }

    @Redirect(method = "renderWorldPass(IFJ)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/RenderGlobal;renderEntities(Lnet/minecraft/entity/Entity;Lnet/minecraft/client/renderer/culling/ICamera;F)V"),
            require = 1)
    private void koris$renderWorldEntities(RenderGlobal renderer, Entity viewer, ICamera camera, float partialTicks) {
        WorldPostProcess.renderWorldEntities(() -> renderer.renderEntities(viewer, camera, partialTicks));
    }

    @Redirect(method = "renderWorldPass(IFJ)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/RenderGlobal;drawSelectionBox(Lnet/minecraft/entity/player/EntityPlayer;Lnet/minecraft/util/math/RayTraceResult;IF)V"),
            require = 1)
    private void koris$drawSelectionBox(RenderGlobal renderer, EntityPlayer player, RayTraceResult target,
                                        int mode, float partialTicks) {
        WorldPostProcess.drawBasic(Minecraft.getMinecraft(), () -> renderer.drawSelectionBox(player, target, mode, partialTicks));
    }

    @Redirect(method = "renderWorldPass(IFJ)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/RenderGlobal;renderWorldBorder(Lnet/minecraft/entity/Entity;F)V"),
            require = 1)
    private void koris$drawWorldBorder(RenderGlobal renderer, Entity entity, float partialTicks) {
        WorldPostProcess.drawWorldBorder(Minecraft.getMinecraft(), () -> renderer.renderWorldBorder(entity, partialTicks));
    }

    @Redirect(method = "renderWorldPass(IFJ)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/RenderGlobal;renderBlockLayer(Lnet/minecraft/util/BlockRenderLayer;DILnet/minecraft/entity/Entity;)I"),
            require = 1)
    private int koris$drawTerrain(RenderGlobal renderer, BlockRenderLayer layer, double partialTicks,
                                  int pass, Entity camera) {
        Minecraft client = Minecraft.getMinecraft();
        boolean translucent = layer == BlockRenderLayer.TRANSLUCENT;
        if (translucent) WorldPostProcess.captureBeforeTranslucent(client);
        int result;
        if (WorldPostProcess.hasTerrain(client, layer)) {
            result = WorldPostProcess.drawTerrain(client, layer,
                    () -> renderer.renderBlockLayer(layer, partialTicks, pass, camera));
        } else if (TerrainDiagnostic.isEnabled()) {
            result = TerrainDiagnostic.draw(layer, () -> renderer.renderBlockLayer(layer, partialTicks, pass, camera));
        } else {
            result = renderer.renderBlockLayer(layer, partialTicks, pass, camera);
        }
        if (translucent) {
            WorldPostProcess.captureAfterTranslucent(client);
        }
        return result;
    }
}

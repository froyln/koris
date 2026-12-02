package dev.froyln.koris.mixin;

import dev.froyln.koris.render.WorldPostProcess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ItemRenderer;
import net.minecraft.client.renderer.block.model.ItemCameraTransforms;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemRenderer.class)
abstract class ItemRendererMixin {
    @Inject(method = "renderWaterOverlayTexture(F)V", at = @At("HEAD"), cancellable = true, require = 1)
    private void koris$underwaterOverlay(float partialTicks, CallbackInfo ci) {
        if (!WorldPostProcess.showUnderwaterOverlay(Minecraft.getMinecraft())) {
            ci.cancel();
        }
    }

    @Redirect(method = "renderItemInFirstPerson(Lnet/minecraft/client/entity/AbstractClientPlayer;FFLnet/minecraft/util/EnumHand;FLnet/minecraft/item/ItemStack;F)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/ItemRenderer;renderItemSide(Lnet/minecraft/entity/EntityLivingBase;Lnet/minecraft/item/ItemStack;Lnet/minecraft/client/renderer/block/model/ItemCameraTransforms$TransformType;Z)V"),
            require = 1)
    private void koris$renderHandItem(ItemRenderer renderer, EntityLivingBase entity, ItemStack stack,
                                      ItemCameraTransforms.TransformType transform, boolean leftHanded) {
        WorldPostProcess.withRenderedItem(Minecraft.getMinecraft(), stack,
                () -> renderer.renderItemSide(entity, stack, transform, leftHanded));
    }
}

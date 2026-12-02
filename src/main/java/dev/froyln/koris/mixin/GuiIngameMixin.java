package dev.froyln.koris.mixin;

import dev.froyln.koris.render.WorldPostProcess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiIngame;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(GuiIngame.class)
abstract class GuiIngameMixin {
    @Redirect(method = "renderGameOverlay(F)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;isFancyGraphicsEnabled()Z"),
            require = 1)
    private boolean koris$useVignette() {
        return Minecraft.isFancyGraphicsEnabled() && WorldPostProcess.showVignette(Minecraft.getMinecraft());
    }
}

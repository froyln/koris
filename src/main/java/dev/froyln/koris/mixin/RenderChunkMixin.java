package dev.froyln.koris.mixin;

import dev.froyln.koris.render.WorldPostProcess;
import net.minecraft.block.Block;
import net.minecraft.client.renderer.chunk.RenderChunk;
import net.minecraft.util.BlockRenderLayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(RenderChunk.class)
public abstract class RenderChunkMixin {
    @Redirect(
            method = "rebuildChunk",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/block/Block;getRenderLayer()Lnet/minecraft/util/BlockRenderLayer;"),
            require = 1
    )
    private BlockRenderLayer korisResolveBlockLayer(Block block) {
        return WorldPostProcess.resolveVanillaBlockLayer(block);
    }
}

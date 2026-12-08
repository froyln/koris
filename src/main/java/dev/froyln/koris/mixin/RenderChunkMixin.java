package dev.froyln.koris.mixin;

import dev.froyln.koris.render.WorldPostProcess;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.renderer.chunk.RenderChunk;
import net.minecraft.util.BlockRenderLayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(RenderChunk.class)
public abstract class RenderChunkMixin {
    @Unique
    private static final ThreadLocal<IBlockState> KORIS_CURRENT_STATE = new ThreadLocal<>();

    @Redirect(
            method = "rebuildChunk",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/block/state/IBlockState;getBlock()Lnet/minecraft/block/Block;"),
            require = 0
    )
    private Block korisCaptureBlockState(IBlockState state) {
        KORIS_CURRENT_STATE.set(state);
        return state.getBlock();
    }

    @Redirect(
            method = "rebuildChunk",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/block/Block;getRenderLayer()Lnet/minecraft/util/BlockRenderLayer;"),
            require = 1
    )
    private BlockRenderLayer korisResolveBlockLayer(Block block) {
        IBlockState state = KORIS_CURRENT_STATE.get();
        KORIS_CURRENT_STATE.remove();
        return WorldPostProcess.resolveVanillaBlockLayer(state != null && state.getBlock() == block ? state : null, block);
    }
}

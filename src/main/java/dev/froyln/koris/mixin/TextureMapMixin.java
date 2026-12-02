package dev.froyln.koris.mixin;

import dev.froyln.koris.render.PbrAtlasManager;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.resources.IResourceManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;

@Mixin(TextureMap.class)
public abstract class TextureMapMixin {
    @Shadow @Final private Map<String, TextureAtlasSprite> mapUploadedSprites;
    @Shadow @Final private String basePath;
    @Shadow private int mipmapLevels;

    @Inject(method = "loadTextureAtlas", at = @At("RETURN"), require = 1)
    private void korisAfterLoadAtlas(IResourceManager manager, CallbackInfo ci) {
        PbrAtlasManager.onAtlasLoaded((TextureMap) (Object) this, manager, mapUploadedSprites, basePath, mipmapLevels);
    }

    @Inject(method = "updateAnimations", at = @At("RETURN"), require = 1)
    private void korisAfterUpdateAnimations(CallbackInfo ci) {
        PbrAtlasManager.onUpdateAnimations(basePath);
    }
}

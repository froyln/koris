package dev.froyln.koris.render;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.resources.IResource;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.util.ResourceLocation;
import org.apache.logging.log4j.LogManager;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL30;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class PbrAtlasManager {
    private static int normalsAtlas;
    private static int specularAtlas;
    private static boolean built;
    private static int atlasWidth;
    private static int atlasHeight;
    private static int atlasMipmapLevels;
    private static final List<AnimatedCompanion> animatedNormals = new ArrayList<>();
    private static final List<AnimatedCompanion> animatedSpecular = new ArrayList<>();
    private static int animationTick;

    private static TextureMap lastTextureMap;
    private static Map<String, TextureAtlasSprite> lastSprites;
    private static IResourceManager lastResourceManager;
    private static int lastMipmapLevels;

    private PbrAtlasManager() {
    }

    public static void onAtlasLoaded(TextureMap map, IResourceManager manager,
                                     Map<String, TextureAtlasSprite> uploadedSprites,
                                     String basePath, int mipmapLevels) {
        if (!"textures".equals(basePath)) {
            return;
        }
        lastTextureMap = map;
        lastResourceManager = manager;
        lastSprites = uploadedSprites;
        lastMipmapLevels = mipmapLevels;
        deleteAtlases();
        if (WorldPostProcess.isPackActive()) {
            rebuildIfNeeded();
        }
    }

    public static void onUpdateAnimations(String basePath) {
        if (!"textures".equals(basePath) || !built) {
            return;
        }
        animationTick++;
        if (!animatedNormals.isEmpty() && normalsAtlas != 0) {
            uploadAnimatedFrames(normalsAtlas, animatedNormals, atlasMipmapLevels);
        }
        if (!animatedSpecular.isEmpty() && specularAtlas != 0) {
            uploadAnimatedFrames(specularAtlas, animatedSpecular, atlasMipmapLevels);
        }
    }

    public static int normalsTexture(int fallbackHandle) {
        if (!built && lastSprites != null) {
            rebuildIfNeeded();
        }
        return normalsAtlas != 0 ? normalsAtlas : fallbackHandle;
    }

    public static int specularTexture(int fallbackHandle) {
        if (!built && lastSprites != null) {
            rebuildIfNeeded();
        }
        return specularAtlas != 0 ? specularAtlas : fallbackHandle;
    }

    public static boolean hasCompanionNormals() {
        return normalsAtlas != 0;
    }

    public static boolean hasCompanionSpecular() {
        return specularAtlas != 0;
    }

    public static void deleteAtlases() {
        if (normalsAtlas != 0) {
            GL11.glDeleteTextures(normalsAtlas);
            normalsAtlas = 0;
        }
        if (specularAtlas != 0) {
            GL11.glDeleteTextures(specularAtlas);
            specularAtlas = 0;
        }
        animatedNormals.clear();
        animatedSpecular.clear();
        built = false;
        atlasWidth = 0;
        atlasHeight = 0;
        atlasMipmapLevels = 0;
    }

    public static void rebuildIfNeeded() {
        if (built || lastTextureMap == null || lastSprites == null || lastResourceManager == null) {
            return;
        }
        built = true;
        int prev = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, lastTextureMap.getGlTextureId());
        int w = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_WIDTH);
        int h = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_HEIGHT);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, prev);
        if (w <= 0 || h <= 0) {
            return;
        }
        atlasWidth = w;
        atlasHeight = h;
        atlasMipmapLevels = Math.max(0, lastMipmapLevels);

        normalsAtlas = buildCompanionAtlas("_n", 128, 128, 255, 255, animatedNormals);
        specularAtlas = buildCompanionAtlas("_s", 0, 0, 0, 0, animatedSpecular);
    }

    private static int buildCompanionAtlas(String suffix, int defR, int defG, int defB, int defA,
                                           List<AnimatedCompanion> animatedOut) {
        List<LoadedCompanion> loaded = new ArrayList<>();
        for (TextureAtlasSprite sprite : lastSprites.values()) {
            ResourceLocation loc = companionLocation(sprite.getIconName(), suffix);
            if (loc == null) {
                continue;
            }
            BufferedImage img = loadImage(lastResourceManager, loc);
            if (img == null) {
                continue;
            }
            int sw = sprite.getIconWidth();
            int sh = sprite.getIconHeight();
            int ox = sprite.getOriginX();
            int oy = sprite.getOriginY();
            if (sw <= 0 || sh <= 0 || ox < 0 || oy < 0 || ox + sw > atlasWidth || oy + sh > atlasHeight) {
                continue;
            }
            loaded.add(new LoadedCompanion(ox, oy, sw, sh, img));
        }
        if (loaded.isEmpty()) {
            return 0;
        }

        ByteBuffer atlasBuf = BufferUtils.createByteBuffer(atlasWidth * atlasHeight * 4);
        byte r = (byte) defR, g = (byte) defG, b = (byte) defB, a = (byte) defA;
        for (int i = 0; i < atlasWidth * atlasHeight; i++) {
            atlasBuf.put(r).put(g).put(b).put(a);
        }
        for (LoadedCompanion item : loaded) {
            int frameCount = Math.max(1, item.image.getHeight() / Math.max(1, item.image.getWidth()));
            int frameH = item.image.getHeight() / frameCount;
            blitFrame(atlasBuf, atlasWidth, item.originX, item.originY, item.width, item.height,
                    item.image, 0, frameH);
            if (frameCount > 1) {
                animatedOut.add(new AnimatedCompanion(item.originX, item.originY, item.width, item.height,
                        item.image, frameCount, frameH));
            }
        }
        atlasBuf.flip();

        int handle = GL11.glGenTextures();
        int prev = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, handle);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        if (atlasMipmapLevels > 0) {
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_MAX_LEVEL, atlasMipmapLevels);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST_MIPMAP_LINEAR);
        } else {
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
        }
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL11.GL_REPEAT);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL11.GL_REPEAT);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, atlasWidth, atlasHeight, 0,
                GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, atlasBuf);
        if (atlasMipmapLevels > 0) {
            GL30.glGenerateMipmap(GL11.GL_TEXTURE_2D);
        }
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, prev);
        LogManager.getLogger("Koris").info("Built PBR companion atlas ({}) with {} sprites ({} animated)",
                suffix, loaded.size(), animatedOut.size());
        return handle;
    }

    private static void uploadAnimatedFrames(int handle, List<AnimatedCompanion> items, int mipLevels) {
        int prev = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, handle);
        for (AnimatedCompanion item : items) {
            int frame = animationTick % item.frameCount;
            ByteBuffer sub = BufferUtils.createByteBuffer(item.width * item.height * 4);
            blitFrame(sub, item.width, 0, 0, item.width, item.height, item.image, frame * item.frameHeight, item.frameHeight);
            sub.flip();
            GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, item.originX, item.originY,
                    item.width, item.height, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, sub);
        }
        if (mipLevels > 0) {
            GL30.glGenerateMipmap(GL11.GL_TEXTURE_2D);
        }
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, prev);
    }

    private static void blitFrame(ByteBuffer dst, int dstStride, int ox, int oy, int w, int h,
                                  BufferedImage src, int srcYOffset, int srcH) {
        int srcW = src.getWidth();
        for (int y = 0; y < h; y++) {
            int sy = srcYOffset + Math.min(srcH - 1, (y * srcH) / h);
            for (int x = 0; x < w; x++) {
                int sx = Math.min(srcW - 1, (x * srcW) / w);
                int argb = src.getRGB(sx, sy);
                int offset = ((oy + y) * dstStride + (ox + x)) * 4;
                dst.put(offset, (byte) ((argb >> 16) & 0xFF));
                dst.put(offset + 1, (byte) ((argb >> 8) & 0xFF));
                dst.put(offset + 2, (byte) (argb & 0xFF));
                dst.put(offset + 3, (byte) ((argb >> 24) & 0xFF));
            }
        }
    }

    private static ResourceLocation companionLocation(String iconName, String suffix) {
        if (iconName == null || iconName.isEmpty() || "missingno".equals(iconName)) {
            return null;
        }
        ResourceLocation base = new ResourceLocation(iconName);
        return new ResourceLocation(base.getNamespace(), "textures/" + base.getPath() + suffix + ".png");
    }

    private static BufferedImage loadImage(IResourceManager manager, ResourceLocation loc) {
        try (IResource res = manager.getResource(loc); InputStream in = res.getInputStream()) {
            return ImageIO.read(in);
        } catch (IOException ignored) {
            return null;
        }
    }

    private static final class LoadedCompanion {
        final int originX;
        final int originY;
        final int width;
        final int height;
        final BufferedImage image;

        LoadedCompanion(int originX, int originY, int width, int height, BufferedImage image) {
            this.originX = originX;
            this.originY = originY;
            this.width = width;
            this.height = height;
            this.image = image;
        }
    }

    private static final class AnimatedCompanion {
        final int originX;
        final int originY;
        final int width;
        final int height;
        final BufferedImage image;
        final int frameCount;
        final int frameHeight;

        AnimatedCompanion(int originX, int originY, int width, int height,
                          BufferedImage image, int frameCount, int frameHeight) {
            this.originX = originX;
            this.originY = originY;
            this.width = width;
            this.height = height;
            this.image = image;
            this.frameCount = frameCount;
            this.frameHeight = frameHeight;
        }
    }
}

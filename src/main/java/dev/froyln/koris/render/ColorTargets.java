package dev.froyln.koris.render;

import dev.froyln.koris.shaderpack.DrawTargets;
import net.minecraft.client.shader.Framebuffer;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL31;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;

final class ColorTargets {
    static final int COUNT = DrawTargets.MAX_TARGETS;

    static final class Descriptor {
        final int requestedFormat;
        int effectiveFormat;
        final boolean clearEnabled, mipmapped;
        final int minFilter, magFilter;
        final float[] clearColor;
        final int[] textures = new int[2];
        final boolean[] dirty = new boolean[2];
        final boolean[] mipAllocated = new boolean[2];
        int width, height;
        Descriptor(int format, boolean retained, boolean mipmapped, float[] color) {
            this(format, retained, mipmapped, false, color);
        }
        Descriptor(int format, boolean retained, boolean mipmapped, boolean nearest, float[] color) {
            requestedFormat = effectiveFormat = format;
            clearEnabled = !retained;
            this.mipmapped = mipmapped;
            clearColor = color.clone();
            boolean useNearest = nearest || integerKind(format) != 0;
            magFilter = useNearest ? GL11.GL_NEAREST : GL11.GL_LINEAR;
            minFilter = mipmapped ? (useNearest ? GL11.GL_NEAREST_MIPMAP_NEAREST : GL11.GL_LINEAR_MIPMAP_LINEAR) : magFilter;
        }
    }
    final Descriptor[] descriptors = new Descriptor[COUNT];
    final TargetPlan plan;
    private final IntBuffer drawBuffers = BufferUtils.createIntBuffer(8);
    private final FloatBuffer clear = BufferUtils.createFloatBuffer(16);
    private final IntBuffer integerClear = BufferUtils.createIntBuffer(4);
    private final int[] attachedTextures = new int[8];
    private int attachedDepth;
    private int framebuffer, width, height, drawLimit, textureLimit;
    long copyCount, mipmapCount, allocatedBytes;
    boolean worldClearOverride;

    ColorTargets(int[] formats, boolean[] retained) { this(formats, retained, new boolean[formats.length]); }
    ColorTargets(int[] formats, boolean[] retained, boolean[] mipmapped) {
        this(formats, retained, mipmapped, new float[COUNT][4], new TargetPlan(java.util.Collections.emptyMap()));
    }
    ColorTargets(int[] formats, boolean[] retained, boolean[] mipmapped, float[][] colors, TargetPlan plan) {
        this(formats, retained, mipmapped, new boolean[formats.length], colors, plan);
    }
    ColorTargets(int[] formats, boolean[] retained, boolean[] mipmapped, boolean[] nearest, float[][] colors, TargetPlan plan) {
        this.plan = plan;
        for (int i = 0; i < formats.length; i++) if (formats[i] != 0)
            descriptors[i] = new Descriptor(formats[i], retained[i], mipmapped[i], nearest != null && i < nearest.length && nearest[i], colors[i]);
    }
    int worldFormat() { return descriptors[0].effectiveFormat; }
    boolean isWorldMipmapped() { return isMipmapped(0); }
    boolean isMipmapped(int target) { return target >= 0 && target < COUNT && descriptors[target] != null && descriptors[target].mipmapped; }
    int side(int target) { return plan.alternate(target) ? 1 : 0; }
    int read(int target) { return read(target, false); }
    int read(int target, boolean useMipmaps) {
        return readSide(target, side(target), useMipmaps);
    }
    private int readSide(int target, int side, boolean useMipmaps) {
        Descriptor d = descriptors[target];
        if (d == null) return 0;
        if (!d.mipmapped) return d.textures[side];
        int filter = useMipmaps ? d.minFilter : d.magFilter;
        boolean generate = d.mipmapped && useMipmaps && d.dirty[side];
        int previous = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, d.textures[side]);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, filter);
        if (generate) {
            GL30.glGenerateMipmap(GL11.GL_TEXTURE_2D);
            if (!d.mipAllocated[side]) {
                int w = d.width, h = d.height;
                while (w > 1 || h > 1) {
                    w = Math.max(1, w / 2); h = Math.max(1, h / 2);
                    allocatedBytes += (long) w * h * bytesPerPixel(d.effectiveFormat);
                }
                d.mipAllocated[side] = true;
            }
            d.dirty[side] = false;
            mipmapCount++;
        }
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, previous);
        return d.textures[side];
    }
    void resetHistory() { width = 0; }
    void beginFrame(int newWidth, int newHeight) {
        if (!worldClearOverride) {
            clear.clear();
            GL11.glGetFloat(GL11.GL_COLOR_CLEAR_VALUE, clear);
            for (int channel = 0; channel < 4; channel++) descriptors[0].clearColor[channel] = clear.get(channel);
            descriptors[0].clearColor[3] = 1.0f;
        }
        if (framebuffer == 0) {
            framebuffer = GL30.glGenFramebuffers();
            drawLimit = Math.min(8, GL11.glGetInteger(GL20.GL_MAX_DRAW_BUFFERS));
            textureLimit = GL11.glGetInteger(GL11.GL_MAX_TEXTURE_SIZE);
        }
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, framebuffer);
        detach();
        boolean resized = width != newWidth || height != newHeight;
        width = newWidth; height = newHeight;
        if (resized) { plan.reset(); allocatedBytes = 0; }
        GL11.glDrawBuffer(GL30.GL_COLOR_ATTACHMENT0);
        GL11.glColorMask(true, true, true, true);
        for (int target = 0; target < COUNT; target++) {
            Descriptor d = descriptors[target];
            if (d == null) continue;
            if (resized || d.textures[0] == 0) {
                d.width = plan.width(target, width, textureLimit); d.height = plan.height(target, height, textureLimit);
                for (int side = 0; side < 2; side++) { allocate(d, side); clear(d, side); }
                allocatedBytes += 2L * d.width * d.height * bytesPerPixel(d.effectiveFormat);
            } else if (d.clearEnabled) {
                clear(d, 0);
                clear(d, 1);
            }
        }
        attach(0, 0);
    }
    int[] outputSize(int[] targets, Framebuffer world, boolean terrain) {
        TargetPlan.validateOutputs(targets, drawLimit);
        int w = 0, h = 0;
        for (int target : targets) {
            if (target < 0) continue;
            Descriptor d = descriptors[target];
            if (d == null) throw new IllegalStateException("Unallocated target " + target);
            int tw = terrain && target == 0 ? world.framebufferWidth : d.width;
            int th = terrain && target == 0 ? world.framebufferHeight : d.height;
            if (w != 0 && (w != tw || h != th)) throw new IllegalStateException("Draw target dimensions differ");
            w = tw; h = th;
        }
        if (terrain && w != 0 && (w != world.framebufferWidth || h != world.framebufferHeight))
            throw new IllegalStateException("Geometry target dimensions differ from world depth");
        return new int[] {w == 0 ? width : w, h == 0 ? height : h};
    }
    void bindOutputs(int[] targets, Framebuffer world, boolean terrain) {
        outputSize(targets, world, terrain);
        if (terrain && targets.length == 1 && targets[0] == 0) {
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, world.framebufferObject);
            GL11.glDrawBuffer(GL30.GL_COLOR_ATTACHMENT0);
            GL30.glColorMaski(0, true, true, true, true);
            validateFramebuffer("world geometry output");
            return;
        }
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, framebuffer);
        detach();
        if (terrain) attachDepth(world.depthBuffer);
        drawBuffers.clear();
        for (int slot = 0; slot < targets.length; slot++) {
            int target = targets[slot];
            if (target < 0) { drawBuffers.put(GL11.GL_NONE); continue; }
            Descriptor d = descriptors[target];
            attach(slot, terrain && target == 0 ? world.framebufferTexture : d.textures[side(target) ^ (terrain ? 0 : 1)]);
            drawBuffers.put(GL30.GL_COLOR_ATTACHMENT0 + slot);
            GL30.glColorMaski(slot, true, true, true, true);
        }
        drawBuffers.flip(); GL20.glDrawBuffers(drawBuffers);
        boolean any = false;
        for (int target : targets) any |= target >= 0;
        if (!any) attach(0, descriptors[0].textures[side(0) ^ 1]);
        validateFramebuffer("pass outputs");
    }
    void snapshotGeometry(int mask, int[] outputs, Framebuffer world) {
        if ((mask & 1) != 0) copyWorld(world, true);
        for (int target : outputs) {
            if (target <= 0 || (mask & (1 << target)) == 0) continue;
            Descriptor d = descriptors[target];
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
            detach();
            attach(0, d.textures[side(target)]);
            attach(1, d.textures[side(target) ^ 1]);
            GL11.glReadBuffer(GL30.GL_COLOR_ATTACHMENT0);
            GL11.glDrawBuffer(GL30.GL_COLOR_ATTACHMENT1);
            validateFramebuffer("geometry read snapshot");
            GL30.glBlitFramebuffer(0, 0, d.width, d.height, 0, 0, d.width, d.height, GL11.GL_COLOR_BUFFER_BIT, GL11.GL_NEAREST);
            d.dirty[side(target) ^ 1] = true;
            detach();
            copyCount++;
        }
    }
    int geometryRead(int target, int[] outputs) {
        if (target > 0) for (int output : outputs) if (output == target) return readSide(target, side(target) ^ 1, false);
        return read(target);
    }
    void finish(int[] targets, boolean terrain) { finish(null, targets, terrain); }
    void finish(String name, int[] targets, boolean terrain) {
        for (int target : targets) if (target >= 0) descriptors[target].dirty[side(target) ^ (terrain ? 0 : 1)] = true;
        if (!(terrain && targets.length == 1 && targets[0] == 0)) detach();
        if (!terrain) plan.finish(name, targets);
    }
    void copyWorld(Framebuffer world, boolean intoTargets) {
        Descriptor d = descriptors[0];
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, framebuffer); detach();
        attach(0, d.textures[side(0)]); GL11.glDrawBuffer(GL30.GL_COLOR_ATTACHMENT0);
        validateFramebuffer("world transfer");
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, intoTargets ? world.framebufferObject : framebuffer);
        GL11.glReadBuffer(GL30.GL_COLOR_ATTACHMENT0);
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, intoTargets ? framebuffer : world.framebufferObject);
        GL11.glDrawBuffer(GL30.GL_COLOR_ATTACHMENT0);
        GL30.glBlitFramebuffer(0, 0, intoTargets ? world.framebufferWidth : d.width,
                intoTargets ? world.framebufferHeight : d.height, 0, 0,
                intoTargets ? d.width : world.framebufferWidth, intoTargets ? d.height : world.framebufferHeight,
                GL11.GL_COLOR_BUFFER_BIT, GL11.GL_NEAREST);
        if (intoTargets) d.dirty[side(0)] = true;
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, framebuffer); detach(); copyCount++;
    }
    void delete() {
        for (Descriptor d : descriptors) if (d != null) for (int handle : d.textures) if (handle != 0) GL11.glDeleteTextures(handle);
        if (framebuffer != 0) GL30.glDeleteFramebuffers(framebuffer);
        framebuffer = 0;
    }
    private void allocate(Descriptor d, int side) {
        d.mipAllocated[side] = false;
        if (d.textures[side] == 0) d.textures[side] = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, d.textures[side]);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, d.minFilter);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, d.magFilter);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, d.requestedFormat, d.width, d.height, 0,
                pixelFormat(d.requestedFormat), pixelType(d.requestedFormat), (ByteBuffer) null);
        d.effectiveFormat = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_INTERNAL_FORMAT);
        if (d.effectiveFormat != d.requestedFormat) throw new IllegalStateException("Target format substitution: requested "
                + d.requestedFormat + ", effective " + d.effectiveFormat);
        attach(0, d.textures[side]); validateFramebuffer("format " + d.requestedFormat + " " + d.width + "x" + d.height);
    }
    private void clear(Descriptor d, int side) {
        attach(0, d.textures[side]); clear.clear(); clear.put(d.clearColor).flip();
        if (integerKind(d.effectiveFormat) == 0) GL30.glClearBuffer(GL11.GL_COLOR, 0, clear);
        else {
            integerClear.clear(); for (float value : d.clearColor) integerClear.put((int) value); integerClear.flip();
            if (integerKind(d.effectiveFormat) == 1) GL30.glClearBuffer(GL11.GL_COLOR, 0, integerClear);
            else GL30.glClearBufferu(GL11.GL_COLOR, 0, integerClear);
        }
        d.dirty[side] = true;
    }
    private void detach() {
        for (int slot = 0; slot < 8; slot++) attach(slot, 0);
        attachDepth(0);
    }
    private void attach(int slot, int handle) {
        if (attachedTextures[slot] != handle) {
            GL30.glFramebufferTexture2D(GL30.GL_DRAW_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0 + slot, GL11.GL_TEXTURE_2D, handle, 0);
            attachedTextures[slot] = handle;
        }
    }
    private void attachDepth(int handle) {
        if (attachedDepth != handle) {
            GL30.glFramebufferRenderbuffer(GL30.GL_DRAW_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT, GL30.GL_RENDERBUFFER, handle);
            attachedDepth = handle;
        }
    }
    private static void validateFramebuffer(String label) {
        int status = GL30.glCheckFramebufferStatus(GL30.GL_DRAW_FRAMEBUFFER);
        if (status != GL30.GL_FRAMEBUFFER_COMPLETE) throw new IllegalStateException("Incomplete shader framebuffer " + label + ": " + status);
    }
    static int pixelFormat(int internalFormat) {
        switch (internalFormat) {
            case GL30.GL_R8I: return GL30.GL_RED_INTEGER;
            case GL30.GL_R8UI: return GL30.GL_RED_INTEGER;
            case GL30.GL_R16I: return GL30.GL_RED_INTEGER;
            case GL30.GL_R16UI: return GL30.GL_RED_INTEGER;
            case GL30.GL_R32I: return GL30.GL_RED_INTEGER;
            case GL30.GL_R32UI: return GL30.GL_RED_INTEGER;
            case GL30.GL_RG8I: return GL30.GL_RG_INTEGER;
            case GL30.GL_RG8UI: return GL30.GL_RG_INTEGER;
            case GL30.GL_RG16I: return GL30.GL_RG_INTEGER;
            case GL30.GL_RG16UI: return GL30.GL_RG_INTEGER;
            case GL30.GL_RG32I: return GL30.GL_RG_INTEGER;
            case GL30.GL_RG32UI: return GL30.GL_RG_INTEGER;
            case GL30.GL_RGB8I: return GL30.GL_RGB_INTEGER;
            case GL30.GL_RGB8UI: return GL30.GL_RGB_INTEGER;
            case GL30.GL_RGB16I: return GL30.GL_RGB_INTEGER;
            case GL30.GL_RGB16UI: return GL30.GL_RGB_INTEGER;
            case GL30.GL_RGB32I: return GL30.GL_RGB_INTEGER;
            case GL30.GL_RGB32UI: return GL30.GL_RGB_INTEGER;
            case GL30.GL_RGBA8I: return GL30.GL_RGBA_INTEGER;
            case GL30.GL_RGBA8UI: return GL30.GL_RGBA_INTEGER;
            case GL30.GL_RGBA16I: return GL30.GL_RGBA_INTEGER;
            case GL30.GL_RGBA16UI: return GL30.GL_RGBA_INTEGER;
            case GL30.GL_RGBA32I: return GL30.GL_RGBA_INTEGER;
            case GL30.GL_RGBA32UI: return GL30.GL_RGBA_INTEGER;

            case GL30.GL_R8:
            case GL30.GL_R16:
            case GL30.GL_R16F:
            case GL30.GL_R32F:
            case GL31.GL_R8_SNORM:
            case GL31.GL_R16_SNORM:
                return GL11.GL_RED;
            case GL30.GL_RG8:
            case GL30.GL_RG16:
            case GL30.GL_RG16F:
            case GL30.GL_RG32F:
            case GL31.GL_RG8_SNORM:
            case GL31.GL_RG16_SNORM:
                return GL30.GL_RG;
            case GL11.GL_RGB8:
            case GL11.GL_RGB16:
            case GL30.GL_RGB16F:
            case GL30.GL_RGB32F:
            case GL30.GL_R11F_G11F_B10F:
            case GL31.GL_RGB8_SNORM:
            case GL31.GL_RGB16_SNORM:
                return GL11.GL_RGB;
            default:
                return GL11.GL_RGBA;
        }
    }

    static int pixelType(int internalFormat) {
        switch (internalFormat) {
            case GL30.GL_R8I: return GL11.GL_BYTE;
            case GL30.GL_R8UI: return GL11.GL_UNSIGNED_BYTE;
            case GL30.GL_R16I: return GL11.GL_SHORT;
            case GL30.GL_R16UI: return GL11.GL_UNSIGNED_SHORT;
            case GL30.GL_R32I: return GL11.GL_INT;
            case GL30.GL_R32UI: return GL11.GL_UNSIGNED_INT;
            case GL30.GL_RG8I: return GL11.GL_BYTE;
            case GL30.GL_RG8UI: return GL11.GL_UNSIGNED_BYTE;
            case GL30.GL_RG16I: return GL11.GL_SHORT;
            case GL30.GL_RG16UI: return GL11.GL_UNSIGNED_SHORT;
            case GL30.GL_RG32I: return GL11.GL_INT;
            case GL30.GL_RG32UI: return GL11.GL_UNSIGNED_INT;
            case GL30.GL_RGB8I: return GL11.GL_BYTE;
            case GL30.GL_RGB8UI: return GL11.GL_UNSIGNED_BYTE;
            case GL30.GL_RGB16I: return GL11.GL_SHORT;
            case GL30.GL_RGB16UI: return GL11.GL_UNSIGNED_SHORT;
            case GL30.GL_RGB32I: return GL11.GL_INT;
            case GL30.GL_RGB32UI: return GL11.GL_UNSIGNED_INT;
            case GL30.GL_RGBA8I: return GL11.GL_BYTE;
            case GL30.GL_RGBA8UI: return GL11.GL_UNSIGNED_BYTE;
            case GL30.GL_RGBA16I: return GL11.GL_SHORT;
            case GL30.GL_RGBA16UI: return GL11.GL_UNSIGNED_SHORT;
            case GL30.GL_RGBA32I: return GL11.GL_INT;
            case GL30.GL_RGBA32UI: return GL11.GL_UNSIGNED_INT;

            case GL30.GL_R16F:
            case GL30.GL_RG16F:
            case GL30.GL_RGB16F:
            case GL30.GL_RGBA16F:
            case GL30.GL_R32F:
            case GL30.GL_RG32F:
            case GL30.GL_RGB32F:
            case GL30.GL_RGBA32F:
            case GL30.GL_R11F_G11F_B10F:
                return GL11.GL_FLOAT;
            case GL31.GL_R8_SNORM:
            case GL31.GL_RG8_SNORM:
            case GL31.GL_RGB8_SNORM:
            case GL31.GL_RGBA8_SNORM:
                return GL11.GL_BYTE;
            case GL31.GL_R16_SNORM:
            case GL31.GL_RG16_SNORM:
            case GL31.GL_RGB16_SNORM:
            case GL31.GL_RGBA16_SNORM:
                return GL11.GL_SHORT;
            default:
                return GL11.GL_UNSIGNED_BYTE;
        }
    }

    static int parseFormat(String name) {
        switch (name) {
            case "R8I": return GL30.GL_R8I;
            case "R8UI": return GL30.GL_R8UI;
            case "R16I": return GL30.GL_R16I;
            case "R16UI": return GL30.GL_R16UI;
            case "R32I": return GL30.GL_R32I;
            case "R32UI": return GL30.GL_R32UI;
            case "RG8I": return GL30.GL_RG8I;
            case "RG8UI": return GL30.GL_RG8UI;
            case "RG16I": return GL30.GL_RG16I;
            case "RG16UI": return GL30.GL_RG16UI;
            case "RG32I": return GL30.GL_RG32I;
            case "RG32UI": return GL30.GL_RG32UI;
            case "RGB8I": return GL30.GL_RGB8I;
            case "RGB8UI": return GL30.GL_RGB8UI;
            case "RGB16I": return GL30.GL_RGB16I;
            case "RGB16UI": return GL30.GL_RGB16UI;
            case "RGB32I": return GL30.GL_RGB32I;
            case "RGB32UI": return GL30.GL_RGB32UI;
            case "RGBA8I": return GL30.GL_RGBA8I;
            case "RGBA8UI": return GL30.GL_RGBA8UI;
            case "RGBA16I": return GL30.GL_RGBA16I;
            case "RGBA16UI": return GL30.GL_RGBA16UI;
            case "RGBA32I": return GL30.GL_RGBA32I;
            case "RGBA32UI": return GL30.GL_RGBA32UI;

            case "RGBA8": return GL11.GL_RGBA8;
            case "RGB8": return GL11.GL_RGB8;
            case "R8": return GL30.GL_R8;
            case "RG8": return GL30.GL_RG8;
            case "R8_SNORM": return GL31.GL_R8_SNORM;
            case "RG8_SNORM": return GL31.GL_RG8_SNORM;
            case "RGB8_SNORM": return GL31.GL_RGB8_SNORM;
            case "RGBA8_SNORM": return GL31.GL_RGBA8_SNORM;
            case "R16_SNORM": return GL31.GL_R16_SNORM;
            case "RG16_SNORM": return GL31.GL_RG16_SNORM;
            case "RGB16_SNORM": return GL31.GL_RGB16_SNORM;
            case "RGBA16_SNORM": return GL31.GL_RGBA16_SNORM;
            case "RGB16": return GL11.GL_RGB16;
            case "RGBA16": return GL11.GL_RGBA16;
            case "R16": return GL30.GL_R16;
            case "RG16": return GL30.GL_RG16;
            case "R16F": return GL30.GL_R16F;
            case "RG16F": return GL30.GL_RG16F;
            case "RGB16F": return GL30.GL_RGB16F;
            case "RGBA16F": return GL30.GL_RGBA16F;
            case "R32F": return GL30.GL_R32F;
            case "RG32F": return GL30.GL_RG32F;
            case "RGB32F": return GL30.GL_RGB32F;
            case "RGBA32F": return GL30.GL_RGBA32F;
            case "R11F_G11F_B10F": return GL30.GL_R11F_G11F_B10F;
            case "RGB10_A2": return GL11.GL_RGB10_A2;
            default: return 0;
        }
    }

    static int integerKind(int format) {
        switch (format) {
            case GL30.GL_R8I: return 1;
            case GL30.GL_R8UI: return 2;
            case GL30.GL_R16I: return 1;
            case GL30.GL_R16UI: return 2;
            case GL30.GL_R32I: return 1;
            case GL30.GL_R32UI: return 2;
            case GL30.GL_RG8I: return 1;
            case GL30.GL_RG8UI: return 2;
            case GL30.GL_RG16I: return 1;
            case GL30.GL_RG16UI: return 2;
            case GL30.GL_RG32I: return 1;
            case GL30.GL_RG32UI: return 2;
            case GL30.GL_RGB8I: return 1;
            case GL30.GL_RGB8UI: return 2;
            case GL30.GL_RGB16I: return 1;
            case GL30.GL_RGB16UI: return 2;
            case GL30.GL_RGB32I: return 1;
            case GL30.GL_RGB32UI: return 2;
            case GL30.GL_RGBA8I: return 1;
            case GL30.GL_RGBA8UI: return 2;
            case GL30.GL_RGBA16I: return 1;
            case GL30.GL_RGBA16UI: return 2;
            case GL30.GL_RGBA32I: return 1;
            case GL30.GL_RGBA32UI: return 2;
            default: return 0;
        }
    }
    static int bytesPerPixel(int format) {
        switch (format) {
            case GL30.GL_R8I: return 1;
            case GL30.GL_R8UI: return 1;
            case GL30.GL_R16I: return 2;
            case GL30.GL_R16UI: return 2;
            case GL30.GL_R32I: return 4;
            case GL30.GL_R32UI: return 4;
            case GL30.GL_R8: return 1;
            case GL30.GL_R16: return 2;
            case GL30.GL_R16F: return 2;
            case GL30.GL_R32F: return 4;
            case GL30.GL_RG8I: return 2;
            case GL30.GL_RG8UI: return 2;
            case GL30.GL_RG16I: return 4;
            case GL30.GL_RG16UI: return 4;
            case GL30.GL_RG32I: return 8;
            case GL30.GL_RG32UI: return 8;
            case GL30.GL_RG8: return 2;
            case GL30.GL_RG16: return 4;
            case GL30.GL_RG16F: return 4;
            case GL30.GL_RG32F: return 8;
            case GL30.GL_RGB8I: return 3;
            case GL30.GL_RGB8UI: return 3;
            case GL30.GL_RGB16I: return 6;
            case GL30.GL_RGB16UI: return 6;
            case GL30.GL_RGB32I: return 12;
            case GL30.GL_RGB32UI: return 12;
            case GL11.GL_RGB8: return 3;
            case GL11.GL_RGB16: return 6;
            case GL30.GL_RGB16F: return 6;
            case GL30.GL_RGB32F: return 12;
            case GL30.GL_RGBA8I: return 4;
            case GL30.GL_RGBA8UI: return 4;
            case GL30.GL_RGBA16I: return 8;
            case GL30.GL_RGBA16UI: return 8;
            case GL30.GL_RGBA32I: return 16;
            case GL30.GL_RGBA32UI: return 16;
            case GL11.GL_RGBA8: return 4;
            case GL11.GL_RGBA16: return 8;
            case GL30.GL_RGBA16F: return 8;
            case GL30.GL_RGBA32F: return 16;
            case GL31.GL_R8_SNORM: return 1;
            case GL31.GL_RG8_SNORM: return 2;
            case GL31.GL_RGB8_SNORM: return 3;
            case GL31.GL_RGBA8_SNORM: return 4;
            case GL31.GL_R16_SNORM: return 2;
            case GL31.GL_RG16_SNORM: return 4;
            case GL31.GL_RGB16_SNORM: return 6;
            case GL31.GL_RGBA16_SNORM: return 8;
            default: return 4;
        }
    }
}

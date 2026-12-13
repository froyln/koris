package dev.froyln.koris.render;

import dev.froyln.koris.shaderpack.PackTexture;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL42;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class ImageResources {
    private static final long MAX_TOTAL_IMAGE_BYTES = 1024L * 1024L * 1024L;

    public static final class Spec {
        public final String imageName;
        public final String samplerName;
        public final int internalFormat;
        public final int pixelFormat;
        public final int pixelType;
        public final boolean clear;
        public final boolean relative;
        public final float relX;
        public final float relY;
        public final int width;
        public final int height;
        public final int depth;

        public Spec(String imageName, String samplerName, int internalFormat, int pixelFormat, int pixelType,
                    boolean clear, boolean relative, float relX, float relY, int width, int height, int depth) {
            this.imageName = imageName;
            this.samplerName = samplerName;
            this.internalFormat = internalFormat;
            this.pixelFormat = pixelFormat;
            this.pixelType = pixelType;
            this.clear = clear;
            this.relative = relative;
            this.relX = relX;
            this.relY = relY;
            this.width = width;
            this.height = height;
            this.depth = depth;
        }

        public static Spec parse(String imageName, String value) throws IOException {
            String[] p = value.trim().split("\\s+");
            if (p.length < 7) {
                throw new IOException("Invalid image declaration image." + imageName + ": " + value);
            }
            String sampler = p[0];
            int internalFmt;
            int pixFmt;
            int tryPix = tryPixelFormat(p[1]);
            int tryInt = tryImageFormat(p[2]);
            if (tryPix != 0 && tryInt != 0) {
                pixFmt = tryPix;
                internalFmt = tryInt;
            } else {
                internalFmt = parseImageFormat(imageName, p[1]);
                pixFmt = parsePixelFormat(imageName, p[2]);
            }
            int pixType = parsePixelType(imageName, p[3]);
            boolean clear = parseBool(imageName, p[4]);
            boolean relative = parseBool(imageName, p[5]);
            if (relative) {
                if (p.length < 8) {
                    throw new IOException("Relative image." + imageName + " requires X and Y scale");
                }
                float rx = parsePosFloat(imageName, p[6]);
                float ry = parsePosFloat(imageName, p[7]);
                return new Spec(imageName, sampler, internalFmt, pixFmt, pixType, clear, true, rx, ry, 0, 0, 1);
            } else {
                int w = parsePosInt(imageName, p[6]);
                int h = p.length >= 8 ? parsePosInt(imageName, p[7]) : 1;
                int d = p.length >= 9 ? parsePosInt(imageName, p[8]) : 1;
                if (w > 8192 || h > 8192 || d > 2048) {
                    throw new IOException("Image dimensions out of bounds for image." + imageName);
                }
                return new Spec(imageName, sampler, internalFmt, pixFmt, pixType, clear, false, 1.0f, 1.0f, w, h, d);
            }
        }

        private static boolean parseBool(String name, String s) throws IOException {
            if ("true".equalsIgnoreCase(s)) return true;
            if ("false".equalsIgnoreCase(s)) return false;
            throw new IOException("Expected boolean in image." + name + ": " + s);
        }

        private static int parsePosInt(String name, String s) throws IOException {
            try {
                int v = Integer.parseInt(s);
                if (v < 1) throw new IOException("Non-positive dimension in image." + name);
                return v;
            } catch (NumberFormatException e) {
                throw new IOException("Invalid integer in image." + name + ": " + s, e);
            }
        }

        private static float parsePosFloat(String name, String s) throws IOException {
            try {
                float v = Float.parseFloat(s);
                if (!Float.isFinite(v) || v <= 0.0f || v > 16.0f) {
                    throw new IOException("Invalid relative scale in image." + name + ": " + s);
                }
                return v;
            } catch (NumberFormatException e) {
                throw new IOException("Invalid float in image." + name + ": " + s, e);
            }
        }

        private static int tryImageFormat(String fmt) {
            try { return parseImageFormat("", fmt); } catch (IOException e) { return 0; }
        }

        private static int tryPixelFormat(String fmt) {
            try { return parsePixelFormat("", fmt); } catch (IOException e) { return 0; }
        }

        private static int parseImageFormat(String name, String fmt) throws IOException {
            switch (fmt.toUpperCase(Locale.ROOT)) {
                case "R8": return GL30.GL_R8;
                case "RG8": return GL30.GL_RG8;
                case "RGBA8": return GL11.GL_RGBA8;
                case "R16": return GL30.GL_R16;
                case "RG16": return GL30.GL_RG16;
                case "RGBA16": return GL11.GL_RGBA16;
                case "R16F": return GL30.GL_R16F;
                case "RG16F": return GL30.GL_RG16F;
                case "RGBA16F": return GL30.GL_RGBA16F;
                case "R32F": return GL30.GL_R32F;
                case "RG32F": return GL30.GL_RG32F;
                case "RGBA32F": return GL30.GL_RGBA32F;
                case "R11F_G11F_B10F": return GL30.GL_R11F_G11F_B10F;
                case "R8I": return GL30.GL_R8I;
                case "R16I": return GL30.GL_R16I;
                case "R32I": return GL30.GL_R32I;
                case "R8UI": return GL30.GL_R8UI;
                case "R16UI": return GL30.GL_R16UI;
                case "R32UI": return GL30.GL_R32UI;
                case "RG8I": return GL30.GL_RG8I;
                case "RG8UI": return GL30.GL_RG8UI;
                case "RG16I": return GL30.GL_RG16I;
                case "RG16UI": return GL30.GL_RG16UI;
                case "RG32I": return GL30.GL_RG32I;
                case "RG32UI": return GL30.GL_RG32UI;
                case "RGBA8I": return GL30.GL_RGBA8I;
                case "RGBA16I": return GL30.GL_RGBA16I;
                case "RGBA32I": return GL30.GL_RGBA32I;
                case "RGBA8UI": return GL30.GL_RGBA8UI;
                case "RGBA16UI": return GL30.GL_RGBA16UI;
                case "RGBA32UI": return GL30.GL_RGBA32UI;
                case "RGB10_A2": return GL11.GL_RGB10_A2;
                case "RGB10_A2UI": return org.lwjgl.opengl.GL33.GL_RGB10_A2UI;
                case "R8_SNORM": return org.lwjgl.opengl.GL31.GL_R8_SNORM;
                case "RG8_SNORM": return org.lwjgl.opengl.GL31.GL_RG8_SNORM;
                case "RGBA8_SNORM": return org.lwjgl.opengl.GL31.GL_RGBA8_SNORM;
                case "R16_SNORM": return org.lwjgl.opengl.GL31.GL_R16_SNORM;
                case "RG16_SNORM": return org.lwjgl.opengl.GL31.GL_RG16_SNORM;
                case "RGBA16_SNORM": return org.lwjgl.opengl.GL31.GL_RGBA16_SNORM;
                default: throw new IOException("Unsupported image format in image." + name + ": " + fmt);
            }
        }

        private static int parsePixelFormat(String name, String fmt) throws IOException {
            switch (fmt.toUpperCase(Locale.ROOT)) {
                case "RED": return GL11.GL_RED;
                case "RG": return GL30.GL_RG;
                case "RGB": return GL11.GL_RGB;
                case "RGBA": return GL11.GL_RGBA;
                case "RED_INTEGER": return GL30.GL_RED_INTEGER;
                case "RG_INTEGER": return GL30.GL_RG_INTEGER;
                case "RGB_INTEGER": return GL30.GL_RGB_INTEGER;
                case "RGBA_INTEGER": return GL30.GL_RGBA_INTEGER;
                default: throw new IOException("Unsupported image pixel format in image." + name + ": " + fmt);
            }
        }

        private static int parsePixelType(String name, String type) throws IOException {
            switch (type.toUpperCase(Locale.ROOT)) {
                case "UNSIGNED_BYTE": return GL11.GL_UNSIGNED_BYTE;
                case "BYTE": return GL11.GL_BYTE;
                case "UNSIGNED_SHORT": return GL11.GL_UNSIGNED_SHORT;
                case "SHORT": return GL11.GL_SHORT;
                case "UNSIGNED_INT": return GL11.GL_UNSIGNED_INT;
                case "INT": return GL11.GL_INT;
                case "HALF_FLOAT": return GL30.GL_HALF_FLOAT;
                case "FLOAT": return GL11.GL_FLOAT;
                default: throw new IOException("Unsupported image pixel type in image." + name + ": " + type);
            }
        }
    }

    private static final class Entry {
        final Spec spec;
        int handle;
        int curWidth;
        int curHeight;
        int curDepth;
        int glTarget;
        int previousTexture, previousLevel, previousLayer, previousAccess, previousFormat;
        boolean previousLayered;

        Entry(Spec spec) {
            this.spec = spec;
        }
    }

    private final Map<String, Entry> byImageName = new LinkedHashMap<>();
    private final Map<String, Entry> bySamplerName = new LinkedHashMap<>();
    private final List<Entry> ordered = new ArrayList<>();
    private int lastViewW;
    private int lastViewH;

    public ImageResources(Map<String, Spec> specs) {
        if (specs != null) {
            for (Spec spec : specs.values()) {
                Entry entry = new Entry(spec);
                byImageName.put(spec.imageName, entry);
                if (!spec.samplerName.equalsIgnoreCase("none")) {
                    bySamplerName.put(spec.samplerName, entry);
                }
                ordered.add(entry);
            }
        }
    }

    public boolean isEmpty() {
        return ordered.isEmpty();
    }

    public boolean hasImageOrSampler(String name) {
        return byImageName.containsKey(name) || bySamplerName.containsKey(name);
    }

    public int indexForSampler(String name) {
        for (int i = 0; i < ordered.size(); i++) {
            Entry e = ordered.get(i);
            if (e.spec.samplerName.equals(name) || e.spec.imageName.equals(name)) {
                return i;
            }
        }
        return -1;
    }

    public int textureHandle(int index) {
        return index >= 0 && index < ordered.size() ? ordered.get(index).handle : 0;
    }

    public int textureTarget(int index) {
        return index >= 0 && index < ordered.size() ? ordered.get(index).glTarget : GL11.GL_TEXTURE_2D;
    }

    public int specTarget(int index) {
        return index >= 0 && index < ordered.size() && ordered.get(index).spec.depth > 1
                ? GL12.GL_TEXTURE_3D : GL11.GL_TEXTURE_2D;
    }

    public int textureHandle(String name) {
        Entry e = byImageName.get(name);
        if (e == null) e = bySamplerName.get(name);
        return e == null ? 0 : e.handle;
    }

    public int textureTarget(String name) {
        Entry e = byImageName.get(name);
        if (e == null) e = bySamplerName.get(name);
        return e == null ? GL11.GL_TEXTURE_2D : e.glTarget;
    }

    public void ensureAllocated(int viewW, int viewH) {
        if (ordered.isEmpty()) {
            return;
        }
        boolean resized = (viewW != lastViewW || viewH != lastViewH);
        lastViewW = viewW;
        lastViewH = viewH;
        long totalBytes = 0L;
        for (Entry e : ordered) {
            int w = e.spec.relative ? Math.max(1, (int) Math.ceil(viewW * e.spec.relX)) : e.spec.width;
            int h = e.spec.relative ? Math.max(1, (int) Math.ceil(viewH * e.spec.relY)) : e.spec.height;
            int d = e.spec.depth;
            if (w > (MAX_TOTAL_IMAGE_BYTES - totalBytes) / 16L / h / d) {
                throw new IllegalStateException("Custom image GPU memory budget exceeded for image." + e.spec.imageName);
            }
            totalBytes += (long) w * h * d * 16L;
            if (e.handle == 0 || (e.spec.relative && resized && (w != e.curWidth || h != e.curHeight))) {
                int limit = GL11.glGetInteger(d > 1 ? GL12.GL_MAX_3D_TEXTURE_SIZE : GL11.GL_MAX_TEXTURE_SIZE);
                if (w > limit || h > limit || d > limit) {
                    throw new IllegalStateException("image." + e.spec.imageName + " dimensions "
                            + w + "x" + h + "x" + d + " exceed texture limit " + limit);
                }
                if (e.handle != 0) {
                    GL11.glDeleteTextures(e.handle);
                }
                e.handle = GL11.glGenTextures();
                e.curWidth = w;
                e.curHeight = h;
                e.curDepth = d;
                e.glTarget = d > 1 ? GL12.GL_TEXTURE_3D : GL11.GL_TEXTURE_2D;
                int bindingQuery = e.glTarget == GL12.GL_TEXTURE_3D ? GL12.GL_TEXTURE_BINDING_3D : GL11.GL_TEXTURE_BINDING_2D;
                int prevTex = GL11.glGetInteger(bindingQuery);
                GL11.glBindTexture(e.glTarget, e.handle);
                GL11.glTexParameteri(e.glTarget, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
                GL11.glTexParameteri(e.glTarget, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
                GL11.glTexParameteri(e.glTarget, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
                GL11.glTexParameteri(e.glTarget, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
                if (e.glTarget == GL12.GL_TEXTURE_3D) {
                    GL11.glTexParameteri(e.glTarget, GL12.GL_TEXTURE_WRAP_R, GL12.GL_CLAMP_TO_EDGE);
                    GL12.glTexImage3D(e.glTarget, 0, e.spec.internalFormat, w, h, d, 0,
                            e.spec.pixelFormat, e.spec.pixelType, (ByteBuffer) null);
                } else {
                    GL11.glTexImage2D(e.glTarget, 0, e.spec.internalFormat, w, h, 0,
                            e.spec.pixelFormat, e.spec.pixelType, (ByteBuffer) null);
                }
                GL11.glBindTexture(e.glTarget, prevTex);
            }
        }
    }

    private boolean bound;

    public void bindAll() {
        if (bound) return;
        for (int i = 0; i < ordered.size(); i++) {
            Entry e = ordered.get(i);
            e.previousTexture = GL30.glGetInteger(GL42.GL_IMAGE_BINDING_NAME, i);
            e.previousLevel = GL30.glGetInteger(GL42.GL_IMAGE_BINDING_LEVEL, i);
            e.previousLayered = GL30.glGetInteger(GL42.GL_IMAGE_BINDING_LAYERED, i) != 0;
            e.previousLayer = GL30.glGetInteger(GL42.GL_IMAGE_BINDING_LAYER, i);
            e.previousAccess = GL30.glGetInteger(GL42.GL_IMAGE_BINDING_ACCESS, i);
            e.previousFormat = GL30.glGetInteger(GL42.GL_IMAGE_BINDING_FORMAT, i);
        }
        bound = true;
        for (int i = 0; i < ordered.size(); i++) {
            Entry e = ordered.get(i);
            if (e.handle != 0) {
                GL42.glBindImageTexture(i, e.handle, 0, e.curDepth > 1, 0, GL15.GL_READ_WRITE, e.spec.internalFormat);
            }
        }
    }

    public void restoreBindings() {
        if (!bound) return;
        for (int i = 0; i < ordered.size(); i++) {
            Entry e = ordered.get(i);
            GL42.glBindImageTexture(i, e.previousTexture, e.previousLevel, e.previousLayered,
                    e.previousLayer, e.previousAccess, e.previousFormat);
        }
        bound = false;
    }

    public void clearFrame() {
        if (ordered.isEmpty()) {
            return;
        }
        boolean hasGl44 = org.lwjgl.opengl.GLContext.getCapabilities().OpenGL44;
        boolean hasArbClear = org.lwjgl.opengl.GLContext.getCapabilities().GL_ARB_clear_texture;
        for (Entry e : ordered) {
            if (!e.spec.clear || e.handle == 0) {
                continue;
            }
            if (hasGl44) {
                org.lwjgl.opengl.GL44.glClearTexImage(e.handle, 0, e.spec.pixelFormat, e.spec.pixelType, (ByteBuffer) null);
            } else if (hasArbClear) {
                org.lwjgl.opengl.ARBClearTexture.glClearTexImage(e.handle, 0, e.spec.pixelFormat, e.spec.pixelType, (ByteBuffer) null);
            } else {
                int bindingQuery = e.glTarget == GL12.GL_TEXTURE_3D ? GL12.GL_TEXTURE_BINDING_3D : GL11.GL_TEXTURE_BINDING_2D;
                int prevTex = GL11.glGetInteger(bindingQuery);
                int prevAlign = GL11.glGetInteger(GL11.GL_UNPACK_ALIGNMENT);
                GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 1);
                GL11.glBindTexture(e.glTarget, e.handle);
                long byteCount = (long) e.curWidth * e.curHeight * Math.max(1, e.curDepth) * 16L;
                ByteBuffer zeros = byteCount <= 64L * 1024L * 1024L ? BufferUtils.createByteBuffer((int) byteCount) : null;
                if (e.glTarget == GL12.GL_TEXTURE_3D) {
                    GL12.glTexImage3D(e.glTarget, 0, e.spec.internalFormat, e.curWidth, e.curHeight, e.curDepth, 0,
                            e.spec.pixelFormat, e.spec.pixelType, zeros);
                } else {
                    GL11.glTexImage2D(e.glTarget, 0, e.spec.internalFormat, e.curWidth, e.curHeight, 0,
                            e.spec.pixelFormat, e.spec.pixelType, zeros);
                }
                GL11.glBindTexture(e.glTarget, prevTex);
                GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, prevAlign);
            }
        }
    }

    public int unitFor(String imageName) {
        for (int i = 0; i < ordered.size(); i++) {
            Entry e = ordered.get(i);
            if (e.spec.imageName.equals(imageName)) {
                return i;
            }
        }
        return -1;
    }

    public void delete() {
        restoreBindings();
        for (Entry e : ordered) {
            if (e.handle != 0) {
                GL11.glDeleteTextures(e.handle);
                e.handle = 0;
            }
        }
    }
}

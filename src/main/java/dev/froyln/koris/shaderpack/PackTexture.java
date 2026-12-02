package dev.froyln.koris.shaderpack;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL30;

import java.io.IOException;
import java.util.Locale;

public final class PackTexture {
    public final String resourceLocation;
    public final byte[] pngBytes;
    public final boolean blur;
    public final boolean clamp;

    public final boolean raw;
    public final int glTarget;
    public final int internalFormat;
    public final int width;
    public final int height;
    public final int depth;
    public final int pixelFormat;
    public final int pixelType;

    private PackTexture(String resourceLocation, byte[] pngBytes, boolean blur, boolean clamp,
                        boolean raw, int glTarget, int internalFormat,
                        int width, int height, int depth, int pixelFormat, int pixelType) {
        this.resourceLocation = resourceLocation;
        this.pngBytes = pngBytes;
        this.blur = blur;
        this.clamp = clamp;
        this.raw = raw;
        this.glTarget = glTarget;
        this.internalFormat = internalFormat;
        this.width = width;
        this.height = height;
        this.depth = depth;
        this.pixelFormat = pixelFormat;
        this.pixelType = pixelType;
    }

    public static PackTexture minecraftResource(String location) {
        return new PackTexture(location, null, true, false, false, GL11.GL_TEXTURE_2D, GL11.GL_RGBA8, 0, 0, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE);
    }

    public static PackTexture packFile(byte[] pngBytes, boolean blur, boolean clamp) {
        return new PackTexture(null, pngBytes, blur, clamp, false, GL11.GL_TEXTURE_2D, GL11.GL_RGBA8, 0, 0, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE);
    }

    public static PackTexture rawFile(byte[] rawBytes, RawSpec spec, boolean blur, boolean clamp) throws IOException {
        long pixels = (long) spec.width * (long) Math.max(1, spec.height) * (long) Math.max(1, spec.depth);
        long needed = pixels * spec.bytesPerPixel;
        if (pixels <= 0 || pixels > 64L * 1024L * 1024L || needed > rawBytes.length) {
            throw new IOException("Raw texture data size mismatch: need " + needed + " bytes, got " + rawBytes.length);
        }
        return new PackTexture(null, rawBytes, blur, clamp, true,
                spec.glTarget, spec.internalFormat, spec.width, spec.height, spec.depth,
                spec.pixelFormat, spec.pixelType);
    }

    public static final class RawSpec {
        public final String path;
        public final int glTarget;
        public final int internalFormat;
        public final int width;
        public final int height;
        public final int depth;
        public final int pixelFormat;
        public final int pixelType;
        public final int bytesPerPixel;

        public RawSpec(String path, int glTarget, int internalFormat, int width, int height, int depth,
                       int pixelFormat, int pixelType, int bytesPerPixel) {
            this.path = path;
            this.glTarget = glTarget;
            this.internalFormat = internalFormat;
            this.width = width;
            this.height = height;
            this.depth = depth;
            this.pixelFormat = pixelFormat;
            this.pixelType = pixelType;
            this.bytesPerPixel = bytesPerPixel;
        }

        public static RawSpec parse(String key, String value) throws IOException {
            String[] parts = value.trim().split("\\s+");
            if (parts.length < 6) {
                throw new IOException("Invalid raw texture definition for " + key + ": " + value);
            }
            String path = parts[0];
            String typeName = parts[1].toUpperCase(Locale.ROOT);
            int target;
            int dims;
            if (typeName.equals("TEXTURE_1D")) {
                target = GL11.GL_TEXTURE_1D;
                dims = 1;
            } else if (typeName.equals("TEXTURE_2D")) {
                target = GL11.GL_TEXTURE_2D;
                dims = 2;
            } else if (typeName.equals("TEXTURE_3D")) {
                target = GL12.GL_TEXTURE_3D;
                dims = 3;
            } else {
                throw new IOException("Unsupported raw texture target in " + key + ": " + typeName);
            }
            int expectedParts = 3 + dims + 2;
            if (parts.length < expectedParts) {
                throw new IOException("Incomplete raw texture dimensions in " + key + ": " + value);
            }
            int internalFormat = parseInternalFormat(key, parts[2]);
            int w, h = 1, d = 1;
            try {
                w = Integer.parseInt(parts[3]);
                if (dims >= 2) h = Integer.parseInt(parts[4]);
                if (dims >= 3) d = Integer.parseInt(parts[5]);
            } catch (NumberFormatException e) {
                throw new IOException("Invalid raw texture dimensions in " + key, e);
            }
            if (w < 1 || h < 1 || d < 1 || w > 8192 || h > 8192 || d > 2048) {
                throw new IOException("Raw texture dimensions out of bounds in " + key);
            }
            int pixelFormat = parsePixelFormat(key, parts[3 + dims]);
            int pixelType = parsePixelType(key, parts[4 + dims]);
            int bpp = channelCount(pixelFormat) * componentSize(pixelType);
            return new RawSpec(path, target, internalFormat, w, h, d, pixelFormat, pixelType, bpp);
        }

        private static int parseInternalFormat(String key, String name) throws IOException {
            String u = name.toUpperCase(Locale.ROOT);
            switch (u) {
                case "R8": return GL30.GL_R8;
                case "RG8": return GL30.GL_RG8;
                case "RGB8": return GL11.GL_RGB8;
                case "RGBA8": return GL11.GL_RGBA8;
                case "R16": return GL30.GL_R16;
                case "RG16": return GL30.GL_RG16;
                case "RGB16": return GL11.GL_RGB16;
                case "RGBA16": return GL11.GL_RGBA16;
                case "R16F": return GL30.GL_R16F;
                case "RG16F": return GL30.GL_RG16F;
                case "RGB16F": return GL30.GL_RGB16F;
                case "RGBA16F": return GL30.GL_RGBA16F;
                case "R32F": return GL30.GL_R32F;
                case "RG32F": return GL30.GL_RG32F;
                case "RGB32F": return GL30.GL_RGB32F;
                case "RGBA32F": return GL30.GL_RGBA32F;
                case "R11F_G11F_B10F": return GL30.GL_R11F_G11F_B10F;
                case "R8UI": return GL30.GL_R8UI;
                case "R16UI": return GL30.GL_R16UI;
                case "R32UI": return GL30.GL_R32UI;
                case "RGBA8UI": return GL30.GL_RGBA8UI;
                default: throw new IOException("Unsupported raw texture internal format in " + key + ": " + name);
            }
        }

        private static int parsePixelFormat(String key, String name) throws IOException {
            switch (name.toUpperCase(Locale.ROOT)) {
                case "RED": return GL11.GL_RED;
                case "RG": return GL30.GL_RG;
                case "RGB": return GL11.GL_RGB;
                case "RGBA": return GL11.GL_RGBA;
                case "RED_INTEGER": return GL30.GL_RED_INTEGER;
                case "RG_INTEGER": return GL30.GL_RG_INTEGER;
                case "RGB_INTEGER": return GL30.GL_RGB_INTEGER;
                case "RGBA_INTEGER": return GL30.GL_RGBA_INTEGER;
                default: throw new IOException("Unsupported raw pixel format in " + key + ": " + name);
            }
        }

        private static int parsePixelType(String key, String name) throws IOException {
            switch (name.toUpperCase(Locale.ROOT)) {
                case "UNSIGNED_BYTE": return GL11.GL_UNSIGNED_BYTE;
                case "BYTE": return GL11.GL_BYTE;
                case "UNSIGNED_SHORT": return GL11.GL_UNSIGNED_SHORT;
                case "SHORT": return GL11.GL_SHORT;
                case "UNSIGNED_INT": return GL11.GL_UNSIGNED_INT;
                case "INT": return GL11.GL_INT;
                case "HALF_FLOAT": return GL30.GL_HALF_FLOAT;
                case "FLOAT": return GL11.GL_FLOAT;
                default: throw new IOException("Unsupported raw pixel type in " + key + ": " + name);
            }
        }

        private static int channelCount(int fmt) {
            if (fmt == GL11.GL_RED || fmt == GL30.GL_RED_INTEGER) return 1;
            if (fmt == GL30.GL_RG || fmt == GL30.GL_RG_INTEGER) return 2;
            if (fmt == GL11.GL_RGB || fmt == GL30.GL_RGB_INTEGER) return 3;
            return 4;
        }

        private static int componentSize(int type) {
            if (type == GL11.GL_UNSIGNED_BYTE || type == GL11.GL_BYTE) return 1;
            if (type == GL11.GL_UNSIGNED_SHORT || type == GL11.GL_SHORT || type == GL30.GL_HALF_FLOAT) return 2;
            return 4;
        }
    }
}

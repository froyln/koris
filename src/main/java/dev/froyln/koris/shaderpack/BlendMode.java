package dev.froyln.koris.shaderpack;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;

import java.io.IOException;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

public final class BlendMode {
    public static final BlendMode OFF = new BlendMode(true, 0, 0, 0, 0);

    private static final Map<String, Integer> FACTORS = new HashMap<>();

    static {
        FACTORS.put("ZERO", GL11.GL_ZERO);
        FACTORS.put("ONE", GL11.GL_ONE);
        FACTORS.put("SRC_COLOR", GL11.GL_SRC_COLOR);
        FACTORS.put("ONE_MINUS_SRC_COLOR", GL11.GL_ONE_MINUS_SRC_COLOR);
        FACTORS.put("DST_COLOR", GL11.GL_DST_COLOR);
        FACTORS.put("ONE_MINUS_DST_COLOR", GL11.GL_ONE_MINUS_DST_COLOR);
        FACTORS.put("SRC_ALPHA", GL11.GL_SRC_ALPHA);
        FACTORS.put("ONE_MINUS_SRC_ALPHA", GL11.GL_ONE_MINUS_SRC_ALPHA);
        FACTORS.put("DST_ALPHA", GL11.GL_DST_ALPHA);
        FACTORS.put("ONE_MINUS_DST_ALPHA", GL11.GL_ONE_MINUS_DST_ALPHA);
        FACTORS.put("CONSTANT_COLOR", 0x8001);
        FACTORS.put("ONE_MINUS_CONSTANT_COLOR", 0x8002);
        FACTORS.put("CONSTANT_ALPHA", 0x8003);
        FACTORS.put("ONE_MINUS_CONSTANT_ALPHA", 0x8004);
        FACTORS.put("SRC_ALPHA_SATURATE", GL11.GL_SRC_ALPHA_SATURATE);
    }

    public final boolean off;
    public final int srcRgb;
    public final int dstRgb;
    public final int srcAlpha;
    public final int dstAlpha;

    public BlendMode(boolean off, int srcRgb, int dstRgb, int srcAlpha, int dstAlpha) {
        this.off = off;
        this.srcRgb = srcRgb;
        this.dstRgb = dstRgb;
        this.srcAlpha = srcAlpha;
        this.dstAlpha = dstAlpha;
    }

    public static BlendMode parse(String key, String value) throws IOException {
        String trimmed = value == null ? "" : value.trim();
        if (trimmed.equalsIgnoreCase("off")) {
            return OFF;
        }
        String[] parts = trimmed.split("\\s+");
        if (parts.length == 2) {
            int src = parseFactor(key, parts[0]);
            int dst = parseFactor(key, parts[1]);
            return new BlendMode(false, src, dst, src, dst);
        }
        if (parts.length == 4) {
            return new BlendMode(false,
                    parseFactor(key, parts[0]),
                    parseFactor(key, parts[1]),
                    parseFactor(key, parts[2]),
                    parseFactor(key, parts[3]));
        }
        throw new IOException("Invalid blend mode in " + key + ": " + value);
    }

    private static int parseFactor(String key, String token) throws IOException {
        Integer factor = FACTORS.get(token.toUpperCase(Locale.ROOT));
        if (factor == null) {
            throw new IOException("Unknown blend factor in " + key + ": " + token);
        }
        return factor;
    }
}

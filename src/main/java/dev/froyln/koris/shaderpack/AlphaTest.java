package dev.froyln.koris.shaderpack;

import org.lwjgl.opengl.GL11;

import java.io.IOException;
import java.util.Locale;

public final class AlphaTest {
    public static final AlphaTest OFF = new AlphaTest(false, GL11.GL_ALWAYS, 0.0f);

    public final boolean enabled;
    public final int func;
    public final float reference;

    private AlphaTest(boolean enabled, int func, float reference) {
        this.enabled = enabled;
        this.func = func;
        this.reference = reference;
    }

    public static AlphaTest parse(String key, String raw) throws IOException {
        String value = raw.trim();
        if (value.equalsIgnoreCase("off") || value.equalsIgnoreCase("false")) {
            return OFF;
        }
        String[] parts = value.split("\\s+");
        if (parts.length == 1 && parts[0].equalsIgnoreCase("ALWAYS")) {
            return new AlphaTest(true, GL11.GL_ALWAYS, 0.0f);
        }
        if (parts.length == 1 && parts[0].equalsIgnoreCase("NEVER")) {
            return new AlphaTest(true, GL11.GL_NEVER, 0.0f);
        }
        if (parts.length != 2) {
            throw new IOException("Invalid alphaTest setting for " + key + ": " + raw);
        }
        int func = parseFunc(key, parts[0]);
        float ref;
        try {
            ref = Float.parseFloat(parts[1]);
        } catch (NumberFormatException e) {
            throw new IOException("Invalid alphaTest reference for " + key + ": " + raw, e);
        }
        if (!Float.isFinite(ref)) {
            throw new IOException("Invalid alphaTest reference for " + key + ": " + raw);
        }
        return new AlphaTest(true, func, ref);
    }

    private static int parseFunc(String key, String name) throws IOException {
        switch (name.toUpperCase(Locale.ROOT)) {
            case "NEVER": return GL11.GL_NEVER;
            case "LESS": return GL11.GL_LESS;
            case "EQUAL": return GL11.GL_EQUAL;
            case "LEQUAL": return GL11.GL_LEQUAL;
            case "GREATER": return GL11.GL_GREATER;
            case "NOTEQUAL": return GL11.GL_NOTEQUAL;
            case "GEQUAL": return GL11.GL_GEQUAL;
            case "ALWAYS": return GL11.GL_ALWAYS;
            default: throw new IOException("Invalid alphaTest function for " + key + ": " + name);
        }
    }
}

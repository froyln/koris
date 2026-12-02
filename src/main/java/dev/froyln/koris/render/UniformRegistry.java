package dev.froyln.koris.render;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

final class UniformRegistry {
    enum Frequency { FRAME, DRAW, CONSTANT }
    enum Reset { CAPTURE_CURRENT, ZERO, NONE }
    enum Scope { WORLD, CAMERA, GEOMETRY, SHADOW, TEXTURE, GEOMETRY_TEXTURE, SHADOW_TEXTURE }

    static final class Entry {
        final String name;
        final String canonical;
        final int type;
        final Scope scope;
        final Frequency frequency;
        final Reset reset;
        final String defaultValue;

        Entry(String name, String canonical, int type, Scope scope, Frequency frequency,
              Reset reset, String defaultValue) {
            this.name = name;
            this.canonical = canonical;
            this.type = type;
            this.scope = scope;
            this.frequency = frequency;
            this.reset = reset;
            this.defaultValue = defaultValue;
        }
    }

    private static final Map<String, Entry> ENTRIES;

    static {
        Map<String, Entry> entries = new LinkedHashMap<>();
        for (WorldUniforms.Input input : WorldUniforms.Input.values()) {
            boolean constant = input.name().equals("darknessFactor") || input.name().equals("darknessLightFactor")
                    || input.name().equals("playerMood");
            add(entries, input.name(), input.name(), input.type, Scope.WORLD,
                    constant ? Frequency.CONSTANT : Frequency.FRAME,
                    constant ? Reset.NONE : Reset.CAPTURE_CURRENT, constant ? "0" : "capture before upload");
        }
        for (String name : new String[] {"gbufferModelView", "gbufferModelViewInverse", "gbufferProjection",
                "gbufferProjectionInverse", "gbufferPreviousModelView", "gbufferPreviousProjection"}) {
            standard(entries, name, GL20.GL_FLOAT_MAT4, Scope.CAMERA);
        }
        for (String name : new String[] {"cameraPosition", "previousCameraPosition", "cameraPositionFract",
                "previousCameraPositionFract"}) standard(entries, name, GL20.GL_FLOAT_VEC3, Scope.CAMERA);
        for (String name : new String[] {"cameraPositionInt", "previousCameraPositionInt"}) {
            standard(entries, name, GL20.GL_INT_VEC3, Scope.CAMERA);
        }
        add(entries, "frameCounter", "frameCounter", GL11.GL_INT, Scope.CAMERA, Frequency.FRAME, Reset.ZERO, "0");
        add(entries, "frameTimeCounter", "frameTimeCounter", GL11.GL_FLOAT, Scope.CAMERA, Frequency.FRAME, Reset.ZERO, "0");
        add(entries, "frameTime", "frameTime", GL11.GL_FLOAT, Scope.CAMERA, Frequency.FRAME, Reset.CAPTURE_CURRENT, "0.016");
        for (String name : new String[] {"instanceId", "entityId", "blockEntityId", "currentRenderedItemId"}) {
            add(entries, name, name, GL11.GL_INT, Scope.GEOMETRY, Frequency.DRAW, Reset.NONE,
                    name.equals("instanceId") ? "0" : "-1");
        }
        add(entries, "entityColor", "entityColor", GL20.GL_FLOAT_VEC4, Scope.GEOMETRY,
                Frequency.DRAW, Reset.NONE, "0,0,0,0");
        for (String name : new String[] {"shadowProjection", "shadowProjectionInverse", "shadowModelView",
                "shadowModelViewInverse"}) standard(entries, name, GL20.GL_FLOAT_MAT4, Scope.SHADOW);
        texture(entries, "texture", "texture", Scope.TEXTURE);
        texture(entries, "tex", "texture", Scope.TEXTURE);
        texture(entries, "gtexture", "texture", Scope.TEXTURE);
        texture(entries, "gdepthtex", "depthtex0", Scope.TEXTURE);
        texture(entries, "lightmap", "lightmap", Scope.GEOMETRY_TEXTURE);
        for (String name : new String[] {"noisetex", "normals", "specular", "depthtex0", "depthtex1", "depthtex2"}) {
            texture(entries, name, name, Scope.TEXTURE);
        }
        for (int i = 0; i < 32; i++) texture(entries, "colortex" + i, "colortex" + i, Scope.TEXTURE);
        String[] aliases = {"gcolor", "gdepth", "gnormal", "composite", "gaux1", "gaux2", "gaux3", "gaux4"};
        for (int i = 0; i < aliases.length; i++) texture(entries, aliases[i], "colortex" + i, Scope.TEXTURE);
        for (String name : new String[] {"shadowtex0", "shadowtex1"}) {
            texture(entries, name, name, Scope.SHADOW_TEXTURE);
        }
        for (int i = 0; i < 8; i++) {
            texture(entries, "shadowcolor" + i, "shadowcolor" + i, Scope.SHADOW_TEXTURE);
        }
        texture(entries, "watershadow", "shadowtex0", Scope.SHADOW_TEXTURE);
        texture(entries, "shadow", "shadowtex0", Scope.SHADOW_TEXTURE);
        texture(entries, "shadowcolor", "shadowcolor0", Scope.SHADOW_TEXTURE);
        for (int i = 0; i < 2; i++) {
            add(entries, "shadowtex" + i + "HW", "shadowtex" + i, GL20.GL_SAMPLER_2D_SHADOW,
                    Scope.SHADOW_TEXTURE, Frequency.DRAW, Reset.NONE, "owned comparison texture");
        }
        ENTRIES = Collections.unmodifiableMap(entries);
    }

    private static void standard(Map<String, Entry> entries, String name, int type, Scope scope) {
        add(entries, name, name, type, scope, Frequency.FRAME, Reset.CAPTURE_CURRENT, "capture before upload");
    }

    private static void texture(Map<String, Entry> entries, String name, String canonical, Scope scope) {
        add(entries, name, canonical, GL20.GL_SAMPLER_2D, scope, Frequency.DRAW, Reset.NONE, "owned texture");
    }

    private static void add(Map<String, Entry> entries, String name, String canonical, int type, Scope scope,
                            Frequency frequency, Reset reset, String defaultValue) {
        if (entries.put(name, new Entry(name, canonical, type, scope, frequency, reset, defaultValue)) != null) {
            throw new IllegalStateException("Duplicate uniform: " + name);
        }
    }

    static Map<String, Entry> entries() { return ENTRIES; }

    static String samplerName(String name, boolean waterShadow) {
        if (name.equals("shadow") && waterShadow) return "shadowtex1";
        Entry entry = ENTRIES.get(name);
        return entry == null ? name : entry.canonical;
    }

    static boolean supports(String name, int type, boolean geometry, boolean shadows) {
        Entry entry = ENTRIES.get(name);
        if (entry == null || ((entry.scope == Scope.GEOMETRY || entry.scope == Scope.GEOMETRY_TEXTURE) && !geometry)
                || ((entry.scope == Scope.SHADOW || entry.scope == Scope.SHADOW_TEXTURE) && !shadows)) return false;
        if (entry.type == type) return true;
        if (entry.canonical.startsWith("colortex")) {
            return type == GL30.GL_INT_SAMPLER_2D || type == GL30.GL_UNSIGNED_INT_SAMPLER_2D;
        }
        return entry.canonical.startsWith("shadowtex") && type == GL20.GL_SAMPLER_2D_SHADOW;
    }

    private UniformRegistry() { }
}

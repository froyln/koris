package dev.froyln.koris.shaderpack;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class PackEnvironment {
    private static final Pattern VERSION = Pattern.compile("^(\\d+)\\.(\\d+)");
    public final int glVersion;
    public final int glslVersion;
    public final String vendor;
    public final int dimension;
    public final String dimensionName;
    public final String providerClass;
    public final boolean liveContext;
    public final Set<String> extensions;
    public final Map<String, Integer> limits;
    public final Map<String, String> defines;

    public PackEnvironment(int glVersion, int glslVersion, String vendor, int dimension,
                           boolean liveContext, Set<String> extensions, Map<String, Integer> limits) {
        this(glVersion, glslVersion, vendor, dimension,
                DimensionPrograms.defaultDimensionName(dimension),
                liveContext ? "unknown" : "offline",
                liveContext, extensions, limits);
    }

    public PackEnvironment(int glVersion, int glslVersion, String vendor,
                           int dimension, String dimensionName, String providerClass,
                           boolean liveContext, Set<String> extensions, Map<String, Integer> limits) {
        this.glVersion = Math.max(0, glVersion);
        this.glslVersion = Math.max(0, glslVersion);
        this.vendor = vendor == null ? "unknown" : vendor;
        this.dimension = dimension;
        this.dimensionName = dimensionName == null || dimensionName.isEmpty()
                ? DimensionPrograms.defaultDimensionName(dimension) : dimensionName;
        this.providerClass = providerClass == null || providerClass.isEmpty()
                ? (liveContext ? "unknown" : "offline") : providerClass;
        this.liveContext = liveContext;
        this.extensions = Collections.unmodifiableSet(new LinkedHashSet<>(extensions));
        this.limits = Collections.unmodifiableMap(new LinkedHashMap<>(limits));
        this.defines = Collections.unmodifiableMap(ShaderPreprocessor.systemDefines(this.glVersion, this.glslVersion, vendor));
    }

    public static PackEnvironment offline(int glVersion, int glslVersion) {
        return offline(glVersion, glslVersion, 0);
    }

    public static PackEnvironment offline(int glVersion, int glslVersion, int dimension) {
        return new PackEnvironment(glVersion, glslVersion, null, dimension,
                DimensionPrograms.defaultDimensionName(dimension), "offline",
                false, Collections.emptySet(), Collections.emptyMap());
    }

    public static PackEnvironment offline(int glVersion, int glslVersion, int dimension,
                                          String dimensionName, String providerClass) {
        return new PackEnvironment(glVersion, glslVersion, null, dimension, dimensionName, providerClass,
                false, Collections.emptySet(), Collections.emptyMap());
    }

    public PackEnvironment withDimension(int newDimension, String newDimensionName, String newProviderClass) {
        return new PackEnvironment(glVersion, glslVersion, vendor, newDimension, newDimensionName, newProviderClass,
                liveContext, extensions, limits);
    }

    public static int parseVersion(String text) {
        if (text == null) {
            return 0;
        }
        Matcher match = VERSION.matcher(text.trim());
        if (!match.find()) {
            return 0;
        }
        try {
            int major = Integer.parseInt(match.group(1));
            String minor = match.group(2);
            int value = Integer.parseInt(minor);
            return major > 0 && major < 100 && value < 100
                    ? major * 100 + (minor.length() == 1 ? value * 10 : value) : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static final class Requirement {
        final int version;
        final String extension;

        Requirement(int version, String extension) {
            this.version = version;
            this.extension = extension;
        }
    }

    private static final Map<String, Requirement> REQUIREMENTS = new java.util.HashMap<>();
    static {
        REQUIREMENTS.put("COMPUTE_SHADERS", new Requirement(430, "GL_ARB_compute_shader"));
        REQUIREMENTS.put("SSBO", new Requirement(430, "GL_ARB_shader_storage_buffer_object"));
        REQUIREMENTS.put("CUSTOM_IMAGES", new Requirement(420, "GL_ARB_shader_image_load_store"));
        REQUIREMENTS.put("PER_BUFFER_BLENDING", new Requirement(400, "GL_ARB_draw_buffers_blend"));
        REQUIREMENTS.put("SEPARATE_HARDWARE_SAMPLERS", new Requirement(330, "GL_ARB_sampler_objects"));
        REQUIREMENTS.put("GEOMETRY_SHADERS", new Requirement(320, "GL_ARB_geometry_shader4"));
        REQUIREMENTS.put("TESSELLATION_SHADERS", new Requirement(400, "GL_ARB_tessellation_shader"));
    }

    public boolean hardwareSupports(String feature) {
        Requirement requirement = REQUIREMENTS.get(feature);
        if (requirement == null) return glVersion >= 300 && glslVersion > 0;
        return glVersion >= requirement.version || extensions.contains(requirement.extension);
    }

    String hardwareRequirement(String feature) {
        Requirement requirement = REQUIREMENTS.get(feature);
        String needed = requirement == null ? "OpenGL 3.0 and GLSL"
                : "OpenGL " + versionString(requirement.version) + " or " + requirement.extension;
        return needed + " (detected GL=" + glVersion + ", GLSL=" + glslVersion + ")";
    }

    private static String versionString(int version) {
        return version / 100 + "." + (version / 10 % 10);
    }

    @Override
    public String toString() {
        return "MC=" + ShaderPreprocessor.MC_VERSION + ", GL=" + glVersion + ", GLSL=" + glslVersion
                + ", vendor=" + vendor + ", dimension=" + dimension + " (" + dimensionName + ", provider=" + providerClass + ")"
                + ", live=" + liveContext + ", extensions=" + extensions + ", limits=" + limits;
    }
}

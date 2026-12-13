package dev.froyln.koris.shaderpack;

import java.io.IOException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.TreeSet;

public final class PackDiagnostics {
    private static final String FEATURES = " SEPARATE_HARDWARE_SAMPLERS HIGHER_SHADOWCOLOR CUSTOM_IMAGES"
            + " PER_BUFFER_BLENDING COMPUTE_SHADERS TESSELLATION_SHADERS ENTITY_TRANSLUCENT REVERSED_CULLING"
            + " BLOCK_EMISSION_ATTRIBUTE CAN_DISABLE_WEATHER SSBO FADE_VARIABLE TEXTURE_FILTERING ";
    private static final String SOFTWARE_FEATURES = " SEPARATE_HARDWARE_SAMPLERS HIGHER_SHADOWCOLOR"
            + " CUSTOM_IMAGES PER_BUFFER_BLENDING COMPUTE_SHADERS"
            + " ENTITY_TRANSLUCENT CAN_DISABLE_WEATHER SSBO ";
    private final Map<String, String> properties = new LinkedHashMap<>();
    private final Map<String, String> features = new LinkedHashMap<>();
    private final Map<String, String> sources = new LinkedHashMap<>();
    private final TreeSet<String> enabledFeatureDefines = new TreeSet<>();
    public final PackEnvironment environment;
    public String programSet;
    public String activeProfile;
    public long loadNanos;
    public int rawBytes;
    public int expandedCharacters;
    public int cachedFiles;
    public int cachedBytes;
    public int cacheHits;
    public int cacheMisses;

    public double cacheHitRate() {
        int total = cacheHits + cacheMisses;
        return total == 0 ? 0.0 : (double) cacheHits / total;
    }

    public PackDiagnostics(PackEnvironment environment) {
        this.environment = environment;
    }

    void inspect(Properties input) {
        for (String key : new TreeSet<>(input.stringPropertyNames())) {
            String status;
            if (key.equals("screen") || key.startsWith("screen.") || key.equals("sliders") || key.startsWith("profile.")) {
                status = "implemented (options/profiles)";
            } else if (key.equals("iris.features.required") || key.equals("iris.features.optional")) {
                status = "implemented (negotiation)";
            } else if (key.equals("prepareBeforeShadow")) {
                status = "implemented (raster scheduling)";
            } else if (key.equals("breaksAnisotropy")) {
                status = "implemented (neutral: legacy atlas has no anisotropy path)";
            } else if (key.startsWith("flip.") || key.startsWith("size.buffer.")) {
                status = "implemented (validated target plan)";
            } else if (key.matches("(?:vignette|sun|sun\\.enabled|moon|moon\\.enabled|stars|stars\\.enabled|sky|sky\\.enabled|clouds\\.enabled|handDepthMul|renderResMul|shadowResMul|antialiasingLevel|normalMapEnabled|specularMapEnabled|tweakBlockDamage|shadowClipFrustrum|shadowClipFrustum|weather|separateAo|oldLighting|oldHandLight|dynamicHandLight|underwaterOverlay|beacon\\.beam\\.depth|rain\\.depth|clouds|fog|texture\\.noise|particles\\.ordering|particles\\.before\\.deferred|frustum\\.culling|occlusion\\.culling|shadow\\.culling|supportsColorCorrection|moonPhase|separateEntityDraws|skipAllRendering|fallbackTex|allowConcurrentCompute|dhClouds|voxelizeLightBlocks|endFlashShadows|backFace\\.(?:solid|cutout|cutoutMipped|translucent))")
                    || key.startsWith("dhShadow.") || key.startsWith("photonics.") || key.startsWith("voxy.")
                    || key.startsWith("version.") || key.startsWith("coloring.")) {
                status = "implemented (existing raster subset)";
            } else if (key.matches("(?:uniform|variable)\\.(?:float|int|bool|vec[234])\\.[A-Za-z_]\\w*")) {
                status = "implemented (existing expression subset)";
            } else if (key.matches("texture\\.(?:gbuffers|setup|begin|prepare|shadow|shadowcomp|deferred|composite)\\.[A-Za-z0-9_.]+")
                    || key.matches("customTexture\\.[A-Za-z0-9_]+")
                    || key.matches("image\\.[A-Za-z0-9_]+")
                    || key.matches("bufferObject\\.[0-9]+")
                    || key.matches("indirect\\.[A-Za-z0-9_]+")
                    || key.matches("alphaTest\\.(?:program\\.)?(?:world[A-Za-z0-9_-]+/)?[A-Za-z0-9_]+")
                    || key.matches("blend\\.(?:program\\.)?(?:world[A-Za-z0-9_-]+/)?[A-Za-z0-9_]+(?:\\.colortex[0-9]{1,2})?")
                    || key.matches("scale\\.(?:program\\.)?(?:world[A-Za-z0-9_-]+/)?(?:setup|begin|prepare|deferred|composite)(?:[1-9][0-9]?)?")
                    || key.matches("program\\..+\\.enabled")) {
                status = "implemented (validated subset)";
            } else if (key.matches("shadow(?:Entities|Player|BlockEntities|Terrain|Translucent)")) {
                status = "implemented (shadow casters)";
            } else {
                status = "ignored (unknown property)";
            }
            properties.put(key, status);
        }
    }

    void negotiate(Properties input) throws IOException {
        String failure = null;
        for (String kind : new String[] {"required", "optional"}) {
            String names = input.getProperty("iris.features." + kind, "").trim();
            if (names.isEmpty()) {
                continue;
            }
            for (String name : names.split("\\s+")) {
                String canonical = name.toUpperCase(Locale.ROOT);
                if (canonical.equals("TESSELATION_SHADERS")) {
                    canonical = "TESSELLATION_SHADERS";
                }
                boolean known = FEATURES.contains(" " + canonical + " ");
                boolean sw = SOFTWARE_FEATURES.contains(" " + canonical + " ");
                boolean hw = known && environment.hardwareSupports(canonical);
                boolean usable = known && sw && hw;
                String status;
                if (!known) {
                    status = "unknown feature";
                } else if (usable) {
                    status = "usable";
                    enabledFeatureDefines.add("IRIS_FEATURE_" + canonical);
                } else if (!sw) {
                    status = "implementation unavailable; GPU=" + hw;
                } else {
                    status = "GPU capability unavailable";
                }
                features.put(kind + ":" + canonical, status);
                if (kind.equals("required") && !usable && failure == null) {
                    failure = "Unsupported required shader feature: " + canonical + " (" + status + ") in shaders.properties";
                    if (sw && !hw) failure += "; requires " + environment.hardwareRequirement(canonical);
                }
            }
        }
        if (failure != null) throw reject(failure);
    }

    public java.util.Set<String> enabledFeatureDefines() {
        return Collections.unmodifiableSet(enabledFeatureDefines);
    }

    void requireBehavior(Properties input) throws IOException {
        StringBuilder unavailable = new StringBuilder();
        for (Map.Entry<String, String> entry : properties.entrySet()) {
            String key = entry.getKey();
            if (key.equals("shadowLightBlockEntities") && !input.getProperty(key).trim().equals("false")) {
                if (unavailable.length() > 0) unavailable.append("; ");
                unavailable.append("Shader property ").append(key).append(": accepted syntax has no implemented behavior");
            }
        }
        if (unavailable.length() > 0) throw reject(unavailable.toString());
    }

    void rejectedProperty(String key) {
        properties.put(key, "rejected (unsupported syntax or behavior)");
    }

    void ignoredProperty(String key) {
        properties.put(key, "ignored (unknown property)");
    }

    void source(String path, String status) {
        sources.put(path, status);
    }

    public Map<String, String> properties() {
        return Collections.unmodifiableMap(properties);
    }

    public Map<String, String> features() {
        return Collections.unmodifiableMap(features);
    }

    public Map<String, String> sources() {
        return Collections.unmodifiableMap(sources);
    }

    public Rejection reject(String message) {
        return new Rejection(message, this);
    }

    @Override
    public String toString() {
        return "environment={" + environment + "}, programSet=" + programSet + ", activeProfile=" + activeProfile
                + ", properties=" + properties + ", features=" + features
                + ", sources=" + sources + ", loadNanos=" + loadNanos + ", rawBytes=" + rawBytes
                + ", expandedCharacters=" + expandedCharacters + ", cachedFiles=" + cachedFiles
                + ", cachedBytes=" + cachedBytes + ", cacheHits=" + cacheHits + ", cacheMisses=" + cacheMisses;
    }

    public static final class Rejection extends IOException {
        public final PackDiagnostics diagnostics;

        private Rejection(String message, PackDiagnostics diagnostics) {
            super(message);
            this.diagnostics = diagnostics;
        }
    }
}

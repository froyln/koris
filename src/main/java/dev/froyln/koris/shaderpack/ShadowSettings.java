package dev.froyln.koris.shaderpack;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class ShadowSettings {
    public static final ShadowSettings DEFAULT = new ShadowSettings(512, 48, 0, false, 300.0f, 300.0f, 2.0f, -1.0f,
            1.0f, 10.0f, 256, defaultShadowClear(), defaultShadowClearColors(), defaultShadowFormats());
    private static final Pattern RESOLUTION = Pattern.compile("\\bconst\\s+int\\s+shadowMapResolution\\s*=\\s*([^;]+);");
    private static final Pattern NOISE_RESOLUTION = Pattern.compile("\\bconst\\s+int\\s+noiseTextureResolution\\s*=\\s*([^;]+);");
    private static final Pattern DISTANCE = Pattern.compile("\\bconst\\s+float\\s+shadowDistance\\s*=\\s*([^;]+);");
    private static final Pattern SUN_PATH = Pattern.compile("\\bconst\\s+float\\s+sunPathRotation\\s*=\\s*([^;]+);");
    private static final Pattern HARDWARE_FILTER = Pattern.compile("\\bconst\\s+bool\\s+shadowHardwareFiltering([01]?)\\s*=\\s*(true|false)\\s*;");
    private static final Pattern WETNESS_HALFLIFE = Pattern.compile("\\bconst\\s+float\\s+wetnessHalflife\\s*=\\s*([^;]+);");
    private static final Pattern DRYNESS_HALFLIFE = Pattern.compile("\\bconst\\s+float\\s+drynessHalflife\\s*=\\s*([^;]+);");
    private static final Pattern CENTER_DEPTH_HALFLIFE = Pattern.compile("\\bconst\\s+float\\s+centerDepthHalflife\\s*=\\s*([^;]+);");
    private static final Pattern EYE_BRIGHTNESS_HALFLIFE = Pattern.compile("\\bconst\\s+float\\s+eyeBrightnessHalflife\\s*=\\s*([^;]+);");
    private static final Pattern INTERVAL_SIZE = Pattern.compile("\\bconst\\s+float\\s+shadowIntervalSize\\s*=\\s*([^;]+);");
    private static final Pattern DISTANCE_RENDER_MUL = Pattern.compile("\\bconst\\s+float\\s+shadowDistanceRenderMul\\s*=\\s*([^;]+);");
    private static final Pattern SHADOW_COLOR_CLEAR = Pattern.compile("\\bconst\\s+bool\\s+shadowcolor([0-7])Clear\\s*=\\s*(true|false)\\s*;");
    private static final Pattern SHADOW_COLOR_FORMAT = Pattern.compile("\\bconst\\s+int\\s+shadowcolor([0-7])Format\\s*=\\s*([A-Za-z0-9_]+)\\s*;");
    private static final Pattern SHADOW_COLOR_CLEAR_COLOR = Pattern.compile("\\bconst\\s+vec4\\s+shadowcolor([0-7])ClearColor\\s*=\\s*vec4\\s*\\(([^)]*)\\)\\s*;");

    public final int resolution;
    public final float distance;
    public final float sunPathRotation;
    public final boolean hardwareFiltering;
    public final float wetnessHalflife;
    public final float drynessHalflife;
    public final float intervalSize;
    public final float distanceRenderMul;
    public final float centerDepthHalflife;
    public final float eyeBrightnessHalflife;
    public final int noiseTextureResolution;
    public final boolean[] shadowColorClear;
    public final float[][] shadowColorClearColor;
    public final String[] shadowColorFormat;

    private ShadowSettings(int resolution, float distance, float sunPathRotation,
                           boolean hardwareFiltering, float wetnessHalflife, float drynessHalflife,
                           float intervalSize, float distanceRenderMul,
                           float centerDepthHalflife, float eyeBrightnessHalflife,
                           int noiseTextureResolution,
                           boolean[] shadowColorClear, float[][] shadowColorClearColor, String[] shadowColorFormat) {
        this.resolution = resolution;
        this.distance = distance;
        this.sunPathRotation = sunPathRotation;
        this.hardwareFiltering = hardwareFiltering;
        this.wetnessHalflife = wetnessHalflife;
        this.drynessHalflife = drynessHalflife;
        this.intervalSize = intervalSize;
        this.distanceRenderMul = distanceRenderMul;
        this.centerDepthHalflife = centerDepthHalflife;
        this.eyeBrightnessHalflife = eyeBrightnessHalflife;
        this.noiseTextureResolution = noiseTextureResolution;
        this.shadowColorClear = shadowColorClear;
        this.shadowColorClearColor = shadowColorClearColor;
        this.shadowColorFormat = shadowColorFormat;
    }

    private static String[] defaultShadowFormats() {
        String[] formats = new String[8];
        java.util.Arrays.fill(formats, "RGBA8");
        return formats;
    }

    private static boolean[] defaultShadowClear() {
        boolean[] clear = new boolean[8];
        java.util.Arrays.fill(clear, true);
        return clear;
    }

    private static float[][] defaultShadowClearColors() {
        float[][] colors = new float[8][4];
        for (int i = 0; i < 8; i++) {
            colors[i][0] = 1.0f;
            colors[i][1] = 1.0f;
            colors[i][2] = 1.0f;
            colors[i][3] = 1.0f;
        }
        return colors;
    }

    public static ShadowSettings read(Iterable<String> sources) {
        return read(sources, ShaderPreprocessor.defaultSystemDefines());
    }

    public static ShadowSettings read(Iterable<String> sources, Map<String, String> systemDefines) {
        int resolution = 0;
        float distance = 0;
        Float sunPath = null;
        boolean hardwareFiltering0 = false;
        boolean hardwareFiltering1 = false;
        float wetnessHalflife = 300.0f;
        float drynessHalflife = 300.0f;
        float intervalSize = 2.0f;
        float distanceRenderMul = -1.0f;
        float centerDepthHalflife = 1.0f;
        float eyeBrightnessHalflife = 10.0f;
        int noiseTextureResolution = 256;
        boolean[] shadowColorClear = defaultShadowClear();
        float[][] shadowColorClearColor = defaultShadowClearColors();
        String[] shadowColorFormat = defaultShadowFormats();
        for (String source : sources) {
            if (source == null) {
                continue;
            }
            String preprocessed = ShaderPreprocessor.preprocessGlsl(source, systemDefines);
            Map<String, String> localDefines = ShaderPreprocessor.collectDefines(source, systemDefines);
            String code = preprocessed.replaceAll("(?s)/\\*.*?\\*/|//[^\\r\\n]*", " ");
            Matcher paths = SUN_PATH.matcher(code);
            while (paths.find()) {
                String literal = resolveNumericMacro(paths.group(1).trim(), localDefines);
                float next;
                try {
                    next = Float.parseFloat(literal);
                } catch (NumberFormatException e) {
                    throw new IllegalStateException("Expected a numeric sunPathRotation", e);
                }
                if (!Float.isFinite(next) || sunPath != null && sunPath != next) {
                    throw new IllegalStateException("Invalid or conflicting sunPathRotation: " + literal);
                }
                sunPath = next;
            }
            Matcher sizes = RESOLUTION.matcher(code);
            while (sizes.find()) {
                String literal = resolveNumericMacro(sizes.group(1).trim(), localDefines);
                int next;
                try {
                    next = Integer.parseInt(literal);
                } catch (NumberFormatException e) {
                    throw new IllegalStateException("Expected an integer shadowMapResolution", e);
                }
                if (next < 1 || next > 8192 || resolution != 0 && resolution != next) {
                    throw new IllegalStateException("Invalid or conflicting shadowMapResolution: " + literal);
                }
                resolution = next;
            }
            Matcher distances = DISTANCE.matcher(code);
            while (distances.find()) {
                String literal = resolveNumericMacro(distances.group(1).trim(), localDefines);
                float next;
                try {
                    next = Float.parseFloat(literal);
                } catch (NumberFormatException e) {
                    throw new IllegalStateException("Expected a numeric shadowDistance", e);
                }
                if (!(next > 0 && next <= 2048) || distance != 0 && distance != next) {
                    throw new IllegalStateException("Invalid or conflicting shadowDistance: " + literal);
                }
                distance = next;
            }
            Matcher hw = HARDWARE_FILTER.matcher(code);
            while (hw.find()) {
                String slot = hw.group(1);
                boolean val = hw.group(2).equals("true");
                if (slot.isEmpty()) {
                    hardwareFiltering0 = val;
                    hardwareFiltering1 = val;
                } else if (slot.equals("0")) {
                    hardwareFiltering0 = val;
                } else {
                    hardwareFiltering1 = val;
                }
            }
            Matcher wet = WETNESS_HALFLIFE.matcher(code);
            while (wet.find()) {
                try {
                    float val = Float.parseFloat(resolveNumericMacro(wet.group(1).trim(), localDefines));
                    if (Float.isFinite(val) && val > 0) {
                        wetnessHalflife = val;
                    }
                } catch (NumberFormatException ignored) {
                }
            }
            Matcher dry = DRYNESS_HALFLIFE.matcher(code);
            while (dry.find()) {
                try {
                    float val = Float.parseFloat(resolveNumericMacro(dry.group(1).trim(), localDefines));
                    if (Float.isFinite(val) && val > 0) {
                        drynessHalflife = val;
                    }
                } catch (NumberFormatException ignored) {
                }
            }
            Matcher interval = INTERVAL_SIZE.matcher(code);
            while (interval.find()) {
                try {
                    float val = Float.parseFloat(resolveNumericMacro(interval.group(1).trim(), localDefines));
                    if (Float.isFinite(val) && val >= 0) {
                        intervalSize = val;
                    }
                } catch (NumberFormatException ignored) {
                }
            }
            Matcher mul = DISTANCE_RENDER_MUL.matcher(code);
            while (mul.find()) {
                try {
                    float val = Float.parseFloat(resolveNumericMacro(mul.group(1).trim(), localDefines));
                    if (Float.isFinite(val)) {
                        distanceRenderMul = val;
                    }
                } catch (NumberFormatException ignored) {
                }
            }
            Matcher cdh = CENTER_DEPTH_HALFLIFE.matcher(code);
            while (cdh.find()) {
                try {
                    float val = Float.parseFloat(resolveNumericMacro(cdh.group(1).trim(), localDefines));
                    if (Float.isFinite(val) && val > 0) {
                        centerDepthHalflife = val;
                    }
                } catch (NumberFormatException ignored) {
                }
            }
            Matcher ebh = EYE_BRIGHTNESS_HALFLIFE.matcher(code);
            while (ebh.find()) {
                try {
                    float val = Float.parseFloat(resolveNumericMacro(ebh.group(1).trim(), localDefines));
                    if (Float.isFinite(val) && val > 0) {
                        eyeBrightnessHalflife = val;
                    }
                } catch (NumberFormatException ignored) {
                }
            }
            Matcher scc = SHADOW_COLOR_CLEAR.matcher(code);
            while (scc.find()) {
                int idx = scc.group(1).charAt(0) - '0';
                shadowColorClear[idx] = scc.group(2).equals("true");
            }
            Matcher scf = SHADOW_COLOR_FORMAT.matcher(code);
            while (scf.find()) {
                int idx = scf.group(1).charAt(0) - '0';
                shadowColorFormat[idx] = scf.group(2).trim();
            }
            Matcher noiseRes = NOISE_RESOLUTION.matcher(code);
            while (noiseRes.find()) {
                try {
                    int val = Integer.parseInt(resolveNumericMacro(noiseRes.group(1).trim(), localDefines));
                    if (val >= 16 && val <= 2048) {
                        noiseTextureResolution = val;
                    }
                } catch (NumberFormatException ignored) {
                }
            }
            Matcher sccc = SHADOW_COLOR_CLEAR_COLOR.matcher(code);
            clearColors: while (sccc.find()) {
                int idx = sccc.group(1).charAt(0) - '0';
                String[] parts = sccc.group(2).trim().split("\\s*,\\s*", -1);
                if (parts.length == 4 || parts.length == 1) {
                    try {
                        float[] dst = new float[4];
                        for (int c = 0; c < 4; c++) {
                            String component = parts[parts.length == 1 ? 0 : c].trim();
                            dst[c] = Float.parseFloat(resolveNumericMacro(component, localDefines));
                            if (!Float.isFinite(dst[c])) continue clearColors;
                        }
                        shadowColorClearColor[idx] = dst;
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
        }
        return new ShadowSettings(resolution == 0 ? DEFAULT.resolution : resolution,
                distance == 0 ? DEFAULT.distance : distance,
                sunPath == null ? 0 : sunPath,
                hardwareFiltering0, wetnessHalflife, drynessHalflife, intervalSize, distanceRenderMul,
                centerDepthHalflife, eyeBrightnessHalflife, noiseTextureResolution,
                shadowColorClear, shadowColorClearColor, shadowColorFormat);
    }

    private static String resolveNumericMacro(String literal, Map<String, String> defines) {
        String cur = literal;
        for (int depth = 0; depth < 8; depth++) {
            String next = defines.get(cur);
            if (next == null || next.isEmpty() || next.equals(cur)) {
                break;
            }
            cur = next.trim();
        }
        return cur;
    }
}

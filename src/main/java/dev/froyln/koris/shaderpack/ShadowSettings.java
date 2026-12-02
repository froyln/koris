package dev.froyln.koris.shaderpack;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class ShadowSettings {
    public static final ShadowSettings DEFAULT = new ShadowSettings(512, 48, 0, false, 300.0f, 300.0f, 2.0f, -1.0f);
    private static final Pattern RESOLUTION = Pattern.compile("\\bconst\\s+int\\s+shadowMapResolution\\s*=\\s*([^;]+);");
    private static final Pattern DISTANCE = Pattern.compile("\\bconst\\s+float\\s+shadowDistance\\s*=\\s*([^;]+);");
    private static final Pattern SUN_PATH = Pattern.compile("\\bconst\\s+float\\s+sunPathRotation\\s*=\\s*([^;]+);");
    private static final Pattern HARDWARE_FILTER = Pattern.compile("\\bconst\\s+bool\\s+shadowHardwareFiltering[01]?\\s*=\\s*(true|false)\\s*;");
    private static final Pattern WETNESS_HALFLIFE = Pattern.compile("\\bconst\\s+float\\s+wetnessHalflife\\s*=\\s*([^;]+);");
    private static final Pattern DRYNESS_HALFLIFE = Pattern.compile("\\bconst\\s+float\\s+drynessHalflife\\s*=\\s*([^;]+);");
    private static final Pattern INTERVAL_SIZE = Pattern.compile("\\bconst\\s+float\\s+shadowIntervalSize\\s*=\\s*([^;]+);");
    private static final Pattern DISTANCE_RENDER_MUL = Pattern.compile("\\bconst\\s+float\\s+shadowDistanceRenderMul\\s*=\\s*([^;]+);");

    public final int resolution;
    public final float distance;
    public final float sunPathRotation;
    public final boolean hardwareFiltering;
    public final float wetnessHalflife;
    public final float drynessHalflife;
    public final float intervalSize;
    public final float distanceRenderMul;

    private ShadowSettings(int resolution, float distance, float sunPathRotation,
                           boolean hardwareFiltering, float wetnessHalflife, float drynessHalflife,
                           float intervalSize, float distanceRenderMul) {
        this.resolution = resolution;
        this.distance = distance;
        this.sunPathRotation = sunPathRotation;
        this.hardwareFiltering = hardwareFiltering;
        this.wetnessHalflife = wetnessHalflife;
        this.drynessHalflife = drynessHalflife;
        this.intervalSize = intervalSize;
        this.distanceRenderMul = distanceRenderMul;
    }

    public static ShadowSettings read(Iterable<String> sources) {
        return read(sources, ShaderPreprocessor.defaultSystemDefines());
    }

    public static ShadowSettings read(Iterable<String> sources, Map<String, String> systemDefines) {
        int resolution = 0;
        float distance = 0;
        Float sunPath = null;
        boolean hardwareFiltering = false;
        float wetnessHalflife = 300.0f;
        float drynessHalflife = 300.0f;
        float intervalSize = 2.0f;
        float distanceRenderMul = -1.0f;
        for (String source : sources) {
            if (source == null) {
                continue;
            }
            String preprocessed = ShaderPreprocessor.preprocessGlsl(source, systemDefines);
            String code = preprocessed.replaceAll("(?s)/\\*.*?\\*/|//[^\\r\\n]*", " ");
            Matcher paths = SUN_PATH.matcher(code);
            while (paths.find()) {
                String literal = paths.group(1).trim();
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
                String literal = sizes.group(1).trim();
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
                String literal = distances.group(1).trim();
                float next;
                try {
                    next = Float.parseFloat(literal);
                } catch (NumberFormatException e) {
                    throw new IllegalStateException("Expected a numeric shadowDistance", e);
                }
                if (!(next > 0 && next <= 512) || distance != 0 && distance != next) {
                    throw new IllegalStateException("Invalid or conflicting shadowDistance: " + literal);
                }
                distance = next;
            }
            Matcher hw = HARDWARE_FILTER.matcher(code);
            while (hw.find()) {
                hardwareFiltering = hw.group(1).equals("true");
            }
            Matcher wet = WETNESS_HALFLIFE.matcher(code);
            while (wet.find()) {
                try {
                    float val = Float.parseFloat(wet.group(1).trim());
                    if (Float.isFinite(val) && val > 0) {
                        wetnessHalflife = val;
                    }
                } catch (NumberFormatException ignored) {
                }
            }
            Matcher dry = DRYNESS_HALFLIFE.matcher(code);
            while (dry.find()) {
                try {
                    float val = Float.parseFloat(dry.group(1).trim());
                    if (Float.isFinite(val) && val > 0) {
                        drynessHalflife = val;
                    }
                } catch (NumberFormatException ignored) {
                }
            }
            Matcher interval = INTERVAL_SIZE.matcher(code);
            while (interval.find()) {
                try {
                    float val = Float.parseFloat(interval.group(1).trim());
                    if (Float.isFinite(val) && val >= 0) {
                        intervalSize = val;
                    }
                } catch (NumberFormatException ignored) {
                }
            }
            Matcher mul = DISTANCE_RENDER_MUL.matcher(code);
            while (mul.find()) {
                try {
                    float val = Float.parseFloat(mul.group(1).trim());
                    if (Float.isFinite(val)) {
                        distanceRenderMul = val;
                    }
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return new ShadowSettings(resolution == 0 ? DEFAULT.resolution : resolution,
                distance == 0 ? DEFAULT.distance : distance,
                sunPath == null ? 0 : sunPath,
                hardwareFiltering, wetnessHalflife, drynessHalflife, intervalSize, distanceRenderMul);
    }
}

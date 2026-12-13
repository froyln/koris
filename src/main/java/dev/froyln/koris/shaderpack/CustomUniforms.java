package dev.froyln.koris.shaderpack;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class CustomUniforms {
    private static final Pattern KEY = Pattern.compile("(uniform|variable)\\.(float|int|bool|vec[234])\\.([A-Za-z_]\\w*)");
    private static final Pattern TEXTURE_KEY = Pattern.compile("texture\\.(gbuffers|setup|begin|prepare|shadow|shadowcomp|deferred|composite)\\.([A-Za-z0-9_.]+)");
    private static final Pattern CUSTOM_TEXTURE_KEY = Pattern.compile("customTexture\\.([A-Za-z0-9_]+)");
    private static final Pattern IMAGE_KEY = Pattern.compile("image\\.([A-Za-z0-9_]+)");
    private static final Pattern BUFFER_OBJECT_KEY = Pattern.compile("bufferObject\\.([0-9]+)");
    private static final Pattern INDIRECT_KEY = Pattern.compile("indirect\\.([A-Za-z0-9_]+)");
    private static final Pattern ALPHA_TEST_KEY = Pattern.compile("alphaTest\\.(?:program\\.)?(?:(world[A-Za-z0-9_-]+)/)?([A-Za-z0-9_]+)");
    private static final Pattern BLEND_BUFFER_KEY = Pattern.compile("blend\\.(?:program\\.)?(?:(world[A-Za-z0-9_-]+)/)?([A-Za-z0-9_]+)\\.colortex([0-9]{1,2})");
    private static final Pattern BLEND_PROGRAM_KEY = Pattern.compile("blend\\.(?:program\\.)?(?:(world[A-Za-z0-9_-]+)/)?([A-Za-z0-9_]+)");
    private static final Pattern SCALE_KEY = Pattern.compile("scale\\.(?:program\\.)?(?:(world[A-Za-z0-9_-]+)/)?((?:setup|begin|prepare|deferred|composite)(?:[1-9][0-9]?)?)");
    private static final Pattern PROGRAM_ENABLED_KEY = Pattern.compile(
            "program\\.(?:(world[A-Za-z0-9_-]+)/)?([A-Za-z_][A-Za-z0-9_]*)\\.+enabled");

    private final PackDiagnostics diagnostics;
    private final Map<String, String> environmentDefines;
    private final String preprocessedProperties;
    private final String gbufferTexture;
    private final String noiseTexture;
    private final Map<String, String> stageTextures = new LinkedHashMap<>();
    private final Map<String, AlphaTest> alphaTests = new LinkedHashMap<>();
    private final Map<String, Set<Integer>> disabledBlendTargets = new LinkedHashMap<>();
    private final Map<String, BlendMode> programBlendModes = new LinkedHashMap<>();
    private final Map<String, Map<Integer, BlendMode>> bufferBlendModes = new LinkedHashMap<>();
    private final Map<String, Float> programScales = new LinkedHashMap<>();
    private final Map<String, float[]> programViewportOffsets = new LinkedHashMap<>();
    private final Map<String, dev.froyln.koris.render.ImageResources.Spec> imageSpecs = new LinkedHashMap<>();
    private final Map<Integer, dev.froyln.koris.render.StorageBuffers.Spec> ssboSpecs = new LinkedHashMap<>();
    private final Map<String, long[]> indirectDispatches = new LinkedHashMap<>();
    public final Map<String, String> targetProperties = new LinkedHashMap<>();
    private final boolean vignette;
    final boolean sun;
    final boolean moon;
    final boolean stars;
    final boolean sky;
    final boolean weather;
    final boolean separateAo;
    final boolean oldLighting;
    final boolean oldHandLight;
    final boolean vanillaFog;
    final boolean cloudsEnabled;
    final boolean underwaterOverlay;
    final boolean beaconBeamDepth;
    final boolean rainDepth;
    final boolean prepareBeforeShadow;
    final boolean breaksAnisotropy;
    final boolean shadowEntities;
    final boolean shadowBlockEntities;
    final boolean shadowPlayer;
    final boolean shadowTerrain;
    final boolean shadowTranslucent;
    final boolean particlesBeforeDeferred;
    final String particlesOrdering;
    final boolean backFaceSolid;
    final boolean backFaceCutout;
    final boolean backFaceCutoutMipped;
    final boolean backFaceTranslucent;
    final boolean frustumCulling;
    final boolean occlusionCulling;
    final boolean supportsColorCorrection;
    private final Map<String, String> programConditions = new LinkedHashMap<>();
    private final ShaderExpression.ResolvedGraph expressionGraph;
    private final Map<String, Boolean> isVariableMap;

    CustomUniforms(String text) throws IOException {
        this(text, ShaderPreprocessor.defaultSystemDefines());
    }

    CustomUniforms(String text, Map<String, String> defines) throws IOException {
        this(text, defines, new PackDiagnostics(PackEnvironment.offline(0, 0)));
    }

    CustomUniforms(String text, Map<String, String> defines, PackDiagnostics diagnostics) throws IOException {
        this.diagnostics = diagnostics;
        ShaderPreprocessor.validateConditions(text, "shaders.properties");
        String preprocessed;
        try {
            preprocessed = ShaderPreprocessor.preprocessProperties(text, defines);
        } catch (IllegalArgumentException failure) {
            throw diagnostics.reject(failure.getMessage());
        }
        this.preprocessedProperties = preprocessed;
        Properties properties = PackOptions.parseProperties(preprocessed);
        diagnostics.inspect(properties);
        diagnostics.negotiate(properties);
        Map<String, String> programDefines = new LinkedHashMap<>(defines);
        for (String feature : diagnostics.enabledFeatureDefines()) programDefines.put(feature, "");
        environmentDefines = Collections.unmodifiableMap(programDefines);
        diagnostics.requireBehavior(properties);
        properties.remove("iris.features.required");

        String gaux1 = removeTrimmed(properties, "texture.gbuffers.gaux1");
        if (gaux1 != null) {
            validateTextureSpec("texture.gbuffers.gaux1", gaux1);
            stageTextures.put("gbuffers.gaux1", gaux1);
        }
        gbufferTexture = gaux1;

        String noise = removeTrimmed(properties, "texture.noise");
        if (noise != null) {
            validateTexturePath("texture.noise", noise);
        }
        noiseTexture = noise;

        vignette = readToggle(properties, "vignette");
        sun = properties.containsKey("sun.enabled") ? readLenientToggle(properties, "sun.enabled") : readToggle(properties, "sun");
        moon = properties.containsKey("moon.enabled") ? readLenientToggle(properties, "moon.enabled") : readToggle(properties, "moon");
        stars = properties.containsKey("stars.enabled") ? readLenientToggle(properties, "stars.enabled") : readToggle(properties, "stars");
        sky = properties.containsKey("sky.enabled") ? readLenientToggle(properties, "sky.enabled") : readToggle(properties, "sky");
        properties.remove("sun");
        properties.remove("moon");
        properties.remove("stars");
        properties.remove("sky");
        properties.remove("clouds.enabled");
        properties.remove("handDepthMul");
        properties.remove("renderResMul");
        properties.remove("shadowResMul");
        properties.remove("antialiasingLevel");
        properties.remove("normalMapEnabled");
        properties.remove("specularMapEnabled");
        properties.remove("tweakBlockDamage");
        properties.remove("shadowClipFrustrum");
        properties.remove("shadowClipFrustum");
        properties.keySet().removeIf(k -> k != null && (k.toString().startsWith("version.") || k.toString().startsWith("coloring.")));
        weather = readToggle(properties, "weather");
        separateAo = properties.containsKey("separateAo") && readToggle(properties, "separateAo");
        oldLighting = readDefaultableToggle(properties, "oldLighting");
        oldHandLight = readDefaultableToggle(properties, "oldHandLight");
        if (properties.containsKey("dynamicHandLight")) {
            readToggle(properties, "dynamicHandLight");
        }
        if (properties.containsKey("shadow.culling")) {
            String sc = removeTrimmed(properties, "shadow.culling");
            if (sc != null && !sc.equals("true") && !sc.equals("false") && !sc.equals("reversed")) {
                throw new IOException("shadow.culling must be true, false, or reversed");
            }
        }
        properties.remove("dhClouds");
        properties.remove("voxelizeLightBlocks");
        properties.remove("endFlashShadows");
        properties.remove("moonPhase");
        properties.remove("separateEntityDraws");
        properties.remove("skipAllRendering");
        properties.remove("fallbackTex");
        properties.remove("allowConcurrentCompute");
        underwaterOverlay = readToggle(properties, "underwaterOverlay");
        beaconBeamDepth = properties.containsKey("beacon.beam.depth") && readToggle(properties, "beacon.beam.depth");
        rainDepth = !properties.containsKey("rain.depth") || readToggle(properties, "rain.depth");
        prepareBeforeShadow = properties.containsKey("prepareBeforeShadow") && readToggle(properties, "prepareBeforeShadow");
        breaksAnisotropy = properties.containsKey("breaksAnisotropy") && readToggle(properties, "breaksAnisotropy");

        shadowBlockEntities = !properties.containsKey("shadowBlockEntities") || readToggle(properties, "shadowBlockEntities");
        shadowEntities = !properties.containsKey("shadowEntities") || readToggle(properties, "shadowEntities");
        shadowPlayer = properties.containsKey("shadowPlayer") && readToggle(properties, "shadowPlayer");
        shadowTerrain = !properties.containsKey("shadowTerrain") || readToggle(properties, "shadowTerrain");
        shadowTranslucent = !properties.containsKey("shadowTranslucent") || readToggle(properties, "shadowTranslucent");

        String pOrder = removeTrimmed(properties, "particles.ordering");
        if (pOrder != null && !pOrder.equals("before") && !pOrder.equals("after") && !pOrder.equals("mixed")) {
            throw new IOException("particles.ordering must be before, after, or mixed");
        }
        particlesOrdering = pOrder == null ? "after" : pOrder;
        particlesBeforeDeferred = (properties.containsKey("particles.before.deferred") && readToggle(properties, "particles.before.deferred"))
                || "before".equals(particlesOrdering);

        backFaceSolid = properties.containsKey("backFace.solid") && readToggle(properties, "backFace.solid");
        backFaceCutout = properties.containsKey("backFace.cutout") && readToggle(properties, "backFace.cutout");
        backFaceCutoutMipped = properties.containsKey("backFace.cutoutMipped") && readToggle(properties, "backFace.cutoutMipped");
        backFaceTranslucent = properties.containsKey("backFace.translucent") && readToggle(properties, "backFace.translucent");
        frustumCulling = !properties.containsKey("frustum.culling") || readToggle(properties, "frustum.culling");
        occlusionCulling = !properties.containsKey("occlusion.culling") || readToggle(properties, "occlusion.culling");

        String clouds = removeTrimmed(properties, "clouds");
        if (clouds != null && !clouds.equals("off") && !clouds.equals("fast")
                && !clouds.equals("fancy") && !clouds.equals("default")) {
            throw new IOException("clouds must be off, fast, fancy or default");
        }
        cloudsEnabled = !"off".equals(clouds);

        String fog = removeTrimmed(properties, "fog");
        if (fog != null && !fog.equals("fast") && !fog.equals("fancy") && !fog.equals("off") && !fog.equals("default")) {
            throw new IOException("fog must be fast, fancy, off or default");
        }
        vanillaFog = !"off".equals(fog);

        properties.remove("iris.features.optional");
        supportsColorCorrection = properties.containsKey("supportsColorCorrection")
                && readToggle(properties, "supportsColorCorrection");

        // Preserve file declaration order of variable/uniform keys while validating every active property.
        List<String> orderedKeys = new ArrayList<>();
        for (String raw : preprocessed.split("\\R")) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("!")) {
                continue;
            }
            int eq = line.indexOf('=');
            if (eq > 0) {
                String k = line.substring(0, eq).trim();
                if (properties.containsKey(k) && !orderedKeys.contains(k)) {
                    orderedKeys.add(k);
                }
            }
        }
        for (String k : properties.stringPropertyNames()) {
            if (!orderedKeys.contains(k)) {
                orderedKeys.add(k);
            }
        }

        List<ShaderExpression.RawDeclaration> rawExprs = new ArrayList<>();
        for (String key : orderedKeys) {
            String value = properties.getProperty(key);
            if (value == null) {
                continue;
            }
            value = value.trim();
            Matcher matcher = KEY.matcher(key);
            if (matcher.matches()) {
                boolean isUniform = matcher.group(1).equals("uniform");
                ShaderExpression.ExprType type = ShaderExpression.ExprType.fromName(matcher.group(2));
                String name = matcher.group(3);
                rawExprs.add(new ShaderExpression.RawDeclaration(name, isUniform, type, value));
                continue;
            }

            Matcher progEnabled = PROGRAM_ENABLED_KEY.matcher(key);
            if (progEnabled.matches()) {
                if (value.isEmpty() || value.length() > 4096) {
                    throw new IOException("Invalid program condition: " + key);
                }
                String dim = progEnabled.group(1);
                String stage = progEnabled.group(2);
                if (dim == null || DimensionPrograms.isVanillaFolder(dim)) {
                    programConditions.put(dim == null ? stage : dim + "/" + stage, value);
                }
                continue;
            }

            if (key.equals("screen") || key.startsWith("screen.") || key.equals("sliders")
                    || key.startsWith("profile.")
                    || key.startsWith("dhShadow.") || key.startsWith("photonics.") || key.startsWith("voxy.")) {
                continue;
            }

            Matcher texMatch = TEXTURE_KEY.matcher(key);
            if (texMatch.matches()) {
                validateTextureSpec(key, value);
                stageTextures.put(texMatch.group(1) + "." + texMatch.group(2), value);
                continue;
            }

            Matcher customTexMatch = CUSTOM_TEXTURE_KEY.matcher(key);
            if (customTexMatch.matches()) {
                validateTextureSpec(key, value);
                stageTextures.put("custom." + customTexMatch.group(1), value);
                continue;
            }

            Matcher imageMatch = IMAGE_KEY.matcher(key);
            if (imageMatch.matches()) {
                if (!diagnostics.environment.hardwareSupports("CUSTOM_IMAGES")) {
                    diagnostics.rejectedProperty(key);
                    throw diagnostics.reject("Shader property " + key + " requires CUSTOM_IMAGES in shaders.properties; "
                            + diagnostics.environment.hardwareRequirement("CUSTOM_IMAGES"));
                }
                int limit = diagnostics.environment.limits.getOrDefault("imageUnits", Integer.MAX_VALUE);
                if (imageSpecs.size() >= limit) {
                    diagnostics.rejectedProperty(key);
                    throw diagnostics.reject("shaders.properties: " + key + " exceeds GL_MAX_IMAGE_UNITS=" + limit);
                }
                String imgName = imageMatch.group(1);
                imageSpecs.put(imgName, dev.froyln.koris.render.ImageResources.Spec.parse(imgName, value));
                continue;
            }

            Matcher bufMatch = BUFFER_OBJECT_KEY.matcher(key);
            if (bufMatch.matches()) {
                if (!diagnostics.environment.hardwareSupports("SSBO")) {
                    diagnostics.rejectedProperty(key);
                    throw diagnostics.reject("Shader property " + key + " requires SSBO in shaders.properties; "
                            + diagnostics.environment.hardwareRequirement("SSBO"));
                }
                int idx = Integer.parseInt(bufMatch.group(1));
                int limit = diagnostics.environment.limits.getOrDefault("storageBindings", Integer.MAX_VALUE);
                if (idx >= limit) {
                    diagnostics.rejectedProperty(key);
                    throw diagnostics.reject("shaders.properties: " + key
                            + " exceeds GL_MAX_SHADER_STORAGE_BUFFER_BINDINGS=" + limit);
                }
                ssboSpecs.put(idx, dev.froyln.koris.render.StorageBuffers.Spec.parse(idx, value));
                continue;
            }

            Matcher indMatch = INDIRECT_KEY.matcher(key);
            if (indMatch.matches()) {
                if (!diagnostics.environment.hardwareSupports("COMPUTE_SHADERS")) {
                    diagnostics.rejectedProperty(key);
                    throw diagnostics.reject("Shader property " + key + " requires COMPUTE_SHADERS in shaders.properties; "
                            + diagnostics.environment.hardwareRequirement("COMPUTE_SHADERS"));
                }
                String[] parts = value.trim().split("\\s+");
                if (parts.length < 2) {
                    throw new IOException("Invalid indirect dispatch " + key + ": " + value);
                }
                try {
                    long ssboIdx = Long.parseLong(parts[0]);
                    long offset = Long.parseLong(parts[1]);
                    if (ssboIdx < 0 || ssboIdx > 31 || offset < 0 || (offset % 4L) != 0L) {
                        throw new IOException("Invalid indirect dispatch alignment/index in " + key + ": " + value);
                    }
                    indirectDispatches.put(indMatch.group(1), new long[] { ssboIdx, offset });
                } catch (NumberFormatException e) {
                    throw new IOException("Invalid indirect dispatch numbers in " + key + ": " + value, e);
                }
                continue;
            }

            Matcher alphaMatch = ALPHA_TEST_KEY.matcher(key);
            if (alphaMatch.matches()) {
                String dim = alphaMatch.group(1);
                String stage = alphaMatch.group(2);
                alphaTests.put(dim == null ? stage : dim + "/" + stage, AlphaTest.parse(key, value));
                continue;
            }

            Matcher blendBufMatch = BLEND_BUFFER_KEY.matcher(key);
            if (blendBufMatch.matches()) {
                String dim = blendBufMatch.group(1);
                String stage = blendBufMatch.group(2);
                int target = Integer.parseInt(blendBufMatch.group(3));
                if (target < 0 || target >= DrawTargets.MAX_TARGETS) {
                    throw new IOException("Unsupported blend target in " + key);
                }
                BlendMode mode = BlendMode.parse(key, value);
                String mapKey = dim == null ? stage : dim + "/" + stage;
                if (mode.off) {
                    disabledBlendTargets.computeIfAbsent(mapKey, k -> new HashSet<>()).add(target);
                } else {
                    bufferBlendModes.computeIfAbsent(mapKey, k -> new LinkedHashMap<>()).put(target, mode);
                }
                continue;
            }

            Matcher blendProgMatch = BLEND_PROGRAM_KEY.matcher(key);
            if (blendProgMatch.matches()) {
                String dim = blendProgMatch.group(1);
                String stage = blendProgMatch.group(2);
                programBlendModes.put(dim == null ? stage : dim + "/" + stage, BlendMode.parse(key, value));
                continue;
            }

            Matcher scaleMatch = SCALE_KEY.matcher(key);
            if (key.startsWith("flip.") || key.startsWith("size.buffer.") || scaleMatch.matches()) {
                targetProperties.put(key, value);
                if (scaleMatch.matches()) {
                    String dim = scaleMatch.group(1);
                    String stage = scaleMatch.group(2);
                    String mapKey = dim == null ? stage : dim + "/" + stage;
                    try {
                        String[] parts = value.split("\\s+");
                        programScales.put(mapKey, Float.parseFloat(parts[0]));
                        if (parts.length >= 3) {
                            programViewportOffsets.put(mapKey, new float[] {
                                    Float.parseFloat(parts[1]), Float.parseFloat(parts[2])
                            });
                        }
                    } catch (NumberFormatException e) {
                        throw new IOException("Invalid scale for " + key + ": " + value, e);
                    }
                }
                continue;
            }

            // Like Iris and OptiFine, ignore unrecognized shaders.properties keys with a diagnostic
            // instead of aborting the whole shader pack.
            diagnostics.ignoredProperty(key);
        }

        this.expressionGraph = ShaderExpression.resolveAll(rawExprs);
        Map<String, Boolean> vars = new LinkedHashMap<>();
        for (ShaderExpression.ParsedDeclaration decl : expressionGraph.ordered) {
            vars.put(decl.name, !decl.uniform);
        }
        this.isVariableMap = Collections.unmodifiableMap(vars);
    }

    private static void validateTextureSpec(String key, String value) throws IOException {
        String trimmed = value.trim();
        if (trimmed.contains(" ") || trimmed.contains("\t")) {
            PackTexture.RawSpec spec = PackTexture.RawSpec.parse(key, trimmed);
            if (spec.path.isEmpty() || spec.path.contains("..") || spec.path.contains("\\")) {
                throw new IOException("Invalid raw texture path for " + key + ": " + spec.path);
            }
        } else {
            validateTexturePath(key, trimmed);
        }
    }

    private static void validateTexturePath(String key, String value) throws IOException {
        if (value.isEmpty() || value.contains("..") || value.contains("\\")) {
            throw new IOException("Invalid texture path for " + key + ": " + value);
        }
        if (value.startsWith("minecraft:")) {
            if (!value.matches("minecraft:textures/[a-z0-9_/.-]+\\.png") || value.contains("//")) {
                throw new IOException(key + " must name a Minecraft textures/ PNG");
            }
        } else if (!value.matches("/?[A-Za-z0-9_/.+-]+\\.png")) {
            throw new IOException("Invalid pack texture path for " + key + ": " + value);
        }
    }

    private static String removeTrimmed(Properties properties, String key) {
        String value = (String) properties.remove(key);
        return value == null ? null : value.trim();
    }

    private static boolean readLenientToggle(Properties properties, String key) {
        String value = removeTrimmed(properties, key);
        if (value == null) {
            return true;
        }
        return !value.equalsIgnoreCase("false") && !value.equalsIgnoreCase("off") && !value.equals("0");
    }

    private static boolean readDefaultableToggle(Properties properties, String key) throws IOException {
        String value = removeTrimmed(properties, key);
        if (value != null && !value.equals("true") && !value.equals("false") && !value.equals("default")) {
            throw new IOException(key + " must be true, false, or default");
        }
        return !"false".equals(value);
    }

    static <T> Map<String, T> resolveForDimension(Map<String, T> raw, String dimPrefix) {
        if (raw.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<String, T> out = new LinkedHashMap<>();
        // Unscoped entries first as defaults.
        for (Map.Entry<String, T> e : raw.entrySet()) {
            if (!e.getKey().contains("/")) {
                out.put(e.getKey(), e.getValue());
            }
        }
        // Active dimension-scoped entries override unscoped defaults without leaking into other dimensions.
        if (dimPrefix != null && !dimPrefix.isEmpty()) {
            for (Map.Entry<String, T> e : raw.entrySet()) {
                if (e.getKey().startsWith(dimPrefix)) {
                    out.put(e.getKey().substring(dimPrefix.length()), e.getValue());
                }
            }
        }
        return Collections.unmodifiableMap(out);
    }

    private static boolean readToggle(Properties properties, String key) throws IOException {
        String value = removeTrimmed(properties, key);
        if (value != null && !value.equals("true") && !value.equals("false")) {
            throw new IOException(key + " must be true or false");
        }
        return !"false".equals(value);
    }

    boolean vignette() {
        return vignette;
    }

    String gbufferTexture() {
        return gbufferTexture;
    }

    String noiseTexture() {
        return noiseTexture;
    }

    Map<String, BlendMode> programBlendModes() {
        return Collections.unmodifiableMap(programBlendModes);
    }

    Map<String, Map<Integer, BlendMode>> bufferBlendModes() {
        return Collections.unmodifiableMap(bufferBlendModes);
    }

    Map<String, float[]> programViewportOffsets() {
        return Collections.unmodifiableMap(programViewportOffsets);
    }

    Map<String, dev.froyln.koris.render.ImageResources.Spec> imageSpecs() {
        return Collections.unmodifiableMap(imageSpecs);
    }

    Map<Integer, dev.froyln.koris.render.StorageBuffers.Spec> ssboSpecs() {
        return Collections.unmodifiableMap(ssboSpecs);
    }

    Map<String, long[]> indirectDispatches() {
        return Collections.unmodifiableMap(indirectDispatches);
    }

    Map<String, String> stageTextures() {
        return Collections.unmodifiableMap(stageTextures);
    }

    Map<String, AlphaTest> alphaTests() {
        return Collections.unmodifiableMap(alphaTests);
    }

    Map<String, Set<Integer>> disabledBlendTargets() {
        return Collections.unmodifiableMap(disabledBlendTargets);
    }

    Map<String, Float> programScales() {
        return Collections.unmodifiableMap(programScales);
    }

    public ShaderExpression.ResolvedGraph expressionGraph() {
        return expressionGraph;
    }

    public Map<String, String> cpuUniformTypes() {
        Map<String, String> types = new LinkedHashMap<>();
        for (ShaderExpression.ParsedDeclaration decl : expressionGraph.ordered) {
            if (decl.uniform && expressionGraph.cpuDeclarations.contains(decl.name)) {
                types.put(decl.name, decl.type.glslName);
            }
        }
        return Collections.unmodifiableMap(types);
    }

    public Map<String, String> allUniformTypes() {
        Map<String, String> types = new LinkedHashMap<>();
        for (ShaderExpression.ParsedDeclaration decl : expressionGraph.ordered) {
            if (decl.uniform) {
                types.put(decl.name, decl.type.glslName);
            }
        }
        return Collections.unmodifiableMap(types);
    }

    public CpuEvaluator createCpuEvaluator() {
        if (expressionGraph.cpuDeclarations.isEmpty()) {
            return null;
        }
        return new CpuEvaluator(expressionGraph);
    }

    public CpuEvaluator createFullEvaluator() {
        return new CpuEvaluator(expressionGraph);
    }

    String preprocessedText() {
        return preprocessedProperties;
    }

    void diagnosticsSource(String name, String status) {
        diagnostics.source(name, status);
    }

    private String resolveConditionKey(String stageName, String dimPrefix) {
        if (dimPrefix != null && !dimPrefix.isEmpty()) {
            String folder = dimPrefix.endsWith("/") ? dimPrefix.substring(0, dimPrefix.length() - 1) : dimPrefix;
            String qualified = folder + "/" + stageName;
            if (programConditions.containsKey(qualified)) {
                return qualified;
            }
        }
        return programConditions.containsKey(stageName) ? stageName : null;
    }

    boolean hasProgramCondition(String name) {
        return hasProgramCondition(name, "");
    }

    boolean hasProgramCondition(String name, String dimPrefix) {
        return resolveConditionKey(name, dimPrefix) != null;
    }

    boolean programDisabledWithoutSource(String name) {
        return programDisabledWithoutSource(name, "");
    }

    boolean programDisabledWithoutSource(String name, String dimPrefix) {
        String key = resolveConditionKey(name, dimPrefix);
        if (key == null) return false;
        String condition = programConditions.get(key);
        if (condition.matches("IRIS_FEATURE_[A-Z0-9_]+")) return !environmentDefines.containsKey(condition);
        return "false".equals(condition);
    }

    boolean programEnabled(String name, String vertex, String fragment) throws IOException {
        return programEnabled(name, "", vertex, fragment);
    }

    boolean programEnabled(String name, String dimPrefix, String vertex, String fragment) throws IOException {
        String key = resolveConditionKey(name, dimPrefix);
        if (key == null) {
            return true;
        }
        String condition = programConditions.get(key);
        try {
            Map<String, String> vDefines = ShaderPreprocessor.collectCandidateDefines(vertex, environmentDefines);
            Map<String, String> fDefines = ShaderPreprocessor.collectCandidateDefines(fragment, environmentDefines);
            return new ProgramCondition(condition).evaluate(vDefines, fDefines);
        } catch (IOException | IllegalArgumentException e) {
            throw diagnostics.reject("Invalid program." + key + ".enabled: " + e.getMessage());
        }
    }

    String apply(String source) throws IOException {
        return apply(SourceMap.of("<shader>", ShaderPreprocessor.normalizeText(source))).source;
    }

    SourceMap.MappedSource apply(SourceMap.MappedSource input) throws IOException {
        if (expressionGraph.ordered.isEmpty()) {
            return input;
        }
        String source = input.source;
        List<ShaderPreprocessor.GlslToken> tokens = ShaderPreprocessor.lexGlsl(source);

        Set<String> needed = new LinkedHashSet<>();
        Set<String> declaredUniformsInSource = new HashSet<>();
        List<ShaderPreprocessor.TextEdit> edits = new ArrayList<>();
        int firstInsertOffset = -1;
        int mainOpenBraceEnd = -1;

        int braceDepth = 0;
        for (int i = 0; i < tokens.size(); i++) {
            ShaderPreprocessor.GlslToken tok = tokens.get(i);
            if (tok.kind == ShaderPreprocessor.GlslToken.Kind.PUNCT) {
                if (tok.text.equals("{")) braceDepth++;
                else if (tok.text.equals("}")) braceDepth = Math.max(0, braceDepth - 1);
            }
            if (braceDepth == 0 && tok.kind == ShaderPreprocessor.GlslToken.Kind.IDENT && tok.text.equals("uniform")) {
                int typeIdx = ShaderPreprocessor.nextCode(tokens, i + 1);
                // Skip optional precision qualifier (highp/mediump/lowp)
                if (typeIdx < tokens.size() && tokens.get(typeIdx).kind == ShaderPreprocessor.GlslToken.Kind.IDENT
                        && (tokens.get(typeIdx).text.equals("highp") || tokens.get(typeIdx).text.equals("mediump")
                        || tokens.get(typeIdx).text.equals("lowp"))) {
                    typeIdx = ShaderPreprocessor.nextCode(tokens, typeIdx + 1);
                }
                int nameIdx = ShaderPreprocessor.nextCode(tokens, typeIdx + 1);
                if (typeIdx < tokens.size() && nameIdx < tokens.size()
                        && tokens.get(typeIdx).kind == ShaderPreprocessor.GlslToken.Kind.IDENT
                        && tokens.get(nameIdx).kind == ShaderPreprocessor.GlslToken.Kind.IDENT) {
                    String typeName = tokens.get(typeIdx).text;
                    String uniformName = tokens.get(nameIdx).text;
                    declaredUniformsInSource.add(typeName + " " + uniformName);
                    int endIdx = findStatementSemicolon(tokens, nameIdx + 1);
                    if (endIdx >= 0) {
                        ShaderExpression.ParsedDeclaration decl = expressionGraph.byName.get(uniformName);
                        if (decl != null && decl.uniform) {
                            if (!decl.type.glslName.equals(typeName)) {
                                throw new IOException("Shader uniform type differs from properties: " + uniformName);
                            }
                            if (!expressionGraph.cpuDeclarations.contains(uniformName)) {
                                collectDependenciesInOrder(uniformName, needed);
                                edits.add(new ShaderPreprocessor.TextEdit(tok.start, tokens.get(endIdx).end, ""));
                                if (firstInsertOffset < 0) {
                                    firstInsertOffset = tok.start;
                                }
                            }
                        }
                        i = endIdx;
                    }
                }
            } else if (braceDepth == 0 && mainOpenBraceEnd < 0
                    && tok.kind == ShaderPreprocessor.GlslToken.Kind.IDENT && tok.text.equals("void")) {
                int mainIdx = ShaderPreprocessor.nextCode(tokens, i + 1);
                if (mainIdx < tokens.size() && tokens.get(mainIdx).kind == ShaderPreprocessor.GlslToken.Kind.IDENT
                        && tokens.get(mainIdx).text.equals("main")) {
                    int lp = ShaderPreprocessor.nextCode(tokens, mainIdx + 1);
                    if (lp < tokens.size() && tokens.get(lp).kind == ShaderPreprocessor.GlslToken.Kind.PUNCT
                            && tokens.get(lp).text.equals("(")) {
                        int argOrRp = ShaderPreprocessor.nextCode(tokens, lp + 1);
                        int rp = argOrRp;
                        if (argOrRp < tokens.size() && tokens.get(argOrRp).kind == ShaderPreprocessor.GlslToken.Kind.IDENT
                                && tokens.get(argOrRp).text.equals("void")) {
                            rp = ShaderPreprocessor.nextCode(tokens, argOrRp + 1);
                        }
                        if (rp < tokens.size() && tokens.get(rp).kind == ShaderPreprocessor.GlslToken.Kind.PUNCT
                                && tokens.get(rp).text.equals(")")) {
                            int lb = ShaderPreprocessor.nextCode(tokens, rp + 1);
                            if (lb < tokens.size() && tokens.get(lb).kind == ShaderPreprocessor.GlslToken.Kind.PUNCT
                                    && tokens.get(lb).text.equals("{")) {
                                mainOpenBraceEnd = tokens.get(lb).end;
                            }
                        }
                    }
                }
            }
        }

        if (needed.isEmpty()) {
            return input;
        }
        if (mainOpenBraceEnd < 0) {
            throw new IOException("Custom shader uniforms require a main function");
        }

        // Emit needed declarations in resolved topological order.
        List<ShaderExpression.ParsedDeclaration> orderedNeeded = new ArrayList<>();
        for (ShaderExpression.ParsedDeclaration decl : expressionGraph.ordered) {
            if (needed.contains(decl.name)) {
                orderedNeeded.add(decl);
            }
        }

        Map<String, String> glslExpressions = new LinkedHashMap<>();
        boolean moduloUsed = false;
        Set<String> neededBuiltins = new LinkedHashSet<>();
        for (ShaderExpression.ParsedDeclaration decl : orderedNeeded) {
            String expr = decl.ast.toGlslUnwrapped(isVariableMap);
            glslExpressions.put(decl.name, expr);
            if (expr.contains("korisPropertyMod(")) {
                moduloUsed = true;
            }
            neededBuiltins.addAll(decl.builtinDependencies);
        }

        StringBuilder defines = new StringBuilder("\n");
        if (moduloUsed) {
            defines.append("int korisPropertyMod(int a, int b) { return a - (a / b) * b; }\n");
        }
        for (String builtin : neededBuiltins) {
            ShaderExpression.InputSpec spec = ShaderExpression.builtinInput(builtin);
            if (spec != null && spec.glslAvailable) {
                defines.append("uniform ").append(spec.type.glslName).append(' ').append(builtin).append(";\n");
            }
        }

        StringBuilder assignments = new StringBuilder("\n");
        for (ShaderExpression.ParsedDeclaration decl : orderedNeeded) {
            String targetName = decl.uniform ? decl.name : "korisProperty_" + decl.name;
            defines.append(decl.type.glslName).append(' ').append(targetName).append(";\n");
            assignments.append(targetName).append(" = ").append(glslExpressions.get(decl.name)).append(";\n");
        }

        // Insert `defines` right after #version (or offset 0), outside any #ifdef and before helper functions,
        // remove matched uniform declarations, and insert `assignments` after `void main() {`.
        int definesInsertPos = 0;
        Matcher verMatch = Pattern.compile("(?m)^\\s*#\\s*version\\b[^\\r\\n]*\\r?\\n").matcher(input.source);
        if (verMatch.find()) {
            definesInsertPos = verMatch.end();
        }
        List<ShaderPreprocessor.TextEdit> finalEdits = new ArrayList<>(edits.size() + 2);
        finalEdits.add(new ShaderPreprocessor.TextEdit(definesInsertPos, definesInsertPos, defines.toString()));
        finalEdits.addAll(edits);
        finalEdits.add(new ShaderPreprocessor.TextEdit(mainOpenBraceEnd, mainOpenBraceEnd, assignments.toString()));
        return ShaderPreprocessor.applyTextEdits(input, finalEdits);
    }

    private static int findStatementSemicolon(List<ShaderPreprocessor.GlslToken> tokens, int start) {
        int paren = 0;
        for (int i = start; i < tokens.size(); i++) {
            ShaderPreprocessor.GlslToken t = tokens.get(i);
            if (t.kind == ShaderPreprocessor.GlslToken.Kind.PUNCT) {
                if (t.text.equals("(") || t.text.equals("[")) paren++;
                else if (t.text.equals(")") || t.text.equals("]")) paren = Math.max(0, paren - 1);
                else if (paren == 0 && t.text.equals(";")) return i;
                else if (paren == 0 && (t.text.equals("{") || t.text.equals("}") || t.text.equals(","))) return -1;
            }
        }
        return -1;
    }

    private void collectDependenciesInOrder(String name, Set<String> needed) {
        if (needed.contains(name)) {
            return;
        }
        ShaderExpression.ParsedDeclaration decl = expressionGraph.byName.get(name);
        if (decl == null) {
            return;
        }
        for (String dep : decl.declaredDependencies) {
            if (expressionGraph.byName.containsKey(dep)) {
                collectDependenciesInOrder(dep, needed);
            }
        }
        needed.add(name);
    }

    public static final class CpuEvaluator {
        private final ShaderExpression.ResolvedGraph graph;
        private final ShaderExpression.GraphEvaluator evaluator;
        private final Map<String, ShaderExpression.Value> typedInputs = new HashMap<>();
        private final Map<String, Double> scalarCache = new LinkedHashMap<>();
        private Map<String, ShaderExpression.Value> latestValues = Collections.emptyMap();
        private long syntheticTick;

        CpuEvaluator(ShaderExpression.ResolvedGraph graph) {
            this.graph = graph;
            this.evaluator = new ShaderExpression.GraphEvaluator(graph);
        }

        public void reset() {
            evaluator.reset();
            scalarCache.clear();
            latestValues = Collections.emptyMap();
            syntheticTick = 0;
        }

        public Map<String, ShaderExpression.Value> evaluateFrame(Map<String, ShaderExpression.Value> inputs,
                                                                 double frameTime, long tickId) {
            latestValues = evaluator.evaluateFrame(inputs, frameTime, tickId);
            return latestValues;
        }

        public Map<String, Double> evaluate(Map<String, Double> inputs, double frameTime) {
            return evaluate(inputs, frameTime, syntheticTick++);
        }

        public Map<String, Double> evaluate(Map<String, Double> inputs, double frameTime, long tickId) {
            typedInputs.clear();
            // Convert flat double map (including dotted vector keys like cameraPosition.x, eyeBrightness.y) into typed Values.
            Map<String, double[]> vectors = new HashMap<>();
            for (Map.Entry<String, Double> entry : inputs.entrySet()) {
                String k = entry.getKey();
                double v = entry.getValue() == null ? 0.0 : entry.getValue();
                int dot = k.indexOf('.');
                if (dot > 0) {
                    String base = k.substring(0, dot);
                    String comp = k.substring(dot + 1);
                    ShaderExpression.InputSpec spec = ShaderExpression.builtinInput(base);
                    if (spec != null && spec.type.vector) {
                        double[] arr = vectors.computeIfAbsent(base, b -> new double[spec.type.size]);
                        int idx = compIndex(comp);
                        if (idx >= 0 && idx < arr.length) {
                            arr[idx] = v;
                        }
                    }
                    continue;
                }
                ShaderExpression.InputSpec spec = ShaderExpression.builtinInput(k);
                if (spec != null) {
                    if (spec.type == ShaderExpression.ExprType.INT) {
                        typedInputs.put(k, ShaderExpression.Value.ofInt((int) Math.round(v)));
                    } else if (spec.type == ShaderExpression.ExprType.BOOL) {
                        typedInputs.put(k, ShaderExpression.Value.ofBool(v != 0.0));
                    } else if (spec.type == ShaderExpression.ExprType.FLOAT) {
                        typedInputs.put(k, ShaderExpression.Value.ofFloat(v));
                    }
                } else if (k.startsWith("BIOME_")) {
                    typedInputs.put(k, ShaderExpression.Value.ofInt((int) Math.round(v)));
                }
            }
            for (Map.Entry<String, double[]> vec : vectors.entrySet()) {
                ShaderExpression.InputSpec spec = ShaderExpression.builtinInput(vec.getKey());
                typedInputs.put(vec.getKey(), ShaderExpression.Value.ofVector(spec.type, vec.getValue()));
            }
            latestValues = evaluator.evaluateFrame(typedInputs, frameTime, tickId);
            scalarCache.clear();
            for (Map.Entry<String, ShaderExpression.Value> entry : latestValues.entrySet()) {
                ShaderExpression.Value val = entry.getValue();
                if (!val.type.vector && !val.type.matrix) {
                    scalarCache.put(entry.getKey(), val.asDouble());
                }
            }
            return scalarCache;
        }

        public Map<String, ShaderExpression.Value> latestTypedValues() {
            return latestValues;
        }

        public int evaluationCount(String name) {
            return evaluator.evaluationCount(name);
        }

        public Set<String> smoothStateIds() {
            return evaluator.smoothStateIds();
        }

        private static int compIndex(String c) {
            if (c.equals("x") || c.equals("r") || c.equals("s") || c.equals("0")) return 0;
            if (c.equals("y") || c.equals("g") || c.equals("t") || c.equals("1")) return 1;
            if (c.equals("z") || c.equals("b") || c.equals("p") || c.equals("2")) return 2;
            if (c.equals("w") || c.equals("a") || c.equals("q") || c.equals("3")) return 3;
            return -1;
        }
    }
}

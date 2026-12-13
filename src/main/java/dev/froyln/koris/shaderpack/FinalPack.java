package dev.froyln.koris.shaderpack;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public final class FinalPack {
    private static final int MAX_ENTRIES = 4096;
    private static final int MAX_RAW_BYTES = 16 * 1024 * 1024;
    private static final int MAX_EXPANDED_BYTES = 64 * 1024 * 1024;
    private static final int MAX_INCLUDE_DEPTH = 24;
    private static final Pattern INCLUDE = Pattern.compile("^\\s*#\\s*include\\s+\"([^\"]+)\"\\s*$");
    private static final Pattern EXTRA_STAGE = Pattern.compile(
            "(?:^|/)(?:gbuffers_|shadow|prepare|deferred|composite|setup|begin)[^/]*\\.(?:vsh|fsh|gsh|csh|tcs|tes)$");
    private static final Pattern MCMETA_BLUR = Pattern.compile("\"blur\"\\s*:\\s*(true|false)");
    private static final Pattern MCMETA_CLAMP = Pattern.compile("\"clamp\"\\s*:\\s*(true|false)");

    private enum UnsupportedReason {
        COMPUTE,
        GEOMETRY,
        TESSELLATION,
        UNIMPLEMENTED_STAGE,
        UNKNOWN_STAGE
    }

    private static final class UnsupportedStage {
        final String stageName;
        final UnsupportedReason reason;

        UnsupportedStage(String stageName, UnsupportedReason reason) {
            this.stageName = stageName;
            this.reason = reason;
        }
    }

    public final PackEnvironment environment;
    public final PackDiagnostics diagnostics;
    public final PackOptions options;
    public final ProgramSet programSet;
    public final boolean programSetPresent;
    public final String programSetName;
    public final boolean finalPassthrough;
    public final boolean prepareBeforeShadow;
    public final boolean breaksAnisotropy;
    public final boolean stars;
    public final boolean sky;
    public final boolean weather;
    public final boolean shadowEntities;
    public final boolean shadowBlockEntities;
    public final boolean shadowPlayer;
    public final boolean shadowTerrain;
    public final boolean shadowTranslucent;
    public final boolean particlesBeforeDeferred;
    public final String particlesOrdering;
    public final boolean backFaceSolid;
    public final boolean backFaceCutout;
    public final boolean backFaceCutoutMipped;
    public final boolean backFaceTranslucent;
    public final boolean frustumCulling;
    public final boolean occlusionCulling;
    public final boolean supportsColorCorrection;
    public final Map<String, BlendMode> programBlendModes;
    public final Map<String, Map<Integer, BlendMode>> bufferBlendModes;
    public final Map<String, float[]> programViewportOffsets;
    public final Map<String, dev.froyln.koris.render.ImageResources.Spec> imageSpecs;
    public final Map<Integer, dev.froyln.koris.render.StorageBuffers.Spec> ssboSpecs;
    public final Map<String, long[]> indirectDispatches;
    public final Map<String, SourceMap> sourceMaps;
    public final String vertex;
    public final String fragment;

    public final BlockAliases blockAliases;
    public final EntityAliases entityAliases;
    public final ItemAliases itemAliases;
    public final String gbufferTexture;
    public final PackTexture noiseTexture;
    public final Map<String, PackTexture> stageTextures;
    public final Map<String, AlphaTest> alphaTests;
    public final Map<String, Set<Integer>> disabledBlendTargets;
    public final Map<String, Float> programScales;
    public final Map<String, String> targetProperties;
    public final Map<String, String> cpuUniformTypes;
    public final CustomUniforms.CpuEvaluator cpuUniformEvaluator;
    public final boolean vignette;
    public final boolean sun;
    public final boolean moon;
    public final boolean separateAo;
    public final boolean oldLighting;
    public final boolean oldHandLight;
    public final boolean vanillaFog;
    public final boolean cloudsEnabled;
    public final boolean underwaterOverlay;
    public final boolean beaconBeamDepth;
    public final boolean rainDepth;

    public final String terrainVertex;
    public final String terrainFragment;
    public final String waterVertex;
    public final String waterFragment;
    public final String cloudsVertex;
    public final String cloudsFragment;
    public final String handVertex;
    public final String handFragment;
    public final String texturedVertex;
    public final String texturedFragment;
    public final String texturedLitVertex;
    public final String texturedLitFragment;
    public final String weatherVertex;
    public final String weatherFragment;
    public final String entitiesVertex;
    public final String entitiesFragment;
    public final String entitiesGlowingVertex;
    public final String entitiesGlowingFragment;
    public final String beaconBeamVertex;
    public final String beaconBeamFragment;
    public final String basicVertex;
    public final String basicFragment;
    public final String skyBasicVertex;
    public final String skyBasicFragment;
    public final String skyTexturedVertex;
    public final String skyTexturedFragment;
    public final String blockVertex;
    public final String blockFragment;
    public final String blockTranslucentVertex;
    public final String blockTranslucentFragment;
    public final String damagedBlockVertex;
    public final String damagedBlockFragment;
    public final String spiderEyesVertex;
    public final String spiderEyesFragment;
    public final String armorGlintVertex;
    public final String armorGlintFragment;
    public final String lightningVertex;
    public final String lightningFragment;

    public final String shadowVertex;
    public final String shadowFragment;

    public final List<ScreenSource> deferred;
    public final List<ScreenSource> composite;

    private static final class PackInventory {
        final Set<String> rootFiles = new HashSet<>();
        final Set<String> rootStageEntries = new TreeSet<>();
        final Map<String, Set<String>> dimensionStageEntries = new LinkedHashMap<>();
        String langPath;
    }

    private FinalPack(Reader reader, PackInventory inventory, PackEnvironment environment,
                      PackOptions.Selection optionSelection, PackDiagnostics diagnostics) throws IOException {
        this.environment = environment;
        this.diagnostics = diagnostics;
        long started = System.nanoTime();
        Map<Path, String> rawCache = new HashMap<>();
        int[] rawRemaining = { MAX_RAW_BYTES };
        int[] expandedRemaining = { MAX_EXPANDED_BYTES };
        int[] cacheStats = { 0, 0 }; // [0]=hits, [1]=misses
        Map<String, SourceMap> maps = new LinkedHashMap<>();

        // 1. Validate dimension.properties (if present) and select complete ProgramSet (no root merge).
        DimensionPrograms.DimensionMapping dimMapping = DimensionPrograms.DimensionMapping.DEFAULT;
        if (inventory.rootFiles.contains("dimension.properties")) {
            String dimProps = readRawText(reader, Paths.get("dimension.properties"), rawCache, rawRemaining, cacheStats);
            dimMapping = DimensionPrograms.parseMapping(dimProps, environment.defines, diagnostics);
        }
        DimensionPrograms.Selection dimSelection = DimensionPrograms.selectProgramSet(
                environment.dimension, environment.dimensionName, environment.providerClass,
                dimMapping, inventory.rootStageEntries, inventory.dimensionStageEntries, diagnostics);

        // 2. Discover options across reachable include graphs BEFORE preprocessing.
        Map<String, String> rawSourcesForOptions = collectSourcesForOptionDiscovery(
                reader, inventory, dimSelection, rawCache, rawRemaining);
        Map<String, PackOptions.OptionDef> discoveredOptions = PackOptions.discover(rawSourcesForOptions);
        Map<String, String> langMap = inventory.langPath != null
                ? PackOptions.parseLang(readRawText(reader, Paths.get(inventory.langPath), rawCache, rawRemaining, cacheStats))
                : Collections.emptyMap();

        String rawShadersProps = inventory.rootFiles.contains("shaders.properties")
                ? readRawText(reader, Paths.get("shaders.properties"), rawCache, rawRemaining, cacheStats) : "";

        // 3. Parse profiles and resolve default -> profile -> user option values.
        Map<String, String> defaultOptionValues = new LinkedHashMap<>();
        for (PackOptions.OptionDef def : discoveredOptions.values()) {
            defaultOptionValues.put(def.name, def.defaultValue);
        }
        Map<String, String> initialPropDefines = new LinkedHashMap<>();
        initialPropDefines.putAll(PackOptions.defaultOptionDefines(discoveredOptions, defaultOptionValues));
        initialPropDefines.putAll(environment.defines);

        Map<String, PackOptions.ProfileDef> profiles;
        Set<String> availablePrograms = collectProgramInventory(inventory);
        if (!rawShadersProps.isEmpty()) {
            ShaderPreprocessor.validateConditions(rawShadersProps, "shaders.properties");
            String preForProfiles;
            try {
                preForProfiles = ShaderPreprocessor.preprocessProperties(rawShadersProps, initialPropDefines);
            } catch (IllegalArgumentException failure) {
                throw diagnostics.reject(failure.getMessage());
            }
            profiles = PackOptions.parseProfiles(preForProfiles, discoveredOptions, availablePrograms, diagnostics);
        } else {
            profiles = Collections.emptyMap();
        }
        PackOptions resolvedOptions = PackOptions.resolve(
                discoveredOptions, profiles, optionSelection, PackOptions.MenuModel.empty(), langMap, diagnostics);
        diagnostics.activeProfile = resolvedOptions.activeProfile;

        if (!dimSelection.present) {
            // Valid pack for another vanilla dimension (e.g. world0-only queried for Nether/End).
            PackOptions.MenuModel menu = rawShadersProps.isEmpty()
                    ? PackOptions.MenuModel.empty()
                    : PackOptions.parseMenu(
                            ShaderPreprocessor.preprocessProperties(rawShadersProps, initialPropDefines),
                            discoveredOptions, profiles, diagnostics);
            this.options = PackOptions.resolve(discoveredOptions, profiles, optionSelection, menu, langMap, diagnostics);
            this.programSet = ProgramSet.EMPTY;
            this.programSetPresent = false;
            this.programSetName = null;
            this.finalPassthrough = false;
            this.prepareBeforeShadow = false;
            this.breaksAnisotropy = false;
            this.stars = true;
            this.sky = true;
            this.weather = true;
            this.shadowEntities = true;
            this.shadowBlockEntities = true;
            this.shadowPlayer = false;
            this.shadowTerrain = true;
            this.shadowTranslucent = true;
            this.particlesBeforeDeferred = false;
            this.particlesOrdering = "after";
            this.backFaceSolid = false;
            this.backFaceCutout = false;
            this.backFaceCutoutMipped = false;
            this.backFaceTranslucent = false;
            this.frustumCulling = true;
            this.occlusionCulling = true;
            this.supportsColorCorrection = false;
            this.programBlendModes = Collections.emptyMap();
            this.bufferBlendModes = Collections.emptyMap();
            this.programViewportOffsets = Collections.emptyMap();
            this.imageSpecs = Collections.emptyMap();
            this.ssboSpecs = Collections.emptyMap();
            this.indirectDispatches = Collections.emptyMap();
            this.sourceMaps = Collections.emptyMap();
            this.vertex = null;
            this.fragment = null;
            this.blockAliases = new BlockAliases("");
            this.entityAliases = new EntityAliases("", environment.defines);
            this.itemAliases = new ItemAliases("", environment.defines);
            this.gbufferTexture = null;
            this.noiseTexture = null;
            this.stageTextures = Collections.emptyMap();
            this.alphaTests = Collections.emptyMap();
            this.disabledBlendTargets = Collections.emptyMap();
            this.programScales = Collections.emptyMap();
            this.targetProperties = Collections.emptyMap();
            this.cpuUniformTypes = Collections.emptyMap();
            this.cpuUniformEvaluator = null;
            this.vignette = true;
            this.sun = true;
            this.moon = true;
            this.separateAo = false;
            this.oldLighting = true;
            this.oldHandLight = true;
            this.vanillaFog = true;
            this.cloudsEnabled = true;
            this.underwaterOverlay = true;
            this.beaconBeamDepth = false;
            this.rainDepth = true;
            this.terrainVertex = this.terrainFragment = null;
            this.waterVertex = this.waterFragment = null;
            this.cloudsVertex = this.cloudsFragment = null;
            this.handVertex = this.handFragment = null;
            this.texturedVertex = this.texturedFragment = null;
            this.texturedLitVertex = this.texturedLitFragment = null;
            this.weatherVertex = this.weatherFragment = null;
            this.entitiesVertex = this.entitiesFragment = null;
            this.entitiesGlowingVertex = this.entitiesGlowingFragment = null;
            this.beaconBeamVertex = this.beaconBeamFragment = null;
            this.basicVertex = this.basicFragment = null;
            this.skyBasicVertex = this.skyBasicFragment = null;
            this.skyTexturedVertex = this.skyTexturedFragment = null;
            this.blockVertex = this.blockFragment = null;
            this.blockTranslucentVertex = this.blockTranslucentFragment = null;
            this.damagedBlockVertex = this.damagedBlockFragment = null;
            this.spiderEyesVertex = this.spiderEyesFragment = null;
            this.armorGlintVertex = this.armorGlintFragment = null;
            this.lightningVertex = this.lightningFragment = null;
            this.shadowVertex = this.shadowFragment = null;
            this.deferred = Collections.emptyList();
            this.composite = Collections.emptyList();
            diagnostics.programSet = "none (dimension " + environment.dimension + ")";
            diagnostics.loadNanos = System.nanoTime() - started;
            return;
        }

        this.programSetPresent = true;
        this.programSetName = dimSelection.programSetName;
        diagnostics.programSet = dimSelection.programSetName;
        String dimPrefix = dimSelection.directoryPrefix;

        // 4. Classify ONLY the selected ProgramSet's stage entries via the declarative ProgramId/ProgramArrayId registry.
        Set<String> presentStageFiles = dimSelection.entries;
        EnumSet<ProgramId> presentNamed = EnumSet.noneOf(ProgramId.class);
        EnumMap<ProgramArrayId, TreeSet<Integer>> presentArrays = new EnumMap<>(ProgramArrayId.class);
        Map<String, String> presentComputes = new TreeMap<>();
        Map<String, UnsupportedStage> unsupportedStages = new TreeMap<>();
        classifySelectedProgramSet(presentStageFiles, dimPrefix, environment, presentNamed, presentArrays, presentComputes, unsupportedStages, diagnostics);

        // 5. Substitute resolved options into raw sources on demand via per-load substituted cache.
        Map<Path, String> substitutedCache = new HashMap<>();
        cacheStats[0] = 0;
        cacheStats[1] = 0;
        // Reuse rawCache so ZIP/disk bytes are never read twice against MAX_RAW_BYTES.
        Map<Path, String> expansionRawCache = rawCache;

        boolean hasFinalV = presentStageFiles.contains("final.vsh");
        boolean hasFinalF = presentStageFiles.contains("final.fsh");
        boolean finalDisabledByProfile = resolvedOptions.isProgramDisabledByProfile("final", dimPrefix);
        boolean finalDisabledEarly = false;
        if (!finalDisabledByProfile && rawShadersProps.contains("final.enabled")) {
            Map<String, String> defines = new LinkedHashMap<>(PackOptions.defaultOptionDefines(
                    discoveredOptions, resolvedOptions.effectiveValues));
            defines.putAll(environment.defines);
            java.util.Properties early = PackOptions.parseProperties(
                    ShaderPreprocessor.preprocessProperties(rawShadersProps, defines));
            finalDisabledEarly = "false".equals(early.getProperty("program." + dimPrefix + "final.enabled",
                    early.getProperty("program.final.enabled", "")).trim());
        }
        boolean usePassthroughFinal;
        SourceMap.MappedSource rawFinalVertex;
        SourceMap.MappedSource rawFinalFragment;

        if (!finalDisabledByProfile && !finalDisabledEarly && (hasFinalV || hasFinalF || presentStageFiles.contains("final.gsh"))) {
            if (!hasFinalV) {
                throw new IOException("Missing shader source: " + dimPrefix + "final.vsh");
            }
            if (!hasFinalF) {
                throw new IOException("Missing shader source: " + dimPrefix + "final.fsh");
            }
            usePassthroughFinal = false;
            rawFinalVertex = expandSubstituted(reader, Paths.get(dimPrefix + "final.vsh"),
                    expansionRawCache, substitutedCache, rawRemaining, expandedRemaining, cacheStats,
                    discoveredOptions, resolvedOptions.effectiveValues);
            rawFinalFragment = expandSubstituted(reader, Paths.get(dimPrefix + "final.fsh"),
                    expansionRawCache, substitutedCache, rawRemaining, expandedRemaining, cacheStats,
                    discoveredOptions, resolvedOptions.effectiveValues);
        } else {
            usePassthroughFinal = true;
            rawFinalVertex = SourceMap.of("<passthrough:final.vsh>", DimensionPrograms.PASSTHROUGH_FINAL_VSH);
            rawFinalFragment = SourceMap.of("<passthrough:final.fsh>", DimensionPrograms.PASSTHROUGH_FINAL_FSH);
        }

        // 6. Build effective defines from option-substituted final.fsh + all resolved option defines + system defines.
        Map<String, String> systemDefines = environment.defines;
        Map<String, String> packDefines = new LinkedHashMap<>();
        packDefines.putAll(PackOptions.defaultOptionDefines(discoveredOptions, resolvedOptions.effectiveValues));
        Map<String, String> finalDefines;
        try {
            finalDefines = ShaderPreprocessor.collectCandidateDefines(rawFinalFragment.source, systemDefines);
        } catch (IllegalArgumentException failure) {
            throw diagnostics.reject(failure.getMessage());
        }
        packDefines.putAll(finalDefines);
        // Ensure explicit option overrides (e.g. toggling a boolean option off) cannot be resurrected by stale defaults
        for (PackOptions.OptionDef def : discoveredOptions.values()) {
            if (def.kind == PackOptions.Kind.DEFINE_BOOL) {
                String eff = resolvedOptions.effectiveValues.get(def.name);
                if ("false".equals(eff) && !finalDefines.containsKey(def.name)) {
                    packDefines.remove(def.name);
                }
            }
        }
        packDefines.remove("FRAGMENT_SHADER");
        packDefines.remove("VERTEX_SHADER");
        packDefines.remove("COMPUTE_SHADER");
        packDefines.remove("FINAL");
        packDefines.keySet().removeIf(key -> key.startsWith("IRIS_FEATURE_"));
        packDefines.putAll(systemDefines);

        CustomUniforms uniforms = new CustomUniforms(rawShadersProps, packDefines, diagnostics);
        PackOptions.MenuModel menu = rawShadersProps.isEmpty()
                ? PackOptions.MenuModel.empty()
                : PackOptions.parseMenu(uniforms.preprocessedText(), discoveredOptions, profiles, diagnostics);
        this.options = PackOptions.resolve(discoveredOptions, profiles, optionSelection, menu, langMap, diagnostics);

        // If program.final.enabled disables final, switch to passthrough final.
        if (!usePassthroughFinal && (uniforms.programDisabledWithoutSource("final", dimPrefix)
                || !uniforms.programEnabled("final", dimPrefix, rawFinalVertex.source, rawFinalFragment.source))) {
            usePassthroughFinal = true;
            rawFinalVertex = SourceMap.of("<passthrough:final.vsh>", DimensionPrograms.PASSTHROUGH_FINAL_VSH);
            rawFinalFragment = SourceMap.of("<passthrough:final.fsh>", DimensionPrograms.PASSTHROUGH_FINAL_FSH);
            diagnostics.source(dimPrefix + "final", "disabled (passthrough active)");
        }
        if (finalDisabledEarly) diagnostics.source(dimPrefix + "final", "disabled (passthrough active)");
        this.finalPassthrough = usePassthroughFinal;

        // 7. Reject active unsupported stages unless explicitly disabled by profile or program.*.enabled.
        for (Map.Entry<String, UnsupportedStage> unsupported : unsupportedStages.entrySet()) {
            String fullPath = unsupported.getKey();
            UnsupportedStage info = unsupported.getValue();
            String stageName = info.stageName;
            if (info.reason == UnsupportedReason.TESSELLATION
                    && diagnostics.features().containsKey("optional:TESSELLATION_SHADERS")) {
                diagnostics.source(fullPath, "disabled (optional tessellation fallback)");
                continue;
            }
            String parent = fullPath.endsWith(".csh") ? computeParent(stageName) : stageName;
            if (this.options.isProgramDisabledByProfile(stageName, dimPrefix)
                    || this.options.isProgramDisabledByProfile(parent, dimPrefix)) {
                diagnostics.source(fullPath, "disabled (profile)");
                continue;
            }
            if (!uniforms.hasProgramCondition(stageName, dimPrefix)) stageName = parent;
            if (uniforms.programDisabledWithoutSource(stageName, dimPrefix)) {
                diagnostics.source(fullPath, "disabled (program condition)");
                continue;
            }
            String source = expandSubstituted(reader, Paths.get(fullPath),
                    expansionRawCache, substitutedCache, rawRemaining, expandedRemaining, cacheStats,
                    discoveredOptions, resolvedOptions.effectiveValues).source;
            if (!uniforms.hasProgramCondition(stageName, dimPrefix)
                    || uniforms.programEnabled(stageName, dimPrefix, source, source)) {
                diagnostics.source(fullPath, "rejected (" + rejectionTag(info.reason) + ")");
                throw diagnostics.reject(formatUnsupportedStageMessage(fullPath, info.reason, environment));
            }
            diagnostics.source(fullPath, "disabled (program condition)");
        }

        // 8. Parse alias files with option-substituted defines.
        String blockProperties = inventory.rootFiles.contains("block.properties")
                ? readRawText(reader, Paths.get("block.properties"), expansionRawCache, rawRemaining, cacheStats) : "";
        ShaderPreprocessor.validateConditions(blockProperties, "block.properties");
        blockAliases = BlockAliases.fromProperties(blockProperties, packDefines);
        entityAliases = new EntityAliases(inventory.rootFiles.contains("entity.properties")
                ? readRawText(reader, Paths.get("entity.properties"), expansionRawCache, rawRemaining, cacheStats) : "", packDefines);
        itemAliases = new ItemAliases(inventory.rootFiles.contains("item.properties")
                ? readRawText(reader, Paths.get("item.properties"), expansionRawCache, rawRemaining, cacheStats) : "", packDefines);

        gbufferTexture = uniforms.gbufferTexture();
        noiseTexture = uniforms.noiseTexture() == null ? null : loadPackTexture(reader, uniforms.noiseTexture(), rawRemaining);
        Map<String, PackTexture> loadedStageTextures = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : uniforms.stageTextures().entrySet()) {
            loadedStageTextures.put(entry.getKey(), loadPackTexture(reader, entry.getValue(), rawRemaining));
        }
        stageTextures = Collections.unmodifiableMap(loadedStageTextures);
        alphaTests = CustomUniforms.resolveForDimension(uniforms.alphaTests(), dimPrefix);
        disabledBlendTargets = CustomUniforms.resolveForDimension(uniforms.disabledBlendTargets(), dimPrefix);
        programScales = CustomUniforms.resolveForDimension(uniforms.programScales(), dimPrefix);
        targetProperties = Collections.unmodifiableMap(new java.util.LinkedHashMap<>(uniforms.targetProperties));
        cpuUniformTypes = uniforms.allUniformTypes();
        cpuUniformEvaluator = uniforms.expressionGraph().ordered.isEmpty() ? null : uniforms.createFullEvaluator();

        vignette = uniforms.vignette();
        sun = uniforms.sun;
        moon = uniforms.moon;
        separateAo = uniforms.separateAo;
        oldLighting = uniforms.oldLighting;
        oldHandLight = uniforms.oldHandLight;
        vanillaFog = uniforms.vanillaFog;
        cloudsEnabled = uniforms.cloudsEnabled;
        underwaterOverlay = uniforms.underwaterOverlay;
        beaconBeamDepth = uniforms.beaconBeamDepth;
        rainDepth = uniforms.rainDepth;
        prepareBeforeShadow = uniforms.prepareBeforeShadow;
        breaksAnisotropy = uniforms.breaksAnisotropy;
        stars = uniforms.stars;
        sky = uniforms.sky;
        weather = uniforms.weather;
        shadowEntities = uniforms.shadowEntities;
        shadowBlockEntities = uniforms.shadowBlockEntities;
        shadowPlayer = uniforms.shadowPlayer;
        shadowTerrain = uniforms.shadowTerrain;
        shadowTranslucent = uniforms.shadowTranslucent;
        particlesBeforeDeferred = uniforms.particlesBeforeDeferred;
        particlesOrdering = uniforms.particlesOrdering;
        backFaceSolid = uniforms.backFaceSolid;
        backFaceCutout = uniforms.backFaceCutout;
        backFaceCutoutMipped = uniforms.backFaceCutoutMipped;
        backFaceTranslucent = uniforms.backFaceTranslucent;
        frustumCulling = uniforms.frustumCulling;
        occlusionCulling = uniforms.occlusionCulling;
        supportsColorCorrection = uniforms.supportsColorCorrection;
        programBlendModes = CustomUniforms.resolveForDimension(uniforms.programBlendModes(), dimPrefix);
        bufferBlendModes = CustomUniforms.resolveForDimension(uniforms.bufferBlendModes(), dimPrefix);
        programViewportOffsets = CustomUniforms.resolveForDimension(uniforms.programViewportOffsets(), dimPrefix);
        imageSpecs = uniforms.imageSpecs();
        ssboSpecs = uniforms.ssboSpecs();
        indirectDispatches = uniforms.indirectDispatches();

        SourceMap.MappedSource finalV = rawFinalVertex;
        SourceMap.MappedSource finalF = rawFinalFragment;
        vertex = finalV.source;
        fragment = finalF.source;
        maps.put("final.vsh", finalV.sourceMap);
        maps.put("final.fsh", finalF.sourceMap);

        EnumMap<ProgramId, ProgramSet.ProgramSource> directPrograms = new EnumMap<>(ProgramId.class);
        SourceMap.MappedSource finalG = usePassthroughFinal ? null
                : readGeometry(reader, presentStageFiles, dimPrefix, "final", uniforms, this.options,
                        expansionRawCache, substitutedCache, rawRemaining, expandedRemaining, cacheStats, maps);
        directPrograms.put(ProgramId.FINAL, new ProgramSet.ProgramSource(
                "final", ProgramId.FINAL, null, -1, finalV.source, finalF.source,
                finalV.sourceMap, finalF.sourceMap,
                finalG == null ? null : finalG.source, finalG == null ? null : finalG.sourceMap,
                null, null, null, null, 1.0f, usePassthroughFinal));

        // 9. Load supported named stages (gbuffers + shadow) via ProgramId registry.
        for (ProgramId id : ProgramId.values()) {
            if (id == ProgramId.FINAL || !id.supportedInLegacy || !presentNamed.contains(id)) {
                continue;
            }
            ProgramSet.ProgramSource loaded = readNamedStage(reader, presentStageFiles, dimPrefix, id,
                    uniforms, this.options, expansionRawCache, substitutedCache,
                    rawRemaining, expandedRemaining, cacheStats, maps);
            if (loaded != null) {
                directPrograms.put(id, loaded);
            }
        }

        // 10. Load numbered raster array stages (setup, begin, shadowcomp, prepare, deferred, composite).
        boolean shadowActive = directPrograms.containsKey(ProgramId.SHADOW);
        EnumMap<ProgramArrayId, List<ProgramSet.ProgramSource>> arrayPrograms = new EnumMap<>(ProgramArrayId.class);
        for (ProgramArrayId arrayId : ProgramArrayId.values()) {
            TreeSet<Integer> indices = presentArrays.get(arrayId);
            if (indices == null || indices.isEmpty()) {
                arrayPrograms.put(arrayId, Collections.emptyList());
                continue;
            }
            List<ProgramSet.ProgramSource> loadedArray = readArrayStages(reader, presentStageFiles, dimPrefix,
                    arrayId, indices, shadowActive, expansionRawCache, substitutedCache,
                    rawRemaining, expandedRemaining, cacheStats, uniforms, this.options, maps);
            arrayPrograms.put(arrayId, loadedArray);
        }

        // 10b. Load compute stages (.csh) for supported array families.
        EnumMap<ProgramArrayId, List<ProgramSet.ComputeSource>> computePrograms = new EnumMap<>(ProgramArrayId.class);
        for (Map.Entry<String, String> compEntry : presentComputes.entrySet()) {
            String fullPath = compEntry.getKey();
            String stageBase = compEntry.getValue();
            String parent = computeParent(stageBase);
            if (this.options.isProgramDisabledByProfile(stageBase, dimPrefix)
                    || this.options.isProgramDisabledByProfile(parent, dimPrefix)) {
                diagnostics.source(fullPath, "disabled (profile)");
                continue;
            }
            String condition = uniforms.hasProgramCondition(stageBase, dimPrefix) ? stageBase : parent;
            if (uniforms.programDisabledWithoutSource(condition, dimPrefix)) {
                diagnostics.source(fullPath, "disabled (program condition)");
                continue;
            }
            SourceMap.MappedSource cRaw = expandSubstituted(reader, Paths.get(fullPath),
                    expansionRawCache, substitutedCache, rawRemaining, expandedRemaining, cacheStats,
                    this.options.options, this.options.effectiveValues);
            if (uniforms.hasProgramCondition(condition, dimPrefix)
                    && !uniforms.programEnabled(condition, dimPrefix, cRaw.source, cRaw.source)) {
                diagnostics.source(fullPath, "disabled (program condition)");
                continue;
            }
            long[] command = indirectDispatches.get(stageBase);
            if (command != null) {
                dev.froyln.koris.render.StorageBuffers.Spec buffer = ssboSpecs.get((int) command[0]);
                if (buffer == null || (!buffer.relative && command[1] > buffer.sizeBytes - 12L)) {
                    throw diagnostics.reject(fullPath + " requires 12 bytes at offset " + command[1]
                            + " in bufferObject." + command[0] + " ("
                            + (buffer == null ? "missing" : "declared " + buffer.sizeBytes) + ")");
                }
            }
            SourceMap.MappedSource cApplied = cRaw;
            ParsedCompute parsed = parseComputeStageName(stageBase);
            if (parsed != null) {
                computePrograms.computeIfAbsent(parsed.arrayId, k -> new ArrayList<>())
                        .add(new ProgramSet.ComputeSource(stageBase, parsed.arrayId, parsed.index, parsed.letter,
                                cApplied.source, cApplied.sourceMap));
                diagnostics.source(fullPath, "active (compute)");
                maps.put(stageBase + ".csh", cApplied.sourceMap);
            }
        }

        this.programSet = new ProgramSet(dimSelection.programSetName, true, usePassthroughFinal,
                uniforms.prepareBeforeShadow, directPrograms, arrayPrograms, computePrograms);

        if (this.programSet.hasDirect(ProgramId.SHADOW)
                && this.programSet.resolve(ProgramId.TERRAIN_SOLID) == null
                && this.programSet.resolve(ProgramId.TERRAIN_CUTOUT) == null) {
            throw new IOException("Shadow programs require a terrain program");
        }

        boolean hasAnyNonFinalRaster = directPrograms.size() > 1;
        if (!hasAnyNonFinalRaster) {
            for (List<ProgramSet.ProgramSource> list : arrayPrograms.values()) {
                if (!list.isEmpty()) {
                    hasAnyNonFinalRaster = true;
                    break;
                }
            }
        }
        if (!hasAnyNonFinalRaster) {
            for (List<ProgramSet.ComputeSource> list : computePrograms.values()) {
                if (!list.isEmpty()) {
                    hasAnyNonFinalRaster = true;
                    break;
                }
            }
        }
        if (usePassthroughFinal && !hasFinalV && !hasFinalF && !hasAnyNonFinalRaster) {
            throw diagnostics.reject("Unsupported shader pack feature: shader pack contains no active raster stages");
        }

        // Derive compatibility fields directly from ProgramSet (single source of truth).
        ProgramSet.ProgramSource p;
        p = directPrograms.get(ProgramId.TERRAIN);
        terrainVertex = p == null ? null : p.vertex; terrainFragment = p == null ? null : p.fragment;
        p = directPrograms.get(ProgramId.WATER);
        waterVertex = p == null ? null : p.vertex; waterFragment = p == null ? null : p.fragment;
        p = directPrograms.get(ProgramId.CLOUDS);
        cloudsVertex = p == null ? null : p.vertex; cloudsFragment = p == null ? null : p.fragment;
        p = directPrograms.get(ProgramId.HAND);
        handVertex = p == null ? null : p.vertex; handFragment = p == null ? null : p.fragment;
        p = directPrograms.get(ProgramId.TEXTURED);
        texturedVertex = p == null ? null : p.vertex; texturedFragment = p == null ? null : p.fragment;
        p = directPrograms.get(ProgramId.TEXTURED_LIT);
        texturedLitVertex = p == null ? null : p.vertex; texturedLitFragment = p == null ? null : p.fragment;
        p = directPrograms.get(ProgramId.WEATHER);
        weatherVertex = p == null ? null : p.vertex; weatherFragment = p == null ? null : p.fragment;
        p = directPrograms.get(ProgramId.ENTITIES);
        entitiesVertex = p == null ? null : p.vertex; entitiesFragment = p == null ? null : p.fragment;
        p = directPrograms.get(ProgramId.ENTITIES_GLOWING);
        entitiesGlowingVertex = p == null ? null : p.vertex; entitiesGlowingFragment = p == null ? null : p.fragment;
        p = directPrograms.get(ProgramId.BEACON_BEAM);
        beaconBeamVertex = p == null ? null : p.vertex; beaconBeamFragment = p == null ? null : p.fragment;
        p = directPrograms.get(ProgramId.BASIC);
        basicVertex = p == null ? null : p.vertex; basicFragment = p == null ? null : p.fragment;
        p = directPrograms.get(ProgramId.SKY_BASIC);
        skyBasicVertex = p == null ? null : p.vertex; skyBasicFragment = p == null ? null : p.fragment;
        p = directPrograms.get(ProgramId.SKY_TEXTURED);
        skyTexturedVertex = p == null ? null : p.vertex; skyTexturedFragment = p == null ? null : p.fragment;
        p = directPrograms.get(ProgramId.BLOCK);
        blockVertex = p == null ? null : p.vertex; blockFragment = p == null ? null : p.fragment;
        p = directPrograms.get(ProgramId.BLOCK_TRANSLUCENT);
        blockTranslucentVertex = p == null ? null : p.vertex; blockTranslucentFragment = p == null ? null : p.fragment;
        p = directPrograms.get(ProgramId.DAMAGED_BLOCK);
        damagedBlockVertex = p == null ? null : p.vertex; damagedBlockFragment = p == null ? null : p.fragment;
        p = directPrograms.get(ProgramId.SPIDER_EYES);
        spiderEyesVertex = p == null ? null : p.vertex; spiderEyesFragment = p == null ? null : p.fragment;
        p = directPrograms.get(ProgramId.ARMOR_GLINT);
        armorGlintVertex = p == null ? null : p.vertex; armorGlintFragment = p == null ? null : p.fragment;
        p = directPrograms.get(ProgramId.LIGHTNING);
        lightningVertex = p == null ? null : p.vertex; lightningFragment = p == null ? null : p.fragment;
        p = directPrograms.get(ProgramId.SHADOW);
        shadowVertex = p == null ? null : p.vertex; shadowFragment = p == null ? null : p.fragment;

        deferred = toScreenSources(this.programSet.array(ProgramArrayId.DEFERRED));
        composite = toScreenSources(this.programSet.array(ProgramArrayId.COMPOSITE));

        this.sourceMaps = Collections.unmodifiableMap(maps);
        diagnostics.loadNanos = System.nanoTime() - started;
        diagnostics.rawBytes = MAX_RAW_BYTES - rawRemaining[0];
        diagnostics.expandedCharacters = MAX_EXPANDED_BYTES - expandedRemaining[0];
        diagnostics.cachedFiles = substitutedCache.size();
        diagnostics.cacheHits = cacheStats[0];
        diagnostics.cacheMisses = cacheStats[1];
        for (String source : substitutedCache.values()) {
            diagnostics.cachedBytes += source.getBytes(StandardCharsets.UTF_8).length;
        }
        diagnostics.source("final", usePassthroughFinal ? "active (passthrough)" : "active (raster)");
    }

    public SourceMap sourceMap(String stageFile) {
        return sourceMaps.get(stageFile);
    }

    private static void requirePair(Set<String> presentFiles, String dimPrefix, String stageBase) throws IOException {
        if (!presentFiles.contains(stageBase + ".vsh")) {
            throw new IOException("Missing shader source: " + dimPrefix + stageBase + ".vsh");
        }
        if (!presentFiles.contains(stageBase + ".fsh")) {
            throw new IOException("Missing shader source: " + dimPrefix + stageBase + ".fsh");
        }
    }

    private static String rejectionTag(UnsupportedReason reason) {
        switch (reason) {
            case COMPUTE: return "compute unavailable";
            case GEOMETRY: return "geometry stage unavailable";
            case TESSELLATION: return "tessellation stage unavailable";
            case UNKNOWN_STAGE: return "unknown stage";
            default: return "stage unavailable";
        }
    }

    private static String formatUnsupportedStageMessage(String fullPath, UnsupportedReason reason,
                                                        PackEnvironment environment) {
        String prefix = "Unsupported shader pack feature: " + fullPath;
        switch (reason) {
            case COMPUTE:
            case GEOMETRY:
                String feature = reason.name() + "_SHADERS";
                return prefix + " requires " + feature + "; " + environment.hardwareRequirement(feature);
            case TESSELLATION:
                return prefix + " requires TESSELLATION_SHADERS; Koris does not submit patch primitives";
            case UNKNOWN_STAGE:
                return prefix + "; unknown shader stage";
            default:
                return prefix + "; unsupported program for this stage";
        }
    }

    private static SourceMap.MappedSource readGeometry(
            Reader reader, Set<String> files, String prefix, String name, CustomUniforms uniforms,
            PackOptions options, Map<Path, String> rawCache, Map<Path, String> substitutedCache,
            int[] rawRemaining, int[] expandedRemaining, int[] cacheStats, Map<String, SourceMap> maps) throws IOException {
        String file = name + ".gsh";
        if (!files.contains(file)) return null;
        SourceMap.MappedSource geometry = expandSubstituted(reader, Paths.get(prefix + file),
                rawCache, substitutedCache, rawRemaining, expandedRemaining, cacheStats,
                options.options, options.effectiveValues);
        uniforms.diagnosticsSource(prefix + file, "active (geometry)");
        maps.put(file, geometry.sourceMap);
        return geometry;
    }

    private static ProgramSet.ProgramSource readNamedStage(
            Reader reader, Set<String> presentFiles, String dimPrefix, ProgramId id,
            CustomUniforms uniforms, PackOptions options,
            Map<Path, String> rawCache, Map<Path, String> substitutedCache,
            int[] rawRemaining, int[] expandedRemaining, int[] cacheStats,
            Map<String, SourceMap> maps) throws IOException {
        String stageBase = id.sourceName;
        if (options.isProgramDisabledByProfile(stageBase, dimPrefix)) {
            uniforms.diagnosticsSource(dimPrefix + stageBase, "disabled (profile)");
            return null;
        }
        if (uniforms.programDisabledWithoutSource(stageBase, dimPrefix)) {
            uniforms.diagnosticsSource(dimPrefix + stageBase, "disabled (program condition)");
            return null;
        }
        requirePair(presentFiles, dimPrefix, stageBase);
        SourceMap.MappedSource vRaw = expandSubstituted(reader, Paths.get(dimPrefix + stageBase + ".vsh"),
                rawCache, substitutedCache, rawRemaining, expandedRemaining, cacheStats,
                options.options, options.effectiveValues);
        SourceMap.MappedSource fRaw = expandSubstituted(reader, Paths.get(dimPrefix + stageBase + ".fsh"),
                rawCache, substitutedCache, rawRemaining, expandedRemaining, cacheStats,
                options.options, options.effectiveValues);
        if (uniforms.hasProgramCondition(stageBase, dimPrefix)
                && !uniforms.programEnabled(stageBase, dimPrefix, vRaw.source, fRaw.source)) {
            uniforms.diagnosticsSource(dimPrefix + stageBase, "disabled (program condition)");
            return null;
        }
        SourceMap.MappedSource vApplied = vRaw;
        SourceMap.MappedSource fApplied = fRaw;
        SourceMap.MappedSource gApplied = readGeometry(reader, presentFiles, dimPrefix, stageBase, uniforms,
                options, rawCache, substitutedCache, rawRemaining, expandedRemaining, cacheStats, maps);
        if (id == ProgramId.SHADOW) {
            uniforms.diagnosticsSource("shadow", "active (raster)");
        } else {
            uniforms.diagnosticsSource(stageBase + ".vsh", "active (raster)");
            uniforms.diagnosticsSource(stageBase + ".fsh", "active (raster)");
        }
        maps.put(stageBase + ".vsh", vApplied.sourceMap);
        maps.put(stageBase + ".fsh", fApplied.sourceMap);
        return new ProgramSet.ProgramSource(stageBase, id, null, -1,
                vApplied.source, fApplied.source, vApplied.sourceMap, fApplied.sourceMap,
                gApplied == null ? null : gApplied.source, gApplied == null ? null : gApplied.sourceMap,
                null, null, null, null,
                1.0f, false);
    }

    private static List<ProgramSet.ProgramSource> readArrayStages(
            Reader reader, Set<String> presentFiles, String dimPrefix,
            ProgramArrayId arrayId, TreeSet<Integer> indices, boolean shadowActive,
            Map<Path, String> rawCache, Map<Path, String> substitutedCache,
            int[] rawRemaining, int[] expandedRemaining, int[] cacheStats,
            CustomUniforms uniforms, PackOptions options,
            Map<String, SourceMap> maps) throws IOException {
        List<ProgramSet.ProgramSource> sources = new ArrayList<>();
        for (int index : indices) {
            String name = arrayId.stageName(index);
            String diagKey = dimPrefix.isEmpty() ? name : dimPrefix + name;
            if (options.isProgramDisabledByProfile(name, dimPrefix)) {
                uniforms.diagnosticsSource(diagKey, "disabled (profile)");
                continue;
            }
            if (uniforms.programDisabledWithoutSource(name, dimPrefix)) {
                uniforms.diagnosticsSource(diagKey, "disabled (program condition)");
                continue;
            }
            requirePair(presentFiles, dimPrefix, name);
            SourceMap.MappedSource vertex = expandSubstituted(reader, Paths.get(dimPrefix + name + ".vsh"),
                    rawCache, substitutedCache, rawRemaining, expandedRemaining, cacheStats,
                    options.options, options.effectiveValues);
            SourceMap.MappedSource fragment = expandSubstituted(reader, Paths.get(dimPrefix + name + ".fsh"),
                    rawCache, substitutedCache, rawRemaining, expandedRemaining, cacheStats,
                    options.options, options.effectiveValues);
            boolean enabled = uniforms.programEnabled(name, dimPrefix, vertex.source, fragment.source);
            if (!enabled) {
                uniforms.diagnosticsSource(diagKey, "disabled (program condition)");
                continue;
            }
            if (arrayId == ProgramArrayId.SHADOWCOMP && !shadowActive) {
                uniforms.diagnosticsSource(diagKey, "inactive (no shadow pass)");
                continue;
            }
            uniforms.diagnosticsSource(diagKey, "active (raster)");
            SourceMap.MappedSource appliedV = vertex;
            SourceMap.MappedSource appliedF = fragment;
            maps.put(name + ".vsh", appliedV.sourceMap);
            maps.put(name + ".fsh", appliedF.sourceMap);
            Float scale = !dimPrefix.isEmpty() && uniforms.programScales().containsKey(dimPrefix + name)
                    ? uniforms.programScales().get(dimPrefix + name)
                    : uniforms.programScales().get(name);
            SourceMap.MappedSource geometry = readGeometry(reader, presentFiles, dimPrefix, name, uniforms,
                    options, rawCache, substitutedCache, rawRemaining, expandedRemaining, cacheStats, maps);
            sources.add(new ProgramSet.ProgramSource(name, null, arrayId, index,
                    appliedV.source, appliedF.source, appliedV.sourceMap, appliedF.sourceMap,
                    geometry == null ? null : geometry.source, geometry == null ? null : geometry.sourceMap,
                    null, null, null, null, scale == null ? 1.0f : scale, false));
        }
        return Collections.unmodifiableList(sources);
    }

    private static List<ScreenSource> toScreenSources(List<ProgramSet.ProgramSource> list) {
        if (list.isEmpty()) {
            return Collections.emptyList();
        }
        List<ScreenSource> out = new ArrayList<>(list.size());
        for (ProgramSet.ProgramSource s : list) {
            out.add(new ScreenSource(s.name, s.vertex, s.fragment, s.vertexMap, s.fragmentMap, s.scale));
        }
        return Collections.unmodifiableList(out);
    }

    private static PackTexture loadPackTexture(Reader reader, String value, int[] rawRemaining) throws IOException {
        String trimmed = value.trim();
        if (trimmed.contains(" ") || trimmed.contains("\t")) {
            PackTexture.RawSpec spec = PackTexture.RawSpec.parse("texture", trimmed);
            String normalized = spec.path.startsWith("/") ? spec.path.substring(1) : spec.path;
            Path target = Paths.get(normalized).normalize();
            if (target.isAbsolute() || target.startsWith("..")) {
                throw new IOException("Pack texture escapes shaders: " + spec.path);
            }
            byte[] rawBytes = readBytes(reader, target, rawRemaining);
            boolean blur = true;
            boolean clamp = false;
            Path metaPath = Paths.get(normalized + ".mcmeta").normalize();
            try {
                byte[] metaBytes = readBytes(reader, metaPath, rawRemaining);
                String meta = new String(metaBytes, StandardCharsets.UTF_8);
                Matcher blurMatch = MCMETA_BLUR.matcher(meta);
                if (blurMatch.find()) blur = blurMatch.group(1).equals("true");
                Matcher clampMatch = MCMETA_CLAMP.matcher(meta);
                if (clampMatch.find()) clamp = clampMatch.group(1).equals("true");
            } catch (IOException ignored) {
            }
            return PackTexture.rawFile(rawBytes, spec, blur, clamp);
        }
        String path = trimmed;
        if (path.startsWith("minecraft:")) {
            return PackTexture.minecraftResource(path);
        }
        String normalized = path.startsWith("/") ? path.substring(1) : path;
        Path target = Paths.get(normalized).normalize();
        if (target.isAbsolute() || target.startsWith("..")) {
            throw new IOException("Pack texture escapes shaders: " + path);
        }
        byte[] png = readBytes(reader, target, rawRemaining);
        boolean blur = true;
        boolean clamp = false;
        Path metaPath = Paths.get(normalized + ".mcmeta").normalize();
        try {
            byte[] metaBytes = readBytes(reader, metaPath, rawRemaining);
            String meta = new String(metaBytes, StandardCharsets.UTF_8);
            Matcher blurMatch = MCMETA_BLUR.matcher(meta);
            if (blurMatch.find()) {
                blur = blurMatch.group(1).equals("true");
            }
            Matcher clampMatch = MCMETA_CLAMP.matcher(meta);
            if (clampMatch.find()) {
                clamp = clampMatch.group(1).equals("true");
            }
        } catch (IOException ignored) {
            // Optional .mcmeta file
        }
        return PackTexture.packFile(png, blur, clamp);
    }

    public static final class ScreenSource {
        public final String name;
        public final String vertex;
        public final String fragment;
        public final SourceMap vertexMap;
        public final SourceMap fragmentMap;
        public final float scale;

        private ScreenSource(String name, String vertex, String fragment,
                             SourceMap vertexMap, SourceMap fragmentMap, float scale) {
            this.name = name;
            this.vertex = vertex;
            this.fragment = fragment;
            this.vertexMap = vertexMap;
            this.fragmentMap = fragmentMap;
            this.scale = scale;
        }
    }

    public static List<String> discover(Path packDirectory) throws IOException {
        Files.createDirectories(packDirectory);
        Path root = packDirectory.toRealPath();
        List<String> packs = new ArrayList<>();
        try (Stream<Path> paths = Files.list(root)) {
            Iterator<Path> entries = paths.iterator();
            while (entries.hasNext()) {
                Path entry = entries.next();
                String name = entry.getFileName().toString();
                if (Files.isDirectory(entry)) {
                    if (Files.isDirectory(entry.resolve("shaders"))) {
                        packs.add(name);
                    }
                } else if (Files.isRegularFile(entry) && name.toLowerCase(Locale.ROOT).endsWith(".zip")) {
                    packs.add(name);
                }
            }
        } catch (UncheckedIOException e) {
            throw e.getCause();
        }
        Collections.sort(packs);
        return packs;
    }

    public static FinalPack read(Path packDirectory, String name) throws IOException {
        return read(packDirectory, name, PackEnvironment.offline(0, 0), PackOptions.Selection.DEFAULT);
    }

    public static FinalPack read(Path packDirectory, String name, PackEnvironment environment) throws IOException {
        return read(packDirectory, name, environment, PackOptions.Selection.DEFAULT);
    }

    public static FinalPack read(Path packDirectory, String name, PackEnvironment environment,
                                 Path configDir) throws IOException {
        PackOptions.Selection sel = configDir == null
                ? PackOptions.Selection.DEFAULT : PackOptions.readSelection(configDir, name);
        return read(packDirectory, name, environment, sel);
    }

    public static FinalPack read(Path packDirectory, String name, PackEnvironment environment,
                                 PackOptions.Selection optionSelection) throws IOException {
        PackDiagnostics diagnostics = new PackDiagnostics(environment);
        if (name.isEmpty() || name.equals(".") || name.equals("..") || name.contains("/") || name.contains("\\")) {
            throw new IOException("Expected a shader pack filename");
        }
        Path root = packDirectory.toRealPath();
        Path pack = root.resolve(name).toRealPath();
        if (!pack.startsWith(root)) {
            throw new IOException("Shader pack is outside shaderpacks");
        }
        if (Files.isDirectory(pack)) {
            Path shaders = pack.resolve("shaders").toRealPath();
            if (!shaders.startsWith(pack)) {
                throw new IOException("shaders directory is outside the pack");
            }
            PackInventory inventory;
            try (Stream<Path> paths = Files.walk(shaders)) {
                Iterator<Path> iter = paths.iterator();
                List<String> relEntries = new ArrayList<>();
                while (iter.hasNext()) {
                    Path entry = iter.next();
                    if (Files.isSymbolicLink(entry)) {
                        Path resolved;
                        try {
                            resolved = entry.toRealPath();
                        } catch (IOException e) {
                            throw new IOException("Shader source symlink escapes shaders: " + shaders.relativize(entry), e);
                        }
                        if (!resolved.startsWith(shaders)) {
                            throw new IOException("Shader source symlink escapes shaders: " + shaders.relativize(entry));
                        }
                    }
                    if (Files.isDirectory(entry) && !entry.equals(shaders)) {
                        relEntries.add(shaders.relativize(entry).toString() + "/");
                    } else if (!Files.isDirectory(entry)) {
                        relEntries.add(shaders.relativize(entry).toString());
                    }
                }
                inventory = buildInventory(relEntries.iterator(), diagnostics);
            } catch (UncheckedIOException e) {
                throw e.getCause();
            }
            return new FinalPack(path -> {
                Path source = resolveContainedFile(shaders, path);
                return Files.newInputStream(source);
            }, inventory, environment, optionSelection, diagnostics);
        }
        if (!name.toLowerCase(Locale.ROOT).endsWith(".zip") || !Files.isRegularFile(pack)) {
            throw new IOException("Expected a shader pack folder or ZIP");
        }
        try (ZipFile zip = new ZipFile(pack.toFile())) {
            if (zip.size() > MAX_ENTRIES) {
                throw new IOException("Too many shader pack entries");
            }
            List<String> zipEntries = new ArrayList<>();
            Iterator<? extends ZipEntry> zit = zip.stream().iterator();
            while (zit.hasNext()) {
                ZipEntry ze = zit.next();
                String entryName = ze.getName();
                if (entryName.indexOf('\0') >= 0) {
                    throw new IOException("Invalid shader archive entry: " + entryName);
                }
                if (entryName.startsWith("shaders/")) {
                    String sub = entryName.substring("shaders/".length());
                    String normalizedSub = sub.replace('\\', '/');
                    if (normalizedSub.startsWith("/") || Paths.get(normalizedSub).normalize().startsWith("..")) {
                        throw new IOException("Shader source escapes shaders: " + sub);
                    }
                    if (!normalizedSub.isEmpty()) {
                        zipEntries.add(normalizedSub);
                    }
                }
            }
            PackInventory inventory = buildInventory(zipEntries.iterator(), diagnostics);
            return new FinalPack(path -> {
                String key = path.toString().replace('\\', '/');
                if (key.indexOf('\0') >= 0 || key.startsWith("/") || Paths.get(key).normalize().startsWith("..")) {
                    throw new IOException("Shader include escapes shaders: " + path);
                }
                ZipEntry entry = zip.getEntry("shaders/" + key);
                if (entry == null || entry.isDirectory()) {
                    throw new IOException("Missing shader source: " + path);
                }
                return zip.getInputStream(entry);
            }, inventory, environment, optionSelection, diagnostics);
        }
    }

    private static Path resolveContainedFile(Path shaders, Path relative) throws IOException {
        Path normalized = relative.normalize();
        if (normalized.isAbsolute() || normalized.startsWith("..")) {
            throw new IOException("Shader include escapes shaders: " + relative);
        }
        Path current = shaders;
        for (Path part : normalized) {
            current = current.resolve(part);
            if (Files.isSymbolicLink(current)) {
                Path real;
                try {
                    real = current.toRealPath();
                } catch (IOException e) {
                    throw new IOException("Shader include escapes shaders: " + relative, e);
                }
                if (!real.startsWith(shaders)) {
                    throw new IOException("Shader include escapes shaders: " + relative);
                }
            }
        }
        if (!Files.exists(current, LinkOption.NOFOLLOW_LINKS) && !Files.exists(current)) {
            throw new IOException("Missing shader source: " + relative);
        }
        Path real = current.toRealPath();
        if (!real.startsWith(shaders)) {
            throw new IOException("Shader include escapes shaders: " + relative);
        }
        if (!Files.isRegularFile(real)) {
            throw new IOException("Invalid shader source: " + relative);
        }
        return real;
    }

    private static PackInventory buildInventory(Iterator<String> entries, PackDiagnostics diagnostics) throws IOException {
        PackInventory inv = new PackInventory();
        int count = 0;
        while (entries.hasNext()) {
            String raw = entries.next().replace('\\', '/');
            if (++count > MAX_ENTRIES) {
                throw new IOException("Too many shader pack entries");
            }
            String directory = raw.endsWith("/") ? raw.substring(0, raw.length() - 1) : raw;
            if (DimensionPrograms.isVanillaFolder(directory) && raw.endsWith("/")) {
                inv.dimensionStageEntries.computeIfAbsent(directory, k -> new TreeSet<>());
            }
            if (raw.isEmpty() || raw.endsWith("/")) {
                continue;
            }
            int slash = raw.indexOf('/');
            if (slash < 0) {
                if (raw.equals("shaders.properties") || raw.equals("block.properties")
                        || raw.equals("entity.properties") || raw.equals("item.properties")
                        || raw.equals("dimension.properties")) {
                    inv.rootFiles.add(raw);
                    continue;
                }
                if (isStageFileName(raw)) {
                    inv.rootStageEntries.add(raw);
                }
                continue;
            }
            String firstDir = raw.substring(0, slash);
            String sub = raw.substring(slash + 1);
            if (firstDir.equals("lang") && sub.equalsIgnoreCase("en_US.lang")) {
                inv.langPath = raw;
                continue;
            }
            if (DimensionPrograms.isVanillaFolder(firstDir)) {
                Path normalized = Paths.get(raw).normalize();
                String canonical = normalized.toString().replace('\\', '/');
                if (!normalized.startsWith(firstDir) || !canonical.equals(raw)) {
                    throw new IOException("Invalid dimension shader source: " + raw);
                }
                inv.dimensionStageEntries.computeIfAbsent(firstDir, k -> new TreeSet<>());
                if (sub.indexOf('/') < 0 && isStageFileName(sub)) {
                    inv.dimensionStageEntries.computeIfAbsent(firstDir, k -> new TreeSet<>()).add(sub);
                }
                continue;
            }
            if (firstDir.startsWith("world")) {
                continue;
            }
        }
        return inv;
    }

    private static boolean isStageFileName(String fileName) {
        return fileName.matches("[^/]+\\.(?:vsh|fsh|gsh|csh|tcs|tes)") || isOptionalExternalStage(fileName);
    }

    private static Set<String> collectProgramInventory(PackInventory inventory) {
        Set<String> programs = new LinkedHashSet<>();
        addProgramNames(programs, null, inventory.rootStageEntries);
        for (Map.Entry<String, Set<String>> dim : inventory.dimensionStageEntries.entrySet()) {
            if (DimensionPrograms.isVanillaFolder(dim.getKey())) {
                addProgramNames(programs, dim.getKey(), dim.getValue());
            }
        }
        return Collections.unmodifiableSet(programs);
    }

    private static void addProgramNames(Set<String> out, String dimFolder, Set<String> entries) {
        for (String entry : entries) {
            if (!entry.matches("[^/]+\\.(?:vsh|fsh|gsh|csh|tcs|tes)")) {
                continue;
            }
            String base = entry.substring(0, entry.lastIndexOf('.'));
            if (entry.endsWith(".csh")) {
                String parent = computeParent(base);
                out.add(parent);
                if (dimFolder != null) out.add(dimFolder + "/" + parent);
            }
            out.add(base);
            if (dimFolder != null) {
                out.add(dimFolder + "/" + base);
            }
        }
    }

    private static final class ParsedCompute {
        final ProgramArrayId arrayId;
        final int index;
        final char letter;

        ParsedCompute(ProgramArrayId arrayId, int index, char letter) {
            this.arrayId = arrayId;
            this.index = index;
            this.letter = letter;
        }
    }

    private static String computeParent(String base) {
        ParsedCompute parsed = parseComputeStageName(base);
        return parsed == null ? base : parsed.arrayId.stageName(parsed.index);
    }

    private static ParsedCompute parseComputeStageName(String base) {
        String core = base;
        char letter = 0;
        if (base.length() > 2 && base.charAt(base.length() - 2) == '_') {
            char c = base.charAt(base.length() - 1);
            if (c >= 'a' && c <= 'z') {
                letter = c;
                core = base.substring(0, base.length() - 2);
            }
        }
        ProgramArrayId.ParsedArrayStage arr = ProgramArrayId.parseStageName(core);
        return arr == null ? null : new ParsedCompute(arr.arrayId, arr.index, letter);
    }

    private static void classifySelectedProgramSet(Set<String> entries, String dimPrefix, PackEnvironment environment,
                                                   EnumSet<ProgramId> presentNamed,
                                                   EnumMap<ProgramArrayId, TreeSet<Integer>> presentArrays,
                                                   Map<String, String> presentComputes,
                                                   Map<String, UnsupportedStage> unsupportedStages,
                                                   PackDiagnostics diagnostics) throws IOException {
        for (String entry : entries) {
            String fullPath = dimPrefix + entry;
            if (entry.equals("final.vsh") || entry.equals("final.fsh")) {
                presentNamed.add(ProgramId.FINAL);
                continue;
            }
            if (isOptionalExternalStage(entry)) {
                diagnostics.source(fullPath, "not-applicable (external/version-specific)");
                continue;
            }
            if (isIncludeOnlyHelper(entry)) {
                continue;
            }
            if (entry.endsWith(".csh")) {
                String base = entry.substring(0, entry.length() - 4);
                ParsedCompute parsed = parseComputeStageName(base);
                if (parsed == null) {
                    unsupportedStages.put(fullPath, new UnsupportedStage(base, UnsupportedReason.UNIMPLEMENTED_STAGE));
                } else if (environment.hardwareSupports("COMPUTE_SHADERS")) {
                    presentComputes.put(fullPath, base);
                } else {
                    unsupportedStages.put(fullPath, new UnsupportedStage(base, UnsupportedReason.COMPUTE));
                }
                continue;
            }
            if (entry.endsWith(".gsh")) {
                String base = entry.substring(0, entry.length() - 4);
                ProgramId pid = ProgramId.fromSourceName(base);
                ProgramArrayId.ParsedArrayStage arr = ProgramArrayId.parseStageName(base);
                if ((pid == null || !pid.supportedInLegacy) && arr == null) {
                    unsupportedStages.put(fullPath, new UnsupportedStage(base, UnsupportedReason.UNIMPLEMENTED_STAGE));
                } else if (!environment.hardwareSupports("GEOMETRY_SHADERS")) {
                    unsupportedStages.put(fullPath, new UnsupportedStage(base, UnsupportedReason.GEOMETRY));
                } else if (pid != null) {
                    presentNamed.add(pid);
                } else {
                    presentArrays.computeIfAbsent(arr.arrayId, k -> new TreeSet<>()).add(arr.index);
                }
                continue;
            }
            if (entry.endsWith(".tcs") || entry.endsWith(".tes")) {
                String base = entry.substring(0, entry.length() - 4);
                ProgramId pid = ProgramId.fromSourceName(base);
                ProgramArrayId.ParsedArrayStage arr = ProgramArrayId.parseStageName(base);
                if ((pid == null || !pid.supportedInLegacy) && arr == null) {
                    unsupportedStages.put(fullPath, new UnsupportedStage(base, UnsupportedReason.UNIMPLEMENTED_STAGE));
                } else {
                    unsupportedStages.put(fullPath, new UnsupportedStage(base, UnsupportedReason.TESSELLATION));
                }
                continue;
            }
            if (entry.endsWith(".vsh") || entry.endsWith(".fsh")) {
                String base = entry.substring(0, entry.length() - 4);
                ProgramId pid = ProgramId.fromSourceName(base);
                if (pid != null) {
                    if (pid.supportedInLegacy) {
                        presentNamed.add(pid);
                    } else {
                        unsupportedStages.put(fullPath, new UnsupportedStage(base, UnsupportedReason.UNIMPLEMENTED_STAGE));
                    }
                    continue;
                }
                ProgramArrayId.ParsedArrayStage arr = ProgramArrayId.parseStageName(base);
                if (arr != null) {
                    presentArrays.computeIfAbsent(arr.arrayId, k -> new TreeSet<>()).add(arr.index);
                    continue;
                }
                diagnostics.source(fullPath, "not-applicable (non-standard stage)");
                continue;
            }
            throw diagnostics.reject("Unsupported shader pack feature: " + fullPath);
        }
    }

    private static boolean isIncludeOnlyHelper(String entry) {
        return entry.equals("gbuffers_solid.vsh") || entry.equals("gbuffers_solid.fsh");
    }

    private static Map<String, String> collectSourcesForOptionDiscovery(
            Reader reader, PackInventory inventory, DimensionPrograms.Selection selected,
            Map<Path, String> rawCache, int[] rawRemaining) throws IOException {
        Map<String, String> discoveredFiles = new LinkedHashMap<>();
        Set<Path> visited = new HashSet<>();
        int[] dummyStats = { 0, 0 };
        List<Path> roots = new ArrayList<>();
        // Walk selected ProgramSet first, then root and other vanilla dimensions so pack-wide options are visible.
        if (selected.present) {
            addDiscoverableStages(roots, selected.directoryPrefix, selected.entries);
        }
        addDiscoverableStages(roots, "", inventory.rootStageEntries);
        for (Map.Entry<String, Set<String>> dimEntry : inventory.dimensionStageEntries.entrySet()) {
            addDiscoverableStages(roots, dimEntry.getKey() + "/", dimEntry.getValue());
        }
        for (Path entryPath : roots) {
            walkIncludesForOptions(reader, entryPath, visited, discoveredFiles, rawCache, rawRemaining, dummyStats);
        }
        return discoveredFiles;
    }

    private static void addDiscoverableStages(List<Path> out, String prefix, Set<String> entries) {
        for (String entry : entries) {
            if (isOptionalExternalStage(entry) || isIncludeOnlyHelper(entry)) {
                continue;
            }
            if (!(entry.endsWith(".vsh") || entry.endsWith(".fsh"))) {
                continue;
            }
            String base = entry.substring(0, entry.length() - 4);
            ProgramId pid = ProgramId.fromSourceName(base);
            if ((pid != null && pid.supportedInLegacy) || ProgramArrayId.parseStageName(base) != null) {
                Path p = Paths.get(prefix + entry).normalize();
                if (!out.contains(p)) {
                    out.add(p);
                }
            }
        }
    }

    private static void walkIncludesForOptions(Reader reader, Path path, Set<Path> visited,
                                               Map<String, String> out, Map<Path, String> rawCache,
                                               int[] rawRemaining, int[] cacheStats) throws IOException {
        Path normalized = path.normalize();
        if (normalized.isAbsolute() || normalized.startsWith("..") || !visited.add(normalized)) {
            return;
        }
        String text;
        try {
            text = readRawText(reader, normalized, rawCache, rawRemaining, cacheStats);
        } catch (IOException missing) {
            // Defer missing-include/escape errors to active stage expansion after program disables are evaluated.
            return;
        }
        String displayPath = normalized.toString().replace('\\', '/');
        out.put(displayPath, text);
        String[] lines = text.isEmpty() ? new String[0] : text.split("\n", -1);
        boolean inBlock = false;
        for (String line : lines) {
            ShaderPreprocessor.ScannedLine scanned = ShaderPreprocessor.scanLine(line, inBlock);
            inBlock = scanned.nextInBlock;
            Matcher match = INCLUDE.matcher(scanned.stripped);
            if (match.matches()) {
                String include = match.group(1);
                if (include.isEmpty() || include.indexOf('\0') >= 0 || include.contains("\\")) {
                    continue;
                }
                Path parent = normalized.getParent();
                Path target = include.startsWith("/") || parent == null
                        ? Paths.get(include.startsWith("/") ? include.substring(1) : include)
                        : parent.resolve(include);
                target = target.normalize();
                if (!target.isAbsolute() && !target.startsWith("..")) {
                    walkIncludesForOptions(reader, target, visited, out, rawCache, rawRemaining, cacheStats);
                }
            }
        }
    }

    private static boolean isOptionalExternalStage(String entry) {
        return entry.matches("clrwl_[a-z0-9_]+\\.(?:vsh|fsh|gsh|csh|tcs|tes)")
                || entry.matches("dh_(?:terrain|water|shadow)[a-z0-9_]*\\.(?:vsh|fsh|gsh|csh|tcs|tes)")
                || entry.matches("voxy_[a-z0-9_]+\\.(?:vsh|fsh|gsh|csh|tcs|tes|glsl)")
                || entry.matches("photonics_[a-z0-9_]+\\.(?:vsh|fsh|gsh|csh|tcs|tes|glsl)")
                || entry.equals("voxy.json")
                || entry.matches("(?:gbuffers|shadow)_voxels\\.(?:vsh|fsh|gsh|csh|tcs|tes)")
                || entry.equals("gbuffers_line.vsh") || entry.equals("gbuffers_line.fsh");
    }

    private static SourceMap.MappedSource expandSubstituted(
            Reader reader, Path path, Map<Path, String> rawCache, Map<Path, String> substitutedCache,
            int[] rawRemaining, int[] expandedRemaining, int[] cacheStats,
            Map<String, PackOptions.OptionDef> optionDefs, Map<String, String> effectiveValues) throws IOException {
        SourceMap.Builder builder = new SourceMap.Builder();
        expandInto(reader, path, new ArrayDeque<>(), rawCache, substitutedCache,
                rawRemaining, expandedRemaining, cacheStats, optionDefs, effectiveValues, builder, null, 0);
        return builder.build();
    }

    private static void expandInto(Reader reader, Path path, Deque<Path> stack,
                                   Map<Path, String> rawCache, Map<Path, String> substitutedCache,
                                   int[] rawRemaining, int[] expandedRemaining, int[] cacheStats,
                                   Map<String, PackOptions.OptionDef> optionDefs, Map<String, String> effectiveValues,
                                   SourceMap.Builder builder, Path includedFrom, int includedAtLine) throws IOException {
        String displayPath = path.toString().replace('\\', '/');
        if (stack.contains(path)) {
            StringBuilder chain = new StringBuilder();
            boolean started = false;
            for (Path p : stack) {
                if (p.equals(path)) started = true;
                if (started) {
                    if (chain.length() > 0) chain.append(" -> ");
                    chain.append(p.toString().replace('\\', '/'));
                }
            }
            if (chain.length() > 0) chain.append(" -> ");
            chain.append(displayPath);
            String site = includedFrom != null
                    ? includedFrom.toString().replace('\\', '/') + ":" + includedAtLine
                    : displayPath + ":1";
            throw new IOException("Shader source " + site + ": include cycle: " + chain);
        }
        if (stack.size() >= MAX_INCLUDE_DEPTH) {
            String site = includedFrom != null
                    ? includedFrom.toString().replace('\\', '/') + ":" + includedAtLine
                    : displayPath + ":1";
            throw new IOException("Shader source " + site + ": include nesting limit exceeded: " + displayPath);
        }
        stack.addLast(path);
        String text = readSubstitutedText(reader, path, rawCache, substitutedCache,
                rawRemaining, cacheStats, optionDefs, effectiveValues);
        String[] lines = text.isEmpty() ? new String[0] : text.split("\n", -1);
        int lineCount = lines.length;
        if (lineCount > 0 && lines[lineCount - 1].isEmpty() && text.endsWith("\n")) {
            lineCount--;
        }
        boolean inBlockComment = false;
        for (int idx = 0; idx < lineCount; idx++) {
            String line = lines[idx];
            int lineNum = idx + 1;
            ShaderPreprocessor.ScannedLine scanned = ShaderPreprocessor.scanLine(line, inBlockComment);
            boolean lineStartedInBlock = inBlockComment;
            inBlockComment = scanned.nextInBlock;
            Matcher match = INCLUDE.matcher(scanned.stripped);
            if (match.matches()) {
                String include = match.group(1);
                if (include.isEmpty() || include.indexOf('\0') >= 0 || include.contains("\\")) {
                    throw new IOException("Shader source " + displayPath + ":" + lineNum
                            + ": Shader include escapes shaders: " + include);
                }
                Path parent = path.getParent();
                Path target = include.startsWith("/") || parent == null
                        ? Paths.get(include.startsWith("/") ? include.substring(1) : include)
                        : parent.resolve(include);
                target = target.normalize();
                if (target.isAbsolute() || target.startsWith("..")) {
                    throw new IOException("Shader source " + displayPath + ":" + lineNum
                            + ": Shader include escapes shaders: " + include);
                }
                if (lineStartedInBlock) {
                    builder.appendLine("*/", displayPath, lineNum);
                    expandedRemaining[0] -= 3;
                    if (expandedRemaining[0] < 0) {
                        throw new IOException("Expanded shader sources exceed 64 MiB");
                    }
                }
                try {
                    expandInto(reader, target, stack, rawCache, substitutedCache,
                            rawRemaining, expandedRemaining, cacheStats, optionDefs, effectiveValues,
                            builder, path, lineNum);
                } catch (IOException e) {
                    if (e.getMessage() != null && e.getMessage().startsWith("Missing shader source:")) {
                        throw new IOException("Shader source " + displayPath + ":" + lineNum + ": " + e.getMessage(), e);
                    }
                    throw e;
                }
                if (scanned.nextInBlock) {
                    builder.appendLine("/*", displayPath, lineNum);
                    expandedRemaining[0] -= 3;
                    if (expandedRemaining[0] < 0) {
                        throw new IOException("Expanded shader sources exceed 64 MiB");
                    }
                }
            } else {
                builder.appendLine(line, displayPath, lineNum);
                expandedRemaining[0] -= line.length() + 1;
                if (expandedRemaining[0] < 0) {
                    throw new IOException("Expanded shader sources exceed 64 MiB");
                }
            }
        }
        stack.removeLast();
    }

    private static String readSubstitutedText(Reader reader, Path path, Map<Path, String> rawCache,
                                              Map<Path, String> substitutedCache, int[] rawRemaining,
                                              int[] cacheStats, Map<String, PackOptions.OptionDef> optionDefs,
                                              Map<String, String> effectiveValues) throws IOException {
        String cached = substitutedCache.get(path);
        if (cached != null) {
            cacheStats[0]++;
            return cached;
        }
        cacheStats[1]++;
        String raw = rawCache.get(path);
        if (raw == null) {
            raw = ShaderPreprocessor.normalizeText(
                    new String(readBytes(reader, path, rawRemaining), StandardCharsets.UTF_8));
            rawCache.put(path, raw);
        }
        String substituted = PackOptions.substitute(raw, optionDefs, effectiveValues);
        substitutedCache.put(path, substituted);
        return substituted;
    }

    private static String readRawText(Reader reader, Path path, Map<Path, String> cache,
                                      int[] rawRemaining, int[] cacheStats) throws IOException {
        String cached = cache.get(path);
        if (cached != null) {
            cacheStats[0]++;
            return cached;
        }
        cacheStats[1]++;
        String text = ShaderPreprocessor.normalizeText(
                new String(readBytes(reader, path, rawRemaining), StandardCharsets.UTF_8));
        cache.put(path, text);
        return text;
    }

    private static byte[] readBytes(Reader reader, Path path, int[] remaining) throws IOException {
        ByteArrayOutputStream source = new ByteArrayOutputStream();
        try (InputStream input = reader.open(path)) {
            byte[] buffer = new byte[4096];
            int bytes;
            while ((bytes = input.read(buffer)) != -1) {
                remaining[0] -= bytes;
                if (remaining[0] < 0) {
                    throw new IOException("Shader pack sources exceed 16 MiB");
                }
                source.write(buffer, 0, bytes);
            }
        }
        return source.toByteArray();
    }

    @FunctionalInterface
    private interface Reader {
        InputStream open(Path relative) throws IOException;
    }
}

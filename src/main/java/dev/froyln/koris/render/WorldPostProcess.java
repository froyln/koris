package dev.froyln.koris.render;

import dev.froyln.koris.shaderpack.DimensionPrograms;
import dev.froyln.koris.shaderpack.FinalPack;
import dev.froyln.koris.shaderpack.PackEnvironment;
import dev.froyln.koris.shaderpack.PackOptions;
import dev.froyln.koris.shaderpack.PackSelection;
import dev.froyln.koris.shaderpack.ProgramId;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.shader.Framebuffer;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.monster.EntityCreeper;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.BlockRenderLayer;
import net.minecraft.world.DimensionType;
import org.apache.logging.log4j.LogManager;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GLContext;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.IntSupplier;

public final class WorldPostProcess {
    private static final boolean ENABLED = Boolean.getBoolean("koris.diagnosticWorld");

    private static PackPrograms programs;
    private static Method terrainLightingBridge;
    private static Method shaderTerrainBridge;
    private static Method shaderTerrainBridgeV2;
    private static int shaderBridgeVersion = -1;
    private static Map<IBlockState, Integer> appliedBlockAliases;
    private static Map<IBlockState, BlockRenderLayer> appliedLayerOverrides;
    private static int separateAoLayers;
    private static int unshadedLayers;
    private static WorldClient colorWorld;
    private static int colorDimension = Integer.MIN_VALUE;
    private static int framebuffer;
    private static int texture;
    private static int sceneDepth;
    private static int opaqueDepth;
    private static int noHandDepth;
    private static int handDepth;
    private static int handDepthProgram;
    private static int width;
    private static int height;
    private static String activePack;
    private static PackOptions activePackOptions;
    private static PackOptions.Selection activeOptionSelection = PackOptions.Selection.DEFAULT;
    private static Integer activeDimension;
    private static String activeProgramSet;
    private static boolean dimensionPaused;
    private static Integer failedDimension;
    private static int meshRebuildCount;
    private static long lastTransitionLoadNanos;
    private static long lastTransitionCompileNanos;
    private static boolean initialized;
    private static boolean logged;
    private static Integer gatedDimensionId;
    private static Framebuffer colorFramebuffer;
    private static int formattedTexture;
    private static int originalColorFormat;

    private static boolean renderingWorldEntities;
    private static boolean renderingFirstPersonHand;
    private static boolean setupPending;
    private static boolean frameCameraCaptured;
    private static boolean frameSetupExecuted;
    private static volatile boolean traceEnabled = Boolean.getBoolean("koris.tracePasses");
    private static long traceFrameNumber;
    private static long traceWindowStart;
    private static int traceWindowFrames;
    private static List<PassPlan.FrameEvent> frameTraceEvents;
    private static volatile PassPlan.FrameTrace lastFrameTrace;
    private static int currentEntityId = -1;
    private static float entityColorR;
    private static float entityColorG;
    private static float entityColorB;
    private static float entityColorA;
    private static int currentBlockEntityId = -1;
    private static int currentRenderedItemId = -1;
    private static PackPrograms.GeometryPass currentGeometry;

    private WorldPostProcess() {
    }

    private static int currentDimensionId(Minecraft client) {
        if (client.world == null || client.world.provider == null || client.world.provider.getDimensionType() == null) {
            return DimensionPrograms.OVERWORLD;
        }
        return client.world.provider.getDimensionType().getId();
    }

    private static boolean active(Minecraft client) {
        if (programs == null || dimensionPaused || client.world == null || client.world.provider == null
                || client.world.provider.getDimensionType() == null) {
            return false;
        }
        int dimId = currentDimensionId(client);
        return DimensionPrograms.isVanillaDimension(dimId)
                && (activeDimension == null || activeDimension.intValue() == dimId);
    }

    public static boolean showVignette(Minecraft client) {
        return !active(client) || programs.vignette || client.gameSettings.anaglyph
                || !OpenGlHelper.isFramebufferEnabled();
    }

    public static boolean showUnderwaterOverlay(Minecraft client) {
        return !active(client) || programs.underwaterOverlay || client.gameSettings.anaglyph
                || !OpenGlHelper.isFramebufferEnabled();
    }

    public static boolean showCelestialTexture(Minecraft client, boolean sun) {
        return !active(client) || (sun ? programs.sun : programs.moon) || client.gameSettings.anaglyph
                || !OpenGlHelper.isFramebufferEnabled();
    }

    public static boolean showSky(Minecraft client) {
        return !active(client) || programs.sky || client.gameSettings.anaglyph
                || !OpenGlHelper.isFramebufferEnabled();
    }

    public static boolean showStars(Minecraft client) {
        return !active(client) || programs.stars || client.gameSettings.anaglyph
                || !OpenGlHelper.isFramebufferEnabled();
    }

    public static boolean particlesBeforeDeferred(Minecraft client) {
        return active(client) && programs.particlesBeforeDeferred && !client.gameSettings.anaglyph
                && OpenGlHelper.isFramebufferEnabled();
    }

    public static float sunPathRotation(Minecraft client) {
        return active(client) && OpenGlHelper.isFramebufferEnabled() && !client.gameSettings.anaglyph
                ? programs.shadowSettings.sunPathRotation : 0;
    }

    public static Path packDirectory(Minecraft client) {
        return client.gameDir.toPath().resolve("shaderpacks");
    }

    public static Path configDirectory(Minecraft client) {
        return client.gameDir.toPath().resolve("config");
    }

    public static String activePack(Minecraft client) {
        if (!initialized) {
            initialize(client);
        }
        return activePack;
    }

    public static PackOptions activeOptions(Minecraft client) {
        if (!initialized) {
            initialize(client);
        }
        return activePackOptions;
    }

    public static String activeProgramSet() {
        return dimensionPaused ? "paused" : activeProgramSet;
    }

    public static int activeDimension() {
        return activeDimension == null ? Integer.MIN_VALUE : activeDimension;
    }

    public static int meshRebuildCount() {
        return meshRebuildCount;
    }

    public static long lastTransitionLoadNanos() {
        return lastTransitionLoadNanos;
    }

    public static long lastTransitionCompileNanos() {
        return lastTransitionCompileNanos;
    }

    public static boolean isTraceEnabled() {
        return traceEnabled;
    }

    public static void setTraceEnabled(boolean enabled) {
        traceEnabled = enabled;
        if (!enabled) {
            frameTraceEvents = null;
        }
    }

    public static PassPlan.FrameTrace lastFrameTrace() {
        return lastFrameTrace;
    }

    public static void clearLastFrameTrace() {
        lastFrameTrace = null;
    }

    public static PassPlan activePassPlan() {
        return programs == null ? PassPlan.EMPTY : programs.passPlan;
    }

    static void recordTraceEvent(PassPlan.Phase phase, String name, String resolvedSource, long cpuNanos) {
        if (traceEnabled && frameTraceEvents != null) {
            frameTraceEvents.add(new PassPlan.FrameEvent(phase, name, resolvedSource, null,
                    Collections.emptySet(), cpuNanos));
        }
    }

    public static void beginHud(Minecraft client) {
        if (!traceEnabled) {
            return;
        }
        List<PassPlan.FrameEvent> events = frameTraceEvents;
        if (events != null) {
            events.add(new PassPlan.FrameEvent(PassPlan.Phase.HUD, "hud", "vanilla", null,
                    Collections.emptySet(), 0L));
            lastFrameTrace = new PassPlan.FrameTrace(
                    traceFrameNumber,
                    activePack,
                    activeProgramSet(),
                    activeDimension(),
                    programs != null && programs.prepareBeforeShadow,
                    frameSetupExecuted,
                    events);
            frameTraceEvents = null;
        }
    }

    private static final class CompiledCandidate {
        final PackPrograms programs;
        final PackOptions options;
        final String programSetName;
        final boolean paused;
        final int dimension;
        final long loadNanos;
        final long compileNanos;

        CompiledCandidate(PackPrograms programs, PackOptions options, String programSetName,
                          boolean paused, int dimension, long loadNanos, long compileNanos) {
            this.programs = programs;
            this.options = options;
            this.programSetName = programSetName;
            this.paused = paused;
            this.dimension = dimension;
            this.loadNanos = loadNanos;
            this.compileNanos = compileNanos;
        }
    }

    public static void apply(Minecraft client, String name) throws IOException {
        if (!client.isCallingFromMinecraftThread()) {
            throw new IllegalStateException("Shader packs must be applied on the client thread");
        }
        PackOptions.Selection selection = name == null
                ? PackOptions.Selection.DEFAULT : PackOptions.readSelection(configDirectory(client), name);
        applyInternal(client, name, selection, false);
    }

    public static void applyOptions(Minecraft client, String name, PackOptions.Selection selection) throws IOException {
        if (!client.isCallingFromMinecraftThread()) {
            throw new IllegalStateException("Shader pack options must be applied on the client thread");
        }
        if (name == null || name.isEmpty()) {
            throw new IllegalArgumentException("Shader pack options require an active pack name");
        }
        applyInternal(client, name, selection == null ? PackOptions.Selection.DEFAULT : selection, true);
    }

    interface PersistenceOps {
        byte[] readSnapshot(Path optFile) throws IOException;
        void writeOptions(Path optFile, String packName, PackOptions.Selection selection) throws IOException;
        void restoreOptions(Path optFile, byte[] previousBytes) throws IOException;
        void writeSelection(Path selectionFile, String packName) throws IOException;
    }

    static final PersistenceOps DEFAULT_PERSISTENCE = new PersistenceOps() {
        @Override
        public byte[] readSnapshot(Path optFile) throws IOException {
            try {
                return PackOptions.readBoundedBytes(optFile);
            } catch (java.nio.file.NoSuchFileException e) {
                return null;
            }
        }

        @Override
        public void writeOptions(Path optFile, String packName, PackOptions.Selection selection) throws IOException {
            PackOptions.writeSelectionToFile(optFile, packName, selection);
        }

        @Override
        public void restoreOptions(Path optFile, byte[] previousBytes) throws IOException {
            if (previousBytes != null) {
                PackOptions.writeBytesAtomically(optFile, previousBytes);
            } else {
                java.nio.file.Files.deleteIfExists(optFile);
            }
        }

        @Override
        public void writeSelection(Path selectionFile, String packName) throws IOException {
            PackSelection.write(selectionFile, packName);
        }
    };

    static void persistTransaction(Path configDir, Path selectionFile, String name,
                                   PackOptions.Selection selection, boolean persistOptions,
                                   boolean writeSelectionFile, PersistenceOps ops) throws IOException {
        Path optFile = null;
        byte[] previousOptBytes = null;
        boolean optionsReplaced = false;
        try {
            if (persistOptions) {
                optFile = PackOptions.optionsFile(configDir, name);
                previousOptBytes = ops.readSnapshot(optFile);
                ops.writeOptions(optFile, name, selection);
                optionsReplaced = true;
            }
            if (writeSelectionFile) {
                ops.writeSelection(selectionFile, name);
            }
        } catch (IOException | RuntimeException failure) {
            if (optionsReplaced && optFile != null) {
                try {
                    ops.restoreOptions(optFile, previousOptBytes);
                } catch (IOException rollbackFailure) {
                    failure.addSuppressed(rollbackFailure);
                }
            }
            throw failure;
        }
    }

    static <T> T commitPersistence(T currentPipeline, T candidatePipeline, Runnable deleteCandidate,
                                   Path configDir, Path selectionFile, String name,
                                   PackOptions.Selection selection, boolean persistOptions,
                                   boolean writeSelectionFile, PersistenceOps ops) throws IOException {
        boolean saved = false;
        try {
            persistTransaction(configDir, selectionFile, name, selection, persistOptions, writeSelectionFile, ops);
            saved = true;
            return candidatePipeline;
        } finally {
            if (!saved && deleteCandidate != null) {
                deleteCandidate.run();
            }
        }
    }

    private static void applyInternal(Minecraft client, String name, PackOptions.Selection selection,
                                      boolean persistOptions) throws IOException {
        CompiledCandidate candidate;
        try {
            candidate = name == null ? null : compilePack(client, name, selection);
        } catch (IOException | RuntimeException failure) {
            LogManager.getLogger("Koris").warn("Shader pack activation failed in load/compile; retained {}: {}",
                    activePack == null ? "Off" : activePack, failure.getMessage());
            throw failure;
        }
        boolean writeSelectionFile = !persistOptions || !name.equals(activePack);
        try {
            commitPersistence(programs, candidate == null ? null : candidate.programs,
                    candidate != null && candidate.programs != null ? candidate.programs::delete : null,
                    configDirectory(client), selectionFile(client), name, selection,
                    persistOptions, writeSelectionFile, DEFAULT_PERSISTENCE);
        } catch (IOException | RuntimeException failure) {
            LogManager.getLogger("Koris").warn("Shader pack activation failed in persistence; retained {}: {}",
                    activePack == null ? "Off" : activePack, failure.getMessage());
            throw failure;
        }
        if (candidate == null) {
            install(null, null, null, PackOptions.Selection.DEFAULT, null, false, null);
        } else {
            lastTransitionLoadNanos = candidate.loadNanos;
            lastTransitionCompileNanos = candidate.compileNanos;
            install(candidate.programs, name, candidate.options, selection,
                    candidate.programSetName, candidate.paused, candidate.dimension);
        }
        initialized = true;
        if (candidate == null || candidate.programs == null) {
            releaseTarget();
        }
    }

    private static Path selectionFile(Minecraft client) {
        return configDirectory(client).resolve("koris-pack.txt");
    }

    public static boolean isPackActive() {
        return programs != null && !dimensionPaused;
    }

    public static BlockRenderLayer resolveVanillaBlockLayer(Block block) {
        return resolveVanillaBlockLayer(null, block);
    }

    public static BlockRenderLayer resolveVanillaBlockLayer(IBlockState state, Block block) {
        if (programs != null && !dimensionPaused && programs.layerOverrides != null && !programs.layerOverrides.isEmpty()) {
            BlockRenderLayer override = state != null ? programs.layerOverrides.get(state) : null;
            if (override == null) {
                override = programs.layerOverrides.get(block.getDefaultState());
            }
            if (override != null) {
                return override;
            }
        }
        return block.getRenderLayer();
    }

    static int detectShaderBridgeVersion() {
        if (shaderBridgeVersion >= 0) {
            return shaderBridgeVersion;
        }
        try {
            Class<?> renderer = Class.forName("me.jellysquid.mods.sodium.client.render.SodiumWorldRenderer");
            try {
                Method versionMethod = renderer.getMethod("getShaderBridgeVersion");
                int v = ((Integer) versionMethod.invoke(null)).intValue();
                if (v >= 2) {
                    shaderTerrainBridgeV2 = renderer.getMethod("setShaderTerrainV2",
                            int.class, int.class, Map.class, Map.class);
                    shaderTerrainBridge = renderer.getMethod("setShaderTerrain",
                            int.class, int.class, Map.class);
                    shaderBridgeVersion = v;
                    return v;
                }
            } catch (ReflectiveOperationException ignored) {
            }
            shaderTerrainBridge = renderer.getMethod("setShaderTerrain", int.class, int.class, Map.class);
            shaderBridgeVersion = 1;
            return 1;
        } catch (ReflectiveOperationException e) {
            shaderBridgeVersion = 0;
            return 0;
        }
    }

    static boolean hasTrueTangentBridge() {
        return detectShaderBridgeVersion() >= 2;
    }

    static void requireShaderTerrainBridge() {
        requireShaderTerrainBridge(false);
    }

    static void requireShaderTerrainBridge(boolean needsLayerOverrides) {
        int version = detectShaderBridgeVersion();
        if (version == 0) {
            throw new IllegalStateException("Shader terrain attributes require the matching LiteOptimizer renderer");
        }
        if (needsLayerOverrides && version < 2) {
            throw new IllegalStateException("Koris requires LiteOptimizer shader bridge 2 for layer overrides");
        }
    }

    private static CompiledCandidate compilePack(Minecraft client, String name,
                                                 PackOptions.Selection selection) throws IOException {
        if (!GLContext.getCapabilities().OpenGL30) {
            throw new IllegalStateException("Koris shader packs require OpenGL 3.0");
        }
        PackEnvironment env = PackPrograms.detectEnvironment(client);
        FinalPack pack;
        try {
            pack = FinalPack.read(packDirectory(client), name, env, selection);
        } catch (dev.froyln.koris.shaderpack.PackDiagnostics.Rejection failure) {
            LogManager.getLogger("Koris").info("Koris rejected feature manifest {}: {}", name, failure.diagnostics);
            throw failure;
        }
        LogManager.getLogger("Koris").info("Koris feature manifest {}: {}", name, pack.diagnostics);
        if (!pack.programSetPresent) {
            return new CompiledCandidate(null, pack.options, null, true, env.dimension, pack.diagnostics.loadNanos, 0L);
        }
        boolean hasTerrainOrWater = pack.programSet.resolve(ProgramId.TERRAIN_SOLID) != null
                || pack.programSet.resolve(ProgramId.TERRAIN_CUTOUT) != null
                || pack.programSet.resolve(ProgramId.WATER) != null;
        if ((pack.separateAo || !pack.oldLighting) && hasTerrainOrWater
                && terrainLightingBridge == null) {
            try {
                Class<?> renderer = Class.forName("me.jellysquid.mods.sodium.client.render.SodiumWorldRenderer");
                terrainLightingBridge = renderer.getMethod("setShaderLightingLayers", int.class, int.class);
            } catch (ReflectiveOperationException e) {
                throw new IOException("Pack terrain lighting requires the matching LiteOptimizer renderer", e);
            }
        }
        long started = System.nanoTime();
        PackPrograms candidate = PackPrograms.compile(client, pack);
        try {
            candidate.validateTargets(client.getFramebuffer());
        } catch (RuntimeException e) {
            candidate.delete();
            throw e;
        }
        long compileNanos = System.nanoTime() - started;
        LogManager.getLogger("Koris").info("Koris candidate compile {} [dim={}, set={}]: {} ns",
                name, env.dimension, pack.programSetName, compileNanos);
        return new CompiledCandidate(candidate, pack.options, pack.programSetName, false,
                env.dimension, pack.diagnostics.loadNanos, compileNanos);
    }

    private static void install(PackPrograms candidate, String name, PackOptions options,
                                PackOptions.Selection optionSelection, String programSet,
                                boolean paused, Integer dimension) {
        restoreColorFormat();
        if (programs != null) {
            if (programs.shadow != 0 && (candidate == null || candidate.shadow == 0)) {
                ShadowDepthPass.shutdown();
            }
            programs.delete();
        }
        programs = candidate;
        colorWorld = null;
        colorDimension = Integer.MIN_VALUE;
        activePack = name;
        activePackOptions = options;
        activeOptionSelection = optionSelection == null ? PackOptions.Selection.DEFAULT : optionSelection;
        activeProgramSet = programSet;
        dimensionPaused = paused;
        activeDimension = dimension;
        failedDimension = null;
        width = 0;
        height = 0;
        logged = false;
        setupPending = candidate != null;
        frameCameraCaptured = false;
        frameSetupExecuted = false;
        frameTraceEvents = null;
        currentGeometry = null;
    }

    private static void initialize(Minecraft client) {
        initialized = true;
        String name = System.getProperty("koris.shaderPack");
        try {
            if (name == null) {
                name = PackSelection.read(selectionFile(client));
            }
            if (name != null && !name.isEmpty()) {
                PackOptions.Selection sel = PackOptions.readSelection(configDirectory(client), name);
                CompiledCandidate candidate = compilePack(client, name, sel);
                lastTransitionLoadNanos = candidate.loadNanos;
                lastTransitionCompileNanos = candidate.compileNanos;
                install(candidate.programs, name, candidate.options, sel,
                        candidate.programSetName, candidate.paused, candidate.dimension);
            } else if (name == null && ENABLED && GLContext.getCapabilities().OpenGL30) {
                install(new PackPrograms(compileDiagnostic()), null, null, PackOptions.Selection.DEFAULT,
                        "diagnostic", false, null);
            }
        } catch (IOException | IllegalStateException | IllegalArgumentException e) {
            LogManager.getLogger("Koris").warn("Koris final pass disabled for {}", name, e);
        }
    }

    private static void sampleFrames(Minecraft client) {
        if (client.currentScreen != null || client.world == null) {
            traceWindowFrames = 0;
            return;
        }
        long now = System.nanoTime();
        if (traceWindowFrames == 0) traceWindowStart = now;
        if (++traceWindowFrames <= 120) return;
        traceWindowFrames = 0;
        Runtime runtime = Runtime.getRuntime();
        long targets = programs == null || programs.colors == null ? 0 : programs.colors.allocatedBytes;
        java.util.Set<String> passes = new java.util.LinkedHashSet<>();
        PassPlan.FrameTrace trace = lastFrameTrace;
        if (trace != null && programs != null && java.util.Objects.equals(trace.packName, activePack)) {
            for (PassPlan.FrameEvent event : trace.events) passes.add(event.name);
        }
        LogManager.getLogger("Koris").info("Koris sample pack={} dimension={} size={}x{} frames=120 meanMs={} heapBytes={} colorBytes={} passes={}",
                activePack, currentDimensionId(client), client.displayWidth, client.displayHeight,
                (now - traceWindowStart) / 120000000.0, runtime.totalMemory() - runtime.freeMemory(), targets, passes);
    }

    public static void beginWorldPass(Minecraft client) {
        if (!initialized) {
            initialize(client);
        }
        if (traceEnabled) sampleFrames(client);
        if (activePack != null && client.world != null && client.world.provider != null) {
            DimensionType dimType = client.world.provider.getDimensionType();
            int dimId = dimType != null ? dimType.getId() : Integer.MIN_VALUE;
            String providerClass = client.world.provider.getClass().getName();
            if (!DimensionPrograms.isVanillaDimension(dimId)) {
                if (gatedDimensionId == null || gatedDimensionId.intValue() != dimId) {
                    gatedDimensionId = dimId;
                    LogManager.getLogger("Koris").info(
                            "Koris shader pack paused in unsupported non-vanilla dimension: {} (id={}, type={}, provider={})",
                            activePack, dimId, dimType, providerClass);
                }
            } else {
                gatedDimensionId = null;
                if (activeDimension == null || activeDimension.intValue() != dimId) {
                    if (failedDimension == null || failedDimension.intValue() != dimId) {
                        transitionDimension(client, dimId, dimType, providerClass);
                    }
                }
            }
        } else {
            gatedDimensionId = null;
        }
        frameCameraCaptured = false;
        boolean enabled = active(client);
        if (!enabled || client.gameSettings.anaglyph || !OpenGlHelper.isFramebufferEnabled()) {
            restoreColorFormat();
        }
        int layers = 0;
        if (enabled && !client.gameSettings.anaglyph && OpenGlHelper.isFramebufferEnabled()) {
            if (programs.geometry(ProgramId.TERRAIN_SOLID) != null) {
                layers |= 1 << BlockRenderLayer.SOLID.ordinal();
            }
            if (programs.geometry(ProgramId.TERRAIN_CUTOUT) != null) {
                layers |= (1 << BlockRenderLayer.CUTOUT.ordinal()) | (1 << BlockRenderLayer.CUTOUT_MIPPED.ordinal());
            }
            if (programs.geometry(ProgramId.WATER) != null) {
                layers |= 1 << BlockRenderLayer.TRANSLUCENT.ordinal();
            }
        }
        int separateAo = enabled && programs.separateAo ? layers : 0;
        int unshaded = enabled && !programs.oldLighting ? layers : 0;
        Map<IBlockState, Integer> aliases = enabled && !client.gameSettings.anaglyph
                && OpenGlHelper.isFramebufferEnabled() ? programs.blockAliases : null;
        Map<IBlockState, BlockRenderLayer> layerOverrides = enabled && !client.gameSettings.anaglyph
                && OpenGlHelper.isFramebufferEnabled() ? programs.layerOverrides : null;
        if (separateAo == separateAoLayers && unshaded == unshadedLayers
                && sameBlockAliases(aliases, appliedBlockAliases)
                && sameLayerOverrides(layerOverrides, appliedLayerOverrides)) {
            return;
        }
        try {
            if (shaderTerrainBridgeV2 != null) {
                shaderTerrainBridgeV2.invoke(null, separateAo, unshaded, aliases, layerOverrides);
            } else if (shaderTerrainBridge != null) {
                shaderTerrainBridge.invoke(null, separateAo, unshaded, aliases);
            } else if (terrainLightingBridge != null) {
                terrainLightingBridge.invoke(null, separateAo, unshaded);
            }
            appliedBlockAliases = aliases;
            appliedLayerOverrides = layerOverrides;
            separateAoLayers = separateAo;
            unshadedLayers = unshaded;
            meshRebuildCount++;
        } catch (ReflectiveOperationException e) {
            LogManager.getLogger("Koris").warn("Koris could not update LiteOptimizer terrain format", e);
            shutdown();
        }
    }

    static boolean sameLayerOverrides(Map<?, ?> a, Map<?, ?> b) {
        if (a == b) {
            return true;
        }
        if (a == null || b == null || a.size() != b.size()) {
            return false;
        }
        for (Map.Entry<?, ?> entry : a.entrySet()) {
            if (!java.util.Objects.equals(entry.getValue(), b.get(entry.getKey()))) {
                return false;
            }
        }
        return true;
    }

    static boolean sameBlockAliases(Map<?, Integer> a, Map<?, Integer> b) {
        if (a == b) {
            return true;
        }
        if (a == null || b == null || a.size() != b.size()) {
            return false;
        }
        for (Map.Entry<?, Integer> entry : a.entrySet()) {
            if (!java.util.Objects.equals(entry.getValue(), b.get(entry.getKey()))) {
                return false;
            }
        }
        return true;
    }

    private static void transitionDimension(Minecraft client, int targetDim, DimensionType dimType,
                                            String providerClass) {
        Integer previousDim = activeDimension;
        if (dimType != DimensionType.OVERWORLD && dimType != DimensionType.NETHER && dimType != DimensionType.THE_END) {
            LogManager.getLogger("Koris").warn(
                    "Koris custom provider ambiguity for dimension {}: DimensionType={}, provider={}",
                    targetDim, dimType, providerClass);
        }
        try {
            CompiledCandidate candidate = compilePack(client, activePack, activeOptionSelection);
            lastTransitionLoadNanos = candidate.loadNanos;
            lastTransitionCompileNanos = candidate.compileNanos;
            install(candidate.programs, activePack, candidate.options, activeOptionSelection,
                    candidate.programSetName, candidate.paused, candidate.dimension);
            if (candidate.paused) {
                releaseTarget();
                LogManager.getLogger("Koris").info(
                        "Koris dimension transition {} -> {}: pack {} has no program set; paused",
                        previousDim, targetDim, activePack);
            } else {
                LogManager.getLogger("Koris").info(
                        "Koris dimension transition {} -> {} [programSet={}, pack={}, loadNs={}, compileNs={}]",
                        previousDim, targetDim, candidate.programSetName, activePack,
                        candidate.loadNanos, candidate.compileNanos);
            }
        } catch (IOException | RuntimeException failure) {
            LogManager.getLogger("Koris").warn(
                    "Koris dimension transition failed for {} in dimension {} ({}); pausing shaders for this dimension: {}",
                    activePack, targetDim, dimType, failure.getMessage());
            restoreColorFormat();
            if (programs != null) {
                if (programs.shadow != 0) {
                    ShadowDepthPass.shutdown();
                }
                programs.delete();
                programs = null;
            }
            releaseTarget();
            dimensionPaused = true;
            activeDimension = null;
            activeProgramSet = null;
            failedDimension = targetDim;
        }
    }

    public static void captureCamera(Minecraft client, int pass, float partialTicks, boolean early) {
        if (!initialized) {
            initialize(client);
        }
        if (pass != 2 || !active(client) || !OpenGlHelper.isFramebufferEnabled()) {
            return;
        }
        if (frameCameraCaptured) {
            if (!early && programs.camera != null) {
                programs.camera.refreshPostFog(client, partialTicks);
            }
            return;
        }
        frameCameraCaptured = true;
        if (traceEnabled) {
            traceFrameNumber++;
            frameSetupExecuted = false;
            frameTraceEvents = new ArrayList<>();
        }
        if (programs.camera != null) {
            programs.camera.capture(client, partialTicks, programs.shadowSettings, programs.itemAliases);
        }
        Framebuffer world = client.getFramebuffer();
        try {
            programs.beginResources(world.framebufferWidth, world.framebufferHeight);
        } catch (IllegalStateException failure) {
            LogManager.getLogger("Koris").warn("Koris frame resources failed for {}", activePack, failure);
            shutdown();
            return;
        }
        int curDim = currentDimensionId(client);
        boolean worldChanged = client.world != colorWorld || curDim != colorDimension;
        if (worldChanged) {
            colorWorld = client.world;
            colorDimension = curDim;
            setupPending = true;
        }
        if (programs.colors != null) {
            int previousDraw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
            int previousRead = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
            GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_TEXTURE_BIT | GL11.GL_COLOR_BUFFER_BIT
                    | GL11.GL_PIXEL_MODE_BIT);
            try {
                GL11.glDisable(GL11.GL_SCISSOR_TEST);
                if (width != world.framebufferWidth || height != world.framebufferHeight) setupPending = true;
                prepare(world.framebufferWidth, world.framebufferHeight);
                if (ensureColorFormat(world)) {
                    GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, world.framebufferObject);
                    GL11.glColorMask(true, true, true, true);
                    GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
                }
                if (worldChanged || (programs.camera != null && programs.camera.cameraCut)) {
                    programs.colors.resetHistory();
                }
                programs.colors.beginFrame(world.framebufferWidth, world.framebufferHeight);
                if (!programs.colors.descriptors[0].clearEnabled || programs.colors.worldClearOverride)
                    programs.colors.copyWorld(world, false);
            } catch (IllegalStateException e) {
                LogManager.getLogger("Koris").warn("Koris color targets disabled for {}", activePack, e);
                shutdown();
                return;
            } finally {
                GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, previousRead);
                GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, previousDraw);
                GL11.glPopAttrib();
            }
        }
        boolean hasSetup = hasScreenPasses(PassPlan.Phase.SETUP, programs.setup) || !programs.setupCompute.isEmpty();
        boolean hasBegin = hasScreenPasses(PassPlan.Phase.BEGIN, programs.begin) || !programs.beginCompute.isEmpty();
        if (hasSetup || hasBegin) {
            boolean resized = width != world.framebufferWidth || height != world.framebufferHeight;
            boolean runSetup = hasSetup && (setupPending || resized);
            if (runSetup) {
                renderScreenPassList(client, PassPlan.Phase.SETUP, programs.setup, programs.setupCompute);
                setupPending = false;
                frameSetupExecuted = true;
            }
            if (hasBegin && active(client)) {
                renderScreenPassList(client, PassPlan.Phase.BEGIN, programs.begin, programs.beginCompute);
            }
        }
    }

    public static void applyFog(Minecraft client) {
        if (active(client) && !programs.vanillaFog) {
            GlStateManager.disableFog();
        }
    }

    public static void renderShadow(Minecraft client, float partialTicks) {
        if (!active(client) || !OpenGlHelper.isFramebufferEnabled()) {
            return;
        }
        if (programs.prepareBeforeShadow) {
            renderScreenPassList(client, PassPlan.Phase.PREPARE, programs.prepare, programs.prepareCompute);
            if (!active(client)) return;
            if (!ShadowDepthPass.render(client, partialTicks, programs)) {
                shutdown();
            }
        } else {
            if (!ShadowDepthPass.render(client, partialTicks, programs)) {
                shutdown();
                return;
            }
            if (active(client)) {
                renderScreenPassList(client, PassPlan.Phase.PREPARE, programs.prepare, programs.prepareCompute);
            }
        }
    }

    private static ProgramId terrainProgramId(BlockRenderLayer layer) {
        if (layer == BlockRenderLayer.TRANSLUCENT) {
            return ProgramId.WATER;
        }
        if (layer == BlockRenderLayer.SOLID) {
            return ProgramId.TERRAIN_SOLID;
        }
        return ProgramId.TERRAIN_CUTOUT;
    }

    public static boolean hasTerrain(Minecraft client, BlockRenderLayer layer) {
        if (!initialized) {
            initialize(client);
        }
        return active(client) && programs.geometry(terrainProgramId(layer)) != null
                && !client.gameSettings.anaglyph && OpenGlHelper.isFramebufferEnabled();
    }

    public static int drawTerrain(Minecraft client, BlockRenderLayer layer, IntSupplier draw) {
        boolean water = layer == BlockRenderLayer.TRANSLUCENT;
        ProgramId requested = terrainProgramId(layer);
        PackPrograms.GeometryPass pass = programs.geometry(requested);
        boolean backFace = (layer == BlockRenderLayer.SOLID && programs.backFaceSolid)
                || (layer == BlockRenderLayer.CUTOUT && programs.backFaceCutout)
                || (layer == BlockRenderLayer.CUTOUT_MIPPED && programs.backFaceCutoutMipped)
                || (layer == BlockRenderLayer.TRANSLUCENT && programs.backFaceTranslucent);
        if (!backFace) {
            return drawGeometry(client, requested, pass, water, false, false, false, draw);
        }
        boolean prevCull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        GL11.glDisable(GL11.GL_CULL_FACE);
        try {
            return drawGeometry(client, requested, pass, water, false, false, false, draw);
        } finally {
            if (prevCull) {
                GL11.glEnable(GL11.GL_CULL_FACE);
            }
        }
    }

    public static void drawClouds(Minecraft client, Runnable draw) {
        if (active(client) && !programs.cloudsEnabled && !client.gameSettings.anaglyph
                && OpenGlHelper.isFramebufferEnabled()) {
            return;
        }
        drawVanillaGeometry(client, ProgramId.CLOUDS, active(client) ? programs.geometry(ProgramId.CLOUDS) : null, false, false, draw);
    }

    public static void renderWorldEntities(Runnable draw) {
        boolean previous = renderingWorldEntities;
        renderingWorldEntities = true;
        try {
            draw.run();
        } finally {
            renderingWorldEntities = previous;
        }
    }

    public static void drawEntity(Minecraft client, Entity entity, boolean outline, float partialTicks, Runnable draw) {
        if (ShadowDepthPass.isRenderingShadow() || !renderingWorldEntities || outline || !active(client)) {
            draw.run();
            return;
        }
        boolean translucentEntity = GL11.glIsEnabled(GL11.GL_BLEND) && entity != null && entity.isInvisible();
        ProgramId requested = (entity != null && entity.isGlowing()) ? ProgramId.ENTITIES_GLOWING
                : translucentEntity ? ProgramId.ENTITIES_TRANSLUCENT : ProgramId.ENTITIES;
        PackPrograms.GeometryPass pass = programs.geometry(requested);
        int prevId = currentEntityId;
        float prevR = entityColorR, prevG = entityColorG, prevB = entityColorB, prevA = entityColorA;
        currentEntityId = programs.entityAliases == null ? -1 : programs.entityAliases.resolve(entity);
        computeEntityColor(entity, partialTicks);
        try {
            drawVanillaGeometry(client, requested, pass, false, false, draw);
        } finally {
            currentEntityId = prevId;
            entityColorR = prevR;
            entityColorG = prevG;
            entityColorB = prevB;
            entityColorA = prevA;
            if (currentGeometry != null) {
                if (currentGeometry.entityIdLoc >= 0) GL20.glUniform1i(currentGeometry.entityIdLoc, currentEntityId);
                if (currentGeometry.entityColorLoc >= 0) {
                    GL20.glUniform4f(currentGeometry.entityColorLoc, entityColorR, entityColorG, entityColorB, entityColorA);
                }
            }
        }
    }

    private static void computeEntityColor(Entity entity, float partialTicks) {
        entityColorR = 0.0f;
        entityColorG = 0.0f;
        entityColorB = 0.0f;
        entityColorA = 0.0f;
        if (entity instanceof EntityLivingBase) {
            EntityLivingBase living = (EntityLivingBase) entity;
            if (living.hurtTime > 0 || living.deathTime > 0) {
                entityColorR = 1.0f;
                entityColorA = 0.3f;
            } else if (entity instanceof EntityCreeper) {
                float flash = ((EntityCreeper) entity).getCreeperFlashIntensity(partialTicks);
                if ((int) (flash * 10.0f) % 2 != 0) {
                    entityColorR = 1.0f;
                    entityColorG = 1.0f;
                    entityColorB = 1.0f;
                    entityColorA = Math.min(0.8f, flash);
                }
            }
        }
    }

    public static void drawBlockEntity(Minecraft client, TileEntity tileEntity, Runnable draw) {
        PackPrograms.GeometryPass pass = !ShadowDepthPass.isRenderingShadow() && renderingWorldEntities && active(client)
                ? programs.geometry(ProgramId.BLOCK) : null;
        if (pass == null) {
            draw.run();
            return;
        }
        int prevId = currentBlockEntityId;
        currentBlockEntityId = resolveBlockEntityId(tileEntity);
        try {
            drawVanillaGeometry(client, ProgramId.BLOCK, pass, false, false, draw);
        } finally {
            currentBlockEntityId = prevId;
            if (currentGeometry != null && currentGeometry.blockEntityIdLoc >= 0) {
                GL20.glUniform1i(currentGeometry.blockEntityIdLoc, currentBlockEntityId);
            }
        }
    }

    private static int resolveBlockEntityId(TileEntity tileEntity) {
        if (tileEntity == null) {
            return -1;
        }
        Block block = tileEntity.getBlockType();
        if (block == null) {
            return -1;
        }
        if (programs.blockAliases != null && tileEntity.hasWorld()) {
            IBlockState state = tileEntity.getWorld().getBlockState(tileEntity.getPos());
            Integer alias = programs.blockAliases.get(state);
            if (alias != null) {
                return alias;
            }
        }
        return Block.getIdFromBlock(block);
    }

    public static void drawDamagedBlock(Minecraft client, Runnable draw) {
        drawVanillaGeometry(client, ProgramId.DAMAGED_BLOCK,
                active(client) ? programs.geometry(ProgramId.DAMAGED_BLOCK) : null, false, false, draw);
    }

    public static void drawSpiderEyes(Minecraft client, Runnable draw) {
        drawVanillaGeometry(client, ProgramId.SPIDER_EYES,
                renderingWorldEntities && active(client) ? programs.geometry(ProgramId.SPIDER_EYES) : null,
                false, false, draw);
    }

    public static void drawArmorGlint(Minecraft client, Runnable draw) {
        drawVanillaGeometry(client, ProgramId.ARMOR_GLINT,
                renderingWorldEntities && active(client) ? programs.geometry(ProgramId.ARMOR_GLINT) : null,
                false, false, draw);
    }

    public static void drawLightning(Minecraft client, Entity entity, Runnable draw) {
        int prevEntityId = currentEntityId;
        if (programs != null && entity != null) {
            currentEntityId = programs.entityAliases.resolve(entity);
        }
        try {
            drawVanillaGeometry(client, ProgramId.LIGHTNING,
                    renderingWorldEntities && active(client) ? programs.geometry(ProgramId.LIGHTNING) : null,
                    false, false, draw);
        } finally {
            currentEntityId = prevEntityId;
        }
    }

    public static void drawWeather(Minecraft client, Runnable draw) {
        if (active(client) && !programs.weather && !client.gameSettings.anaglyph
                && OpenGlHelper.isFramebufferEnabled()) {
            return;
        }
        drawVanillaGeometry(client, ProgramId.WEATHER,
                active(client) ? programs.geometry(ProgramId.WEATHER) : null, false,
                active(client) && !programs.rainDepth, draw);
    }

    public static void drawParticles(Minecraft client, boolean lit, Runnable draw) {
        ProgramId requested = lit ? ProgramId.TEXTURED_LIT : ProgramId.TEXTURED;
        PackPrograms.GeometryPass pass = active(client) ? programs.geometry(requested) : null;
        drawVanillaGeometry(client, requested, pass, false, false, draw);
    }

    private static boolean isTranslucentHandItem(Minecraft client, ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        Block block = Block.getBlockFromItem(stack.getItem());
        return block != null
                && client.getRenderItem().shouldRenderItemIn3D(stack)
                && block.getRenderLayer() == BlockRenderLayer.TRANSLUCENT;
    }

    public static void withRenderedItem(Minecraft client, ItemStack stack, Runnable draw) {
        if (!active(client)) {
            draw.run();
            return;
        }
        int prev = currentRenderedItemId;
        currentRenderedItemId = programs.itemAliases == null ? -1 : programs.itemAliases.resolve(stack);
        PackPrograms.GeometryPass handWaterPass = (renderingFirstPersonHand && isTranslucentHandItem(client, stack))
                ? programs.geometry(ProgramId.HAND_WATER) : null;
        if (handWaterPass != null && handWaterPass != currentGeometry) {
            try {
                drawVanillaGeometry(client, ProgramId.HAND_WATER, handWaterPass, false, false, draw);
            } finally {
                currentRenderedItemId = prev;
                if (currentGeometry != null && currentGeometry.currentItemIdLoc >= 0) {
                    GL20.glUniform1i(currentGeometry.currentItemIdLoc, currentRenderedItemId);
                }
            }
            return;
        }
        if (currentGeometry != null && currentGeometry.currentItemIdLoc >= 0) {
            GL20.glUniform1i(currentGeometry.currentItemIdLoc, currentRenderedItemId);
        }
        try {
            draw.run();
        } finally {
            currentRenderedItemId = prev;
            if (currentGeometry != null && currentGeometry.currentItemIdLoc >= 0) {
                GL20.glUniform1i(currentGeometry.currentItemIdLoc, currentRenderedItemId);
            }
        }
    }

    public static void drawHand(Minecraft client, Runnable draw) {
        boolean prevHand = renderingFirstPersonHand;
        renderingFirstPersonHand = true;
        try {
            drawVanillaGeometry(client, ProgramId.HAND,
                    active(client) ? programs.geometry(ProgramId.HAND) : null, false, false, draw);
        } finally {
            renderingFirstPersonHand = prevHand;
        }
        if (active(client) && handDepth != 0 && !client.gameSettings.anaglyph
                && OpenGlHelper.isFramebufferEnabled()) {
            mergeHandDepth(client);
        }
    }

    private static void mergeHandDepth(Minecraft client) {
        int previousDraw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        if (previousDraw != client.getFramebuffer().framebufferObject) {
            return;
        }
        int previousRead = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int previousProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_TEXTURE_BIT | GL11.GL_DEPTH_BUFFER_BIT
                | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_VIEWPORT_BIT | GL11.GL_CURRENT_BIT);
        try {
            GL11.glDisable(GL11.GL_SCISSOR_TEST);
            copyDepth(previousDraw, handDepth);
            if (handDepthProgram == 0) {
                handDepthProgram = ShaderProgram.link(
                        "#version 120\nvarying vec2 uv; void main() { gl_Position = ftransform(); uv = gl_MultiTexCoord0.xy; }\n",
                        "#version 120\nuniform sampler2D handDepth; varying vec2 uv; void main() {\n"
                        + "float depth = texture2D(handDepth, uv).r; if (depth >= 1.0) discard;\n"
                        + "gl_FragDepth = depth; }\n");
            }
            GL20.glUseProgram(handDepthProgram);
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, handDepth);
            GL11.glViewport(0, 0, width, height);
            GL11.glDepthRange(0.0, 1.0);
            GL11.glEnable(GL11.GL_DEPTH_TEST);
            GL11.glDepthFunc(GL11.GL_ALWAYS);
            GL11.glDepthMask(true);
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glColorMask(false, false, false, false);
            mergeDepthTarget(sceneDepth);
            mergeDepthTarget(opaqueDepth);
        } catch (IllegalStateException e) {
            LogManager.getLogger("Koris").warn("Koris hand depth disabled for {}", activePack, e);
            shutdown();
        } finally {
            GL20.glUseProgram(previousProgram);
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, previousRead);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, previousDraw);
            GL11.glPopAttrib();
        }
    }

    private static void mergeDepthTarget(int target) {
        if (target != 0) {
            GL30.glFramebufferTexture2D(GL30.GL_DRAW_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT,
                    GL11.GL_TEXTURE_2D, target, 0);
            drawQuad();
        }
    }

    public static void drawBeaconBeam(Minecraft client, Runnable draw) {
        drawVanillaGeometry(client, ProgramId.BEACON_BEAM,
                active(client) ? programs.geometry(ProgramId.BEACON_BEAM) : null,
                active(client) && programs.beaconBeamDepth, false, draw);
    }

    public static void drawBasic(Minecraft client, Runnable draw) {
        drawVanillaGeometry(client, ProgramId.BASIC,
                active(client) ? programs.geometry(ProgramId.BASIC) : null, false, false, draw);
    }

    public static void drawWorldBorder(Minecraft client, Runnable draw) {
        drawVanillaGeometry(client, ProgramId.TEXTURED,
                active(client) ? programs.geometry(ProgramId.TEXTURED) : null, false, false, draw);
    }

    public static void drawHorizon(Minecraft client) {
        if (!active(client) || client.gameSettings.anaglyph || !OpenGlHelper.isFramebufferEnabled()
                || !programs.directGeometry.containsKey(ProgramId.SKY_BASIC)) return;
        // Vanilla's two sky planes leave the horizon and much of the lower hemisphere uncovered.
        drawSky(client, false, () -> drawSkyShell(Math.min(256, client.gameSettings.renderDistanceChunks * 16)));
    }

    static void drawSkyShell(int radius) {
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_DEPTH_BUFFER_BIT);
        try {
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glDepthMask(false);
            GL11.glBegin(GL11.GL_QUADS);
            for (int i = 0; i < 8; i++) {
                double a = (i - 0.5) * Math.PI / 4;
                double b = (i + 0.5) * Math.PI / 4;
                double x = radius * Math.cos(a), z = radius * Math.sin(a);
                double nextX = radius * Math.cos(b), nextZ = radius * Math.sin(b);
                GL11.glVertex3d(x, -16, z);
                GL11.glVertex3d(nextX, -16, nextZ);
                GL11.glVertex3d(nextX, 16, nextZ);
                GL11.glVertex3d(x, 16, z);
            }
            GL11.glVertex3d(-radius, -16, -radius);
            GL11.glVertex3d(radius, -16, -radius);
            GL11.glVertex3d(radius, -16, radius);
            GL11.glVertex3d(-radius, -16, radius);
            GL11.glEnd();
        } finally {
            GL11.glPopAttrib();
        }
    }

    public static void drawSky(Minecraft client, boolean textured, Runnable draw) {
        ProgramId requested = textured ? ProgramId.SKY_TEXTURED : ProgramId.SKY_BASIC;
        drawVanillaGeometry(client, requested,
                active(client) ? programs.geometry(requested) : null, false, false, draw);
    }

    private static void drawVanillaGeometry(Minecraft client, ProgramId requested, PackPrograms.GeometryPass pass,
                                            boolean forceDepthWrite, boolean disableDepthWrite, Runnable draw) {
        if (pass == null || client.gameSettings.anaglyph || !OpenGlHelper.isFramebufferEnabled()) {
            draw.run();
            return;
        }
        drawGeometry(client, requested, pass, false, true, forceDepthWrite, disableDepthWrite, () -> {
            draw.run();
            return 0;
        });
    }

    private static PassPlan.Phase geometryPhaseFor(ProgramId requested) {
        if (requested == ProgramId.WATER || requested == ProgramId.HAND || requested == ProgramId.HAND_WATER
                || requested == ProgramId.WEATHER || requested == ProgramId.TEXTURED
                || requested == ProgramId.TEXTURED_LIT) {
            return PassPlan.Phase.GEOMETRY_TRANSLUCENT;
        }
        return PassPlan.Phase.GEOMETRY_OPAQUE;
    }

    private static int drawGeometry(Minecraft client, ProgramId requested, PackPrograms.GeometryPass pass, boolean water,
                                    boolean vanillaGeometry, boolean forceDepthWrite, boolean disableDepthWrite,
                                    IntSupplier draw) {
        long traceStart = traceEnabled ? System.nanoTime() : 0L;
        PackPrograms.GeometryPass parentGeometry = currentGeometry;
        boolean auxiliary = pass.auxiliary;
        int previousDraw = auxiliary ? GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING) : 0;
        boolean hasCustomBlend = pass.blendMode != null || !pass.slotBlendModes.isEmpty();
        if (auxiliary || hasCustomBlend || (!vanillaGeometry && water)) {
            GL11.glPushAttrib(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
        }
        boolean savedAlphaEnabled = false;
        int savedAlphaFunc = 0;
        float savedAlphaRef = 0;
        if (pass.alphaTest != null) {
            savedAlphaEnabled = GL11.glIsEnabled(GL11.GL_ALPHA_TEST);
            savedAlphaFunc = GL11.glGetInteger(GL11.GL_ALPHA_TEST_FUNC);
            savedAlphaRef = GL11.glGetFloat(GL11.GL_ALPHA_TEST_REF);
        }
        boolean savedDepthMask = false;
        if (vanillaGeometry && (forceDepthWrite || disableDepthWrite)) {
            savedDepthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        }
        int savedBlendMask = 0;
        int blendChangeMask = 0;
        if (auxiliary) {
            for (int index = 0; index < pass.outputs.length; index++) {
                boolean disable = (pass.disabledBlendMask & (1 << index)) != 0
                        || (water && pass.outputs[index] != 0)
                        || (pass.outputs[index] >= 0 && ColorTargets.integerKind(programs.colors.descriptors[pass.outputs[index]].effectiveFormat) != 0);
                if (disable) {
                    blendChangeMask |= 1 << index;
                    if (GL30.glIsEnabledi(GL11.GL_BLEND, index)) {
                        savedBlendMask |= 1 << index;
                    }
                }
            }
        }

        int previous = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        GL20.glUseProgram(pass.handle);

        List<PackPrograms.SamplerBinding> bindings = pass.samplers.bindings;
        int[] savedTextures = bindings.isEmpty() ? null : new int[bindings.size()];
        int savedActiveUnit = bindings.isEmpty() ? 0 : GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        boolean rawShadow0 = pass.samplers.shadowTex0Raw;
        boolean previousCompare0 = true;
        boolean previousCompare1 = true;
        boolean rawShadow1 = pass.samplers.shadowTex1Raw;
        boolean switchedOffParentMrt = false;

        currentGeometry = pass;
        try {
            if (programs.colors != null && pass.samplers.colortexMask != 0) {
                int readFramebuffer = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
                int drawFramebuffer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
                try {
                    GL11.glPushAttrib(GL11.GL_ENABLE_BIT);
                    GL11.glDisable(GL11.GL_SCISSOR_TEST);
                    programs.colors.snapshotGeometry(pass.samplers.colortexMask, pass.outputs, client.getFramebuffer());
                } finally {
                    GL11.glPopAttrib();
                    GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFramebuffer);
                    GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFramebuffer);
                }
            }
            boolean hwSamplers = ShadowDepthPass.supportsHardwareSamplers();
            if (savedTextures != null) {
                for (int i = 0; i < bindings.size(); i++) {
                    PackPrograms.SamplerBinding b = bindings.get(i);
                    int target = b.glTarget();
                    GL13.glActiveTexture(GL13.GL_TEXTURE0 + b.unit);
                    savedTextures[i] = GL11.glGetInteger(textureBindingQuery(target));
                    GL11.glBindTexture(target,
                            b.kind == PackPrograms.SamplerKind.COLORTEX ? programs.colors.geometryRead(b.index, pass.outputs)
                                    : programs.resolveSamplerHandle(b, client, sceneDepth, opaqueDepth));
                    if (hwSamplers && (b.kind == PackPrograms.SamplerKind.SHADOW_DEPTH0 || b.kind == PackPrograms.SamplerKind.SHADOW_DEPTH1)) {
                        ShadowDepthPass.bindHardwareSampler(b, programs.shadowSettings);
                    }
                }
                GL13.glActiveTexture(savedActiveUnit);
            }
            if (!hwSamplers) {
                if (pass.samplers.needsShadowTex0) {
                    previousCompare0 = ShadowDepthPass.setDepthCompareMode(0, !rawShadow0);
                }
                if (pass.samplers.needsShadowTex1) {
                    previousCompare1 = ShadowDepthPass.setDepthCompareMode(1, !rawShadow1);
                }
            }
            if (auxiliary) {
                try {
                    programs.colors.bindOutputs(pass.outputs, client.getFramebuffer(), true);
                } catch (IllegalStateException e) {
                    LogManager.getLogger("Koris").warn("Koris terrain targets disabled for {}", activePack, e);
                    GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, previousDraw);
                    GL20.glUseProgram(previous);
                    shutdown();
                    return draw.getAsInt();
                }
            } else if (parentGeometry != null && parentGeometry.auxiliary) {
                GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, client.getFramebuffer().framebufferObject);
                switchedOffParentMrt = true;
            }
            if (pass.blendMode != null) {
                if (pass.blendMode.off) {
                    GL11.glDisable(GL11.GL_BLEND);
                } else {
                    GL11.glEnable(GL11.GL_BLEND);
                    GL14.glBlendFuncSeparate(pass.blendMode.srcRgb, pass.blendMode.dstRgb,
                            pass.blendMode.srcAlpha, pass.blendMode.dstAlpha);
                }
            }
            if (auxiliary && blendChangeMask != 0) {
                for (int index = 0; index < pass.outputs.length; index++) {
                    if ((blendChangeMask & (1 << index)) != 0) {
                        GL30.glDisablei(GL11.GL_BLEND, index);
                    }
                }
            }
            if (!pass.slotBlendModes.isEmpty()) {
                boolean hasGl40 = GLContext.getCapabilities().OpenGL40;
                boolean hasArb = GLContext.getCapabilities().GL_ARB_draw_buffers_blend;
                for (Map.Entry<Integer, dev.froyln.koris.shaderpack.BlendMode> entry : pass.slotBlendModes.entrySet()) {
                    int slot = entry.getKey().intValue();
                    dev.froyln.koris.shaderpack.BlendMode bm = entry.getValue();
                    if (bm.off) {
                        GL30.glDisablei(GL11.GL_BLEND, slot);
                    } else if (hasGl40) {
                        GL30.glEnablei(GL11.GL_BLEND, slot);
                        org.lwjgl.opengl.GL40.glBlendFuncSeparatei(slot, bm.srcRgb, bm.dstRgb, bm.srcAlpha, bm.dstAlpha);
                    } else if (hasArb) {
                        GL30.glEnablei(GL11.GL_BLEND, slot);
                        org.lwjgl.opengl.ARBDrawBuffersBlend.glBlendFuncSeparateiARB(slot, bm.srcRgb, bm.dstRgb, bm.srcAlpha, bm.dstAlpha);
                    }
                }
            }
            if (pass.alphaTest != null) {
                if (pass.alphaTest.enabled) {
                    GL11.glEnable(GL11.GL_ALPHA_TEST);
                    GL11.glAlphaFunc(pass.alphaTest.func, pass.alphaTest.reference);
                } else {
                    GL11.glDisable(GL11.GL_ALPHA_TEST);
                }
            }
            if (water || forceDepthWrite) {
                GL11.glDepthMask(true);
            } else if (disableDepthWrite) {
                GL11.glDepthMask(false);
            }
            if (pass.receivesShadow) {
                ShadowDepthPass.uploadMatrices(pass.handle);
            }
            if (pass.camera.used) {
                programs.camera.upload(pass.camera);
            }
            if (pass.entityIdLoc >= 0) {
                GL20.glUniform1i(pass.entityIdLoc, currentEntityId);
            }
            if (pass.entityColorLoc >= 0) {
                GL20.glUniform4f(pass.entityColorLoc, entityColorR, entityColorG, entityColorB, entityColorA);
            }
            if (pass.blockEntityIdLoc >= 0) {
                GL20.glUniform1i(pass.blockEntityIdLoc, currentBlockEntityId);
            }
            if (pass.currentItemIdLoc >= 0) {
                GL20.glUniform1i(pass.currentItemIdLoc, currentRenderedItemId);
            }
            if (pass.renderStageLoc >= 0) {
                GL20.glUniform1i(pass.renderStageLoc, renderStageFor(requested, water));
            }
            int result = draw.getAsInt();
            if (!pass.logged && GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM) == pass.handle) {
                pass.logged = true;
                String category = vanillaGeometry ? pass.name.substring("gbuffers_".length())
                        : water ? "translucent terrain" : "terrain";
                LogManager.getLogger("Koris").info("Koris shader pack drew {}: {}", category, activePack);
            }
            return result;
        } finally {
            currentGeometry = parentGeometry;
            if (pass.samplers.needsShadowTex0) {
                ShadowDepthPass.setDepthCompareMode(0, previousCompare0);
            }
            if (pass.samplers.needsShadowTex1) {
                ShadowDepthPass.setDepthCompareMode(1, previousCompare1);
            }
            if (blendChangeMask != 0) {
                for (int index = 0; index < pass.outputs.length; index++) {
                    if ((savedBlendMask & (1 << index)) != 0) {
                        GL30.glEnablei(GL11.GL_BLEND, index);
                    }
                }
            }
            if (auxiliary) {
                if (programs != null) {
                    programs.colors.finish(pass.outputs, true);
                    if (parentGeometry != null && parentGeometry.auxiliary) {
                        programs.colors.bindOutputs(parentGeometry.outputs, client.getFramebuffer(), true);
                    } else {
                        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, previousDraw);
                    }
                } else {
                    GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, previousDraw);
                }
            } else if (switchedOffParentMrt) {
                if (programs != null && parentGeometry != null && parentGeometry.auxiliary) {
                    programs.colors.bindOutputs(parentGeometry.outputs, client.getFramebuffer(), true);
                } else {
                    GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, previousDraw);
                }
            }
            if (pass.alphaTest != null) {
                if (savedAlphaEnabled) {
                    GL11.glEnable(GL11.GL_ALPHA_TEST);
                } else {
                    GL11.glDisable(GL11.GL_ALPHA_TEST);
                }
                GL11.glAlphaFunc(savedAlphaFunc, savedAlphaRef);
            }
            if (vanillaGeometry && (forceDepthWrite || disableDepthWrite)) {
                GL11.glDepthMask(savedDepthMask);
            }
            if (auxiliary || hasCustomBlend || (!vanillaGeometry && water)) {
                GL11.glPopAttrib();
            }
            if (savedTextures != null) {
                boolean hwSamplersClean = ShadowDepthPass.supportsHardwareSamplers();
                for (int i = 0; i < bindings.size(); i++) {
                    PackPrograms.SamplerBinding b = bindings.get(i);
                    if (hwSamplersClean && (b.kind == PackPrograms.SamplerKind.SHADOW_DEPTH0
                            || b.kind == PackPrograms.SamplerKind.SHADOW_DEPTH1)) {
                        ShadowDepthPass.unbindHardwareSampler(b.unit);
                    }
                    GL13.glActiveTexture(GL13.GL_TEXTURE0 + b.unit);
                    GL11.glBindTexture(b.glTarget(), savedTextures[i]);
                }
                GL13.glActiveTexture(savedActiveUnit);
            }
            GL20.glUseProgram(previous);
            if (traceEnabled && requested != null) {
                recordTraceEvent(geometryPhaseFor(requested), requested.sourceName, pass.name,
                        System.nanoTime() - traceStart);
            }
        }
    }

    static int textureBindingQuery(int glTarget) {
        if (glTarget == org.lwjgl.opengl.GL12.GL_TEXTURE_3D) {
            return org.lwjgl.opengl.GL12.GL_TEXTURE_BINDING_3D;
        }
        if (glTarget == GL11.GL_TEXTURE_1D) {
            return GL11.GL_TEXTURE_BINDING_1D;
        }
        return GL11.GL_TEXTURE_BINDING_2D;
    }

    private static int renderStageFor(ProgramId requested, boolean water) {
        if (requested == null) {
            return water ? 17 : 8;
        }
        switch (requested) {
            case SKY_BASIC: return 1;
            case SKY_TEXTURED: return 4;
            case CLOUDS: return 20;
            case TERRAIN:
            case TERRAIN_SOLID: return 8;
            case TERRAIN_CUTOUT: return 10;
            case WATER: return 17;
            case DAMAGED_BLOCK: return 13;
            case BLOCK:
            case BLOCK_TRANSLUCENT:
            case BEACON_BEAM: return 12;
            case ENTITIES:
            case ENTITIES_TRANSLUCENT:
            case ENTITIES_GLOWING:
            case ARMOR_GLINT:
            case SPIDER_EYES:
            case ITEM:
            case LIGHTNING: return 11;
            case HAND: return 16;
            case HAND_WATER: return 23;
            case WEATHER: return 21;
            case PARTICLES:
            case PARTICLES_TRANSLUCENT:
            case TEXTURED:
            case TEXTURED_LIT: return 19;
            default: return 0;
        }
    }

    public static void renderDeferred(Minecraft client) {
        if (active(client) && (hasScreenPasses(PassPlan.Phase.DEFERRED, programs.deferred)
                || !programs.deferredCompute.isEmpty()
                || programs.needsSceneDepth || programs.needsOpaqueDepth)) {
            renderScreenPasses(client, true);
        }
    }

    public static void captureAfterTranslucent(Minecraft client) {
        if (!active(client) || client.gameSettings.anaglyph
                || !OpenGlHelper.isFramebufferEnabled()) {
            return;
        }
        int previousDraw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        if (previousDraw != client.getFramebuffer().framebufferObject) {
            return;
        }
        int previousRead = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT);
        try {
            GL11.glDisable(GL11.GL_SCISSOR_TEST);
            if (sceneDepth != 0) {
                copyDepth(previousDraw, sceneDepth);
            }
            if (programs != null && programs.camera != null && width > 0 && height > 0) {
                GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, previousDraw);
                CENTER_DEPTH_BUF.clear();
                GL11.glReadPixels(width / 2, height / 2, 1, 1, GL11.GL_DEPTH_COMPONENT, GL11.GL_FLOAT, CENTER_DEPTH_BUF);
                programs.camera.updateCenterDepth(CENTER_DEPTH_BUF.get(0), programs.shadowSettings.centerDepthHalflife);
            }
        } finally {
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, previousRead);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, previousDraw);
            GL11.glPopAttrib();
        }
    }

    private static final java.nio.FloatBuffer CENTER_DEPTH_BUF = org.lwjgl.BufferUtils.createFloatBuffer(1);

    static int noHandDepthHandle() { return noHandDepth; }

    public static void captureBeforeTranslucent(Minecraft client) {
        captureDepthBoundary(client, true);
    }

    public static void captureBeforeHand(Minecraft client) {
        captureDepthBoundary(client, false);
    }

    private static void captureDepthBoundary(Minecraft client, boolean opaque) {
        if (!active(client) || client.gameSettings.anaglyph || !OpenGlHelper.isFramebufferEnabled()) return;
        int draw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        if (draw != client.getFramebuffer().framebufferObject) return;
        int read = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_TEXTURE_BIT);
        try {
            prepare(client.getFramebuffer().framebufferWidth, client.getFramebuffer().framebufferHeight);
            GL11.glDisable(GL11.GL_SCISSOR_TEST);
            if (sceneDepth != 0) copyDepth(draw, sceneDepth);
            if (opaque) {
                if (opaqueDepth != 0) copyDepth(draw, opaqueDepth);
                if (noHandDepth != 0) copyDepth(draw, noHandDepth);
            }
        } finally {
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, read);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, draw);
            GL11.glPopAttrib();
        }
    }

    public static void render(Minecraft client) {
        if (!initialized) {
            initialize(client);
        }
        try {
            renderScreenPasses(client, false);
        } finally {
            if (programs != null) programs.endResources();
        }
    }

    private static boolean hasScreenPasses(PassPlan.Phase phase, List<PackPrograms.ScreenPass> passes) {
        return !passes.isEmpty() || programs.colors != null && !programs.colors.plan.flips.isEmpty()
                && programs.colors.plan.hasPreFlip(phase.name().toLowerCase(java.util.Locale.ROOT));
    }

    private static void drawOrderedPasses(Minecraft client, PassPlan.Phase phase,
                                          List<PackPrograms.ScreenPass> passes, List<ComputePass> computes,
                                          int drawFramebuffer, Framebuffer world) {
        int cursor = 0;
        for (PackPrograms.ScreenPass pass : passes) {
            cursor = ComputePass.dispatchThrough(computes, cursor, pass.arrayIndex, client, programs,
                    width, height, sceneDepth, opaqueDepth);
            long start = traceEnabled ? System.nanoTime() : 0L;
            drawScreenPass(client, pass, drawFramebuffer, world);
            if (traceEnabled) recordTraceEvent(phase, pass.name, pass.name, System.nanoTime() - start);
        }
        ComputePass.dispatchThrough(computes, cursor, Integer.MAX_VALUE, client, programs,
                width, height, sceneDepth, opaqueDepth);
    }

    private static void renderScreenPassList(Minecraft client, PassPlan.Phase phase,
                                             List<PackPrograms.ScreenPass> passes, List<ComputePass> computes) {
        if (!active(client) || (computes.isEmpty() && !hasScreenPasses(phase, passes)) || client.gameSettings.anaglyph
                || !OpenGlHelper.isFramebufferEnabled()) {
            return;
        }
        Framebuffer world = client.getFramebuffer();
        int drawFramebuffer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        if (drawFramebuffer != world.framebufferObject) {
            return;
        }
        int readFramebuffer = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int previousProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_VIEWPORT_BIT
                | GL11.GL_TEXTURE_BIT | GL11.GL_CURRENT_BIT);
        try {
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            prepare(world.framebufferWidth, world.framebufferHeight);
            GL11.glDisable(GL11.GL_SCISSOR_TEST);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFramebuffer);
            GL11.glViewport(0, 0, width, height);
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL11.glDisable(GL11.GL_BLEND);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glColorMask(true, true, true, false);
            if (programs.colors != null) {
                programs.colors.copyWorld(world, true);
                programs.colors.plan.preFlip(phase.name().toLowerCase(java.util.Locale.ROOT));
            }
            drawOrderedPasses(client, phase, passes, computes, drawFramebuffer, world);
            if (programs.colors != null) programs.colors.copyWorld(world, false);
        } catch (IllegalStateException e) {
            LogManager.getLogger("Koris").warn("Koris {} pass disabled for {}", phase, activePack, e);
            shutdown();
        } finally {
            GL20.glUseProgram(previousProgram);
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFramebuffer);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFramebuffer);
            GL11.glPopAttrib();
        }
    }

    private static void renderScreenPasses(Minecraft client, boolean deferred) {
        if (!active(client) || client.gameSettings.anaglyph || !OpenGlHelper.isFramebufferEnabled()) {
            return;
        }

        Framebuffer world = client.getFramebuffer();
        int drawFramebuffer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        if (drawFramebuffer != world.framebufferObject) {
            return;
        }
        int readFramebuffer = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int previousProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);

        // Raw compatibility state stays scoped here so Minecraft's GlStateManager cache stays valid.
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_VIEWPORT_BIT
                | GL11.GL_TEXTURE_BIT | GL11.GL_CURRENT_BIT);
        try {
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            prepare(world.framebufferWidth, world.framebufferHeight);

            GL11.glDisable(GL11.GL_SCISSOR_TEST);
            if (deferred) {
                if (opaqueDepth != 0) {
                    copyDepth(drawFramebuffer, opaqueDepth);
                }
                if (noHandDepth != 0) copyDepth(drawFramebuffer, noHandDepth);
                if (sceneDepth != 0) {
                    copyDepth(drawFramebuffer, sceneDepth);
                }
                GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFramebuffer);
            }
            GL11.glViewport(0, 0, width, height);
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL11.glDisable(GL11.GL_BLEND);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glColorMask(true, true, true, false);
            PassPlan.Phase listPhase = deferred ? PassPlan.Phase.DEFERRED : PassPlan.Phase.COMPOSITE;
            if (programs.colors != null) {
                programs.colors.copyWorld(world, true);
                programs.colors.plan.preFlip(deferred ? "deferred" : "composite");
            }
            List<ComputePass> stageComputes = deferred ? programs.deferredCompute : programs.compositeCompute;
            drawOrderedPasses(client, listPhase, deferred ? programs.deferred : programs.composite,
                    stageComputes, drawFramebuffer, world);
            if (deferred && programs.colors != null) programs.colors.copyWorld(world, false);
            if (!deferred) {
                long finalStart = traceEnabled ? System.nanoTime() : 0L;
                drawScreenPass(client, programs.finalScreen, drawFramebuffer, world);
                if (traceEnabled) {
                    recordTraceEvent(PassPlan.Phase.FINAL, programs.finalScreen.name, programs.finalScreen.name,
                            System.nanoTime() - finalStart);
                }
            }

            if (!deferred && !logged) {
                logged = true;
                if (activePack == null) {
                    LogManager.getLogger("Koris").info("Koris world diagnostic composited before HUD");
                } else {
                    LogManager.getLogger("Koris").info("Koris shader pack composited before HUD: {}", activePack);
                }
            }
        } catch (IllegalStateException e) {
            LogManager.getLogger("Koris").warn("Koris final pass disabled for {}", activePack, e);
            shutdown();
        } finally {
            GL20.glUseProgram(previousProgram);
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFramebuffer);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFramebuffer);
            GL11.glPopAttrib();
        }
    }

    public static void shutdown() {
        PbrAtlasManager.deleteAtlases();
        install(null, null, null, PackOptions.Selection.DEFAULT, null, false, null);
        releaseTarget();
    }

    private static void releaseTarget() {
        if (noHandDepth != 0) { GL11.glDeleteTextures(noHandDepth); noHandDepth = 0; }
        if (texture != 0) {
            GL11.glDeleteTextures(texture);
            texture = 0;
        }
        if (sceneDepth != 0) {
            GL11.glDeleteTextures(sceneDepth);
            sceneDepth = 0;
        }
        if (opaqueDepth != 0) {
            GL11.glDeleteTextures(opaqueDepth);
            opaqueDepth = 0;
        }
        if (handDepth != 0) {
            GL11.glDeleteTextures(handDepth);
            handDepth = 0;
        }
        if (handDepthProgram != 0) {
            GL20.glDeleteProgram(handDepthProgram);
            handDepthProgram = 0;
        }
        if (framebuffer != 0) {
            GL30.glDeleteFramebuffers(framebuffer);
            framebuffer = 0;
        }
    }

    private static int compileDiagnostic() {
        return ShaderProgram.link(
                "#version 120\nvoid main() { gl_Position = ftransform(); }\n",
                "#version 120\nuniform sampler2D worldColor;\nuniform vec2 size;\n"
                + "void main() {\n"
                + "    vec3 rgb = texture2D(worldColor, gl_FragCoord.xy / size).rgb;\n"
                + "    float luma = dot(rgb, vec3(0.299, 0.587, 0.114));\n"
                + "    gl_FragColor = vec4(luma * vec3(1.0, 0.8, 0.55), 1.0);\n"
                + "}\n");
    }

    private static void prepare(int newWidth, int newHeight) {
        if (framebuffer == 0) {
            framebuffer = GL30.glGenFramebuffers();
            texture = GL11.glGenTextures();
        }
        if (width == newWidth && height == newHeight) {
            return;
        }

        boolean mipmapped = programs.colors != null && programs.colors.isWorldMipmapped();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER,
                mipmapped ? GL11.GL_LINEAR_MIPMAP_LINEAR : GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        int format = programs.colors == null ? GL11.GL_RGBA8 : programs.colors.worldFormat();
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, format, newWidth, newHeight, 0,
                ColorTargets.pixelFormat(format), ColorTargets.pixelType(format), (ByteBuffer) null);
        if (mipmapped) {
            GL30.glGenerateMipmap(GL11.GL_TEXTURE_2D);
        }
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, framebuffer);
        GL30.glFramebufferTexture2D(GL30.GL_DRAW_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0,
                GL11.GL_TEXTURE_2D, texture, 0);
        GL30.glFramebufferTexture2D(GL30.GL_DRAW_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT,
                GL11.GL_TEXTURE_2D, 0, 0);
        sceneDepth = resizeDepth(sceneDepth, programs.needsSceneDepth, newWidth, newHeight);
        opaqueDepth = resizeDepth(opaqueDepth, programs.needsOpaqueDepth, newWidth, newHeight);
        noHandDepth = resizeDepth(noHandDepth, programs.needsNoHandDepth, newWidth, newHeight);
        handDepth = resizeDepth(handDepth, programs.needsSceneDepth || programs.needsOpaqueDepth, newWidth, newHeight);
        if (GL30.glCheckFramebufferStatus(GL30.GL_DRAW_FRAMEBUFFER) != GL30.GL_FRAMEBUFFER_COMPLETE) {
            throw new IllegalStateException("Incomplete world diagnostic framebuffer");
        }

        width = newWidth;
        height = newHeight;
        LogManager.getLogger("Koris").info("Koris world diagnostic target {}x{}", width, height);
    }

    private static boolean ensureColorFormat(Framebuffer world) {
        if (colorFramebuffer != null && (colorFramebuffer != world || formattedTexture != world.framebufferTexture)) {
            restoreColorFormat();
        }
        int previous = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, world.framebufferTexture);
        try {
            int current = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_INTERNAL_FORMAT);
            int requested = programs.colors.worldFormat();
            if (current == requested) {
                return false;
            }
            if (colorFramebuffer == null) {
                colorFramebuffer = world;
                formattedTexture = world.framebufferTexture;
                originalColorFormat = current;
            }
            allocateWorldColor(world, requested);
            int actual = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_INTERNAL_FORMAT);
            if (actual != requested) {
                throw new IllegalStateException("World color format unavailable: " + requested);
            }
            LogManager.getLogger("Koris").info("Koris world color format {} -> {}", current, actual);
            return true;
        } finally {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, previous);
        }
    }

    private static void restoreColorFormat() {
        if (colorFramebuffer == null) {
            return;
        }
        if (colorFramebuffer.framebufferTexture == formattedTexture && GL11.glIsTexture(formattedTexture)) {
            int previous = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, formattedTexture);
            try {
                allocateWorldColor(colorFramebuffer, originalColorFormat);
                LogManager.getLogger("Koris").info("Koris restored world color format {}", originalColorFormat);
            } finally {
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, previous);
            }
        }
        colorFramebuffer = null;
    }

    private static void allocateWorldColor(Framebuffer world, int format) {
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, format, world.framebufferTextureWidth,
                world.framebufferTextureHeight, 0,
                ColorTargets.pixelFormat(format), ColorTargets.pixelType(format), (ByteBuffer) null);
    }

    private static int resizeDepth(int handle, boolean needed, int width, int height) {
        if (!needed) {
            if (handle != 0) {
                GL11.glDeleteTextures(handle);
            }
            return 0;
        }
        if (handle == 0) {
            handle = GL11.glGenTextures();
        }
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, handle);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL14.GL_DEPTH_COMPONENT24, width, height, 0,
                GL11.GL_DEPTH_COMPONENT, GL11.GL_UNSIGNED_INT, (ByteBuffer) null);
        GL30.glFramebufferTexture2D(GL30.GL_DRAW_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT,
                GL11.GL_TEXTURE_2D, handle, 0);
        GL11.glPushAttrib(GL11.GL_DEPTH_BUFFER_BIT | GL11.GL_ENABLE_BIT);
        try {
            GL11.glDisable(GL11.GL_SCISSOR_TEST);
            GL11.glDepthMask(true);
            GL11.glClearDepth(1.0);
            GL11.glClear(GL11.GL_DEPTH_BUFFER_BIT);
        } finally {
            GL11.glPopAttrib();
        }
        return handle;
    }

    private static void copyDepth(int worldFramebuffer, int depthTexture) {
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, worldFramebuffer);
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, framebuffer);
        GL30.glFramebufferTexture2D(GL30.GL_DRAW_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT,
                GL11.GL_TEXTURE_2D, depthTexture, 0);
        GL30.glBlitFramebuffer(0, 0, width, height, 0, 0, width, height,
                GL11.GL_DEPTH_BUFFER_BIT, GL11.GL_NEAREST);
    }

    private static void drawScreenPass(Minecraft client, PackPrograms.ScreenPass pass,
                                       int worldFramebuffer, Framebuffer world) {
        boolean auxiliaryOutput = programs.colors != null && pass != programs.finalScreen;
        int[] extent = new int[] {width, height};
        if (auxiliaryOutput) {
            extent = programs.colors.outputSize(pass.outputs, world, false);
            programs.colors.bindOutputs(pass.outputs, world, false);
        } else {
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, worldFramebuffer);
        }
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        if (programs.colors == null) {
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, worldFramebuffer);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, framebuffer);
            GL30.glBlitFramebuffer(0, 0, width, height, 0, 0, width, height, GL11.GL_COLOR_BUFFER_BIT, GL11.GL_NEAREST);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, worldFramebuffer);
        }
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, programs.colors == null ? texture : programs.colors.read(0, (pass.mipmapMask & 1) != 0));
        GL20.glUseProgram(pass.handle);

        boolean useHwSamplers = ShadowDepthPass.supportsHardwareSamplers();
        boolean hasScreenBlend = pass.blendMode != null || !pass.slotBlendModes.isEmpty();
        boolean rawShadow0 = pass.samplers.shadowTex0Raw;
        boolean previousCompare0 = true;
        boolean previousCompare1 = true;
        boolean rawShadow1 = pass.samplers.shadowTex1Raw;
        boolean switchedOffParentMrt = false;
        try {
            if (!useHwSamplers) {
                if (pass.samplers.needsShadowTex0) {
                    previousCompare0 = ShadowDepthPass.setDepthCompareMode(0, !rawShadow0);
                }
                if (pass.samplers.needsShadowTex1) {
                    previousCompare1 = ShadowDepthPass.setDepthCompareMode(1, !rawShadow1);
                }
            }
            for (PackPrograms.SamplerBinding b : pass.samplers.bindings) {
                GL13.glActiveTexture(GL13.GL_TEXTURE0 + b.unit);
                GL11.glBindTexture(b.glTarget(),
                        b.kind == PackPrograms.SamplerKind.COLORTEX ? programs.colors.read(b.index, (pass.mipmapMask & (1 << b.index)) != 0) : programs.resolveSamplerHandle(b, client, sceneDepth, opaqueDepth));
                if (useHwSamplers && (b.kind == PackPrograms.SamplerKind.SHADOW_DEPTH0 || b.kind == PackPrograms.SamplerKind.SHADOW_DEPTH1)) {
                    ShadowDepthPass.bindHardwareSampler(b, programs.shadowSettings);
                }
            }
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            if (hasScreenBlend) {
                GL11.glPushAttrib(GL11.GL_COLOR_BUFFER_BIT);
                if (pass.blendMode != null) {
                    if (pass.blendMode.off) {
                        GL11.glDisable(GL11.GL_BLEND);
                    } else {
                        GL11.glEnable(GL11.GL_BLEND);
                        GL14.glBlendFuncSeparate(pass.blendMode.srcRgb, pass.blendMode.dstRgb,
                                pass.blendMode.srcAlpha, pass.blendMode.dstAlpha);
                    }
                }
                if (!pass.slotBlendModes.isEmpty()) {
                    boolean gl40 = GLContext.getCapabilities().OpenGL40;
                    boolean arb = GLContext.getCapabilities().GL_ARB_draw_buffers_blend;
                    for (Map.Entry<Integer, dev.froyln.koris.shaderpack.BlendMode> entry : pass.slotBlendModes.entrySet()) {
                        int slot = entry.getKey();
                        dev.froyln.koris.shaderpack.BlendMode bm = entry.getValue();
                        if (bm.off) {
                            GL30.glDisablei(GL11.GL_BLEND, slot);
                        } else if (gl40) {
                            GL30.glEnablei(GL11.GL_BLEND, slot);
                            org.lwjgl.opengl.GL40.glBlendFuncSeparatei(slot, bm.srcRgb, bm.dstRgb, bm.srcAlpha, bm.dstAlpha);
                        } else if (arb) {
                            GL30.glEnablei(GL11.GL_BLEND, slot);
                            org.lwjgl.opengl.ARBDrawBuffersBlend.glBlendFuncSeparateiARB(slot, bm.srcRgb, bm.dstRgb, bm.srcAlpha, bm.dstAlpha);
                        }
                    }
                }
            }
            if (pass.size >= 0) GL20.glUniform2f(pass.size, width, height);
            if (pass.viewWidth >= 0) GL20.glUniform1f(pass.viewWidth, width);
            if (pass.viewHeight >= 0) GL20.glUniform1f(pass.viewHeight, height);
            if (pass.aspectRatio >= 0) GL20.glUniform1f(pass.aspectRatio, (float) width / height);
            if (programs.shadow != 0) {
                ShadowDepthPass.uploadMatrices(pass.handle);
            }
            if (pass.camera.used) {
                programs.camera.upload(pass.camera);
            }
            float[] viewport = programs.colors == null ? null : programs.colors.plan.viewports.get(pass.name);
            float scale = viewport == null ? pass.scale : viewport[0];
            int x = viewport == null ? (int) (extent[0] * pass.viewportOffsetX) : (int) (extent[0] * viewport[1]);
            int y = viewport == null ? (int) (extent[1] * pass.viewportOffsetY) : (int) (extent[1] * viewport[2]);
            GL11.glViewport(x, y, Math.max(1, (int) Math.ceil(extent[0] * scale)), Math.max(1, (int) Math.ceil(extent[1] * scale)));
            drawQuad();
            GL11.glViewport(0, 0, width, height);
        } finally {
            if (hasScreenBlend) {
                GL11.glPopAttrib();
            }
            if (useHwSamplers) {
                for (PackPrograms.SamplerBinding b : pass.samplers.bindings) {
                    if (b.kind == PackPrograms.SamplerKind.SHADOW_DEPTH0 || b.kind == PackPrograms.SamplerKind.SHADOW_DEPTH1) {
                        ShadowDepthPass.unbindHardwareSampler(b.unit);
                    }
                }
            } else {
                if (pass.samplers.needsShadowTex0) {
                    ShadowDepthPass.setDepthCompareMode(0, previousCompare0);
                }
                if (pass.samplers.needsShadowTex1) {
                    ShadowDepthPass.setDepthCompareMode(1, previousCompare1);
                }
            }
            if (auxiliaryOutput) {
                programs.colors.finish(pass.name, pass.outputs, false);
            }
        }
    }

    static void drawQuad() {
        int matrixMode = GL11.glGetInteger(GL11.GL_MATRIX_MODE);
        GL11.glMatrixMode(GL11.GL_TEXTURE);
        GL11.glPushMatrix();
        GL11.glLoadIdentity();
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPushMatrix();
        GL11.glLoadIdentity();
        GL11.glOrtho(0.0, 1.0, 0.0, 1.0, 0.0, 1.0);
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glPushMatrix();
        GL11.glLoadIdentity();
        try {
            GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
            GL11.glTexCoord2f(0, 0);
            GL11.glVertex2f(0, 0);
            GL11.glTexCoord2f(1, 0);
            GL11.glVertex2f(1, 0);
            GL11.glTexCoord2f(0, 1);
            GL11.glVertex2f(0, 1);
            GL11.glTexCoord2f(1, 1);
            GL11.glVertex2f(1, 1);
            GL11.glEnd();
        } finally {
            GL11.glPopMatrix();
            GL11.glMatrixMode(GL11.GL_PROJECTION);
            GL11.glPopMatrix();
            GL11.glMatrixMode(GL11.GL_TEXTURE);
            GL11.glPopMatrix();
            GL11.glMatrixMode(matrixMode);
        }
    }
}

package dev.froyln.koris.render;

import dev.froyln.koris.shaderpack.AlphaTest;
import dev.froyln.koris.shaderpack.DimensionPrograms;
import dev.froyln.koris.shaderpack.DrawTargets;
import dev.froyln.koris.shaderpack.EntityAliases;
import dev.froyln.koris.shaderpack.FinalPack;
import dev.froyln.koris.shaderpack.ItemAliases;
import dev.froyln.koris.shaderpack.PackOptions;
import dev.froyln.koris.shaderpack.PackTexture;
import dev.froyln.koris.shaderpack.PackEnvironment;
import dev.froyln.koris.shaderpack.ProgramArrayId;
import dev.froyln.koris.shaderpack.ProgramId;
import dev.froyln.koris.shaderpack.ProgramSet;
import dev.froyln.koris.shaderpack.ShaderPreprocessor;
import dev.froyln.koris.shaderpack.ShadowSettings;
import dev.froyln.koris.shaderpack.SourceMap;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.texture.ITextureObject;
import net.minecraft.client.renderer.texture.SimpleTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.client.renderer.texture.TextureUtil;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.DimensionType;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GLContext;
import org.lwjgl.opengl.ContextCapabilities;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class PackPrograms {

    private static final Pattern COLOR_SETTING = Pattern.compile(
            "(colortex[0-9]{1,2}|gcolor|gdepth|gnormal|composite|gaux[1-4])(Clear|Format|MipmapEnabled|Nearest)\\s*=\\s*([A-Za-z0-9_]+)\\s*;");
    private static final Pattern COMMENT_FORMAT_SETTING = Pattern.compile(
            "\\b(colortex[0-9]{1,2}|gcolor|gdepth|gnormal|composite|gaux[1-4])Format\\s*:\\s*([A-Za-z0-9_]+)");

    private static ImageResources compilingImages;

    final int finalPass;
    final String programSetName;
    final boolean finalPassthrough;
    final boolean prepareBeforeShadow;
    final PackOptions options;
    final PassPlan passPlan;
    final boolean vignette;
    final boolean sun;
    final boolean moon;
    final boolean stars;
    final boolean sky;
    final boolean weather;
    final boolean separateAo;
    final boolean oldLighting;
    final boolean vanillaFog;
    final boolean cloudsEnabled;
    final boolean underwaterOverlay;
    final boolean beaconBeamDepth;
    final boolean rainDepth;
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
    final Map<IBlockState, Integer> blockAliases;
    final Map<IBlockState, net.minecraft.util.BlockRenderLayer> layerOverrides;
    final EntityAliases entityAliases;
    final ItemAliases itemAliases;

    final Map<ProgramId, GeometryPass> directGeometry;
    final Map<ProgramId, GeometryPass> resolvedGeometry;

    final int shadow;
    final SamplerList shadowSamplers;
    final boolean opaqueShadow;
    final boolean coloredShadow;
    final boolean coloredShadow1;
    final int shadowColorCount;
    final boolean supportsColorCorrection;
    final ShadowSettings shadowSettings;
    final CameraUniforms.Bindings shadowCamera;
    final ScreenPass finalScreen;
    final List<ScreenPass> setup;
    final List<ScreenPass> begin;
    final List<ScreenPass> prepare;
    final List<ScreenPass> shadowComp;
    final List<ScreenPass> deferred;
    final List<ScreenPass> composite;
    final List<ComputePass> setupCompute;
    final List<ComputePass> beginCompute;
    final List<ComputePass> prepareCompute;
    final List<ComputePass> shadowCompCompute;
    final List<ComputePass> deferredCompute;
    final List<ComputePass> compositeCompute;
    final ImageResources images;
    final StorageBuffers ssbos;
    final CameraUniforms camera;
    final boolean needsSceneDepth;
    final boolean needsOpaqueDepth;
    final boolean needsNoHandDepth;
    final ColorTargets colors;
    final int noiseTextureHandle;
    final int defaultNormalsHandle;
    final int defaultSpecularHandle;
    final Map<String, TextureRef> stageTextures;
    private final List<Integer> ownedTextures;

    PackPrograms(int finalPass) {
        this(finalPass, Collections.emptyMap(), Collections.emptyMap(), 0, new SamplerList(),
                Collections.emptyList(), Collections.emptyList(), Collections.emptyList(),
                Collections.emptyList(), Collections.emptyList(), Collections.emptyList(),
                Collections.emptyList(), Collections.emptyList(), Collections.emptyList(),
                Collections.emptyList(), Collections.emptyList(), Collections.emptyList(),
                null, null,
                null, ShadowSettings.DEFAULT, null, PassPlan.EMPTY, null, null,
                0, 0, 0, Collections.emptyMap(), Collections.emptyList());
    }

    private PackPrograms(int finalPass, Map<ProgramId, GeometryPass> directGeom, Map<ProgramId, GeometryPass> resolvedGeom,
                         int shadow, SamplerList shadowSamplers,
                         List<ScreenPass> setup, List<ScreenPass> begin, List<ScreenPass> prepare,
                         List<ScreenPass> shadowComp, List<ScreenPass> deferred, List<ScreenPass> composite,
                         List<ComputePass> setupCompute, List<ComputePass> beginCompute, List<ComputePass> prepareCompute,
                         List<ComputePass> shadowCompCompute, List<ComputePass> deferredCompute, List<ComputePass> compositeCompute,
                         ImageResources images, StorageBuffers ssbos,
                         ColorTargets colors, ShadowSettings shadowSettings, FinalPack pack, PassPlan passPlan,
                         Map<IBlockState, Integer> blockAliases,
                         Map<IBlockState, net.minecraft.util.BlockRenderLayer> layerOverrides,
                         int noiseTextureHandle, int defaultNormalsHandle, int defaultSpecularHandle,
                         Map<String, TextureRef> stageTextures, List<Integer> ownedTextures) {
        this.finalPass = finalPass;
        this.programSetName = pack == null ? "diagnostic" : pack.programSetName;
        this.finalPassthrough = pack != null && pack.finalPassthrough;
        this.prepareBeforeShadow = pack != null && pack.prepareBeforeShadow;
        this.options = pack == null ? PackOptions.empty() : pack.options;
        this.passPlan = passPlan == null ? PassPlan.EMPTY : passPlan;
        this.vignette = pack == null || pack.vignette;
        this.sun = pack == null || pack.sun;
        this.moon = pack == null || pack.moon;
        this.stars = pack == null || pack.stars;
        this.sky = pack == null || pack.sky;
        this.weather = pack == null || pack.weather;
        this.separateAo = pack != null && pack.separateAo;
        this.oldLighting = pack == null || pack.oldLighting;
        this.vanillaFog = pack == null || pack.vanillaFog;
        this.cloudsEnabled = pack == null || pack.cloudsEnabled;
        this.underwaterOverlay = pack == null || pack.underwaterOverlay;
        this.beaconBeamDepth = pack != null && pack.beaconBeamDepth;
        this.rainDepth = pack == null || pack.rainDepth;
        this.shadowEntities = pack == null || pack.shadowEntities;
        this.shadowBlockEntities = pack == null || pack.shadowBlockEntities;
        this.shadowPlayer = pack != null && pack.shadowPlayer;
        this.shadowTerrain = pack == null || pack.shadowTerrain;
        this.shadowTranslucent = pack == null || pack.shadowTranslucent;
        this.particlesBeforeDeferred = pack != null && pack.particlesBeforeDeferred;
        this.particlesOrdering = pack == null ? "after" : pack.particlesOrdering;
        this.backFaceSolid = pack != null && pack.backFaceSolid;
        this.backFaceCutout = pack != null && pack.backFaceCutout;
        this.backFaceCutoutMipped = pack != null && pack.backFaceCutoutMipped;
        this.backFaceTranslucent = pack != null && pack.backFaceTranslucent;
        this.frustumCulling = pack == null || pack.frustumCulling;
        this.occlusionCulling = pack == null || pack.occlusionCulling;
        this.blockAliases = blockAliases;
        this.layerOverrides = layerOverrides;
        this.entityAliases = pack == null ? null : pack.entityAliases;
        this.itemAliases = pack == null ? null : pack.itemAliases;

        this.directGeometry = directGeom.isEmpty()
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new EnumMap<>(directGeom));
        this.resolvedGeometry = resolvedGeom.isEmpty()
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new EnumMap<>(resolvedGeom));

        this.shadow = shadow;
        this.shadowSamplers = shadowSamplers;
        this.shadowSettings = shadowSettings;
        Map<String, String> cpuTypes = pack == null ? Collections.emptyMap() : pack.cpuUniformTypes;
        this.shadowCamera = new CameraUniforms.Bindings(shadow, cpuTypes);
        String finalName = this.finalPassthrough ? "final (passthrough)" : "final";
        this.finalScreen = new ScreenPass(finalName, -1, finalPass, "final", new int[] {0}, 1.0f, cpuTypes, stageTextures);
        this.finalScreen.mipmapMask = pack == null ? 0 : mipmapMask(ShaderPreprocessor.preprocessGlsl(pack.fragment, pack.environment.defines));
        this.colors = colors;
        this.setup = Collections.unmodifiableList(setup);
        this.begin = Collections.unmodifiableList(begin);
        this.prepare = Collections.unmodifiableList(prepare);
        this.shadowComp = Collections.unmodifiableList(shadowComp);
        this.deferred = Collections.unmodifiableList(deferred);
        this.composite = Collections.unmodifiableList(composite);
        this.setupCompute = Collections.unmodifiableList(setupCompute);
        this.beginCompute = Collections.unmodifiableList(beginCompute);
        this.prepareCompute = Collections.unmodifiableList(prepareCompute);
        this.shadowCompCompute = Collections.unmodifiableList(shadowCompCompute);
        this.deferredCompute = Collections.unmodifiableList(deferredCompute);
        this.compositeCompute = Collections.unmodifiableList(compositeCompute);
        this.images = images;
        this.ssbos = ssbos;
        this.noiseTextureHandle = noiseTextureHandle;
        this.defaultNormalsHandle = defaultNormalsHandle;
        this.defaultSpecularHandle = defaultSpecularHandle;
        this.stageTextures = stageTextures;
        this.ownedTextures = ownedTextures;

        boolean opShadow = false;
        boolean colShadow0 = false;
        boolean colShadow1 = false;
        boolean needDepth0 = finalScreen.samplers.needsDepth0;
        boolean needDepth1 = finalScreen.samplers.needsDepth1;
        boolean needNoHandDepth = requiresNoHandDepth(finalScreen.samplers) || requiresNoHandDepth(shadowSamplers);
        boolean camUsed = finalScreen.camera.used || shadowCamera.used;
        boolean envUsed = finalScreen.camera.environment.used || shadowCamera.environment.used;

        for (GeometryPass gp : directGeometry.values()) {
            opShadow |= gp.samplers.needsShadowTex1;
            colShadow0 |= gp.samplers.needsShadowColor0;
            colShadow1 |= gp.samplers.needsShadowColor1;
            needDepth0 |= gp.samplers.needsDepth0;
            needDepth1 |= gp.samplers.needsDepth1;
            needNoHandDepth |= requiresNoHandDepth(gp.samplers);
            camUsed |= gp.camera.used;
            envUsed |= gp.camera.environment.used;
        }
        for (List<ScreenPass> list : Arrays.asList(setup, begin, prepare, shadowComp, deferred, composite)) {
            for (ScreenPass sp : list) {
                opShadow |= sp.samplers.needsShadowTex1;
                colShadow0 |= sp.samplers.needsShadowColor0;
                colShadow1 |= sp.samplers.needsShadowColor1;
                needDepth0 |= sp.samplers.needsDepth0;
                needDepth1 |= sp.samplers.needsDepth1;
                needNoHandDepth |= requiresNoHandDepth(sp.samplers);
                camUsed |= sp.camera.used;
                envUsed |= sp.camera.environment.used;
            }
        }
        for (List<ComputePass> list : Arrays.asList(setupCompute, beginCompute, prepareCompute, shadowCompCompute, deferredCompute, compositeCompute)) {
            for (ComputePass cp : list) {
                opShadow |= cp.samplers.needsShadowTex1;
                colShadow0 |= cp.samplers.needsShadowColor0;
                colShadow1 |= cp.samplers.needsShadowColor1;
                needDepth0 |= cp.samplers.needsDepth0;
                needDepth1 |= cp.samplers.needsDepth1;
                needNoHandDepth |= requiresNoHandDepth(cp.samplers);
                camUsed |= cp.camera.used;
                envUsed |= cp.camera.environment.used;
            }
        }
        for (ScreenPass sp : shadowComp) {
            for (int target : sp.outputs) {
                if (target == 0) colShadow0 = true;
                else if (target == 1) colShadow1 = true;
            }
        }
        opShadow |= finalScreen.samplers.needsShadowTex1;
        colShadow0 |= finalScreen.samplers.needsShadowColor0;
        colShadow1 |= finalScreen.samplers.needsShadowColor1;

        this.opaqueShadow = opShadow;
        this.coloredShadow = colShadow0;
        this.coloredShadow1 = colShadow1;
        this.supportsColorCorrection = pack != null && pack.supportsColorCorrection;
        int maxShadowColor = colShadow1 ? 2 : colShadow0 ? 1 : 0;
        for (GeometryPass gp : directGeometry.values()) maxShadowColor = Math.max(maxShadowColor, gp.samplers.maxShadowColorCount);
        for (List<ScreenPass> list : Arrays.asList(setup, begin, prepare, shadowComp, deferred, composite)) {
            for (ScreenPass sp : list) {
                maxShadowColor = Math.max(maxShadowColor, sp.samplers.maxShadowColorCount);
                if (list == shadowComp) {
                    for (int out : sp.outputs) {
                        if (out >= 0 && out < ShadowDepthPass.MAX_SHADOW_COLORS) {
                            maxShadowColor = Math.max(maxShadowColor, out + 1);
                        }
                    }
                }
            }
        }
        for (List<ComputePass> list : Arrays.asList(setupCompute, beginCompute, prepareCompute, shadowCompCompute, deferredCompute, compositeCompute)) {
            for (ComputePass cp : list) {
                maxShadowColor = Math.max(maxShadowColor, cp.samplers.maxShadowColorCount);
            }
        }
        maxShadowColor = Math.max(maxShadowColor, finalScreen.samplers.maxShadowColorCount);
        this.shadowColorCount = maxShadowColor;
        requireCasterAttachments(shadowSamplers, colShadow0 || colShadow1, colShadow1);
        this.needsSceneDepth = needDepth0;
        this.needsOpaqueDepth = needDepth1;
        this.needsNoHandDepth = needNoHandDepth;
        this.camera = camUsed ? new CameraUniforms(envUsed, pack == null ? null : pack.cpuUniformEvaluator) : null;
    }

    GeometryPass geometry(ProgramId id) {
        return resolvedGeometry.get(id);
    }

    static PackPrograms compile(Minecraft client, FinalPack pack) throws IOException {
        if (!pack.environment.liveContext || pack.environment.glVersion < 300 || pack.environment.glslVersion == 0) {
            throw new IOException("Shader compilation requires a verified real-context PackEnvironment");
        }
        if (!pack.programSetPresent || !pack.programSet.present) {
            throw new IOException("No shader program set available for dimension " + pack.environment.dimension);
        }
        ProgramSet set = pack.programSet;
        Map<String, String> systemDefines = new LinkedHashMap<>(pack.environment.defines);
        for (String featureDefine : pack.diagnostics.enabledFeatureDefines()) {
            systemDefines.put(featureDefine, "");
        }
        List<Integer> ownedTextures = new ArrayList<>();
        Map<String, TextureRef> stageTextures = new HashMap<>();
        int noiseHandle = 0;
        int normalsHandle = 0;
        int specularHandle = 0;

        int finalPass = 0;
        ColorTargets colors = null;
        EnumMap<ProgramId, GeometryPass> directGeom = new EnumMap<>(ProgramId.class);
        EnumMap<ProgramId, GeometryPass> resolvedGeom = new EnumMap<>(ProgramId.class);
        int shadow = 0;
        List<ScreenPass> setup = new ArrayList<>();
        List<ScreenPass> begin = new ArrayList<>();
        List<ScreenPass> prepare = new ArrayList<>();
        List<ScreenPass> shadowComp = new ArrayList<>();
        List<ScreenPass> deferred = new ArrayList<>();
        List<ScreenPass> composite = new ArrayList<>();
        List<ComputePass> setupCompute = new ArrayList<>();
        List<ComputePass> beginCompute = new ArrayList<>();
        List<ComputePass> prepareCompute = new ArrayList<>();
        List<ComputePass> shadowCompCompute = new ArrayList<>();
        List<ComputePass> deferredCompute = new ArrayList<>();
        List<ComputePass> compositeCompute = new ArrayList<>();
        ImageResources images = pack.imageSpecs.isEmpty() ? null : new ImageResources(pack.imageSpecs);
        StorageBuffers ssbos = pack.ssboSpecs.isEmpty() ? null : new StorageBuffers(pack.ssboSpecs);
        compilingImages = images;
        try {
            if (pack.noiseTexture != null) {
                noiseHandle = loadTextureRef(client, pack.noiseTexture, ownedTextures).glHandle;
            }
            for (Map.Entry<String, PackTexture> entry : pack.stageTextures.entrySet()) {
                stageTextures.put(entry.getKey(), loadTextureRef(client, entry.getValue(), ownedTextures));
            }
            Map<String, String> cpuTypes = pack.cpuUniformTypes;
            ProgramSet.ProgramSource shadowSrc = set.direct(ProgramId.SHADOW);
            boolean hasShadow = shadowSrc != null;

            ProgramSet.ProgramSource finalSrc = set.finalProgram();
            SourceMap.MappedSource finalV = ShaderPreprocessor.rewriteIrisCoreVertex(
                    ShaderPreprocessor.prepareGlsl(
                            new SourceMap.MappedSource(finalSrc.vertex, finalSrc.vertexMap), systemDefines));
            SourceMap.MappedSource finalF = ShaderPreprocessor.prepareGlsl(
                    new SourceMap.MappedSource(finalSrc.fragment, finalSrc.fragmentMap), systemDefines);
            finalPass = ShaderProgram.link("final", finalV, prepareGeometry(finalSrc, systemDefines), null, null, finalF);
            validateUniforms(finalPass, "final", false, hasShadow, cpuTypes, stageTextures, false, false);

            // Compile each directly present legacy gbuffers stage once via ProgramId registry.
            for (ProgramId id : ProgramId.values()) {
                if (id.group != ProgramId.Group.GBUFFERS || !id.supportedInLegacy) {
                    continue;
                }
                ProgramSet.ProgramSource src = set.direct(id);
                if (src != null) {
                    compileGeom(directGeom, id, src, hasShadow, systemDefines, cpuTypes, stageTextures, pack);
                }
            }
            Set<ProgramId> bridgePrograms = EnumSet.noneOf(ProgramId.class);
            for (Map.Entry<ProgramId, GeometryPass> entry : directGeom.entrySet()) {
                int handle = entry.getValue().handle;
                if (entry.getKey().chunkAttributes && usesChunkAttributes(handle)) {
                    bridgePrograms.add(entry.getKey());
                }
            }
            // Populate fallback-resolved geometry map without duplicating GL handles.
            for (ProgramId id : ProgramId.values()) {
                if (id.group != ProgramId.Group.GBUFFERS || !id.supportedInLegacy) {
                    continue;
                }
                ProgramId target = resolveGeometryFallback(set, id, bridgePrograms);
                if (target != null) {
                    GeometryPass resolved = directGeom.get(target);
                    if (resolved != null) {
                        resolvedGeom.put(id, resolved);
                    }
                }
            }

            ShadowSettings shadowSettings = ShadowSettings.read(set.allActiveSources(), systemDefines);
            SamplerList shadowSamplers = new SamplerList();
            if (hasShadow) {
                ShadowDepthPass.requireBridge();
                if (shadowSettings.resolution > GL11.glGetInteger(GL11.GL_MAX_TEXTURE_SIZE)) {
                    throw new IllegalStateException("Shadow resolution exceeds GL_MAX_TEXTURE_SIZE");
                }
                int[] shadowOutputs = DrawTargets.read("shadow", shadowSrc.fragment, systemDefines);
                for (int target : shadowOutputs) {
                    if (target < 0 || target >= ShadowDepthPass.MAX_SHADOW_COLORS) {
                        throw new IllegalStateException("Shadow pass supports color targets 0 through 7");
                    }
                }
                SourceMap.MappedSource shadowV = ShaderPreprocessor.rewriteIrisCoreVertex(
                        ShaderPreprocessor.prepareGlsl(
                                new SourceMap.MappedSource(shadowSrc.vertex, shadowSrc.vertexMap), systemDefines));
                if (!WorldPostProcess.hasTrueTangentBridge()) {
                    shadowV = ShaderPreprocessor.synthesizeTangent(shadowV);
                }
                SourceMap.MappedSource shadowF = ShaderPreprocessor.prepareGlsl(
                        new SourceMap.MappedSource(shadowSrc.fragment, shadowSrc.fragmentMap), systemDefines);
                shadow = ShaderProgram.link("shadow", shadowV, prepareGeometry(shadowSrc, systemDefines), null, null, shadowF);
                validateUniforms(shadow, "shadow", true, true, cpuTypes, stageTextures, true, true);
                shadowSamplers = configureProgramSamplers(shadow, "shadow", true, stageTextures);
                compileScreenPasses(set.array(ProgramArrayId.SHADOWCOMP), shadowComp, "shadowcomp",
                        true, true, systemDefines, cpuTypes, stageTextures);
            }

            compileScreenPasses(set.array(ProgramArrayId.SETUP), setup, "setup", hasShadow, false, systemDefines, cpuTypes, stageTextures);
            compileScreenPasses(set.array(ProgramArrayId.BEGIN), begin, "begin", hasShadow, false, systemDefines, cpuTypes, stageTextures);
            compileScreenPasses(set.array(ProgramArrayId.PREPARE), prepare, "prepare", hasShadow, false, systemDefines, cpuTypes, stageTextures);
            compileScreenPasses(set.array(ProgramArrayId.DEFERRED), deferred, "deferred", hasShadow, false, systemDefines, cpuTypes, stageTextures);
            compileScreenPasses(set.array(ProgramArrayId.COMPOSITE), composite, "composite", hasShadow, false, systemDefines, cpuTypes, stageTextures);

            compileComputePasses(set.compute(ProgramArrayId.SETUP), setupCompute, "setup", systemDefines, cpuTypes, stageTextures, pack.indirectDispatches);
            compileComputePasses(set.compute(ProgramArrayId.BEGIN), beginCompute, "begin", systemDefines, cpuTypes, stageTextures, pack.indirectDispatches);
            compileComputePasses(set.compute(ProgramArrayId.PREPARE), prepareCompute, "prepare", systemDefines, cpuTypes, stageTextures, pack.indirectDispatches);
            compileComputePasses(set.compute(ProgramArrayId.SHADOWCOMP), shadowCompCompute, "shadowcomp", systemDefines, cpuTypes, stageTextures, pack.indirectDispatches);
            compileComputePasses(set.compute(ProgramArrayId.DEFERRED), deferredCompute, "deferred", systemDefines, cpuTypes, stageTextures, pack.indirectDispatches);
            compileComputePasses(set.compute(ProgramArrayId.COMPOSITE), compositeCompute, "composite", systemDefines, cpuTypes, stageTextures, pack.indirectDispatches);

            // Allocate default fallback textures only if any active shader references them.
            boolean needsNoise = shadowSamplers.needsNoise;
            boolean needsNormals = shadowSamplers.needsNormals;
            boolean needsSpecular = shadowSamplers.needsSpecular;
            ScreenPass tmpFinal = new ScreenPass(pack.finalPassthrough ? "final (passthrough)" : "final",
                    -1, finalPass, "final", new int[] {0}, 1.0f, cpuTypes, stageTextures);
            needsNoise |= tmpFinal.samplers.needsNoise;
            needsNormals |= tmpFinal.samplers.needsNormals;
            needsSpecular |= tmpFinal.samplers.needsSpecular;
            for (GeometryPass gp : directGeom.values()) {
                needsNoise |= gp.samplers.needsNoise;
                needsNormals |= gp.samplers.needsNormals;
                needsSpecular |= gp.samplers.needsSpecular;
            }
            for (List<ScreenPass> list : Arrays.asList(setup, begin, prepare, shadowComp, deferred, composite)) {
                for (ScreenPass sp : list) {
                    float[] off = pack.programViewportOffsets.get(sp.name);
                    if (off != null && off.length >= 2) {
                        sp.viewportOffsetX = off[0];
                        sp.viewportOffsetY = off[1];
                    }
                    sp.blendMode = pack.programBlendModes.get(sp.name);
                    Map<Integer, dev.froyln.koris.shaderpack.BlendMode> bufBlends = pack.bufferBlendModes.get(sp.name);
                    if (bufBlends != null && !bufBlends.isEmpty()) {
                        Map<Integer, dev.froyln.koris.shaderpack.BlendMode> bySlot = new HashMap<>();
                        for (int slot = 0; slot < sp.outputs.length; slot++) {
                            dev.froyln.koris.shaderpack.BlendMode bm = bufBlends.get(sp.outputs[slot]);
                            if (bm != null) {
                                bySlot.put(slot, bm);
                            }
                        }
                        if (!bySlot.isEmpty()) {
                            sp.slotBlendModes = bySlot;
                        }
                    }
                    needsNoise |= sp.samplers.needsNoise;
                    needsNormals |= sp.samplers.needsNormals;
                    needsSpecular |= sp.samplers.needsSpecular;
                }
            }
            for (List<ComputePass> list : Arrays.asList(setupCompute, beginCompute, prepareCompute, shadowCompCompute, deferredCompute, compositeCompute)) {
                for (ComputePass cp : list) {
                    needsNoise |= cp.samplers.needsNoise;
                    needsNormals |= cp.samplers.needsNormals;
                    needsSpecular |= cp.samplers.needsSpecular;
                }
            }
            if (needsNoise && noiseHandle == 0) {
                noiseHandle = createNoiseTexture(shadowSettings.noiseTextureResolution, ownedTextures);
            }
            if (needsNormals) {
                normalsHandle = createSolidTexture(128, 128, 255, 255, ownedTextures);
            }
            if (needsSpecular) {
                specularHandle = createSolidTexture(0, 0, 0, 0, ownedTextures);
            }

            boolean needsChunkAttribs = usesChunkAttributes(shadow);
            for (ProgramId id : new ProgramId[] {
                    ProgramId.TERRAIN, ProgramId.TERRAIN_SOLID, ProgramId.TERRAIN_CUTOUT, ProgramId.WATER }) {
                GeometryPass gp = directGeom.get(id);
                if (gp != null && usesChunkAttributes(gp.handle)) {
                    needsChunkAttribs = true;
                }
            }
            Map<IBlockState, Integer> blockAliases = null;
            Map<IBlockState, net.minecraft.util.BlockRenderLayer> layerOverrides = null;
            boolean hasLayers = pack.blockAliases.hasLayerOverrides();
            if (client != null && (needsChunkAttribs || resolvedGeom.containsKey(ProgramId.BLOCK) || hasLayers)) {
                if (needsChunkAttribs || hasLayers) {
                    WorldPostProcess.requireShaderTerrainBridge(hasLayers);
                }
                blockAliases = pack.blockAliases.resolve();
                if (hasLayers) {
                    layerOverrides = pack.blockAliases.resolveLayers();
                }
                List<String> unmatched = pack.blockAliases.diagnostics();
                if (!unmatched.isEmpty()) {
                    org.apache.logging.log4j.Logger logger = org.apache.logging.log4j.LogManager.getLogger("Koris");
                    logger.warn("{} unmatched block selectors. First: {}", unmatched.size(), unmatched.get(0));
                    for (String diagnostic : unmatched) logger.debug(diagnostic);
                }
            }

            PassPlan passPlan = PassPlan.build(set, systemDefines);
            colors = createColorTargets(set, tmpFinal, setup, begin, prepare, deferred, composite, directGeom,
                    Arrays.asList(setupCompute, beginCompute, prepareCompute, shadowCompCompute, deferredCompute, compositeCompute),
                    systemDefines, pack);
            return new PackPrograms(finalPass, directGeom, resolvedGeom, shadow, shadowSamplers,
                    setup, begin, prepare, shadowComp, deferred, composite,
                    setupCompute, beginCompute, prepareCompute, shadowCompCompute, deferredCompute, compositeCompute,
                    images, ssbos, colors,
                    shadowSettings, pack, passPlan, blockAliases, layerOverrides, noiseHandle, normalsHandle, specularHandle,
                    stageTextures, ownedTextures);
        } catch (RuntimeException | IOException e) {
            if (images != null) images.delete();
            if (ssbos != null) ssbos.delete();
            deleteComputePasses(setupCompute);
            deleteComputePasses(beginCompute);
            deleteComputePasses(prepareCompute);
            deleteComputePasses(shadowCompCompute);
            deleteComputePasses(deferredCompute);
            deleteComputePasses(compositeCompute);
            if (colors != null) colors.delete();
            deleteScreenPasses(setup);
            deleteScreenPasses(begin);
            deleteScreenPasses(prepare);
            deleteScreenPasses(shadowComp);
            deleteScreenPasses(deferred);
            deleteScreenPasses(composite);
            if (finalPass != 0) {
                GL20.glDeleteProgram(finalPass);
            }
            for (GeometryPass gp : directGeom.values()) {
                GL20.glDeleteProgram(gp.handle);
            }
            if (shadow != 0) {
                GL20.glDeleteProgram(shadow);
            }
            for (int tex : ownedTextures) {
                GL11.glDeleteTextures(tex);
            }
            throw e;
        } finally {
            compilingImages = null;
        }
    }

    static PackEnvironment detectEnvironment(Minecraft client) throws IOException {
        int glVersion = PackEnvironment.parseVersion(GL11.glGetString(GL11.GL_VERSION));
        int glslVersion = PackEnvironment.parseVersion(GL11.glGetString(GL20.GL_SHADING_LANGUAGE_VERSION));
        if (glVersion == 0 || glslVersion == 0) {
            throw new IOException("GPU capability unavailable: missing or invalid GL/GLSL version");
        }
        ContextCapabilities caps = GLContext.getCapabilities();
        Set<String> extensions = new LinkedHashSet<>();
        if (caps.GL_ARB_compute_shader) extensions.add("GL_ARB_compute_shader");
        if (caps.GL_ARB_shader_storage_buffer_object) extensions.add("GL_ARB_shader_storage_buffer_object");
        if (caps.GL_ARB_shader_image_load_store) extensions.add("GL_ARB_shader_image_load_store");
        if (caps.GL_ARB_draw_buffers_blend) extensions.add("GL_ARB_draw_buffers_blend");
        if (caps.GL_ARB_sampler_objects) extensions.add("GL_ARB_sampler_objects");
        if (caps.GL_ARB_geometry_shader4) extensions.add("GL_ARB_geometry_shader4");
        if (caps.GL_ARB_tessellation_shader) extensions.add("GL_ARB_tessellation_shader");
        Map<String, Integer> limits = new LinkedHashMap<>();
        limits.put("textureSize", GL11.glGetInteger(GL11.GL_MAX_TEXTURE_SIZE));
        limits.put("colorAttachments", GL11.glGetInteger(GL30.GL_MAX_COLOR_ATTACHMENTS));
        limits.put("drawBuffers", GL11.glGetInteger(GL20.GL_MAX_DRAW_BUFFERS));
        limits.put("fragmentTextureUnits", GL11.glGetInteger(GL20.GL_MAX_TEXTURE_IMAGE_UNITS));
        limits.put("vertexTextureUnits", GL11.glGetInteger(GL20.GL_MAX_VERTEX_TEXTURE_IMAGE_UNITS));
        limits.put("combinedTextureUnits", GL11.glGetInteger(GL20.GL_MAX_COMBINED_TEXTURE_IMAGE_UNITS));
        if (caps.OpenGL42 || caps.GL_ARB_shader_image_load_store) {
            limits.put("imageUnits", GL11.glGetInteger(org.lwjgl.opengl.GL42.GL_MAX_IMAGE_UNITS));
        }
        if (caps.OpenGL43 || caps.GL_ARB_shader_storage_buffer_object) {
            limits.put("storageBindings", GL11.glGetInteger(org.lwjgl.opengl.GL43.GL_MAX_SHADER_STORAGE_BUFFER_BINDINGS));
        }
        int dimId = DimensionPrograms.OVERWORLD;
        String dimName = DimensionPrograms.defaultDimensionName(dimId);
        String providerClass = "none";
        if (client != null && client.world != null && client.world.provider != null) {
            DimensionType dimType = client.world.provider.getDimensionType();
            dimId = dimType != null ? dimType.getId() : DimensionPrograms.OVERWORLD;
            dimName = dimType != null ? dimType.getName() : DimensionPrograms.defaultDimensionName(dimId);
            providerClass = client.world.provider.getClass().getName();
        }
        return new PackEnvironment(glVersion, glslVersion, GL11.glGetString(GL11.GL_VENDOR),
                dimId, dimName, providerClass, true, extensions, limits);
    }

    private static TextureRef loadTextureRef(Minecraft client, PackTexture packTex,
                                             List<Integer> ownedTextures) throws IOException {
        if (packTex.resourceLocation != null) {
            if (client == null) {
                return new TextureRef(null, 0, GL11.GL_TEXTURE_2D);
            }
            ResourceLocation location = new ResourceLocation(packTex.resourceLocation);
            TextureManager textures = client.getTextureManager();
            ITextureObject texture = textures.getTexture(location);
            if (texture == null) {
                int previous = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
                try {
                    if (!textures.loadTexture(location, new SimpleTexture(location))) {
                        throw new IOException("Could not load pack texture: " + location);
                    }
                } finally {
                    GlStateManager.bindTexture(previous);
                }
            } else if (texture == TextureUtil.MISSING_TEXTURE) {
                throw new IOException("Could not load pack texture: " + location);
            }
            return new TextureRef(location, 0, GL11.GL_TEXTURE_2D);
        }
        if (packTex.raw) {
            ByteBuffer buf = BufferUtils.createByteBuffer(packTex.pngBytes.length);
            buf.put(packTex.pngBytes).flip();
            int handle = GL11.glGenTextures();
            ownedTextures.add(handle);
            int target = packTex.glTarget;
            int filter = packTex.blur ? GL11.GL_LINEAR : GL11.GL_NEAREST;
            int wrap = packTex.clamp ? GL12.GL_CLAMP_TO_EDGE : GL11.GL_REPEAT;
            int prevAlign = GL11.glGetInteger(GL11.GL_UNPACK_ALIGNMENT);
            GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 1);
            GL11.glBindTexture(target, handle);
            GL11.glTexParameteri(target, GL11.GL_TEXTURE_MIN_FILTER, filter);
            GL11.glTexParameteri(target, GL11.GL_TEXTURE_MAG_FILTER, filter);
            GL11.glTexParameteri(target, GL11.GL_TEXTURE_WRAP_S, wrap);
            if (target == GL11.GL_TEXTURE_1D) {
                GL11.glTexImage1D(target, 0, packTex.internalFormat, packTex.width, 0,
                        packTex.pixelFormat, packTex.pixelType, buf);
            } else if (target == GL12.GL_TEXTURE_3D) {
                GL11.glTexParameteri(target, GL11.GL_TEXTURE_WRAP_T, wrap);
                GL11.glTexParameteri(target, GL12.GL_TEXTURE_WRAP_R, wrap);
                GL12.glTexImage3D(target, 0, packTex.internalFormat, packTex.width, packTex.height, packTex.depth, 0,
                        packTex.pixelFormat, packTex.pixelType, buf);
            } else {
                GL11.glTexParameteri(target, GL11.GL_TEXTURE_WRAP_T, wrap);
                GL11.glTexImage2D(target, 0, packTex.internalFormat, packTex.width, packTex.height, 0,
                        packTex.pixelFormat, packTex.pixelType, buf);
            }
            GL11.glBindTexture(target, 0);
            GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, prevAlign);
            return new TextureRef(null, handle, target);
        }
        BufferedImage img = ImageIO.read(new ByteArrayInputStream(packTex.pngBytes));
        if (img == null) {
            throw new IOException("Could not decode pack PNG texture");
        }
        int w = img.getWidth();
        int h = img.getHeight();
        int[] argb = new int[w * h];
        img.getRGB(0, 0, w, h, argb, 0, w);
        ByteBuffer buf = BufferUtils.createByteBuffer(w * h * 4);
        for (int pixel : argb) {
            buf.put((byte) ((pixel >> 16) & 0xFF));
            buf.put((byte) ((pixel >> 8) & 0xFF));
            buf.put((byte) (pixel & 0xFF));
            buf.put((byte) ((pixel >> 24) & 0xFF));
        }
        buf.flip();
        int handle = GL11.glGenTextures();
        ownedTextures.add(handle);
        int previous = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, handle);
        int filter = packTex.blur ? GL11.GL_LINEAR : GL11.GL_NEAREST;
        int wrap = packTex.clamp ? GL12.GL_CLAMP_TO_EDGE : GL11.GL_REPEAT;
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, filter);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, filter);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, wrap);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, wrap);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, w, h, 0,
                GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, buf);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, previous);
        return new TextureRef(null, handle, GL11.GL_TEXTURE_2D);
    }

    private static int createNoiseTexture(int resolution, List<Integer> ownedTextures) {
        int size = Math.max(16, Math.min(2048, resolution));
        ByteBuffer buf = BufferUtils.createByteBuffer(size * size * 4);
        java.util.Random rng = new java.util.Random(23719L);
        byte[] bytes = new byte[size * size * 4];
        rng.nextBytes(bytes);
        buf.put(bytes).flip();
        int handle = GL11.glGenTextures();
        ownedTextures.add(handle);
        int previous = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, handle);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL11.GL_REPEAT);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL11.GL_REPEAT);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, size, size, 0,
                GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, buf);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, previous);
        return handle;
    }

    private static int createSolidTexture(int r, int g, int b, int a, List<Integer> ownedTextures) {
        ByteBuffer buf = BufferUtils.createByteBuffer(4);
        buf.put((byte) r).put((byte) g).put((byte) b).put((byte) a).flip();
        int handle = GL11.glGenTextures();
        ownedTextures.add(handle);
        int previous = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, handle);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, 1, 1, 0,
                GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, buf);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, previous);
        return handle;
    }

    static ProgramId resolveGeometryFallback(ProgramSet set, ProgramId requested, Set<ProgramId> bridgePrograms) {
        for (ProgramId candidate = requested; candidate != null; candidate = candidate.fallback) {
            if (set.hasDirect(candidate) && (requested.chunkAttributes || !bridgePrograms.contains(candidate))) {
                return candidate;
            }
        }
        return null;
    }

    private static void compileGeom(EnumMap<ProgramId, GeometryPass> geom, ProgramId id,
                                    ProgramSet.ProgramSource src, boolean shadows, Map<String, String> systemDefines,
                                    Map<String, String> cpuTypes, Map<String, TextureRef> stageTextures,
                                    FinalPack pack) {
        String name = id.sourceName;
        int[] outputs = DrawTargets.read(name, src.fragment, systemDefines);
        SourceMap.MappedSource vSrc = ShaderPreprocessor.rewriteIrisCoreVertex(
                ShaderPreprocessor.prepareGlsl(
                        ShadowDepthPass.rewriteLegacyColor(
                                new SourceMap.MappedSource(src.vertex, src.vertexMap)), systemDefines));
        if (!id.chunkAttributes || !WorldPostProcess.hasTrueTangentBridge()) {
            vSrc = ShaderPreprocessor.synthesizeTangent(vSrc);
        }
        SourceMap.MappedSource fSrc = ShaderPreprocessor.prepareGlsl(
                ShadowDepthPass.rewriteLegacyColor(
                        new SourceMap.MappedSource(src.fragment, src.fragmentMap)), systemDefines);
        SourceMap.MappedSource gSrc = prepareGeometry(src, systemDefines);
        SourceMap.MappedSource tcsSrc = src.tessControl == null ? null
                : ShaderPreprocessor.prepareGlsl(new SourceMap.MappedSource(src.tessControl, src.tessControlMap), systemDefines);
        SourceMap.MappedSource tesSrc = src.tessEval == null ? null
                : ShaderPreprocessor.prepareGlsl(new SourceMap.MappedSource(src.tessEval, src.tessEvalMap), systemDefines);
        int handle = ShaderProgram.link(name, vSrc, gSrc, tcsSrc, tesSrc, fSrc);
        try {
            validateUniforms(handle, name, true, shadows, cpuTypes, stageTextures, id.chunkAttributes, false);
            SamplerList samplers = configureProgramSamplers(handle, "gbuffers", true, stageTextures);
            AlphaTest alphaTest = pack.alphaTests.get(name);
            Set<Integer> noBlend = pack.disabledBlendTargets.get(name);
            int noBlendMask = 0;
            if (noBlend != null) {
                for (int i = 0; i < outputs.length; i++) {
                    if (noBlend.contains(outputs[i])) {
                        noBlendMask |= 1 << i;
                    }
                }
            }
            dev.froyln.koris.shaderpack.BlendMode progBlend = pack.programBlendModes.get(name);
            Map<Integer, dev.froyln.koris.shaderpack.BlendMode> rawBufBlends = pack.bufferBlendModes.get(name);
            Map<Integer, dev.froyln.koris.shaderpack.BlendMode> slotBlends = Collections.emptyMap();
            if (rawBufBlends != null && !rawBufBlends.isEmpty()) {
                slotBlends = new LinkedHashMap<>();
                for (int i = 0; i < outputs.length; i++) {
                    dev.froyln.koris.shaderpack.BlendMode bm = rawBufBlends.get(outputs[i]);
                    if (bm != null) {
                        slotBlends.put(i, bm);
                    }
                }
            }
            geom.put(id, new GeometryPass(name, handle, outputs, shadows, samplers, alphaTest, noBlendMask,
                    progBlend, slotBlends, cpuTypes));
        } catch (RuntimeException e) {
            GL20.glDeleteProgram(handle);
            throw new IllegalStateException(name + ": " + e.getMessage(), e);
        }
    }

    private static SourceMap.MappedSource prepareGeometry(ProgramSet.ProgramSource source, Map<String, String> defines) {
        return source.geometry == null ? null : ShaderPreprocessor.prepareGlsl(
                new SourceMap.MappedSource(source.geometry, source.geometryMap), defines);
    }

    private static void compileScreenPasses(List<ProgramSet.ProgramSource> sources, List<ScreenPass> passes,
                                            String stageGroup, boolean hasShadow, boolean shadowTargetsOnly,
                                            Map<String, String> systemDefines,
                                            Map<String, String> cpuTypes, Map<String, TextureRef> stageTextures) {
        for (ProgramSet.ProgramSource source : sources) {
            int[] targets = DrawTargets.read(source.name, source.fragment, systemDefines);
            if (shadowTargetsOnly) {
                for (int target : targets) {
                    if (target < 0 || target >= ShadowDepthPass.MAX_SHADOW_COLORS) {
                        throw new IllegalStateException("Shadow composite pass supports color targets 0 through 7");
                    }
                }
            }
            SourceMap.MappedSource vSrc = ShaderPreprocessor.rewriteIrisCoreVertex(
                    ShaderPreprocessor.prepareGlsl(
                            new SourceMap.MappedSource(source.vertex, source.vertexMap), systemDefines));
            SourceMap.MappedSource fSrc = ShaderPreprocessor.prepareGlsl(
                    new SourceMap.MappedSource(source.fragment, source.fragmentMap), systemDefines);
            int handle = ShaderProgram.link(source.name, vSrc, prepareGeometry(source, systemDefines), null, null, fSrc);
            try {
                passes.add(new ScreenPass(source.name, source.arrayIndex, handle, stageGroup, targets, source.scale, cpuTypes, stageTextures));
            } catch (RuntimeException | Error failure) {
                GL20.glDeleteProgram(handle);
                throw failure;
            }
            passes.get(passes.size() - 1).mipmapMask = mipmapMask(ShaderPreprocessor.preprocessGlsl(source.fragment, systemDefines));
            try {
                validateUniforms(handle, source.name, false, hasShadow, cpuTypes, stageTextures, false, false);
            } catch (IllegalStateException e) {
                throw new IllegalStateException(source.name + ": " + e.getMessage(), e);
            }
        }
    }

    private static void compileComputePasses(List<ProgramSet.ComputeSource> sources, List<ComputePass> passes,
                                             String stageGroup, Map<String, String> systemDefines,
                                             Map<String, String> cpuTypes, Map<String, TextureRef> stageTextures,
                                             Map<String, long[]> indirectDispatches) {
        for (ProgramSet.ComputeSource source : sources) {
            SourceMap.MappedSource cSrc = ShaderPreprocessor.prepareGlsl(
                    new SourceMap.MappedSource(source.compute, source.computeMap), systemDefines);
            int handle = ShaderProgram.linkCompute(source.name, cSrc);
            long[] ind = indirectDispatches.get(source.name);
            int indSsbo = ind != null ? (int) ind[0] : -1;
            long indOffset = ind != null ? ind[1] : 0L;
            try {
                passes.add(new ComputePass(source.name, source.arrayIndex, handle, cSrc.source, stageGroup, cpuTypes, stageTextures, indSsbo, indOffset));
            } catch (RuntimeException | Error failure) {
                GL20.glDeleteProgram(handle);
                throw failure;
            }
        }
    }

    private static void deleteComputePasses(List<ComputePass> passes) {
        for (ComputePass p : passes) {
            p.delete();
        }
    }

    private static boolean usesChunkAttributes(int program) {
        if (program == 0) {
            return false;
        }
        int attributes = GL20.glGetProgrami(program, GL20.GL_ACTIVE_ATTRIBUTES);
        int maxLength = GL20.glGetProgrami(program, GL20.GL_ACTIVE_ATTRIBUTE_MAX_LENGTH);
        for (int index = 0; index < attributes; index++) {
            String attribute = GL20.glGetActiveAttrib(program, index, maxLength);
            if (attribute.equals("mc_Entity") || attribute.equals("mc_midTexCoord")
                    || attribute.equals("gl_Normal") || attribute.equals("at_tangent")) {
                return true;
            }
        }
        return false;
    }

    void bindShadowAuxSamplers(Minecraft client) {
        for (SamplerBinding b : shadowSamplers.bindings) {
            int handle = resolveSamplerHandle(b, client, 0, 0);
            requireCasterTexture(handle, ShadowDepthPass.textureHandle(0),
                    coloredShadow || coloredShadow1 ? ShadowDepthPass.textureHandle(2) : 0,
                    coloredShadow1 ? ShadowDepthPass.textureHandle(3) : 0);
            GL13.glActiveTexture(GL13.GL_TEXTURE0 + b.unit);
            GL11.glBindTexture(b.glTarget(), handle);
        }
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
    }

    int resolveSamplerHandle(SamplerBinding b, Minecraft client, int sceneDepth, int opaqueDepth) {
        switch (b.kind) {
            case STAGE_TEXTURE:
                if (b.stageRef.glHandle != 0) {
                    return b.stageRef.glHandle;
                }
                ITextureObject tex = client.getTextureManager().getTexture(b.stageRef.location);
                return tex == null ? TextureUtil.MISSING_TEXTURE.getGlTextureId() : tex.getGlTextureId();
            case COLORTEX:
                return colors == null ? 0 : colors.read(b.index);
            case DEPTH0:
                return sceneDepth;
            case DEPTH1:
                return opaqueDepth;
            case DEPTH2:
                return WorldPostProcess.noHandDepthHandle();
            case SHADOW_DEPTH0:
                return ShadowDepthPass.textureHandle(0);
            case SHADOW_DEPTH1:
                return ShadowDepthPass.textureHandle(1);
            case SHADOW_COLOR0:
                return ShadowDepthPass.textureHandle(2);
            case SHADOW_COLOR1:
                return ShadowDepthPass.textureHandle(3);
            case SHADOW_COLOR:
                return ShadowDepthPass.textureHandle(2 + b.index);
            case NOISE:
                return noiseTextureHandle;
            case NORMALS:
                return PbrAtlasManager.normalsTexture(defaultNormalsHandle);
            case SPECULAR:
                return PbrAtlasManager.specularTexture(defaultSpecularHandle);
            case CUSTOM_IMAGE:
                return images == null ? 0 : images.textureHandle(b.index);
            default:
                return 0;
        }
    }

    // Shadow passes use a different viewport but share the world-sized resources.
    void beginResources(int width, int height) {
        if (images != null) {
            images.ensureAllocated(width, height);
            images.clearFrame();
        }
        if (ssbos != null) ssbos.ensureAllocated(width, height);
        if (images != null) images.bindAll();
        if (ssbos != null) ssbos.bindAll();
    }

    void endResources() {
        if (ssbos != null) ssbos.restoreBindings();
        if (images != null) images.restoreBindings();
    }

    void delete() {
        if (images != null) images.delete();
        if (ssbos != null) ssbos.delete();
        deleteComputePasses(setupCompute);
        deleteComputePasses(beginCompute);
        deleteComputePasses(prepareCompute);
        deleteComputePasses(shadowCompCompute);
        deleteComputePasses(deferredCompute);
        deleteComputePasses(compositeCompute);
        if (colors != null) {
            colors.delete();
        }
        deleteScreenPasses(setup);
        deleteScreenPasses(begin);
        deleteScreenPasses(prepare);
        deleteScreenPasses(shadowComp);
        deleteScreenPasses(deferred);
        deleteScreenPasses(composite);
        GL20.glDeleteProgram(finalPass);
        if (shadow != 0) {
            GL20.glDeleteProgram(shadow);
        }
        for (GeometryPass gp : directGeometry.values()) {
            GL20.glDeleteProgram(gp.handle);
        }
        for (int tex : ownedTextures) {
            GL11.glDeleteTextures(tex);
        }
    }

    private static void deleteScreenPasses(List<ScreenPass> passes) {
        for (ScreenPass pass : passes) {
            GL20.glDeleteProgram(pass.handle);
        }
    }

    static SamplerList configureProgramSamplers(int handle, String stageGroup, boolean geometry,
                                                Map<String, TextureRef> stageTextures) {
        SamplerList list = new SamplerList();
        int previous = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        GL20.glUseProgram(handle);
        try {
            int atlasUnit = geometry ? OpenGlHelper.defaultTexUnit - GL13.GL_TEXTURE0 : 0;
            int lightmapUnit = OpenGlHelper.lightmapTexUnit - GL13.GL_TEXTURE0;
            int maxUnits = Math.min(GL11.glGetInteger(GL20.GL_MAX_COMBINED_TEXTURE_IMAGE_UNITS),
                    GL11.glGetInteger(GL20.GL_MAX_TEXTURE_IMAGE_UNITS));
            requireTextureUnit(atlasUnit, maxUnits);
            if (geometry) {
                requireTextureUnit(lightmapUnit, maxUnits);
                if (atlasUnit == lightmapUnit) throw new IllegalStateException("Atlas/lightmap texture unit collision");
            }
            int nextUnit = 0;
            Map<Integer, Boolean> shadowSampling = new HashMap<>();
            boolean waterShadow = GL20.glGetUniformLocation(handle, "watershadow") >= 0;
            int count = GL20.glGetProgrami(handle, GL20.GL_ACTIVE_UNIFORMS);
            int maxLen = GL20.glGetProgrami(handle, GL20.GL_ACTIVE_UNIFORM_MAX_LENGTH);
            for (int i = 0; i < count; i++) {
                String name = GL20.glGetActiveUniform(handle, i, maxLen);
                int type = GL20.glGetActiveUniformType(handle, i);
                if (isImageUniformType(type)) {
                    if (compilingImages != null) {
                        int imgUnit = compilingImages.unitFor(name);
                        if (imgUnit >= 0) {
                            int imgLoc = GL20.glGetUniformLocation(handle, name);
                            if (imgLoc >= 0) {
                                GL20.glUniform1i(imgLoc, imgUnit);
                            }
                        }
                    }
                    continue;
                }
                if (type != GL20.GL_SAMPLER_2D && type != GL20.GL_SAMPLER_2D_SHADOW
                        && type != GL30.GL_INT_SAMPLER_2D && type != GL30.GL_UNSIGNED_INT_SAMPLER_2D
                        && type != GL20.GL_SAMPLER_1D && type != GL20.GL_SAMPLER_3D
                        && type != GL30.GL_INT_SAMPLER_3D && type != GL30.GL_UNSIGNED_INT_SAMPLER_3D) {
                    continue;
                }
                String declaredName = name;
                int loc = GL20.glGetUniformLocation(handle, declaredName);
                if (loc < 0) {
                    continue;
                }
                name = UniformRegistry.samplerName(name, waterShadow);
                while (nextUnit == atlasUnit || geometry && nextUnit == lightmapUnit) nextUnit++;
                if (compilingImages != null) {
                    int imgIdx = compilingImages.indexForSampler(declaredName);
                    if (imgIdx >= 0) {
                        int unit = requireTextureUnit(nextUnit++, maxUnits);
                        GL20.glUniform1i(loc, unit);
                        list.bindings.add(new SamplerBinding(SamplerKind.CUSTOM_IMAGE, unit, imgIdx,
                                new TextureRef(null, 0, compilingImages.specTarget(imgIdx))));
                        continue;
                    }
                }
                if (name.equals("texture") || name.equals("tex")) {
                    GL20.glUniform1i(loc, atlasUnit);
                    continue;
                }
                if (geometry && name.equals("lightmap")) {
                    GL20.glUniform1i(loc, lightmapUnit);
                    continue;
                }
                String overrideStage = stageGroup.equals("shadow") ? "gbuffers" : stageGroup;
                int colortexIndex = colortexIndex(name);
                TextureRef override = findStageTextureOverride(stageTextures, overrideStage, stageGroup,
                        declaredName, name, colortexIndex, type);
                if (override != null) {
                    if (type == GL20.GL_SAMPLER_2D_SHADOW) {
                        throw new IllegalStateException("Comparison sampling of custom textures is unsupported: " + name);
                    }
                    int unit = requireTextureUnit(nextUnit++, maxUnits);
                    GL20.glUniform1i(loc, unit);
                    list.bindings.add(new SamplerBinding(SamplerKind.STAGE_TEXTURE, unit, 0, override));
                    if (colortexIndex >= 0 && colortexIndex < ColorTargets.COUNT) {
                        list.overriddenColortexMask |= 1 << colortexIndex;
                    }
                    continue;
                }
                if (!geometry && (name.equals("colortex0") || name.equals("gcolor"))) {
                    GL20.glUniform1i(loc, 0);
                    continue;
                }
                if (colortexIndex >= 0 && colortexIndex < ColorTargets.COUNT) {
                    int unit = requireTextureUnit(nextUnit++, maxUnits);
                    GL20.glUniform1i(loc, unit);
                    list.bindings.add(new SamplerBinding(SamplerKind.COLORTEX, unit, colortexIndex, null));
                    list.colortexMask |= 1 << colortexIndex;
                    continue;
                }
                if (name.equals("depthtex0")) {
                    int unit = requireTextureUnit(nextUnit++, maxUnits);
                    GL20.glUniform1i(loc, unit);
                    list.bindings.add(new SamplerBinding(SamplerKind.DEPTH0, unit, 0, null));
                    list.needsDepth0 = true;
                } else if (name.equals("depthtex1") || name.equals("depthtex2")) {
                    int unit = requireTextureUnit(nextUnit++, maxUnits);
                    GL20.glUniform1i(loc, unit);
                    list.bindings.add(new SamplerBinding(name.equals("depthtex2") ? SamplerKind.DEPTH2 : SamplerKind.DEPTH1, unit, 0, null));
                    list.needsDepth1 = true;
                } else if (name.equals("shadowtex0")) {
                    boolean cmp = type == GL20.GL_SAMPLER_2D_SHADOW;
                    if (!ShadowDepthPass.supportsHardwareSamplers()) {
                        requireShadowSampling(shadowSampling, 0, cmp);
                    }
                    int unit = requireTextureUnit(nextUnit++, maxUnits);
                    GL20.glUniform1i(loc, unit);
                    list.bindings.add(new SamplerBinding(SamplerKind.SHADOW_DEPTH0, unit, cmp ? 1 : 0, null));
                    list.needsShadowTex0 = true;
                    list.shadowTex0Raw = (type == GL20.GL_SAMPLER_2D);
                } else if (name.equals("shadowtex1")) {
                    boolean cmp = type == GL20.GL_SAMPLER_2D_SHADOW;
                    if (!ShadowDepthPass.supportsHardwareSamplers()) {
                        requireShadowSampling(shadowSampling, 1, cmp);
                    }
                    int unit = requireTextureUnit(nextUnit++, maxUnits);
                    GL20.glUniform1i(loc, unit);
                    list.bindings.add(new SamplerBinding(SamplerKind.SHADOW_DEPTH1, unit, cmp ? 1 : 0, null));
                    list.needsShadowTex1 = true;
                    list.shadowTex1Raw = (type == GL20.GL_SAMPLER_2D);
                } else if (name.equals("shadowcolor0")) {
                    int unit = requireTextureUnit(nextUnit++, maxUnits);
                    GL20.glUniform1i(loc, unit);
                    list.bindings.add(new SamplerBinding(SamplerKind.SHADOW_COLOR0, unit, 0, null));
                    list.needsShadowColor0 = true;
                    list.maxShadowColorCount = Math.max(list.maxShadowColorCount, 1);
                } else if (name.equals("shadowcolor1")) {
                    int unit = requireTextureUnit(nextUnit++, maxUnits);
                    GL20.glUniform1i(loc, unit);
                    list.bindings.add(new SamplerBinding(SamplerKind.SHADOW_COLOR1, unit, 1, null));
                    list.needsShadowColor1 = true;
                    list.maxShadowColorCount = Math.max(list.maxShadowColorCount, 2);
                } else if (name.startsWith("shadowcolor") && name.length() == 12
                        && name.charAt(11) >= '2' && name.charAt(11) <= '7') {
                    int idx = name.charAt(11) - '0';
                    int unit = requireTextureUnit(nextUnit++, maxUnits);
                    GL20.glUniform1i(loc, unit);
                    list.bindings.add(new SamplerBinding(SamplerKind.SHADOW_COLOR, unit, idx, null));
                    list.maxShadowColorCount = Math.max(list.maxShadowColorCount, idx + 1);
                } else if (name.equals("noisetex")) {
                    int unit = requireTextureUnit(nextUnit++, maxUnits);
                    GL20.glUniform1i(loc, unit);
                    list.bindings.add(new SamplerBinding(SamplerKind.NOISE, unit, 0, null));
                    list.needsNoise = true;
                } else if (name.equals("normals")) {
                    int unit = requireTextureUnit(nextUnit++, maxUnits);
                    GL20.glUniform1i(loc, unit);
                    list.bindings.add(new SamplerBinding(SamplerKind.NORMALS, unit, 0, null));
                    list.needsNormals = true;
                } else if (name.equals("specular")) {
                    int unit = requireTextureUnit(nextUnit++, maxUnits);
                    GL20.glUniform1i(loc, unit);
                    list.bindings.add(new SamplerBinding(SamplerKind.SPECULAR, unit, 0, null));
                    list.needsSpecular = true;
                }
            }
        } finally {
            GL20.glUseProgram(previous);
        }
        return list;
    }

    static int requireTextureUnit(int unit, int limit) {
        if (unit < 0 || unit >= limit) throw new IllegalStateException("Sampler texture unit " + unit + " exceeds limit " + limit);
        return unit;
    }

    static void requireCasterAttachments(SamplerList samplers, boolean color0, boolean color1) {
        for (SamplerBinding binding : samplers.bindings) {
            if (binding.kind == SamplerKind.SHADOW_DEPTH0
                    || color0 && binding.kind == SamplerKind.SHADOW_COLOR0
                    || color1 && binding.kind == SamplerKind.SHADOW_COLOR1) {
                throw new IllegalStateException("Shadow pass cannot sample its own targets: " + binding.kind);
            }
        }
    }

    static void requireCasterTexture(int texture, int depth, int color0, int color1) {
        if (texture != 0 && (texture == depth || texture == color0 || texture == color1)) {
            throw new IllegalStateException("Shadow pass cannot sample its own targets: texture " + texture);
        }
    }

    static void requireShadowSampling(Map<Integer, Boolean> modes, int texture, boolean comparison) {
        Boolean previous = modes.putIfAbsent(texture, comparison);
        if (previous != null && previous != comparison) {
            throw new IllegalStateException("Conflicting ordinary/comparison shadow sampling for texture " + texture);
        }
    }

    private static int colortexIndex(String name) {
        switch (name) {
            case "gcolor": return 0;
            case "gdepth": return 1;
            case "gnormal": return 2;
            case "composite": return 3;
            case "gaux1": return 4;
            case "gaux2": return 5;
            case "gaux3": return 6;
            case "gaux4": return 7;
            default:
                if (name.startsWith("colortex")) {
                    try {
                        int idx = Integer.parseInt(name.substring("colortex".length()));
                        return idx >= 0 && idx < ColorTargets.COUNT ? idx : -1;
                    } catch (NumberFormatException ignored) {
                    }
                }
                return -1;
        }
    }

    private static ColorTargets createColorTargets(ProgramSet set, ScreenPass finalScreen,
                                                   List<ScreenPass> setup, List<ScreenPass> begin,
                                                   List<ScreenPass> prepare, List<ScreenPass> deferred,
                                                   List<ScreenPass> composite,
                                                   Map<ProgramId, GeometryPass> geom,
                                                   List<List<ComputePass>> computeLists,
                                                   Map<String, String> systemDefines, FinalPack pack) {
        int[] formats = new int[ColorTargets.COUNT];
        formats[0] = GL11.GL_RGBA8;
        boolean[] retained = new boolean[ColorTargets.COUNT];
        boolean[] mipmapped = new boolean[ColorTargets.COUNT];
        boolean[] nearest = new boolean[ColorTargets.COUNT];

        markScreenTargets(finalScreen, formats);
        setup.forEach(pass -> markScreenTargets(pass, formats));
        begin.forEach(pass -> markScreenTargets(pass, formats));
        prepare.forEach(pass -> markScreenTargets(pass, formats));
        deferred.forEach(pass -> markScreenTargets(pass, formats));
        composite.forEach(pass -> markScreenTargets(pass, formats));
        for (GeometryPass gp : geom.values()) {
            markGeometryTargets(gp, formats);
        }
        for (List<ComputePass> list : computeLists) {
            for (ComputePass cp : list) {
                for (SamplerBinding b : cp.samplers.bindings) {
                    if (b.kind == SamplerKind.COLORTEX && b.index >= 0 && b.index < formats.length && formats[b.index] == 0) {
                        formats[b.index] = GL11.GL_RGBA8;
                    }
                }
            }
        }

        for (String frag : set.allActiveFragmentSources()) {
            readColorSettings(ShaderPreprocessor.preprocessGlsl(frag, systemDefines), formats, retained, mipmapped, nearest);
        }

        float[][] clearColors = defaultClearColors();
        for (String frag : set.allActiveFragmentSources()) readClearColors(
                ShaderPreprocessor.preprocessGlsl(frag, systemDefines), clearColors);
        TargetPlan plan = new TargetPlan(pack.targetProperties);
        for (Map<Integer, Boolean> flips : plan.flips.values()) for (int target : flips.keySet())
            if (formats[target] == 0) formats[target] = GL11.GL_RGBA8;
        for (int target = 0; target < formats.length; target++) if (plan.sizes[target] != null && formats[target] == 0)
            formats[target] = GL11.GL_RGBA8;
        if (ColorTargets.integerKind(formats[0]) != 0) throw new IllegalStateException("Integer target 0 cannot share Minecraft color ownership");
        ColorTargets colors = new ColorTargets(formats, retained, mipmapped, nearest, clearColors, plan);
        for (String frag : set.allActiveFragmentSources()) if (Pattern.compile("(?:colortex0|gcolor)ClearColor\\s*=").matcher(ShaderPreprocessor.preprocessGlsl(frag, systemDefines)).find()) colors.worldClearOverride = true;
        Map<String, String> fragments = new LinkedHashMap<>();
        for (ProgramSet.ProgramSource source : set.directPrograms().values()) fragments.put(source.name, source.fragment);
        for (ProgramArrayId group : ProgramArrayId.values()) for (ProgramSet.ProgramSource source : set.array(group))
            fragments.put(source.name, source.fragment);
        for (List<ScreenPass> list : Arrays.asList(setup, begin, prepare, deferred, composite, Collections.singletonList(finalScreen))) {
            for (ScreenPass pass : list) {
                validateTargetSamplers(pass.handle, pass.samplers, colors);
                validateOutputTypes(pass.handle, pass.outputs, fragments.get(pass.name), formats);
            }
        }
        for (GeometryPass pass : geom.values()) {
            validateTargetSamplers(pass.handle, pass.samplers, colors);
            validateOutputTypes(pass.handle, pass.outputs, fragments.get(pass.name), formats);
        }
        return colors;
    }

    private static void markGeometryTargets(GeometryPass pass, int[] formats) {
        for (int output : pass.outputs) {
            if (output > 0 && output < formats.length) {
                formats[output] = GL11.GL_RGBA8;
            }
        }
        for (int target = 1; target < formats.length; target++) {
            if ((pass.samplers.colortexMask & (1 << target)) != 0) {
                formats[target] = GL11.GL_RGBA8;
            }
        }
    }

    private static void markScreenTargets(ScreenPass pass, int[] formats) {
        for (int output : pass.outputs) {
            if (output > 0 && output < formats.length) {
                formats[output] = GL11.GL_RGBA8;
            }
        }
        for (int target = 1; target < formats.length; target++) {
            if ((pass.samplers.colortexMask & (1 << target)) != 0) {
                formats[target] = GL11.GL_RGBA8;
            }
        }
    }

    static void readColorSettings(String shader, int[] formats, boolean[] retained) {
        readColorSettings(shader, formats, retained, new boolean[formats.length]);
    }

    static void readColorSettings(String shader, int[] formats, boolean[] retained, boolean[] mipmapped) {
        readColorSettings(shader, formats, retained, mipmapped, new boolean[formats.length]);
    }

    private static String stripLineComments(String shader) {
        if (!shader.contains("//")) {
            return shader;
        }
        StringBuilder out = new StringBuilder(shader.length());
        int i = 0;
        int len = shader.length();
        while (i < len) {
            char c = shader.charAt(i);
            if (c == '/' && i + 1 < len && shader.charAt(i + 1) == '*') {
                int end = shader.indexOf("*/", i + 2);
                int stop = end < 0 ? len : end + 2;
                out.append(shader, i, stop);
                i = stop;
            } else if (c == '/' && i + 1 < len && shader.charAt(i + 1) == '/') {
                int nl = shader.indexOf('\n', i + 2);
                if (nl < 0) {
                    break;
                }
                out.append('\n');
                i = nl + 1;
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    static void readColorSettings(String shader, int[] formats, boolean[] retained, boolean[] mipmapped, boolean[] nearest) {
        String uncommented = stripLineComments(shader);
        // Also scan OptiFine /* colortexNFormat:RGBA16F */ block-comment format directives.
        int i = 0;
        int len = uncommented.length();
        while (i < len) {
            int start = uncommented.indexOf("/*", i);
            if (start < 0) {
                break;
            }
            int end = uncommented.indexOf("*/", start + 2);
            int bodyEnd = end < 0 ? len : end;
            Matcher cm = COMMENT_FORMAT_SETTING.matcher(uncommented.substring(start + 2, bodyEnd));
            while (cm.find()) {
                int target = colortexIndex(cm.group(1));
                if (target < 0 || target >= formats.length || formats[target] == 0) {
                    continue;
                }
                int parsed = ColorTargets.parseFormat(cm.group(2));
                if (parsed != 0) {
                    formats[target] = parsed;
                }
            }
            i = end < 0 ? len : end + 2;
        }
        Matcher matcher = COLOR_SETTING.matcher(uncommented);
        while (matcher.find()) {
            int target = colortexIndex(matcher.group(1));
            if (target < 0 || target >= formats.length) throw new IllegalStateException("Target setting out of range: " + matcher.group(1));
            if (formats[target] == 0) {
                continue;
            }
            String setting = matcher.group(2);
            String value = matcher.group(3);
            if ((setting.equals("Clear") || setting.equals("MipmapEnabled") || setting.equals("Nearest"))
                    && !(value.equals("true") || value.equals("false"))) {
                throw new IllegalStateException("Invalid target boolean: " + value);
            }
            if (setting.equals("Clear")) {
                retained[target] = value.equals("false");
            } else if (setting.equals("MipmapEnabled")) {
                mipmapped[target] |= value.equals("true");
            } else if (setting.equals("Nearest")) {
                nearest[target] = value.equals("true");
            } else {
                int parsed = ColorTargets.parseFormat(value);
                if (parsed == 0) throw new IllegalStateException("Unsupported target format: " + value);
                formats[target] = parsed;
            }
        }
    }

    static int mipmapMask(String shader) {
        int mask = 0;
        Matcher matcher = COLOR_SETTING.matcher(stripLineComments(shader));
        while (matcher.find()) if (matcher.group(2).equals("MipmapEnabled")) {
            int target = colortexIndex(matcher.group(1));
            if (target < 0 || target >= ColorTargets.COUNT) throw new IllegalStateException("Mipmap target out of range");
            if (matcher.group(3).equals("true")) mask |= 1 << target;
            else mask &= ~(1 << target);
        }
        return mask;
    }

    static float[][] defaultClearColors() {
        float[][] colors = new float[ColorTargets.COUNT][4];
        Arrays.fill(colors[1], 1.0f);
        return colors;
    }

    static void readClearColors(String shader, float[][] colors) {
        Matcher matcher = Pattern.compile("(colortex[0-9]{1,2}|gcolor|gdepth|gnormal|composite|gaux[1-4])ClearColor\\s*=\\s*vec4\\s*\\(([^)]*)\\)\\s*;").matcher(shader);
        while (matcher.find()) {
            int target = colortexIndex(matcher.group(1));
            if (target < 0 || target >= colors.length) throw new IllegalStateException("Clear color target out of range: " + target);
            String[] parts = matcher.group(2).split("\\s*,\\s*");
            if (parts.length != 1 && parts.length != 4) throw new IllegalStateException("Invalid clear color");
            for (int channel = 0; channel < 4; channel++) colors[target][channel] = TargetPlan.number(parts[parts.length == 1 ? 0 : channel].trim());
        }
    }

    static void requireSamplerKind(int format, int samplerType) {
        int kind = ColorTargets.integerKind(format);
        int expected = kind == 0 ? GL20.GL_SAMPLER_2D : kind == 1 ? GL30.GL_INT_SAMPLER_2D : GL30.GL_UNSIGNED_INT_SAMPLER_2D;
        if (samplerType != expected) throw new IllegalStateException("Target/sampler type mismatch");
    }

    private static void validateOutputTypes(int program, int[] outputs, String source, int[] formats) {
        int[] kinds = new int[outputs.length];
        if (source != null) {
            Matcher matcher = Pattern.compile("\\bout\\s+(?:(?:flat|smooth|centroid)\\s+)?(u?int|[iu]?vec[234]|float)\\s+([A-Za-z_]\\w*)\\s*;").matcher(source);
            while (matcher.find()) {
                int slot = GL30.glGetFragDataLocation(program, matcher.group(2));
                if (slot >= 0 && slot < kinds.length) kinds[slot] = matcher.group(1).startsWith("u") ? 2
                        : matcher.group(1).startsWith("i") ? 1 : 0;
            }
        }
        for (int slot = 0; slot < outputs.length; slot++) if (outputs[slot] >= 0
                && kinds[slot] != ColorTargets.integerKind(formats[outputs[slot]]))
            throw new IllegalStateException("Fragment output/target type mismatch at slot " + slot);
    }

    void validateTargets(net.minecraft.client.shader.Framebuffer world) {
        if (ssbos != null) {
            ssbos.ensureAllocated(world.framebufferWidth, world.framebufferHeight);
            for (List<ComputePass> group : Arrays.asList(setupCompute, beginCompute, prepareCompute,
                    shadowCompCompute, deferredCompute, compositeCompute)) {
                for (ComputePass pass : group) pass.validateCommand(ssbos);
            }
        }
        if (images != null) images.ensureAllocated(world.framebufferWidth, world.framebufferHeight);
        if (colors == null) return;
        int draw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int read = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int active = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_TEXTURE_BIT | GL11.GL_COLOR_BUFFER_BIT);
        try {
            GL11.glDisable(GL11.GL_SCISSOR_TEST);
            colors.beginFrame(world.framebufferWidth, world.framebufferHeight);
            for (GeometryPass pass : directGeometry.values()) {
                colors.bindOutputs(pass.outputs, world, true);
                colors.finish(pass.outputs, true);
            }
            for (List<ScreenPass> list : Arrays.asList(setup, begin, prepare, deferred, composite)) for (ScreenPass pass : list) {
                colors.bindOutputs(pass.outputs, world, false);
                colors.finish(pass.name, pass.outputs, false);
            }
            colors.resetHistory();
        } finally {
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, read);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, draw);
            GL11.glPopAttrib();
            GL13.glActiveTexture(active);
        }
    }

    private static void validateTargetSamplers(int program, SamplerList samplers, ColorTargets colors) {
        int count = GL20.glGetProgrami(program, GL20.GL_ACTIVE_UNIFORMS);
        int max = GL20.glGetProgrami(program, GL20.GL_ACTIVE_UNIFORM_MAX_LENGTH);
        for (int i = 0; i < count; i++) {
            String name = GL20.glGetActiveUniform(program, i, max);
            int target = colortexIndex(name);
            if (target < 0 || colors.descriptors[target] == null) continue;
            if (samplers != null && (samplers.overriddenColortexMask & (1 << target)) != 0) continue;
            int type = GL20.glGetActiveUniformType(program, i);
            try { requireSamplerKind(colors.descriptors[target].requestedFormat, type); }
            catch (IllegalStateException e) { throw new IllegalStateException("Target/sampler type mismatch: " + name, e); }
        }
    }

    private static void validateUniforms(int handle, String passName, boolean geometry, boolean shadows,
                                         Map<String, String> cpuTypes, Map<String, TextureRef> stageTextures,
                                         boolean chunkAttributes, boolean shadowCaster) {
        int count = GL20.glGetProgrami(handle, GL20.GL_ACTIVE_UNIFORMS);
        int maxLength = GL20.glGetProgrami(handle, GL20.GL_ACTIVE_UNIFORM_MAX_LENGTH);
        for (int index = 0; index < count; index++) {
            String name = GL20.glGetActiveUniform(handle, index, maxLength);
            if (name.startsWith("gl_")) {
                continue;
            }
            int type = GL20.glGetActiveUniformType(handle, index);
            if (GL20.glGetActiveUniformSize(handle, index) != 1) {
                org.apache.logging.log4j.LogManager.getLogger("Koris")
                        .debug("Unbound uniform array in {}: {}", passName, name);
                continue;
            }
            boolean supported = UniformRegistry.supports(name, type, geometry, shadows);
            supported |= shadowCaster && name.equals("blockEntityId") && type == GL11.GL_INT;
            if (!supported && cpuTypes != null && cpuTypes.containsKey(name)) {
                supported = matchesCpuType(cpuTypes.get(name), type);
            }
            if (!supported && stageTextures != null) {
                for (String k : stageTextures.keySet()) {
                    if (k.endsWith("." + name)) {
                        supported = true;
                        break;
                    }
                }
            }
            if (!supported) {
                org.apache.logging.log4j.LogManager.getLogger("Koris")
                        .debug("Unbound optional uniform in {}: {} (GL type {})", passName, name, type);
            }
        }
        if (geometry) {
            int attributes = GL20.glGetProgrami(handle, GL20.GL_ACTIVE_ATTRIBUTES);
            int maxAttributeLength = GL20.glGetProgrami(handle, GL20.GL_ACTIVE_ATTRIBUTE_MAX_LENGTH);
            for (int index = 0; index < attributes; index++) {
                String attribute = GL20.glGetActiveAttrib(handle, index, maxAttributeLength);
                boolean supportedChunkInput = chunkAttributes
                        && (attribute.equals("mc_Entity") || attribute.equals("mc_midTexCoord")
                        || attribute.equals("at_tangent") || attribute.equals("at_midBlock"));
                if (supportedChunkInput) {
                    int type = GL20.glGetActiveAttribType(handle, index);
                    supportedChunkInput = GL20.glGetActiveAttribSize(handle, index) == 1
                            && (type == GL11.GL_FLOAT || type == GL20.GL_FLOAT_VEC2
                            || type == GL20.GL_FLOAT_VEC3 || type == GL20.GL_FLOAT_VEC4);
                }
                if (!attribute.startsWith("gl_") && !supportedChunkInput) {
                    org.apache.logging.log4j.LogManager.getLogger("Koris")
                            .debug("Unbound optional attribute in {}: {}", passName, attribute);
                }
            }
        }
    }

    private static boolean matchesCpuType(String declared, int glType) {
        switch (declared) {
            case "float": return glType == GL11.GL_FLOAT;
            case "int": return glType == GL11.GL_INT;
            case "bool": return glType == GL20.GL_BOOL;
            case "vec2": return glType == GL20.GL_FLOAT_VEC2;
            case "vec3": return glType == GL20.GL_FLOAT_VEC3;
            case "vec4": return glType == GL20.GL_FLOAT_VEC4;
            default: return false;
        }
    }

    private static boolean isImageUniformType(int type) {
        switch (type) {
            case org.lwjgl.opengl.GL42.GL_IMAGE_1D:
            case org.lwjgl.opengl.GL42.GL_IMAGE_2D:
            case org.lwjgl.opengl.GL42.GL_IMAGE_3D:
            case org.lwjgl.opengl.GL42.GL_INT_IMAGE_1D:
            case org.lwjgl.opengl.GL42.GL_INT_IMAGE_2D:
            case org.lwjgl.opengl.GL42.GL_INT_IMAGE_3D:
            case org.lwjgl.opengl.GL42.GL_UNSIGNED_INT_IMAGE_1D:
            case org.lwjgl.opengl.GL42.GL_UNSIGNED_INT_IMAGE_2D:
            case org.lwjgl.opengl.GL42.GL_UNSIGNED_INT_IMAGE_3D:
                return true;
            default:
                return false;
        }
    }

    enum SamplerKind {
        STAGE_TEXTURE, COLORTEX, DEPTH0, DEPTH1, DEPTH2,
        SHADOW_DEPTH0, SHADOW_DEPTH1, SHADOW_COLOR0, SHADOW_COLOR1, SHADOW_COLOR,
        NOISE, NORMALS, SPECULAR, CUSTOM_IMAGE
    }

    static final class TextureRef {
        final ResourceLocation location;
        final int glHandle;
        final int glTarget;

        TextureRef(ResourceLocation location, int glHandle, int glTarget) {
            this.location = location;
            this.glHandle = glHandle;
            this.glTarget = glTarget;
        }
    }

    static final class SamplerBinding {
        final SamplerKind kind;
        final int unit;
        final int index;
        final TextureRef stageRef;

        SamplerBinding(SamplerKind kind, int unit, int index, TextureRef stageRef) {
            this.kind = kind;
            this.unit = unit;
            this.index = index;
            this.stageRef = stageRef;
        }

        int glTarget() {
            return stageRef != null ? stageRef.glTarget : GL11.GL_TEXTURE_2D;
        }
    }

    static boolean requiresNoHandDepth(SamplerList samplers) {
        if (samplers == null) return true;
        for (SamplerBinding binding : samplers.bindings) {
            if (binding == null || binding.kind == null) return true;
            switch (binding.kind) {
                case STAGE_TEXTURE: case COLORTEX: case DEPTH0: case DEPTH1:
                case SHADOW_DEPTH0: case SHADOW_DEPTH1: case SHADOW_COLOR0: case SHADOW_COLOR1: case SHADOW_COLOR:
                case NOISE: case NORMALS: case SPECULAR: case CUSTOM_IMAGE:
                    break;
                default:
                    return true;
            }
        }
        return false;
    }

    private static TextureRef findStageTextureOverride(Map<String, TextureRef> stageTextures,
                                                       String overrideStage, String stageGroup,
                                                       String declaredName, String name,
                                                       int colortexIndex, int samplerType) {
        if (stageTextures == null || stageTextures.isEmpty()) {
            return null;
        }
        String[] candidates = {
                overrideStage + "." + declaredName,
                overrideStage + "." + name,
                (stageGroup.equals("shadow") || stageGroup.equals("shadowcomp")) ? "shadow." + name : null,
                "custom." + declaredName,
                colortexIndex >= 0 ? overrideStage + ".colortex" + colortexIndex : null
        };
        for (String key : candidates) {
            if (key == null) continue;
            TextureRef ref = stageTextures.get(key);
            if (ref != null && samplerMatchesTarget(samplerType, ref.glTarget)) {
                return ref;
            }
        }
        String prefix1 = overrideStage + "." + name + ".";
        String prefix2 = colortexIndex >= 0 ? overrideStage + ".colortex" + colortexIndex + "." : null;
        for (Map.Entry<String, TextureRef> e : stageTextures.entrySet()) {
            String k = e.getKey();
            if (k.startsWith(prefix1) || (prefix2 != null && k.startsWith(prefix2))) {
                TextureRef ref = e.getValue();
                if (ref != null && samplerMatchesTarget(samplerType, ref.glTarget)) {
                    return ref;
                }
            }
        }
        return null;
    }

    private static boolean samplerMatchesTarget(int samplerType, int glTarget) {
        switch (samplerType) {
            case GL20.GL_SAMPLER_1D:
            case GL30.GL_INT_SAMPLER_1D:
            case GL30.GL_UNSIGNED_INT_SAMPLER_1D:
            case GL20.GL_SAMPLER_1D_SHADOW:
                return glTarget == GL11.GL_TEXTURE_1D;
            case GL20.GL_SAMPLER_3D:
            case GL30.GL_INT_SAMPLER_3D:
            case GL30.GL_UNSIGNED_INT_SAMPLER_3D:
                return glTarget == GL12.GL_TEXTURE_3D;
            default:
                return glTarget == GL11.GL_TEXTURE_2D;
        }
    }

    static final class SamplerList {
        int maxShadowColorCount;
        final List<SamplerBinding> bindings = new ArrayList<>();
        int colortexMask;
        int overriddenColortexMask;
        boolean needsDepth0;
        boolean needsDepth1;
        boolean needsShadowTex0;
        boolean needsShadowTex1;
        boolean shadowTex0Raw;
        boolean shadowTex1Raw;
        boolean needsShadowColor0;
        boolean needsShadowColor1;
        boolean needsNoise;
        boolean needsNormals;
        boolean needsSpecular;
    }

    static final class GeometryPass {
        final String name;
        boolean logged;
        final int handle;
        final int[] outputs;
        final boolean auxiliary;
        final boolean receivesShadow;
        final SamplerList samplers;
        final AlphaTest alphaTest;
        final int disabledBlendMask;
        final dev.froyln.koris.shaderpack.BlendMode blendMode;
        final Map<Integer, dev.froyln.koris.shaderpack.BlendMode> slotBlendModes;
        final CameraUniforms.Bindings camera;
        final int entityIdLoc;
        final int entityColorLoc;
        final int blockEntityIdLoc;
        final int currentItemIdLoc;
        final int renderStageLoc;

        GeometryPass(String name, int handle, int[] outputs, boolean receivesShadow,
                     SamplerList samplers, AlphaTest alphaTest, int disabledBlendMask,
                     dev.froyln.koris.shaderpack.BlendMode blendMode,
                     Map<Integer, dev.froyln.koris.shaderpack.BlendMode> slotBlendModes,
                     Map<String, String> cpuTypes) {
            this.name = name;
            this.handle = handle;
            this.outputs = outputs;
            this.receivesShadow = receivesShadow;
            this.samplers = samplers;
            this.alphaTest = alphaTest;
            this.disabledBlendMask = disabledBlendMask;
            this.blendMode = blendMode;
            this.slotBlendModes = slotBlendModes == null ? Collections.emptyMap() : slotBlendModes;
            this.auxiliary = outputs.length != 1 || outputs[0] != 0;
            this.camera = new CameraUniforms.Bindings(handle, cpuTypes);
            this.entityIdLoc = GL20.glGetUniformLocation(handle, "entityId");
            this.entityColorLoc = GL20.glGetUniformLocation(handle, "entityColor");
            this.blockEntityIdLoc = GL20.glGetUniformLocation(handle, "blockEntityId");
            this.currentItemIdLoc = GL20.glGetUniformLocation(handle, "currentRenderedItemId");
            this.renderStageLoc = GL20.glGetUniformLocation(handle, "renderStage");
        }
    }

    static final class ScreenPass {
        int mipmapMask;
        final String name;
        final int arrayIndex;
        final int handle;
        final int[] outputs;
        final float scale;
        float viewportOffsetX;
        float viewportOffsetY;
        dev.froyln.koris.shaderpack.BlendMode blendMode;
        Map<Integer, dev.froyln.koris.shaderpack.BlendMode> slotBlendModes = Collections.emptyMap();
        final SamplerList samplers;
        final CameraUniforms.Bindings camera;
        final int size;
        final int viewWidth;
        final int viewHeight;
        final int aspectRatio;

        ScreenPass(String name, int arrayIndex, int handle, String stageGroup, int[] outputs, float scale,
                   Map<String, String> cpuTypes, Map<String, TextureRef> stageTextures) {
            this.name = name;
            this.arrayIndex = arrayIndex;
            this.handle = handle;
            this.outputs = outputs;
            this.scale = scale;
            this.samplers = configureProgramSamplers(handle, stageGroup, false, stageTextures);
            this.camera = new CameraUniforms.Bindings(handle, cpuTypes);
            this.size = GL20.glGetUniformLocation(handle, "size");
            this.viewWidth = GL20.glGetUniformLocation(handle, "viewWidth");
            this.viewHeight = GL20.glGetUniformLocation(handle, "viewHeight");
            this.aspectRatio = GL20.glGetUniformLocation(handle, "aspectRatio");
        }
    }
}

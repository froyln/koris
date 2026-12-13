package dev.froyln.koris.render;

import dev.froyln.koris.shaderpack.ShaderPreprocessor;
import dev.froyln.koris.shaderpack.ShadowSettings;
import dev.froyln.koris.shaderpack.SourceMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.culling.ICamera;
import net.minecraft.entity.Entity;
import net.minecraft.util.BlockRenderLayer;
import net.minecraft.util.math.AxisAlignedBB;
import org.apache.logging.log4j.LogManager;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GLContext;
import org.lwjgl.util.vector.Matrix4f;

import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;

public final class ShadowDepthPass {
    static final int MAX_SHADOW_COLORS = 8;
    private static final boolean ENABLED = Boolean.getBoolean("koris.diagnosticShadow");
    static final int TEXTURE_UNIT = 4;
    private static final FloatBuffer CLEAR_COLOR = (FloatBuffer) BufferUtils.createFloatBuffer(4)
            .put(new float[] {1, 1, 1, 1}).flip();
    private static final IntBuffer SHADOW_DRAW_BUFFERS = BufferUtils.createIntBuffer(MAX_SHADOW_COLORS);
    private static final FloatBuffer PROJECTION = BufferUtils.createFloatBuffer(16);
    private static final FloatBuffer MODEL_VIEW = BufferUtils.createFloatBuffer(16);
    private static final FloatBuffer PROJECTION_INVERSE = BufferUtils.createFloatBuffer(16);
    private static final FloatBuffer MODEL_VIEW_INVERSE = BufferUtils.createFloatBuffer(16);
    private static final Matrix4f MATRIX = new Matrix4f();
    private static final Matrix4f INVERSE = new Matrix4f();

    private static Method bridge;
    private static int framebuffer;
    private static int targetSize;
    private static boolean targetLinear;
    private static int depthTexture;
    private static int opaqueFramebuffer;
    private static int opaqueDepth;
    private static final int[] colorTextures = new int[MAX_SHADOW_COLORS];
    private static final int[] colorFormats = new int[MAX_SHADOW_COLORS];
    private static int shadowCompFramebuffer;
    private static final int[] colorBack = new int[MAX_SHADOW_COLORS];
    private static final int[] colorBackFormats = new int[MAX_SHADOW_COLORS];
    private static final IntBuffer SHADOW_COMP_BUFFERS = BufferUtils.createIntBuffer(MAX_SHADOW_COLORS);
    private static final int[] compareSamplers = new int[2];
    private static final int[] rawSamplers = new int[2];
    private static boolean opaqueLinear;
    private static boolean disabled;
    private static boolean verified;
    private static boolean renderingShadow;

    private ShadowDepthPass() {
    }

    static FloatBuffer shadowModelView() { return MODEL_VIEW; }
    static FloatBuffer shadowModelViewInverse() { return MODEL_VIEW_INVERSE; }
    static FloatBuffer shadowProjection() { return PROJECTION; }
    static FloatBuffer shadowProjectionInverse() { return PROJECTION_INVERSE; }

    public static boolean isRenderingShadow() {
        return renderingShadow;
    }

    static void requireBridge() {
        if (bridge != null) {
            return;
        }
        try {
            if (!GLContext.getCapabilities().OpenGL30) {
                throw new IllegalStateException("Shadow depth requires OpenGL 3.0");
            }
            Class<?> renderer = Class.forName("me.jellysquid.mods.sodium.client.render.SodiumWorldRenderer");
            bridge = renderer.getMethod("drawShadowTerrain", BlockRenderLayer.class, ICamera.class,
                    double.class, double.class, double.class);
        } catch (ReflectiveOperationException | LinkageError e) {
            throw new IllegalStateException("Shadow packs require the matching LiteOptimizer renderer", e);
        }
    }

    static String rewriteLegacyColor(String source) {
        return ShaderPreprocessor.rewriteLegacyShadowColor(source);
    }

    static SourceMap.MappedSource rewriteLegacyColor(SourceMap.MappedSource source) {
        return ShaderPreprocessor.rewriteLegacyShadowColor(source);
    }

    static boolean supports(String name, int type) {
        if (type == GL20.GL_SAMPLER_2D && (name.equals("shadowtex0") || name.equals("shadowtex1")
                || (name.startsWith("shadowcolor") && name.length() == 12
                && name.charAt(11) >= '0' && name.charAt(11) <= '7'))) {
            return true;
        }
        return type == GL20.GL_SAMPLER_2D_SHADOW && (name.equals("shadowtex0") || name.equals("shadowtex1"))
                || type == GL20.GL_FLOAT_MAT4 && (name.equals("shadowProjection") || name.equals("shadowModelView")
                || name.equals("shadowProjectionInverse") || name.equals("shadowModelViewInverse"));
    }

    static boolean supportsCasterUniform(String name, int type) {
        return type == GL11.GL_INT && name.equals("blockEntityId");
    }

    static int textureHandle(int index) {
        if (index == 0) return depthTexture;
        if (index == 1) return opaqueDepth;
        if (index >= 2 && index < 2 + MAX_SHADOW_COLORS) {
            return colorTextures[index - 2];
        }
        return 0;
    }

    static boolean supportsHardwareSamplers() {
        org.lwjgl.opengl.ContextCapabilities caps = GLContext.getCapabilities();
        return caps.OpenGL33 || caps.GL_ARB_sampler_objects;
    }

    static void bindHardwareSampler(PackPrograms.SamplerBinding binding, ShadowSettings settings) {
        int unit = binding.unit;
        boolean compare = binding.index != 0;
        boolean linear = binding.kind == PackPrograms.SamplerKind.SHADOW_DEPTH1
                ? settings.hardwareFiltering1 : settings.hardwareFiltering;
        if (!supportsHardwareSamplers()) {
            return;
        }
        int slot = linear ? 1 : 0;
        int compareSampler = compareSamplers[slot];
        int rawSampler = rawSamplers[slot];
        if (compareSampler == 0) {
            boolean gl33 = GLContext.getCapabilities().OpenGL33;
            compareSampler = gl33 ? org.lwjgl.opengl.GL33.glGenSamplers()
                    : org.lwjgl.opengl.ARBSamplerObjects.glGenSamplers();
            rawSampler = gl33 ? org.lwjgl.opengl.GL33.glGenSamplers()
                    : org.lwjgl.opengl.ARBSamplerObjects.glGenSamplers();
            compareSamplers[slot] = compareSampler;
            rawSamplers[slot] = rawSampler;
            int filter = linear ? GL11.GL_LINEAR : GL11.GL_NEAREST;
            if (gl33) {
                org.lwjgl.opengl.GL33.glSamplerParameteri(compareSampler, GL11.GL_TEXTURE_MIN_FILTER, filter);
                org.lwjgl.opengl.GL33.glSamplerParameteri(compareSampler, GL11.GL_TEXTURE_MAG_FILTER, filter);
                org.lwjgl.opengl.GL33.glSamplerParameteri(compareSampler, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
                org.lwjgl.opengl.GL33.glSamplerParameteri(compareSampler, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
                org.lwjgl.opengl.GL33.glSamplerParameteri(compareSampler, GL14.GL_TEXTURE_COMPARE_MODE, GL14.GL_COMPARE_R_TO_TEXTURE);
                org.lwjgl.opengl.GL33.glSamplerParameteri(compareSampler, GL14.GL_TEXTURE_COMPARE_FUNC, GL11.GL_LEQUAL);
                org.lwjgl.opengl.GL33.glSamplerParameteri(rawSampler, GL11.GL_TEXTURE_MIN_FILTER, filter);
                org.lwjgl.opengl.GL33.glSamplerParameteri(rawSampler, GL11.GL_TEXTURE_MAG_FILTER, filter);
                org.lwjgl.opengl.GL33.glSamplerParameteri(rawSampler, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
                org.lwjgl.opengl.GL33.glSamplerParameteri(rawSampler, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
                org.lwjgl.opengl.GL33.glSamplerParameteri(rawSampler, GL14.GL_TEXTURE_COMPARE_MODE, GL11.GL_NONE);
            } else {
                org.lwjgl.opengl.ARBSamplerObjects.glSamplerParameteri(compareSampler, GL11.GL_TEXTURE_MIN_FILTER, filter);
                org.lwjgl.opengl.ARBSamplerObjects.glSamplerParameteri(compareSampler, GL11.GL_TEXTURE_MAG_FILTER, filter);
                org.lwjgl.opengl.ARBSamplerObjects.glSamplerParameteri(compareSampler, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
                org.lwjgl.opengl.ARBSamplerObjects.glSamplerParameteri(compareSampler, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
                org.lwjgl.opengl.ARBSamplerObjects.glSamplerParameteri(compareSampler, GL14.GL_TEXTURE_COMPARE_MODE, GL14.GL_COMPARE_R_TO_TEXTURE);
                org.lwjgl.opengl.ARBSamplerObjects.glSamplerParameteri(compareSampler, GL14.GL_TEXTURE_COMPARE_FUNC, GL11.GL_LEQUAL);
                org.lwjgl.opengl.ARBSamplerObjects.glSamplerParameteri(rawSampler, GL11.GL_TEXTURE_MIN_FILTER, filter);
                org.lwjgl.opengl.ARBSamplerObjects.glSamplerParameteri(rawSampler, GL11.GL_TEXTURE_MAG_FILTER, filter);
                org.lwjgl.opengl.ARBSamplerObjects.glSamplerParameteri(rawSampler, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
                org.lwjgl.opengl.ARBSamplerObjects.glSamplerParameteri(rawSampler, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
                org.lwjgl.opengl.ARBSamplerObjects.glSamplerParameteri(rawSampler, GL14.GL_TEXTURE_COMPARE_MODE, GL11.GL_NONE);
            }
        }
        int sampler = compare ? compareSampler : rawSampler;
        if (GLContext.getCapabilities().OpenGL33) {
            org.lwjgl.opengl.GL33.glBindSampler(unit, sampler);
        } else {
            org.lwjgl.opengl.ARBSamplerObjects.glBindSampler(unit, sampler);
        }
    }

    static void unbindHardwareSampler(int unit) {
        if (!supportsHardwareSamplers() || (compareSamplers[0] == 0 && compareSamplers[1] == 0)) {
            return;
        }
        if (GLContext.getCapabilities().OpenGL33) {
            org.lwjgl.opengl.GL33.glBindSampler(unit, 0);
        } else {
            org.lwjgl.opengl.ARBSamplerObjects.glBindSampler(unit, 0);
        }
    }

    static boolean setDepthCompareMode(int index, boolean compare) {
        int handle = index == 0 ? depthTexture : opaqueDepth;
        if (handle == 0) {
            return true;
        }
        int previous = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, handle);
        boolean previousCompare = GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D, GL14.GL_TEXTURE_COMPARE_MODE) != GL11.GL_NONE;
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL14.GL_TEXTURE_COMPARE_MODE,
                compare ? GL14.GL_COMPARE_R_TO_TEXTURE : GL11.GL_NONE);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, previous);
        return previousCompare;
    }

    static void uploadMatrices(int program) {
        int loc = GL20.glGetUniformLocation(program, "shadowProjection");
        if (loc >= 0) GL20.glUniformMatrix4(loc, false, PROJECTION);
        loc = GL20.glGetUniformLocation(program, "shadowModelView");
        if (loc >= 0) GL20.glUniformMatrix4(loc, false, MODEL_VIEW);
        loc = GL20.glGetUniformLocation(program, "shadowProjectionInverse");
        if (loc >= 0) GL20.glUniformMatrix4(loc, false, PROJECTION_INVERSE);
        loc = GL20.glGetUniformLocation(program, "shadowModelViewInverse");
        if (loc >= 0) GL20.glUniformMatrix4(loc, false, MODEL_VIEW_INVERSE);
    }

    static boolean render(Minecraft client, float partialTicks, PackPrograms programs) {
        int shadow = programs == null ? 0 : programs.shadow;
        if (shadow == 0 && (!ENABLED || disabled)) {
            return true;
        }
        try {
            requireBridge();
        } catch (IllegalStateException e) {
            disable(e);
            return shadow == 0;
        }

        Entity camera = client.getRenderViewEntity();
        double x = camera.lastTickPosX + (camera.posX - camera.lastTickPosX) * partialTicks;
        double y = camera.lastTickPosY + (camera.posY - camera.lastTickPosY) * partialTicks;
        double z = camera.lastTickPosZ + (camera.posZ - camera.lastTickPosZ) * partialTicks;
        ShadowSettings settings = shadow == 0 ? ShadowSettings.DEFAULT : programs.shadowSettings;
        float radius = settings.distance;
        LightVolume volume = new LightVolume(radius);
        volume.setPosition(x, y, z);

        int previousRead = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int previousDraw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int previousProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        int previousMatrixMode = GL11.glGetInteger(GL11.GL_MATRIX_MODE);
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_DEPTH_BUFFER_BIT | GL11.GL_COLOR_BUFFER_BIT
                | GL11.GL_VIEWPORT_BIT | GL11.GL_TEXTURE_BIT | GL11.GL_CURRENT_BIT);
        GL11.glPushClientAttrib(GL11.GL_CLIENT_VERTEX_ARRAY_BIT);
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPushMatrix();
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glPushMatrix();
        boolean lightmapEnabled = false;
        long shadowStart = WorldPostProcess.isTraceEnabled() ? System.nanoTime() : 0L;
        try {
            boolean snapshotOpaque = shadow != 0 && programs.opaqueShadow;
            int colorCount = shadow == 0 ? 0 : programs.shadowColorCount;
            bindTarget(settings.resolution, settings.hardwareFiltering, snapshotOpaque, colorCount, settings);
            GL11.glViewport(0, 0, settings.resolution, settings.resolution);
            GL11.glDisable(GL11.GL_SCISSOR_TEST);
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glDisable(GL11.GL_BLEND);
            GL11.glEnable(GL11.GL_DEPTH_TEST);
            GL11.glDepthMask(true);
            GL11.glDepthFunc(GL11.GL_LESS);
            GL11.glClearDepth(1.0);
            GL11.glClear(GL11.GL_DEPTH_BUFFER_BIT);
            if (colorCount > 0) {
                GL11.glColorMask(true, true, true, true);
                for (int i = 0; i < colorCount; i++) {
                    if (settings.shadowColorClear[i]) {
                        int intKind = ColorTargets.integerKind(colorFormats[i]);
                        float[] cc = settings.shadowColorClearColor[i];
                        if (intKind == 0) {
                            CLEAR_COLOR.clear();
                            CLEAR_COLOR.put(cc).flip();
                            GL30.glClearBuffer(GL11.GL_COLOR, i, CLEAR_COLOR);
                        } else {
                            java.nio.IntBuffer ic = BufferUtils.createIntBuffer(4);
                            ic.put((int) cc[0]).put((int) cc[1]).put((int) cc[2]).put((int) cc[3]).flip();
                            if (intKind == 1) {
                                GL30.glClearBuffer(GL11.GL_COLOR, i, ic);
                            } else {
                                GL30.glClearBufferu(GL11.GL_COLOR, i, ic);
                            }
                        }
                    }
                }
            }

            GL11.glMatrixMode(GL11.GL_PROJECTION);
            GL11.glLoadIdentity();
            GL11.glOrtho(-radius, radius, -radius, radius, -2 * radius, 2 * radius);
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glLoadIdentity();
            if (shadow == 0) {
                GL11.glRotatef(60.0f, 1.0f, 0.0f, 0.0f);
            } else {
                GL11.glRotatef(lightRotation(client.world.getCelestialAngle(partialTicks)), 1.0f, 0.0f, 0.0f);
                GL11.glRotatef(-settings.sunPathRotation, 0.0f, 0.0f, 1.0f);
                GL11.glRotatef(90.0f, 0.0f, 1.0f, 0.0f);
                if (settings.intervalSize > 0.0f) {
                    float snap = settings.intervalSize;
                    float sx = (float) (x - Math.floor(x / snap) * snap);
                    float sy = (float) (y - Math.floor(y / snap) * snap);
                    float sz = (float) (z - Math.floor(z / snap) * snap);
                    GL11.glTranslatef(sx, sy, sz);
                }
                CameraUniforms.captureMatrix(GL11.GL_PROJECTION_MATRIX, PROJECTION, PROJECTION_INVERSE, MATRIX, INVERSE);
                CameraUniforms.captureMatrix(GL11.GL_MODELVIEW_MATRIX, MODEL_VIEW, MODEL_VIEW_INVERSE, MATRIX, INVERSE);
                client.entityRenderer.enableLightmap();
                lightmapEnabled = true;
                GL13.glActiveTexture(GL13.GL_TEXTURE0);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, client.getTextureMapBlocks().getGlTextureId());
            }
            GL20.glUseProgram(shadow);
            if (shadow != 0) {
                if (programs.shadowCamera.used) {
                    programs.camera.upload(programs.shadowCamera);
                }
                uploadMatrices(shadow);
                int beLoc = GL20.glGetUniformLocation(shadow, "blockEntityId");
                if (beLoc >= 0) {
                    GL20.glUniform1i(beLoc, -1);
                }
                int entLoc = GL20.glGetUniformLocation(shadow, "entityId");
                if (entLoc >= 0) {
                    GL20.glUniform1i(entLoc, -1);
                }
                programs.bindShadowAuxSamplers(client);
            }

            int query = verified ? 0 : GL15.glGenQueries();
            int sections = 0;
            if (query != 0) {
                GL15.glBeginQuery(GL15.GL_SAMPLES_PASSED, query);
            }
            renderingShadow = true;
            try {
                if (shadow == 0 || programs.shadowTerrain) {
                    sections = (Integer) bridge.invoke(null, BlockRenderLayer.SOLID, volume, x, y, z);
                    if (shadow != 0) {
                        GL11.glEnable(GL11.GL_ALPHA_TEST);
                        GL11.glAlphaFunc(GL11.GL_GREATER, 0.1f);
                        sections += (Integer) bridge.invoke(null, BlockRenderLayer.CUTOUT_MIPPED, volume, x, y, z);
                        sections += (Integer) bridge.invoke(null, BlockRenderLayer.CUTOUT, volume, x, y, z);
                        GL11.glDisable(GL11.GL_ALPHA_TEST);
                    }
                }
                if (shadow != 0) {
                    if (programs.shadowEntities || programs.shadowPlayer) {
                        renderShadowEntities(client, partialTicks, programs, volume, shadow, x, y, z);
                    }
                    if (programs.shadowBlockEntities) {
                        renderShadowBlockEntities(client, partialTicks, programs, volume, shadow, x, y, z);
                    }
                    if (snapshotOpaque) {
                        snapshotOpaqueDepth(settings.resolution);
                    }
                    if (programs.shadowTerrain && programs.shadowTranslucent) {
                        // Entities/block entities bind their own textures and mutate blend/cull/depthMask;
                        // restore block atlas and clean shadow terrain state before translucent casters.
                        GL13.glActiveTexture(GL13.GL_TEXTURE0);
                        GL11.glBindTexture(GL11.GL_TEXTURE_2D, client.getTextureMapBlocks().getGlTextureId());
                        GL11.glDepthMask(true);
                        GL11.glDisable(GL11.GL_CULL_FACE);
                        GL11.glDisable(GL11.GL_BLEND);
                        sections += (Integer) bridge.invoke(null, BlockRenderLayer.TRANSLUCENT, volume, x, y, z);
                    }
                }
            } finally {
                renderingShadow = false;
                if (query != 0) {
                    GL15.glEndQuery(GL15.GL_SAMPLES_PASSED);
                    int samples = GL15.glGetQueryObjecti(query, GL15.GL_QUERY_RESULT);
                    GL15.glDeleteQueries(query);
                    if (samples > 0) {
                        verified = true;
                        LogManager.getLogger("Koris").info("Koris shadow target received {} depth samples", samples);
                    }
                }
            }
            if (query != 0 && verified) {
                LogManager.getLogger("Koris").info("Koris light camera drew {} terrain sections", sections);
            }
            if (shadow != 0 && WorldPostProcess.isTraceEnabled()) {
                WorldPostProcess.recordTraceEvent(PassPlan.Phase.SHADOW, "shadow", "shadow",
                        System.nanoTime() - shadowStart);
            }
            if (shadow != 0 && (!programs.shadowComp.isEmpty() || !programs.shadowCompCompute.isEmpty())) {
                renderShadowComp(client, settings.resolution, programs);
            }
            return true;
        } catch (ReflectiveOperationException | IllegalStateException e) {
            disable(e);
            return shadow == 0;
        } finally {
            if (lightmapEnabled) {
                client.entityRenderer.disableLightmap();
            }
            GL20.glUseProgram(previousProgram);
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glPopMatrix();
            GL11.glMatrixMode(GL11.GL_PROJECTION);
            GL11.glPopMatrix();
            GL11.glMatrixMode(previousMatrixMode);
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, previousRead);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, previousDraw);
            GL11.glPopClientAttrib();
            GL11.glPopAttrib();
        }
    }

    private static void renderShadowEntities(Minecraft client, float partialTicks, PackPrograms programs,
                                             LightVolume volume, int shadow, double camX, double camY, double camZ) {
        if (client.world == null) {
            return;
        }
        int entLoc = GL20.glGetUniformLocation(shadow, "entityId");
        Entity viewEntity = client.getRenderViewEntity();
        net.minecraft.client.renderer.entity.RenderManager rm = client.getRenderManager();
        double prevPosX = rm.viewerPosX;
        double prevPosY = rm.viewerPosY;
        double prevPosZ = rm.viewerPosZ;
        rm.setRenderPosition(camX, camY, camZ);
        try {
            for (Entity entity : client.world.loadedEntityList) {
                if (entity == null) {
                    continue;
                }
                boolean isPlayer = entity == viewEntity;
                if (isPlayer && !programs.shadowPlayer) {
                    continue;
                }
                if (!isPlayer && !programs.shadowEntities) {
                    continue;
                }
                if (!volume.isBoundingBoxInFrustum(entity.getRenderBoundingBox())) {
                    continue;
                }
                if (entLoc >= 0) {
                    int id = programs.entityAliases == null ? -1 : programs.entityAliases.resolve(entity);
                    GL20.glUniform1i(entLoc, id);
                }
                try {
                    rm.renderEntityStatic(entity, partialTicks, false);
                } catch (RuntimeException ignored) {
                }
                GL20.glUseProgram(shadow);
            }
        } finally {
            if (entLoc >= 0) {
                GL20.glUniform1i(entLoc, -1);
            }
            rm.setRenderPosition(prevPosX, prevPosY, prevPosZ);
        }
    }

    private static void renderShadowBlockEntities(Minecraft client, float partialTicks, PackPrograms programs,
                                                  LightVolume volume, int shadow, double camX, double camY, double camZ) {
        if (client.world == null) {
            return;
        }
        int beLoc = GL20.glGetUniformLocation(shadow, "blockEntityId");
        net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher dispatcher =
                net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher.instance;
        double prevX = dispatcher.entityX;
        double prevY = dispatcher.entityY;
        double prevZ = dispatcher.entityZ;
        dispatcher.entityX = camX;
        dispatcher.entityY = camY;
        dispatcher.entityZ = camZ;
        try {
            for (net.minecraft.tileentity.TileEntity te : client.world.loadedTileEntityList) {
                if (te == null || !te.hasWorld()) {
                    continue;
                }
                net.minecraft.util.math.BlockPos pos = te.getPos();
                AxisAlignedBB box = new AxisAlignedBB(pos.getX(), pos.getY(), pos.getZ(),
                        pos.getX() + 1, pos.getY() + 1, pos.getZ() + 1);
                if (!volume.isBoundingBoxInFrustum(box)) {
                    continue;
                }
                if (beLoc >= 0 && programs.blockAliases != null) {
                    net.minecraft.block.state.IBlockState state = client.world.getBlockState(pos);
                    Integer alias = programs.blockAliases.get(state);
                    GL20.glUniform1i(beLoc, alias != null ? alias.intValue() : -1);
                }
                try {
                    dispatcher.render(te, partialTicks, -1);
                } catch (RuntimeException ignored) {
                }
                GL20.glUseProgram(shadow);
            }
        } finally {
            if (beLoc >= 0) {
                GL20.glUniform1i(beLoc, -1);
            }
            dispatcher.entityX = prevX;
            dispatcher.entityY = prevY;
            dispatcher.entityZ = prevZ;
        }
    }

    static float lightRotation(float sunAngle) {
        return 90.0f - sunAngle * 360.0f
                + (WorldUniforms.shaderSunAngle(sunAngle) <= 0.5f ? 0 : 180.0f);
    }

    private static void bindTarget(int size, boolean linear, boolean snapshotOpaque, int colorCount, ShadowSettings settings) {
        if (framebuffer == 0 || targetSize != size || targetLinear != linear) {
            shutdown();
            framebuffer = GL30.glGenFramebuffers();
            depthTexture = allocateDepth(framebuffer, size, linear);
            targetSize = size;
            targetLinear = linear;
            LogManager.getLogger("Koris").info("Koris shadow depth target {}x{}", size, size);
        }
        if (opaqueFramebuffer != 0 && opaqueLinear != settings.hardwareFiltering1) {
            deleteOpaqueTarget();
        }
        if (snapshotOpaque && opaqueFramebuffer == 0) {
            opaqueFramebuffer = GL30.glGenFramebuffers();
            opaqueDepth = allocateDepth(opaqueFramebuffer, size, settings.hardwareFiltering1);
            opaqueLinear = settings.hardwareFiltering1;
            LogManager.getLogger("Koris").info("Koris opaque shadow depth target {}x{}", size, size);
        } else if (!snapshotOpaque && opaqueFramebuffer != 0) {
            deleteOpaqueTarget();
        }
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
        int clampedCount = Math.min(MAX_SHADOW_COLORS, Math.max(0, colorCount));
        SHADOW_DRAW_BUFFERS.clear();
        for (int i = 0; i < MAX_SHADOW_COLORS; i++) {
            if (i < clampedCount) {
                int fmt = resolveShadowColorFormat(settings, i);
                if (colorTextures[i] == 0 || colorFormats[i] != fmt) {
                    if (colorTextures[i] != 0) GL11.glDeleteTextures(colorTextures[i]);
                    colorTextures[i] = allocateColor(size, fmt);
                    colorFormats[i] = fmt;
                }
                GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0 + i,
                        GL11.GL_TEXTURE_2D, colorTextures[i], 0);
                SHADOW_DRAW_BUFFERS.put(GL30.GL_COLOR_ATTACHMENT0 + i);
            } else if (colorTextures[i] != 0) {
                GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0 + i,
                        GL11.GL_TEXTURE_2D, 0, 0);
                GL11.glDeleteTextures(colorTextures[i]);
                colorTextures[i] = 0;
                colorFormats[i] = 0;
            }
        }
        if (clampedCount > 0) {
            SHADOW_DRAW_BUFFERS.flip();
            GL20.glDrawBuffers(SHADOW_DRAW_BUFFERS);
        } else {
            GL11.glDrawBuffer(GL11.GL_NONE);
        }
        if (GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER) != GL30.GL_FRAMEBUFFER_COMPLETE) {
            throw new IllegalStateException("Incomplete shadow framebuffer");
        }
    }

    private static int resolveShadowColorFormat(ShadowSettings settings, int index) {
        if (settings != null && settings.shadowColorFormat != null && index >= 0 && index < settings.shadowColorFormat.length) {
            int parsed = ColorTargets.parseFormat(settings.shadowColorFormat[index]);
            if (parsed != 0) {
                return parsed;
            }
        }
        return GL11.GL_RGBA8;
    }

    private static int allocateColor(int size, int internalFormat) {
        int texture = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        boolean integer = ColorTargets.integerKind(internalFormat) != 0;
        int filter = integer ? GL11.GL_NEAREST : GL11.GL_LINEAR;
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, filter);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, filter);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, internalFormat, size, size, 0,
                ColorTargets.pixelFormat(internalFormat), ColorTargets.pixelType(internalFormat), (ByteBuffer) null);
        return texture;
    }

    private static int allocateDepth(int target, int size, boolean linear) {
        int texture = GL11.glGenTextures();
        int filter = linear ? GL11.GL_LINEAR : GL11.GL_NEAREST;
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, filter);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, filter);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL14.GL_TEXTURE_COMPARE_MODE, GL14.GL_COMPARE_R_TO_TEXTURE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL14.GL_TEXTURE_COMPARE_FUNC, GL11.GL_LEQUAL);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL14.GL_DEPTH_COMPONENT24, size, size, 0,
                GL11.GL_DEPTH_COMPONENT, GL11.GL_UNSIGNED_INT, (ByteBuffer) null);
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, target);
        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT,
                GL11.GL_TEXTURE_2D, texture, 0);
        GL11.glDrawBuffer(GL11.GL_NONE);
        GL11.glReadBuffer(GL11.GL_NONE);
        if (GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER) != GL30.GL_FRAMEBUFFER_COMPLETE) {
            GL11.glDeleteTextures(texture);
            throw new IllegalStateException("Incomplete shadow depth framebuffer");
        }
        return texture;
    }

    private static void snapshotOpaqueDepth(int size) {
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, opaqueFramebuffer);
        GL30.glBlitFramebuffer(0, 0, size, size, 0, 0, size, size,
                GL11.GL_DEPTH_BUFFER_BIT, GL11.GL_NEAREST);
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, framebuffer);
    }

    private static void deleteOpaqueTarget() {
        GL30.glDeleteFramebuffers(opaqueFramebuffer);
        GL11.glDeleteTextures(opaqueDepth);
        opaqueFramebuffer = 0;
        opaqueDepth = 0;
    }

    private static void disable(Throwable failure) {
        disabled = true;
        shutdown();
        LogManager.getLogger("Koris").warn("Koris shadow diagnostic disabled", failure);
    }

    private static void renderShadowComp(Minecraft client, int size, PackPrograms programs) {
        if (shadowCompFramebuffer == 0) {
            shadowCompFramebuffer = GL30.glGenFramebuffers();
        }
        for (int i = 0; i < MAX_SHADOW_COLORS; i++) {
            int fmt = resolveShadowColorFormat(programs.shadowSettings, i);
            if (colorTextures[i] != 0 && (colorBack[i] == 0 || colorBackFormats[i] != fmt)) {
                if (colorBack[i] != 0) GL11.glDeleteTextures(colorBack[i]);
                colorBack[i] = allocateColor(size, fmt);
                colorBackFormats[i] = fmt;
            }
        }
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glDisable(GL11.GL_ALPHA_TEST);
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glViewport(0, 0, size, size);
        GL11.glColorMask(true, true, true, true);
        int cursor = 0;
        for (PackPrograms.ScreenPass pass : programs.shadowComp) {
            cursor = ComputePass.dispatchThrough(programs.shadowCompCompute, cursor, pass.arrayIndex,
                    client, programs, size, size, 0, 0);
            long passStart = WorldPostProcess.isTraceEnabled() ? System.nanoTime() : 0L;
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, shadowCompFramebuffer);
            SHADOW_COMP_BUFFERS.clear();
            int wroteMask = 0;
            for (int i = 0; i < pass.outputs.length; i++) {
                int target = pass.outputs[i];
                if (target < 0 || target >= MAX_SHADOW_COLORS) {
                    continue;
                }
                int fmt = resolveShadowColorFormat(programs.shadowSettings, target);
                if (colorTextures[target] == 0 || colorFormats[target] != fmt) {
                    if (colorTextures[target] != 0) GL11.glDeleteTextures(colorTextures[target]);
                    colorTextures[target] = allocateColor(size, fmt);
                    colorFormats[target] = fmt;
                }
                if (colorBack[target] == 0 || colorBackFormats[target] != fmt) {
                    if (colorBack[target] != 0) GL11.glDeleteTextures(colorBack[target]);
                    colorBack[target] = allocateColor(size, fmt);
                    colorBackFormats[target] = fmt;
                }
                wroteMask |= 1 << target;
                GL30.glFramebufferTexture2D(GL30.GL_DRAW_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0 + i,
                        GL11.GL_TEXTURE_2D, colorBack[target], 0);
                SHADOW_COMP_BUFFERS.put(GL30.GL_COLOR_ATTACHMENT0 + i);
            }
            SHADOW_COMP_BUFFERS.flip();
            GL20.glDrawBuffers(SHADOW_COMP_BUFFERS);
            if (GL30.glCheckFramebufferStatus(GL30.GL_DRAW_FRAMEBUFFER) != GL30.GL_FRAMEBUFFER_COMPLETE) {
                throw new IllegalStateException("Incomplete shadow composite framebuffer");
            }
            GL20.glUseProgram(pass.handle);
            boolean raw0 = pass.samplers.shadowTex0Raw;
            boolean raw1 = pass.samplers.shadowTex1Raw;
            boolean hwSamplers = supportsHardwareSamplers();
            boolean previousCompare0 = true;
            boolean previousCompare1 = true;
            try {
                if (!hwSamplers) {
                    if (pass.samplers.needsShadowTex0) previousCompare0 = setDepthCompareMode(0, !raw0);
                    if (pass.samplers.needsShadowTex1) previousCompare1 = setDepthCompareMode(1, !raw1);
                }
                GL13.glActiveTexture(GL13.GL_TEXTURE0);
                int color0 = programs.colors != null && programs.colors.read(0, false) != 0
                        ? programs.colors.read(0, false)
                        : (client != null && client.getFramebuffer() != null ? client.getFramebuffer().framebufferTexture : 0);
                if (color0 != 0) {
                    GL11.glBindTexture(GL11.GL_TEXTURE_2D, color0);
                }
                for (PackPrograms.SamplerBinding b : pass.samplers.bindings) {
                    GL13.glActiveTexture(GL13.GL_TEXTURE0 + b.unit);
                    GL11.glBindTexture(b.glTarget(), programs.resolveSamplerHandle(b, client, 0, 0));
                    if (hwSamplers && (b.kind == PackPrograms.SamplerKind.SHADOW_DEPTH0 || b.kind == PackPrograms.SamplerKind.SHADOW_DEPTH1)) {
                        bindHardwareSampler(b, programs.shadowSettings);
                    }
                }
                GL13.glActiveTexture(GL13.GL_TEXTURE0);
                if (pass.size >= 0) GL20.glUniform2f(pass.size, size, size);
                if (pass.viewWidth >= 0) GL20.glUniform1f(pass.viewWidth, size);
                if (pass.viewHeight >= 0) GL20.glUniform1f(pass.viewHeight, size);
                if (pass.aspectRatio >= 0) GL20.glUniform1f(pass.aspectRatio, 1.0f);
                uploadMatrices(pass.handle);
                if (pass.camera.used) {
                    programs.camera.upload(pass.camera);
                }
                WorldPostProcess.drawQuad();
            } finally {
                if (hwSamplers) {
                    for (PackPrograms.SamplerBinding b : pass.samplers.bindings) {
                        if (b.kind == PackPrograms.SamplerKind.SHADOW_DEPTH0
                                || b.kind == PackPrograms.SamplerKind.SHADOW_DEPTH1) {
                            unbindHardwareSampler(b.unit);
                        }
                    }
                } else {
                    if (pass.samplers.needsShadowTex0) setDepthCompareMode(0, previousCompare0);
                    if (pass.samplers.needsShadowTex1) setDepthCompareMode(1, previousCompare1);
                }
                for (int i = 0; i < pass.outputs.length; i++) {
                    GL30.glFramebufferTexture2D(GL30.GL_DRAW_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0 + i,
                            GL11.GL_TEXTURE_2D, 0, 0);
                }
            }
            for (int t = 0; t < MAX_SHADOW_COLORS; t++) {
                if ((wroteMask & (1 << t)) != 0) {
                    int tmp = colorTextures[t];
                    colorTextures[t] = colorBack[t];
                    colorBack[t] = tmp;
                }
            }
            if (WorldPostProcess.isTraceEnabled()) {
                WorldPostProcess.recordTraceEvent(PassPlan.Phase.SHADOWCOMP, pass.name, pass.name,
                        System.nanoTime() - passStart);
            }
        }
        ComputePass.dispatchThrough(programs.shadowCompCompute, cursor, Integer.MAX_VALUE,
                client, programs, size, size, 0, 0);
    }

    public static void shutdown() {
        for (int slot = 0; slot < compareSamplers.length; slot++) {
            int compareSampler = compareSamplers[slot];
            int rawSampler = rawSamplers[slot];
            if (compareSampler == 0) continue;
            if (GLContext.getCapabilities().OpenGL33) {
                org.lwjgl.opengl.GL33.glDeleteSamplers(compareSampler);
                org.lwjgl.opengl.GL33.glDeleteSamplers(rawSampler);
            } else if (GLContext.getCapabilities().GL_ARB_sampler_objects) {
                org.lwjgl.opengl.ARBSamplerObjects.glDeleteSamplers(compareSampler);
                org.lwjgl.opengl.ARBSamplerObjects.glDeleteSamplers(rawSampler);
            }
            compareSamplers[slot] = 0;
            rawSamplers[slot] = 0;
        }
        if (shadowCompFramebuffer != 0) {
            GL30.glDeleteFramebuffers(shadowCompFramebuffer);
            shadowCompFramebuffer = 0;
        }
        for (int i = 0; i < MAX_SHADOW_COLORS; i++) {
            if (colorBack[i] != 0) {
                GL11.glDeleteTextures(colorBack[i]);
                colorBack[i] = 0;
            }
            colorBackFormats[i] = 0;
            if (colorTextures[i] != 0) {
                GL11.glDeleteTextures(colorTextures[i]);
                colorTextures[i] = 0;
            }
            colorFormats[i] = 0;
        }
        if (opaqueFramebuffer != 0) {
            deleteOpaqueTarget();
        }
        if (framebuffer != 0) {
            GL30.glDeleteFramebuffers(framebuffer);
            framebuffer = 0;
        }
        if (depthTexture != 0) {
            GL11.glDeleteTextures(depthTexture);
            depthTexture = 0;
        }
    }

    private static final class LightVolume implements ICamera {
        private final float extent;
        private AxisAlignedBB bounds;

        LightVolume(float radius) {
            this.extent = 3 * radius;
        }

        @Override
        public boolean isBoundingBoxInFrustum(AxisAlignedBB box) {
            return bounds.intersects(box);
        }

        @Override
        public void setPosition(double x, double y, double z) {
            bounds = new AxisAlignedBB(x - extent, y - extent, z - extent, x + extent, y + extent, z + extent);
        }
    }
}

package dev.froyln.koris.render;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL42;
import org.lwjgl.opengl.GL43;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class ComputePass {
    private static final Pattern WORK_GROUPS = Pattern.compile(
            "\\bconst\\s+ivec3\\s+workGroups\\s*=\\s*ivec3\\s*\\(\\s*(\\d+)\\s*,\\s*(\\d+)\\s*,\\s*(\\d+)\\s*\\)\\s*;");
    private static final Pattern WORK_GROUPS_RENDER = Pattern.compile(
            "\\bconst\\s+vec2\\s+workGroupsRender\\s*=\\s*vec2\\s*\\(\\s*([0-9.eE+-]+)f?\\s*,\\s*([0-9.eE+-]+)f?\\s*\\)\\s*;");
    private static final Pattern LOCAL_SIZE_X = Pattern.compile("\\blocal_size_x\\s*=\\s*(\\d+)");
    private static final Pattern LOCAL_SIZE_Y = Pattern.compile("\\blocal_size_y\\s*=\\s*(\\d+)");
    private static final Pattern LOCAL_SIZE_Z = Pattern.compile("\\blocal_size_z\\s*=\\s*(\\d+)");

    private static final int DEFAULT_BARRIER_BITS =
            GL42.GL_SHADER_IMAGE_ACCESS_BARRIER_BIT
            | GL42.GL_TEXTURE_FETCH_BARRIER_BIT
            | GL43.GL_SHADER_STORAGE_BARRIER_BIT
            | GL42.GL_COMMAND_BARRIER_BIT
            | GL42.GL_FRAMEBUFFER_BARRIER_BIT;

    final String name;
    final int handle;
    final PackPrograms.SamplerList samplers;
    final CameraUniforms.Bindings camera;
    final int viewWidthLoc;
    final int viewHeightLoc;
    final int aspectRatioLoc;
    final boolean hasFixedWorkGroups;
    final int fixedX;
    final int fixedY;
    final int fixedZ;
    final float relScaleX;
    final float relScaleY;
    final int localX;
    final int localY;
    final int localZ;
    final int indirectSsbo;
    final long indirectOffset;

    ComputePass(String name, int handle, String preprocessedSource, String stageGroup,
                Map<String, String> cpuTypes, Map<String, PackPrograms.TextureRef> stageTextures,
                int indirectSsbo, long indirectOffset) {
        this.name = name;
        this.handle = handle;
        this.samplers = PackPrograms.configureProgramSamplers(handle, stageGroup, false, stageTextures);
        this.camera = new CameraUniforms.Bindings(handle, cpuTypes);
        this.viewWidthLoc = GL20.glGetUniformLocation(handle, "viewWidth");
        this.viewHeightLoc = GL20.glGetUniformLocation(handle, "viewHeight");
        this.aspectRatioLoc = GL20.glGetUniformLocation(handle, "aspectRatio");
        this.indirectSsbo = indirectSsbo;
        this.indirectOffset = indirectOffset;

        String code = preprocessedSource.replaceAll("(?s)/\\*.*?\\*/|//[^\\r\\n]*", " ");
        Matcher lx = LOCAL_SIZE_X.matcher(code);
        Matcher ly = LOCAL_SIZE_Y.matcher(code);
        Matcher lz = LOCAL_SIZE_Z.matcher(code);
        this.localX = lx.find() ? Math.max(1, Integer.parseInt(lx.group(1))) : 1;
        this.localY = ly.find() ? Math.max(1, Integer.parseInt(ly.group(1))) : 1;
        this.localZ = lz.find() ? Math.max(1, Integer.parseInt(lz.group(1))) : 1;

        Matcher wg = WORK_GROUPS.matcher(code);
        if (wg.find()) {
            this.hasFixedWorkGroups = true;
            this.fixedX = Math.max(1, Integer.parseInt(wg.group(1)));
            this.fixedY = Math.max(1, Integer.parseInt(wg.group(2)));
            this.fixedZ = Math.max(1, Integer.parseInt(wg.group(3)));
            this.relScaleX = 1.0f;
            this.relScaleY = 1.0f;
        } else {
            this.hasFixedWorkGroups = false;
            this.fixedX = 1;
            this.fixedY = 1;
            this.fixedZ = 1;
            Matcher wgr = WORK_GROUPS_RENDER.matcher(code);
            if (wgr.find()) {
                this.relScaleX = Math.max(1e-4f, Float.parseFloat(wgr.group(1)));
                this.relScaleY = Math.max(1e-4f, Float.parseFloat(wgr.group(2)));
            } else {
                this.relScaleX = 1.0f;
                this.relScaleY = 1.0f;
            }
        }
    }

    static int ceilDiv(int value, int divisor) {
        return Math.max(1, (value + divisor - 1) / divisor);
    }

    void dispatch(net.minecraft.client.Minecraft client, PackPrograms programs,
                  int viewW, int viewH, int sceneDepth, int opaqueDepth) {
        if (programs.images != null) {
            programs.images.ensureAllocated(viewW, viewH);
            programs.images.bindAll();
        }
        if (programs.ssbos != null) {
            programs.ssbos.ensureAllocated(viewW, viewH);
            programs.ssbos.bindAll();
        }
        int prevProg = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        int prevActiveTex = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        int prevTex0 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        java.util.List<PackPrograms.SamplerBinding> bindings = samplers.bindings;
        int[] savedTextures = new int[bindings.size()];
        boolean hwSamplers = ShadowDepthPass.supportsHardwareSamplers();
        boolean prevCmp0 = true;
        boolean prevCmp1 = true;
        GL20.glUseProgram(handle);
        try {
            // Bind colortex0/gcolor on unit 0 (configureProgramSamplers assigns it to unit 0 without a binding entry).
            int color0 = programs.colors != null && programs.colors.texture(0) != 0
                    ? programs.colors.texture(0)
                    : (client != null && client.getFramebuffer() != null ? client.getFramebuffer().framebufferTexture : 0);
            if (color0 != 0) {
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, color0);
            }
            if (!hwSamplers) {
                if (samplers.needsShadowTex0) prevCmp0 = ShadowDepthPass.setDepthCompareMode(0, !samplers.shadowTex0Raw);
                if (samplers.needsShadowTex1) prevCmp1 = ShadowDepthPass.setDepthCompareMode(1, !samplers.shadowTex1Raw);
            }
            for (int i = 0; i < bindings.size(); i++) {
                PackPrograms.SamplerBinding b = bindings.get(i);
                GL13.glActiveTexture(GL13.GL_TEXTURE0 + b.unit);
                savedTextures[i] = GL11.glGetInteger(b.glBindingQuery());
                GL11.glBindTexture(b.glTarget(), programs.resolveSamplerHandle(b, client, sceneDepth, opaqueDepth));
                if (hwSamplers) {
                    if (b.kind == PackPrograms.SamplerKind.SHADOWTEX0 || b.kind == PackPrograms.SamplerKind.SHADOWTEX1) {
                        ShadowDepthPass.bindHardwareSampler(b.unit, false, programs.shadowSettings.hardwareFiltering);
                    } else if (b.kind == PackPrograms.SamplerKind.SHADOWTEX0_HW || b.kind == PackPrograms.SamplerKind.SHADOWTEX1_HW) {
                        ShadowDepthPass.bindHardwareSampler(b.unit, true, programs.shadowSettings.hardwareFiltering);
                    }
                }
            }
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            if (viewWidthLoc >= 0) GL20.glUniform1f(viewWidthLoc, viewW);
            if (viewHeightLoc >= 0) GL20.glUniform1f(viewHeightLoc, viewH);
            if (aspectRatioLoc >= 0) GL20.glUniform1f(aspectRatioLoc, viewH > 0 ? (float) viewW / viewH : 1.0f);
            if (programs.shadow != 0) {
                ShadowDepthPass.uploadMatrices(handle);
            }
            if (camera.used && programs.camera != null) {
                programs.camera.upload(camera);
            }
            if (indirectSsbo >= 0 && programs.ssbos != null) {
                int bufHandle = programs.ssbos.handleFor(indirectSsbo);
                if (bufHandle != 0) {
                    GL15.glBindBuffer(GL43.GL_DISPATCH_INDIRECT_BUFFER, bufHandle);
                    GL43.glDispatchComputeIndirect(indirectOffset);
                    GL15.glBindBuffer(GL43.GL_DISPATCH_INDIRECT_BUFFER, 0);
                }
            } else if (hasFixedWorkGroups) {
                GL43.glDispatchCompute(fixedX, fixedY, fixedZ);
            } else {
                int gx = ceilDiv(Math.max(1, (int) Math.ceil(viewW * relScaleX)), localX);
                int gy = ceilDiv(Math.max(1, (int) Math.ceil(viewH * relScaleY)), localY);
                GL43.glDispatchCompute(gx, gy, 1);
            }
            GL42.glMemoryBarrier(DEFAULT_BARRIER_BITS);
        } finally {
            for (int i = 0; i < bindings.size(); i++) {
                PackPrograms.SamplerBinding b = bindings.get(i);
                if (hwSamplers && (b.kind == PackPrograms.SamplerKind.SHADOWTEX0
                        || b.kind == PackPrograms.SamplerKind.SHADOWTEX1
                        || b.kind == PackPrograms.SamplerKind.SHADOWTEX0_HW
                        || b.kind == PackPrograms.SamplerKind.SHADOWTEX1_HW)) {
                    ShadowDepthPass.unbindHardwareSampler(b.unit);
                }
                GL13.glActiveTexture(GL13.GL_TEXTURE0 + b.unit);
                GL11.glBindTexture(b.glTarget(), savedTextures[i]);
            }
            if (!hwSamplers) {
                if (samplers.needsShadowTex0) ShadowDepthPass.setDepthCompareMode(0, prevCmp0);
                if (samplers.needsShadowTex1) ShadowDepthPass.setDepthCompareMode(1, prevCmp1);
            }
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevTex0);
            GL13.glActiveTexture(prevActiveTex);
            GL20.glUseProgram(prevProg);
        }
    }

    void delete() {
        if (handle != 0) {
            GL20.glDeleteProgram(handle);
        }
    }
}

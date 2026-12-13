package dev.froyln.koris.render;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL31;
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
    private static final int DEFAULT_BARRIER_BITS =
            GL42.GL_SHADER_IMAGE_ACCESS_BARRIER_BIT
            | GL42.GL_TEXTURE_FETCH_BARRIER_BIT
            | GL43.GL_SHADER_STORAGE_BARRIER_BIT
            | GL42.GL_COMMAND_BARRIER_BIT
            | GL42.GL_FRAMEBUFFER_BARRIER_BIT;

    final String name;
    final int arrayIndex;
    final PassPlan.Phase phase;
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
    private int commandBuffer;
    private final int maxGroupsX, maxGroupsY;

    ComputePass(String name, int arrayIndex, int handle, String preprocessedSource, String stageGroup,
                Map<String, String> cpuTypes, Map<String, PackPrograms.TextureRef> stageTextures,
                int indirectSsbo, long indirectOffset) {
        this.name = name;
        this.arrayIndex = arrayIndex;
        this.phase = PassPlan.Phase.valueOf(stageGroup.toUpperCase(java.util.Locale.ROOT));
        this.handle = handle;
        this.samplers = PackPrograms.configureProgramSamplers(handle, stageGroup, false, stageTextures);
        this.camera = new CameraUniforms.Bindings(handle, cpuTypes);
        this.viewWidthLoc = GL20.glGetUniformLocation(handle, "viewWidth");
        this.viewHeightLoc = GL20.glGetUniformLocation(handle, "viewHeight");
        this.aspectRatioLoc = GL20.glGetUniformLocation(handle, "aspectRatio");
        this.indirectSsbo = indirectSsbo;
        this.indirectOffset = indirectOffset;

        String code = preprocessedSource.replaceAll("(?s)/\\*.*?\\*/|//[^\\r\\n]*", " ");
        // The linker resolves macros and constant expressions in layout qualifiers.
        java.nio.IntBuffer sizes = org.lwjgl.BufferUtils.createIntBuffer(16);
        GL20.glGetProgram(handle, GL43.GL_COMPUTE_WORK_GROUP_SIZE, sizes);
        this.localX = sizes.get(0);
        this.localY = sizes.get(1);
        this.localZ = sizes.get(2);

        maxGroupsX = org.lwjgl.opengl.GL30.glGetInteger(GL43.GL_MAX_COMPUTE_WORK_GROUP_COUNT, 0);
        maxGroupsY = org.lwjgl.opengl.GL30.glGetInteger(GL43.GL_MAX_COMPUTE_WORK_GROUP_COUNT, 1);
        Matcher wg = WORK_GROUPS.matcher(code);
        if (wg.find()) {
            this.hasFixedWorkGroups = true;
            this.fixedX = Math.max(1, Integer.parseInt(wg.group(1)));
            this.fixedY = Math.max(1, Integer.parseInt(wg.group(2)));
            this.fixedZ = Math.max(1, Integer.parseInt(wg.group(3)));
            if (indirectSsbo < 0) {
                checkGroups(fixedX, maxGroupsX, "X");
                checkGroups(fixedY, maxGroupsY, "Y");
                checkGroups(fixedZ, org.lwjgl.opengl.GL30.glGetInteger(GL43.GL_MAX_COMPUTE_WORK_GROUP_COUNT, 2), "Z");
            }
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

    private void checkGroups(int count, int limit, String axis) {
        if (count > limit) {
            throw new IllegalStateException(name + ".csh dispatch " + axis + "=" + count
                    + " exceeds GL_MAX_COMPUTE_WORK_GROUP_COUNT=" + limit);
        }
    }

    static int ceilDiv(int value, int divisor) {
        return Math.max(1, 1 + (value - 1) / divisor);
    }

    void validateCommand(StorageBuffers buffers) {
        if (indirectSsbo < 0) return;
        long bytes = buffers == null ? 0 : buffers.sizeFor(indirectSsbo);
        if (indirectOffset > bytes - 12L) {
            throw new IllegalStateException(name + ".csh requires 12 bytes at offset " + indirectOffset
                    + " in bufferObject." + indirectSsbo + " (allocated " + bytes + ")");
        }
    }

    // ProgramSet orders compute companions by array index and letter suffix.
    static int dispatchThrough(java.util.List<ComputePass> passes, int cursor, int index,
                               net.minecraft.client.Minecraft client, PackPrograms programs,
                               int width, int height, int sceneDepth, int opaqueDepth) {
        while (cursor < passes.size() && passes.get(cursor).arrayIndex <= index) {
            ComputePass pass = passes.get(cursor++);
            long start = WorldPostProcess.isTraceEnabled() ? System.nanoTime() : 0L;
            pass.dispatch(client, programs, width, height, sceneDepth, opaqueDepth);
            if (WorldPostProcess.isTraceEnabled()) {
                WorldPostProcess.recordTraceEvent(pass.phase, pass.name + ".csh", pass.name, System.nanoTime() - start);
            }
        }
        return cursor;
    }

    void dispatch(net.minecraft.client.Minecraft client, PackPrograms programs,
                  int viewW, int viewH, int sceneDepth, int opaqueDepth) {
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
            int color0 = programs.colors != null && programs.colors.read(0, false) != 0
                    ? programs.colors.read(0, false)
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
                savedTextures[i] = GL11.glGetInteger(WorldPostProcess.textureBindingQuery(b.glTarget()));
                GL11.glBindTexture(b.glTarget(), programs.resolveSamplerHandle(b, client, sceneDepth, opaqueDepth));
                if (hwSamplers && (b.kind == PackPrograms.SamplerKind.SHADOW_DEPTH0 || b.kind == PackPrograms.SamplerKind.SHADOW_DEPTH1)) {
                    ShadowDepthPass.bindHardwareSampler(b, programs.shadowSettings);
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
            if (indirectSsbo >= 0) {
                validateCommand(programs.ssbos);
                // Snapshot the command on the GPU. The dispatch can also write the source SSBO.
                int previous = GL11.glGetInteger(GL43.GL_DISPATCH_INDIRECT_BUFFER_BINDING);
                int previousRead = GL11.glGetInteger(GL31.GL_COPY_READ_BUFFER);
                try {
                    if (commandBuffer == 0) {
                        commandBuffer = GL15.glGenBuffers();
                        GL15.glBindBuffer(GL43.GL_DISPATCH_INDIRECT_BUFFER, commandBuffer);
                        GL15.glBufferData(GL43.GL_DISPATCH_INDIRECT_BUFFER, 12L, GL15.GL_DYNAMIC_COPY);
                    } else {
                        GL15.glBindBuffer(GL43.GL_DISPATCH_INDIRECT_BUFFER, commandBuffer);
                    }
                    GL42.glMemoryBarrier(GL42.GL_BUFFER_UPDATE_BARRIER_BIT);
                    GL15.glBindBuffer(GL31.GL_COPY_READ_BUFFER, programs.ssbos.handleFor(indirectSsbo));
                    GL31.glCopyBufferSubData(GL31.GL_COPY_READ_BUFFER, GL43.GL_DISPATCH_INDIRECT_BUFFER,
                            indirectOffset, 0L, 12L);
                    GL43.glDispatchComputeIndirect(0L);
                } finally {
                    GL15.glBindBuffer(GL31.GL_COPY_READ_BUFFER, previousRead);
                    GL15.glBindBuffer(GL43.GL_DISPATCH_INDIRECT_BUFFER, previous);
                }
            } else if (hasFixedWorkGroups) {
                GL43.glDispatchCompute(fixedX, fixedY, fixedZ);
            } else {
                int gx = ceilDiv(Math.max(1, (int) Math.ceil(viewW * relScaleX)), localX);
                int gy = ceilDiv(Math.max(1, (int) Math.ceil(viewH * relScaleY)), localY);
                checkGroups(gx, maxGroupsX, "X");
                checkGroups(gy, maxGroupsY, "Y");
                GL43.glDispatchCompute(gx, gy, 1);
            }
            GL42.glMemoryBarrier(DEFAULT_BARRIER_BITS);
        } finally {
            for (int i = 0; i < bindings.size(); i++) {
                PackPrograms.SamplerBinding b = bindings.get(i);
                if (hwSamplers && (b.kind == PackPrograms.SamplerKind.SHADOW_DEPTH0
                        || b.kind == PackPrograms.SamplerKind.SHADOW_DEPTH1)) {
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
        if (commandBuffer != 0) {
            GL15.glDeleteBuffers(commandBuffer);
            commandBuffer = 0;
        }
        if (handle != 0) {
            GL20.glDeleteProgram(handle);
        }
    }
}

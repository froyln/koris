package dev.froyln.koris.render;

import dev.froyln.koris.shaderpack.DimensionPrograms;
import dev.froyln.koris.shaderpack.FinalPack;
import dev.froyln.koris.shaderpack.PackEnvironment;
import dev.froyln.koris.shaderpack.ProgramId;
import net.minecraft.client.renderer.OpenGlHelper;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.*;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.file.Path;
import java.nio.file.Paths;

/** Standalone LWJGL compatibility context. Never run against a player's current world. */
public final class GpuCheck {
    public static void main(String[] args) throws Exception {
        Display.setDisplayMode(new DisplayMode(64, 64));
        Display.create();
        try {
            OpenGlHelper.defaultTexUnit = GL13.GL_TEXTURE0;
            OpenGlHelper.lightmapTexUnit = GL13.GL_TEXTURE1;
            PackEnvironment env = PackPrograms.detectEnvironment(null);
            System.out.println(GL11.glGetString(GL11.GL_RENDERER) + " " + GL11.glGetString(GL11.GL_VERSION));
            checkTargets();
            checkSkyShell();
            for (int i = 0; i < 2; i++) {
                FinalPack fixture = FinalPack.read(Paths.get("src/test/resources"), "koris-gpu", env);
                PackPrograms programs = PackPrograms.compile(null, fixture);
                try {
                    checkDispatch(programs, 16, 6, 48);
                    checkDispatch(programs, 18, 8, 96);
                    try {
                        ShaderProgram.link("#version 130\ninvalid vertex source", "void main() {}");
                        throw new AssertionError("Invalid shader compiled");
                    } catch (IllegalStateException expected) {
                        assert expected.getMessage().contains("shader.vsh") : expected;
                    }
                    checkGeometry(programs);
                    checkError();
                } finally {
                    programs.delete();
                }
                assert !GL20.glIsProgram(programs.finalPass);
                checkError();
            }
            System.out.println("GPU dispatch, resize, geometry and reload passed");
            for (String file : args) {
                Path path = Paths.get(file).toAbsolutePath();
                for (int dimension : new int[]{0, -1, 1}) {
                    PackEnvironment selected = env.withDimension(dimension,
                            DimensionPrograms.defaultDimensionName(dimension), "none");
                    FinalPack pack = FinalPack.read(path.getParent(), path.getFileName().toString(), selected);
                    PackPrograms programs = PackPrograms.compile(null, pack);
                    programs.delete();
                    checkError();
                    System.out.println("Compiled " + path.getFileName() + " dimension " + dimension);
                }
            }
        } finally {
            Display.destroy();
        }
    }

    private static void checkDispatch(PackPrograms programs, int width, int height, int expected) {
        int sentinel = GL15.glGenBuffers();
        GL15.glBindBuffer(GL43.GL_DISPATCH_INDIRECT_BUFFER, sentinel);
        try {
            GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, sentinel);
            GL15.glBufferData(GL43.GL_SHADER_STORAGE_BUFFER, 1024L, GL15.GL_DYNAMIC_DRAW);
            GL30.glBindBufferRange(GL43.GL_SHADER_STORAGE_BUFFER, 0, sentinel, 0, 128);
            programs.beginResources(width, height);
            checkError();
            programs.setupCompute.get(0).dispatch(null, programs, width, height, 0, 0);
            checkError();
            int cursor = ComputePass.dispatchThrough(programs.beginCompute, 0, 0, null, programs, width, height, 0, 0);
            assert cursor == 1;
            cursor = ComputePass.dispatchThrough(programs.beginCompute, cursor, 2, null, programs, width, height, 0, 0);
            assert cursor == 2;
            checkError();
            programs.compositeCompute.get(0).dispatch(null, programs, width, height, 0, 0);
            checkError();
            assert GL11.glGetInteger(GL43.GL_DISPATCH_INDIRECT_BUFFER_BINDING) == sentinel;
            GL42.glMemoryBarrier(GL42.GL_BUFFER_UPDATE_BARRIER_BIT);
            IntBuffer data = BufferUtils.createIntBuffer(8);
            GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, programs.ssbos.handleFor(0));
            GL15.glGetBufferSubData(GL43.GL_SHADER_STORAGE_BUFFER, 0, data);
            assert data.get(0) == expected : data.get(0);
            assert data.get(4) == 3 : data.get(4);
            assert data.get(5) == expected : data.get(5);
            checkError();
        } finally {
            programs.endResources();
            assert GL30.glGetInteger(GL42.GL_IMAGE_BINDING_NAME, 0) == 0;
            assert GL30.glGetInteger(GL43.GL_SHADER_STORAGE_BUFFER_BINDING, 0) == sentinel;
            assert GL32.glGetInteger64(GL43.GL_SHADER_STORAGE_BUFFER_SIZE, 0) == 128;
            assert GL11.glGetInteger(GL43.GL_SHADER_STORAGE_BUFFER_BINDING) == sentinel;
            GL15.glDeleteBuffers(sentinel);
        }
    }

    private static void checkTargets() {
        int[] formats = {GL11.GL_RGBA8, GL11.GL_RGBA8};
        ColorTargets colors = new ColorTargets(formats, new boolean[2], new boolean[]{false, true});
        int[] targets = {1};
        int texture = 0;
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        try {
            for (int width : new int[]{16, 32}) {
                GL11.glViewport(0, 0, width, 16);
                colors.beginFrame(width, 16);
                int initial = colors.read(1);
                colors.bindOutputs(targets, null, false);
                GL11.glEnable(GL11.GL_BLEND);
                GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
                GL11.glColor4f(1, 0, 0, 0.5f);
                GL11.glRectf(-1, -1, 1, 1);
                colors.finish("composite", targets, false);
                texture = colors.read(1, true);
                assert texture != initial;
                long count = colors.mipmapCount;
                colors.read(1, true);
                assert colors.mipmapCount == count;
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
                assert GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 1, GL11.GL_TEXTURE_WIDTH) == width / 2;
                ByteBuffer pixels = BufferUtils.createByteBuffer(width * 16);
                GL11.glGetTexImage(GL11.GL_TEXTURE_2D, 1, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
                assert Math.abs((pixels.get(0) & 255) - 128) <= 1 : pixels.get(0);
                colors.beginFrame(width, 16);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, colors.read(1, true));
                GL11.glGetTexImage(GL11.GL_TEXTURE_2D, 1, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
                assert pixels.get(0) == 0;
                checkError();
            }
        } finally {
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, 0);
            colors.delete();
            GL11.glPopAttrib();
        }
        assert !GL11.glIsTexture(texture);
    }

    private static void checkSkyShell() {
        GL11.glClearColor(0, 0, 0, 1);
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPushMatrix();
        try {
            GL11.glFrustum(-1, 1, -1, 1, 1, 128);
            GL11.glColor3f(0, 1, 0);
            WorldPostProcess.drawSkyShell(64);
            assert GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
            ByteBuffer pixel = BufferUtils.createByteBuffer(4);
            for (int y : new int[]{4, 32}) {
                GL11.glReadPixels(32, y, 1, 1, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixel);
                assert (pixel.get(1) & 255) == 255;
            }
        } finally {
            GL11.glPopMatrix();
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
        }
    }

    private static void checkGeometry(PackPrograms programs) {
        GL11.glClearColor(1, 0, 0, 1);
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
        GL20.glUseProgram(programs.geometry(ProgramId.TERRAIN).handle);
        GL11.glBegin(GL11.GL_POINTS);
        GL11.glVertex2f(0, 0);
        GL11.glEnd();
        GL20.glUseProgram(0);
        ByteBuffer pixel = BufferUtils.createByteBuffer(4);
        GL11.glReadPixels(16, 16, 1, 1, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixel);
        assert pixel.get(0) == 0 && (pixel.get(1) & 255) == 255 && pixel.get(2) == 0;
        for (int handle : new int[]{programs.begin.get(0).handle, programs.finalPass}) {
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
            GL20.glUseProgram(handle);
            GL11.glBegin(GL11.GL_TRIANGLES);
            GL11.glVertex2f(-1, -1);
            GL11.glVertex2f(3, -1);
            GL11.glVertex2f(-1, 3);
            GL11.glEnd();
            GL20.glUseProgram(0);
            GL11.glReadPixels(16, 16, 1, 1, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixel);
            assert (pixel.get(2) & 255) == 255;
        }
    }

    private static void checkError() {
        int error = GL11.glGetError();
        if (error != GL11.GL_NO_ERROR) throw new AssertionError("GL error " + error);
    }
}

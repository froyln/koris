package dev.froyln.koris.render;

import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.util.BlockRenderLayer;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GLContext;

import java.util.EnumSet;
import java.util.Set;
import java.util.function.IntSupplier;

public final class TerrainDiagnostic {
    private static final boolean ENABLED = Boolean.getBoolean("koris.diagnosticTerrain");
    private static final Logger LOG = LogManager.getLogger("Koris");
    private static final Set<BlockRenderLayer> VERIFIED_LAYERS = EnumSet.noneOf(BlockRenderLayer.class);

    // shortcut: this program lives for the client GL context, move ownership to the pack pipeline when it can reload.
    private static int program;
    private static boolean failed;

    private TerrainDiagnostic() {
    }

    public static boolean isEnabled() {
        return ENABLED && !failed;
    }

    public static int draw(BlockRenderLayer layer, IntSupplier drawLayer) {
        if (!GLContext.getCapabilities().OpenGL20) {
            failed = true;
            LOG.warn("Koris terrain diagnostic requires OpenGL 2.0");
            return drawLayer.getAsInt();
        }
        if (program == 0) {
            try {
                program = createProgram();
            } catch (IllegalStateException e) {
                failed = true;
                LOG.warn("Koris terrain diagnostic disabled", e);
                return drawLayer.getAsInt();
            }
        }

        int previous = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        GL20.glUseProgram(program);
        try {
            int result = drawLayer.getAsInt();
            if (!VERIFIED_LAYERS.contains(layer) && GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM) == program) {
                VERIFIED_LAYERS.add(layer);
                LOG.info("Koris terrain diagnostic drew {}", layer);
            }
            return result;
        } finally {
            GL20.glUseProgram(previous);
        }
    }

    private static int createProgram() {
        String vertex = "#version 120\n"
                + "void main() {\n"
                + "    gl_Position = ftransform();\n"
                + "    gl_FrontColor = gl_Color;\n"
                + "    gl_TexCoord[0] = gl_MultiTexCoord0;\n"
                + "    gl_TexCoord[1] = gl_TextureMatrix[1] * gl_MultiTexCoord1;\n"
                + "}\n";
        String fragment = "#version 120\n"
                + "uniform sampler2D atlas;\n"
                + "uniform sampler2D lightmap;\n"
                + "void main() {\n"
                + "    vec4 base = texture2D(atlas, gl_TexCoord[0].st) * gl_Color;\n"
                + "    vec3 light = texture2D(lightmap, gl_TexCoord[1].st).rgb;\n"
                + "    gl_FragColor = vec4(base.rgb * light * vec3(1.0, 0.25, 0.85), base.a);\n"
                + "}\n";

        int previous = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        int handle = ShaderProgram.link(vertex, fragment);
        GL20.glUseProgram(handle);
        try {
            GL20.glUniform1i(GL20.glGetUniformLocation(handle, "atlas"),
                    OpenGlHelper.defaultTexUnit - GL13.GL_TEXTURE0);
            GL20.glUniform1i(GL20.glGetUniformLocation(handle, "lightmap"),
                    OpenGlHelper.lightmapTexUnit - GL13.GL_TEXTURE0);
            return handle;
        } finally {
            GL20.glUseProgram(previous);
        }
    }
}

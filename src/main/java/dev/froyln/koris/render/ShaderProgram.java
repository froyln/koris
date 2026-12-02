package dev.froyln.koris.render;

import dev.froyln.koris.shaderpack.SourceMap;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL32;
import org.lwjgl.opengl.GL40;
import org.lwjgl.opengl.GL43;

final class ShaderProgram {
    private ShaderProgram() {
    }

    static int link(String vertex, String fragment) {
        return link("shader", new SourceMap.MappedSource(vertex, null), new SourceMap.MappedSource(fragment, null));
    }

    static int link(String stageName, SourceMap.MappedSource vertex, SourceMap.MappedSource fragment) {
        return link(stageName, vertex, null, null, null, fragment);
    }

    static int link(String stageName, SourceMap.MappedSource vertex,
                    SourceMap.MappedSource geometry,
                    SourceMap.MappedSource tessControl,
                    SourceMap.MappedSource tessEval,
                    SourceMap.MappedSource fragment) {
        int handle = GL20.glCreateProgram();
        int vertexShader = 0;
        int geometryShader = 0;
        int tessControlShader = 0;
        int tessEvalShader = 0;
        int fragmentShader = 0;
        boolean ready = false;
        try {
            vertexShader = compile(GL20.GL_VERTEX_SHADER, stageName + ".vsh", vertex);
            GL20.glAttachShader(handle, vertexShader);
            if (geometry != null) {
                geometryShader = compile(GL32.GL_GEOMETRY_SHADER, stageName + ".gsh", geometry);
                GL20.glAttachShader(handle, geometryShader);
            }
            if (tessControl != null && tessEval != null) {
                tessControlShader = compile(GL40.GL_TESS_CONTROL_SHADER, stageName + ".tcs", tessControl);
                tessEvalShader = compile(GL40.GL_TESS_EVALUATION_SHADER, stageName + ".tes", tessEval);
                GL20.glAttachShader(handle, tessControlShader);
                GL20.glAttachShader(handle, tessEvalShader);
            }
            fragmentShader = compile(GL20.GL_FRAGMENT_SHADER, stageName + ".fsh", fragment);
            GL20.glAttachShader(handle, fragmentShader);
            GL20.glBindAttribLocation(handle, 10, "mc_Entity");
            GL20.glBindAttribLocation(handle, 11, "mc_midTexCoord");
            GL20.glBindAttribLocation(handle, 12, "at_tangent");
            GL20.glLinkProgram(handle);
            if (GL20.glGetProgrami(handle, GL20.GL_LINK_STATUS) == GL11.GL_FALSE) {
                throw new IllegalStateException(stageName + ": " + GL20.glGetProgramInfoLog(handle, 8192));
            }
            ready = true;
            return handle;
        } finally {
            if (vertexShader != 0) GL20.glDeleteShader(vertexShader);
            if (geometryShader != 0) GL20.glDeleteShader(geometryShader);
            if (tessControlShader != 0) GL20.glDeleteShader(tessControlShader);
            if (tessEvalShader != 0) GL20.glDeleteShader(tessEvalShader);
            if (fragmentShader != 0) GL20.glDeleteShader(fragmentShader);
            if (!ready) GL20.glDeleteProgram(handle);
        }
    }

    static int linkCompute(String stageName, SourceMap.MappedSource compute) {
        int handle = GL20.glCreateProgram();
        int computeShader = 0;
        boolean ready = false;
        try {
            computeShader = compile(GL43.GL_COMPUTE_SHADER, stageName + ".csh", compute);
            GL20.glAttachShader(handle, computeShader);
            GL20.glLinkProgram(handle);
            if (GL20.glGetProgrami(handle, GL20.GL_LINK_STATUS) == GL11.GL_FALSE) {
                throw new IllegalStateException(stageName + ": " + GL20.glGetProgramInfoLog(handle, 8192));
            }
            ready = true;
            return handle;
        } finally {
            if (computeShader != 0) GL20.glDeleteShader(computeShader);
            if (!ready) GL20.glDeleteProgram(handle);
        }
    }

    private static int compile(int type, String stageFile, SourceMap.MappedSource mapped) {
        int shader = GL20.glCreateShader(type);
        GL20.glShaderSource(shader, mapped.source);
        GL20.glCompileShader(shader);
        if (GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS) == GL11.GL_FALSE) {
            String log = GL20.glGetShaderInfoLog(shader, 8192);
            GL20.glDeleteShader(shader);
            throw new IllegalStateException(SourceMap.formatCompilerError(stageFile, log, mapped.sourceMap));
        }
        return shader;
    }
}

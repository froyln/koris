package dev.froyln.koris.render;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;

public final class ShadowUniformCheck {
    public static void run() {
        assert ShadowDepthPass.supportsCasterUniform("blockEntityId", GL11.GL_INT);
        assert !ShadowDepthPass.supportsCasterUniform("blockEntityId", GL11.GL_FLOAT);
        assert !ShadowDepthPass.supportsCasterUniform("blockEntityId", GL20.GL_INT_VEC2);
        assert !ShadowDepthPass.supportsCasterUniform("entityId", GL11.GL_INT);
        assert !ShadowDepthPass.supports("blockEntityId", GL11.GL_INT);
    }
}

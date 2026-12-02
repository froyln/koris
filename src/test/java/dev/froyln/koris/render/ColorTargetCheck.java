package dev.froyln.koris.render;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL31;

public final class ColorTargetCheck {
    public static void run() {
        TargetPlanCheck.run();
        int[] formats = new int[ColorTargets.COUNT];
        formats[0] = GL11.GL_RGBA8;
        formats[1] = GL11.GL_RGBA8;
        formats[4] = GL11.GL_RGBA8;
        formats[5] = GL11.GL_RGBA8;
        boolean[] retained = new boolean[ColorTargets.COUNT];
        boolean[] mipmapped = new boolean[ColorTargets.COUNT];
        PackPrograms.readColorSettings("const int colortex0Format = RGB16;\n"
                + "const int colortex1Format = RGBA16;", formats, retained);
        assert new ColorTargets(formats, retained).worldFormat() == GL11.GL_RGB16;
        assert formats[1] == GL11.GL_RGBA16;
        PackPrograms.readColorSettings("/*\nconst int colortex0Format = R11F_G11F_B10F;\n"
                + "const int colortex1Format = RGB8_SNORM;\n"
                + "const int colortex4Format = RGBA8_SNORM;\n*/\n"
                + "const bool colortex4Clear = false;\n"
                + "const bool colortex0MipmapEnabled = true;\n"
                + "const bool colortex5MipmapEnabled = true;\n", formats, retained, mipmapped);
        ColorTargets targets = new ColorTargets(formats, retained, mipmapped);
        assert targets.worldFormat() == GL30.GL_R11F_G11F_B10F;
        assert formats[1] == GL31.GL_RGB8_SNORM;
        assert formats[4] == GL31.GL_RGBA8_SNORM;
        assert retained[4];
        assert targets.isWorldMipmapped() && targets.isMipmapped(5);
        PackPrograms.readColorSettings("const int colortex0Format = RGBA8;", formats, retained);
        assert new ColorTargets(formats, retained).worldFormat() == GL11.GL_RGBA8;
    }
}

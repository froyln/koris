package dev.froyln.koris.render;

import dev.froyln.koris.shaderpack.DrawTargets;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

public final class TargetPlanCheck {
    public static void run() {
        assert Arrays.equals(DrawTargets.read("holes", "/* DRAWBUFFERS:0N3 */"), new int[] {0, -1, 3});
        assert Arrays.equals(DrawTargets.read("logical15", "/* RENDERTARGETS:15,none,2 */"), new int[] {15, -1, 2});
        TargetPlan.validateOutputs(new int[] {31}, 8);
        reject(() -> TargetPlan.validateOutputs(new int[] {32}, 8));
        reject(() -> TargetPlan.validateOutputs(new int[] {1, 1}, 8));
        reject(() -> TargetPlan.validateOutputs(new int[9], 8));
        Map<String, String> properties = new LinkedHashMap<>();
        properties.put("flip.composite.colortex1", "false");
        properties.put("flip.composite1.colortex3", "true");
        properties.put("flip.composite_pre.colortex2", "true");
        properties.put("size.buffer.colortex15", "0.5 127");
        properties.put("scale.composite", "0.5 0.25 0.5");
        TargetPlan plan = new TargetPlan(properties);
        assert plan.hasPreFlip("composite") && !plan.hasPreFlip("begin");
        assert !new TargetPlan(Collections.singletonMap("flip.begin_pre.colortex4", "false")).hasPreFlip("begin");
        plan.preFlip("composite");
        assert plan.alternate(2) && !plan.alternate(1);
        plan.finish("composite", new int[] {1, -1, 2});
        assert !plan.alternate(1) && !plan.alternate(2);
        plan.finish("composite1", new int[] {0});
        assert plan.alternate(0) && plan.alternate(3);
        TargetPlan writtenTrue = new TargetPlan(Collections.singletonMap("flip.composite.colortex4", "true"));
        writtenTrue.finish("composite", new int[] {4});
        assert !writtenTrue.alternate(4);
        Map<String, String> preAndWritten = new LinkedHashMap<>();
        preAndWritten.put("flip.composite_pre.colortex4", "true");
        preAndWritten.put("flip.composite.colortex4", "true");
        TargetPlan preWrittenTrue = new TargetPlan(preAndWritten);
        preWrittenTrue.preFlip("composite");
        preWrittenTrue.finish("composite", new int[] {4});
        assert preWrittenTrue.alternate(4);
        TargetPlan writtenFalse = new TargetPlan(Collections.singletonMap("flip.composite.colortex4", "false"));
        writtenFalse.finish("composite", new int[] {4});
        assert !writtenFalse.alternate(4);
        TargetPlan unwrittenTrue = new TargetPlan(Collections.singletonMap("flip.composite.colortex4", "true"));
        unwrittenTrue.finish("composite", new int[] {0});
        assert unwrittenTrue.alternate(0) && unwrittenTrue.alternate(4);
        assert plan.width(15, 801, 4096) == 400 && plan.height(15, 601, 4096) == 127;
        assert plan.viewports.get("composite")[2] == 0.5f;
        TargetPlan tiny = new TargetPlan(Collections.singletonMap("size.buffer.colortex4", "0.0001 32768"));
        assert tiny.width(4, 32768, 32768) == 3 && tiny.height(4, 64, 32768) == 32768;
        assert TargetPlan.target("gaux4") == 7;
        plan.reset();
        for (int target = 0; target < ColorTargets.COUNT; target++) assert !plan.alternate(target);
        TargetPlan history = new TargetPlan(Collections.emptyMap());
        int[] values = new int[2];
        for (int frame = 1; frame <= 120; frame++) {
            int read = history.alternate(4) ? 1 : 0;
            values[read ^ 1] = values[read] + 1;
            history.finish("composite", new int[] {4});
            assert values[history.alternate(4) ? 1 : 0] == frame;
        }
        history.reset();
        assert !history.alternate(4);
        reject(() -> new TargetPlan(Collections.singletonMap("flip.composite.colortex32", "true")));
        reject(() -> new TargetPlan(Collections.singletonMap("flip.composite.colortex1", "yes")));
        reject(() -> new TargetPlan(Collections.singletonMap("scale.composite", "0.5 0.75 0")));
        reject(() -> new TargetPlan(Collections.singletonMap("size.buffer.colortex1", "0 1")));
        reject(() -> new TargetPlan(Collections.singletonMap("size.buffer.colortex1", "9999999999999999999999 1")));
        reject(() -> new TargetPlan(Collections.singletonMap("scale.composite", "NaN")));
        float[][] colors = new float[ColorTargets.COUNT][4];
        assert PackPrograms.defaultClearColors()[1][0] == 1 && PackPrograms.defaultClearColors()[0][0] == 0;
        PackPrograms.readClearColors("const vec4 colortex4ClearColor=vec4(0.25,0.5,1.0,0.0);", colors);
        assert colors[4][0] == .25f && colors[4][2] == 1;
        int[] formats = new int[ColorTargets.COUNT]; formats[0] = GL11.GL_RGBA8; formats[4] = GL30.GL_R32UI;
        boolean[] retained = new boolean[ColorTargets.COUNT]; retained[4] = true;
        ColorTargets targets = new ColorTargets(formats, retained, new boolean[ColorTargets.COUNT], colors, plan);
        assert !targets.descriptors[4].clearEnabled && targets.descriptors[4].clearColor[0] == .25f;
        assert ColorTargets.integerKind(formats[4]) == 2 && ColorTargets.bytesPerPixel(formats[4]) == 4;
        assert ColorTargets.integerKind(GL30.GL_RGBA16F) == 0;
        assert ColorTargets.pixelFormat(formats[4]) == GL30.GL_RED_INTEGER;
        assert ColorTargets.pixelType(formats[4]) == GL11.GL_UNSIGNED_INT;
        PackPrograms.requireSamplerKind(GL30.GL_R32UI, GL30.GL_UNSIGNED_INT_SAMPLER_2D);
        reject(() -> PackPrograms.requireSamplerKind(GL30.GL_R32UI, org.lwjgl.opengl.GL20.GL_SAMPLER_2D));
        reject(() -> PackPrograms.requireSamplerKind(GL30.GL_RGBA16F, GL30.GL_INT_SAMPLER_2D));
        assert PackPrograms.mipmapMask("const bool colortex4MipmapEnabled=true;") == 16;
        assert PackPrograms.mipmapMask("const bool colortex4MipmapEnabled=true; const bool colortex4MipmapEnabled=false;") == 0;
        assert PackPrograms.mipmapMask("const bool gaux1MipmapEnabled=true;") == 16;
        reject(() -> PackPrograms.readColorSettings("const bool colortex4Clear=yes;", formats, retained));
        reject(() -> PackPrograms.readColorSettings("const int colortex32Format=RGBA8;", formats, retained));
        PackPrograms.SamplerList depthSamplers = new PackPrograms.SamplerList();
        assert !PackPrograms.requiresNoHandDepth(depthSamplers);
        depthSamplers.bindings.add(new PackPrograms.SamplerBinding(PackPrograms.SamplerKind.DEPTH1, 0, 0, null));
        assert !PackPrograms.requiresNoHandDepth(depthSamplers);
        depthSamplers.bindings.add(new PackPrograms.SamplerBinding(PackPrograms.SamplerKind.DEPTH2, 1, 0, null));
        assert PackPrograms.requiresNoHandDepth(depthSamplers);
        depthSamplers.bindings.clear();
        depthSamplers.bindings.add(new PackPrograms.SamplerBinding(null, 0, 0, null));
        assert PackPrograms.requiresNoHandDepth(depthSamplers);
        assert PackPrograms.requiresNoHandDepth(null);
        System.out.println("M4 target ownership, holes, flips, clear, sizing, depth consumers and 120-frame planner checks passed");
    }
    private static void reject(Runnable action) {
        try { action.run(); } catch (IllegalStateException expected) { return; }
        throw new AssertionError("Expected target rejection");
    }
}

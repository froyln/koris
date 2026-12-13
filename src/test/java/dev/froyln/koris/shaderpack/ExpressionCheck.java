package dev.froyln.koris.shaderpack;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

public final class ExpressionCheck {
    private ExpressionCheck() {
    }

    public static void run() throws Exception {
        ShaderExpression.ResolvedGraph randomGraph = new CustomUniforms(
                "variable.float.roll = random()\nuniform.float.doubled = roll * 2.0\nuniform.float.seeded = random(7)").expressionGraph();
        assert randomGraph.frequencies.get("roll") == ShaderExpression.UpdateFrequency.PER_FRAME;
        assert randomGraph.frequencies.get("doubled") == ShaderExpression.UpdateFrequency.PER_FRAME;
        assert randomGraph.frequencies.get("seeded") == ShaderExpression.UpdateFrequency.CONST;
        String clamp = new CustomUniforms("uniform.vec2.c = clamp(vec2(0.2, 0.3), 0.0, vec2(1.0, 1.0))")
                .expressionGraph().ordered.get(0).ast.toGlsl(new HashMap<>());
        assert clamp.contains(", vec2(0.0), vec2(") : clamp;
        String remainder = new CustomUniforms("uniform.vec2.v = 2.0 % vec2(1.0, 2.0)")
                .expressionGraph().ordered.get(0).ast.toGlsl(new HashMap<>());
        assert remainder.startsWith("mod(vec2(2.0), vec2(") : remainder;
        checkPrecedenceNegativeModuloAndShortCircuit();
        checkForwardReferenceTopologicalSortAndCycles();
        checkUnknownSymbolsAndFunctionSignatureValidation();
        checkSmoothTimeStepsIrisParityAndReset();
        checkLazyIfAndStatefulBranchIsolation();
        checkVectorSwizzlesMatrixSelectorsAndCoercion();
        checkTickVsFrameFrequencyCaching();
        checkGlslEmissionAndIdentifierShadowing();
        checkCloudHeightAndUnsupportedBuiltins();
        System.out.println("M1 typed expression AST, DAG, smooth, lazy-if, swizzle and matrix checks passed");
    }

    private static void checkPrecedenceNegativeModuloAndShortCircuit() throws Exception {
        CustomUniforms cu = new CustomUniforms(
                "uniform.int.prec1 = 1 + 2 * 3\n"
                        + "uniform.int.prec2 = (1 + 2) * 3\n"
                        + "uniform.int.subAssoc = 10 - 3 - 2\n"
                        + "uniform.int.negMod = -7 % 3\n"
                        + "uniform.int.floorMod = fmod(-7, 3)\n"
                        + "uniform.float.negFloat = -2.5 + 1.0\n"
                        + "uniform.bool.boolPrec = false && true || true\n"
                        + "uniform.bool.shortAnd = false && (smooth(1, rainStrength, 2, 2) > 0.5)\n"
                        + "uniform.bool.shortOr = true || (smooth(2, rainStrength, 2, 2) > 0.5)\n"
        );
        CustomUniforms.CpuEvaluator eval = cu.createFullEvaluator();
        Map<String, ShaderExpression.Value> in = new HashMap<>();
        in.put("rainStrength", ShaderExpression.Value.ofFloat(1.0));
        Map<String, ShaderExpression.Value> out = eval.evaluateFrame(in, 0.1, 1);

        assert out.get("prec1").intVal == 7;
        assert out.get("prec2").intVal == 9;
        assert out.get("subAssoc").intVal == 5;
        assert out.get("negMod").intVal == -1;
        assert out.get("floorMod").intVal == 2;
        assert Math.abs(out.get("negFloat").floatVal - (-1.5)) < 1e-6;
        assert out.get("boolPrec").boolVal;
        assert !out.get("shortAnd").boolVal;
        assert out.get("shortOr").boolVal;
        // Short-circuited smooth nodes must NEVER have initialized state!
        assert eval.smoothStateIds().isEmpty() : "Short-circuited smooth should not execute: " + eval.smoothStateIds();
    }

    private static void checkForwardReferenceTopologicalSortAndCycles() throws Exception {
        // Forward reference: `top` declared before `mid` and `base`.
        CustomUniforms fwd = new CustomUniforms(
                "uniform.float.top = mid * 3.0\n"
                        + "variable.float.mid = base + 1.0\n"
                        + "variable.float.base = sunAngle * 2.0\n"
        );
        assert fwd.expressionGraph().ordered.get(0).name.equals("base");
        assert fwd.expressionGraph().ordered.get(1).name.equals("mid");
        assert fwd.expressionGraph().ordered.get(2).name.equals("top");

        CustomUniforms.CpuEvaluator eval = fwd.createFullEvaluator();
        Map<String, ShaderExpression.Value> in = new HashMap<>();
        in.put("sunAngle", ShaderExpression.Value.ofFloat(0.25));
        Map<String, ShaderExpression.Value> out = eval.evaluateFrame(in, 0.016, 1);
        assert Math.abs(out.get("top").floatVal - 4.5) < 1e-6 : out.get("top").floatVal;

        // Direct cycle
        rejectExpr("variable.float.a = a", "cycle");
        // Mutual 3-cycle
        rejectExpr("variable.float.a = b\nvariable.float.b = c\nvariable.float.c = a", "cycle");
    }

    private static void checkUnknownSymbolsAndFunctionSignatureValidation() throws Exception {
        rejectExpr("uniform.float.x = nonexistentSymbol + 1.0", "Unknown symbol");
        rejectExpr("uniform.float.x = unknownGlslHelper(1.0)", "Unsupported custom shader function: unknownGlslHelper");
        rejectExpr("uniform.float.x = sin(1.0, 2.0)", "Unsupported custom shader function signature: sin(float, float)");
        rejectExpr("uniform.float.x = clamp(1.0, 2.0)", "Unsupported custom shader function signature: clamp(float, float)");
        rejectExpr("uniform.float.x = if(true, 1.0)", "Unsupported custom shader function signature: if(bool, float)");
        rejectExpr("uniform.float.x = if(1.0, 2.0, 3.0)", "Expected bool for if()");
    }

    private static void checkSmoothTimeStepsIrisParityAndReset() throws Exception {
        // Compare against pinned Iris SmoothFloat: halfLife = fade * 0.1, k = ln(2)/halfLife, alpha = 1 - exp(-k*dt)
        CustomUniforms cu = new CustomUniforms(
                "uniform.float.s4 = smooth(10, rainStrength, 2.0, 5.0)\n"
                        + "uniform.float.s3 = smooth(rainStrength, 2.0, 5.0)\n"
                        + "uniform.float.s1 = smooth(rainStrength)\n"
                        + "uniform.float.sSnap = smooth(20, rainStrength, 0.0, 0.0)\n"
        );
        CustomUniforms.CpuEvaluator eval = cu.createFullEvaluator();
        Map<String, ShaderExpression.Value> in = new HashMap<>();
        in.put("rainStrength", ShaderExpression.Value.ofFloat(0.0));
        Map<String, ShaderExpression.Value> f0 = eval.evaluateFrame(in, 0.1, 1);
        assert Math.abs(f0.get("s4").floatVal - 0.0) < 1e-9;
        assert Math.abs(f0.get("s3").floatVal - 0.0) < 1e-9;
        assert Math.abs(f0.get("s1").floatVal - 0.0) < 1e-9;

        // Step up to 1.0 with dt = 0.2s (equals halfLife = 2.0 * 0.1 = 0.2s -> exact 0.5 in Iris SmoothFloat!)
        in.put("rainStrength", ShaderExpression.Value.ofFloat(1.0));
        Map<String, ShaderExpression.Value> f1 = eval.evaluateFrame(in, 0.2, 2);
        assert Math.abs(f1.get("s4").floatVal - 0.5) < 1e-6 : f1.get("s4").floatVal;
        assert Math.abs(f1.get("s3").floatVal - 0.5) < 1e-6 : f1.get("s3").floatVal;
        assert Math.abs(f1.get("sSnap").floatVal - 1.0) < 1e-6 : f1.get("sSnap").floatVal;
        // s1 default fade=1.0 -> halfLife=0.1 -> after dt=0.2s (2 half-lives), value = 0.75
        assert Math.abs(f1.get("s1").floatVal - 0.75) < 1e-6 : f1.get("s1").floatVal;

        // Step down from 0.5 toward 0.0 with fadeDown=5.0 -> halfLife=0.5 -> after dt=0.5s, exact 0.25!
        in.put("rainStrength", ShaderExpression.Value.ofFloat(0.0));
        Map<String, ShaderExpression.Value> f2 = eval.evaluateFrame(in, 0.5, 3);
        assert Math.abs(f2.get("s4").floatVal - 0.25) < 1e-6 : f2.get("s4").floatVal;

        // Reset restores initial-value snap behavior.
        eval.reset();
        in.put("rainStrength", ShaderExpression.Value.ofFloat(0.8));
        Map<String, ShaderExpression.Value> afterReset = eval.evaluateFrame(in, 0.016, 4);
        assert Math.abs(afterReset.get("s4").floatVal - 0.8) < 1e-6 : afterReset.get("s4").floatVal;
    }

    private static void checkLazyIfAndStatefulBranchIsolation() throws Exception {
        // Two smooth nodes in opposite if() branches plus a trailing smooth node after if().
        // Evaluating only one branch must NOT mutate the other branch AND must NOT shift the trailing node's stateId!
        CustomUniforms cu = new CustomUniforms(
                "uniform.float.branched = if(isEyeInWater == 0, smooth(1, rainStrength, 2.0, 2.0), smooth(2, wetness, 2.0, 2.0)) + smooth(3, eyeAltitude, 2.0, 2.0)\n"
        );
        CustomUniforms.CpuEvaluator eval = cu.createFullEvaluator();
        Map<String, ShaderExpression.Value> in = new HashMap<>();
        in.put("isEyeInWater", ShaderExpression.Value.ofInt(0));
        in.put("rainStrength", ShaderExpression.Value.ofFloat(0.0));
        in.put("wetness", ShaderExpression.Value.ofFloat(10.0));
        in.put("eyeAltitude", ShaderExpression.Value.ofFloat(100.0));

        Map<String, ShaderExpression.Value> f0 = eval.evaluateFrame(in, 0.2, 1);
        assert Math.abs(f0.get("branched").floatVal - 100.0) < 1e-6;
        assert eval.smoothStateIds().contains("branched#0") && !eval.smoothStateIds().contains("branched#1")
                && eval.smoothStateIds().contains("branched#2") : eval.smoothStateIds();

        // Advance frame with branch 0 still active; wetness changes to 20.0 (untaken branch must still stay uninitialized).
        in.put("rainStrength", ShaderExpression.Value.ofFloat(1.0));
        in.put("wetness", ShaderExpression.Value.ofFloat(20.0));
        Map<String, ShaderExpression.Value> f1 = eval.evaluateFrame(in, 0.2, 2);
        assert Math.abs(f1.get("branched").floatVal - 100.5) < 1e-6 : f1.get("branched").floatVal;
        assert !eval.smoothStateIds().contains("branched#1");

        // Now switch to branch 1: branched#1 snaps to current wetness=20.0 (NOT smoothed from old 10.0!),
        // and trailing branched#2 remains stably keyed at 100.0!
        in.put("isEyeInWater", ShaderExpression.Value.ofInt(1));
        Map<String, ShaderExpression.Value> f2 = eval.evaluateFrame(in, 0.2, 3);
        assert Math.abs(f2.get("branched").floatVal - 120.0) < 1e-6 : f2.get("branched").floatVal;
        assert eval.smoothStateIds().contains("branched#1");
    }

    private static void checkVectorSwizzlesMatrixSelectorsAndCoercion() throws Exception {
        CustomUniforms cu = new CustomUniforms(
                "uniform.vec3.swiz = sunPosition.zyx\n"
                        + "uniform.vec4.rep = sunPosition.rrgg\n"
                        + "uniform.vec2.st = sunPosition.tp\n"
                        + "uniform.float.matElem = gbufferModelViewInverse.1.2\n"
                        + "uniform.vec3.matCol = gbufferModelViewInverse.2.xyz\n"
                        + "uniform.float.intToFloat = frameCounter + 0.5\n"
        );
        CustomUniforms.CpuEvaluator eval = cu.createFullEvaluator();
        Map<String, ShaderExpression.Value> in = new HashMap<>();
        in.put("sunPosition", ShaderExpression.Value.ofVector(ShaderExpression.ExprType.VEC3, 1.0, 2.0, 3.0));
        double[] m = new double[16];
        // Column-major: col 1 row 2 = index 1*4 + 2 = 6; col 2 rows 0..2 = indices 8,9,10
        m[6] = 42.5;
        m[8] = 7.0;
        m[9] = 8.0;
        m[10] = 9.0;
        in.put("gbufferModelViewInverse", ShaderExpression.Value.ofMatrix(ShaderExpression.ExprType.MAT4, m));
        in.put("frameCounter", ShaderExpression.Value.ofInt(4));

        Map<String, ShaderExpression.Value> out = eval.evaluateFrame(in, 0.016, 1);
        double[] swiz = out.get("swiz").components;
        assert swiz[0] == 3.0 && swiz[1] == 2.0 && swiz[2] == 1.0;
        double[] rep = out.get("rep").components;
        assert rep[0] == 1.0 && rep[1] == 1.0 && rep[2] == 2.0 && rep[3] == 2.0;
        double[] st = out.get("st").components;
        assert st[0] == 2.0 && st[1] == 3.0;
        assert Math.abs(out.get("matElem").floatVal - 42.5) < 1e-6;
        double[] mc = out.get("matCol").components;
        assert mc[0] == 7.0 && mc[1] == 8.0 && mc[2] == 9.0;
        assert Math.abs(out.get("intToFloat").floatVal - 4.5) < 1e-6;

        // Invalid swizzles, out-of-range matrix selectors, and invalid coercions fail cleanly.
        rejectExpr("uniform.float.bad = sunPosition.w", "out of range");
        rejectExpr("uniform.vec2.bad = sunPosition.xr", "Mixed swizzle sets");
        rejectExpr("uniform.float.bad = sunAngle.x", "Cannot apply selector");
        rejectExpr("uniform.vec4.bad = gbufferModelViewInverse.4", "Out-of-range matrix selector");
        rejectExpr("uniform.float.bad = gbufferModelViewInverse.0.4", "Invalid swizzle component .4");
        rejectExpr("uniform.float.bad = true", "Cannot coerce bool to float");
        rejectExpr("uniform.bool.bad = 1.0", "Cannot coerce float to bool");
        rejectExpr("uniform.float.bad = sunPosition", "Cannot coerce vec3 to float");
    }

    private static void checkTickVsFrameFrequencyCaching() throws Exception {
        CustomUniforms cu = new CustomUniforms(
                "uniform.float.cVal = 2.0 + 3.0\n"
                        + "uniform.int.tVal = worldTime * 2\n"
                        + "uniform.float.fVal = sunAngle * 2.0\n"
        );
        assert cu.expressionGraph().frequencies.get("cVal") == ShaderExpression.UpdateFrequency.CONST;
        assert cu.expressionGraph().frequencies.get("tVal") == ShaderExpression.UpdateFrequency.PER_TICK;
        assert cu.expressionGraph().frequencies.get("fVal") == ShaderExpression.UpdateFrequency.PER_FRAME;

        CustomUniforms.CpuEvaluator eval = cu.createFullEvaluator();
        Map<String, ShaderExpression.Value> in = new HashMap<>();
        in.put("worldTime", ShaderExpression.Value.ofInt(100));
        in.put("sunAngle", ShaderExpression.Value.ofFloat(0.2));

        // 3 frames on same tick 50 -> CONST=1, PER_TICK=1, PER_FRAME=3
        eval.evaluateFrame(in, 0.016, 50);
        in.put("worldTime", ShaderExpression.Value.ofInt(999)); // same tick -> cached!
        in.put("sunAngle", ShaderExpression.Value.ofFloat(0.4));
        Map<String, ShaderExpression.Value> sameTick = eval.evaluateFrame(in, 0.016, 50);
        assert sameTick.get("tVal").intVal == 200 : "PER_TICK should cache within same tick";
        assert Math.abs(sameTick.get("fVal").floatVal - 0.8) < 1e-6;
        eval.evaluateFrame(in, 0.016, 50);
        assert eval.evaluationCount("cVal") == 1;
        assert eval.evaluationCount("tVal") == 1;
        assert eval.evaluationCount("fVal") == 3;

        // Next tick 51 -> PER_TICK updates once
        Map<String, ShaderExpression.Value> nextTick = eval.evaluateFrame(in, 0.016, 51);
        assert nextTick.get("tVal").intVal == 1998;
        assert eval.evaluationCount("cVal") == 1;
        assert eval.evaluationCount("tVal") == 2;
        assert eval.evaluationCount("fVal") == 4;

        // Reset clears counts and caches
        eval.reset();
        assert eval.evaluationCount("cVal") == 0;
        eval.evaluateFrame(in, 0.016, 51);
        assert eval.evaluationCount("cVal") == 1;
        assert eval.evaluationCount("tVal") == 1;
    }

    private static void checkGlslEmissionAndIdentifierShadowing() throws Exception {
        // Variable named `x` must NOT corrupt `sunPosition.x` when emitting GLSL!
        CustomUniforms cu = new CustomUniforms(
                "variable.float.x = 2.5\n"
                        + "uniform.float.outVal = sunPosition.x + x\n"
        );
        String shader = "#version 120\n"
                + "/* uniform float outVal; void main() { */ \n"
                + "uniform float outVal;\n"
                + "float helper(float outVal) { return outVal * 2.0; }\n"
                + "void main() { gl_FragColor = vec4(outVal + helper(1.0)); }\n";
        String applied = cu.apply(shader);
        assert applied.contains("/* uniform float outVal; void main() { */") : applied;
        assert applied.contains("korisProperty_x = 2.5;") : applied;
        assert applied.contains("outVal = sunPosition.x + korisProperty_x;") : applied;
        assert !applied.contains("sunPosition.korisProperty_x") : applied;
        assert applied.contains("float helper(float outVal) { return outVal * 2.0; }") : applied;
    }

    private static void checkCloudHeightAndUnsupportedBuiltins() throws Exception {
        CustomUniforms cu = new CustomUniforms("uniform.float.cloudProbe = cloudHeight\n");
        assert "float".equals(cu.cpuUniformTypes().get("cloudProbe")) : cu.cpuUniformTypes();
        assert cu.expressionGraph().frequencies.get("cloudProbe") == ShaderExpression.UpdateFrequency.PER_TICK;

        CustomUniforms.CpuEvaluator eval = cu.createFullEvaluator();
        Map<String, ShaderExpression.Value> in = new HashMap<>();
        in.put("cloudHeight", ShaderExpression.Value.ofFloat(128.0));
        Map<String, ShaderExpression.Value> out = eval.evaluateFrame(in, 0.016, 1);
        assert Math.abs(out.get("cloudProbe").floatVal - 128.0) < 1e-6 : out.get("cloudProbe").floatVal;

        in.put("cloudHeight", ShaderExpression.Value.ofFloat(192.0));
        Map<String, ShaderExpression.Value> nextTick = eval.evaluateFrame(in, 0.016, 2);
        assert Math.abs(nextTick.get("cloudProbe").floatVal - 192.0) < 1e-6 : nextTick.get("cloudProbe").floatVal;

        // Unknown inputs are rejected rather than silently reading 0.
        rejectExpr("uniform.int.bad = nonexistent_builtin_input", "Unknown symbol");
    }

    private static void rejectExpr(String properties, String expectedSubstr) throws Exception {
        try {
            new CustomUniforms(properties);
            throw new AssertionError("Accepted invalid expression: " + properties);
        } catch (IOException expected) {
            assert expected.getMessage().contains(expectedSubstr)
                    : "Expected '" + expectedSubstr + "' in '" + expected.getMessage() + "'";
        }
    }
}

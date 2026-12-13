package dev.froyln.koris.shaderpack;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class ShaderExpression {
    private static final int MAX_AST_DEPTH = 48;
    private static final double LN_OF_2 = Math.log(2.0);

    public enum ExprType {
        BOOL("bool", 1, false, false),
        INT("int", 1, false, false),
        FLOAT("float", 1, false, false),
        VEC2("vec2", 2, true, false),
        VEC3("vec3", 3, true, false),
        VEC4("vec4", 4, true, false),
        IVEC2("ivec2", 2, true, false),
        IVEC3("ivec3", 3, true, false),
        IVEC4("ivec4", 4, true, false),
        BVEC2("bvec2", 2, true, false),
        BVEC3("bvec3", 3, true, false),
        BVEC4("bvec4", 4, true, false),
        MAT2("mat2", 2, false, true),
        MAT3("mat3", 3, false, true),
        MAT4("mat4", 4, false, true);

        public final String glslName;
        public final int size;
        public final boolean vector;
        public final boolean matrix;

        ExprType(String glslName, int size, boolean vector, boolean matrix) {
            this.glslName = glslName;
            this.size = size;
            this.vector = vector;
            this.matrix = matrix;
        }

        public boolean isNumericScalar() {
            return this == INT || this == FLOAT;
        }

        public boolean isFloatVector() {
            return this == VEC2 || this == VEC3 || this == VEC4;
        }

        public boolean isIntVector() {
            return this == IVEC2 || this == IVEC3 || this == IVEC4;
        }

        public boolean isBoolVector() {
            return this == BVEC2 || this == BVEC3 || this == BVEC4;
        }

        public ExprType elementType() {
            if (this == BOOL || isBoolVector()) return BOOL;
            if (this == INT || isIntVector()) return INT;
            return FLOAT;
        }

        public static ExprType vectorOf(ExprType elem, int dim) {
            if (dim == 1) return elem;
            if (elem == FLOAT) {
                if (dim == 2) return VEC2;
                if (dim == 3) return VEC3;
                if (dim == 4) return VEC4;
            } else if (elem == INT) {
                if (dim == 2) return IVEC2;
                if (dim == 3) return IVEC3;
                if (dim == 4) return IVEC4;
            } else if (elem == BOOL) {
                if (dim == 2) return BVEC2;
                if (dim == 3) return BVEC3;
                if (dim == 4) return BVEC4;
            }
            return null;
        }

        public static ExprType fromName(String name) {
            for (ExprType t : values()) {
                if (t.glslName.equals(name)) {
                    return t;
                }
            }
            return null;
        }
    }

    public enum UpdateFrequency {
        CONST,
        PER_TICK,
        PER_FRAME;

        public static UpdateFrequency combine(UpdateFrequency a, UpdateFrequency b) {
            return a.ordinal() >= b.ordinal() ? a : b;
        }
    }

    public static final class InputSpec {
        public final String name;
        public final ExprType type;
        public final UpdateFrequency frequency;
        public final boolean glslAvailable;

        InputSpec(String name, ExprType type, UpdateFrequency frequency, boolean glslAvailable) {
            this.name = name;
            this.type = type;
            this.frequency = frequency;
            this.glslAvailable = glslAvailable;
        }
    }

    private static final Map<String, InputSpec> BUILTIN_INPUTS = new LinkedHashMap<>();

    static {
        // GLSL-available inputs (match existing Koris GLSL_INPUTS + uniform bridge)
        addInput("upPosition", ExprType.VEC3, UpdateFrequency.PER_FRAME, true);
        addInput("sunPosition", ExprType.VEC3, UpdateFrequency.PER_FRAME, true);
        addInput("moonPosition", ExprType.VEC3, UpdateFrequency.PER_FRAME, true);
        addInput("shadowLightPosition", ExprType.VEC3, UpdateFrequency.PER_FRAME, true);
        addInput("gbufferModelViewInverse", ExprType.MAT4, UpdateFrequency.PER_FRAME, true);
        addInput("gbufferModelView", ExprType.MAT4, UpdateFrequency.PER_FRAME, true);
        addInput("gbufferProjection", ExprType.MAT4, UpdateFrequency.PER_FRAME, true);
        addInput("gbufferProjectionInverse", ExprType.MAT4, UpdateFrequency.PER_FRAME, true);
        addInput("gbufferPreviousModelView", ExprType.MAT4, UpdateFrequency.PER_FRAME, true);
        addInput("gbufferPreviousProjection", ExprType.MAT4, UpdateFrequency.PER_FRAME, true);
        addInput("shadowModelView", ExprType.MAT4, UpdateFrequency.PER_FRAME, true);
        addInput("shadowModelViewInverse", ExprType.MAT4, UpdateFrequency.PER_FRAME, true);
        addInput("shadowProjection", ExprType.MAT4, UpdateFrequency.PER_FRAME, true);
        addInput("shadowProjectionInverse", ExprType.MAT4, UpdateFrequency.PER_FRAME, true);
        addInput("viewWidth", ExprType.FLOAT, UpdateFrequency.PER_FRAME, true);
        addInput("viewHeight", ExprType.FLOAT, UpdateFrequency.PER_FRAME, true);
        addInput("aspectRatio", ExprType.FLOAT, UpdateFrequency.PER_FRAME, true);
        addInput("near", ExprType.FLOAT, UpdateFrequency.PER_FRAME, true);
        addInput("far", ExprType.FLOAT, UpdateFrequency.PER_FRAME, true);
        addInput("frameCounter", ExprType.INT, UpdateFrequency.PER_FRAME, true);
        addInput("sunAngle", ExprType.FLOAT, UpdateFrequency.PER_FRAME, true);
        addInput("shadowAngle", ExprType.FLOAT, UpdateFrequency.PER_FRAME, true);

        // CPU-evaluated frame/tick inputs
        addInput("frameTime", ExprType.FLOAT, UpdateFrequency.PER_FRAME, false);
        addInput("frameTimeCounter", ExprType.FLOAT, UpdateFrequency.PER_FRAME, false);
        addInput("cameraPosition", ExprType.VEC3, UpdateFrequency.PER_FRAME, false);
        addInput("previousCameraPosition", ExprType.VEC3, UpdateFrequency.PER_FRAME, false);
        addInput("eyePosition", ExprType.VEC3, UpdateFrequency.PER_FRAME, false);
        addInput("eyeAltitude", ExprType.FLOAT, UpdateFrequency.PER_FRAME, false);
        addInput("rainStrength", ExprType.FLOAT, UpdateFrequency.PER_FRAME, false);
        addInput("thunderStrength", ExprType.FLOAT, UpdateFrequency.PER_FRAME, false);
        addInput("wetness", ExprType.FLOAT, UpdateFrequency.PER_FRAME, false);
        addInput("lightningBoltPosition", ExprType.VEC4, UpdateFrequency.PER_FRAME, false);
        addInput("biome_category", ExprType.INT, UpdateFrequency.PER_FRAME, false);
        addInput("biome_precipitation", ExprType.INT, UpdateFrequency.PER_FRAME, false);
        addInput("temperature", ExprType.FLOAT, UpdateFrequency.PER_FRAME, false);
        addInput("rainfall", ExprType.FLOAT, UpdateFrequency.PER_FRAME, false);
        for (String cat : new String[] {
                "CAT_NONE", "CAT_TAIGA", "CAT_EXTREME_HILLS", "CAT_JUNGLE", "CAT_MESA", "CAT_PLAINS",
                "CAT_SAVANNA", "CAT_ICY", "CAT_THE_END", "CAT_BEACH", "CAT_FOREST", "CAT_OCEAN",
                "CAT_DESERT", "CAT_RIVER", "CAT_SWAMP", "CAT_MUSHROOM", "CAT_NETHER", "CAT_UNDERGROUND",
                "CAT_MOUNTAIN", "PPT_NONE", "PPT_RAIN", "PPT_SNOW"
        }) {
            addInput(cat, ExprType.INT, UpdateFrequency.PER_FRAME, false);
        }
        addInput("blindness", ExprType.FLOAT, UpdateFrequency.PER_FRAME, false);
        addInput("darknessFactor", ExprType.FLOAT, UpdateFrequency.PER_FRAME, false);
        addInput("darknessLightFactor", ExprType.FLOAT, UpdateFrequency.PER_FRAME, false);
        addInput("endFlashIntensity", ExprType.FLOAT, UpdateFrequency.PER_FRAME, false);
        addInput("nightVision", ExprType.FLOAT, UpdateFrequency.PER_FRAME, false);
        addInput("screenBrightness", ExprType.FLOAT, UpdateFrequency.PER_FRAME, false);
        addInput("playerLookVector", ExprType.VEC3, UpdateFrequency.PER_FRAME, false);
        addInput("fogColor", ExprType.VEC3, UpdateFrequency.PER_FRAME, false);
        addInput("skyColor", ExprType.VEC3, UpdateFrequency.PER_FRAME, false);

        // Tick-frequency inputs
        addInput("worldTime", ExprType.INT, UpdateFrequency.PER_TICK, false);
        addInput("worldDay", ExprType.INT, UpdateFrequency.PER_TICK, false);
        addInput("moonPhase", ExprType.INT, UpdateFrequency.PER_TICK, false);
        addInput("isEyeInWater", ExprType.INT, UpdateFrequency.PER_TICK, false);
        addInput("eyeBrightness", ExprType.IVEC2, UpdateFrequency.PER_TICK, false);
        addInput("eyeBrightnessSmooth", ExprType.IVEC2, UpdateFrequency.PER_TICK, false);
        addInput("biome", ExprType.INT, UpdateFrequency.PER_TICK, false);
        addInput("biome_precipitation", ExprType.INT, UpdateFrequency.PER_TICK, false);
        addInput("heldItemId", ExprType.INT, UpdateFrequency.PER_TICK, false);
        addInput("heldItemId2", ExprType.INT, UpdateFrequency.PER_TICK, false);
        addInput("heldBlockLightValue", ExprType.INT, UpdateFrequency.PER_TICK, false);
        addInput("heldBlockLightValue2", ExprType.INT, UpdateFrequency.PER_TICK, false);
        addInput("isElytraFlying", ExprType.BOOL, UpdateFrequency.PER_TICK, false);
        addInput("cloudHeight", ExprType.FLOAT, UpdateFrequency.PER_TICK, false);
        addInput("is_on_ground", ExprType.BOOL, UpdateFrequency.PER_FRAME, false);
        addInput("is_alive", ExprType.BOOL, UpdateFrequency.PER_FRAME, false);
        addInput("is_burning", ExprType.BOOL, UpdateFrequency.PER_FRAME, false);
        addInput("is_hurt", ExprType.BOOL, UpdateFrequency.PER_FRAME, false);
        addInput("is_in_lava", ExprType.BOOL, UpdateFrequency.PER_FRAME, false);
        addInput("is_in_water", ExprType.BOOL, UpdateFrequency.PER_FRAME, false);
        addInput("is_invisible", ExprType.BOOL, UpdateFrequency.PER_FRAME, false);
        addInput("is_riding", ExprType.BOOL, UpdateFrequency.PER_FRAME, false);
        addInput("is_sneaking", ExprType.BOOL, UpdateFrequency.PER_FRAME, false);
        addInput("is_sprinting", ExprType.BOOL, UpdateFrequency.PER_FRAME, false);
        addInput("is_wet", ExprType.BOOL, UpdateFrequency.PER_FRAME, false);
        addInput("is_eye_in_water", ExprType.INT, UpdateFrequency.PER_FRAME, false);
        addInput("is_first_person", ExprType.BOOL, UpdateFrequency.PER_FRAME, false);
        addInput("is_spectator", ExprType.BOOL, UpdateFrequency.PER_FRAME, false);
        addInput("is_right_handed", ExprType.BOOL, UpdateFrequency.PER_FRAME, false);
        addInput("player_health", ExprType.FLOAT, UpdateFrequency.PER_FRAME, false);
        addInput("max_player_health", ExprType.FLOAT, UpdateFrequency.PER_FRAME, false);
        addInput("player_armor", ExprType.FLOAT, UpdateFrequency.PER_FRAME, false);
        addInput("player_air", ExprType.FLOAT, UpdateFrequency.PER_FRAME, false);
        addInput("player_hunger", ExprType.FLOAT, UpdateFrequency.PER_FRAME, false);
        addInput("currentPlayerHealth", ExprType.FLOAT, UpdateFrequency.PER_FRAME, false);
        addInput("maxPlayerHealth", ExprType.FLOAT, UpdateFrequency.PER_FRAME, false);
        addInput("currentPlayerArmor", ExprType.FLOAT, UpdateFrequency.PER_FRAME, false);
        addInput("maxPlayerArmor", ExprType.FLOAT, UpdateFrequency.PER_FRAME, false);
        addInput("currentPlayerAir", ExprType.FLOAT, UpdateFrequency.PER_FRAME, false);
        addInput("maxPlayerAir", ExprType.FLOAT, UpdateFrequency.PER_FRAME, false);
        addInput("currentPlayerHunger", ExprType.FLOAT, UpdateFrequency.PER_FRAME, false);
        addInput("maxPlayerHunger", ExprType.FLOAT, UpdateFrequency.PER_FRAME, false);
        addInput("firstPersonCamera", ExprType.BOOL, UpdateFrequency.PER_FRAME, false);
        addInput("isSneaking", ExprType.BOOL, UpdateFrequency.PER_FRAME, false);
        addInput("isSprinting", ExprType.BOOL, UpdateFrequency.PER_FRAME, false);
        addInput("isHurt", ExprType.BOOL, UpdateFrequency.PER_FRAME, false);
        addInput("isOnGround", ExprType.BOOL, UpdateFrequency.PER_FRAME, false);
        addInput("isBurning", ExprType.BOOL, UpdateFrequency.PER_FRAME, false);
        addInput("isInWater", ExprType.BOOL, UpdateFrequency.PER_FRAME, false);
        addInput("isInLava", ExprType.BOOL, UpdateFrequency.PER_FRAME, false);
        addInput("isSpectator", ExprType.BOOL, UpdateFrequency.PER_FRAME, false);
        addInput("pi", ExprType.FLOAT, UpdateFrequency.PER_TICK, false);
        addInput("PI", ExprType.FLOAT, UpdateFrequency.PER_TICK, false);
        addInput("atlasSize", ExprType.VEC2, UpdateFrequency.PER_FRAME, false);
        addInput("centerDepthSmooth", ExprType.FLOAT, UpdateFrequency.PER_FRAME, false);
        addInput("fogStart", ExprType.FLOAT, UpdateFrequency.PER_FRAME, false);
        addInput("fogEnd", ExprType.FLOAT, UpdateFrequency.PER_FRAME, false);
        addInput("fogDensity", ExprType.FLOAT, UpdateFrequency.PER_FRAME, false);
        addInput("fogShape", ExprType.INT, UpdateFrequency.PER_FRAME, false);
        addInput("hideGUI", ExprType.INT, UpdateFrequency.PER_FRAME, false);
        addInput("playerMood", ExprType.FLOAT, UpdateFrequency.PER_FRAME, false);
    }

    private static void addInput(String name, ExprType type, UpdateFrequency freq, boolean glsl) {
        BUILTIN_INPUTS.put(name, new InputSpec(name, type, freq, glsl));
    }

    public static InputSpec builtinInput(String name) {
        return BUILTIN_INPUTS.get(name);
    }

    public static Map<String, InputSpec> builtinInputs() {
        return Collections.unmodifiableMap(BUILTIN_INPUTS);
    }

    public static boolean isBuiltinConstant(String name) {
        return name.equals("PI") || name.startsWith("BIOME_");
    }

    public static final class Value {
        public final ExprType type;
        public final boolean boolVal;
        public final int intVal;
        public final double floatVal;
        public final double[] components; // for vec/ivec/bvec/mat (column-major for mat)

        private Value(ExprType type, boolean b, int i, double f, double[] c) {
            this.type = type;
            this.boolVal = b;
            this.intVal = i;
            this.floatVal = f;
            this.components = c;
        }

        public static Value ofBool(boolean v) {
            return new Value(ExprType.BOOL, v, v ? 1 : 0, v ? 1.0 : 0.0, null);
        }

        public static Value ofInt(int v) {
            return new Value(ExprType.INT, v != 0, v, v, null);
        }

        public static Value ofFloat(double v) {
            double safe = Double.isFinite(v) ? v : 0.0;
            return new Value(ExprType.FLOAT, safe != 0.0, (int) safe, safe, null);
        }

        public static Value ofVector(ExprType type, double... comps) {
            double[] copy = new double[comps.length];
            for (int i = 0; i < comps.length; i++) {
                copy[i] = Double.isFinite(comps[i]) ? comps[i] : 0.0;
            }
            return new Value(type, false, 0, 0.0, copy);
        }

        public static Value ofMatrix(ExprType type, double[] colMajor) {
            int expected = type.size * type.size;
            double[] copy = new double[expected];
            if (colMajor != null) {
                for (int i = 0; i < Math.min(expected, colMajor.length); i++) {
                    copy[i] = Double.isFinite(colMajor[i]) ? colMajor[i] : 0.0;
                }
            }
            return new Value(type, false, 0, 0.0, copy);
        }

        public double asDouble() {
            if (type == ExprType.BOOL) return boolVal ? 1.0 : 0.0;
            if (type == ExprType.INT) return intVal;
            return floatVal;
        }

        public int asInt() {
            if (type == ExprType.INT) return intVal;
            if (type == ExprType.BOOL) return boolVal ? 1 : 0;
            return (int) floatVal;
        }

        public boolean asBool() {
            if (type == ExprType.BOOL) return boolVal;
            if (type == ExprType.INT) return intVal != 0;
            return floatVal != 0.0;
        }

        public Value coerceTo(ExprType target) {
            if (this.type == target) return this;
            if (target == ExprType.FLOAT && this.type == ExprType.INT) {
                return ofFloat(intVal);
            }
            if (target.isFloatVector() && this.type.isIntVector() && target.size == this.type.size) {
                return ofVector(target, components);
            }
            return this;
        }
    }

    public interface EvalContext {
        Value getInput(String name);
        double smooth(String stateId, double target, double fadeUp, double fadeDown);
    }

    public static abstract class Node {
        public final ExprType type;

        Node(ExprType type) {
            this.type = type;
        }

        public abstract Value eval(EvalContext ctx);
        public abstract String toGlsl(Map<String, Boolean> isVariable);
        public String toGlslUnwrapped(Map<String, Boolean> isVariable) {
            return toGlsl(isVariable);
        }
        abstract void collectDependencies(Set<String> declaredDeps, Set<String> builtinDeps, boolean[] stateful, boolean[] cpuOnly);
    }

    static final class LiteralNode extends Node {
        final Value value;
        final String rawText;

        LiteralNode(Value value, String rawText) {
            super(value.type);
            this.value = value;
            this.rawText = rawText;
        }

        @Override
        public Value eval(EvalContext ctx) {
            return value;
        }

        @Override
        public String toGlsl(Map<String, Boolean> isVariable) {
            if (type == ExprType.BOOL) return value.boolVal ? "true" : "false";
            if (type == ExprType.INT) return Integer.toString(value.intVal);
            if (rawText != null && (rawText.contains(".") || rawText.contains("e") || rawText.contains("E"))) {
                return rawText;
            }
            return Double.toString(value.floatVal);
        }

        @Override
        void collectDependencies(Set<String> declaredDeps, Set<String> builtinDeps, boolean[] stateful, boolean[] cpuOnly) {
        }
    }

    static final class VarNode extends Node {
        final String name;
        final boolean declared;
        final boolean builtinConstant;

        VarNode(String name, ExprType type, boolean declared, boolean builtinConstant) {
            super(type);
            this.name = name;
            this.declared = declared;
            this.builtinConstant = builtinConstant;
        }

        @Override
        public Value eval(EvalContext ctx) {
            if (builtinConstant) {
                if (name.equals("PI")) {
                    return Value.ofFloat(Math.PI);
                }
                Value override = ctx.getInput(name);
                return override != null ? override : Value.ofInt(-1);
            }
            Value val = ctx.getInput(name);
            if (val != null) {
                return val.coerceTo(type);
            }
            return defaultValue(type);
        }

        @Override
        public String toGlsl(Map<String, Boolean> isVariable) {
            if (builtinConstant && name.equals("PI")) {
                return "3.14159265";
            }
            Boolean isVar = isVariable.get(name);
            if (isVar != null && isVar) {
                return "korisProperty_" + name;
            }
            return name;
        }

        @Override
        void collectDependencies(Set<String> declaredDeps, Set<String> builtinDeps, boolean[] stateful, boolean[] cpuOnly) {
            if (declared) {
                declaredDeps.add(name);
            } else if (builtinConstant) {
                if (name.startsWith("BIOME_")) {
                    cpuOnly[0] = true;
                }
            } else {
                builtinDeps.add(name);
                InputSpec spec = BUILTIN_INPUTS.get(name);
                if (spec == null || !spec.glslAvailable) {
                    cpuOnly[0] = true;
                }
            }
        }
    }

    static final class CastNode extends Node {
        final Node inner;

        CastNode(Node inner, ExprType target) {
            super(target);
            this.inner = inner;
        }

        @Override
        public Value eval(EvalContext ctx) {
            Value v = inner.eval(ctx);
            if (type == ExprType.FLOAT) return Value.ofFloat(v.asDouble());
            if (type == ExprType.INT) return Value.ofInt(v.asInt());
            if (type == ExprType.BOOL) return Value.ofBool(v.asBool());
            return v.coerceTo(type);
        }

        @Override
        public String toGlsl(Map<String, Boolean> isVariable) {
            if (inner.type == type) return inner.toGlsl(isVariable);
            return type.glslName + "(" + inner.toGlsl(isVariable) + ")";
        }

        @Override
        void collectDependencies(Set<String> declaredDeps, Set<String> builtinDeps, boolean[] stateful, boolean[] cpuOnly) {
            inner.collectDependencies(declaredDeps, builtinDeps, stateful, cpuOnly);
        }
    }

    static final class UnaryNode extends Node {
        final String op;
        final Node operand;

        UnaryNode(String op, Node operand, ExprType type) {
            super(type);
            this.op = op;
            this.operand = operand;
        }

        @Override
        public Value eval(EvalContext ctx) {
            Value v = operand.eval(ctx);
            if (op.equals("!")) {
                return Value.ofBool(!v.asBool());
            }
            if (op.equals("+")) {
                return v;
            }
            // Unary '-'
            if (type == ExprType.INT) return Value.ofInt(-v.intVal);
            if (type == ExprType.FLOAT) return Value.ofFloat(-v.asDouble());
            double[] out = new double[v.components.length];
            for (int i = 0; i < out.length; i++) {
                out[i] = -v.components[i];
            }
            return Value.ofVector(type, out);
        }

        @Override
        public String toGlsl(Map<String, Boolean> isVariable) {
            return "(" + op + "(" + operand.toGlsl(isVariable) + "))";
        }

        @Override
        void collectDependencies(Set<String> declaredDeps, Set<String> builtinDeps, boolean[] stateful, boolean[] cpuOnly) {
            operand.collectDependencies(declaredDeps, builtinDeps, stateful, cpuOnly);
        }
    }

    static final class BinaryNode extends Node {
        final String op;
        final Node left;
        final Node right;

        BinaryNode(String op, Node left, Node right, ExprType type) {
            super(type);
            this.op = op;
            this.left = left;
            this.right = right;
        }

        @Override
        public Value eval(EvalContext ctx) {
            if (op.equals("&&")) {
                if (!left.eval(ctx).asBool()) return Value.ofBool(false);
                return Value.ofBool(right.eval(ctx).asBool());
            }
            if (op.equals("||")) {
                if (left.eval(ctx).asBool()) return Value.ofBool(true);
                return Value.ofBool(right.eval(ctx).asBool());
            }
            Value a = left.eval(ctx);
            Value b = right.eval(ctx);
            if (op.equals("==")) return Value.ofBool(equalsVal(a, b));
            if (op.equals("!=")) return Value.ofBool(!equalsVal(a, b));
            if (op.equals("<")) return Value.ofBool(a.asDouble() < b.asDouble());
            if (op.equals("<=")) return Value.ofBool(a.asDouble() <= b.asDouble());
            if (op.equals(">")) return Value.ofBool(a.asDouble() > b.asDouble());
            if (op.equals(">=")) return Value.ofBool(a.asDouble() >= b.asDouble());

            if (type == ExprType.INT) {
                int ai = a.intVal;
                int bi = b.intVal;
                switch (op) {
                    case "+": return Value.ofInt(ai + bi);
                    case "-": return Value.ofInt(ai - bi);
                    case "*": return Value.ofInt(ai * bi);
                    case "/": return Value.ofInt(bi == 0 ? 0 : ai / bi);
                    case "%": return Value.ofInt(bi == 0 ? 0 : ai % bi);
                    default: throw new AssertionError(op);
                }
            }
            if (type == ExprType.FLOAT) {
                double af = a.asDouble();
                double bf = b.asDouble();
                switch (op) {
                    case "+": return Value.ofFloat(af + bf);
                    case "-": return Value.ofFloat(af - bf);
                    case "*": return Value.ofFloat(af * bf);
                    case "/": return Value.ofFloat(bf == 0.0 ? 0.0 : af / bf);
                    case "%": return Value.ofFloat(bf == 0.0 ? 0.0 : af - bf * Math.floor(af / bf));
                    default: throw new AssertionError(op);
                }
            }
            // Vector arithmetic (vec op vec, vec op scalar, scalar op vec)
            int n = type.size;
            double[] out = new double[n];
            for (int i = 0; i < n; i++) {
                double av = a.type.vector ? a.components[i] : a.asDouble();
                double bv = b.type.vector ? b.components[i] : b.asDouble();
                switch (op) {
                    case "+": out[i] = av + bv; break;
                    case "-": out[i] = av - bv; break;
                    case "*": out[i] = av * bv; break;
                    case "/": out[i] = bv == 0.0 ? 0.0 : av / bv; break;
                    case "%": out[i] = bv == 0.0 ? 0.0 : av - bv * Math.floor(av / bv); break;
                    default: throw new AssertionError(op);
                }
            }
            return Value.ofVector(type, out);
        }

        private static boolean equalsVal(Value a, Value b) {
            if (a.type == ExprType.BOOL && b.type == ExprType.BOOL) return a.boolVal == b.boolVal;
            if (a.type == ExprType.INT && b.type == ExprType.INT) return a.intVal == b.intVal;
            if (a.type.vector && b.type.vector) {
                if (a.components.length != b.components.length) return false;
                for (int i = 0; i < a.components.length; i++) {
                    if (a.components[i] != b.components[i]) return false;
                }
                return true;
            }
            return a.asDouble() == b.asDouble();
        }

        @Override
        public String toGlsl(Map<String, Boolean> isVariable) {
            if (op.equals("%")) {
                return toGlslUnwrapped(isVariable);
            }
            return "(" + toGlslUnwrapped(isVariable) + ")";
        }

        @Override
        public String toGlslUnwrapped(Map<String, Boolean> isVariable) {
            String ls = left.toGlsl(isVariable);
            String rs = right.toGlsl(isVariable);
            if (op.equals("%")) {
                if (type == ExprType.INT) {
                    return "korisPropertyMod(" + ls + ", " + rs + ")";
                }
                if (type.isFloatVector() && !left.type.vector) {
                    ls = type.glslName + "(" + ls + ")";
                }
                return "mod(" + ls + ", " + rs + ")";
            }
            return ls + " " + op + " " + rs;
        }

        @Override
        void collectDependencies(Set<String> declaredDeps, Set<String> builtinDeps, boolean[] stateful, boolean[] cpuOnly) {
            left.collectDependencies(declaredDeps, builtinDeps, stateful, cpuOnly);
            right.collectDependencies(declaredDeps, builtinDeps, stateful, cpuOnly);
        }
    }

    static final class MemberNode extends Node {
        final Node target;
        final String selector;
        final int[] indices;
        final boolean matrixColumn;

        MemberNode(Node target, String selector, int[] indices, ExprType type, boolean matrixColumn) {
            super(type);
            this.target = target;
            this.selector = selector;
            this.indices = indices;
            this.matrixColumn = matrixColumn;
        }

        @Override
        public Value eval(EvalContext ctx) {
            Value v = target.eval(ctx);
            if (matrixColumn) {
                int dim = target.type.size;
                int col = indices[0];
                double[] out = new double[dim];
                for (int r = 0; r < dim; r++) {
                    out[r] = v.components[col * dim + r];
                }
                return Value.ofVector(type, out);
            }
            if (indices.length == 1) {
                double c = v.components[indices[0]];
                if (type == ExprType.INT) return Value.ofInt((int) c);
                if (type == ExprType.BOOL) return Value.ofBool(c != 0.0);
                return Value.ofFloat(c);
            }
            double[] out = new double[indices.length];
            for (int i = 0; i < indices.length; i++) {
                out[i] = v.components[indices[i]];
            }
            return Value.ofVector(type, out);
        }

        @Override
        public String toGlsl(Map<String, Boolean> isVariable) {
            if (matrixColumn) {
                return target.toGlsl(isVariable) + "[" + indices[0] + "]";
            }
            if (target instanceof MemberNode && ((MemberNode) target).matrixColumn && indices.length == 1) {
                return target.toGlsl(isVariable) + "[" + indices[0] + "]";
            }
            if (indices.length == 1 && selector.length() == 1 && Character.isDigit(selector.charAt(0))) {
                return target.toGlsl(isVariable) + "[" + indices[0] + "]";
            }
            return target.toGlsl(isVariable) + "." + selector;
        }

        @Override
        void collectDependencies(Set<String> declaredDeps, Set<String> builtinDeps, boolean[] stateful, boolean[] cpuOnly) {
            target.collectDependencies(declaredDeps, builtinDeps, stateful, cpuOnly);
        }
    }

    static final class IfNode extends Node {
        final List<Node> args; // cond0, val0, cond1, val1, ..., elseVal

        IfNode(List<Node> args, ExprType type) {
            super(type);
            this.args = args;
        }

        @Override
        public Value eval(EvalContext ctx) {
            for (int i = 0; i + 1 < args.size(); i += 2) {
                if (args.get(i).eval(ctx).asBool()) {
                    return args.get(i + 1).eval(ctx).coerceTo(type);
                }
            }
            return args.get(args.size() - 1).eval(ctx).coerceTo(type);
        }

        @Override
        public String toGlsl(Map<String, Boolean> isVariable) {
            String result = args.get(args.size() - 1).toGlslUnwrapped(isVariable);
            for (int i = args.size() - 3; i >= 0; i -= 2) {
                result = "((" + args.get(i).toGlslUnwrapped(isVariable) + ") ? ("
                        + args.get(i + 1).toGlslUnwrapped(isVariable) + ") : (" + result + "))";
            }
            return result;
        }

        @Override
        void collectDependencies(Set<String> declaredDeps, Set<String> builtinDeps, boolean[] stateful, boolean[] cpuOnly) {
            for (Node arg : args) {
                arg.collectDependencies(declaredDeps, builtinDeps, stateful, cpuOnly);
            }
        }
    }

    static final class SmoothNode extends Node {
        final String stateId;
        final Node target;
        final Node fadeUp;
        final Node fadeDown;

        SmoothNode(String stateId, Node target, Node fadeUp, Node fadeDown) {
            super(ExprType.FLOAT);
            this.stateId = stateId;
            this.target = target;
            this.fadeUp = fadeUp;
            this.fadeDown = fadeDown;
        }

        @Override
        public Value eval(EvalContext ctx) {
            double t = target.eval(ctx).asDouble();
            double up = fadeUp == null ? 1.0 : fadeUp.eval(ctx).asDouble();
            double down = fadeDown == null ? up : fadeDown.eval(ctx).asDouble();
            return Value.ofFloat(ctx.smooth(stateId, t, up, down));
        }

        @Override
        public String toGlsl(Map<String, Boolean> isVariable) {
            throw new IllegalStateException("smooth() requires CPU evaluation");
        }

        @Override
        void collectDependencies(Set<String> declaredDeps, Set<String> builtinDeps, boolean[] stateful, boolean[] cpuOnly) {
            stateful[0] = true;
            cpuOnly[0] = true;
            target.collectDependencies(declaredDeps, builtinDeps, stateful, cpuOnly);
            if (fadeUp != null) fadeUp.collectDependencies(declaredDeps, builtinDeps, stateful, cpuOnly);
            if (fadeDown != null) fadeDown.collectDependencies(declaredDeps, builtinDeps, stateful, cpuOnly);
        }
    }

    static final class CallNode extends Node {
        final String fn;
        final List<Node> args;
        final boolean cpuOnlyFn;

        CallNode(String fn, List<Node> args, ExprType type, boolean cpuOnlyFn) {
            super(type);
            this.fn = fn;
            this.args = args;
            this.cpuOnlyFn = cpuOnlyFn;
        }

        @Override
        public Value eval(EvalContext ctx) {
            Value[] v = new Value[args.size()];
            for (int i = 0; i < args.size(); i++) {
                v[i] = args.get(i).eval(ctx);
            }
            switch (fn) {
                case "vec2":
                case "vec3":
                case "vec4":
                case "ivec2":
                case "ivec3":
                case "ivec4":
                case "bvec2":
                case "bvec3":
                case "bvec4":
                    return evalVecCtor(type, v);
                case "float":
                case "toFloat":
                    return Value.ofFloat(v[0].asDouble());
                case "int":
                case "toInt":
                    return Value.ofInt(v[0].asInt());
                case "bool":
                    return Value.ofBool(v[0].asBool());
                case "sin": return Value.ofFloat(Math.sin(v[0].asDouble()));
                case "cos": return Value.ofFloat(Math.cos(v[0].asDouble()));
                case "tan": return Value.ofFloat(Math.tan(v[0].asDouble()));
                case "asin": return Value.ofFloat(Math.asin(v[0].asDouble()));
                case "acos": return Value.ofFloat(Math.acos(v[0].asDouble()));
                case "atan": return v.length == 1
                        ? Value.ofFloat(Math.atan(v[0].asDouble()))
                        : Value.ofFloat(Math.atan2(v[0].asDouble(), v[1].asDouble()));
                case "atan2": return Value.ofFloat(Math.atan2(v[0].asDouble(), v[1].asDouble()));
                case "torad":
                case "radians": return Value.ofFloat(Math.toRadians(v[0].asDouble()));
                case "todeg":
                case "degrees": return Value.ofFloat(Math.toDegrees(v[0].asDouble()));
                case "pow": return Value.ofFloat(Math.pow(v[0].asDouble(), v[1].asDouble()));
                case "exp": return Value.ofFloat(Math.exp(v[0].asDouble()));
                case "exp2": return Value.ofFloat(Math.pow(2.0, v[0].asDouble()));
                case "exp10": return Value.ofFloat(Math.pow(10.0, v[0].asDouble()));
                case "log": return v.length == 1
                        ? Value.ofFloat(Math.log(v[0].asDouble()))
                        : Value.ofFloat(Math.log(v[1].asDouble()) / Math.log(v[0].asDouble()));
                case "log2": return Value.ofFloat(Math.log(v[0].asDouble()) / LN_OF_2);
                case "log10": return Value.ofFloat(Math.log10(v[0].asDouble()));
                case "sqrt": return Value.ofFloat(Math.sqrt(Math.max(0.0, v[0].asDouble())));
                case "inversesqrt": {
                    double x = v[0].asDouble();
                    return Value.ofFloat(x <= 0.0 ? 0.0 : 1.0 / Math.sqrt(x));
                }
                case "abs":
                    if (type == ExprType.INT) return Value.ofInt(Math.abs(v[0].intVal));
                    if (type == ExprType.FLOAT) return Value.ofFloat(Math.abs(v[0].asDouble()));
                    return mapUnaryVec(type, v[0], Math::abs);
                case "sign":
                case "signum":
                    return Value.ofFloat(Math.signum(v[0].asDouble()));
                case "floor":
                    if (type == ExprType.FLOAT) return Value.ofFloat(Math.floor(v[0].asDouble()));
                    return mapUnaryVec(type, v[0], Math::floor);
                case "ceil":
                    if (type == ExprType.FLOAT) return Value.ofFloat(Math.ceil(v[0].asDouble()));
                    return mapUnaryVec(type, v[0], Math::ceil);
                case "round":
                    return Value.ofFloat(Math.rint(v[0].asDouble()));
                case "frac":
                case "fract": {
                    double x = v[0].asDouble();
                    return Value.ofFloat(x - Math.floor(x));
                }
                case "random": {
                    if (v.length == 0) {
                        return Value.ofFloat(Math.random());
                    }
                    long seed = Double.doubleToLongBits(v[0].asDouble());
                    seed = (seed ^ (seed >>> 33)) * 0xff51afd7ed558ccdL;
                    seed = (seed ^ (seed >>> 33)) * 0xc4ceb9fe1a85ec53L;
                    seed = seed ^ (seed >>> 33);
                    return Value.ofFloat(((seed >>> 11) * 0x1.0p-53));
                }
                case "min":
                    if (type == ExprType.INT) {
                        int m = v[0].intVal;
                        for (int i = 1; i < v.length; i++) m = Math.min(m, v[i].intVal);
                        return Value.ofInt(m);
                    }
                    if (type == ExprType.FLOAT) {
                        double m = v[0].asDouble();
                        for (int i = 1; i < v.length; i++) m = Math.min(m, v[i].asDouble());
                        return Value.ofFloat(m);
                    }
                    return mapBinaryVec(type, v[0], v[1], Math::min);
                case "max":
                    if (type == ExprType.INT) {
                        int m = v[0].intVal;
                        for (int i = 1; i < v.length; i++) m = Math.max(m, v[i].intVal);
                        return Value.ofInt(m);
                    }
                    if (type == ExprType.FLOAT) {
                        double m = v[0].asDouble();
                        for (int i = 1; i < v.length; i++) m = Math.max(m, v[i].asDouble());
                        return Value.ofFloat(m);
                    }
                    return mapBinaryVec(type, v[0], v[1], Math::max);
                case "clamp":
                    if (type == ExprType.INT) {
                        return Value.ofInt(Math.max(v[1].intVal, Math.min(v[2].intVal, v[0].intVal)));
                    }
                    if (type == ExprType.FLOAT) {
                        return Value.ofFloat(Math.max(v[1].asDouble(), Math.min(v[2].asDouble(), v[0].asDouble())));
                    }
                    double[] clamped = new double[type.size];
                    for (int i = 0; i < type.size; i++) {
                        double x = v[0].components[i];
                        double lo = v[1].type.vector ? v[1].components[i] : v[1].asDouble();
                        double hi = v[2].type.vector ? v[2].components[i] : v[2].asDouble();
                        clamped[i] = Math.max(lo, Math.min(hi, x));
                    }
                    return Value.ofVector(type, clamped);
                case "mix":
                    if (type == ExprType.FLOAT) {
                        return Value.ofFloat(v[0].asDouble() + (v[1].asDouble() - v[0].asDouble()) * v[2].asDouble());
                    }
                    double[] mixed = new double[type.size];
                    for (int i = 0; i < type.size; i++) {
                        double a = v[0].components[i];
                        double b = v[1].components[i];
                        double t = v[2].type.vector ? v[2].components[i] : v[2].asDouble();
                        mixed[i] = a + (b - a) * t;
                    }
                    return Value.ofVector(type, mixed);
                case "step":
                case "edge":
                    if (type == ExprType.INT) {
                        return Value.ofInt(v[1].intVal < v[0].intVal ? 0 : 1);
                    }
                    return Value.ofFloat(v[1].asDouble() < v[0].asDouble() ? 0.0 : 1.0);
                case "smoothstep": {
                    double e0 = v[0].asDouble();
                    double e1 = v[1].asDouble();
                    double x = v[2].asDouble();
                    double denom = e1 - e0;
                    double t = denom == 0.0 ? 0.0 : Math.max(0.0, Math.min(1.0, (x - e0) / denom));
                    return Value.ofFloat(t * t * (3.0 - 2.0 * t));
                }
                case "fmod":
                    if (type == ExprType.INT) {
                        int d = v[1].intVal;
                        return Value.ofInt(d == 0 ? 0 : Math.floorMod(v[0].intVal, d));
                    }
                    double fb = v[1].asDouble();
                    if (fb == 0.0) return Value.ofFloat(0.0);
                    double fa = v[0].asDouble();
                    return Value.ofFloat(((fa % fb) + fb) % fb);
                case "mod": {
                    double b = v[1].asDouble();
                    if (b == 0.0) return Value.ofFloat(0.0);
                    double a = v[0].asDouble();
                    return Value.ofFloat(a - b * Math.floor(a / b));
                }
                case "between":
                    if (v[0].type == ExprType.INT && v[1].type == ExprType.INT && v[2].type == ExprType.INT) {
                        return Value.ofBool(v[0].intVal >= v[1].intVal && v[0].intVal <= v[2].intVal);
                    }
                    return Value.ofBool(v[0].asDouble() >= v[1].asDouble() && v[0].asDouble() <= v[2].asDouble());
                case "equals":
                    return Value.ofBool(Math.abs(v[0].asDouble() - v[1].asDouble()) <= v[2].asDouble());
                case "in": {
                    double x = v[0].asDouble();
                    for (int i = 1; i < v.length; i++) {
                        if (Math.abs(x - v[i].asDouble()) < 1e-6) {
                            return Value.ofBool(true);
                        }
                    }
                    return Value.ofBool(false);
                }
                case "dot": {
                    double sum = 0.0;
                    for (int i = 0; i < v[0].components.length; i++) {
                        sum += v[0].components[i] * v[1].components[i];
                    }
                    return Value.ofFloat(sum);
                }
                case "length": {
                    double sum = 0.0;
                    for (double c : v[0].components) sum += c * c;
                    return Value.ofFloat(Math.sqrt(sum));
                }
                case "distance": {
                    double sum = 0.0;
                    for (int i = 0; i < v[0].components.length; i++) {
                        double d = v[0].components[i] - v[1].components[i];
                        sum += d * d;
                    }
                    return Value.ofFloat(Math.sqrt(sum));
                }
                case "normalize": {
                    double sum = 0.0;
                    for (double c : v[0].components) sum += c * c;
                    double len = Math.sqrt(sum);
                    double[] out = new double[v[0].components.length];
                    for (int i = 0; i < out.length; i++) {
                        out[i] = len == 0.0 ? 0.0 : v[0].components[i] / len;
                    }
                    return Value.ofVector(type, out);
                }
                default:
                    throw new IllegalStateException("Unsupported function: " + fn);
            }
        }

        private static Value evalVecCtor(ExprType type, Value[] args) {
            int n = type.size;
            double[] out = new double[n];
            if (args.length == 1 && !args[0].type.vector) {
                Arrays.fill(out, args[0].asDouble());
                return Value.ofVector(type, out);
            }
            int idx = 0;
            for (Value arg : args) {
                if (arg.type.vector) {
                    for (double c : arg.components) {
                        if (idx < n) out[idx++] = c;
                    }
                } else {
                    if (idx < n) out[idx++] = arg.asDouble();
                }
            }
            return Value.ofVector(type, out);
        }

        private static Value mapUnaryVec(ExprType type, Value v, java.util.function.DoubleUnaryOperator op) {
            double[] out = new double[type.size];
            for (int i = 0; i < type.size; i++) {
                out[i] = op.applyAsDouble(v.components[i]);
            }
            return Value.ofVector(type, out);
        }

        private static Value mapBinaryVec(ExprType type, Value a, Value b, java.util.function.DoubleBinaryOperator op) {
            double[] out = new double[type.size];
            for (int i = 0; i < type.size; i++) {
                double av = a.type.vector ? a.components[i] : a.asDouble();
                double bv = b.type.vector ? b.components[i] : b.asDouble();
                out[i] = op.applyAsDouble(av, bv);
            }
            return Value.ofVector(type, out);
        }

        @Override
        public String toGlsl(Map<String, Boolean> isVariable) {
            if (fn.equals("clamp") && type.isFloatVector() && args.get(1).type != args.get(2).type) {
                String low = args.get(1).toGlsl(isVariable);
                String high = args.get(2).toGlsl(isVariable);
                if (!args.get(1).type.vector) low = type.glslName + "(" + low + ")";
                if (!args.get(2).type.vector) high = type.glslName + "(" + high + ")";
                return "clamp(" + args.get(0).toGlsl(isVariable) + ", " + low + ", " + high + ")";
            }
            if (fn.equals("frac")) {
                return "fract(" + args.get(0).toGlsl(isVariable) + ")";
            }
            if (fn.equals("signum")) {
                return "sign(" + args.get(0).toGlsl(isVariable) + ")";
            }
            if (fn.equals("torad")) {
                return "radians(" + args.get(0).toGlsl(isVariable) + ")";
            }
            if (fn.equals("todeg")) {
                return "degrees(" + args.get(0).toGlsl(isVariable) + ")";
            }
            if (fn.equals("atan2")) {
                return "atan(" + args.get(0).toGlsl(isVariable) + ", " + args.get(1).toGlsl(isVariable) + ")";
            }
            if (fn.equals("toFloat")) {
                return "float(" + args.get(0).toGlsl(isVariable) + ")";
            }
            if (fn.equals("toInt")) {
                return "int(" + args.get(0).toGlsl(isVariable) + ")";
            }
            if (fn.equals("edge")) {
                return "step(" + args.get(0).toGlsl(isVariable) + ", " + args.get(1).toGlsl(isVariable) + ")";
            }
            if ((fn.equals("min") || fn.equals("max")) && args.size() > 2) {
                String acc = fn + "(" + args.get(0).toGlsl(isVariable) + ", " + args.get(1).toGlsl(isVariable) + ")";
                for (int i = 2; i < args.size(); i++) {
                    acc = fn + "(" + acc + ", " + args.get(i).toGlsl(isVariable) + ")";
                }
                return acc;
            }
            StringBuilder sb = new StringBuilder(fn).append('(');
            for (int i = 0; i < args.size(); i++) {
                if (i > 0) sb.append(", ");
                sb.append(args.get(i).toGlsl(isVariable));
            }
            return sb.append(')').toString();
        }

        @Override
        void collectDependencies(Set<String> declaredDeps, Set<String> builtinDeps, boolean[] stateful, boolean[] cpuOnly) {
            if (fn.equals("random") && args.isEmpty()) {
                stateful[0] = true;
            }
            if (cpuOnlyFn) {
                cpuOnly[0] = true;
            }
            for (Node arg : args) {
                arg.collectDependencies(declaredDeps, builtinDeps, stateful, cpuOnly);
            }
        }
    }

    public static Value defaultValue(ExprType type) {
        switch (type) {
            case BOOL: return Value.ofBool(false);
            case INT: return Value.ofInt(0);
            case FLOAT: return Value.ofFloat(0.0);
            case VEC2: case IVEC2: case BVEC2: return Value.ofVector(type, 0, 0);
            case VEC3: case IVEC3: case BVEC3: return Value.ofVector(type, 0, 0, 0);
            case VEC4: case IVEC4: case BVEC4: return Value.ofVector(type, 0, 0, 0, 0);
            case MAT2: return Value.ofMatrix(type, new double[4]);
            case MAT3: return Value.ofMatrix(type, new double[9]);
            case MAT4: return Value.ofMatrix(type, new double[16]);
            default: return Value.ofFloat(0.0);
        }
    }

    public static double smoothStep(Double prev, double target, double fadeUp, double fadeDown, double dt) {
        if (prev == null) {
            return Double.isFinite(target) ? target : 0.0;
        }
        double fade = target > prev ? fadeUp : fadeDown;
        if (!Double.isFinite(fade) || fade <= 0.0) {
            return Double.isFinite(target) ? target : 0.0;
        }
        double halfLife = fade * 0.1;
        double decay = LN_OF_2 / halfLife;
        double alpha = 1.0 - Math.exp(-decay * Math.max(0.0, dt));
        double next = (1.0 - alpha) * prev + alpha * target;
        return Double.isFinite(next) ? next : 0.0;
    }

    public static final class ParsedDeclaration {
        public final String name;
        public final boolean uniform;
        public final ExprType type;
        public final String rawExpression;
        public final Node ast;
        public final Set<String> declaredDependencies;
        public final Set<String> builtinDependencies;
        public final boolean stateful;
        public final boolean directCpuOnly;

        ParsedDeclaration(String name, boolean uniform, ExprType type, String rawExpression, Node ast,
                          Set<String> declaredDependencies, Set<String> builtinDependencies,
                          boolean stateful, boolean directCpuOnly) {
            this.name = name;
            this.uniform = uniform;
            this.type = type;
            this.rawExpression = rawExpression;
            this.ast = ast;
            this.declaredDependencies = Collections.unmodifiableSet(declaredDependencies);
            this.builtinDependencies = Collections.unmodifiableSet(builtinDependencies);
            this.stateful = stateful;
            this.directCpuOnly = directCpuOnly;
        }
    }

    public static final class ResolvedGraph {
        public final List<ParsedDeclaration> ordered;
        public final Map<String, ParsedDeclaration> byName;
        public final Map<String, UpdateFrequency> frequencies;
        public final Set<String> cpuDeclarations;

        ResolvedGraph(List<ParsedDeclaration> ordered, Map<String, ParsedDeclaration> byName,
                      Map<String, UpdateFrequency> frequencies, Set<String> cpuDeclarations) {
            this.ordered = Collections.unmodifiableList(ordered);
            this.byName = Collections.unmodifiableMap(byName);
            this.frequencies = Collections.unmodifiableMap(frequencies);
            this.cpuDeclarations = Collections.unmodifiableSet(cpuDeclarations);
        }
    }

    public static final class RawDeclaration {
        public final String name;
        public final boolean uniform;
        public final ExprType type;
        public final String expression;

        public RawDeclaration(String name, boolean uniform, ExprType type, String expression) {
            this.name = name;
            this.uniform = uniform;
            this.type = type;
            this.expression = expression;
        }
    }

    public static ResolvedGraph resolveAll(List<RawDeclaration> rawDeclarations) throws IOException {
        Map<String, ExprType> declaredTypes = new LinkedHashMap<>();
        for (RawDeclaration raw : rawDeclarations) {
            if (isBuiltinConstant(raw.name)) {
                throw new IOException("Custom shader expression shadows built-in symbol: " + raw.name);
            }
            if (declaredTypes.containsKey(raw.name)) {
                throw new IOException("Duplicate custom shader expression: " + raw.name);
            }
            declaredTypes.put(raw.name, raw.type);
        }

        Map<String, ParsedDeclaration> parsed = new LinkedHashMap<>();
        for (RawDeclaration raw : rawDeclarations) {
            if (raw.expression.length() > 4096 || raw.expression.contains("//") || raw.expression.contains("/*")) {
                throw new IOException("Unsupported custom shader expression: " + raw.name);
            }
            Parser parser = new Parser(raw.name, raw.expression, declaredTypes);
            Node root = parser.parseAndCoerce(raw.type);
            Set<String> declaredDeps = new LinkedHashSet<>();
            Set<String> builtinDeps = new LinkedHashSet<>();
            boolean[] stateful = {false};
            boolean[] cpuOnly = {false};
            root.collectDependencies(declaredDeps, builtinDeps, stateful, cpuOnly);
            parsed.put(raw.name, new ParsedDeclaration(raw.name, raw.uniform, raw.type, raw.expression, root,
                    declaredDeps, builtinDeps, stateful[0], cpuOnly[0]));
        }

        // Stable topological sort preserving declaration order among ready nodes.
        List<ParsedDeclaration> ordered = new ArrayList<>(parsed.size());
        Map<String, Integer> state = new HashMap<>(); // 0=unvisited, 1=visiting, 2=visited
        Deque<String> path = new ArrayDeque<>();
        for (String name : parsed.keySet()) {
            topoVisit(name, parsed, state, path, ordered);
        }

        // Compute transitive update frequencies and CPU-only flags in topological order.
        Map<String, UpdateFrequency> frequencies = new LinkedHashMap<>();
        Set<String> cpuDeclarations = new LinkedHashSet<>();
        for (ParsedDeclaration decl : ordered) {
            UpdateFrequency freq = decl.stateful ? UpdateFrequency.PER_FRAME : UpdateFrequency.CONST;
            boolean needsCpu = decl.directCpuOnly;
            for (String builtin : decl.builtinDependencies) {
                InputSpec spec = BUILTIN_INPUTS.get(builtin);
                if (spec != null) {
                    freq = UpdateFrequency.combine(freq, spec.frequency);
                    if (!spec.glslAvailable) {
                        needsCpu = true;
                    }
                }
            }
            for (String dep : decl.declaredDependencies) {
                freq = UpdateFrequency.combine(freq, frequencies.get(dep));
                if (cpuDeclarations.contains(dep)) {
                    needsCpu = true;
                }
            }
            frequencies.put(decl.name, freq);
            if (needsCpu) {
                cpuDeclarations.add(decl.name);
            }
        }

        return new ResolvedGraph(ordered, parsed, frequencies, cpuDeclarations);
    }

    private static void topoVisit(String name, Map<String, ParsedDeclaration> parsed, Map<String, Integer> state,
                                  Deque<String> path, List<ParsedDeclaration> ordered) throws IOException {
        Integer st = state.get(name);
        if (st != null && st == 2) {
            return;
        }
        if (st != null && st == 1) {
            List<String> chain = new ArrayList<>();
            boolean started = false;
            for (String node : path) {
                if (node.equals(name)) started = true;
                if (started) chain.add(node);
            }
            chain.add(name);
            throw new IOException("Custom shader expression cycle detected: " + String.join(" -> ", chain));
        }
        if (path.size() >= 64) {
            throw new IOException("Custom shader expression cycle or nesting limit: " + name);
        }
        state.put(name, 1);
        path.addLast(name);
        ParsedDeclaration decl = parsed.get(name);
        for (String dep : decl.declaredDependencies) {
            if (parsed.containsKey(dep)) {
                topoVisit(dep, parsed, state, path, ordered);
            }
        }
        path.removeLast();
        state.put(name, 2);
        ordered.add(decl);
    }

    public static final class GraphEvaluator {
        private final ResolvedGraph graph;
        private final Map<String, Double> smoothState = new HashMap<>();
        private final Map<String, Value> cachedValues = new LinkedHashMap<>();
        private final Map<String, Integer> evalCounts = new LinkedHashMap<>();
        private boolean initialized;
        private long lastTickId = Long.MIN_VALUE;

        public GraphEvaluator(ResolvedGraph graph) {
            this.graph = graph;
        }

        public void reset() {
            smoothState.clear();
            cachedValues.clear();
            evalCounts.clear();
            initialized = false;
            lastTickId = Long.MIN_VALUE;
        }

        public Map<String, Value> evaluateFrame(Map<String, Value> inputs, double frameTime, long tickId) {
            double dt = Math.max(0.0, Math.min(1.0, frameTime));
            boolean newTick = !initialized || tickId != lastTickId;
            EvalContext ctx = new EvalContext() {
                @Override
                public Value getInput(String name) {
                    Value cached = cachedValues.get(name);
                    if (cached != null) return cached;
                    return inputs.get(name);
                }

                @Override
                public double smooth(String stateId, double target, double fadeUp, double fadeDown) {
                    Double prev = smoothState.get(stateId);
                    double next = smoothStep(prev, target, fadeUp, fadeDown, dt);
                    smoothState.put(stateId, next);
                    return next;
                }
            };
            for (ParsedDeclaration decl : graph.ordered) {
                UpdateFrequency freq = graph.frequencies.get(decl.name);
                boolean shouldEval = !initialized
                        || freq == UpdateFrequency.PER_FRAME
                        || (freq == UpdateFrequency.PER_TICK && newTick);
                if (shouldEval) {
                    Value val = decl.ast.eval(ctx).coerceTo(decl.type);
                    cachedValues.put(decl.name, val);
                    evalCounts.put(decl.name, evalCounts.getOrDefault(decl.name, 0) + 1);
                }
            }
            initialized = true;
            lastTickId = tickId;
            return Collections.unmodifiableMap(cachedValues);
        }

        public int evaluationCount(String name) {
            return evalCounts.getOrDefault(name, 0);
        }

        public Set<String> smoothStateIds() {
            return Collections.unmodifiableSet(smoothState.keySet());
        }
    }

    // ---- Lexer & Recursive-Descent Parser ----

    private static final class Parser {
        private final String owner;
        private final String s;
        private final Map<String, ExprType> declaredTypes;
        private int pos;
        private int smoothCounter;

        Parser(String owner, String s, Map<String, ExprType> declaredTypes) {
            this.owner = owner;
            this.s = s;
            this.declaredTypes = declaredTypes;
        }

        Node parseAndCoerce(ExprType expected) throws IOException {
            Node expr = parseOr(0);
            skipWs();
            if (pos != s.length()) {
                throw new IOException("Unexpected token in custom shader expression " + owner + ": " + s.substring(pos));
            }
            return coerceOrFail(expr, expected, "declaration " + owner);
        }

        private void skipWs() {
            while (pos < s.length() && Character.isWhitespace(s.charAt(pos))) {
                pos++;
            }
        }

        private boolean take(String tok) {
            skipWs();
            if (!s.startsWith(tok, pos)) {
                return false;
            }
            if (tok.length() == 1 && pos + 1 < s.length()) {
                char next = s.charAt(pos + 1);
                if ((tok.equals("<") || tok.equals(">") || tok.equals("!") || tok.equals("=")) && next == '=') {
                    return false;
                }
                if (tok.equals("&") && next == '&') return false;
                if (tok.equals("|") && next == '|') return false;
            }
            pos += tok.length();
            return true;
        }

        private Node parseOr(int depth) throws IOException {
            checkDepth(depth);
            Node left = parseAnd(depth + 1);
            while (take("||")) {
                Node right = parseAnd(depth + 1);
                requireBool(left, "||");
                requireBool(right, "||");
                left = new BinaryNode("||", left, right, ExprType.BOOL);
            }
            return left;
        }

        private Node parseAnd(int depth) throws IOException {
            checkDepth(depth);
            Node left = parseEq(depth + 1);
            while (take("&&")) {
                Node right = parseEq(depth + 1);
                requireBool(left, "&&");
                requireBool(right, "&&");
                left = new BinaryNode("&&", left, right, ExprType.BOOL);
            }
            return left;
        }

        private Node parseEq(int depth) throws IOException {
            checkDepth(depth);
            Node left = parseRel(depth + 1);
            while (true) {
                String op = take("==") ? "==" : take("!=") ? "!=" : null;
                if (op == null) return left;
                Node right = parseRel(depth + 1);
                ExprType common = unifyComparable(left.type, right.type, op);
                left = new BinaryNode(op, coerceOrFail(left, common, op), coerceOrFail(right, common, op), ExprType.BOOL);
            }
        }

        private Node parseRel(int depth) throws IOException {
            checkDepth(depth);
            Node left = parseAdd(depth + 1);
            while (true) {
                String op = take("<=") ? "<=" : take(">=") ? ">=" : take("<") ? "<" : take(">") ? ">" : null;
                if (op == null) return left;
                Node right = parseAdd(depth + 1);
                if (!left.type.isNumericScalar() || !right.type.isNumericScalar()) {
                    throw new IOException("Operator " + op + " requires numeric operands in " + owner
                            + ", got " + left.type.glslName + " and " + right.type.glslName);
                }
                ExprType common = (left.type == ExprType.FLOAT || right.type == ExprType.FLOAT) ? ExprType.FLOAT : ExprType.INT;
                left = new BinaryNode(op, coerceOrFail(left, common, op), coerceOrFail(right, common, op), ExprType.BOOL);
            }
        }

        private Node parseAdd(int depth) throws IOException {
            checkDepth(depth);
            Node left = parseMul(depth + 1);
            while (true) {
                String op = take("+") ? "+" : take("-") ? "-" : null;
                if (op == null) return left;
                Node right = parseMul(depth + 1);
                left = makeArithmetic(op, left, right);
            }
        }

        private Node parseMul(int depth) throws IOException {
            checkDepth(depth);
            Node left = parseUnary(depth + 1);
            while (true) {
                String op = take("*") ? "*" : take("/") ? "/" : take("%") ? "%" : null;
                if (op == null) return left;
                Node right = parseUnary(depth + 1);
                left = makeArithmetic(op, left, right);
            }
        }

        private Node makeArithmetic(String op, Node left, Node right) throws IOException {
            if (left.type.isNumericScalar() && right.type.isNumericScalar()) {
                ExprType res = (left.type == ExprType.FLOAT || right.type == ExprType.FLOAT) ? ExprType.FLOAT : ExprType.INT;
                return new BinaryNode(op, coerceOrFail(left, res, op), coerceOrFail(right, res, op), res);
            }
            if ((left.type.isFloatVector() || left.type.isIntVector()) && right.type.isNumericScalar()) {
                ExprType vec = left.type.isIntVector() && right.type == ExprType.FLOAT
                        ? ExprType.vectorOf(ExprType.FLOAT, left.type.size) : left.type;
                ExprType scalar = vec.elementType();
                return new BinaryNode(op, coerceOrFail(left, vec, op), coerceOrFail(right, scalar, op), vec);
            }
            if (left.type.isNumericScalar() && (right.type.isFloatVector() || right.type.isIntVector())) {
                ExprType vec = right.type.isIntVector() && left.type == ExprType.FLOAT
                        ? ExprType.vectorOf(ExprType.FLOAT, right.type.size) : right.type;
                ExprType scalar = vec.elementType();
                return new BinaryNode(op, coerceOrFail(left, scalar, op), coerceOrFail(right, vec, op), vec);
            }
            if ((left.type.isFloatVector() || left.type.isIntVector())
                    && (right.type.isFloatVector() || right.type.isIntVector())
                    && left.type.size == right.type.size) {
                ExprType vec = (left.type.isFloatVector() || right.type.isFloatVector())
                        ? ExprType.vectorOf(ExprType.FLOAT, left.type.size) : left.type;
                return new BinaryNode(op, coerceOrFail(left, vec, op), coerceOrFail(right, vec, op), vec);
            }
            throw new IOException("Incompatible types for operator " + op + " in " + owner
                    + ": " + left.type.glslName + " and " + right.type.glslName);
        }

        private Node parseUnary(int depth) throws IOException {
            checkDepth(depth);
            if (take("!")) {
                Node inner = parseUnary(depth + 1);
                requireBool(inner, "!");
                return new UnaryNode("!", inner, ExprType.BOOL);
            }
            if (take("-")) {
                Node inner = parseUnary(depth + 1);
                if (!inner.type.isNumericScalar() && !inner.type.isFloatVector() && !inner.type.isIntVector()) {
                    throw new IOException("Unary '-' requires numeric/vector operand in " + owner + ", got " + inner.type.glslName);
                }
                return new UnaryNode("-", inner, inner.type);
            }
            if (take("+")) {
                Node inner = parseUnary(depth + 1);
                if (!inner.type.isNumericScalar() && !inner.type.isFloatVector() && !inner.type.isIntVector()) {
                    throw new IOException("Unary '+' requires numeric/vector operand in " + owner + ", got " + inner.type.glslName);
                }
                return new UnaryNode("+", inner, inner.type);
            }
            return parsePostfix(depth + 1);
        }

        private Node parsePostfix(int depth) throws IOException {
            checkDepth(depth);
            Node node = parsePrimary(depth + 1);
            while (true) {
                skipWs();
                if (pos < s.length() && s.charAt(pos) == '.') {
                    pos++;
                    int start = pos;
                    while (pos < s.length() && (Character.isLetterOrDigit(s.charAt(pos)) || s.charAt(pos) == '_')) {
                        pos++;
                    }
                    String selector = s.substring(start, pos);
                    if (selector.isEmpty()) {
                        throw new IOException("Empty member selector in " + owner);
                    }
                    node = resolveMember(node, selector);
                } else {
                    return node;
                }
            }
        }

        private Node resolveMember(Node target, String selector) throws IOException {
            if (target.type.matrix) {
                if (selector.length() != 1) {
                    throw new IOException("Invalid matrix selector ." + selector + " on " + target.type.glslName + " in " + owner);
                }
                int col = singleComponentIndex(selector.charAt(0));
                if (col < 0 || col >= target.type.size) {
                    throw new IOException("Out-of-range matrix selector ." + selector + " on " + target.type.glslName + " in " + owner);
                }
                ExprType colType = ExprType.vectorOf(ExprType.FLOAT, target.type.size);
                return new MemberNode(target, selector, new int[] {col}, colType, true);
            }
            if (!target.type.vector) {
                throw new IOException("Cannot apply selector ." + selector + " to scalar type " + target.type.glslName + " in " + owner);
            }
            if (selector.length() > 4) {
                throw new IOException("Swizzle ." + selector + " exceeds 4 components in " + owner);
            }
            int family = -1; // 0=xyzw, 1=rgba, 2=stpq, 3=0123
            int[] indices = new int[selector.length()];
            for (int i = 0; i < selector.length(); i++) {
                char c = selector.charAt(i);
                int f;
                int idx;
                switch (c) {
                    case 'x': f = 0; idx = 0; break;
                    case 'y': f = 0; idx = 1; break;
                    case 'z': f = 0; idx = 2; break;
                    case 'w': f = 0; idx = 3; break;
                    case 'r': f = 1; idx = 0; break;
                    case 'g': f = 1; idx = 1; break;
                    case 'b': f = 1; idx = 2; break;
                    case 'a': f = 1; idx = 3; break;
                    case 's': f = 2; idx = 0; break;
                    case 't': f = 2; idx = 1; break;
                    case 'p': f = 2; idx = 2; break;
                    case 'q': f = 2; idx = 3; break;
                    case '0': f = 3; idx = 0; break;
                    case '1': f = 3; idx = 1; break;
                    case '2': f = 3; idx = 2; break;
                    case '3': f = 3; idx = 3; break;
                    default:
                        throw new IOException("Invalid swizzle component ." + selector + " on " + target.type.glslName + " in " + owner);
                }
                if (selector.length() > 1 && f == 3) {
                    throw new IOException("Invalid numeric multi-swizzle ." + selector + " in " + owner);
                }
                if (family == -1) {
                    family = f;
                } else if (family != f) {
                    throw new IOException("Mixed swizzle sets ." + selector + " in " + owner);
                }
                if (idx >= target.type.size) {
                    throw new IOException("Swizzle ." + selector + " out of range for " + target.type.glslName + " in " + owner);
                }
                indices[i] = idx;
            }
            ExprType resultType = ExprType.vectorOf(target.type.elementType(), indices.length);
            return new MemberNode(target, selector, indices, resultType, false);
        }

        private static int singleComponentIndex(char c) {
            switch (c) {
                case '0': case 'x': case 'r': case 's': return 0;
                case '1': case 'y': case 'g': case 't': return 1;
                case '2': case 'z': case 'b': case 'p': return 2;
                case '3': case 'w': case 'a': case 'q': return 3;
                default: return -1;
            }
        }

        private Node parsePrimary(int depth) throws IOException {
            checkDepth(depth);
            skipWs();
            if (take("(")) {
                Node inner = parseOr(depth + 1);
                if (!take(")")) {
                    throw new IOException("Missing closing parenthesis in custom shader expression " + owner);
                }
                return inner;
            }
            if (pos >= s.length()) {
                throw new IOException("Unexpected end of custom shader expression " + owner);
            }
            char c = s.charAt(pos);
            if (Character.isDigit(c) || (c == '.' && pos + 1 < s.length() && Character.isDigit(s.charAt(pos + 1)))) {
                return parseNumber();
            }
            if (Character.isLetter(c) || c == '_') {
                int start = pos;
                while (pos < s.length() && (Character.isLetterOrDigit(s.charAt(pos)) || s.charAt(pos) == '_')) {
                    pos++;
                }
                String ident = s.substring(start, pos);
                if (take("(")) {
                    List<Node> args = new ArrayList<>();
                    if (!take(")")) {
                        do {
                            args.add(parseOr(depth + 1));
                        } while (take(","));
                        if (!take(")")) {
                            throw new IOException("Missing closing parenthesis in call to " + ident + " in " + owner);
                        }
                    }
                    return resolveFunction(ident, args);
                }
                if (ident.equals("true")) return new LiteralNode(Value.ofBool(true), "true");
                if (ident.equals("false")) return new LiteralNode(Value.ofBool(false), "false");
                if (ident.equals("PI")) return new VarNode("PI", ExprType.FLOAT, false, true);
                if (ident.startsWith("BIOME_")) return new VarNode(ident, ExprType.INT, false, true);
                if (declaredTypes.containsKey(ident)) {
                    return new VarNode(ident, declaredTypes.get(ident), true, false);
                }
                InputSpec builtin = BUILTIN_INPUTS.get(ident);
                if (builtin != null) {
                    return new VarNode(ident, builtin.type, false, false);
                }
                throw new IOException("Unknown symbol in custom shader expression " + owner + ": " + ident);
            }
            throw new IOException("Unexpected token '" + c + "' in custom shader expression " + owner);
        }

        private Node parseNumber() throws IOException {
            int start = pos;
            boolean isFloat = false;
            if (s.startsWith("0x", pos) || s.startsWith("0X", pos)) {
                pos += 2;
                int hexStart = pos;
                while (pos < s.length() && Character.digit(s.charAt(pos), 16) >= 0) {
                    pos++;
                }
                if (pos == hexStart) {
                    throw new IOException("Invalid hex literal in " + owner);
                }
                int val = (int) Long.parseLong(s.substring(hexStart, pos), 16);
                return new LiteralNode(Value.ofInt(val), Integer.toString(val));
            }
            while (pos < s.length() && Character.isDigit(s.charAt(pos))) pos++;
            if (pos < s.length() && s.charAt(pos) == '.') {
                // Distinguish float literal `1.0` from something invalid; after a number, `.` is decimal point.
                isFloat = true;
                pos++;
                while (pos < s.length() && Character.isDigit(s.charAt(pos))) pos++;
            }
            if (pos < s.length() && (s.charAt(pos) == 'e' || s.charAt(pos) == 'E')) {
                isFloat = true;
                pos++;
                if (pos < s.length() && (s.charAt(pos) == '+' || s.charAt(pos) == '-')) pos++;
                int expStart = pos;
                while (pos < s.length() && Character.isDigit(s.charAt(pos))) pos++;
                if (pos == expStart) {
                    throw new IOException("Invalid scientific literal in " + owner);
                }
            }
            String num = s.substring(start, pos);
            if (pos < s.length() && (s.charAt(pos) == 'f' || s.charAt(pos) == 'F')) {
                isFloat = true;
                pos++;
            }
            try {
                if (isFloat) {
                    return new LiteralNode(Value.ofFloat(Double.parseDouble(num)), num);
                }
                try {
                    return new LiteralNode(Value.ofInt(Integer.parseInt(num)), num);
                } catch (NumberFormatException overflow) {
                    return new LiteralNode(Value.ofFloat(Double.parseDouble(num)), num);
                }
            } catch (NumberFormatException e) {
                throw new IOException("Invalid numeric literal '" + num + "' in " + owner, e);
            }
        }

        private Node resolveFunction(String fn, List<Node> args) throws IOException {
            int n = args.size();
            switch (fn) {
                case "if": {
                    if (n < 3 || (n % 2) == 0) {
                        throw badSig(fn, args);
                    }
                    ExprType resultType = null;
                    for (int i = 0; i < n - 1; i += 2) {
                        requireBool(args.get(i), "if()");
                        resultType = resultType == null
                                ? args.get(i + 1).type
                                : unifyValueTypes(resultType, args.get(i + 1).type, "if()");
                    }
                    resultType = unifyValueTypes(resultType, args.get(n - 1).type, "if()");
                    List<Node> coerced = new ArrayList<>(n);
                    for (int i = 0; i < n; i++) {
                        if (i < n - 1 && (i % 2) == 0) {
                            coerced.add(args.get(i));
                        } else {
                            coerced.add(coerceOrFail(args.get(i), resultType, "if()"));
                        }
                    }
                    return new IfNode(coerced, resultType);
                }
                case "smooth": {
                    if (n < 1 || n > 4) {
                        throw badSig(fn, args);
                    }
                    for (Node a : args) {
                        if (!a.type.isNumericScalar()) {
                            throw badSig(fn, args);
                        }
                    }
                    String stateId = owner + "#" + (smoothCounter++);
                    if (n == 1) {
                        return new SmoothNode(stateId, coerceOrFail(args.get(0), ExprType.FLOAT, fn), null, null);
                    }
                    if (n == 2) {
                        boolean hasId = isConstantNumeric(args.get(0)) && !isConstantNumeric(args.get(1));
                        if (hasId) {
                            return new SmoothNode(stateId, coerceOrFail(args.get(1), ExprType.FLOAT, fn), null, null);
                        }
                        return new SmoothNode(stateId,
                                coerceOrFail(args.get(0), ExprType.FLOAT, fn),
                                coerceOrFail(args.get(1), ExprType.FLOAT, fn), null);
                    }
                    if (n == 3) {
                        boolean hasId = isConstantNumeric(args.get(0)) && !isConstantNumeric(args.get(1));
                        if (hasId) {
                            return new SmoothNode(stateId,
                                    coerceOrFail(args.get(1), ExprType.FLOAT, fn),
                                    coerceOrFail(args.get(2), ExprType.FLOAT, fn), null);
                        }
                        return new SmoothNode(stateId,
                                coerceOrFail(args.get(0), ExprType.FLOAT, fn),
                                coerceOrFail(args.get(1), ExprType.FLOAT, fn),
                                coerceOrFail(args.get(2), ExprType.FLOAT, fn));
                    }
                    // n == 4: smooth(id, target, fadeUp, fadeDown)
                    if (!isConstantNumeric(args.get(0))) {
                        throw badSig(fn, args);
                    }
                    return new SmoothNode(stateId,
                            coerceOrFail(args.get(1), ExprType.FLOAT, fn),
                            coerceOrFail(args.get(2), ExprType.FLOAT, fn),
                            coerceOrFail(args.get(3), ExprType.FLOAT, fn));
                }
                case "sin": case "cos": case "tan": case "asin": case "acos":
                case "torad": case "todeg": case "radians": case "degrees":
                case "exp": case "exp2": case "exp10": case "log2": case "log10":
                case "sqrt": case "inversesqrt": case "sign": case "signum":
                case "round": case "frac": case "fract": {
                    if (n != 1 || !args.get(0).type.isNumericScalar()) throw badSig(fn, args);
                    boolean cpu = fn.equals("exp10") || fn.equals("log10") || fn.equals("round");
                    return new CallNode(fn, Collections.singletonList(coerceOrFail(args.get(0), ExprType.FLOAT, fn)),
                            ExprType.FLOAT, cpu);
                }
                case "random": {
                    if (n == 0) {
                        return new CallNode(fn, Collections.emptyList(), ExprType.FLOAT, true);
                    }
                    if (n == 1 && args.get(0).type.isNumericScalar()) {
                        return new CallNode(fn, Collections.singletonList(coerceOrFail(args.get(0), ExprType.FLOAT, fn)),
                                ExprType.FLOAT, true);
                    }
                    throw badSig(fn, args);
                }
                case "atan": {
                    if ((n != 1 && n != 2)) throw badSig(fn, args);
                    return floatCall(fn, args, false);
                }
                case "atan2": case "pow": case "mod": {
                    if (n != 2) throw badSig(fn, args);
                    return floatCall(fn, args, false);
                }
                case "log": {
                    if (n != 1 && n != 2) throw badSig(fn, args);
                    return floatCall(fn, args, n == 2);
                }
                case "fmod": {
                    if (n != 2 || !args.get(0).type.isNumericScalar() || !args.get(1).type.isNumericScalar()) {
                        throw badSig(fn, args);
                    }
                    ExprType t = (args.get(0).type == ExprType.FLOAT || args.get(1).type == ExprType.FLOAT)
                            ? ExprType.FLOAT : ExprType.INT;
                    return new CallNode(fn, Arrays.asList(coerceOrFail(args.get(0), t, fn), coerceOrFail(args.get(1), t, fn)),
                            t, true);
                }
                case "abs": {
                    if (n != 1) throw badSig(fn, args);
                    ExprType t = args.get(0).type;
                    if (t == ExprType.INT || t == ExprType.FLOAT || t.isFloatVector()) {
                        return new CallNode(fn, args, t, false);
                    }
                    throw badSig(fn, args);
                }
                case "floor": case "ceil": {
                    if (n != 1) throw badSig(fn, args);
                    ExprType t = args.get(0).type;
                    if (t.isNumericScalar()) {
                        return new CallNode(fn, Collections.singletonList(coerceOrFail(args.get(0), ExprType.FLOAT, fn)),
                                ExprType.FLOAT, false);
                    }
                    if (t.isFloatVector()) {
                        return new CallNode(fn, args, t, false);
                    }
                    throw badSig(fn, args);
                }
                case "min": case "max": {
                    if (n < 2 || n > 16) throw badSig(fn, args);
                    if (n == 2 && args.get(0).type.isFloatVector() && args.get(1).type.isFloatVector()
                            && args.get(0).type == args.get(1).type) {
                        return new CallNode(fn, args, args.get(0).type, false);
                    }
                    ExprType common = ExprType.INT;
                    for (Node a : args) {
                        if (!a.type.isNumericScalar()) throw badSig(fn, args);
                        if (a.type == ExprType.FLOAT) common = ExprType.FLOAT;
                    }
                    List<Node> coerced = new ArrayList<>(n);
                    for (Node a : args) coerced.add(coerceOrFail(a, common, fn));
                    return new CallNode(fn, coerced, common, false);
                }
                case "clamp": {
                    if (n != 3) throw badSig(fn, args);
                    ExprType t0 = args.get(0).type;
                    if (t0.isNumericScalar() && args.get(1).type.isNumericScalar() && args.get(2).type.isNumericScalar()) {
                        ExprType common = (t0 == ExprType.FLOAT || args.get(1).type == ExprType.FLOAT
                                || args.get(2).type == ExprType.FLOAT) ? ExprType.FLOAT : ExprType.INT;
                        return new CallNode(fn, Arrays.asList(
                                coerceOrFail(args.get(0), common, fn),
                                coerceOrFail(args.get(1), common, fn),
                                coerceOrFail(args.get(2), common, fn)), common, false);
                    }
                    if (t0.isFloatVector()
                            && (args.get(1).type == t0 || args.get(1).type.isNumericScalar())
                            && (args.get(2).type == t0 || args.get(2).type.isNumericScalar())) {
                        return new CallNode(fn, Arrays.asList(
                                args.get(0),
                                args.get(1).type.isNumericScalar() ? coerceOrFail(args.get(1), ExprType.FLOAT, fn) : args.get(1),
                                args.get(2).type.isNumericScalar() ? coerceOrFail(args.get(2), ExprType.FLOAT, fn) : args.get(2)),
                                t0, false);
                    }
                    throw badSig(fn, args);
                }
                case "mix": {
                    if (n != 3) throw badSig(fn, args);
                    ExprType t0 = args.get(0).type;
                    if (t0.isNumericScalar() && args.get(1).type.isNumericScalar() && args.get(2).type.isNumericScalar()) {
                        return floatCall(fn, args, false);
                    }
                    if (t0.isFloatVector() && args.get(1).type == t0
                            && (args.get(2).type == t0 || args.get(2).type.isNumericScalar())) {
                        return new CallNode(fn, Arrays.asList(
                                args.get(0), args.get(1),
                                args.get(2).type.isNumericScalar() ? coerceOrFail(args.get(2), ExprType.FLOAT, fn) : args.get(2)),
                                t0, false);
                    }
                    throw badSig(fn, args);
                }
                case "step": case "edge": {
                    if (n != 2 || !args.get(0).type.isNumericScalar() || !args.get(1).type.isNumericScalar()) {
                        throw badSig(fn, args);
                    }
                    ExprType t = (args.get(0).type == ExprType.FLOAT || args.get(1).type == ExprType.FLOAT)
                            ? ExprType.FLOAT : ExprType.INT;
                    return new CallNode(fn, Arrays.asList(coerceOrFail(args.get(0), t, fn), coerceOrFail(args.get(1), t, fn)),
                            t, t == ExprType.INT);
                }
                case "smoothstep": {
                    if (n != 3) throw badSig(fn, args);
                    return floatCall(fn, args, false);
                }
                case "between": {
                    if (n != 3 || !args.get(0).type.isNumericScalar()
                            || !args.get(1).type.isNumericScalar() || !args.get(2).type.isNumericScalar()) {
                        throw badSig(fn, args);
                    }
                    return new CallNode(fn, args, ExprType.BOOL, true);
                }
                case "equals": {
                    if (n != 3 || !args.get(0).type.isNumericScalar()
                            || !args.get(1).type.isNumericScalar() || !args.get(2).type.isNumericScalar()) {
                        throw badSig(fn, args);
                    }
                    return new CallNode(fn, Arrays.asList(
                            coerceOrFail(args.get(0), ExprType.FLOAT, fn),
                            coerceOrFail(args.get(1), ExprType.FLOAT, fn),
                            coerceOrFail(args.get(2), ExprType.FLOAT, fn)), ExprType.BOOL, true);
                }
                case "in": {
                    if (n < 2 || n > 32) throw badSig(fn, args);
                    for (Node a : args) {
                        if (!a.type.isNumericScalar()) throw badSig(fn, args);
                    }
                    return new CallNode(fn, args, ExprType.BOOL, true);
                }
                case "dot": case "distance": {
                    if (n != 2 || !args.get(0).type.isFloatVector() || args.get(0).type != args.get(1).type) {
                        throw badSig(fn, args);
                    }
                    return new CallNode(fn, args, ExprType.FLOAT, false);
                }
                case "length": {
                    if (n != 1 || !args.get(0).type.isFloatVector()) throw badSig(fn, args);
                    return new CallNode(fn, args, ExprType.FLOAT, false);
                }
                case "normalize": {
                    if (n != 1 || !args.get(0).type.isFloatVector()) throw badSig(fn, args);
                    return new CallNode(fn, args, args.get(0).type, false);
                }
                case "vec2": case "vec3": case "vec4":
                case "ivec2": case "ivec3": case "ivec4":
                case "bvec2": case "bvec3": case "bvec4":
                    return resolveVecConstructor(fn, ExprType.fromName(fn), args);
                case "float": case "toFloat": {
                    if (n != 1 || !args.get(0).type.isNumericScalar()) throw badSig(fn, args);
                    return new CallNode(fn, args, ExprType.FLOAT, false);
                }
                case "int": case "toInt": {
                    if (n != 1 || !args.get(0).type.isNumericScalar()) throw badSig(fn, args);
                    return new CallNode(fn, args, ExprType.INT, false);
                }
                case "bool": {
                    if (n != 1 || (args.get(0).type != ExprType.BOOL && !args.get(0).type.isNumericScalar())) {
                        throw badSig(fn, args);
                    }
                    return new CallNode(fn, args, ExprType.BOOL, false);
                }
                default:
                    throw new IOException("Unsupported custom shader function: " + fn);
            }
        }

        private Node resolveVecConstructor(String fn, ExprType target, List<Node> args) throws IOException {
            if (args.isEmpty()) throw badSig(fn, args);
            ExprType elem = target.elementType();
            if (args.size() == 1 && !args.get(0).type.vector) {
                Node c = coerceOrFail(args.get(0), elem, fn);
                return new CallNode(fn, Collections.singletonList(c), target, false);
            }
            int total = 0;
            List<Node> coerced = new ArrayList<>(args.size());
            for (Node a : args) {
                if (a.type.matrix) throw badSig(fn, args);
                if (a.type.vector) {
                    ExprType targetVec = ExprType.vectorOf(elem, a.type.size);
                    coerced.add(coerceOrFail(a, targetVec, fn));
                    total += a.type.size;
                } else {
                    coerced.add(coerceOrFail(a, elem, fn));
                    total += 1;
                }
            }
            if (total != target.size) {
                throw badSig(fn, args);
            }
            return new CallNode(fn, coerced, target, false);
        }

        private Node floatCall(String fn, List<Node> args, boolean cpuOnly) throws IOException {
            List<Node> coerced = new ArrayList<>(args.size());
            for (Node a : args) {
                if (!a.type.isNumericScalar()) throw badSig(fn, args);
                coerced.add(coerceOrFail(a, ExprType.FLOAT, fn));
            }
            return new CallNode(fn, coerced, ExprType.FLOAT, cpuOnly);
        }

        private static boolean isConstantNumeric(Node node) {
            if (node instanceof LiteralNode) return node.type.isNumericScalar();
            if (node instanceof UnaryNode) {
                UnaryNode u = (UnaryNode) node;
                return (u.op.equals("-") || u.op.equals("+")) && isConstantNumeric(u.operand);
            }
            return false;
        }

        private IOException badSig(String fn, List<Node> args) {
            StringBuilder sig = new StringBuilder(fn).append('(');
            for (int i = 0; i < args.size(); i++) {
                if (i > 0) sig.append(", ");
                sig.append(args.get(i).type.glslName);
            }
            sig.append(')');
            return new IOException("Unsupported custom shader function signature: " + sig + " in " + owner);
        }

        private void requireBool(Node node, String context) throws IOException {
            if (node.type != ExprType.BOOL) {
                throw new IOException("Expected bool for " + context + " in " + owner + ", got " + node.type.glslName);
            }
        }

        private ExprType unifyComparable(ExprType a, ExprType b, String op) throws IOException {
            if (a == b && !a.matrix) return a;
            if (a.isNumericScalar() && b.isNumericScalar()) return ExprType.FLOAT;
            if ((a.isFloatVector() || a.isIntVector()) && (b.isFloatVector() || b.isIntVector()) && a.size == b.size) {
                return ExprType.vectorOf(ExprType.FLOAT, a.size);
            }
            throw new IOException("Incompatible types for " + op + " in " + owner + ": " + a.glslName + " and " + b.glslName);
        }

        private ExprType unifyValueTypes(ExprType a, ExprType b, String context) throws IOException {
            if (a == b) return a;
            if (a.isNumericScalar() && b.isNumericScalar()) return ExprType.FLOAT;
            if ((a.isFloatVector() || a.isIntVector()) && (b.isFloatVector() || b.isIntVector()) && a.size == b.size) {
                return ExprType.vectorOf(ExprType.FLOAT, a.size);
            }
            throw new IOException("Incompatible branch types in " + context + " for " + owner
                    + ": " + a.glslName + " and " + b.glslName);
        }

        private Node coerceOrFail(Node node, ExprType target, String context) throws IOException {
            if (node.type == target) return node;
            if (node.type == ExprType.INT && target == ExprType.FLOAT) {
                return new CastNode(node, ExprType.FLOAT);
            }
            if (node.type == ExprType.FLOAT && target == ExprType.INT) {
                return new CastNode(node, target);
            }
            if (node.type.isIntVector() && target.isFloatVector() && node.type.size == target.size) {
                return new CastNode(node, target);
            }
            throw new IOException("Cannot coerce " + node.type.glslName + " to " + target.glslName
                    + " in " + context);
        }

        private void checkDepth(int depth) throws IOException {
            if (depth > MAX_AST_DEPTH) {
                throw new IOException("Custom shader expression nesting limit exceeded in " + owner);
            }
        }
    }
}

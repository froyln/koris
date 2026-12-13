package dev.froyln.koris.render;

import dev.froyln.koris.shaderpack.CustomUniforms;
import dev.froyln.koris.shaderpack.ItemAliases;
import dev.froyln.koris.shaderpack.ShaderExpression;
import dev.froyln.koris.shaderpack.ShadowSettings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.entity.Entity;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;
import org.lwjgl.util.vector.Matrix4f;

import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class CameraUniforms {
    private static final String[] MATRIX_NAMES = {
            "gbufferModelView", "gbufferModelViewInverse",
            "gbufferProjection", "gbufferProjectionInverse",
            "gbufferPreviousModelView", "gbufferPreviousProjection"
    };

    private final FloatBuffer[] matrices = new FloatBuffer[MATRIX_NAMES.length];
    private final WorldUniforms environment;
    private final CustomUniforms.CpuEvaluator cpuEvaluator;
    private final Map<String, ShaderExpression.Value> cpuTypedInputs = new HashMap<>();
    private Map<String, ShaderExpression.Value> cpuTypedValues = new HashMap<>();
    private final Matrix4f value = new Matrix4f();
    private final Matrix4f inverse = new Matrix4f();
    private WorldClient world;
    private Entity viewEntity;
    private int dimensionId;
    private int width;
    private int height;
    private long lastFrame;
    private int frameCounter;
    private float frameTime;
    private float frameTimeCounter;
    private double previousX;
    private double previousY;
    private double previousZ;
    private double x;
    private double y;
    private double z;
    private boolean captured;
    boolean cameraCut;

    CameraUniforms(boolean usesEnvironment, CustomUniforms.CpuEvaluator cpuEvaluator) {
        this.cpuEvaluator = cpuEvaluator;
        this.environment = usesEnvironment || cpuEvaluator != null ? new WorldUniforms() : null;
        for (int index = 0; index < matrices.length; index++) {
            matrices[index] = BufferUtils.createFloatBuffer(16);
        }
    }

    static boolean supports(String name, int type) {
        if (type == GL20.GL_FLOAT_MAT4) {
            for (String matrix : MATRIX_NAMES) {
                if (matrix.equals(name)) {
                    return true;
                }
            }
        }
        return type == GL20.GL_FLOAT_VEC3 && (name.equals("cameraPosition") || name.equals("previousCameraPosition")
                || name.equals("cameraPositionFract") || name.equals("previousCameraPositionFract"))
                || type == GL20.GL_INT_VEC3 && (name.equals("cameraPositionInt") || name.equals("previousCameraPositionInt"))
                || type == GL11.GL_INT && name.equals("frameCounter")
                || type == GL11.GL_FLOAT && (name.equals("frameTime") || name.equals("frameTimeCounter"));
    }

    void capture(Minecraft client, float partialTicks, ShadowSettings shadowSettings, ItemAliases itemAliases) {
        Entity camera = client.getRenderViewEntity();
        if (camera == null || client.world == null) {
            cameraCut = true;
            captured = false;
            return;
        }
        double nextX = interpolate(camera.lastTickPosX, camera.posX, partialTicks);
        double nextY = interpolate(camera.lastTickPosY, camera.posY, partialTicks);
        double nextZ = interpolate(camera.lastTickPosZ, camera.posZ, partialTicks);
        long now = System.nanoTime();
        int currentDim = client.world == null || client.world.provider == null
                || client.world.provider.getDimensionType() == null
                ? 0 : client.world.provider.getDimensionType().getId();
        // Retained color attachments must not outlive a discontinuous viewpoint.
        cameraCut = !captured || camera != viewEntity || client.world != world || currentDim != dimensionId
                || jumped(nextX - x, nextY - y, nextZ - z);
        boolean continuous = !cameraCut
                && client.displayWidth == width && client.displayHeight == height
                && validHistoryStep(nextX - x, nextY - y, nextZ - z, now - lastFrame)
                && validHistoryStep(camera.posX - camera.lastTickPosX, camera.posY - camera.lastTickPosY,
                        camera.posZ - camera.lastTickPosZ, now - lastFrame);
        if (continuous) {
            savePrevious();
        } else {
            if (environment != null) {
                environment.resetTemporal();
            }
            if (cpuEvaluator != null) {
                cpuEvaluator.reset();
            }
        }
        frameTime = continuous ? (now - lastFrame) / 1_000_000_000.0f : 0.016f;
        frameTimeCounter = continuous ? wrapTime(frameTimeCounter, frameTime) : 0;
        frameCounter = continuous ? nextFrame(frameCounter) : 0;
        lastFrame = now;
        world = client.world;
        viewEntity = camera;
        dimensionId = currentDim;
        width = client.displayWidth;
        height = client.displayHeight;
        captureMatrix(GL11.GL_MODELVIEW_MATRIX, matrices[0], matrices[1], value, inverse);
        captureMatrix(GL11.GL_PROJECTION_MATRIX, matrices[2], matrices[3], value, inverse);
        x = nextX;
        y = nextY;
        z = nextZ;
        if (!continuous) {
            savePrevious();
        }
        if (environment != null) {
            environment.capture(client, camera, partialTicks, x, y, z, frameTime,
                    matrices[2], matrices[0], shadowSettings.sunPathRotation,
                    shadowSettings.wetnessHalflife, shadowSettings.drynessHalflife,
                    shadowSettings.eyeBrightnessHalflife, itemAliases);
        }
        if (cpuEvaluator != null && environment != null) {
            populateCpuInputs(cpuTypedInputs, matrices, environment,
                    frameCounter, frameTime, frameTimeCounter,
                    x, y, z, previousX, previousY, previousZ);
            long tickId = client.world == null ? 0L : client.world.getTotalWorldTime();
            cpuTypedValues = cpuEvaluator.evaluateFrame(cpuTypedInputs, frameTime, tickId);
        }
        captured = true;
    }

    void refreshPostFog(Minecraft client, float partialTicks) {
        if (environment != null) {
            environment.refreshPostFog(client, partialTicks);
        }
    }

    void updateCenterDepth(float rawDepth, float halflife) {
        if (environment != null) {
            environment.updateCenterDepth(rawDepth, frameTime, halflife);
        }
    }

    static boolean jumped(double dx, double dy, double dz) {
        // A jump of more than one chunk between rendered frames invalidates reprojection.
        return dx * dx + dy * dy + dz * dz > 16 * 16;
    }

    static boolean validHistoryStep(double dx, double dy, double dz, long nanos) {
        return nanos >= 0 && nanos <= 1_000_000_000L && Double.isFinite(dx) && Double.isFinite(dy)
                && Double.isFinite(dz) && dx * dx + dy * dy + dz * dz <= 4096;
    }

    static int nextFrame(int frame) { return (frame + 1) % 720720; }

    static float wrapTime(float previous, float delta) { return (previous + delta) % 3600.0f; }

    static Map<String, ShaderExpression.ExprType> providedCpuInputTypes() {
        Map<String, ShaderExpression.Value> sample = snapshotCpuInputs(new WorldUniforms());
        Map<String, ShaderExpression.ExprType> types = new LinkedHashMap<>();
        for (Map.Entry<String, ShaderExpression.Value> entry : sample.entrySet()) {
            types.put(entry.getKey(), entry.getValue().type);
        }
        return Collections.unmodifiableMap(types);
    }

    static Map<String, ShaderExpression.Value> snapshotCpuInputs(WorldUniforms env) {
        Map<String, ShaderExpression.Value> sample = new HashMap<>();
        FloatBuffer[] mats = new FloatBuffer[MATRIX_NAMES.length];
        for (int i = 0; i < mats.length; i++) {
            mats[i] = BufferUtils.createFloatBuffer(16);
        }
        populateCpuInputs(sample, mats, env, 0, 0.016f, 0.0f, 0, 0, 0, 0, 0, 0);
        return Collections.unmodifiableMap(sample);
    }

    private static void populateCpuInputs(Map<String, ShaderExpression.Value> out,
                                          FloatBuffer[] matrices, WorldUniforms env,
                                          int frameCounter, float frameTime, float frameTimeCounter,
                                          double x, double y, double z,
                                          double previousX, double previousY, double previousZ) {
        out.clear();
        for (int i = 0; i < MATRIX_NAMES.length; i++) {
            out.put(MATRIX_NAMES[i], matrixValue(matrices[i]));
        }
        out.put("shadowModelView", matrixValue(ShadowDepthPass.shadowModelView()));
        out.put("shadowModelViewInverse", matrixValue(ShadowDepthPass.shadowModelViewInverse()));
        out.put("shadowProjection", matrixValue(ShadowDepthPass.shadowProjection()));
        out.put("shadowProjectionInverse", matrixValue(ShadowDepthPass.shadowProjectionInverse()));
        out.put("upPosition", ShaderExpression.Value.ofVector(ShaderExpression.ExprType.VEC3,
                env.upPosition().x, env.upPosition().y, env.upPosition().z));
        out.put("sunPosition", ShaderExpression.Value.ofVector(ShaderExpression.ExprType.VEC3,
                env.sunPosition().x, env.sunPosition().y, env.sunPosition().z));
        out.put("lightningBoltPosition", ShaderExpression.Value.ofVector(ShaderExpression.ExprType.VEC4,
                env.lightningX(), env.lightningY(), env.lightningZ(), env.lightningW()));
        out.put("biome_category", ShaderExpression.Value.ofInt(env.biomeCategory()));
        out.put("biome_precipitation", ShaderExpression.Value.ofInt(env.biomePrecipitation()));
        out.put("temperature", ShaderExpression.Value.ofFloat(env.biomeTemperature()));
        out.put("rainfall", ShaderExpression.Value.ofFloat(env.biomeRainfall()));
        String[] cats = {
                "CAT_NONE", "CAT_TAIGA", "CAT_EXTREME_HILLS", "CAT_JUNGLE", "CAT_MESA", "CAT_PLAINS",
                "CAT_SAVANNA", "CAT_ICY", "CAT_THE_END", "CAT_BEACH", "CAT_FOREST", "CAT_OCEAN",
                "CAT_DESERT", "CAT_RIVER", "CAT_SWAMP", "CAT_MUSHROOM", "CAT_NETHER", "CAT_UNDERGROUND",
                "CAT_MOUNTAIN"
        };
        for (int i = 0; i < cats.length; i++) {
            out.put(cats[i], ShaderExpression.Value.ofInt(i));
        }
        out.put("PPT_NONE", ShaderExpression.Value.ofInt(0));
        out.put("PPT_RAIN", ShaderExpression.Value.ofInt(1));
        out.put("PPT_SNOW", ShaderExpression.Value.ofInt(2));
        out.put("moonPosition", ShaderExpression.Value.ofVector(ShaderExpression.ExprType.VEC3,
                -env.sunPosition().x, -env.sunPosition().y, -env.sunPosition().z));
        out.put("shadowLightPosition", ShaderExpression.Value.ofVector(ShaderExpression.ExprType.VEC3,
                env.shadowLightPosition().x, env.shadowLightPosition().y, env.shadowLightPosition().z));
        out.put("viewWidth", ShaderExpression.Value.ofFloat(env.width()));
        out.put("viewHeight", ShaderExpression.Value.ofFloat(env.height()));
        out.put("aspectRatio", ShaderExpression.Value.ofFloat(env.aspectRatio()));
        out.put("near", ShaderExpression.Value.ofFloat(env.near()));
        out.put("far", ShaderExpression.Value.ofFloat(env.far()));
        out.put("frameCounter", ShaderExpression.Value.ofInt(frameCounter));
        out.put("sunAngle", ShaderExpression.Value.ofFloat(env.sunAngle()));
        out.put("shadowAngle", ShaderExpression.Value.ofFloat(env.sunAngle() < 0.5f ? env.sunAngle() : env.sunAngle() - 0.5f));
        out.put("frameTime", ShaderExpression.Value.ofFloat(frameTime));
        out.put("frameTimeCounter", ShaderExpression.Value.ofFloat(frameTimeCounter));
        out.put("cameraPosition", ShaderExpression.Value.ofVector(ShaderExpression.ExprType.VEC3, x, y, z));
        out.put("previousCameraPosition", ShaderExpression.Value.ofVector(ShaderExpression.ExprType.VEC3,
                previousX, previousY, previousZ));
        out.put("eyePosition", ShaderExpression.Value.ofVector(ShaderExpression.ExprType.VEC3,
                env.eyePosX(), env.eyePosY(), env.eyePosZ()));
        out.put("eyeAltitude", ShaderExpression.Value.ofFloat(env.eyeAltitude()));
        out.put("rainStrength", ShaderExpression.Value.ofFloat(env.rainStrength()));
        out.put("thunderStrength", ShaderExpression.Value.ofFloat(env.thunderStrength()));
        out.put("wetness", ShaderExpression.Value.ofFloat(env.wetness()));
        out.put("blindness", ShaderExpression.Value.ofFloat(env.blindness()));
        out.put("darknessFactor", ShaderExpression.Value.ofFloat(0.0));
        out.put("darknessLightFactor", ShaderExpression.Value.ofFloat(0.0));
        out.put("endFlashIntensity", ShaderExpression.Value.ofFloat(0.0));
        out.put("nightVision", ShaderExpression.Value.ofFloat(env.nightVision()));
        out.put("screenBrightness", ShaderExpression.Value.ofFloat(env.screenBrightness()));
        out.put("playerLookVector", ShaderExpression.Value.ofVector(ShaderExpression.ExprType.VEC3,
                env.playerLook().x, env.playerLook().y, env.playerLook().z));
        out.put("fogColor", ShaderExpression.Value.ofVector(ShaderExpression.ExprType.VEC3,
                env.fogR(), env.fogG(), env.fogB()));
        out.put("skyColor", ShaderExpression.Value.ofVector(ShaderExpression.ExprType.VEC3,
                env.skyX(), env.skyY(), env.skyZ()));
        out.put("worldTime", ShaderExpression.Value.ofInt(env.worldTime()));
        out.put("worldDay", ShaderExpression.Value.ofInt(env.worldDay()));
        out.put("moonPhase", ShaderExpression.Value.ofInt(env.moonPhase()));
        out.put("isEyeInWater", ShaderExpression.Value.ofInt(env.isEyeInWater()));
        out.put("eyeBrightness", ShaderExpression.Value.ofVector(ShaderExpression.ExprType.IVEC2,
                env.eyeBlockLight(), env.eyeSkyLight()));
        out.put("eyeBrightnessSmooth", ShaderExpression.Value.ofVector(ShaderExpression.ExprType.IVEC2,
                env.eyeBlockLightSmooth(), env.eyeSkyLightSmooth()));
        out.put("biome", ShaderExpression.Value.ofInt(env.biomeId()));
        out.put("biome_precipitation", ShaderExpression.Value.ofInt(env.biomePrecipitation()));
        out.put("heldItemId", ShaderExpression.Value.ofInt(env.heldItemId()));
        out.put("heldItemId2", ShaderExpression.Value.ofInt(env.heldItemId2()));
        out.put("heldBlockLightValue", ShaderExpression.Value.ofInt(env.heldBlockLightValue()));
        out.put("heldBlockLightValue2", ShaderExpression.Value.ofInt(env.heldBlockLightValue2()));
        out.put("isElytraFlying", ShaderExpression.Value.ofBool(env.isElytraFlying()));
        out.put("cloudHeight", ShaderExpression.Value.ofFloat(env.cloudHeight()));
        out.put("is_on_ground", ShaderExpression.Value.ofBool(env.isOnGround()));
        out.put("is_alive", ShaderExpression.Value.ofBool(true));
        out.put("is_burning", ShaderExpression.Value.ofBool(env.isBurning()));
        out.put("is_hurt", ShaderExpression.Value.ofBool(env.isHurt()));
        out.put("is_in_lava", ShaderExpression.Value.ofBool(env.isInLava()));
        out.put("is_in_water", ShaderExpression.Value.ofBool(env.isInWater()));
        out.put("is_invisible", ShaderExpression.Value.ofBool(env.isInvisible()));
        out.put("is_riding", ShaderExpression.Value.ofBool(false));
        out.put("is_sneaking", ShaderExpression.Value.ofBool(env.isSneaking()));
        out.put("is_sprinting", ShaderExpression.Value.ofBool(env.isSprinting()));
        out.put("is_wet", ShaderExpression.Value.ofBool(env.isInWater() || env.rainStrength() > 0.0f));
        out.put("is_eye_in_water", ShaderExpression.Value.ofInt(env.isEyeInWater()));
        out.put("is_first_person", ShaderExpression.Value.ofBool(env.isFirstPerson()));
        out.put("is_spectator", ShaderExpression.Value.ofBool(false));
        out.put("is_right_handed", ShaderExpression.Value.ofBool(true));
        out.put("player_health", ShaderExpression.Value.ofFloat(env.playerHealth()));
        out.put("max_player_health", ShaderExpression.Value.ofFloat(env.playerMaxHealth()));
        out.put("player_armor", ShaderExpression.Value.ofFloat(env.playerArmor()));
        out.put("player_air", ShaderExpression.Value.ofFloat(env.playerAir()));
        out.put("player_hunger", ShaderExpression.Value.ofFloat(env.playerHunger()));
        out.put("currentPlayerHealth", ShaderExpression.Value.ofFloat(env.playerHealth()));
        out.put("maxPlayerHealth", ShaderExpression.Value.ofFloat(env.playerMaxHealth()));
        out.put("currentPlayerArmor", ShaderExpression.Value.ofFloat(env.playerArmor()));
        out.put("maxPlayerArmor", ShaderExpression.Value.ofFloat(20.0f));
        out.put("currentPlayerAir", ShaderExpression.Value.ofFloat(env.playerAir()));
        out.put("maxPlayerAir", ShaderExpression.Value.ofFloat(300.0f));
        out.put("currentPlayerHunger", ShaderExpression.Value.ofFloat(env.playerHunger()));
        out.put("maxPlayerHunger", ShaderExpression.Value.ofFloat(20.0f));
        out.put("firstPersonCamera", ShaderExpression.Value.ofBool(env.isFirstPerson()));
        out.put("isSneaking", ShaderExpression.Value.ofBool(env.isSneaking()));
        out.put("isSprinting", ShaderExpression.Value.ofBool(env.isSprinting()));
        out.put("isHurt", ShaderExpression.Value.ofBool(env.isHurt()));
        out.put("isOnGround", ShaderExpression.Value.ofBool(env.isOnGround()));
        out.put("isBurning", ShaderExpression.Value.ofBool(env.isBurning()));
        out.put("isInWater", ShaderExpression.Value.ofBool(env.isInWater()));
        out.put("isInLava", ShaderExpression.Value.ofBool(env.isInLava()));
        out.put("isSpectator", ShaderExpression.Value.ofBool(false));
        out.put("pi", ShaderExpression.Value.ofFloat(Math.PI));
        out.put("PI", ShaderExpression.Value.ofFloat(Math.PI));
        out.put("atlasSize", ShaderExpression.Value.ofVector(ShaderExpression.ExprType.VEC2,
                env.atlasWidth(), env.atlasHeight()));
        out.put("centerDepthSmooth", ShaderExpression.Value.ofFloat(env.centerDepthSmooth()));
        out.put("fogStart", ShaderExpression.Value.ofFloat(env.fogStart()));
        out.put("fogEnd", ShaderExpression.Value.ofFloat(env.fogEnd()));
        out.put("fogDensity", ShaderExpression.Value.ofFloat(env.fogDensity()));
        out.put("fogShape", ShaderExpression.Value.ofInt(env.fogShape()));
        out.put("hideGUI", ShaderExpression.Value.ofInt(env.hideGUI()));
        out.put("playerMood", ShaderExpression.Value.ofFloat(0.0f));
    }

    private static ShaderExpression.Value matrixValue(FloatBuffer buffer) {
        double[] colMajor = new double[16];
        for (int i = 0; i < 16; i++) {
            colMajor[i] = buffer.get(i);
        }
        return ShaderExpression.Value.ofMatrix(ShaderExpression.ExprType.MAT4, colMajor);
    }

    private void savePrevious() {
        copy(matrices[0], matrices[4]);
        copy(matrices[2], matrices[5]);
        previousX = x;
        previousY = y;
        previousZ = z;
    }

    private static void copy(FloatBuffer source, FloatBuffer target) {
        target.clear();
        target.put(source.duplicate());
        target.flip();
    }

    static void captureMatrix(int key, FloatBuffer forward, FloatBuffer backward, Matrix4f value, Matrix4f inverse) {
        forward.clear();
        GL11.glGetFloat(key, forward);
        invertMatrix(forward, backward, value, inverse);
    }

    static void invertMatrix(FloatBuffer forward, FloatBuffer backward, Matrix4f value, Matrix4f inverse) {
        value.load(forward);
        forward.rewind();
        if (Matrix4f.invert(value, inverse) == null) {
            inverse.setIdentity();
        }
        backward.clear();
        inverse.store(backward);
        backward.flip();
    }

    private static double interpolate(double previous, double current, float fraction) {
        return previous + (current - previous) * fraction;
    }

    void upload(Bindings bindings) {
        if (!captured) {
            return;
        }
        for (int index = 0; index < matrices.length; index++) {
            int location = bindings.matrices[index];
            if (location >= 0) {
                GL20.glUniformMatrix4(location, false, matrices[index]);
            }
        }
        if (bindings.position >= 0) {
            GL20.glUniform3f(bindings.position, (float) x, (float) y, (float) z);
        }
        if (bindings.previousPosition >= 0) {
            GL20.glUniform3f(bindings.previousPosition, (float) previousX, (float) previousY, (float) previousZ);
        }
        if (bindings.positionInt >= 0) {
            GL20.glUniform3i(bindings.positionInt, (int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
        }
        if (bindings.positionFract >= 0) {
            GL20.glUniform3f(bindings.positionFract,
                    (float) (x - Math.floor(x)), (float) (y - Math.floor(y)), (float) (z - Math.floor(z)));
        }
        if (bindings.previousPositionInt >= 0) {
            GL20.glUniform3i(bindings.previousPositionInt,
                    (int) Math.floor(previousX), (int) Math.floor(previousY), (int) Math.floor(previousZ));
        }
        if (bindings.previousPositionFract >= 0) {
            GL20.glUniform3f(bindings.previousPositionFract,
                    (float) (previousX - Math.floor(previousX)),
                    (float) (previousY - Math.floor(previousY)),
                    (float) (previousZ - Math.floor(previousZ)));
        }
        if (bindings.frameCounter >= 0) {
            GL20.glUniform1i(bindings.frameCounter, frameCounter);
        }
        if (bindings.frameTime >= 0) {
            GL20.glUniform1f(bindings.frameTime, frameTime);
        }
        if (bindings.frameTimeCounter >= 0) {
            GL20.glUniform1f(bindings.frameTimeCounter, frameTimeCounter);
        }
        if (bindings.environment.used && environment != null) {
            environment.upload(bindings.environment);
        }
        if (!bindings.cpuUniforms.isEmpty() && cpuTypedValues != null) {
            for (int i = 0; i < bindings.cpuUniforms.size(); i++) {
                CpuBinding binding = bindings.cpuUniforms.get(i);
                ShaderExpression.Value typed = cpuTypedValues.get(binding.name);
                if (typed != null && typed.type.vector && typed.components != null) {
                    double[] c = typed.components;
                    if (binding.type.equals("vec2") && c.length >= 2) {
                        GL20.glUniform2f(binding.location, (float) c[0], (float) c[1]);
                    } else if (binding.type.equals("vec3") && c.length >= 3) {
                        GL20.glUniform3f(binding.location, (float) c[0], (float) c[1], (float) c[2]);
                    } else if (binding.type.equals("vec4") && c.length >= 4) {
                        GL20.glUniform4f(binding.location, (float) c[0], (float) c[1], (float) c[2], (float) c[3]);
                    }
                    continue;
                }
                if (typed == null) {
                    continue;
                }
                if (binding.type.equals("int")) {
                    GL20.glUniform1i(binding.location, typed.asInt());
                } else if (binding.type.equals("bool")) {
                    GL20.glUniform1i(binding.location, typed.asBool() ? 1 : 0);
                } else {
                    GL20.glUniform1f(binding.location, (float) typed.asDouble());
                }
            }
        }
    }

    private static final class CpuBinding {
        final String name;
        final String type;
        final int location;

        CpuBinding(String name, String type, int location) {
            this.name = name;
            this.type = type;
            this.location = location;
        }
    }

    static final class Bindings {
        private final int[] matrices = new int[MATRIX_NAMES.length];
        private final int position;
        private final int previousPosition;
        private final int positionInt;
        private final int positionFract;
        private final int previousPositionInt;
        private final int previousPositionFract;
        private final int frameCounter;
        private final int frameTime;
        private final int frameTimeCounter;
        private final List<CpuBinding> cpuUniforms;
        final boolean used;
        final WorldUniforms.Bindings environment;

        Bindings(int program, Map<String, String> cpuUniformTypes) {
            boolean active = false;
            for (int index = 0; index < MATRIX_NAMES.length; index++) {
                int location = program == 0 ? -1 : GL20.glGetUniformLocation(program, MATRIX_NAMES[index]);
                matrices[index] = location;
                active |= location >= 0;
            }
            position = program == 0 ? -1 : GL20.glGetUniformLocation(program, "cameraPosition");
            previousPosition = program == 0 ? -1 : GL20.glGetUniformLocation(program, "previousCameraPosition");
            positionInt = program == 0 ? -1 : GL20.glGetUniformLocation(program, "cameraPositionInt");
            positionFract = program == 0 ? -1 : GL20.glGetUniformLocation(program, "cameraPositionFract");
            previousPositionInt = program == 0 ? -1 : GL20.glGetUniformLocation(program, "previousCameraPositionInt");
            previousPositionFract = program == 0 ? -1 : GL20.glGetUniformLocation(program, "previousCameraPositionFract");
            frameCounter = program == 0 ? -1 : GL20.glGetUniformLocation(program, "frameCounter");
            frameTime = program == 0 ? -1 : GL20.glGetUniformLocation(program, "frameTime");
            frameTimeCounter = program == 0 ? -1 : GL20.glGetUniformLocation(program, "frameTimeCounter");
            environment = new WorldUniforms.Bindings(program);
            List<CpuBinding> cpu = new ArrayList<>();
            if (program != 0 && cpuUniformTypes != null) {
                for (Map.Entry<String, String> entry : cpuUniformTypes.entrySet()) {
                    int loc = GL20.glGetUniformLocation(program, entry.getKey());
                    if (loc >= 0) {
                        cpu.add(new CpuBinding(entry.getKey(), entry.getValue(), loc));
                    }
                }
            }
            this.cpuUniforms = cpu;
            used = environment.used || active || !cpu.isEmpty()
                    || position >= 0 || previousPosition >= 0
                    || positionInt >= 0 || positionFract >= 0
                    || previousPositionInt >= 0 || previousPositionFract >= 0
                    || frameCounter >= 0 || frameTime >= 0 || frameTimeCounter >= 0;
        }
    }
}

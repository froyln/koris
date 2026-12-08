package dev.froyln.koris.render;

import dev.froyln.koris.shaderpack.ItemAliases;
import net.minecraft.block.material.Material;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ActiveRenderInfo;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.effect.EntityLightningBolt;
import net.minecraft.init.MobEffects;
import net.minecraft.item.ItemStack;
import net.minecraft.potion.PotionEffect;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.biome.Biome;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;
import org.lwjgl.util.vector.Vector3f;

import java.nio.FloatBuffer;
import java.util.List;

final class WorldUniforms {
    enum Input {
        near(GL11.GL_FLOAT), far(GL11.GL_FLOAT), viewWidth(GL11.GL_FLOAT), viewHeight(GL11.GL_FLOAT),
        aspectRatio(GL11.GL_FLOAT), rainStrength(GL11.GL_FLOAT), thunderStrength(GL11.GL_FLOAT), wetness(GL11.GL_FLOAT),
        sunAngle(GL11.GL_FLOAT), shadowAngle(GL11.GL_FLOAT), eyeAltitude(GL11.GL_FLOAT), screenBrightness(GL11.GL_FLOAT),
        nightVision(GL11.GL_FLOAT), blindness(GL11.GL_FLOAT), darknessFactor(GL11.GL_FLOAT),
        darknessLightFactor(GL11.GL_FLOAT), playerMood(GL11.GL_FLOAT), cloudHeight(GL11.GL_FLOAT),
        centerDepthSmooth(GL11.GL_FLOAT), fogStart(GL11.GL_FLOAT), fogEnd(GL11.GL_FLOAT),
        fogDensity(GL11.GL_FLOAT),
        fogMode(GL11.GL_INT), fogShape(GL11.GL_INT), isEyeInWater(GL11.GL_INT), worldTime(GL11.GL_INT),
        worldDay(GL11.GL_INT), moonPhase(GL11.GL_INT),
        heldItemId(GL11.GL_INT), heldItemId2(GL11.GL_INT),
        heldBlockLightValue(GL11.GL_INT), heldBlockLightValue2(GL11.GL_INT),
        eyeBrightness(GL20.GL_INT_VEC2), eyeBrightnessSmooth(GL20.GL_INT_VEC2),
        atlasSize(GL20.GL_INT_VEC2),
        fogColor(GL20.GL_FLOAT_VEC3), skyColor(GL20.GL_FLOAT_VEC3),
        sunPosition(GL20.GL_FLOAT_VEC3), moonPosition(GL20.GL_FLOAT_VEC3),
        upPosition(GL20.GL_FLOAT_VEC3), shadowLightPosition(GL20.GL_FLOAT_VEC3),
        eyePosition(GL20.GL_FLOAT_VEC3), relativeEyePosition(GL20.GL_FLOAT_VEC3),
        playerLookVector(GL20.GL_FLOAT_VEC3),
        lightningBoltPosition(GL20.GL_FLOAT_VEC4),
        heavyFog(GL20.GL_BOOL), isElytraFlying(GL20.GL_BOOL),
        velocity(GL20.GL_FLOAT_VEC3), endFlashPosition(GL20.GL_FLOAT_VEC3),
        endFlashIntensity(GL11.GL_FLOAT),
        currentPlayerHealth(GL11.GL_FLOAT), maxPlayerHealth(GL11.GL_FLOAT),
        currentPlayerArmor(GL11.GL_FLOAT), maxPlayerArmor(GL11.GL_FLOAT),
        currentPlayerAir(GL11.GL_FLOAT), maxPlayerAir(GL11.GL_FLOAT),
        currentPlayerHunger(GL11.GL_FLOAT), maxPlayerHunger(GL11.GL_FLOAT),
        is_invisible(GL20.GL_BOOL), firstPersonCamera(GL20.GL_BOOL),
        isSneaking(GL20.GL_BOOL), isSprinting(GL20.GL_BOOL),
        isHurt(GL20.GL_BOOL), isOnGround(GL20.GL_BOOL),
        isBurning(GL20.GL_BOOL), isInWater(GL20.GL_BOOL), isInLava(GL20.GL_BOOL);

        final int type;

        Input(int type) {
            this.type = type;
        }
    }

    private static final Input[] INPUTS = Input.values();
    private final FloatBuffer fog = BufferUtils.createFloatBuffer(16);
    private Vec3d sky = Vec3d.ZERO;
    private final Vector3f sunPosition = new Vector3f();
    private final Vector3f upPosition = new Vector3f();
    private final Vector3f shadowLightPosition = new Vector3f();
    private final Vector3f playerLook = new Vector3f();
    private float width;
    private float height;
    private float aspectRatio;
    private float near;
    private float far;
    private float rain;
    private float thunder;
    private float wetness;
    private boolean wetnessInit;
    private float sun;
    private float eyeAltitude;
    private float screenBrightness;
    private float nightVision;
    private float blindness;
    private float cloudHeight = 128.0f;
    private int fogMode;
    private int eyeMaterial;
    private int worldTime;
    private int worldDay;
    private int moonPhase;
    private int heldItemId = -1;
    private int heldItemId2 = -1;
    private int heldBlockLightValue;
    private int heldBlockLightValue2;
    private int eyeBlockLight;
    private int eyeSkyLight;
    private float eyeBlockLightSmooth;
    private float eyeSkyLightSmooth;
    private boolean eyeLightInit;
    private int atlasWidth = 1024;
    private int atlasHeight = 512;
    private float eyePosX;
    private float eyePosY;
    private float eyePosZ;
    private float lightningX;
    private float lightningY;
    private float lightningZ;
    private float lightningW;
    private boolean elytraFlying;
    private boolean invisible;
    private boolean firstPerson = true;
    private boolean sneaking;
    private boolean sprinting;
    private boolean hurt;
    private boolean onGround;
    private boolean burning;
    private boolean inWater;
    private boolean inLava;
    private float playerHealth = 1.0f;
    private float playerMaxHealth = 20.0f;
    private float playerArmor;
    private float playerAir = 1.0f;
    private float playerHunger = 1.0f;
    private float velX;
    private float velY;
    private float velZ;
    private int biomePrecipitation;
    private int biomeCategory = 5;
    private float biomeTemperature = 0.5f;
    private float biomeRainfall = 0.5f;
    private float fogStart;
    private float fogEnd = 128.0f;
    private float fogDensity = 1.0f;
    private float centerDepthSmooth = 0.5f;
    private boolean centerDepthInit;
    private int biomeId;

    static boolean supports(String name, int type) {
        for (Input input : INPUTS) {
            if (input.type == type && input.name().equals(name)) {
                return true;
            }
        }
        return false;
    }

    void resetTemporal() {
        wetnessInit = false;
        eyeLightInit = false;
        centerDepthInit = false;
    }

    void updateCenterDepth(float rawDepth, float frameTime, float halflife) {
        if (!Float.isFinite(rawDepth)) {
            return;
        }
        float clamped = Math.max(0.0f, Math.min(1.0f, rawDepth));
        if (!centerDepthInit || halflife <= 0.0f) {
            centerDepthSmooth = clamped;
            centerDepthInit = true;
        } else {
            float dt = Math.max(0.0f, Math.min(1.0f, frameTime));
            float factor = 1.0f - (float) Math.pow(0.5, dt / halflife);
            centerDepthSmooth += (clamped - centerDepthSmooth) * factor;
        }
    }

    void capture(Minecraft client, Entity camera, float partialTicks, double camX, double camY, double camZ,
                 float frameTime, FloatBuffer projection, FloatBuffer modelView, float sunPathRotation,
                 float wetnessHalflife, float drynessHalflife, float eyeBrightnessHalflife, ItemAliases itemAliases) {
        width = client.getFramebuffer().framebufferWidth;
        height = client.getFramebuffer().framebufferHeight;
        aspectRatio = height > 0 ? width / height : 1.0f;
        float z = projection.get(10);
        float w = projection.get(14);
        near = w / (z - 1);
        far = w / (z + 1);
        rain = client.world.getRainStrength(partialTicks);
        thunder = client.world.getThunderStrength(partialTicks);
        if (!wetnessInit) {
            wetness = rain;
            wetnessInit = true;
        } else {
            float halfLife = rain > wetness ? wetnessHalflife : drynessHalflife;
            if (halfLife <= 0.0001f) {
                wetness = rain;
            } else {
                float factor = 1.0f - (float) Math.pow(0.5, Math.max(0.0f, Math.min(1.0f, frameTime)) / halfLife);
                wetness += (rain - wetness) * factor;
            }
        }
        float celestialAngle = client.world.getCelestialAngle(partialTicks);
        sun = shaderSunAngle(celestialAngle);
        eyePosX = (float) camX;
        eyePosY = (float) (camY + camera.getEyeHeight());
        eyePosZ = (float) camZ;
        eyeAltitude = eyePosY;
        screenBrightness = client.gameSettings.gammaSetting;
        cloudHeight = client.world.provider.getCloudHeight();
        fogMode = GL11.glGetInteger(GL11.GL_FOG_MODE);
        Material material = ActiveRenderInfo.getBlockStateAtEntityViewpoint(client.world, camera, partialTicks)
                .getMaterial();
        eyeMaterial = material == Material.WATER ? 1 : material == Material.LAVA ? 2 : 0;
        long totalTime = client.world.getWorldTime();
        worldTime = (int) Math.floorMod(totalTime, 24000L);
        worldDay = (int) Math.floorDiv(totalTime, 24000L);
        moonPhase = client.world.getMoonPhase();

        BlockPos eyeBlockPos = new BlockPos(camX, camY + camera.getEyeHeight(), camZ);
        int combined = client.world.getCombinedLight(eyeBlockPos, 0);
        eyeBlockLight = combined & 0xFFFF;
        eyeSkyLight = (combined >> 16) & 0xFFFF;
        if (!eyeLightInit) {
            eyeBlockLightSmooth = eyeBlockLight;
            eyeSkyLightSmooth = eyeSkyLight;
            eyeLightInit = true;
        } else {
            float ebHalf = eyeBrightnessHalflife > 0.0001f ? eyeBrightnessHalflife : 10.0f;
            float f = 1.0f - (float) Math.pow(0.5, Math.max(0.0f, Math.min(1.0f, frameTime)) / ebHalf);
            eyeBlockLightSmooth += (eyeBlockLight - eyeBlockLightSmooth) * f;
            eyeSkyLightSmooth += (eyeSkyLight - eyeSkyLightSmooth) * f;
        }

        Biome biome = client.world.getBiome(eyeBlockPos);
        biomeId = Biome.getIdForBiome(biome);
        biomeTemperature = biome.getDefaultTemperature();
        biomeRainfall = biome.getRainfall();
        biomeCategory = classifyBiomeCategory(biome);
        if (biome.getEnableSnow()) {
            biomePrecipitation = 2;
        } else if (biome.canRain()) {
            biomePrecipitation = 1;
        } else {
            biomePrecipitation = 0;
        }

        firstPerson = client.gameSettings.thirdPersonView == 0;
        invisible = camera.isInvisible();
        sneaking = camera.isSneaking();
        sprinting = camera.isSprinting();
        onGround = camera.onGround;
        burning = camera.isBurning();
        inWater = camera.isInWater();
        inLava = camera.isInLava();
        velX = (float) camera.motionX;
        velY = (float) camera.motionY;
        velZ = (float) camera.motionZ;
        if (camera instanceof EntityLivingBase) {
            EntityLivingBase living = (EntityLivingBase) camera;
            hurt = living.hurtTime > 0;
            playerMaxHealth = Math.max(1.0f, living.getMaxHealth());
            playerHealth = Math.max(0.0f, Math.min(1.0f, living.getHealth() / playerMaxHealth));
            playerArmor = Math.max(0.0f, Math.min(1.0f, living.getTotalArmorValue() / 20.0f));
            playerAir = Math.max(0.0f, Math.min(1.0f, living.getAir() / 300.0f));
            playerHunger = living instanceof net.minecraft.entity.player.EntityPlayer
                    ? Math.max(0.0f, Math.min(1.0f, ((net.minecraft.entity.player.EntityPlayer) living).getFoodStats().getFoodLevel() / 20.0f))
                    : 1.0f;
            PotionEffect nv = living.getActivePotionEffect(MobEffects.NIGHT_VISION);
            if (nv != null) {
                int dur = nv.getDuration();
                nightVision = dur > 200 ? 1.0f : 0.7f + (float) Math.sin((dur - partialTicks) * Math.PI * 0.2) * 0.3f;
            } else {
                nightVision = 0.0f;
            }
            PotionEffect bl = living.getActivePotionEffect(MobEffects.BLINDNESS);
            blindness = bl != null ? Math.min(1.0f, bl.getDuration() / 20.0f) : 0.0f;
            elytraFlying = living.isElytraFlying();
            ItemStack main = living.getHeldItemMainhand();
            ItemStack off = living.getHeldItemOffhand();
            heldItemId = itemAliases == null ? -1 : itemAliases.resolve(main);
            heldItemId2 = itemAliases == null ? -1 : itemAliases.resolve(off);
            heldBlockLightValue = ItemAliases.blockLightValue(main);
            heldBlockLightValue2 = ItemAliases.blockLightValue(off);
        } else {
            nightVision = 0.0f;
            blindness = 0.0f;
            elytraFlying = false;
            heldItemId = -1;
            heldItemId2 = -1;
            heldBlockLightValue = 0;
            heldBlockLightValue2 = 0;
        }

        int prevTex = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, client.getTextureMapBlocks().getGlTextureId());
        int aw = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_WIDTH);
        int ah = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_HEIGHT);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevTex);
        if (aw > 0 && ah > 0) {
            atlasWidth = aw;
            atlasHeight = ah;
        }

        Vec3d look = camera.getLook(partialTicks);
        playerLook.set((float) look.x, (float) look.y, (float) look.z);

        lightningW = 0.0f;
        List<Entity> weather = client.world.weatherEffects;
        for (int i = 0; i < weather.size(); i++) {
            Entity e = weather.get(i);
            if (e instanceof EntityLightningBolt) {
                lightningX = (float) (e.posX - camX);
                lightningY = (float) (e.posY - camY);
                lightningZ = (float) (e.posZ - camZ);
                lightningW = 1.0f;
                break;
            }
        }

        fog.clear();
        GL11.glGetFloat(GL11.GL_FOG_COLOR, fog);
        if (fog.get(0) == 0.0f && fog.get(1) == 0.0f && fog.get(2) == 0.0f) {
            fog.clear();
            GL11.glGetFloat(GL11.GL_COLOR_CLEAR_VALUE, fog);
        }
        fogStart = GL11.glGetFloat(GL11.GL_FOG_START);
        fogEnd = GL11.glGetFloat(GL11.GL_FOG_END);
        fogDensity = GL11.glGetFloat(GL11.GL_FOG_DENSITY);
        sky = client.world.getSkyColor(camera, partialTicks);
        celestialDirection(sunPosition, celestialAngle, sunPathRotation);
        eyeDirection(sunPosition, modelView, sunPosition.x, sunPosition.y, sunPosition.z);
        eyeDirection(upPosition, modelView, 0, 100, 0);
        float lightSign = sun <= 0.5f ? 1 : -1;
        shadowLightPosition.set(sunPosition.x * lightSign, sunPosition.y * lightSign, sunPosition.z * lightSign);
    }

    float width() { return width; }
    float height() { return height; }
    float aspectRatio() { return aspectRatio; }
    float near() { return near; }
    float far() { return far; }
    float rainStrength() { return rain; }
    float thunderStrength() { return thunder; }
    float wetness() { return wetness; }
    float sunAngle() { return sun; }
    float eyeAltitude() { return eyeAltitude; }
    float screenBrightness() { return screenBrightness; }
    float cloudHeight() { return cloudHeight; }
    int isEyeInWater() { return eyeMaterial; }
    int eyeBlockLight() { return eyeBlockLight; }
    int eyeSkyLight() { return eyeSkyLight; }
    int eyeBlockLightSmooth() { return Math.round(eyeBlockLightSmooth); }
    int eyeSkyLightSmooth() { return Math.round(eyeSkyLightSmooth); }
    int biomePrecipitation() { return biomePrecipitation; }
    int biomeCategory() { return biomeCategory; }
    float biomeTemperature() { return biomeTemperature; }
    float biomeRainfall() { return biomeRainfall; }
    float lightningX() { return lightningX; }
    float lightningY() { return lightningY; }
    float lightningZ() { return lightningZ; }
    float lightningW() { return lightningW; }
    int biomeId() { return biomeId; }

    private static int classifyBiomeCategory(Biome biome) {
        if (biome == null) return 5;
        String name = biome.getBiomeName().toLowerCase(java.util.Locale.ROOT);
        if (name.contains("hell") || name.contains("nether")) return 16;
        if (name.contains("sky") || name.contains("end")) return 8;
        if (name.contains("ocean")) return 11;
        if (name.contains("river")) return 13;
        if (name.contains("beach") || name.contains("shore")) return 9;
        if (name.contains("desert")) return 12;
        if (name.contains("mesa") || name.contains("badlands")) return 4;
        if (name.contains("savanna")) return 6;
        if (name.contains("jungle")) return 3;
        if (name.contains("swamp")) return 14;
        if (name.contains("mushroom")) return 15;
        if (name.contains("taiga")) return 1;
        if (name.contains("ice") || name.contains("frozen") || name.contains("cold") || biome.getEnableSnow()) return 7;
        if (name.contains("extreme") || name.contains("mountain") || name.contains("hills")) return 2;
        if (name.contains("forest") || name.contains("birch") || name.contains("roofed")) return 10;
        return 5;
    }
    float blindness() { return blindness; }
    float nightVision() { return nightVision; }
    int worldTime() { return worldTime; }
    int worldDay() { return worldDay; }
    int moonPhase() { return moonPhase; }
    int heldItemId() { return heldItemId; }
    int heldItemId2() { return heldItemId2; }
    int heldBlockLightValue() { return heldBlockLightValue; }
    int heldBlockLightValue2() { return heldBlockLightValue2; }
    boolean isElytraFlying() { return elytraFlying; }
    boolean isOnGround() { return onGround; }
    boolean isBurning() { return burning; }
    boolean isHurt() { return hurt; }
    boolean isInLava() { return inLava; }
    boolean isInWater() { return inWater; }
    boolean isInvisible() { return invisible; }
    boolean isSneaking() { return sneaking; }
    boolean isSprinting() { return sprinting; }
    boolean isFirstPerson() { return firstPerson; }
    float playerHealth() { return playerHealth; }
    float playerMaxHealth() { return playerMaxHealth; }
    float playerArmor() { return playerArmor; }
    float playerAir() { return playerAir; }
    float playerHunger() { return playerHunger; }
    float eyePosX() { return eyePosX; }
    float eyePosY() { return eyePosY; }
    float eyePosZ() { return eyePosZ; }
    float fogR() { return fog.get(0); }
    float fogG() { return fog.get(1); }
    float fogB() { return fog.get(2); }
    double skyX() { return sky.x; }
    double skyY() { return sky.y; }
    double skyZ() { return sky.z; }
    Vector3f sunPosition() { return sunPosition; }
    Vector3f upPosition() { return upPosition; }
    Vector3f shadowLightPosition() { return shadowLightPosition; }
    Vector3f playerLook() { return playerLook; }

    static float shaderSunAngle(float celestialAngle) {
        return celestialAngle < 0.75f ? celestialAngle + 0.25f : celestialAngle - 0.75f;
    }

    static void celestialDirection(Vector3f result, float celestialAngle, float sunPathRotation) {
        double angle = celestialAngle * 2.0 * Math.PI;
        double path = Math.toRadians(sunPathRotation);
        result.set((float) (-Math.sin(angle) * 100),
                (float) (Math.cos(angle) * Math.cos(path) * 100),
                (float) (-Math.cos(angle) * Math.sin(path) * 100));
    }

    private static void eyeDirection(Vector3f result, FloatBuffer modelView, double x, double y, double z) {
        result.set((float) (modelView.get(0) * x + modelView.get(4) * y + modelView.get(8) * z),
                (float) (modelView.get(1) * x + modelView.get(5) * y + modelView.get(9) * z),
                (float) (modelView.get(2) * x + modelView.get(6) * y + modelView.get(10) * z));
    }

    void upload(Bindings bindings) {
        int[] l = bindings.locations;
        set1f(l, Input.viewWidth, width);
        set1f(l, Input.viewHeight, height);
        set1f(l, Input.aspectRatio, aspectRatio);
        set1f(l, Input.near, near);
        set1f(l, Input.far, far);
        set1f(l, Input.rainStrength, rain);
        set1f(l, Input.thunderStrength, thunder);
        set1f(l, Input.wetness, wetness);
        set1f(l, Input.sunAngle, sun);
        set1f(l, Input.shadowAngle, sun < 0.5f ? sun : sun - 0.5f);
        set1f(l, Input.eyeAltitude, eyeAltitude);
        set1f(l, Input.screenBrightness, screenBrightness);
        set1f(l, Input.nightVision, nightVision);
        set1f(l, Input.blindness, blindness);
        set1f(l, Input.darknessFactor, 0.0f);
        set1f(l, Input.darknessLightFactor, 0.0f);
        set1f(l, Input.playerMood, 0.0f);
        set1f(l, Input.cloudHeight, cloudHeight);
        set1f(l, Input.centerDepthSmooth, centerDepthSmooth);
        set1f(l, Input.fogStart, fogStart);
        set1f(l, Input.fogEnd, fogEnd);
        set1f(l, Input.fogDensity, fogDensity);
        set1i(l, Input.fogMode, fogMode);
        set1i(l, Input.fogShape, 0);
        set1i(l, Input.isEyeInWater, eyeMaterial);
        set1i(l, Input.worldTime, worldTime);
        set1i(l, Input.worldDay, worldDay);
        set1i(l, Input.moonPhase, moonPhase);
        set1i(l, Input.heldItemId, heldItemId);
        set1i(l, Input.heldItemId2, heldItemId2);
        set1i(l, Input.heldBlockLightValue, heldBlockLightValue);
        set1i(l, Input.heldBlockLightValue2, heldBlockLightValue2);
        set2i(l, Input.eyeBrightness, eyeBlockLight, eyeSkyLight);
        set2i(l, Input.eyeBrightnessSmooth, Math.round(eyeBlockLightSmooth), Math.round(eyeSkyLightSmooth));
        set2i(l, Input.atlasSize, atlasWidth, atlasHeight);
        set3f(l, Input.fogColor, fog.get(0), fog.get(1), fog.get(2));
        set3f(l, Input.skyColor, (float) sky.x, (float) sky.y, (float) sky.z);
        set3f(l, Input.sunPosition, sunPosition.x, sunPosition.y, sunPosition.z);
        set3f(l, Input.moonPosition, -sunPosition.x, -sunPosition.y, -sunPosition.z);
        set3f(l, Input.upPosition, upPosition.x, upPosition.y, upPosition.z);
        set3f(l, Input.shadowLightPosition, shadowLightPosition.x, shadowLightPosition.y, shadowLightPosition.z);
        set3f(l, Input.eyePosition, eyePosX, eyePosY, eyePosZ);
        set3f(l, Input.relativeEyePosition, 0.0f, 0.0f, 0.0f);
        set3f(l, Input.playerLookVector, playerLook.x, playerLook.y, playerLook.z);
        set3f(l, Input.velocity, velX, velY, velZ);
        set3f(l, Input.endFlashPosition, 0.0f, 0.0f, 0.0f);
        set1f(l, Input.endFlashIntensity, 0.0f);
        set1f(l, Input.currentPlayerHealth, playerHealth);
        set1f(l, Input.maxPlayerHealth, playerMaxHealth);
        set1f(l, Input.currentPlayerArmor, playerArmor);
        set1f(l, Input.maxPlayerArmor, 20.0f);
        set1f(l, Input.currentPlayerAir, playerAir);
        set1f(l, Input.maxPlayerAir, 300.0f);
        set1f(l, Input.currentPlayerHunger, playerHunger);
        set1f(l, Input.maxPlayerHunger, 20.0f);
        int lb = l[Input.lightningBoltPosition.ordinal()];
        if (lb >= 0) {
            GL20.glUniform4f(lb, lightningX, lightningY, lightningZ, lightningW);
        }
        set1i(l, Input.heavyFog, 0);
        set1i(l, Input.isElytraFlying, elytraFlying ? 1 : 0);
        set1i(l, Input.is_invisible, invisible ? 1 : 0);
        set1i(l, Input.firstPersonCamera, firstPerson ? 1 : 0);
        set1i(l, Input.isSneaking, sneaking ? 1 : 0);
        set1i(l, Input.isSprinting, sprinting ? 1 : 0);
        set1i(l, Input.isHurt, hurt ? 1 : 0);
        set1i(l, Input.isOnGround, onGround ? 1 : 0);
        set1i(l, Input.isBurning, burning ? 1 : 0);
        set1i(l, Input.isInWater, inWater ? 1 : 0);
        set1i(l, Input.isInLava, inLava ? 1 : 0);
    }

    private static void set1f(int[] l, Input i, float v) {
        int loc = l[i.ordinal()];
        if (loc >= 0) GL20.glUniform1f(loc, v);
    }

    private static void set1i(int[] l, Input i, int v) {
        int loc = l[i.ordinal()];
        if (loc >= 0) GL20.glUniform1i(loc, v);
    }

    void refreshPostFog(Minecraft client, float partialTicks) {
        if (client == null || client.world == null) {
            return;
        }
        Entity camera = client.getRenderViewEntity();
        if (camera == null) {
            camera = client.player;
        }
        if (camera != null) {
            Material material = ActiveRenderInfo.getBlockStateAtEntityViewpoint(client.world, camera, partialTicks)
                    .getMaterial();
            eyeMaterial = material == Material.WATER ? 1 : material == Material.LAVA ? 2 : 0;
        }
        fogMode = GL11.glGetInteger(GL11.GL_FOG_MODE);
        fog.clear();
        GL11.glGetFloat(GL11.GL_FOG_COLOR, fog);
        if (fog.get(0) == 0.0f && fog.get(1) == 0.0f && fog.get(2) == 0.0f) {
            fog.clear();
            GL11.glGetFloat(GL11.GL_COLOR_CLEAR_VALUE, fog);
        }
        fogStart = GL11.glGetFloat(GL11.GL_FOG_START);
        fogEnd = GL11.glGetFloat(GL11.GL_FOG_END);
        fogDensity = GL11.glGetFloat(GL11.GL_FOG_DENSITY);
    }

    int atlasWidth() { return atlasWidth; }
    int atlasHeight() { return atlasHeight; }
    float centerDepthSmooth() { return centerDepthSmooth; }
    float fogStart() { return fogStart; }
    float fogEnd() { return fogEnd; }
    float fogDensity() { return fogDensity; }
    int fogShape() { return 0; }
    int hideGUI() { return 0; }

    private static void set2i(int[] l, Input i, int x, int y) {
        int loc = l[i.ordinal()];
        if (loc >= 0) GL20.glUniform2i(loc, x, y);
    }

    private static void set3f(int[] l, Input i, float x, float y, float z) {
        int loc = l[i.ordinal()];
        if (loc >= 0) GL20.glUniform3f(loc, x, y, z);
    }

    static final class Bindings {
        private final int[] locations = new int[INPUTS.length];
        final boolean used;

        Bindings(int program) {
            boolean active = false;
            for (Input input : INPUTS) {
                int location = program == 0 ? -1 : GL20.glGetUniformLocation(program, input.name());
                locations[input.ordinal()] = location;
                active |= location >= 0;
            }
            used = active;
        }
    }
}

package dev.froyln.koris.render;

import dev.froyln.koris.shaderpack.PackOptions;
import dev.froyln.koris.shaderpack.ProgramId;
import dev.froyln.koris.shaderpack.ProgramSet;
import dev.froyln.koris.shaderpack.ShaderExpression;
import org.lwjgl.util.vector.Matrix4f;
import org.lwjgl.util.vector.Vector3f;
import org.lwjgl.util.vector.Vector4f;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.stream.Stream;

public final class WorldUniformCheck {
    public static void run() {
        checkInputContract();
        checkReceivingPathFallbacks();
        assert WorldUniforms.shaderSunAngle(0.0f) == 0.25f;
        assert WorldUniforms.shaderSunAngle(0.25f) == 0.5f;
        assert WorldUniforms.shaderSunAngle(0.5f) == 0.75f;
        assert WorldUniforms.shaderSunAngle(0.75f) == 0.0f;
        assert Math.abs(WorldUniforms.shaderSunAngle(0.99f) - 0.24f) < 0.000001f;
        for (float path : new float[] {0, -5, 25}) {
            for (float angle : new float[] {0, 0.125f, 0.25f, 0.5f, 0.75f, 0.9f}) {
                Vector3f sun = new Vector3f();
                WorldUniforms.celestialDirection(sun, angle, path);
                Matrix4f celestial = new Matrix4f();
                celestial.rotate((float) Math.toRadians(-90), new Vector3f(0, 1, 0));
                celestial.rotate((float) Math.toRadians(path), new Vector3f(0, 0, 1));
                celestial.rotate((float) (angle * 2 * Math.PI), new Vector3f(1, 0, 0));
                Vector4f expected = Matrix4f.transform(celestial, new Vector4f(0, 100, 0, 0), null);
                assert Math.abs(sun.x - expected.x) < 0.0001f;
                assert Math.abs(sun.y - expected.y) < 0.0001f;
                assert Math.abs(sun.z - expected.z) < 0.0001f;
                Matrix4f shadow = new Matrix4f();
                shadow.rotate((float) Math.toRadians(ShadowDepthPass.lightRotation(angle)), new Vector3f(1, 0, 0));
                shadow.rotate((float) Math.toRadians(-path), new Vector3f(0, 0, 1));
                shadow.rotate((float) Math.toRadians(90), new Vector3f(0, 1, 0));
                float sign = WorldUniforms.shaderSunAngle(angle) <= 0.5f ? 1 : -1;
                Vector4f light = Matrix4f.transform(shadow, new Vector4f(sun.x * sign, sun.y * sign, sun.z * sign, 0), null);
                assert Math.abs(light.x) < 0.0001f && Math.abs(light.y) < 0.0001f;
                assert Math.abs(light.z - 100) < 0.0001f;
            }
        }
        checkCpuExpressionRegistryParity();
        java.util.Map<Object, Integer> idA = new java.util.IdentityHashMap<>();
        java.util.Map<Object, Integer> idB = new java.util.IdentityHashMap<>();
        Object stateKey = new Object();
        idA.put(stateKey, new Integer(10001));
        idB.put(stateKey, new Integer(10001));
        assert !idA.equals(idB) : "IdentityHashMap.equals uses value reference identity";
        assert WorldPostProcess.sameBlockAliases(idA, idB) : "sameBlockAliases must compare Integer values by value";
        idB.put(stateKey, new Integer(10002));
        assert !WorldPostProcess.sameBlockAliases(idA, idB);
        try {
            checkM2_3PersistenceTransactionRollback();
        } catch (IOException e) {
            throw new AssertionError("M2-3 persistence transaction check failed", e);
        }
    }

    private static void checkInputContract() {
        for (UniformRegistry.Entry entry : UniformRegistry.entries().values()) {
            assert entry.name != null && entry.canonical != null && entry.frequency != null
                    && entry.reset != null && entry.defaultValue != null;
            assert UniformRegistry.entries().containsKey(entry.canonical) : entry.name;
            assert UniformRegistry.supports(entry.name, entry.type, true, true) : entry.name;
            assert !UniformRegistry.supports(entry.name, org.lwjgl.opengl.GL20.GL_FLOAT_MAT3, true, true) : entry.name;
            System.out.println("M5_INPUT\t" + entry.name + "\t" + entry.canonical + "\t" + entry.type
                    + "\t" + entry.scope + "\t" + entry.frequency + "\t" + entry.reset + "\t" + entry.defaultValue);
        }
        for (WorldUniforms.Input input : WorldUniforms.Input.values()) {
            assert UniformRegistry.entries().get(input.name()).type == input.type : input;
        }
        assert !UniformRegistry.supports("entityId", org.lwjgl.opengl.GL11.GL_INT, false, true);
        assert !UniformRegistry.supports("shadowtex0", org.lwjgl.opengl.GL20.GL_SAMPLER_2D, true, false);
        assert !UniformRegistry.supports("unknownInput", org.lwjgl.opengl.GL11.GL_FLOAT, true, true);
        assert UniformRegistry.supports("gcolor", org.lwjgl.opengl.GL30.GL_INT_SAMPLER_2D, false, false);
        assert UniformRegistry.supports("shadowtex0", org.lwjgl.opengl.GL20.GL_SAMPLER_2D_SHADOW, true, true);
        assert UniformRegistry.samplerName("gtexture", false).equals("texture");
        assert UniformRegistry.samplerName("shadow", false).equals("shadowtex0");
        assert UniformRegistry.samplerName("shadow", true).equals("shadowtex1");
        assert UniformRegistry.samplerName("watershadow", true).equals("shadowtex0");
        for (int texture : new int[] {0, 4, 5}) PackPrograms.requireCasterTexture(texture, 1, 2, 3);
        for (int texture : new int[] {1, 2, 3}) {
            try {
                PackPrograms.requireCasterTexture(texture, 1, 2, 3);
                throw new AssertionError("Accepted attached caster texture " + texture);
            } catch (IllegalStateException expected) {
                assert expected.getMessage().contains("Shadow pass cannot sample its own targets");
            }
        }
        for (PackPrograms.SamplerKind kind : PackPrograms.SamplerKind.values()) {
            PackPrograms.SamplerList list = new PackPrograms.SamplerList();
            list.bindings.add(new PackPrograms.SamplerBinding(kind, 3, 0, null));
            for (boolean color0 : new boolean[] {false, true}) {
                for (boolean color1 : new boolean[] {false, true}) {
                    boolean attached = kind == PackPrograms.SamplerKind.SHADOW_DEPTH0
                            || color0 && kind == PackPrograms.SamplerKind.SHADOW_COLOR0
                            || color1 && kind == PackPrograms.SamplerKind.SHADOW_COLOR1;
                    try {
                        PackPrograms.requireCasterAttachments(list, color0, color1);
                        assert !attached : kind;
                    } catch (IllegalStateException expected) {
                        assert attached : kind;
                        assert expected.getMessage().contains("Shadow pass cannot sample its own targets");
                    }
                }
            }
        }
        assert CameraUniforms.nextFrame(720719) == 0;
        assert CameraUniforms.wrapTime(3599.5f, 0.75f) == 0.25f;
        assert !CameraUniforms.jumped(16, 0, 0);
        assert CameraUniforms.jumped(-19.5, 31, 0.5);
        assert CameraUniforms.validHistoryStep(64, 0, 0, 1_000_000_000L);
        assert !CameraUniforms.validHistoryStep(64.01, 0, 0, 1);
        assert !CameraUniforms.validHistoryStep(Double.NaN, 0, 0, 1);
        assert !CameraUniforms.validHistoryStep(0, 0, 0, -1);
        assert !CameraUniforms.validHistoryStep(0, 0, 0, 1_000_000_001L);
        java.nio.FloatBuffer forward = org.lwjgl.BufferUtils.createFloatBuffer(16);
        java.nio.FloatBuffer backward = org.lwjgl.BufferUtils.createFloatBuffer(16);
        Matrix4f model = new Matrix4f();
        model.translate(new Vector3f(120, -17, 31));
        model.rotate(0.7f, new Vector3f(0, 1, 0));
        model.store(forward);
        forward.flip();
        CameraUniforms.invertMatrix(forward, backward, new Matrix4f(), new Matrix4f());
        Matrix4f inverse = new Matrix4f();
        inverse.load(backward);
        Matrix4f identity = Matrix4f.mul(model, inverse, null);
        java.nio.FloatBuffer values = org.lwjgl.BufferUtils.createFloatBuffer(16);
        identity.store(values);
        values.flip();
        for (int i = 0; i < 16; i++) assert Math.abs(values.get() - (i % 5 == 0 ? 1 : 0)) < 0.0001f;
        model.setZero();
        forward.clear();
        model.store(forward);
        forward.flip();
        CameraUniforms.invertMatrix(forward, backward, new Matrix4f(), inverse);
        assert inverse.m00 == 1 && inverse.m11 == 1 && inverse.m22 == 1 && inverse.m33 == 1;
        assert PackPrograms.requireTextureUnit(15, 16) == 15;
        Map<Integer, Boolean> modes = new java.util.HashMap<>();
        PackPrograms.requireShadowSampling(modes, 0, false);
        PackPrograms.requireShadowSampling(modes, 1, true);
        PackPrograms.requireShadowSampling(modes, 0, false);
        try {
            PackPrograms.requireShadowSampling(modes, 0, true);
            throw new AssertionError("Accepted conflicting shadow state ownership");
        } catch (IllegalStateException expected) {
            assert expected.getMessage().contains("Conflicting ordinary/comparison");
        }
        for (int unit : new int[] {-1, 16}) {
            try {
                PackPrograms.requireTextureUnit(unit, 16);
                throw new AssertionError("Accepted out-of-range texture unit " + unit);
            } catch (IllegalStateException expected) {
                assert expected.getMessage().contains("exceeds limit");
            }
        }
        System.out.println("M5 typed registry and camera history boundary checks passed: "
                + UniformRegistry.entries().size() + " names");
    }

    private static void checkReceivingPathFallbacks() {
        Map<ProgramId, ProgramSet.ProgramSource> direct = new EnumMap<>(ProgramId.class);
        direct.put(ProgramId.TERRAIN, fallbackSource(ProgramId.TERRAIN));
        ProgramSet terrainOnly = new ProgramSet("root", true, false, false, direct, Collections.emptyMap());
        java.util.Set<ProgramId> bridge = EnumSet.of(ProgramId.TERRAIN);
        for (ProgramId receiver : new ProgramId[] {ProgramId.TERRAIN_SOLID, ProgramId.TERRAIN_CUTOUT, ProgramId.WATER}) {
            assert PackPrograms.resolveGeometryFallback(terrainOnly, receiver, bridge) == ProgramId.TERRAIN;
        }
        for (ProgramId receiver : new ProgramId[] {ProgramId.BLOCK, ProgramId.DAMAGED_BLOCK}) {
            assert terrainOnly.resolvedId(receiver) == ProgramId.TERRAIN;
            assert PackPrograms.resolveGeometryFallback(terrainOnly, receiver, bridge) == null;
            assert PackPrograms.resolveGeometryFallback(terrainOnly, receiver, Collections.emptySet()) == ProgramId.TERRAIN;
        }
        direct.put(ProgramId.TEXTURED_LIT, fallbackSource(ProgramId.TEXTURED_LIT));
        ProgramSet withAncestor = new ProgramSet("root", true, false, false, direct, Collections.emptyMap());
        for (ProgramId receiver : new ProgramId[] {ProgramId.BLOCK, ProgramId.DAMAGED_BLOCK}) {
            assert PackPrograms.resolveGeometryFallback(withAncestor, receiver, bridge) == ProgramId.TEXTURED_LIT;
        }
        direct.put(ProgramId.BLOCK, fallbackSource(ProgramId.BLOCK));
        direct.put(ProgramId.DAMAGED_BLOCK, fallbackSource(ProgramId.DAMAGED_BLOCK));
        ProgramSet withDirect = new ProgramSet("root", true, false, false, direct, Collections.emptyMap());
        assert PackPrograms.resolveGeometryFallback(withDirect, ProgramId.BLOCK, bridge) == ProgramId.BLOCK;
        assert PackPrograms.resolveGeometryFallback(withDirect, ProgramId.DAMAGED_BLOCK, bridge) == ProgramId.DAMAGED_BLOCK;
        direct.put(ProgramId.TEXTURED, fallbackSource(ProgramId.TEXTURED));
        bridge.add(ProgramId.TEXTURED_LIT);
        ProgramSet skipTwo = new ProgramSet("root", true, false, false, direct, Collections.emptyMap());
        assert PackPrograms.resolveGeometryFallback(skipTwo, ProgramId.TERRAIN_SOLID, bridge) == ProgramId.TERRAIN;
        direct.remove(ProgramId.BLOCK);
        direct.remove(ProgramId.DAMAGED_BLOCK);
        skipTwo = new ProgramSet("root", true, false, false, direct, Collections.emptyMap());
        assert PackPrograms.resolveGeometryFallback(skipTwo, ProgramId.BLOCK, bridge) == ProgramId.TEXTURED;
        assert PackPrograms.resolveGeometryFallback(skipTwo, ProgramId.DAMAGED_BLOCK, bridge) == ProgramId.TEXTURED;
        System.out.println("M3-1 receiving-path compiled fallback capability checks passed");
    }

    private static ProgramSet.ProgramSource fallbackSource(ProgramId id) {
        return new ProgramSet.ProgramSource(id.sourceName, id, null, -1, null, null, null, null, 1.0f, false);
    }

    private static void checkM2_3PersistenceTransactionRollback() throws IOException {
        Path tmp = Files.createTempDirectory("koris-m2-3-tx");
        try {
            Path configDir = tmp.resolve("config");
            Path selectionFile = configDir.resolve("koris-pack.txt");
            String packName = "tx-pack.zip";
            Path optFile = PackOptions.optionsFile(configDir, packName);
            PackOptions.Selection initialSel = new PackOptions.Selection("LOW", Collections.singletonMap("TINT", "1"));
            PackOptions.Selection nextSel = new PackOptions.Selection("HIGH", Collections.singletonMap("TINT", "2"));

            Object priorPipeline = new Object();
            Object candidatePipeline = new Object();

            // 1. Oversized existing options file (> MAX_PERSIST_BYTES): fails bounded snapshot read, preserves bytes & pipeline
            byte[] oversized = new byte[PackOptions.MAX_PERSIST_BYTES + 17];
            Arrays.fill(oversized, (byte) 'X');
            Files.createDirectories(optFile.getParent());
            Files.write(optFile, oversized);
            boolean[] deleted = { false };
            Object active = priorPipeline;
            try {
                active = WorldPostProcess.commitPersistence(priorPipeline, candidatePipeline,
                        () -> deleted[0] = true, configDir, selectionFile, packName, nextSel,
                        true, true, WorldPostProcess.DEFAULT_PERSISTENCE);
                throw new AssertionError("Expected oversized snapshot read rejection");
            } catch (IOException expected) {
                assert expected.getMessage() != null && expected.getMessage().contains("too large") : expected.getMessage();
            }
            assert deleted[0] : "Candidate must be deleted on oversized snapshot failure";
            assert active == priorPipeline : "Prior pipeline must survive oversized snapshot failure";
            assert Files.exists(optFile) && Arrays.equals(oversized, Files.readAllBytes(optFile))
                    : "Oversized existing options file must be preserved untouched";

            // Seed valid prior options file
            PackOptions.writeSelectionToFile(optFile, packName, initialSel);
            byte[] priorBytes = Files.readAllBytes(optFile);

            // 2. Failure injection: snapshot read IOException must NOT call write/restore, preserves prior bytes & pipeline
            int[] calls = { 0, 0 }; // [0]=writeOptions, [1]=restoreOptions
            deleted[0] = false;
            WorldPostProcess.PersistenceOps failReadOps = new WorldPostProcess.PersistenceOps() {
                @Override public byte[] readSnapshot(Path f) throws IOException {
                    throw new IOException("injected snapshot read failure");
                }
                @Override public void writeOptions(Path f, String p, PackOptions.Selection s) throws IOException {
                    calls[0]++;
                    WorldPostProcess.DEFAULT_PERSISTENCE.writeOptions(f, p, s);
                }
                @Override public void restoreOptions(Path f, byte[] prev) throws IOException {
                    calls[1]++;
                    WorldPostProcess.DEFAULT_PERSISTENCE.restoreOptions(f, prev);
                }
                @Override public void writeSelection(Path f, String p) throws IOException {
                    WorldPostProcess.DEFAULT_PERSISTENCE.writeSelection(f, p);
                }
            };
            try {
                active = WorldPostProcess.commitPersistence(priorPipeline, candidatePipeline,
                        () -> deleted[0] = true, configDir, selectionFile, packName, nextSel,
                        true, true, failReadOps);
                throw new AssertionError("Expected injected snapshot read failure");
            } catch (IOException expected) {
                assert expected.getMessage().contains("injected snapshot read failure");
            }
            assert calls[0] == 0 && calls[1] == 0 : "Snapshot failure must not write or restore: " + Arrays.toString(calls);
            assert deleted[0] && active == priorPipeline;
            assert Arrays.equals(priorBytes, Files.readAllBytes(optFile))
                    : "Prior bytes must survive snapshot read failure";

            // 3. Failure injection: pre-replacement write failure must NOT restore/delete existing path
            calls[0] = 0; calls[1] = 0; deleted[0] = false;
            WorldPostProcess.PersistenceOps failFirstWriteOps = new WorldPostProcess.PersistenceOps() {
                @Override public byte[] readSnapshot(Path f) throws IOException {
                    return WorldPostProcess.DEFAULT_PERSISTENCE.readSnapshot(f);
                }
                @Override public void writeOptions(Path f, String p, PackOptions.Selection s) throws IOException {
                    calls[0]++;
                    throw new IOException("injected pre-replacement write failure");
                }
                @Override public void restoreOptions(Path f, byte[] prev) throws IOException {
                    calls[1]++;
                    WorldPostProcess.DEFAULT_PERSISTENCE.restoreOptions(f, prev);
                }
                @Override public void writeSelection(Path f, String p) throws IOException {
                    WorldPostProcess.DEFAULT_PERSISTENCE.writeSelection(f, p);
                }
            };
            try {
                active = WorldPostProcess.commitPersistence(priorPipeline, candidatePipeline,
                        () -> deleted[0] = true, configDir, selectionFile, packName, nextSel,
                        true, true, failFirstWriteOps);
                throw new AssertionError("Expected injected pre-replacement failure");
            } catch (IOException expected) {
                assert expected.getMessage().contains("injected pre-replacement write failure");
            }
            assert calls[0] == 1 && calls[1] == 0 : "Pre-replacement failure must not invoke restore";
            assert deleted[0] && active == priorPipeline;
            assert Arrays.equals(priorBytes, Files.readAllBytes(optFile));

            // 4. Failure injection: second write (selectionFile) failure AFTER committed replacement restores prior bytes atomically
            boolean[] sawNewBytesBeforeSecondWrite = { false };
            boolean[] restoreInvoked = { false };
            deleted[0] = false;
            WorldPostProcess.PersistenceOps failSecondWriteOps = new WorldPostProcess.PersistenceOps() {
                @Override public byte[] readSnapshot(Path f) throws IOException {
                    return WorldPostProcess.DEFAULT_PERSISTENCE.readSnapshot(f);
                }
                @Override public void writeOptions(Path f, String p, PackOptions.Selection s) throws IOException {
                    WorldPostProcess.DEFAULT_PERSISTENCE.writeOptions(f, p, s);
                }
                @Override public void restoreOptions(Path f, byte[] prev) throws IOException {
                    restoreInvoked[0] = true;
                    WorldPostProcess.DEFAULT_PERSISTENCE.restoreOptions(f, prev);
                }
                @Override public void writeSelection(Path f, String p) throws IOException {
                    String written = new String(Files.readAllBytes(optFile), StandardCharsets.UTF_8);
                    sawNewBytesBeforeSecondWrite[0] = written.contains("koris.profile=HIGH");
                    throw new IOException("injected second write failure");
                }
            };
            try {
                active = WorldPostProcess.commitPersistence(priorPipeline, candidatePipeline,
                        () -> deleted[0] = true, configDir, selectionFile, packName, nextSel,
                        true, true, failSecondWriteOps);
                throw new AssertionError("Expected injected second write failure");
            } catch (IOException expected) {
                assert expected.getMessage().contains("injected second write failure");
            }
            assert sawNewBytesBeforeSecondWrite[0] : "Replacement must have committed before second write";
            assert restoreInvoked[0] : "Atomic restore must run after committed replacement + second write failure";
            assert deleted[0] && active == priorPipeline;
            assert Arrays.equals(priorBytes, Files.readAllBytes(optFile))
                    : "Prior bytes must be restored atomically after second write failure";
            try (Stream<Path> s = Files.list(optFile.getParent())) {
                assert s.noneMatch(p -> p.getFileName().toString().endsWith(".tmp"))
                        : "Atomic restore must not leave temporary files behind";
            }

            // 5. Second write failure when no prior options file existed deletes newly created options file
            Files.delete(optFile);
            deleted[0] = false;
            restoreInvoked[0] = false;
            try {
                active = WorldPostProcess.commitPersistence(priorPipeline, candidatePipeline,
                        () -> deleted[0] = true, configDir, selectionFile, packName, nextSel,
                        true, true, failSecondWriteOps);
                throw new AssertionError("Expected injected second write failure (no prior file)");
            } catch (IOException expected) {
                assert expected.getMessage().contains("injected second write failure");
            }
            assert restoreInvoked[0] && deleted[0] && active == priorPipeline;
            assert !Files.exists(optFile) : "Newly created options file must be removed when no prior file existed";
        } finally {
            try (Stream<Path> walk = Files.walk(tmp)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                    try { Files.deleteIfExists(p); } catch (IOException ignored) {}
                });
            }
        }
    }

    private static void checkCpuExpressionRegistryParity() {
        Map<String, ShaderExpression.InputSpec> registered = ShaderExpression.builtinInputs();
        Map<String, ShaderExpression.ExprType> provided = CameraUniforms.providedCpuInputTypes();
        assert registered.keySet().equals(provided.keySet())
                : "Mismatch between ShaderExpression.builtinInputs() and CameraUniforms.populateCpuInputs(): "
                + "registered=" + registered.keySet() + ", provided=" + provided.keySet();
        for (Map.Entry<String, ShaderExpression.InputSpec> entry : registered.entrySet()) {
            ShaderExpression.ExprType actual = provided.get(entry.getKey());
            assert actual == entry.getValue().type
                    : "Type mismatch for " + entry.getKey() + ": expected " + entry.getValue().type + ", got " + actual;
        }
        Map<String, ShaderExpression.Value> sample = CameraUniforms.snapshotCpuInputs(new WorldUniforms());
        assert Math.abs(sample.get("cloudHeight").floatVal - 128.0) < 1e-6
                : "Expected WorldUniforms default cloudHeight=128.0, got " + sample.get("cloudHeight").floatVal;
    }
}

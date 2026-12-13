package dev.froyln.koris.shaderpack;

import dev.froyln.koris.render.PassPlan;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

public final class ProgramGraphCheck {
    private static final String VSH = "#version 120\nvoid main() { gl_Position = gl_Vertex; }\n";
    private static final String FSH = "#version 120\nvoid main() { gl_FragColor = vec4(1.0); }\n";

    private ProgramGraphCheck() {
    }

    public static void run(Path root) throws Exception {
        checkEveryGraphEdge();
        checkDirectVsFallbackAndDisabledParentChild(root);
        checkSparseNumberedArraysAndStage0To99Ordering(root);
        checkMissingPairs(root);
        checkNoFinalValidGraphPassthrough(root);
        checkUnknownAndUnimplementedStages(root);
        checkGeometryTessellationAndComputeOnlyRejections(root);
        checkPureSchedulerWithoutGl(root);
        System.out.println("M3 program registry, fallback graph, rejections and pure raster scheduler checks passed");
    }

    private static void checkEveryGraphEdge() {
        Map<ProgramId, ProgramId> expectedFallbacks = new EnumMap<>(ProgramId.class);
        expectedFallbacks.put(ProgramId.SHADOW, null);
        expectedFallbacks.put(ProgramId.SHADOW_SOLID, ProgramId.SHADOW);
        expectedFallbacks.put(ProgramId.SHADOW_CUTOUT, ProgramId.SHADOW);
        expectedFallbacks.put(ProgramId.SHADOW_WATER, ProgramId.SHADOW);
        expectedFallbacks.put(ProgramId.SHADOW_ENTITIES, ProgramId.SHADOW);
        expectedFallbacks.put(ProgramId.SHADOW_LIGHTNING, ProgramId.SHADOW_ENTITIES);
        expectedFallbacks.put(ProgramId.SHADOW_BLOCK, ProgramId.SHADOW);

        expectedFallbacks.put(ProgramId.BASIC, null);
        expectedFallbacks.put(ProgramId.TEXTURED, ProgramId.BASIC);
        expectedFallbacks.put(ProgramId.TEXTURED_LIT, ProgramId.TEXTURED);
        expectedFallbacks.put(ProgramId.SKY_BASIC, ProgramId.BASIC);
        expectedFallbacks.put(ProgramId.SKY_TEXTURED, ProgramId.TEXTURED);
        expectedFallbacks.put(ProgramId.CLOUDS, ProgramId.TEXTURED);

        expectedFallbacks.put(ProgramId.TERRAIN, ProgramId.TEXTURED_LIT);
        expectedFallbacks.put(ProgramId.TERRAIN_SOLID, ProgramId.TERRAIN);
        expectedFallbacks.put(ProgramId.TERRAIN_CUTOUT, ProgramId.TERRAIN);
        expectedFallbacks.put(ProgramId.DAMAGED_BLOCK, ProgramId.TERRAIN);

        expectedFallbacks.put(ProgramId.BLOCK, ProgramId.TERRAIN);
        expectedFallbacks.put(ProgramId.BLOCK_TRANSLUCENT, ProgramId.BLOCK);
        expectedFallbacks.put(ProgramId.BEACON_BEAM, ProgramId.TEXTURED);
        expectedFallbacks.put(ProgramId.ITEM, ProgramId.TEXTURED_LIT);

        expectedFallbacks.put(ProgramId.ENTITIES, ProgramId.TEXTURED_LIT);
        expectedFallbacks.put(ProgramId.ENTITIES_TRANSLUCENT, ProgramId.ENTITIES);
        expectedFallbacks.put(ProgramId.LIGHTNING, ProgramId.ENTITIES);
        expectedFallbacks.put(ProgramId.PARTICLES, ProgramId.TEXTURED_LIT);
        expectedFallbacks.put(ProgramId.PARTICLES_TRANSLUCENT, ProgramId.PARTICLES);
        expectedFallbacks.put(ProgramId.ENTITIES_GLOWING, ProgramId.ENTITIES);
        expectedFallbacks.put(ProgramId.ARMOR_GLINT, ProgramId.TEXTURED);
        expectedFallbacks.put(ProgramId.SPIDER_EYES, ProgramId.TEXTURED);

        expectedFallbacks.put(ProgramId.HAND, ProgramId.TEXTURED_LIT);
        expectedFallbacks.put(ProgramId.WEATHER, ProgramId.TEXTURED_LIT);
        expectedFallbacks.put(ProgramId.WATER, ProgramId.TERRAIN);
        expectedFallbacks.put(ProgramId.HAND_WATER, ProgramId.HAND);
        expectedFallbacks.put(ProgramId.FINAL, null);

        assert expectedFallbacks.size() == ProgramId.values().length
                : "Every ProgramId must be covered in edge audit";

        for (ProgramId id : ProgramId.values()) {
            assert id.fallback == expectedFallbacks.get(id)
                    : "Fallback edge mismatch for " + id + ": got " + id.fallback;
            assert ProgramId.fromSourceName(id.sourceName) == id
                    : "Reverse lookup failed for " + id.sourceName;
            // Verify acyclic chain
            int hops = 0;
            ProgramId cur = id;
            while (cur != null) {
                cur = cur.fallback;
                hops++;
                assert hops <= ProgramId.values().length : "Cycle detected at " + id;
            }
        }

        // Verify exact ProgramSet resolution for every edge individually
        for (ProgramId id : ProgramId.values()) {
            if (id.fallback == null) {
                continue;
            }
            Map<ProgramId, ProgramSet.ProgramSource> parentOnly = new EnumMap<>(ProgramId.class);
            parentOnly.put(id.fallback, dummySource(id.fallback));
            ProgramSet set = new ProgramSet("root", true, false, false, parentOnly, Collections.emptyMap());
            assert !set.hasDirect(id) : "Child must not be marked direct: " + id;
            assert set.hasDirect(id.fallback) : "Parent must be marked direct: " + id.fallback;
            assert set.resolvedId(id) == id.fallback
                    : "Edge " + id + " -> " + id.fallback + " failed: resolved to " + set.resolvedId(id);
            assert set.resolve(id).name.equals(id.fallback.sourceName)
                    : "Fallback must preserve resolved program's source name";
        }
    }

    private static void checkDirectVsFallbackAndDisabledParentChild(Path root) throws Exception {
        PackEnvironment env = PackEnvironment.offline(460, 460);

        // 1. BASIC-only pack: every gbuffers stage resolves up the fallback tree to BASIC
        Path basicDir = Files.createDirectories(root.resolve("basic-fallback/shaders"));
        writePair(basicDir, "final");
        writePair(basicDir, "gbuffers_basic");
        FinalPack basicPack = FinalPack.read(root, "basic-fallback", env);
        assert basicPack.programSet.hasDirect(ProgramId.BASIC);
        for (ProgramId id : ProgramId.values()) {
            if (id.group == ProgramId.Group.GBUFFERS) {
                assert basicPack.programSet.resolvedId(id) == ProgramId.BASIC
                        : "Expected " + id + " to fall back to BASIC, got " + basicPack.programSet.resolvedId(id);
                assert (id == ProgramId.BASIC) == basicPack.programSet.hasDirect(id);
            }
        }
        assert basicPack.programSet.resolve(ProgramId.SHADOW) == null;

        // 2. Final-only pack: safe vanilla fallback (null) for all gbuffers/shadow
        Path finalDir = Files.createDirectories(root.resolve("final-only/shaders"));
        writePair(finalDir, "final");
        FinalPack finalOnly = FinalPack.read(root, "final-only", env);
        for (ProgramId id : ProgramId.values()) {
            if (id != ProgramId.FINAL) {
                assert finalOnly.programSet.resolve(id) == null : "Expected null fallback for " + id;
            }
        }

        // 3. Disabled parent and disabled child behavior via profiles & program.*.enabled
        Path hierarchy = Files.createDirectories(root.resolve("hierarchy/shaders"));
        writePair(hierarchy, "final");
        writePair(hierarchy, "gbuffers_textured_lit");
        writePair(hierarchy, "gbuffers_terrain");
        writePair(hierarchy, "gbuffers_terrain_solid");
        writePair(hierarchy, "gbuffers_hand");
        writePair(hierarchy, "gbuffers_hand_water");
        write(hierarchy, "shaders.properties",
                "profile.DISABLE_CHILD = !program.gbuffers_terrain_solid !program.gbuffers_hand_water\n"
                + "profile.DISABLE_PARENT = !program.gbuffers_terrain !program.gbuffers_hand\n");

        FinalPack allActive = FinalPack.read(root, "hierarchy", env);
        assert allActive.programSet.resolvedId(ProgramId.TERRAIN_SOLID) == ProgramId.TERRAIN_SOLID;
        assert allActive.programSet.resolvedId(ProgramId.TERRAIN_CUTOUT) == ProgramId.TERRAIN;
        assert allActive.programSet.resolvedId(ProgramId.WATER) == ProgramId.TERRAIN;
        assert allActive.programSet.resolvedId(ProgramId.HAND) == ProgramId.HAND;
        assert allActive.programSet.resolvedId(ProgramId.HAND_WATER) == ProgramId.HAND_WATER;

        // Disable children -> children fall back to parents
        FinalPack noChild = FinalPack.read(root, "hierarchy", env,
                new PackOptions.Selection("DISABLE_CHILD", Collections.emptyMap()));
        assert !noChild.programSet.hasDirect(ProgramId.TERRAIN_SOLID);
        assert noChild.programSet.resolvedId(ProgramId.TERRAIN_SOLID) == ProgramId.TERRAIN;
        assert !noChild.programSet.hasDirect(ProgramId.HAND_WATER);
        assert noChild.programSet.resolvedId(ProgramId.HAND_WATER) == ProgramId.HAND;

        // Disable parents -> enabled children stay direct; siblings skip disabled parent to grandparent!
        FinalPack noParent = FinalPack.read(root, "hierarchy", env,
                new PackOptions.Selection("DISABLE_PARENT", Collections.emptyMap()));
        assert !noParent.programSet.hasDirect(ProgramId.TERRAIN);
        assert noParent.programSet.hasDirect(ProgramId.TERRAIN_SOLID);
        assert noParent.programSet.resolvedId(ProgramId.TERRAIN_SOLID) == ProgramId.TERRAIN_SOLID;
        assert noParent.programSet.resolvedId(ProgramId.TERRAIN_CUTOUT) == ProgramId.TEXTURED_LIT;
        assert noParent.programSet.resolvedId(ProgramId.WATER) == ProgramId.TEXTURED_LIT;
        assert !noParent.programSet.hasDirect(ProgramId.HAND);
        assert noParent.programSet.hasDirect(ProgramId.HAND_WATER);
        assert noParent.programSet.resolvedId(ProgramId.HAND_WATER) == ProgramId.HAND_WATER;
        assert noParent.programSet.resolvedId(ProgramId.HAND) == ProgramId.TEXTURED_LIT;

        // Condition-disabled child with broken include must not fail load and must fall back cleanly
        write(hierarchy, "gbuffers_terrain_cutout.vsh", "#include \"missing_disabled_cutout.glsl\"\n");
        write(hierarchy, "gbuffers_terrain_cutout.fsh", FSH);
        write(hierarchy, "shaders.properties", "program.gbuffers_terrain_cutout.enabled=false\n");
        FinalPack condDisabledChild = FinalPack.read(root, "hierarchy", env);
        assert !condDisabledChild.programSet.hasDirect(ProgramId.TERRAIN_CUTOUT);
        assert condDisabledChild.programSet.resolvedId(ProgramId.TERRAIN_CUTOUT) == ProgramId.TERRAIN;
    }

    private static void checkSparseNumberedArraysAndStage0To99Ordering(Path root) throws Exception {
        PackEnvironment env = PackEnvironment.offline(460, 460);
        Path sh = Files.createDirectories(root.resolve("sparse-arrays/shaders"));
        writePair(sh, "final");
        writePair(sh, "gbuffers_terrain_solid");
        writePair(sh, "shadow");
        int[] indices = { 99, 10, 2, 0, 1 };
        for (ProgramArrayId arrayId : ProgramArrayId.values()) {
            for (int idx : indices) {
                writePair(sh, arrayId.stageName(idx));
            }
        }
        write(sh, "shaders.properties",
                "scale.setup = 0.5\n"
                + "scale.begin99 = 0.75\n"
                + "scale.prepare10 = 0.25\n"
                + "scale.deferred2 = 0.5\n"
                + "scale.composite99 = 0.5\n");

        FinalPack pack = FinalPack.read(root, "sparse-arrays", env);
        for (ProgramArrayId arrayId : ProgramArrayId.values()) {
            List<ProgramSet.ProgramSource> arr = pack.programSet.array(arrayId);
            assert arr.size() == 5 : "Expected 5 entries for " + arrayId + ", got " + arr.size();
            List<String> names = new ArrayList<>();
            for (ProgramSet.ProgramSource src : arr) {
                names.add(src.name);
            }
            List<String> expected = Arrays.asList(
                    arrayId.prefix, arrayId.prefix + "1", arrayId.prefix + "2",
                    arrayId.prefix + "10", arrayId.prefix + "99");
            assert names.equals(expected) : "Ordering mismatch for " + arrayId + ": " + names;
            assert arr.get(0).arrayIndex == 0 && arr.get(4).arrayIndex == 99;
        }
        assert pack.programSet.array(ProgramArrayId.SETUP).get(0).scale == 0.5f;
        assert pack.programSet.array(ProgramArrayId.BEGIN).get(4).scale == 0.75f;
        assert pack.programSet.array(ProgramArrayId.PREPARE).get(3).scale == 0.25f;
        assert pack.programSet.array(ProgramArrayId.DEFERRED).get(2).scale == 0.5f;
        assert pack.programSet.array(ProgramArrayId.COMPOSITE).get(4).scale == 0.5f;

        // Without shadow, shadowcomp is marked inactive and excluded from active array
        Files.delete(sh.resolve("shadow.vsh"));
        Files.delete(sh.resolve("shadow.fsh"));
        FinalPack noShadow = FinalPack.read(root, "sparse-arrays", env);
        assert noShadow.programSet.array(ProgramArrayId.SHADOWCOMP).isEmpty();
        assert "inactive (no shadow pass)".equals(noShadow.diagnostics.sources().get("shadowcomp"));
    }

    private static void checkMissingPairs(Path root) throws Exception {
        PackEnvironment env = PackEnvironment.offline(460, 460);
        String[] stages = {
                "gbuffers_terrain_solid", "gbuffers_terrain_cutout", "gbuffers_hand_water",
                "setup", "begin", "prepare", "shadowcomp", "deferred99", "composite99"
        };
        for (String stage : stages) {
            Path sh = Files.createDirectories(root.resolve("missing-v-" + stage + "/shaders"));
            writePair(sh, "final");
            writePair(sh, "gbuffers_terrain");
            writePair(sh, "gbuffers_hand");
            writePair(sh, "shadow");
            write(sh, stage + ".fsh", FSH);
            rejects(root, "missing-v-" + stage, env, "Missing shader source: " + stage + ".vsh");

            Path sh2 = Files.createDirectories(root.resolve("missing-f-" + stage + "/shaders"));
            writePair(sh2, "final");
            writePair(sh2, "gbuffers_terrain");
            writePair(sh2, "gbuffers_hand");
            writePair(sh2, "shadow");
            write(sh2, stage + ".vsh", VSH);
            rejects(root, "missing-f-" + stage, env, "Missing shader source: " + stage + ".fsh");
        }
        // Half-pair final
        Path halfFinal = Files.createDirectories(root.resolve("half-final/shaders"));
        writePair(halfFinal, "gbuffers_terrain");
        write(halfFinal, "final.vsh", VSH);
        rejects(root, "half-final", env, "Missing shader source: final.fsh");
    }

    private static void checkNoFinalValidGraphPassthrough(Path root) throws Exception {
        PackEnvironment env = PackEnvironment.offline(460, 460);
        Path sh = Files.createDirectories(root.resolve("no-final-valid/shaders"));
        writePair(sh, "setup");
        writePair(sh, "begin");
        writePair(sh, "prepare");
        writePair(sh, "gbuffers_terrain_solid");
        writePair(sh, "deferred");
        writePair(sh, "composite");

        FinalPack pack = FinalPack.read(root, "no-final-valid", env);
        assert pack.finalPassthrough;
        assert pack.programSet.finalPassthrough;
        assert pack.programSet.finalProgram().passthrough;
        assert "active (passthrough)".equals(pack.diagnostics.sources().get("final"));
        PassPlan plan = PassPlan.build(pack.programSet, env.defines);
        assert plan.finalPass != null && plan.finalPass.passthrough;
        assert "final (passthrough)".equals(plan.finalPass.name);
        List<PassPlan.FrameEvent> events = plan.planFrame(true);
        assert events.get(events.size() - 2).phase == PassPlan.Phase.FINAL;
        assert events.get(events.size() - 1).phase == PassPlan.Phase.HUD;
    }

    private static void checkUnknownAndUnimplementedStages(Path root) throws Exception {
        PackEnvironment env = PackEnvironment.offline(460, 460);
        String[] unknownStages = {
                "gbuffers_unknown.fsh", "composite0.fsh", "composite100.fsh",
                "deferred0.vsh", "prepare100.fsh", "setup0.fsh", "begin100.vsh",
                "shadowcomp0.fsh", "shadowcomp100.fsh", "custom_stage.fsh"
        };
        for (String file : unknownStages) {
            String dirName = "unknown-" + file.replace('.', '_');
            Path sh = Files.createDirectories(root.resolve(dirName + "/shaders"));
            writePair(sh, "final");
            write(sh, file, FSH);
            FinalPack.read(root, dirName, env);
        }

        String[] supportedOptionalStages = {
                "gbuffers_item", "gbuffers_block_translucent",
                "gbuffers_particles", "gbuffers_particles_translucent",
                "shadow_solid", "shadow_cutout", "shadow_water",
                "shadow_entities", "shadow_lightning", "shadow_block"
        };
        for (String stage : supportedOptionalStages) {
            String dirName = "opt-" + stage;
            Path sh = Files.createDirectories(root.resolve(dirName + "/shaders"));
            writePair(sh, "final");
            if (stage.startsWith("shadow")) {
                writePair(sh, "gbuffers_terrain");
            }
            writePair(sh, stage);
            FinalPack loaded = FinalPack.read(root, dirName, env);
            assert loaded.programSet.hasDirect(ProgramId.fromSourceName(stage)) : stage;
            write(sh, "shaders.properties", "program." + stage + ".enabled=false\n");
            FinalPack disabled = FinalPack.read(root, dirName, env);
            assert disabled.diagnostics.sources().get(stage).startsWith("disabled");
        }
    }

    private static void checkGeometryTessellationAndComputeOnlyRejections(Path root) throws Exception {
        PackEnvironment low = PackEnvironment.offline(300, 130);
        PackEnvironment env = PackEnvironment.offline(460, 460);

        // Geometry shader accepted on GL 4.6, rejected on GL 3.0 + disable escape
        Path geomDir = Files.createDirectories(root.resolve("geom-reject/shaders"));
        writePair(geomDir, "final");
        writePair(geomDir, "gbuffers_terrain");
        write(geomDir, "gbuffers_terrain.gsh", "#version 150\nvoid main() {}\n");
        FinalPack geomOk = FinalPack.read(root, "geom-reject", env);
        assert geomOk.programSet.direct(ProgramId.TERRAIN).geometry != null;
        rejects(root, "geom-reject", low, "gbuffers_terrain.gsh requires GEOMETRY_SHADERS; OpenGL 3.2 or GL_ARB_geometry_shader4");
        write(geomDir, "shaders.properties", "program.gbuffers_terrain.enabled=false\n");
        FinalPack geomDisabled = FinalPack.read(root, "geom-reject", low);
        assert geomDisabled.diagnostics.sources().get("gbuffers_terrain.gsh").startsWith("disabled");

        // Tessellation shader unpaired rejection + paired GL 4.6 acceptance + GL 3.0 rejection
        for (String ext : new String[] { ".tcs", ".tes" }) {
            String name = "tess-reject-" + ext.substring(1);
            Path tessDir = Files.createDirectories(root.resolve(name + "/shaders"));
            writePair(tessDir, "final");
            writePair(tessDir, "gbuffers_terrain");
            write(tessDir, "gbuffers_terrain" + ext, "#version 400\nvoid main() {}\n");
            rejects(root, name, low, "requires TESSELLATION_SHADERS");
            rejects(root, name, env, "Koris does not submit patch primitives");
        }
        Path tessPaired = Files.createDirectories(root.resolve("tess-paired/shaders"));
        writePair(tessPaired, "final");
        writePair(tessPaired, "gbuffers_terrain");
        write(tessPaired, "gbuffers_terrain.tcs", "#version 400\nvoid main() {}\n");
        write(tessPaired, "gbuffers_terrain.tes", "#version 400\nvoid main() {}\n");
        rejects(root, "tess-paired", env, "Koris does not submit patch primitives");
        write(tessPaired, "shaders.properties", "iris.features.optional=TESSELLATION_SHADERS\n");
        write(tessPaired, "gbuffers_terrain.tcs", "#include \"missing-disabled.glsl\"\n");
        FinalPack tessOk = FinalPack.read(root, "tess-paired", env);
        assert tessOk.programSet.direct(ProgramId.TERRAIN).tessControl == null;
        assert tessOk.programSet.direct(ProgramId.TERRAIN).tessEval == null;

        Path invalid = Files.createDirectories(root.resolve("invalid-stage/shaders"));
        writePair(invalid, "final");
        write(invalid, "gbuffers_terrain.csh", "void main() {}\n");
        rejects(root, "invalid-stage", env, "gbuffers_terrain.csh; unsupported program for this stage");

        // Setup compute accepted on GL 4.6, rejected on GL 3.0 unless disabled
        Path setupCsh = Files.createDirectories(root.resolve("setup-compute/shaders"));
        writePair(setupCsh, "final");
        write(setupCsh, "setup.csh", "#version 430\nlayout(local_size_x=1) in; void main() {}\n");
        FinalPack setupOk = FinalPack.read(root, "setup-compute", env);
        assert setupOk.programSet.compute(ProgramArrayId.SETUP).size() == 1;
        rejects(root, "setup-compute", low, "setup.csh requires COMPUTE_SHADERS; OpenGL 4.3 or GL_ARB_compute_shader (detected GL=300");
        write(setupCsh, "shaders.properties", "indirect.setup=0 4\n");
        rejects(root, "setup-compute", env, "bufferObject.0 (missing)");
        write(setupCsh, "shaders.properties", "bufferObject.0=12\nindirect.setup=0 4\n");
        rejects(root, "setup-compute", env, "bufferObject.0 (declared 12)");
        write(setupCsh, "shaders.properties", "bufferObject.0=16\nindirect.setup=0 4\n");
        FinalPack.read(root, "setup-compute", env);
        write(setupCsh, "shaders.properties", "program.setup.enabled=false\nindirect.setup=0 4\n");
        FinalPack setupDisabled = FinalPack.read(root, "setup-compute", env);
        assert setupDisabled.diagnostics.sources().get("setup.csh").startsWith("disabled");

        // Letter-suffixed compute companions accepted on GL 4.6, rejected on GL 3.0
        Path compCompanion = Files.createDirectories(root.resolve("compute-companion/shaders"));
        writePair(compCompanion, "final");
        write(compCompanion, "composite_a.csh", "#version 430\nlayout(local_size_x=1) in; void main() {}\n");
        FinalPack compCompOk = FinalPack.read(root, "compute-companion", env);
        assert compCompOk.programSet.compute(ProgramArrayId.COMPOSITE).size() == 1;
        rejects(root, "compute-companion", low, "requires COMPUTE_SHADERS");
        write(compCompanion, "shaders.properties", "iris.features.optional=COMPUTE_SHADERS\n"
                + "program.composite.enabled=IRIS_FEATURE_COMPUTE_SHADERS\n");
        assert FinalPack.read(root, "compute-companion", env).programSet.compute(ProgramArrayId.COMPOSITE).size() == 1;
        write(compCompanion, "composite_a.csh", "#include \"missing-disabled.glsl\"\n");
        assert FinalPack.read(root, "compute-companion", low).programSet.compute(ProgramArrayId.COMPOSITE).isEmpty();
        write(compCompanion, "shaders.properties", "program.composite.enabled=false\n");
        assert FinalPack.read(root, "compute-companion", env).programSet.compute(ProgramArrayId.COMPOSITE).isEmpty();
        writePair(compCompanion, "gbuffers_terrain");
        write(compCompanion, "final.fsh", "#include \"missing-disabled.glsl\"\n");
        write(compCompanion, "shaders.properties", "program.composite.enabled=false\nprogram.final.enabled=false\n");
        assert FinalPack.read(root, "compute-companion", env).finalPassthrough;

        // Compute-only packs (enabled accepted on GL 4.6 with passthrough final; disabled rejected as empty)
        Path computeOnly = Files.createDirectories(root.resolve("compute-only/shaders"));
        write(computeOnly, "composite.csh", "#version 430\nlayout(local_size_x=1) in; void main() {}\n");
        FinalPack compOnlyOk = FinalPack.read(root, "compute-only", env);
        assert compOnlyOk.finalPassthrough;
        rejects(root, "compute-only", low, "requires COMPUTE_SHADERS");
        write(computeOnly, "shaders.properties", "program.composite.enabled=false\n");
        rejects(root, "compute-only", env, "contains no active raster stages");
    }

    private static void checkPureSchedulerWithoutGl(Path root) throws Exception {
        PackEnvironment env = PackEnvironment.offline(460, 460);
        Path sh = Files.createDirectories(root.resolve("scheduler/shaders"));
        write(sh, "setup.vsh", VSH);
        write(sh, "setup.fsh", "#version 120\n/* DRAWBUFFERS:1 */\nuniform sampler2D noisetex;\nvoid main() { gl_FragData[0] = texture2D(noisetex, vec2(0.5)); }\n");
        write(sh, "setup99.vsh", VSH);
        write(sh, "setup99.fsh", "#version 120\n/* DRAWBUFFERS:2 */\nuniform sampler2D colortex1;\nvoid main() { gl_FragData[0] = texture2D(colortex1, vec2(0.5)); }\n");
        write(sh, "begin.vsh", VSH);
        write(sh, "begin.fsh", "#version 120\n/* DRAWBUFFERS:3 */\nuniform sampler2D colortex2;\nvoid main() { gl_FragData[0] = texture2D(colortex2, vec2(0.5)); }\n");
        write(sh, "begin2.vsh", VSH);
        write(sh, "begin2.fsh", "#version 120\n/* DRAWBUFFERS:3 */\nuniform sampler2D colortex3;\nvoid main() { gl_FragData[0] = texture2D(colortex3, vec2(0.5)); }\n");
        write(sh, "shadow.vsh", VSH);
        write(sh, "shadow.fsh", "#version 120\n/* DRAWBUFFERS:01 */\nvoid main() { gl_FragData[0] = vec4(1.0); gl_FragData[1] = vec4(0.5); }\n");
        write(sh, "shadowcomp.vsh", VSH);
        write(sh, "shadowcomp.fsh", "#version 120\n/* DRAWBUFFERS:0 */\nuniform sampler2D shadowtex0;\nuniform sampler2D shadowcolor0;\nvoid main() { gl_FragData[0] = texture2D(shadowcolor0, vec2(0.5)); }\n");
        write(sh, "shadowcomp1.vsh", VSH);
        write(sh, "shadowcomp1.fsh", "#version 120\n/* DRAWBUFFERS:1 */\nuniform sampler2D shadowcolor0;\nuniform sampler2D shadowcolor1;\nvoid main() { gl_FragData[0] = texture2D(shadowcolor1, vec2(0.5)); }\n");
        write(sh, "prepare.vsh", VSH);
        write(sh, "prepare.fsh", "#version 120\n/* DRAWBUFFERS:4 */\nuniform sampler2D shadowcolor1;\nvoid main() { gl_FragData[0] = texture2D(shadowcolor1, vec2(0.5)); }\n");
        write(sh, "prepare10.vsh", VSH);
        write(sh, "prepare10.fsh", "#version 120\n/* DRAWBUFFERS:4 */\nuniform sampler2D colortex4;\nvoid main() { gl_FragData[0] = texture2D(colortex4, vec2(0.5)); }\n");
        writePair(sh, "gbuffers_terrain_solid");
        write(sh, "deferred.vsh", VSH);
        write(sh, "deferred.fsh", "#version 120\n/* DRAWBUFFERS:0 */\nuniform sampler2D depthtex1;\nuniform sampler2D colortex4;\nvoid main() { gl_FragData[0] = texture2D(colortex4, vec2(0.5)); }\n");
        write(sh, "deferred5.vsh", VSH);
        write(sh, "deferred5.fsh", "#version 120\n/* DRAWBUFFERS:0 */\nuniform sampler2D colortex0;\nvoid main() { gl_FragData[0] = texture2D(colortex0, vec2(0.5)); }\n");
        write(sh, "composite.vsh", VSH);
        write(sh, "composite.fsh", "#version 120\n/* DRAWBUFFERS:0 */\nuniform sampler2D colortex0;\nuniform sampler2D depthtex0;\nvoid main() { gl_FragData[0] = texture2D(colortex0, vec2(0.5)); }\n");
        write(sh, "composite99.vsh", VSH);
        write(sh, "composite99.fsh", "#version 120\n/* DRAWBUFFERS:0 */\nuniform sampler2D colortex0;\nvoid main() { gl_FragData[0] = texture2D(colortex0, vec2(0.5)); }\n");
        write(sh, "final.vsh", VSH);
        write(sh, "final.fsh", "#version 120\nuniform sampler2D colortex0;\nvoid main() { gl_FragColor = texture2D(colortex0, vec2(0.5)); }\n");

        // Case 1: default prepareBeforeShadow=false
        FinalPack defaultPack = FinalPack.read(root, "scheduler", env);
        assert !defaultPack.prepareBeforeShadow;
        PassPlan planDefault = PassPlan.build(defaultPack.programSet, env.defines);

        List<PassPlan.FrameEvent> frameCreate = planDefault.planFrame(
                true,
                Arrays.asList(ProgramId.TERRAIN_SOLID, ProgramId.TERRAIN_CUTOUT),
                Arrays.asList(ProgramId.WATER, ProgramId.HAND, ProgramId.HAND_WATER));
        List<String> expectedCreate = Arrays.asList(
                "SETUP:setup", "SETUP:setup99",
                "BEGIN:begin", "BEGIN:begin2",
                "SHADOW:shadow",
                "SHADOWCOMP:shadowcomp", "SHADOWCOMP:shadowcomp1",
                "PREPARE:prepare", "PREPARE:prepare10",
                "GEOMETRY_OPAQUE:gbuffers_terrain_solid", "GEOMETRY_OPAQUE:gbuffers_terrain_cutout",
                "DEFERRED:deferred", "DEFERRED:deferred5",
                "GEOMETRY_TRANSLUCENT:gbuffers_water", "GEOMETRY_TRANSLUCENT:gbuffers_hand", "GEOMETRY_TRANSLUCENT:gbuffers_hand_water",
                "COMPOSITE:composite", "COMPOSITE:composite99",
                "FINAL:final",
                "HUD:hud");
        assert eventKeys(frameCreate).equals(expectedCreate) : "Create frame order mismatch: " + eventKeys(frameCreate);

        // Assert exact resource reads & outputs without GL
        assert frameCreate.get(0).resourceReads.contains("noisetex")
                && Arrays.equals(frameCreate.get(0).colorOutputs, new int[] { 1 });
        assert frameCreate.get(1).resourceReads.contains("colortex1")
                && Arrays.equals(frameCreate.get(1).colorOutputs, new int[] { 2 });
        assert frameCreate.get(5).resourceReads.contains("shadowtex0")
                && frameCreate.get(5).resourceReads.contains("shadowcolor0")
                && Arrays.equals(frameCreate.get(5).colorOutputs, new int[] { 0 });
        assert frameCreate.get(7).resourceReads.contains("shadowcolor1")
                && Arrays.equals(frameCreate.get(7).colorOutputs, new int[] { 4 });
        assert frameCreate.get(11).resourceReads.contains("depthtex1")
                && frameCreate.get(11).resourceReads.contains("colortex4");
        assert frameCreate.get(16).resourceReads.contains("colortex0")
                && frameCreate.get(16).resourceReads.contains("depthtex0");
        assert frameCreate.get(18).resourceReads.contains("colortex0")
                && Arrays.equals(frameCreate.get(18).colorOutputs, new int[] { 0 });

        // Steady-state frame (setupNeeded=false) must omit SETUP passes
        List<PassPlan.FrameEvent> frameSteady = planDefault.planFrame(false);
        for (PassPlan.FrameEvent ev : frameSteady) {
            assert ev.phase != PassPlan.Phase.SETUP : "Steady frame must not schedule SETUP: " + ev;
        }
        assert frameSteady.get(0).phase == PassPlan.Phase.BEGIN;
        assert frameSteady.get(frameSteady.size() - 2).phase == PassPlan.Phase.FINAL;
        assert frameSteady.get(frameSteady.size() - 1).phase == PassPlan.Phase.HUD;

        // Case 2: prepareBeforeShadow=true moves PREPARE strictly before SHADOW and SHADOWCOMP
        write(sh, "shaders.properties", "prepareBeforeShadow=true\n");
        FinalPack beforeShadowPack = FinalPack.read(root, "scheduler", env);
        assert beforeShadowPack.prepareBeforeShadow;
        assert "implemented (raster scheduling)".equals(beforeShadowPack.diagnostics.properties().get("prepareBeforeShadow"));
        PassPlan planBefore = PassPlan.build(beforeShadowPack.programSet, env.defines);
        List<PassPlan.FrameEvent> frameBefore = planBefore.planFrame(false);
        List<String> keysBefore = eventKeys(frameBefore);
        int idxBegin2 = keysBefore.indexOf("BEGIN:begin2");
        int idxPrep = keysBefore.indexOf("PREPARE:prepare");
        int idxPrep10 = keysBefore.indexOf("PREPARE:prepare10");
        int idxShadow = keysBefore.indexOf("SHADOW:shadow");
        int idxShadowComp = keysBefore.indexOf("SHADOWCOMP:shadowcomp");
        int idxDeferred = keysBefore.indexOf("DEFERRED:deferred");
        int idxComposite = keysBefore.indexOf("COMPOSITE:composite");
        int idxFinal = keysBefore.indexOf("FINAL:final");
        int idxHud = keysBefore.indexOf("HUD:hud");
        assert idxBegin2 < idxPrep && idxPrep < idxPrep10 && idxPrep10 < idxShadow
                && idxShadow < idxShadowComp && idxShadowComp < idxDeferred
                && idxDeferred < idxComposite && idxComposite < idxFinal && idxFinal < idxHud
                : "prepareBeforeShadow=true ordering failed: " + keysBefore;

        // Invalid prepareBeforeShadow value rejected
        write(sh, "shaders.properties", "prepareBeforeShadow=maybe\n");
        rejects(root, "scheduler", env, "prepareBeforeShadow must be true or false");
    }

    private static List<String> eventKeys(List<PassPlan.FrameEvent> events) {
        List<String> keys = new ArrayList<>(events.size());
        for (PassPlan.FrameEvent ev : events) {
            keys.add(ev.phase + ":" + ev.name);
        }
        return keys;
    }

    private static ProgramSet.ProgramSource dummySource(ProgramId id) {
        return new ProgramSet.ProgramSource(id.sourceName, id, null, -1, VSH, FSH,
                SourceMap.of(id.sourceName + ".vsh", VSH).sourceMap,
                SourceMap.of(id.sourceName + ".fsh", FSH).sourceMap, 1.0f, false);
    }

    private static void writePair(Path dir, String base) throws IOException {
        write(dir, base + ".vsh", VSH);
        write(dir, base + ".fsh", FSH);
    }

    private static void write(Path dir, String rel, String content) throws IOException {
        Path p = dir.resolve(rel);
        Files.createDirectories(p.getParent());
        Files.write(p, content.getBytes(StandardCharsets.UTF_8));
    }

    private static void rejects(Path root, String pack, PackEnvironment env, String expectedSubstring) throws Exception {
        try {
            FinalPack.read(root, pack, env);
            throw new AssertionError("Expected rejection containing '" + expectedSubstring + "' for " + pack);
        } catch (IOException expected) {
            assert expected.getMessage() != null && expected.getMessage().contains(expectedSubstring)
                    : "Wrong rejection for " + pack + ": expected '" + expectedSubstring + "', got: " + expected.getMessage();
        }
    }
}

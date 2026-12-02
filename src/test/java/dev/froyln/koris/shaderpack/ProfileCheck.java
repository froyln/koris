package dev.froyln.koris.shaderpack;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class ProfileCheck {
    private ProfileCheck() {
    }

    public static void run(Path root) throws Exception {
        PackEnvironment ovw = PackEnvironment.offline(460, 460, DimensionPrograms.OVERWORLD);
        PackEnvironment nether = PackEnvironment.offline(460, 460, DimensionPrograms.NETHER);
        PackEnvironment end = PackEnvironment.offline(460, 460, DimensionPrograms.THE_END);

        testRootOnlyAllVanillaDims(root, ovw, nether, end);
        testWorld0OnlyAndPausedDims(root, ovw, nether, end);
        testPartialWorld0NoRootMerge(root, ovw);
        testNetherAndEndDimensionSetsWithIncludesAndZipParity(root, ovw, nether, end);
        testMissingDimensionFinalWithPassthrough(root, ovw, nether);
        testDimensionPropertiesTruthfulValidation(root, ovw, nether, end);
        testSameIncludesWithDifferentOptionsAndSourceMap(root, ovw);
        testDuplicateAndConflictingOptions(root, ovw);
        testInheritedAndCyclicProfilesAndPrecedence(root, ovw);
        testDisabledActiveInvalidPrograms(root, ovw, nether);
        testMenuSlidersSubscreensAndLang(root, ovw);
        testExternalPersistenceIdentityFailureAndCancel(root, ovw);
        testM2_1_OptionEditRetainsBaseProfileAndDisables(root, ovw);
        testM2_2_ProfileDisableTargetValidation(root, ovw, nether);

        System.out.println("M2 options, profiles, persistence, and vanilla dimension checks passed");
    }

    private static void testRootOnlyAllVanillaDims(Path root, PackEnvironment ovw,
                                                   PackEnvironment nether, PackEnvironment end) throws Exception {
        Path sh = Files.createDirectories(root.resolve("root-only/shaders"));
        write(sh, "final.vsh", "#version 120\nvoid main() { gl_Position = gl_Vertex; }\n");
        write(sh, "final.fsh", "#version 120\nvoid main() { gl_FragColor = vec4(1.0); }\n");

        for (PackEnvironment env : Arrays.asList(ovw, nether, end)) {
            FinalPack p = FinalPack.read(root, "root-only", env);
            assert p.programSetPresent;
            assert "root".equals(p.programSetName) : p.programSetName;
            assert !p.finalPassthrough;
            assert p.fragment.contains("vec4(1.0)");
        }
    }

    private static void testWorld0OnlyAndPausedDims(Path root, PackEnvironment ovw,
                                                    PackEnvironment nether, PackEnvironment end) throws Exception {
        Path sh = Files.createDirectories(root.resolve("world0-only/shaders/world0")).getParent();
        write(sh, "world0/final.vsh", "#version 120\nvoid main() { gl_Position = gl_Vertex; }\n");
        write(sh, "world0/final.fsh", "#version 120\n#define MY_OPT 1 //[1 2]\nvoid main() {}\n");

        FinalPack p0 = FinalPack.read(root, "world0-only", ovw);
        assert p0.programSetPresent && "world0".equals(p0.programSetName);
        assert p0.options.options.containsKey("MY_OPT");

        for (PackEnvironment env : Arrays.asList(nether, end)) {
            FinalPack paused = FinalPack.read(root, "world0-only", env);
            assert !paused.programSetPresent : "Expected no program set for dim " + env.dimension;
            assert paused.programSetName == null;
            assert paused.vertex == null && paused.fragment == null;
            assert paused.options.options.containsKey("MY_OPT");
        }
    }

    private static void testPartialWorld0NoRootMerge(Path root, PackEnvironment ovw) throws Exception {
        Path sh = Files.createDirectories(root.resolve("no-merge/shaders/world0")).getParent();
        write(sh, "final.vsh", "#version 120\n// ROOT_V\nvoid main() {}\n");
        write(sh, "final.fsh", "#version 120\n// ROOT_F\nvoid main() {}\n");
        write(sh, "composite.vsh", "#version 120\nvoid main() {}\n");
        write(sh, "composite.fsh", "#version 120\n// ROOT_COMPOSITE\nvoid main() {}\n");
        write(sh, "gbuffers_terrain.vsh", "#version 120\nvoid main() {}\n");
        write(sh, "gbuffers_terrain.fsh", "#version 120\n// ROOT_TERRAIN\nvoid main() {}\n");

        write(sh, "world0/final.vsh", "#version 120\n// W0_V\nvoid main() {}\n");
        write(sh, "world0/final.fsh", "#version 120\n// W0_F\nvoid main() {}\n");
        write(sh, "world0/gbuffers_terrain.vsh", "#version 120\nvoid main() {}\n");
        write(sh, "world0/gbuffers_terrain.fsh", "#version 120\n// W0_TERRAIN\nvoid main() {}\n");

        FinalPack p0 = FinalPack.read(root, "no-merge", ovw);
        assert p0.programSetPresent && "world0".equals(p0.programSetName);
        assert p0.vertex.contains("W0_V") && !p0.vertex.contains("ROOT_V");
        assert p0.fragment.contains("W0_F") && !p0.fragment.contains("ROOT_F");
        assert p0.terrainFragment.contains("W0_TERRAIN");
        // Critical M2 invariant: absent world0/composite MUST NOT inherit root composite.
        assert p0.composite.isEmpty() : "world0 erroneously inherited root composite: " + p0.composite.size();

        // Half-pair world0/final.vsh without world0/final.fsh MUST reject (no merge with root final.fsh).
        Files.delete(sh.resolve("world0/final.fsh"));
        rejects(root, "no-merge", ovw, PackOptions.Selection.DEFAULT, "world0/final.fsh");
    }

    private static void testNetherAndEndDimensionSetsWithIncludesAndZipParity(
            Path root, PackEnvironment ovw, PackEnvironment nether, PackEnvironment end) throws Exception {
        Path sh = Files.createDirectories(root.resolve("multi-dim/shaders"));
        Files.createDirectories(sh.resolve("lib"));
        Files.createDirectories(sh.resolve("world-1"));
        Files.createDirectories(sh.resolve("world1"));

        write(sh, "lib/common.glsl", "// ROOT_COMMON\n");
        write(sh, "final.vsh", "#version 120\n#include \"/lib/common.glsl\"\nvoid main() {}\n");
        write(sh, "final.fsh", "#version 120\n// OVERWORLD_ROOT\nvoid main() {}\n");

        write(sh, "world-1/local.glsl", "// NETHER_LOCAL\n");
        write(sh, "world-1/final.vsh", "#version 120\n#include \"local.glsl\"\n#include \"/lib/common.glsl\"\nvoid main() {}\n");
        write(sh, "world-1/final.fsh", "#version 120\n// NETHER_FRAG\nvoid main() {}\n");
        write(sh, "world-1/composite.vsh", "#version 120\nvoid main() {}\n");
        write(sh, "world-1/composite.fsh", "#version 120\n// NETHER_COMP\nvoid main() {}\n");

        write(sh, "world1/local.glsl", "// END_LOCAL\n");
        write(sh, "world1/final.vsh", "#version 120\n#include \"local.glsl\"\n#include \"/lib/common.glsl\"\nvoid main() {}\n");
        write(sh, "world1/final.fsh", "#version 120\n// END_FRAG\nvoid main() {}\n");

        Path zipPath = root.resolve("multi-dim.zip");
        zipDir(sh, zipPath);

        for (String packName : Arrays.asList("multi-dim", "multi-dim.zip")) {
            FinalPack p0 = FinalPack.read(root, packName, ovw);
            assert "root".equals(p0.programSetName) && p0.fragment.contains("OVERWORLD_ROOT") && p0.composite.isEmpty();

            FinalPack pn = FinalPack.read(root, packName, nether);
            assert "world-1".equals(pn.programSetName);
            assert pn.vertex.contains("NETHER_LOCAL") && pn.vertex.contains("ROOT_COMMON");
            assert pn.fragment.contains("NETHER_FRAG");
            assert pn.composite.size() == 1 && pn.composite.get(0).fragment.contains("NETHER_COMP");
            assert pn.sourceMap("final.vsh").resolve(2).file.equals("world-1/local.glsl");
            assert pn.sourceMap("final.vsh").resolve(3).file.equals("lib/common.glsl");

            FinalPack pe = FinalPack.read(root, packName, end);
            assert "world1".equals(pe.programSetName);
            assert pe.vertex.contains("END_LOCAL") && pe.vertex.contains("ROOT_COMMON");
            assert pe.fragment.contains("END_FRAG") && pe.composite.isEmpty();
            assert pe.sourceMap("final.vsh").resolve(2).file.equals("world1/local.glsl");
        }
    }

    private static void testMissingDimensionFinalWithPassthrough(Path root, PackEnvironment ovw,
                                                                 PackEnvironment nether) throws Exception {
        Path sh = Files.createDirectories(root.resolve("passthrough-dim/shaders"));
        Files.createDirectories(sh.resolve("world-1"));
        write(sh, "final.vsh", "#version 120\n// ROOT_FINAL\nvoid main() {}\n");
        write(sh, "final.fsh", "#version 120\n// ROOT_FINAL\nvoid main() {}\n");
        write(sh, "world-1/composite.vsh", "#version 120\nvoid main() {}\n");
        write(sh, "world-1/composite.fsh", "#version 120\n// NETHER_NO_FINAL\nvoid main() {}\n");

        FinalPack p0 = FinalPack.read(root, "passthrough-dim", ovw);
        assert "root".equals(p0.programSetName) && !p0.finalPassthrough;

        FinalPack pn = FinalPack.read(root, "passthrough-dim", nether);
        assert pn.programSetPresent && "world-1".equals(pn.programSetName);
        assert pn.finalPassthrough : "Expected owned passthrough final when world-1 omits final.vsh/.fsh";
        assert !pn.fragment.contains("ROOT_FINAL") : "Must not merge root final into world-1";
        assert pn.fragment.contains("korisPassthroughUv") && pn.fragment.contains("colortex0");
        assert pn.composite.size() == 1 && pn.composite.get(0).fragment.contains("NETHER_NO_FINAL");
        assert "active (passthrough)".equals(pn.diagnostics.sources().get("final"));
    }

    private static void testDimensionPropertiesTruthfulValidation(Path root, PackEnvironment ovw,
                                                                  PackEnvironment nether, PackEnvironment end) throws Exception {
        Path sh = Files.createDirectories(root.resolve("dim-props/shaders"));
        Files.createDirectories(sh.resolve("world0"));
        Files.createDirectories(sh.resolve("world-1"));
        Files.createDirectories(sh.resolve("world1"));
        for (String w : Arrays.asList("world0", "world-1", "world1")) {
            write(sh, w + "/final.vsh", "#version 120\nvoid main() {}\n");
            write(sh, w + "/final.fsh", "#version 120\n// " + w + "\nvoid main() {}\n");
        }

        // Valid explicit vanilla mappings
        write(sh, "dimension.properties",
                "dimension.world0=minecraft:overworld\n"
                + "dimension.world-1=minecraft:the_nether minecraft:nether\n"
                + "dimension.world1=minecraft:the_end minecraft:end\n");
        assert "world0".equals(FinalPack.read(root, "dim-props", ovw).programSetName);
        assert "world-1".equals(FinalPack.read(root, "dim-props", nether).programSetName);
        assert "world1".equals(FinalPack.read(root, "dim-props", end).programSetName);

        write(sh, "dimension.properties", "dimension.world0=*\n");
        for (PackEnvironment env : Arrays.asList(ovw, nether, end)) {
            assert "world0".equals(FinalPack.read(root, "dim-props", env).programSetName);
        }
        testDimensionRoutingParity(root, sh, ovw, nether, end);

        // Unsupported modern/modded namespaced ID must be rejected
        write(sh, "dimension.properties", "dimension.world0=twilightforest:twilight_forest\n");
        rejects(root, "dim-props", ovw, PackOptions.Selection.DEFAULT, "Unsupported dimension.properties mapping");

        // Non-vanilla numeric ID must be rejected
        write(sh, "dimension.properties", "dimension.world0=7\n");
        rejects(root, "dim-props", ovw, PackOptions.Selection.DEFAULT, "Unsupported dimension.properties mapping");

        // Non-vanilla target folder must be rejected
        write(sh, "dimension.properties", "dimension.world7=0\n");
        rejects(root, "dim-props", ovw, PackOptions.Selection.DEFAULT, "Unsupported dimension.properties mapping");

        // Conflicting duplicate mapping must be rejected
        write(sh, "dimension.properties", "dimension.world0=0\ndimension.world1=minecraft:overworld\n");
        rejects(root, "dim-props", ovw, PackOptions.Selection.DEFAULT, "Conflicting dimension.properties mapping");

        // Unsupported non-vanilla runtime dimension retains provider metadata in error
        Files.delete(sh.resolve("dimension.properties"));
        PackEnvironment customDim = PackEnvironment.offline(460, 460, 7, "twilight_forest", "twilightforest.WorldProviderTwilightForest");
        rejects(root, "dim-props", customDim, PackOptions.Selection.DEFAULT, "WorldProviderTwilightForest");
    }

    private static void testDimensionRoutingParity(Path root, Path sh, PackEnvironment ovw,
                                                   PackEnvironment nether, PackEnvironment end) throws Exception {
        write(sh, "final.vsh", "#version 120\nvoid main() {}\n");
        write(sh, "final.fsh", "#version 120\n// ROOT\nvoid main() {}\n");
        write(sh, "composite.vsh", "#version 120\nvoid main() {}\n");
        write(sh, "composite.fsh", "#version 120\nvoid main() {}\n");
        String[] properties = {
                "dimension.world0=*\ndimension.world-1=-1\ndimension.world1=1\n",
                "dimension.world1=1\ndimension.world-1=-1\ndimension.world0=*\n",
                "dimension.world0=*\n",
                "dimension.world0=0\n",
                "# Empty properties retain legacy routing\n",
                "",
                "dimension.world0=0\ndimension.world1=minecraft:overworld\n",
                "dimension.world1=minecraft:overworld\ndimension.world0=0\n",
                "dimension.world0=*\ndimension.world1=*\n",
                "dimension.world1=*\ndimension.world0=*\n",
                "dimension.world0=0 twilightforest:forest\n",
                "dimension../world0=0\n"
        };
        String[][] expected = {
                {"world0", "world-1", "world1"}, {"world0", "world-1", "world1"},
                {"world0", "world0", "world0"}, {"world0", "root", "root"},
                {"world0", "world-1", "world1"}, {"world0", "world-1", "world1"}
        };
        for (int i = 0; i < properties.length; i++) {
            write(sh, "dimension.properties", properties[i]);
            zipDir(sh, root.resolve("routing.zip"));
            for (String name : Arrays.asList("dim-props", "routing.zip")) {
                if (i >= expected.length) {
                    rejects(root, name, ovw, PackOptions.Selection.DEFAULT,
                            i < 8 ? "Conflicting dimension.properties mapping for dimension 0: world0 vs world1"
                                    : i < 10 ? "Conflicting dimension.properties wildcard: world0 vs world1"
                                    : "Unsupported dimension.properties mapping");
                    continue;
                }
                int d = 0;
                for (PackEnvironment env : Arrays.asList(ovw, nether, end)) {
                    FinalPack pack = FinalPack.read(root, name, env);
                    assert expected[i][d++].equals(pack.programSetName) : name + " " + i + " " + pack.programSetName;
                    assert pack.composite.size() == ("root".equals(pack.programSetName) ? 1 : 0);
                }
            }
        }
        Files.delete(sh.resolve("world1/final.vsh"));
        Files.delete(sh.resolve("world1/final.fsh"));
        Files.delete(sh.resolve("world1"));
        for (String property : Arrays.asList("dimension.world1=1\n", "dimension.world1=*\n")) {
            write(sh, "dimension.properties", property);
            zipDir(sh, root.resolve("routing.zip"));
            for (String name : Arrays.asList("dim-props", "routing.zip")) {
                rejects(root, name, ovw, PackOptions.Selection.DEFAULT, "Missing dimension.properties destination: world1");
            }
        }
        Files.createDirectories(sh.resolve("world1"));
        write(sh, "dimension.properties", "dimension.world1=1\n");
        rejects(root, "dim-props", end, PackOptions.Selection.DEFAULT, "no active raster stages");
        zipDir(sh, root.resolve("routing.zip"));
        rejects(root, "routing.zip", end, PackOptions.Selection.DEFAULT, "no active raster stages");
        write(sh, "world1/final.vsh", "#version 120\nvoid main() {}\n");
        write(sh, "world1/final.fsh", "#version 120\nvoid main() {}\n");
    }

    private static void testSameIncludesWithDifferentOptionsAndSourceMap(Path root, PackEnvironment ovw) throws Exception {
        Path sh = Files.createDirectories(root.resolve("opt-inc/shaders/lib")).getParent();
        write(sh, "lib/settings.glsl",
                "// line 1 header\n"
                + "#define QUALITY 1 //[1 2 3]\n"
                + "//#define BLOOM\n"
                + "const float sunPathRotation = -5.0; //[-25.0 -5.0 15.0]\n"
                + "const int shadowMapResolution = 1024; //[512 1024 2048]\n");
        write(sh, "final.vsh", "#version 120\nvoid main() {}\n");
        write(sh, "final.fsh", "#version 120\n#include \"/lib/settings.glsl\"\nvoid main() {}\n");
        write(sh, "shaders.properties",
                "#ifdef BLOOM\n"
                + "vignette=false\n"
                + "#else\n"
                + "vignette=true\n"
                + "#endif\n");

        FinalPack defPack = FinalPack.read(root, "opt-inc", ovw, PackOptions.Selection.DEFAULT);
        assert defPack.fragment.contains("#define QUALITY 1 //[1 2 3]");
        assert defPack.fragment.contains("//#define BLOOM");
        assert defPack.fragment.contains("const float sunPathRotation = -5.0;");
        assert defPack.vignette;

        Map<String, String> overrides = new LinkedHashMap<>();
        overrides.put("QUALITY", "3");
        overrides.put("BLOOM", "true");
        overrides.put("sunPathRotation", "15.0");
        overrides.put("shadowMapResolution", "2048");
        FinalPack customPack = FinalPack.read(root, "opt-inc", ovw, new PackOptions.Selection(null, overrides));
        assert customPack.fragment.contains("#define QUALITY 3 //[1 2 3]");
        assert customPack.fragment.contains("\n#define BLOOM\n") && !customPack.fragment.contains("//#define BLOOM");
        assert customPack.fragment.contains("const float sunPathRotation = 15.0;");
        assert customPack.fragment.contains("const int shadowMapResolution = 2048;");
        // shaders.properties #ifdef BLOOM reacted to the substituted option!
        assert !customPack.vignette : "shaders.properties did not see substituted BLOOM option";
        // SourceMap line numbers preserved 1:1
        assert customPack.sourceMap("final.fsh").resolve(3).file.equals("lib/settings.glsl");
        assert customPack.sourceMap("final.fsh").resolve(3).line == 2;
        assert ShadowSettings.read(Collections.singletonList(customPack.fragment)).sunPathRotation == 15.0f;
        assert ShadowSettings.read(Collections.singletonList(customPack.fragment)).resolution == 2048;

        // Re-reading with default options still produces original default (no shared mutation)
        FinalPack again = FinalPack.read(root, "opt-inc", ovw, PackOptions.Selection.DEFAULT);
        assert again.fragment.equals(defPack.fragment);
        assert again.vignette;
    }

    private static void testDuplicateAndConflictingOptions(Path root, PackEnvironment ovw) throws Exception {
        Path sh = Files.createDirectories(root.resolve("dup-opt/shaders/lib")).getParent();
        write(sh, "lib/a.glsl", "#define SHARED_Q 2 //[1 2 3]\n/* #define IN_BLOCK_COMMENT */\n#define MC_GL_VERSION 999 //[100 999]\n");
        write(sh, "lib/b.glsl", "#define SHARED_Q 2 //[1 2 3]\n");
        write(sh, "final.vsh", "#version 120\n#include \"/lib/a.glsl\"\nvoid main() {}\n");
        write(sh, "final.fsh", "#version 120\n#include \"/lib/b.glsl\"\nvoid main() {}\n");

        FinalPack ok = FinalPack.read(root, "dup-opt", ovw);
        assert ok.options.options.containsKey("SHARED_Q");
        assert !ok.options.options.containsKey("IN_BLOCK_COMMENT");
        assert !ok.options.options.containsKey("MC_GL_VERSION");

        // Conflicting default
        write(sh, "lib/b.glsl", "#define SHARED_Q 3 //[1 2 3]\n");
        rejects(root, "dup-opt", ovw, PackOptions.Selection.DEFAULT, "Conflicting shader option 'SHARED_Q'");

        // Conflicting allowed values
        write(sh, "lib/b.glsl", "#define SHARED_Q 2 //[1 2 4]\n");
        rejects(root, "dup-opt", ovw, PackOptions.Selection.DEFAULT, "Conflicting shader option 'SHARED_Q'");

        // Conflicting kind (bool vs value)
        write(sh, "lib/b.glsl", "#define SHARED_Q\n");
        rejects(root, "dup-opt", ovw, PackOptions.Selection.DEFAULT, "Conflicting shader option 'SHARED_Q'");

        // Conflicting boolean defaults
        write(sh, "lib/a.glsl", "#define FLAG_X\n");
        write(sh, "lib/b.glsl", "//#define FLAG_X\n");
        rejects(root, "dup-opt", ovw, PackOptions.Selection.DEFAULT, "Conflicting shader option 'FLAG_X'");
    }

    private static void testInheritedAndCyclicProfilesAndPrecedence(Path root, PackEnvironment ovw) throws Exception {
        Path sh = Files.createDirectories(root.resolve("profiles/shaders"));
        write(sh, "final.vsh", "#version 120\nvoid main() {}\n");
        write(sh, "final.fsh",
                "#version 120\n"
                + "#define OPT_A 1 //[1 2 3]\n"
                + "#define OPT_B\n"
                + "//#define OPT_C\n"
                + "void main() {}\n");
        write(sh, "shaders.properties",
                "profile.BASE = OPT_A=2 !OPT_B\n"
                + "profile.MID = profile.BASE OPT_C\n"
                + "profile.HIGH = profile.MID OPT_A=3 OPT_B\n");

        // Default
        FinalPack d = FinalPack.read(root, "profiles", ovw);
        assert "1".equals(d.options.effectiveValues.get("OPT_A"));
        assert "true".equals(d.options.effectiveValues.get("OPT_B"));
        assert "false".equals(d.options.effectiveValues.get("OPT_C"));

        // Nested inheritance (MID inherits BASE and enables OPT_C)
        FinalPack mid = FinalPack.read(root, "profiles", ovw, new PackOptions.Selection("MID", Collections.emptyMap()));
        assert "2".equals(mid.options.effectiveValues.get("OPT_A"));
        assert "false".equals(mid.options.effectiveValues.get("OPT_B"));
        assert "true".equals(mid.options.effectiveValues.get("OPT_C"));
        assert "MID".equals(mid.options.activeProfile);

        // Child overrides parent (HIGH overrides OPT_A=3 and OPT_B=true while keeping OPT_C=true from MID)
        FinalPack high = FinalPack.read(root, "profiles", ovw, new PackOptions.Selection("HIGH", Collections.emptyMap()));
        assert "3".equals(high.options.effectiveValues.get("OPT_A"));
        assert "true".equals(high.options.effectiveValues.get("OPT_B"));
        assert "true".equals(high.options.effectiveValues.get("OPT_C"));

        // Strict default -> profile -> user precedence
        FinalPack userOver = FinalPack.read(root, "profiles", ovw,
                new PackOptions.Selection("MID", Collections.singletonMap("OPT_A", "1")));
        assert "1".equals(userOver.options.effectiveValues.get("OPT_A"));
        assert "false".equals(userOver.options.effectiveValues.get("OPT_B"));
        assert "true".equals(userOver.options.effectiveValues.get("OPT_C"));

        // Unknown profile / option / invalid value in user selection
        rejects(root, "profiles", ovw, new PackOptions.Selection("NO_SUCH_PROFILE", Collections.emptyMap()),
                "Unknown shader profile: NO_SUCH_PROFILE");
        rejects(root, "profiles", ovw, new PackOptions.Selection(null, Collections.singletonMap("NO_OPT", "1")),
                "Unknown shader option: NO_OPT");
        rejects(root, "profiles", ovw, new PackOptions.Selection(null, Collections.singletonMap("OPT_A", "99")),
                "Invalid value '99' for shader option 'OPT_A'");

        // Direct cycle
        write(sh, "shaders.properties", "profile.A = profile.A\n");
        rejects(root, "profiles", ovw, PackOptions.Selection.DEFAULT, "Shader profile inheritance cycle");

        // Multi-hop cycle
        write(sh, "shaders.properties",
                "profile.A = profile.B\nprofile.B = profile.C\nprofile.C = profile.A\n");
        rejects(root, "profiles", ovw, PackOptions.Selection.DEFAULT, "Shader profile inheritance cycle");

        // Unknown parent profile
        write(sh, "shaders.properties", "profile.A = profile.GHOST\n");
        rejects(root, "profiles", ovw, PackOptions.Selection.DEFAULT, "Unknown parent shader profile 'GHOST'");

        // Unknown option in profile
        write(sh, "shaders.properties", "profile.A = MISSING_OPT=1\n");
        rejects(root, "profiles", ovw, PackOptions.Selection.DEFAULT, "Unknown shader option 'MISSING_OPT'");

        // Negating non-boolean option in profile
        write(sh, "shaders.properties", "profile.A = !OPT_A\n");
        rejects(root, "profiles", ovw, PackOptions.Selection.DEFAULT, "Cannot negate non-boolean shader option 'OPT_A'");
    }

    private static void testDisabledActiveInvalidPrograms(Path root, PackEnvironment ovw,
                                                          PackEnvironment nether) throws Exception {
        Path sh = Files.createDirectories(root.resolve("disables/shaders"));
        Files.createDirectories(sh.resolve("world-1"));
        write(sh, "final.vsh", "#version 120\nvoid main() {}\n");
        write(sh, "final.fsh", "#version 120\n//#define ENABLE_BROKEN\nvoid main() {}\n");
        // Active-invalid program (missing include + invalid GLSL)
        write(sh, "composite2.vsh", "#version 120\n#include \"does_not_exist.glsl\"\nvoid main() {}\n");
        write(sh, "composite2.fsh", "#version 120\nINVALID_GLSL_TOKEN;;;\n");
        write(sh, "shadowcomp.csh", "#version 430\n#include \"missing_compute.glsl\"\n");
        write(sh, "shaders.properties",
                "profile.SAFE = !program.composite2 !program.shadowcomp\n"
                + "profile.BROKEN = ENABLE_BROKEN\n"
                + "program.composite2.enabled=ENABLE_BROKEN\n"
                + "program.shadowcomp.enabled=ENABLE_BROKEN\n");

        // Default: ENABLE_BROKEN is false -> both composite2 and shadowcomp disabled (note: composite2 needs source check when condition is ENABLE_BROKEN, so test profile !program.* first)
        FinalPack safe = FinalPack.read(root, "disables", ovw, new PackOptions.Selection("SAFE", Collections.emptyMap()));
        assert safe.composite.isEmpty();
        assert "disabled (profile)".equals(safe.diagnostics.sources().get("composite2"));
        assert "disabled (profile)".equals(safe.diagnostics.sources().get("shadowcomp.csh"));

        // Now give composite2 valid includes so condition expression can evaluate, with broken GLSL body
        write(sh, "composite2.vsh", "#version 120\nvoid main() {}\n");
        write(sh, "composite2.fsh", "#version 120\n#include \"/final.fsh\"\nINVALID_GLSL_BODY;;;\n");
        write(sh, "shadowcomp.csh", "#version 430\n#include \"/final.fsh\"\n");
        FinalPack condDisabled = FinalPack.read(root, "disables", ovw, PackOptions.Selection.DEFAULT);
        assert condDisabled.composite.isEmpty();
        assert "disabled (program condition)".equals(condDisabled.diagnostics.sources().get("composite2"));
        assert "disabled (program condition)".equals(condDisabled.diagnostics.sources().get("shadowcomp.csh"));

        // Enabling ENABLE_BROKEN via profile BROKEN activates shadowcomp.csh on GL 4.6, rejects on GL 3.0!
        FinalPack brokenHigh = FinalPack.read(root, "disables", ovw,
                new PackOptions.Selection("BROKEN", Collections.emptyMap()));
        assert "active (compute)".equals(brokenHigh.diagnostics.sources().get("shadowcomp.csh"));
        rejects(root, "disables", PackEnvironment.offline(300, 130),
                new PackOptions.Selection("BROKEN", Collections.emptyMap()),
                "requires COMPUTE_SHADERS");

        // Dimension-qualified disable: world-1 disables composite2 while root keeps it enabled
        write(sh, "world-1/final.vsh", "#version 120\nvoid main() {}\n");
        write(sh, "world-1/final.fsh", "#version 120\nvoid main() {}\n");
        write(sh, "world-1/composite2.vsh", "#version 120\nvoid main() {}\n");
        write(sh, "world-1/composite2.fsh", "#version 120\nINVALID_NETHER_STAGE;;;\n");
        write(sh, "shaders.properties",
                "program.shadowcomp.enabled=false\n"
                + "program.world-1/composite2.enabled=false\n");
        FinalPack pNether = FinalPack.read(root, "disables", nether);
        assert pNether.composite.isEmpty();
        assert "disabled (program condition)".equals(pNether.diagnostics.sources().get("world-1/composite2"));
    }

    private static void testMenuSlidersSubscreensAndLang(Path root, PackEnvironment ovw) throws Exception {
        Path sh = Files.createDirectories(root.resolve("menu-pack/shaders"));
        Files.createDirectories(sh.resolve("lang"));
        write(sh, "final.vsh", "#version 120\nvoid main() {}\n");
        write(sh, "final.fsh",
                "#version 120\n"
                + "#define EXPOSURE 1.0 //[0.5 1.0 1.5 2.0]\n"
                + "//#define BLOOM\n"
                + "void main() {}\n");
        write(sh, "shaders.properties",
                "profile.LOW = EXPOSURE=0.5 !BLOOM\n"
                + "profile.HIGH = EXPOSURE=2.0 BLOOM\n"
                + "screen = <profile> <empty> [POST]\n"
                + "screen.columns = 2\n"
                + "screen.POST = EXPOSURE BLOOM\n"
                + "screen.POST.columns = 1\n"
                + "sliders = EXPOSURE\n");
        write(sh, "lang/en_US.lang",
                "screen.POST=Post Processing\n"
                + "option.EXPOSURE=Exposure\n"
                + "value.EXPOSURE.1.0=Normal\n"
                + "profile.LOW=Low Quality\n");

        FinalPack p = FinalPack.read(root, "menu-pack", ovw);
        assert p.options.menu.mainScreen.columns == 2;
        assert p.options.menu.mainScreen.elements.size() == 3;
        assert p.options.menu.mainScreen.elements.get(0).type == PackOptions.ElementType.PROFILE;
        assert p.options.menu.mainScreen.elements.get(1).type == PackOptions.ElementType.EMPTY;
        assert p.options.menu.mainScreen.elements.get(2).type == PackOptions.ElementType.SUBSCREEN;
        assert "POST".equals(p.options.menu.mainScreen.elements.get(2).target);

        PackOptions.ScreenDef post = p.options.menu.subScreens.get("POST");
        assert post != null && post.columns == 1 && post.elements.size() == 2;
        assert post.elements.get(0).type == PackOptions.ElementType.SLIDER;
        assert post.elements.get(1).type == PackOptions.ElementType.OPTION;
        assert "Post Processing".equals(p.options.screenLabel("POST"));
        assert "Exposure".equals(p.options.optionLabel("EXPOSURE"));
        assert "Normal".equals(p.options.valueLabel("EXPOSURE", "1.0"));
        assert "Low Quality".equals(p.options.profileLabel("LOW"));
        assert "OFF".equals(p.options.valueLabel("BLOOM", "false"));
    }

    private static void testExternalPersistenceIdentityFailureAndCancel(Path root, PackEnvironment ovw) throws Exception {
        Path sh = Files.createDirectories(root.resolve("persist-src/shaders"));
        write(sh, "final.vsh", "#version 120\nvoid main() {}\n");
        write(sh, "final.fsh", "#version 120\n#define SCALE 1 //[1 2 3]\n//#define TINT\nvoid main() {}\n");
        write(sh, "shaders.properties", "profile.ALT = SCALE=2 TINT\n");

        Path zipA = root.resolve("pack a.zip");
        Path zipB = root.resolve("pack_a.zip");
        zipDir(sh, zipA);
        zipDir(sh, zipB);
        String hashBefore = sha256(zipA);

        // Distinct pack identities must never collide on disk
        assert !PackOptions.packKey("pack a.zip").equals(PackOptions.packKey("pack_a.zip"));

        Path configDir = Files.createDirectories(root.resolve("config"));
        PackOptions.Selection selA = new PackOptions.Selection("ALT", Collections.singletonMap("SCALE", "3"));
        PackOptions.Selection selB = new PackOptions.Selection(null, Collections.singletonMap("SCALE", "1"));
        PackOptions.writeSelection(configDir, "pack a.zip", selA);
        PackOptions.writeSelection(configDir, "pack_a.zip", selB);

        assert PackOptions.readSelection(configDir, "pack a.zip").equals(selA);
        assert PackOptions.readSelection(configDir, "pack_a.zip").equals(selB);

        FinalPack loadedA = FinalPack.read(root, "pack a.zip", ovw, configDir);
        assert "3".equals(loadedA.options.effectiveValues.get("SCALE"));
        assert "true".equals(loadedA.options.effectiveValues.get("TINT"));
        // Archive bytes MUST remain untouched
        assert sha256(zipA).equals(hashBefore) : "External option persistence mutated archive bytes!";

        // Cancel semantics: staged selection never written leaves persisted config unchanged
        PackOptions.Selection cancelled = new PackOptions.Selection(null, Collections.singletonMap("SCALE", "2"));
        assert !cancelled.equals(PackOptions.readSelection(configDir, "pack a.zip"));

        // Persistence failure: make target options file a non-empty directory so atomic move fails cleanly
        Path brokenConfig = Files.createDirectories(root.resolve("broken-config"));
        Path blockingDir = PackOptions.optionsFile(brokenConfig, "pack a.zip");
        Files.createDirectories(blockingDir);
        Files.write(blockingDir.resolve("blocker"), "x".getBytes(StandardCharsets.UTF_8));
        try {
            PackOptions.writeSelection(brokenConfig, "pack a.zip", selA);
            throw new AssertionError("Expected persistence failure when target path is a non-empty directory");
        } catch (IOException expected) {
            // Expected atomic move failure; prior persisted configDir stays intact
            assert PackOptions.readSelection(configDir, "pack a.zip").equals(selA);
        }
    }

    private static void testM2_1_OptionEditRetainsBaseProfileAndDisables(Path root, PackEnvironment ovw) throws Exception {
        Path sh = Files.createDirectories(root.resolve("m2-1-profile-edit/shaders"));
        write(sh, "final.vsh", "#version 120\nvoid main() {}\n");
        write(sh, "final.fsh",
                "#version 120\n"
                + "#define TINT_MODE 0 //[0 1 2]\n"
                + "//#define BOOST\n"
                + "//#define UNRELATED\n"
                + "void main() {}\n");
        write(sh, "composite2.vsh", "#version 120\n#include \"missing_composite2.glsl\"\nvoid main() {}\n");
        write(sh, "composite2.fsh", "#version 120\nINVALID_GLSL_TOKEN;;;\n");
        write(sh, "shaders.properties", "profile.LOW = TINT_MODE=1 !BOOST !program.composite2\n");

        FinalPack lowPack = FinalPack.read(root, "m2-1-profile-edit", ovw,
                new PackOptions.Selection("LOW", Collections.emptyMap()));
        assert "LOW".equals(lowPack.options.activeProfile);
        assert lowPack.composite.isEmpty();

        // Exercise actual ShaderPackOptionsScreen pending-edit state machine
        dev.froyln.koris.gui.ShaderPackOptionsScreen screen =
                new dev.froyln.koris.gui.ShaderPackOptionsScreen(null, "m2-1-profile-edit", lowPack.options);
        java.lang.reflect.Method setPending =
                dev.froyln.koris.gui.ShaderPackOptionsScreen.class.getDeclaredMethod("setPendingOptionValue", String.class, String.class);
        java.lang.reflect.Method buildPending =
                dev.froyln.koris.gui.ShaderPackOptionsScreen.class.getDeclaredMethod("buildPendingSelection");
        setPending.setAccessible(true);
        buildPending.setAccessible(true);

        // 1. Editing an unrelated option on LOW retains LOW and its !program.composite2 disable
        setPending.invoke(screen, "UNRELATED", "true");
        PackOptions.Selection selUnrelated = (PackOptions.Selection) buildPending.invoke(screen);
        assert "LOW".equals(selUnrelated.profile) : "Unrelated edit cleared base profile: " + selUnrelated;
        assert "true".equals(selUnrelated.overrides.get("UNRELATED"));

        FinalPack appliedUnrelated = FinalPack.read(root, "m2-1-profile-edit", ovw, selUnrelated);
        assert "LOW".equals(appliedUnrelated.options.activeProfile);
        assert "1".equals(appliedUnrelated.options.effectiveValues.get("TINT_MODE"));
        assert "false".equals(appliedUnrelated.options.effectiveValues.get("BOOST"));
        assert "true".equals(appliedUnrelated.options.effectiveValues.get("UNRELATED"));
        assert appliedUnrelated.composite.isEmpty();
        assert "disabled (profile)".equals(appliedUnrelated.diagnostics.sources().get("composite2"));

        // 2. Editing a profile-owned option (BOOST) STILL retains LOW and its !program.composite2 disable
        setPending.invoke(screen, "BOOST", "true");
        PackOptions.Selection selProfileOwned = (PackOptions.Selection) buildPending.invoke(screen);
        assert "LOW".equals(selProfileOwned.profile) : "Profile-owned edit cleared base profile: " + selProfileOwned;
        assert "true".equals(selProfileOwned.overrides.get("BOOST"));
        assert "true".equals(selProfileOwned.overrides.get("UNRELATED"));

        // 3. Persist and simulate restart: both LOW (and !program.composite2) and overrides survive
        Path configDir = Files.createDirectories(root.resolve("m2-1-config"));
        PackOptions.writeSelection(configDir, "m2-1-profile-edit", selProfileOwned);
        PackOptions.Selection afterRestart = PackOptions.readSelection(configDir, "m2-1-profile-edit");
        assert selProfileOwned.equals(afterRestart) : "Restart lost profile/override: " + afterRestart;

        FinalPack restarted = FinalPack.read(root, "m2-1-profile-edit", ovw, configDir);
        assert "LOW".equals(restarted.options.activeProfile);
        assert "1".equals(restarted.options.effectiveValues.get("TINT_MODE"));
        assert "true".equals(restarted.options.effectiveValues.get("BOOST"));
        assert "true".equals(restarted.options.effectiveValues.get("UNRELATED"));
        assert restarted.composite.isEmpty();
        assert "disabled (profile)".equals(restarted.diagnostics.sources().get("composite2"));

        // 4. Setting BOOST back to LOW's base value drops the redundant override while keeping LOW + UNRELATED
        setPending.invoke(screen, "BOOST", "false");
        PackOptions.Selection selReverted = (PackOptions.Selection) buildPending.invoke(screen);
        assert "LOW".equals(selReverted.profile);
        assert !selReverted.overrides.containsKey("BOOST");
        assert "true".equals(selReverted.overrides.get("UNRELATED"));
    }

    private static void testM2_2_ProfileDisableTargetValidation(Path root, PackEnvironment ovw,
                                                                PackEnvironment nether) throws Exception {
        Path sh = Files.createDirectories(root.resolve("m2-2-disables/shaders"));
        Files.createDirectories(sh.resolve("world0"));
        Files.createDirectories(sh.resolve("world-1"));
        write(sh, "final.vsh", "#version 120\nvoid main() {}\n");
        write(sh, "final.fsh", "#version 120\nvoid main() {}\n");
        write(sh, "composite.vsh", "#version 120\nvoid main() {}\n");
        write(sh, "composite.fsh", "#version 120\nvoid main() {}\n");
        write(sh, "world0/final.vsh", "#version 120\nvoid main() {}\n");
        write(sh, "world0/final.fsh", "#version 120\nvoid main() {}\n");
        // Otherwise-invalid program with a missing include
        write(sh, "world0/composite2.vsh", "#version 120\n#include \"missing_w0_comp2.glsl\"\nvoid main() {}\n");
        write(sh, "world0/composite2.fsh", "#version 120\nBROKEN_GLSL;;;\n");
        write(sh, "world-1/final.vsh", "#version 120\nvoid main() {}\n");
        write(sh, "world-1/final.fsh", "#version 120\nvoid main() {}\n");
        write(sh, "world-1/composite3.vsh", "#version 120\n#include \"missing_nether_comp3.glsl\"\nvoid main() {}\n");
        write(sh, "world-1/composite3.fsh", "#version 120\nBROKEN_NETHER_GLSL;;;\n");

        // 1. Typo !program.composit rejected with both profile name and invalid token
        write(sh, "shaders.properties", "profile.TYPO = !program.composit\n");
        rejectsAll(root, "m2-2-disables", ovw, PackOptions.Selection.DEFAULT, "TYPO", "!program.composit");

        // 2. Typo in program.<stage>.enabled=false rejected with profile name and token
        write(sh, "shaders.properties", "profile.TYPO_EQ = program.composit.enabled=false\n");
        rejectsAll(root, "m2-2-disables", ovw, PackOptions.Selection.DEFAULT, "TYPO_EQ", "program.composit.enabled=false");

        // 3. Grammar violations rejected with profile name and invalid token
        write(sh, "shaders.properties", "profile.BAD_EMPTY = !program.\n");
        rejectsAll(root, "m2-2-disables", ovw, PackOptions.Selection.DEFAULT, "BAD_EMPTY", "!program.");

        write(sh, "shaders.properties", "profile.BAD_EXT = !program.composite.fsh\n");
        rejectsAll(root, "m2-2-disables", ovw, PackOptions.Selection.DEFAULT, "BAD_EXT", "!program.composite.fsh");

        write(sh, "shaders.properties", "profile.BAD_DIM = !program.world2/composite\n");
        rejectsAll(root, "m2-2-disables", ovw, PackOptions.Selection.DEFAULT, "BAD_DIM", "!program.world2/composite");

        write(sh, "shaders.properties", "profile.BAD_PATH = !program.world0/a/b\n");
        rejectsAll(root, "m2-2-disables", ovw, PackOptions.Selection.DEFAULT, "BAD_PATH", "!program.world0/a/b");

        // 4. Dimension-qualified target absent from that dimension's inventory rejected
        write(sh, "shaders.properties", "profile.WRONG_DIM = !program.world1/composite2\n");
        rejectsAll(root, "m2-2-disables", ovw, PackOptions.Selection.DEFAULT, "WRONG_DIM", "!program.world1/composite2");

        // 5. Valid unqualified and dimension-qualified disables work independently, including missing-include stages
        write(sh, "shaders.properties",
                "profile.SAFE_OVW = !program.world0/composite2\n"
                + "profile.SAFE_NETHER = program.world-1/composite3.enabled=false\n"
                + "profile.SAFE_BOTH = !program.composite !program.world0/composite2 !program.world-1/composite3\n");

        // Without disable, missing-include program rejects truthfully
        rejects(root, "m2-2-disables", ovw, PackOptions.Selection.DEFAULT, "missing_w0_comp2.glsl");
        rejects(root, "m2-2-disables", nether, PackOptions.Selection.DEFAULT, "missing_nether_comp3.glsl");

        // With valid dimension-qualified disable, missing-include program is disabled before include expansion
        FinalPack safeOvw = FinalPack.read(root, "m2-2-disables", ovw,
                new PackOptions.Selection("SAFE_OVW", Collections.emptyMap()));
        assert safeOvw.composite.isEmpty();
        assert "disabled (profile)".equals(safeOvw.diagnostics.sources().get("world0/composite2"));

        FinalPack safeNether = FinalPack.read(root, "m2-2-disables", nether,
                new PackOptions.Selection("SAFE_NETHER", Collections.emptyMap()));
        assert safeNether.composite.isEmpty();
        assert "disabled (profile)".equals(safeNether.diagnostics.sources().get("world-1/composite3"));

        FinalPack safeBothOvw = FinalPack.read(root, "m2-2-disables", ovw,
                new PackOptions.Selection("SAFE_BOTH", Collections.emptyMap()));
        assert safeBothOvw.composite.isEmpty();
        assert "disabled (profile)".equals(safeBothOvw.diagnostics.sources().get("world0/composite2"));
    }

    private static void rejectsAll(Path root, String packName, PackEnvironment env,
                                   PackOptions.Selection sel, String... expectedParts) throws Exception {
        try {
            FinalPack.read(root, packName, env, sel);
            throw new AssertionError("Accepted invalid M2 case expecting: " + Arrays.toString(expectedParts));
        } catch (IOException expected) {
            String msg = expected.getMessage();
            for (String part : expectedParts) {
                assert msg != null && msg.contains(part)
                        : "Expected '" + part + "' in error message but got: " + expected;
            }
        }
    }

    private static void rejects(Path root, String packName, PackEnvironment env,
                                PackOptions.Selection sel, String expectedMessage) throws Exception {
        try {
            FinalPack.read(root, packName, env, sel);
            throw new AssertionError("Accepted invalid M2 case expecting: " + expectedMessage);
        } catch (IOException expected) {
            assert expected.getMessage() != null && expected.getMessage().contains(expectedMessage)
                    : "Expected '" + expectedMessage + "' but got: " + expected;
        }
    }

    private static void write(Path root, String rel, String content) throws IOException {
        Path target = root.resolve(rel);
        Files.createDirectories(target.getParent());
        Files.write(target, content.getBytes(StandardCharsets.UTF_8));
    }

    private static void zipDir(Path shadersDir, Path zipOut) throws IOException {
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(zipOut))) {
            try (java.util.stream.Stream<Path> paths = Files.walk(shadersDir)) {
            paths.filter(p -> !p.equals(shadersDir)).sorted().forEach(p -> {
                try {
                    String entry = "shaders/" + shadersDir.relativize(p).toString().replace('\\', '/');
                    if (Files.isDirectory(p)) entry += "/";
                    zos.putNextEntry(new ZipEntry(entry));
                    if (!Files.isDirectory(p)) Files.copy(p, zos);
                    zos.closeEntry();
                } catch (IOException e) {
                    throw new RuntimeException(e);
                }
            });
            }
        }
    }

    private static String sha256(Path file) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] digest = md.digest(Files.readAllBytes(file));
        StringBuilder hex = new StringBuilder(digest.length * 2);
        for (byte b : digest) {
            hex.append(String.format("%02x", b & 0xFF));
        }
        return hex.toString();
    }
}

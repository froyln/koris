package dev.froyln.koris.shaderpack;

import net.minecraft.block.BlockDoublePlant;
import net.minecraft.block.BlockLiquid;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class FinalPackCheck {
    private static void rejects(Path root, String name, String message) throws Exception {
        try {
            FinalPack.read(root, name);
            throw new AssertionError("Accepted " + name);
        } catch (IOException expected) {
            assert expected.getMessage().contains(message) : expected;
        }
    }

    private static void checkBlockAliases(BlockAliases aliases) {
        assert aliases.forBlock("minecraft:water").size() == 2;
        assert aliases.forBlock("minecraft:water").get(0).id == 8;
        assert aliases.forBlock("minecraft:water").get(1).id == 999;
        assert aliases.forBlock("minecraft:flowing_water").get(0).id == 8;
        assert aliases.forBlock("minecraft:stone").get(0).properties.containsKey("absent");
        assert aliases.forBlock("minecraft:double_plant").get(0).id == 240;
        assert aliases.forBlock("minecraft:double_plant").get(0).properties.get("half").equals(Arrays.asList("lower"));
        assert aliases.forBlock("minecraft:double_plant").get(0).properties.get("variant").equals(Arrays.asList("double_fern", "double_grass"));
        assert aliases.forBlock("minecraft:double_plant").get(1).properties.get("half").equals(Arrays.asList("upper"));
    }

    private static void checkResolvedBlockAliases(BlockAliases aliases) {
        Bootstrap.register();
        ItemAliases items = new ItemAliases("item.201=stick\nitem.202=minecraft:stick\nitem.203=minecraft:stone\n", java.util.Collections.emptyMap());
        assert items.resolve(new net.minecraft.item.ItemStack(net.minecraft.init.Items.STICK)) == 201;
        assert items.resolve(new net.minecraft.item.ItemStack(Blocks.STONE)) == 203;
        assert items.resolve(net.minecraft.item.ItemStack.EMPTY) == -1;
        EntityAliases entities = new EntityAliases("entity.301=pig\nentity.302=minecraft:pig\nentity.303=minecraft:cow\n", java.util.Collections.emptyMap());
        assert entities.resolve(new net.minecraft.entity.passive.EntityPig(null)) == 301;
        assert entities.resolve(new net.minecraft.entity.passive.EntityCow(null)) == 303;
        assert entities.resolve(null) == -1;
        Map<IBlockState, Integer> resolved = aliases.resolve();
        IBlockState plant = Blocks.DOUBLE_PLANT.getDefaultState();
        IBlockState grass = plant.withProperty(BlockDoublePlant.VARIANT, BlockDoublePlant.EnumPlantType.GRASS);
        IBlockState upper = grass.withProperty(BlockDoublePlant.HALF, BlockDoublePlant.EnumBlockHalf.UPPER);
        assert resolved.get(grass) == 240;
        assert resolved.get(upper) == 241;
        assert !resolved.containsKey(plant);
        assert resolved.get(Blocks.WATER.getDefaultState().withProperty(BlockLiquid.LEVEL, 7)) == 8;
        assert resolved.get(Blocks.FLOWING_WATER.getDefaultState()) == 8;
        assert !resolved.containsKey(Blocks.STONE.getDefaultState());
        assert aliases.diagnostics().stream().anyMatch(message -> message.contains("minecraft:stone"));
        try {
            String modern = "#if MC_VERSION >= 11300\nblock.10001=water\nlayer.solid=water\n#else\n";
            Map<String, String> defines = ShaderPreprocessor.defaultSystemDefines();
            BlockAliases fallback = BlockAliases.fromProperties(modern + "#endif\n", defines);
            assert !fallback.hasLayerOverrides();
            assert fallback.resolve().get(Blocks.WATER.getDefaultState()) == 10001;
            assert fallback.resolve().get(Blocks.FLOWING_WATER.getDefaultState()) == 10001;
            BlockAliases legacy = BlockAliases.fromProperties(modern + "block.8=water\n#endif\n", defines);
            assert legacy.resolve().get(Blocks.WATER.getDefaultState()) == 8;
            assert !legacy.resolve().containsKey(Blocks.FLOWING_WATER.getDefaultState());
            assert defines.get("MC_VERSION").equals("11202");
            BlockAliases numeric = new BlockAliases("block.71=1:1\nblock.72=minecraft:stone\nblock.73=koris:absent\n");
            Map<IBlockState, Integer> states = numeric.resolve();
            assert states.get(Blocks.STONE.getStateFromMeta(1)) == 71;
            assert states.get(Blocks.STONE.getStateFromMeta(0)) == 72;
            assert numeric.diagnostics().size() == 1 : numeric.diagnostics();
            BlockAliases unknown = new BlockAliases("block.76=65535\n");
            assert unknown.resolve().isEmpty();
            assert unknown.diagnostics().size() == 1 : unknown.diagnostics();
            BlockAliases named = new BlockAliases("block.74=minecraft:stone:1\nblock.75=1\n");
            states = named.resolve();
            assert states.get(Blocks.STONE.getStateFromMeta(1)) == 74;
            assert states.get(Blocks.STONE.getStateFromMeta(0)) == 75;
        } catch (IOException error) {
            throw new AssertionError(error);
        }
    }

    public static void main(String[] args) throws Exception {
        dev.froyln.koris.render.ShadowUniformCheck.run();
        dev.froyln.koris.render.WorldUniformCheck.run();
        dev.froyln.koris.render.ColorTargetCheck.run();
        assert FinalPack.read(Paths.get("src/test/resources"), "koris-hand-depth").handFragment != null;
        Path root = Files.createTempDirectory(Files.createDirectories(Paths.get(args[0])), "fixtures");
        PackEnvironmentCheck.run(Files.createDirectories(root.resolve("m0")));
        PreprocessorCheck.run(Files.createDirectories(root.resolve("m1")));
        ExpressionCheck.run();
        ProfileCheck.run(Files.createDirectories(root.resolve("m2")));
        ProgramGraphCheck.run(Files.createDirectories(root.resolve("m3")));
        Path s = Files.createDirectories(root.resolve("color/shaders/lib")).getParent();
        Files.write(s.resolve("final.vsh"), "#version 120\n#include \"lib/shared.glsl\"\n".getBytes(StandardCharsets.UTF_8));
        Files.write(s.resolve("final.fsh"), "#version 120\n#include \"/lib/shared.glsl\"\n".getBytes(StandardCharsets.UTF_8));
        Files.write(s.resolve("lib/shared.glsl"), "void main() {}\n".getBytes(StandardCharsets.UTF_8));
        Files.write(s.resolve("block.properties"), ("#if MC_VERSION >= 11300\n"
                + "block.1=minecraft:water\n#else\n"
                + "#if MC_VERSION == 11202\nblock.8=water minecraft:flowing_water\n#endif\n"
                + "block.240=minecraft:double_plant:half=lower:variant=double_fern,double_grass\n"
                + "block.241=double_plant:half=upper\n#endif\n"
                + "block.999=minecraft:water examplemod:absent minecraft:stone:absent=value\n").getBytes(StandardCharsets.UTF_8));
        FinalPack folder = FinalPack.read(root, "color");
        checkBlockAliases(folder.blockAliases);
        assert folder.vertex.equals("#version 120\nvoid main() {}\n");
        assert folder.fragment.equals(folder.vertex);
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(root.resolve("color.zip")))) {
            for (String path : new String[] {"final.vsh", "final.fsh", "lib/shared.glsl", "block.properties"}) {
                zip.putNextEntry(new ZipEntry("shaders/" + path));
                Files.copy(s.resolve(path), zip);
                zip.closeEntry();
            }
        }
        FinalPack archive = FinalPack.read(root, "color.zip");
        assert archive.fragment.equals(folder.fragment);
        checkBlockAliases(archive.blockAliases);
        checkResolvedBlockAliases(archive.blockAliases);
        Files.write(s.resolve("block.properties"), "#else\n".getBytes(StandardCharsets.UTF_8));
        rejects(root, "color", "block.properties:1: Unexpected #else");
        Files.write(s.resolve("block.properties"), "block.1=water:level=,0\n".getBytes(StandardCharsets.UTF_8));
        rejects(root, "color", "block.properties:1: Empty block state value");
        Files.delete(s.resolve("block.properties"));
        assert FinalPack.discover(root).equals(Arrays.asList("color", "color.zip"));
        Path selection = root.resolve("config/koris-pack.txt");
        assert PackSelection.read(selection) == null;
        PackSelection.write(selection, "color.zip");
        assert PackSelection.read(selection).equals("color.zip");
        PackSelection.write(selection, null);
        assert PackSelection.read(selection).isEmpty();
        Files.write(s.resolve("lib/shared.glsl"), "#include \"/final.vsh\"\n".getBytes(StandardCharsets.UTF_8));
        rejects(root, "color", "include cycle");
        Files.write(s.resolve("lib/shared.glsl"), "#include \"../../outside.glsl\"\n".getBytes(StandardCharsets.UTF_8));
        rejects(root, "color", "include escapes");
        Files.delete(s.resolve("final.vsh"));
        rejects(root, "color", "final.vsh");
        Files.copy(Paths.get("src/test/resources/koris-terrain/shaders/final.vsh"), s.resolve("final.vsh"));
        Files.copy(Paths.get("src/test/resources/koris-terrain/shaders/final.fsh"), s.resolve("final.fsh"),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        Files.copy(Paths.get("src/test/resources/koris-terrain/shaders/gbuffers_terrain.vsh"),
                s.resolve("gbuffers_terrain.vsh"));
        rejects(root, "color", "gbuffers_terrain.fsh");
        Files.copy(Paths.get("src/test/resources/koris-terrain/shaders/gbuffers_terrain.fsh"),
                s.resolve("gbuffers_terrain.fsh"));
        assert FinalPack.read(root, "color").terrainFragment.contains("DRAWBUFFERS:0");
        assert FinalPack.read(root, "color").waterVertex == null;
        Path waterFixture = Paths.get("src/test/resources/koris-water/shaders");
        Files.copy(waterFixture.resolve("gbuffers_water.vsh"), s.resolve("gbuffers_water.vsh"));
        rejects(root, "color", "gbuffers_water.fsh");
        Files.copy(waterFixture.resolve("gbuffers_water.fsh"), s.resolve("gbuffers_water.fsh"));
        String water = FinalPack.read(root, "color").waterFragment;
        assert Arrays.equals(DrawTargets.read("water", water), new int[] {0, 3});
        assert Arrays.equals(DrawTargets.read("opaque", water.replace("#define translucency", "")), new int[] {0, 2});
        Files.createFile(s.resolve("gbuffers_clouds.vsh"));
        rejects(root, "color", "gbuffers_clouds.fsh");
        Files.createFile(s.resolve("gbuffers_clouds.fsh"));
        assert FinalPack.read(root, "color").cloudsVertex != null;
        for (String stage : Arrays.asList("gbuffers_skybasic", "gbuffers_skytextured")) {
            Files.createFile(s.resolve(stage + ".vsh"));
            rejects(root, "color", stage + ".fsh");
            Files.createFile(s.resolve(stage + ".fsh"));
        }
        FinalPack sky = FinalPack.read(root, "color");
        assert sky.skyBasicVertex != null && sky.skyTexturedVertex != null;
        Files.createFile(s.resolve("gbuffers_basic.vsh"));
        rejects(root, "color", "gbuffers_basic.fsh");
        Files.createFile(s.resolve("gbuffers_basic.fsh"));
        assert FinalPack.read(root, "color").basicVertex != null;
        Files.createFile(s.resolve("shadow.vsh"));
        rejects(root, "color", "shadow.fsh");
        Files.createFile(s.resolve("shadow.fsh"));
        assert FinalPack.read(root, "color").shadowVertex != null;
        Files.createFile(s.resolve("composite.fsh"));
        rejects(root, "color", "composite.vsh");
        for (String stage : Arrays.asList("composite", "composite10", "composite2", "deferred")) {
            Files.createFile(s.resolve(stage + ".vsh"));
            if (!stage.equals("composite")) {
                Files.createFile(s.resolve(stage + ".fsh"));
            }
        }
        FinalPack multiPass = FinalPack.read(root, "color");
        assert multiPass.deferred.get(0).name.equals("deferred");
        assert multiPass.composite.get(0).name.equals("composite");
        assert multiPass.composite.get(1).name.equals("composite2");
        assert multiPass.composite.get(2).name.equals("composite10");
        Files.createDirectories(s.resolve("world-1"));
        Files.createDirectories(s.resolve("world1"));
        Files.write(s.resolve("world-1/final.vsh"), "#version 120\n// nether\n".getBytes(StandardCharsets.UTF_8));
        Files.write(s.resolve("world1/final.fsh"), "#version 120\n// end\n".getBytes(StandardCharsets.UTF_8));
        FinalPack overridden = FinalPack.read(root, "color");
        assert overridden.vertex.equals(multiPass.vertex);
        assert !overridden.vertex.contains("nether");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(root.resolve("world.zip")))) {
            for (String path : new String[] {"final.vsh", "final.fsh", "world-1/final.vsh", "world1/final.fsh"}) {
                zip.putNextEntry(new ZipEntry("shaders/" + path));
                Files.copy(s.resolve(path), zip);
                zip.closeEntry();
            }
        }
        assert FinalPack.read(root, "world.zip").vertex.equals(overridden.vertex);
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(root.resolve("escape.zip")))) {
            zip.putNextEntry(new ZipEntry("shaders/world-1/../../escape.fsh"));
            zip.closeEntry();
        }
        rejects(root, "escape.zip", "escapes shaders");
        Path world2 = Files.createDirectories(s.resolve("world-2"));
        Files.write(world2.resolve("final.fsh"), "#version 120\n".getBytes(StandardCharsets.UTF_8));
        FinalPack.read(root, "color");
        Files.delete(world2.resolve("final.fsh"));
        Files.delete(world2);
        // M3 transition: prepare is now a supported raster stage array, so prepare.fsh alone rejects as a missing pair.
        Files.createFile(s.resolve("prepare.fsh"));
        rejects(root, "color", "Missing shader source: prepare.vsh");
        Files.delete(s.resolve("prepare.fsh"));
        Path dimension = Files.createDirectories(root.resolve("dimension/shaders"));
        Files.write(dimension.resolve("final.vsh"), "#version 120\nvoid main() {}\n".getBytes(StandardCharsets.UTF_8));
        Files.write(dimension.resolve("final.fsh"), "#version 120\nvoid main() {}\n".getBytes(StandardCharsets.UTF_8));
        for (String unused : new String[] {"world-1/gbuffers_terrain.vsh", "world1/gbuffers_terrain.vsh"}) {
            Files.createDirectories(dimension.resolve(unused).getParent());
            Files.write(dimension.resolve(unused), "void main() {}\n".getBytes(StandardCharsets.UTF_8));
        }
        assert FinalPack.read(root, "dimension").terrainVertex == null;
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(root.resolve("dimension.zip")))) {
            for (String path : new String[] {"final.vsh", "final.fsh", "world-1/gbuffers_terrain.vsh",
                    "world1/gbuffers_terrain.vsh"}) {
                zip.putNextEntry(new ZipEntry("shaders/" + path));
                Files.copy(dimension.resolve(path), zip);
                zip.closeEntry();
            }
        }
        assert FinalPack.read(root, "dimension.zip").terrainVertex == null;
        Files.createDirectories(dimension.resolve("world0"));
        Files.createFile(dimension.resolve("world0/gbuffers_terrain.vsh"));
        rejects(root, "dimension", "gbuffers_terrain.fsh");
        Files.write(dimension.resolve("world0/gbuffers_terrain.fsh"), "void main() {}\n".getBytes(StandardCharsets.UTF_8));
        // M2 no-root-merge transition: world0 without final.vsh/.fsh uses owned passthrough final (does not merge root final).
        FinalPack passthroughW0 = FinalPack.read(root, "dimension");
        assert passthroughW0.finalPassthrough && "world0".equals(passthroughW0.programSetName);
        Files.write(dimension.resolve("world0/final.vsh"), "#include \"local.glsl\"\n#include \"/root.glsl\"\n".getBytes(StandardCharsets.UTF_8));
        Files.write(dimension.resolve("world0/local.glsl"), "OVERWORLD\n".getBytes(StandardCharsets.UTF_8));
        Files.write(dimension.resolve("root.glsl"), "ROOT\n".getBytes(StandardCharsets.UTF_8));
        // Half-pair world0/final.vsh without world0/final.fsh rejects instead of merging root final.fsh.
        rejects(root, "dimension", "world0/final.fsh");
        Files.write(dimension.resolve("world0/final.fsh"), "#version 120\nvoid main() {}\n".getBytes(StandardCharsets.UTF_8));
        FinalPack overworld = FinalPack.read(root, "dimension");
        assert overworld.vertex.equals("OVERWORLD\nROOT\n");
        assert overworld.fragment.equals("#version 120\nvoid main() {}\n");
        assert overworld.terrainFragment.equals("void main() {}\n");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(root.resolve("overworld.zip")))) {
            zip.putNextEntry(new ZipEntry("shaders/world0/"));
            zip.closeEntry();
            for (String path : new String[] {"final.vsh", "final.fsh", "root.glsl", "world0/final.vsh",
                    "world0/final.fsh", "world0/local.glsl", "world0/gbuffers_terrain.vsh", "world0/gbuffers_terrain.fsh"}) {
                zip.putNextEntry(new ZipEntry("shaders/" + path));
                Files.copy(dimension.resolve(path), zip);
                zip.closeEntry();
            }
        }
        FinalPack overworldZip = FinalPack.read(root, "overworld.zip");
        assert overworldZip.vertex.equals(overworld.vertex);
        assert overworldZip.fragment.equals(overworld.fragment);
        assert overworldZip.terrainFragment.equals(overworld.terrainFragment);
        Files.write(dimension.resolve("world0/composite.vsh"), "void main() {}\n".getBytes(StandardCharsets.UTF_8));
        Files.write(dimension.resolve("world0/composite.fsh"), "void main() {}\n".getBytes(StandardCharsets.UTF_8));
        Files.write(dimension.resolve("shaders.properties"), "program.world0/composite.enabled=false\n".getBytes(StandardCharsets.UTF_8));
        assert FinalPack.read(root, "dimension").composite.isEmpty();
        Files.write(dimension.resolve("shaders.properties"), "program.world0/composite.enabled=true\n".getBytes(StandardCharsets.UTF_8));
        assert FinalPack.read(root, "dimension").composite.size() == 1;
        Files.write(dimension.resolve("world0/final.fsh"), "OVERWORLD_FRAGMENT\n".getBytes(StandardCharsets.UTF_8));
        Files.delete(dimension.resolve("final.vsh"));
        Files.delete(dimension.resolve("final.fsh"));
        assert FinalPack.read(root, "dimension").fragment.equals("OVERWORLD_FRAGMENT\n");
        Files.write(dimension.resolve("world0/local.glsl"), "#include \"../../escape.glsl\"\n".getBytes(StandardCharsets.UTF_8));
        rejects(root, "dimension", "Shader include escapes shaders");
        Files.write(dimension.resolve("world0/local.glsl"), "OVERWORLD\n".getBytes(StandardCharsets.UTF_8));
        Files.createFile(dimension.resolve("world0/gbuffers_block.fsh"));
        rejects(root, "dimension", "gbuffers_block.vsh");
        Files.createFile(dimension.resolve("world0/gbuffers_block.vsh"));
        assert FinalPack.read(root, "dimension").blockFragment != null;
        // Optional external-renderer files do not fail pack load; active compute stages still reject unless disabled.
        Files.createFile(dimension.resolve("world0/clrwl_gbuffers.fsh"));
        Files.createFile(dimension.resolve("world0/dh_terrain.fsh"));
        assert FinalPack.read(root, "dimension").blockFragment != null;
        Files.createFile(dimension.resolve("world0/shadowcomp.csh"));
        rejects(root, "dimension", "Unsupported shader pack feature: world0/shadowcomp.csh");
        Files.write(dimension.resolve("shaders.properties"),
                "program.world0/composite.enabled=true\nprogram.world0/shadowcomp.enabled=false\n".getBytes(StandardCharsets.UTF_8));
        assert FinalPack.read(root, "dimension").composite.size() == 1;
        Files.createFile(dimension.resolve("world0/gbuffers_unknown.fsh"));
        FinalPack.read(root, "dimension");
        rejects(root, "../color", "Expected a shader pack filename");
        ShadowSettings colors = ShadowSettings.read(Arrays.asList(
                "const vec4 shadowcolor0ClearColor = vec4(0.5f);",
                "const float green = 0.5;\nconst vec4 shadowcolor0ClearColor = vec4(0.25, green, 0.75, 0.0);",
                "const vec4 shadowcolor1ClearColor = vec4(0.25, 1e99, 0.75, 0.0);",
                "#define RED 0.25\nconst vec4 shadowcolor2ClearColor = vec4(RED, 0.5, 0.75, 0.0);"));
        assert Arrays.equals(colors.shadowColorClearColor[0], new float[] {0.5f, 0.5f, 0.5f, 0.5f});
        assert Arrays.equals(colors.shadowColorClearColor[1], new float[] {1, 1, 1, 1});
        assert Arrays.equals(colors.shadowColorClearColor[2], new float[] {0.25f, 0.5f, 0.75f, 0});
        Path bare = Files.createTempFile(Paths.get("."), "koris-selection-", ".tmp").getFileName();
        try {
            PackSelection.write(bare, "color.zip");
            assert "color.zip".equals(PackSelection.read(bare));
            PackOptions.writeBytesAtomically(bare, new byte[] {42});
            assert Arrays.equals(Files.readAllBytes(bare), new byte[] {42});
        } finally {
            Files.deleteIfExists(bare);
        }
        Path malformedOptions = root.resolve("malformed-options.properties");
        Files.write(malformedOptions, "option.X=\\uGGGG".getBytes(StandardCharsets.UTF_8));
        try {
            PackOptions.readSelectionFromFile(malformedOptions);
            throw new AssertionError("Accepted malformed Unicode escape");
        } catch (IOException expected) {
            assert expected.getCause() instanceof IllegalArgumentException;
        }
        assert ShadowSettings.read(Arrays.asList("const vec4 shadowcolor0ClearColor = vec4(0.5,);"))
                .shadowColorClearColor[0][0] == 1.0f;
        ShadowSettings scoped = ShadowSettings.read(Arrays.asList(
                "#define S 128\nconst int noiseTextureResolution = S;\n#undef S\n"
                + "#define S 512\nconst int shadowMapResolution = S;\n#undef S"));
        assert scoped.noiseTextureResolution == 128 && scoped.resolution == 512;
        ShadowSettings flags = ShadowSettings.read(Arrays.asList(
                "#define ON true\n#define OFF false\n#define FORMAT RGBA16F\n"
                + "const bool shadowHardwareFiltering = ON;\nconst bool shadowcolor1Clear = OFF;\n"
                + "const int shadowcolor0Format = FORMAT;"));
        assert flags.hardwareFiltering && !flags.shadowColorClear[1];
        assert flags.shadowColorFormat[0].equals("RGBA16F");
        ShadowSettings grouped = ShadowSettings.read(Arrays.asList(
                "#define S ( (128) )\nconst int noiseTextureResolution = S;\nconst float sunPathRotation = (-5.0);"));
        assert grouped.noiseTextureResolution == 128 && grouped.sunPathRotation == -5.0f;
        ShadowSettings filters = ShadowSettings.read(Arrays.asList(
                "const bool shadowHardwareFiltering = true;\nconst bool shadowHardwareFiltering0 = false;"));
        assert !filters.hardwareFiltering && filters.hardwareFiltering1;
        ShadowSettings opaqueOnly = ShadowSettings.read(Arrays.asList("const bool shadowHardwareFiltering1 = true;"));
        assert !opaqueOnly.hardwareFiltering && opaqueOnly.hardwareFiltering1;
        ShadowSettings macros = ShadowSettings.read(Arrays.asList(
                "#define SIZE 128\n#define TIME 42.0\n#define ALIAS TIME\n"
                + "const int shadowMapResolution = SIZE;\n"
                + "const int noiseTextureResolution = SIZE;\nconst float wetnessHalflife = ALIAS;\n"
                + "const float drynessHalflife = TIME;\nconst float shadowIntervalSize = TIME;\n"
                + "const float shadowDistanceRenderMul = TIME;\nconst float centerDepthHalflife = TIME;\n"
                + "const float eyeBrightnessHalflife = TIME;"));
        assert macros.resolution == 128;
        assert macros.noiseTextureResolution == 128;
        assert macros.wetnessHalflife == 42 && macros.drynessHalflife == 42;
        assert macros.intervalSize == 42 && macros.distanceRenderMul == 42;
        assert macros.centerDepthHalflife == 42 && macros.eyeBrightnessHalflife == 42;
        ShadowSettings sizing = ShadowSettings.read(Arrays.asList(
                "/* const int shadowMapResolution = 1; */ const int shadowMapResolution = 2560;",
                "const float shadowDistance = 128.0;"));
        assert sizing.resolution == 2560 && sizing.distance == 128.0f;
        assert ShadowSettings.read(Arrays.asList("// const float sunPathRotation = 90;\nconst float sunPathRotation = -5.0;")).sunPathRotation == -5;
        assert ShadowSettings.read(Arrays.asList("const float sunPathRotation = 25.0;", "const float sunPathRotation = 25.0;")).sunPathRotation == 25;
        assert ShadowSettings.read(Arrays.asList("")).sunPathRotation == 0;
        for (String path : Arrays.asList("NaN", "Infinity", "1.0 + 2.0")) {
            try {
                ShadowSettings.read(Arrays.asList("const float sunPathRotation = " + path + ";"));
                throw new AssertionError("Invalid sun path accepted: " + path);
            } catch (IllegalStateException expected) {
                assert expected.getMessage().contains("sunPathRotation");
            }
        }
        try {
            ShadowSettings.read(Arrays.asList("const float sunPathRotation = 0;", "const float sunPathRotation = -5;"));
            throw new AssertionError("Conflicting sun path accepted");
        } catch (IllegalStateException expected) {
            assert expected.getMessage().contains("sunPathRotation");
        }
        try {
            ShadowSettings.read(Arrays.asList("const int shadowMapResolution = 99999;"));
            throw new AssertionError("Oversized shadow map accepted");
        } catch (IllegalStateException expected) {
            assert expected.getMessage().contains("shadowMapResolution");
        }
        CustomUniforms custom = new CustomUniforms("variable.int.phase = frameCounter % 8\n"
                + "uniform.vec2.offset = vec2(if(phase == 0, 1.0, 0.0), gbufferModelViewInverse.1.2)");
        String patched = custom.apply("#version 120\nuniform vec2 offset;\nvoid main() {}");
        assert patched.startsWith("#version 120");
        assert patched.contains("uniform int frameCounter;");
        assert patched.contains("korisPropertyMod(frameCounter, 8)");
        assert patched.contains("gbufferModelViewInverse[1][2]");
        assert patched.contains("((korisProperty_phase == 0) ? (1.0) : (0.0))");
        CustomUniforms collision = new CustomUniforms("variable.float.timeVal = sunAngle\n"
                + "variable.float.scaledTime = timeVal * 2.0\nuniform.float.day = scaledTime");
        String collisionSource = collision.apply("#version 120\nuniform float day;\n"
                + "float timeVal = sunAngle;\nvoid main() { gl_Position.x = day + timeVal; }");
        assert collisionSource.contains("korisProperty_timeVal = sunAngle;");
        assert collisionSource.contains("korisProperty_scaledTime = korisProperty_timeVal * 2.0;");
        assert collisionSource.contains("day = korisProperty_scaledTime;");
        assert !collisionSource.contains("#define timeVal ");
        assert collisionSource.contains("float timeVal = sunAngle;");
        assert collisionSource.indexOf("korisProperty_timeVal =") < collisionSource.indexOf("korisProperty_scaledTime =");
        String shadowed = new CustomUniforms("uniform.vec3.lightvec = sunPosition")
                .apply("uniform vec3 lightvec;\nfloat diffuse(vec3 lightvec) { return lightvec.x; }\nvoid main(void) {}");
        assert shadowed.contains("vec3 lightvec;");
        assert shadowed.contains("diffuse(vec3 lightvec)");
        assert shadowed.contains("void main(void) {\nlightvec = sunPosition;");
        assert !shadowed.contains("#define lightvec");
        try {
            new CustomUniforms("variable.float.loop = loop\nuniform.float.testValue = loop")
                    .apply("uniform float testValue;");
            throw new AssertionError("Accepted custom uniform cycle");
        } catch (IOException expected) {
            assert expected.getMessage().contains("cycle");
        }
        assert new CustomUniforms("texture.gbuffers.gaux1=minecraft:textures/environment/clouds.png")
                .gbufferTexture().equals("minecraft:textures/environment/clouds.png");
        try {
            new CustomUniforms("texture.gbuffers.gaux1=minecraft:textures/../clouds.png");
            throw new AssertionError("Accepted invalid texture path");
        } catch (IOException expected) {
            assert expected.getMessage().contains("gaux1");
        }
        CustomUniforms conditions = new CustomUniforms("program.composite2.enabled=(bloom || useMotionblur)");
        assert !conditions.programEnabled("composite2", "", "//#define bloom\n//#define useMotionblur");
        assert conditions.programEnabled("composite2", "", "#define bloom");
        assert !new ProgramCondition("false && enabled || !enabled").evaluate("", "#define enabled");
        assert FinalPack.read(Paths.get("src/test/resources"), "koris-composite").composite.size() == 2;
        assert new CustomUniforms("").vignette();
        assert new CustomUniforms("").oldLighting;
        assert !new CustomUniforms("oldLighting=false").oldLighting;
        assert new CustomUniforms("").oldHandLight;
        assert !new CustomUniforms("oldHandLight=false").oldHandLight;
        assert new CustomUniforms("").vanillaFog;
        assert new CustomUniforms("fog=fast").vanillaFog;
        assert new CustomUniforms("fog=fancy").vanillaFog;
        assert !new CustomUniforms("fog=off").vanillaFog;
        try {
            new CustomUniforms("fog=cheap");
            throw new AssertionError("Accepted invalid fog mode");
        } catch (IOException expected) {
            assert expected.getMessage().contains("fog");
        }
        assert !new CustomUniforms("").separateAo;
        assert new CustomUniforms("separateAo=true").separateAo;
        assert !new CustomUniforms("separateAo=false").separateAo;
        assert new CustomUniforms("").sun && new CustomUniforms("").moon;
        CustomUniforms celestial = new CustomUniforms("sun=false\nmoon=true");
        assert !celestial.sun && celestial.moon;
        assert !new CustomUniforms("vignette=false").vignette();
        assert new CustomUniforms("vignette=true").vignette();
        try {
            new CustomUniforms("vignette=off");
            throw new AssertionError("Accepted invalid vignette switch");
        } catch (IOException expected) {
            assert expected.getMessage().contains("vignette");
        }
        // Conditional shaders.properties preprocessing, scale, alphaTest, blend, clouds=off, CPU smooth/in uniforms
        java.util.Map<String, String> defs = ShaderPreprocessor.collectDefines(
                "#define COLORED_LIGHTING 0\n#define WORLD_BLUR -1\n#define CLOUD_STYLE_DEFINE -1\n",
                ShaderPreprocessor.defaultSystemDefines());
        assert !new CustomUniforms("").breaksAnisotropy;
        assert !new CustomUniforms("breaksAnisotropy=false\n").breaksAnisotropy;
        PackDiagnostics anisotropyDiagnostics = new PackDiagnostics(PackEnvironment.offline(0, 0));
        CustomUniforms anisotropy = new CustomUniforms("breaksAnisotropy=true\n",
                ShaderPreprocessor.defaultSystemDefines(), anisotropyDiagnostics);
        assert anisotropy.breaksAnisotropy;
        assert anisotropyDiagnostics.properties().get("breaksAnisotropy").contains("neutral");
        assert !new CustomUniforms("").breaksAnisotropy;
        try {
            new CustomUniforms("breaksAnisotropy=yes\n");
            throw new AssertionError("Accepted invalid breaksAnisotropy");
        } catch (IOException expected) {
            assert expected.getMessage().contains("breaksAnisotropy") : expected;
        }
        assert new CustomUniforms("breaksAnisotropy=true\nparticles.ordering=mixed\n").particlesOrdering.equals("mixed");
        assert new CustomUniforms("particles.ordering=before\n").particlesBeforeDeferred;
        assert new CustomUniforms("blend.gbuffers_terrain=SRC_ALPHA ONE_MINUS_SRC_ALPHA ONE ZERO\n")
                .programBlendModes().containsKey("gbuffers_terrain");
        assert new CustomUniforms("breaksAnisotropy=true\nsupportsColorCorrection=true\n").supportsColorCorrection;
        assert !new CustomUniforms("supportsColorCorrection=false\n").supportsColorCorrection;
        CustomUniforms condProps = new CustomUniforms(
                "#if COLORED_LIGHTING == 0\nprogram.world0/shadowcomp.enabled=false\n#endif\n"
                + "#if WORLD_BLUR == -1\nprogram.world0/composite3.enabled=false\n#endif\n"
                + "#if CLOUD_STYLE_DEFINE != 50\nclouds=off\n#endif\n"
                + "scale.composite4 = 0.4\n"
                + "alphaTest.gbuffers_water = GREATER 0.0001\n"
                + "blend.gbuffers_water.colortex4 = off\n"
                + "underwaterOverlay = false\n"
                + "beacon.beam.depth = true\n"
                + "rain.depth = false\n"
                + "uniform.float.rainFactor = smooth(1, rainStrength, 3, 3)\n"
                + "uniform.float.inDry = smooth(101, if(in(biome_precipitation, 0), 1, 0), 20, 10)\n", defs);
        assert !condProps.cloudsEnabled && !condProps.underwaterOverlay && condProps.beaconBeamDepth && !condProps.rainDepth;
        assert condProps.programScales().get("composite4") == 0.4f;
        assert condProps.alphaTests().get("gbuffers_water").enabled;
        assert condProps.disabledBlendTargets().get("gbuffers_water").contains(4);
        assert !condProps.programEnabled("world0/shadowcomp", "", "");
        assert !condProps.programEnabled("world0/composite3", "", "");
        assert condProps.cpuUniformTypes().containsKey("rainFactor") && condProps.cpuUniformTypes().containsKey("inDry");
        CustomUniforms.CpuEvaluator eval = condProps.createCpuEvaluator();
        java.util.Map<String, Double> envIn = new java.util.HashMap<>();
        envIn.put("rainStrength", 0.5);
        envIn.put("biome_precipitation", 0.0);
        java.util.Map<String, Double> res = eval.evaluate(envIn, 0.016);
        assert Math.abs(res.get("rainFactor") - 0.5) < 1e-6;
        assert Math.abs(res.get("inDry") - 1.0) < 1e-6;
        // DrawTargets multi-target and last-active-wins under preprocessor conditionals
        assert Arrays.equals(DrawTargets.read("terrain",
                "#define BLOCK_REFLECT_QUALITY 3\n#define RP_MODE 1\n/* DRAWBUFFERS:06 */\n"
                + "#if BLOCK_REFLECT_QUALITY >= 2 && RP_MODE != 0\n/* DRAWBUFFERS:064 */\n#endif\n"),
                new int[] {0, 6, 4});
        assert Arrays.equals(DrawTargets.read("ent", "/* RENDERTARGETS: 0,3,6,4,13 */\n"),
                new int[] {0, 3, 6, 4, 13});
        // ShadowSettings active branch resolution
        ShadowSettings branched = ShadowSettings.read(Arrays.asList(
                "#define SHADOW_QUALITY 2\n#if SHADOW_QUALITY >= 3\nconst int shadowMapResolution = 4096;\n"
                + "#else\nconst int shadowMapResolution = 2048;\n#endif\nconst bool shadowHardwareFiltering = true;\n"));
        assert branched.resolution == 2048 && branched.hardwareFiltering;
        // at_tangent synthesis
        String synth = ShaderPreprocessor.synthesizeTangent("#version 130\nattribute vec4 at_tangent;\nvoid main(){ vec3 t = at_tangent.xyz; }\n");
        assert !synth.contains("attribute vec4 at_tangent") && synth.contains("korisComputeTangent()");
        System.out.println("Pack folder, ZIP, includes, traversal and unsupported stage checks passed");
    }
}

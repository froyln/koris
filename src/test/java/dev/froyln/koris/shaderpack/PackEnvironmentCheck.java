package dev.froyln.koris.shaderpack;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

public final class PackEnvironmentCheck {
    public static void run(Path root) throws Exception {
        PackEnvironment low = PackEnvironment.offline(300, 130);
        PackEnvironment high = PackEnvironment.offline(430, 430);
        assert low.defines.get("MC_GL_VERSION").equals("300");
        assert low.defines.get("MC_GLSL_VERSION").equals("130");
        assert PackEnvironment.parseVersion("3.0 Mesa") == 300;
        assert PackEnvironment.parseVersion("1.30 NVIDIA") == 130;
        assert PackEnvironment.parseVersion("4.6.0 NVIDIA") == 460;
        assert PackEnvironment.parseVersion(null) == 0;
        assert PackEnvironment.parseVersion("0.0") == 0;
        assert PackEnvironment.parseVersion("invalid") == 0;
        assert ShaderPreprocessor.defaultSystemDefines().get("MC_GLSL_VERSION").equals("0");
        try {
            low.defines.put("MC_GL_VERSION", "460");
            throw new AssertionError("Mutable environment");
        } catch (UnsupportedOperationException expected) {
            assert low.glVersion == 300;
        }
        Path shaders = Files.createDirectories(root.resolve("environment/shaders"));
        write(shaders, "final.vsh", "#version 130\nvoid main() {}\n");
        write(shaders, "final.fsh", "#version 130\n#define MC_GL_VERSION 460\n#define MC_GLSL_VERSION 460\n#define IRIS_FEATURE_CUSTOM_IMAGES\nvoid main() {}\n");
        write(shaders, "shaders.properties", "#if MC_GL_VERSION > 300 || MC_GLSL_VERSION > 130\nimage.test=unsupported\n#endif\n"
                + "#ifdef IRIS_FEATURE_CUSTOM_IMAGES\nbufferObject.0=1024\n#endif\niris.features.optional=custom_images COMPUTE_SHADERS unknown\n");
        FinalPack pack = FinalPack.read(root, "environment", low);
        assert pack.environment == low;
        String injected = ShaderPreprocessor.injectSystemDefines(pack.fragment, pack.environment.defines);
        assert injected.contains("#define MC_GL_VERSION 300");
        assert injected.contains("#define MC_GLSL_VERSION 130");
        assert !injected.contains("MC_GL_VERSION 460");
        assert !injected.contains("#define IRIS_FEATURE_CUSTOM_IMAGES");
        assert !pack.diagnostics.properties().containsKey("image.test");
        assert !pack.environment.defines.containsKey("IRIS_FEATURE_CUSTOM_IMAGES");
        assert pack.diagnostics.features().get("optional:CUSTOM_IMAGES").equals("GPU capability unavailable");
        assert pack.diagnostics.features().get("optional:UNKNOWN").equals("unknown feature");
        try {
            FinalPack.read(root, "environment", high);
            throw new AssertionError("Accepted invalid image.test declaration");
        } catch (IOException expected) {
            assert expected.getMessage().contains("image.test") : expected;
        }
        write(shaders, "shaders.properties", "#if MC_GL_VERSION >= 430\nbufferObject.0=1024\n#endif\n");
        FinalPack.read(root, "environment", low);
        FinalPack highSsbo = FinalPack.read(root, "environment", high);
        java.util.Map<String, Integer> limits = new java.util.HashMap<>();
        limits.put("imageUnits", 1);
        limits.put("storageBindings", 2);
        PackEnvironment limited = new PackEnvironment(430, 430, null, 0, false,
                java.util.Collections.emptySet(), limits);
        write(shaders, "shaders.properties", "bufferObject.2=16\n");
        reject(root, limited, "bufferObject.2 exceeds GL_MAX_SHADER_STORAGE_BUFFER_BINDINGS=2");
        write(shaders, "shaders.properties", "image.first=none RGBA RGBA8 UNSIGNED_BYTE true false 1 1\n"
                + "image.second=none RGBA RGBA8 UNSIGNED_BYTE true false 1 1\n");
        reject(root, limited, "exceeds GL_MAX_IMAGE_UNITS=1");
        assert highSsbo.ssboSpecs.containsKey(0);
        for (String feature : new String[] {"compute_shaders", "ssbo"}) {
            write(shaders, "shaders.properties", "iris.features.required=" + feature + "\n");
            FinalPack ok = FinalPack.read(root, "environment", high);
            String canonical = feature.toUpperCase(java.util.Locale.ROOT);
            assert ok.diagnostics.features().get("required:" + canonical).equals("usable");
            PackDiagnostics.Rejection failure = reject(root, low, "Unsupported required shader feature: " + canonical);
            assert failure.getMessage().contains("shaders.properties; requires OpenGL");
            assert failure.getMessage().contains("detected GL=300, GLSL=130");
            write(shaders, "shaders.properties", "iris.features.optional=" + feature + "\n");
            FinalPack fallback = FinalPack.read(root, "environment", low);
            assert fallback.diagnostics.features().get("optional:" + canonical).equals("GPU capability unavailable");
            assert !fallback.diagnostics.enabledFeatureDefines().contains("IRIS_FEATURE_" + canonical);
            assert FinalPack.read(root, "environment", high).diagnostics.enabledFeatureDefines()
                    .contains("IRIS_FEATURE_" + canonical);
        }
        for (String spelling : new String[] {"TESSELATION_SHADERS", "TESSELLATION_SHADERS"}) {
            write(shaders, "shaders.properties", "iris.features.required=" + spelling + "\n");
            reject(root, high, "TESSELLATION_SHADERS (implementation unavailable");
            write(shaders, "shaders.properties", "iris.features.optional=" + spelling + "\n");
            FinalPack fallback = FinalPack.read(root, "environment", high);
            assert !fallback.diagnostics.enabledFeatureDefines().contains("IRIS_FEATURE_TESSELLATION_SHADERS");
        }
        write(shaders, "shaders.properties", "iris.features.required=unknown\n");
        PackDiagnostics.Rejection unknownFailure = reject(root, high, "Unsupported required shader feature: UNKNOWN");
        assert unknownFailure.diagnostics.features().size() == 1;
        write(shaders, "shaders.properties", "iris.features.optional=COMPUTE_SHADERS\n");
        pack = FinalPack.read(root, "environment", high);
        assert pack.diagnostics.features().get("optional:COMPUTE_SHADERS").equals("usable");
        assert pack.diagnostics.enabledFeatureDefines().contains("IRIS_FEATURE_COMPUTE_SHADERS");
        for (String property : new String[] {"shadowEntities=true", "shadowPlayer=true", "shadowBlockEntities=true", "particles.ordering=mixed"}) {
            write(shaders, "shaders.properties", property + "\n");
            pack = FinalPack.read(root, "environment", low);
            assert pack.diagnostics.properties().get(property.split("=")[0]).startsWith("implemented");
        }
        write(shaders, "shaders.properties", "shadowEntities=false\nshadowPlayer=false\nshadowBlockEntities=false\nscreen=TEST\n");
        pack = FinalPack.read(root, "environment", low);
        assert pack.diagnostics.properties().get("screen").startsWith("implemented (options/profiles)");
        assert pack.diagnostics.properties().get("shadowEntities").startsWith("implemented");
        write(shaders, "shadowcomp.csh", "#version 430\nlayout(local_size_x=1) in; void main() {}\n");
        write(shaders, "shaders.properties", "#if MC_GLSL_VERSION < 430\nprogram.shadowcomp.enabled=false\n#endif\n");
        pack = FinalPack.read(root, "environment", low);
        assert pack.diagnostics.sources().get("shadowcomp.csh").startsWith("disabled");
        pack = FinalPack.read(root, "environment", high);
        assert pack.diagnostics.sources().get("shadowcomp.csh").equals("active (compute)");
        assert !pack.programSet.compute(ProgramArrayId.SHADOWCOMP).isEmpty();
        write(shaders, "shaders.properties", "program.shadowcomp.enabled=true\n");
        reject(root, low, "requires COMPUTE_SHADERS");
        for (String expression : new String[] {"$", "1 +", "(1", "1 trailing", "0.4 > 0.1", "1 / 0"}) {
            write(shaders, "shaders.properties", "#if " + expression
                    + "\nprogram.shadowcomp.enabled=true\n#else\nprogram.shadowcomp.enabled=false\n#endif\n");
            reject(root, low, "Unsupported shader conditional expression:");
        }
        write(shaders, "shadowcomp.csh", "#include \"missing-disabled.glsl\"\n");
        write(shaders, "shaders.properties", "program.shadowcomp.enabled=false\n");
        FinalPack.read(root, "environment", high);
        Files.delete(shaders.resolve("shadowcomp.csh"));
        write(shaders, "gbuffers_entities_translucent.vsh", "void main() { gl_Position = ftransform(); }\n");
        write(shaders, "gbuffers_entities_translucent.fsh", "void main() { gl_FragData[0] = vec4(1.0); }\n");
        write(shaders, "shaders.properties", "");
        FinalPack.read(root, "environment", low);
        Files.delete(shaders.resolve("gbuffers_entities_translucent.vsh"));
        Files.delete(shaders.resolve("gbuffers_entities_translucent.fsh"));
        write(shaders, "gbuffers_unknown_stage.fsh", "void main() {}\n");
        FinalPack.read(root, "environment", low);
        Files.delete(shaders.resolve("gbuffers_unknown_stage.fsh"));
        Path selection = root.resolve("selection.txt");
        PackSelection.write(selection, "working.zip");
        write(shaders, "shaders.properties", "iris.features.required=CUSTOM_IMAGES\n");
        try {
            FinalPack.read(root, "environment", low);
            PackSelection.write(selection, "environment");
            throw new AssertionError("Accepted unsupported candidate");
        } catch (IOException expected) {
            assert PackSelection.read(selection).equals("working.zip");
        }

        // M0-1: per-source GLSL __VERSION__ semantics, fail-closed unresolved macros, and proven-disabled compute.
        PackEnvironment gl460 = PackEnvironment.offline(460, 460);
        write(shaders, "final.fsh", "#version 120\nvoid main() {}\n");
        write(shaders, "composite.csh", "#version 430\n#if __VERSION__ >= 430\n#define RUN_COMPUTE\n#endif\nvoid main() {}\n");
        write(shaders, "shaders.properties", "program.composite.enabled=RUN_COMPUTE\n");
        pack = FinalPack.read(root, "environment", gl460);
        assert pack.diagnostics.sources().get("composite.csh").equals("active (compute)");
        reject(root, low, "requires COMPUTE_SHADERS");
        write(shaders, "composite.csh", "/* compute */ #version 430\n#if __VERSION__ >= 430\n#define RUN_COMPUTE\n#endif\nvoid main() {}\n");
        pack = FinalPack.read(root, "environment", gl460);
        assert pack.diagnostics.sources().get("composite.csh").equals("active (compute)");
        reject(root, low, "requires COMPUTE_SHADERS");
        write(shaders, "composite.csh", "#version 330\n#if __VERSION__ >= 430\n#define RUN_COMPUTE\n#endif\nvoid main() {}\n");
        pack = FinalPack.read(root, "environment", gl460);
        assert pack.diagnostics.sources().get("composite.csh").startsWith("disabled");
        write(shaders, "composite.csh", "#version 430\n#if __VERSION__ < 430\n#define RUN_COMPUTE\n#endif\nvoid main() {}\n");
        pack = FinalPack.read(root, "environment", gl460);
        assert pack.diagnostics.sources().get("composite.csh").startsWith("disabled");
        write(shaders, "composite.csh", "#version 430\n#if GL_ARB_compute_shader\n#define RUN_COMPUTE\n#endif\nvoid main() {}\n");
        reject(root, gl460, "Unresolved GLSL predefined macro");
        write(shaders, "composite.csh", "#version 430\n#if __LINE__ > 0\n#define RUN_COMPUTE\n#endif\nvoid main() {}\n");
        reject(root, gl460, "Unresolved GLSL predefined macro");
        write(shaders, "final.fsh", "#version 430\nvoid main() {}\n");
        write(shaders, "composite.csh", "#version 120\n#if __VERSION__ >= 430\n#define RUN_COMPUTE\n#endif\nvoid main() {}\n");
        pack = FinalPack.read(root, "environment", gl460);
        assert pack.diagnostics.sources().get("composite.csh").startsWith("disabled");
        Files.delete(shaders.resolve("composite.csh"));
        write(shaders, "shaders.properties", "#if __VERSION__ >= 430\nimage.test=unsupported\n#endif\n");
        reject(root, gl460, "Unresolved GLSL predefined macro");

        // M0-2: comment-aware reserved directive recognition across CPU preprocessing and GLSL injection.
        write(shaders, "final.fsh", "#version 120\n/* pack option */ #undef MC_GL_VERSION\n"
                + "#if MC_GL_VERSION >= 460\n#define EXPECT_IMAGES\n#endif\nvoid main() {}\n");
        write(shaders, "shaders.properties", "#ifdef EXPECT_IMAGES\niris.features.required=UNKNOWN\n#endif\n");
        try {
            FinalPack.read(root, "environment", gl460);
            PackSelection.write(selection, "environment");
            throw new AssertionError("Accepted comment-undef bypass");
        } catch (PackDiagnostics.Rejection failure) {
            assert failure.getMessage().contains("Unsupported required shader feature: UNKNOWN") : failure;
            assert PackSelection.read(selection).equals("working.zip");
        }
        pack = FinalPack.read(root, "environment", low);
        String injectedCommentUndef = ShaderPreprocessor.injectSystemDefines(pack.fragment, pack.environment.defines);
        assert !injectedCommentUndef.contains("#undef MC_GL_VERSION") : injectedCommentUndef;
        write(shaders, "final.fsh", "#version 120\n"
                + "/* pack option */ #define IRIS_FEATURE_CUSTOM_IMAGES\n"
                + "/* pack option */ #undef IRIS_FEATURE_COMPUTE_SHADERS\n"
                + "/* multi\nline */ #undef MC_GL_VERSION\n"
                + "#undef /* inline */ MC_GLSL_VERSION\n"
                + "void main() {}\n");
        write(shaders, "shaders.properties", "/* pack option */ #undef MC_GL_VERSION\n"
                + "/* pack option */ #define IRIS_FEATURE_CUSTOM_IMAGES\n"
                + "#ifdef IRIS_FEATURE_CUSTOM_IMAGES\nbufferObject.0=1024\n#endif\n"
                + "#if MC_GL_VERSION >= 460\niris.features.required=UNKNOWN\n#endif\n");
        reject(root, gl460, "Unsupported required shader feature: UNKNOWN");
        pack = FinalPack.read(root, "environment", low);
        assert !pack.environment.defines.containsKey("IRIS_FEATURE_CUSTOM_IMAGES");
        String injectedCommentFeatures = ShaderPreprocessor.injectSystemDefines(pack.fragment, pack.environment.defines);
        assert !injectedCommentFeatures.contains("IRIS_FEATURE_CUSTOM_IMAGES") : injectedCommentFeatures;
        assert !injectedCommentFeatures.contains("IRIS_FEATURE_COMPUTE_SHADERS") : injectedCommentFeatures;
        assert !injectedCommentFeatures.contains("#undef") : injectedCommentFeatures;
        assert injectedCommentFeatures.contains("/* multi\n*/") : injectedCommentFeatures;

        System.out.println("Pack environment, truthful feature negotiation, unsupported behavior and selection checks passed");
    }

    private static PackDiagnostics.Rejection reject(Path root, PackEnvironment environment, String category) throws Exception {
        try {
            FinalPack.read(root, "environment", environment);
            throw new AssertionError("Accepted " + category);
        } catch (PackDiagnostics.Rejection failure) {
            assert failure.getMessage().contains(category) : failure;
            return failure;
        }
    }

    private static void write(Path root, String path, String text) throws IOException {
        Files.write(root.resolve(path), text.getBytes(StandardCharsets.UTF_8));
    }
}

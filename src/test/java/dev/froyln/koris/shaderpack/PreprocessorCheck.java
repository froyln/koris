package dev.froyln.koris.shaderpack;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class PreprocessorCheck {
    private PreprocessorCheck() {
    }

    public static void run(Path root) throws Exception {
        checkNegotiatedInclude(root);
        checkBomCrlfCommentsAndIncludes(root);
        checkSymlinkEscapeAndHostileZip(root);
        checkInactiveInvalidSyntax();
        checkMacrosChainingFunctionRecursionAndLimits();
        checkExtensionHoistingActiveVsInactive(root);
        checkLineContinuations();
        checkOperatorPrecedenceNegativeModuloShortCircuit();
        checkIdentifierShadowingTransforms();
        checkNestedIncludeSourceMapAndErrorFormatting(root);
        checkMultilineCommentBeforeVersionAndExtension();
        checkConditionalNestingLimits(root);
        checkMultilineCommentBeforeInclude(root);
        System.out.println("M1 preprocessor, source map, include containment and transform checks passed");
    }

    private static void checkNegotiatedInclude(Path root) throws Exception {
        Path pack = Files.createDirectories(root.resolve("feature-include/shaders/world-1"));
        Files.write(pack.resolve("final.vsh"), "void main() {}\n".getBytes(StandardCharsets.UTF_8));
        Files.write(pack.resolve("final.fsh"), "#version 130\n#include \"/choose.glsl\"\n".getBytes(StandardCharsets.UTF_8));
        Files.write(pack.getParent().resolve("choose.glsl"), ("#ifdef IRIS_FEATURE_COMPUTE_SHADERS\n"
                + "int computePath;\n#else\nint fallbackPath;\n#endif\n").getBytes(StandardCharsets.UTF_8));
        for (String kind : new String[]{"required", "optional"}) {
            Files.write(pack.getParent().resolve("shaders.properties"),
                    ("iris.features." + kind + "=COMPUTE_SHADERS\n").getBytes(StandardCharsets.UTF_8));
            for (int gl : new int[]{300, 460}) {
                PackEnvironment env = PackEnvironment.offline(gl, gl, -1);
                boolean reject = gl == 300 && kind.equals("required");
                try {
                    FinalPack loaded = FinalPack.read(root, "feature-include", env);
                    assert !reject;
                    Map<String, String> defines = new LinkedHashMap<>(env.defines);
                    for (String feature : loaded.diagnostics.enabledFeatureDefines()) defines.put(feature, "");
                    String code = ShaderPreprocessor.preprocessGlsl(loaded.fragment, defines);
                    assert code.contains("computePath") == (gl == 460) : code;
                    assert code.contains("fallbackPath") == (gl == 300) : code;
                } catch (PackDiagnostics.Rejection failure) {
                    assert reject && failure.getMessage().contains("requires OpenGL 4.3") : failure;
                }
            }
        }
    }

    private static void checkBomCrlfCommentsAndIncludes(Path root) throws Exception {
        Path pack = Files.createDirectories(root.resolve("m1-parity/shaders/lib/nested")).getParent().getParent();
        String vsh = "\uFEFF#version 120\r\n#include \"lib/a.glsl\" // trailing comment\r\n";
        String fsh = "\uFEFF#version 120\r\n/* #include \"lib/nonexistent.glsl\" */\r\n"
                + "// #include \"lib/nonexistent2.glsl\"\r\n"
                + "#include \"/lib/a.glsl\" /* inline trailing */\r\n";
        String libA = "\uFEFF// comment line\r\n#include \"nested/b.glsl\"\r\n";
        String libB = "void main() {}\r\n";
        Files.write(pack.resolve("final.vsh"), vsh.getBytes(StandardCharsets.UTF_8));
        Files.write(pack.resolve("final.fsh"), fsh.getBytes(StandardCharsets.UTF_8));
        Files.write(pack.resolve("lib/a.glsl"), libA.getBytes(StandardCharsets.UTF_8));
        Files.write(pack.resolve("lib/nested/b.glsl"), libB.getBytes(StandardCharsets.UTF_8));

        Path zipPath = root.resolve("m1-parity.zip");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(zipPath))) {
            for (String rel : new String[] {"final.vsh", "final.fsh", "lib/a.glsl", "lib/nested/b.glsl"}) {
                zip.putNextEntry(new ZipEntry("shaders/" + rel));
                Files.copy(pack.resolve(rel), zip);
                zip.closeEntry();
            }
        }

        PackEnvironment env = PackEnvironment.offline(460, 460);
        FinalPack fromFolder = FinalPack.read(root, "m1-parity", env);
        FinalPack fromZip = FinalPack.read(root, "m1-parity.zip", env);
        assert fromFolder.vertex.equals(fromZip.vertex) : "Folder/ZIP vertex mismatch";
        assert fromFolder.fragment.equals(fromZip.fragment) : "Folder/ZIP fragment mismatch";
        assert !fromFolder.vertex.contains("\r") && !fromFolder.vertex.contains("\uFEFF");
        assert fromFolder.diagnostics.cacheHits >= 2 : "Expected include cache hits, got " + fromFolder.diagnostics.cacheHits;
        assert fromFolder.diagnostics.cacheHitRate() > 0.0;

        // Verify source map parity between folder and ZIP for nested include line.
        SourceMap folderMap = fromFolder.sourceMap("final.fsh");
        SourceMap zipMap = fromZip.sourceMap("final.fsh");
        assert folderMap != null && zipMap != null;
        assert folderMap.lineCount() == zipMap.lineCount();
        for (int line = 1; line <= folderMap.lineCount(); line++) {
            assert folderMap.resolve(line).equals(zipMap.resolve(line)) : "Map mismatch at line " + line;
        }
        // Line 1=#version 120 (final.fsh:1), 2=block comment (final.fsh:2), 3=line comment (final.fsh:3),
        // 4=// comment line (lib/a.glsl:1), 5=void main() {} (lib/nested/b.glsl:1)
        assert folderMap.resolve(5).equals(new SourceMap.Origin("lib/nested/b.glsl", 1)) : folderMap.resolve(5);

        // Include cycle diagnostic includes includer path:line and chain.
        Files.write(pack.resolve("lib/nested/b.glsl"), "#include \"/lib/a.glsl\"\n".getBytes(StandardCharsets.UTF_8));
        try {
            FinalPack.read(root, "m1-parity", env);
            throw new AssertionError("Accepted include cycle");
        } catch (IOException expected) {
            assert expected.getMessage().contains("lib/nested/b.glsl:1: include cycle:") : expected.getMessage();
            assert expected.getMessage().contains("lib/a.glsl -> lib/nested/b.glsl -> lib/a.glsl") : expected.getMessage();
        }

        // Missing include names includer path:line and missing file.
        Files.write(pack.resolve("lib/nested/b.glsl"), "#include \"missing_leaf.glsl\"\n".getBytes(StandardCharsets.UTF_8));
        try {
            FinalPack.read(root, "m1-parity", env);
            throw new AssertionError("Accepted missing include");
        } catch (IOException expected) {
            assert expected.getMessage().contains("lib/nested/b.glsl:1:") : expected.getMessage();
            assert expected.getMessage().contains("missing_leaf.glsl") : expected.getMessage();
        }
    }

    private static void checkSymlinkEscapeAndHostileZip(Path root) throws Exception {
        Path outside = root.resolve("outside-secret.glsl");
        Files.write(outside, "void secret() {}\n".getBytes(StandardCharsets.UTF_8));
        Path outsideDir = Files.createDirectories(root.resolve("outside-dir"));
        Files.write(outsideDir.resolve("leak.glsl"), "void leak() {}\n".getBytes(StandardCharsets.UTF_8));

        Path pack = Files.createDirectories(root.resolve("m1-symlink/shaders"));
        Files.write(pack.resolve("final.vsh"), "#version 120\nvoid main() {}\n".getBytes(StandardCharsets.UTF_8));
        Files.write(pack.resolve("final.fsh"), "#version 120\n#include \"escape.glsl\"\nvoid main() {}\n".getBytes(StandardCharsets.UTF_8));
        Files.createSymbolicLink(pack.resolve("escape.glsl"), outside);
        try {
            FinalPack.read(root, "m1-symlink");
            throw new AssertionError("Accepted symlink file escape");
        } catch (IOException expected) {
            assert expected.getMessage().contains("escapes shaders") : expected.getMessage();
        }
        Files.delete(pack.resolve("escape.glsl"));

        Files.createSymbolicLink(pack.resolve("extdir"), outsideDir);
        Files.write(pack.resolve("final.fsh"), "#version 120\n#include \"extdir/leak.glsl\"\nvoid main() {}\n".getBytes(StandardCharsets.UTF_8));
        try {
            FinalPack.read(root, "m1-symlink");
            throw new AssertionError("Accepted symlink directory escape");
        } catch (IOException expected) {
            assert expected.getMessage().contains("escapes shaders") : expected.getMessage();
        }
        Files.delete(pack.resolve("extdir"));

        // Hostile ZIP with path traversal entry.
        Path badZip = root.resolve("m1-hostile.zip");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(badZip))) {
            zip.putNextEntry(new ZipEntry("shaders/../evil.fsh"));
            zip.write("void main() {}\n".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        try {
            FinalPack.read(root, "m1-hostile.zip");
            throw new AssertionError("Accepted hostile ZIP traversal");
        } catch (IOException expected) {
            assert expected.getMessage().contains("escapes shaders") : expected.getMessage();
        }
    }

    private static void checkInactiveInvalidSyntax() {
        Map<String, String> env = ShaderPreprocessor.systemDefines(460, 460, "NVIDIA");
        String src = "#version 120\n"
                + "#if 0\n"
                + "#if $$$ invalid syntax (((\n"
                + "#elif @@@ also invalid\n"
                + "#define 123bad\n"
                + "#else\n"
                + "#endif\n"
                + "#define NEVER_DEFINED 99\n"
                + "#endif\n"
                + "#define ACTIVE_OK 42\n";
        Map<String, String> defs = ShaderPreprocessor.collectCandidateDefines(src, env);
        assert !defs.containsKey("NEVER_DEFINED");
        assert "42".equals(defs.get("ACTIVE_OK"));
    }

    private static void checkMacrosChainingFunctionRecursionAndLimits() {
        Map<String, String> env = ShaderPreprocessor.systemDefines(460, 460, "NVIDIA");
        String src = "#version 120\n"
                + "#define BASE 3\n"
                + "#define CHAINED (BASE + 4)\n"
                + "#define ZERO_ARG() 10\n"
                + "#define ADD(a, b) ((a) + (b))\n"
                + "#define DOUBLE(x) ADD(x, x)\n"
                + "#define OBJ_PAREN (5 + 6)\n"
                + "#define PASTE(a, b) a ## b\n"
                + "#define JOINED_VAL 77\n"
                + "#if DOUBLE(CHAINED) == 14 && ZERO_ARG() == 10 && OBJ_PAREN == 11 && PASTE(JOINED_, VAL) == 77\n"
                + "#define ALL_MACROS_OK 1\n"
                + "#endif\n"
                + "const char* s = \"BASE DOUBLE(1) ADD(1,2)\"; // BASE inside comment\n"
                + "int v = DOUBLE(BASE);\n";
        Map<String, String> defs = ShaderPreprocessor.collectCandidateDefines(src, env);
        assert "1".equals(defs.get("ALL_MACROS_OK")) : defs;

        String expanded = ShaderPreprocessor.preprocessGlsl(src, env, true);
        assert expanded.contains("\"BASE DOUBLE(1) ADD(1,2)\"") : "Macro expanded inside string: " + expanded;
        assert expanded.contains("// BASE inside comment") : "Macro expanded inside comment: " + expanded;
        assert expanded.contains("int v = ((3) + (3));") : "Function macro not expanded: " + expanded;

        // Direct and mutual recursion blue-paint guard terminates deterministically.
        String recursive = "#version 120\n"
                + "#define SELF SELF + 1\n"
                + "#define PING PONG\n"
                + "#define PONG PING\n"
                + "int a = SELF;\n"
                + "int b = PING;\n";
        String recExpanded = ShaderPreprocessor.preprocessGlsl(recursive, env, true);
        assert recExpanded.contains("int a = SELF + 1;") : recExpanded;
        assert recExpanded.contains("int b = PING;") : recExpanded;

        // Exponential macro bomb hits deterministic expansion output/depth limit.
        StringBuilder bomb = new StringBuilder("#version 120\n#define M0 1 + 1\n");
        for (int i = 1; i <= 20; i++) {
            bomb.append("#define M").append(i).append(" (M").append(i - 1).append(" + M").append(i - 1).append(")\n");
        }
        bomb.append("#if M20 > 0\n#define BOOM 1\n#endif\n");
        try {
            ShaderPreprocessor.collectCandidateDefines(bomb.toString(), env);
            throw new AssertionError("Accepted unbounded exponential macro expansion");
        } catch (IllegalArgumentException expected) {
            assert expected.getMessage().contains("Macro expansion limit exceeded") : expected.getMessage();
        }
    }

    private static void checkExtensionHoistingActiveVsInactive(Path root) throws Exception {
        Path pack = Files.createDirectories(root.resolve("m1-ext/shaders/lib")).getParent();
        Files.write(pack.resolve("final.vsh"), "#version 120\nvoid main() {}\n".getBytes(StandardCharsets.UTF_8));
        Files.write(pack.resolve("lib/active_ext.glsl"),
                ("#extension GL_ARB_shader_texture_lod : enable\nvec4 sampleLod(sampler2D t, vec2 uv) { return texture2D(t, uv); }\n")
                        .getBytes(StandardCharsets.UTF_8));
        Files.write(pack.resolve("lib/inactive_ext.glsl"),
                ("#extension GL_ARB_gpu_shader5 : require\nfloat unusedFn() { return 0.0; }\n")
                        .getBytes(StandardCharsets.UTF_8));
        Files.write(pack.resolve("final.fsh"),
                ("#version 120\n"
                        + "uniform sampler2D colortex0;\n"
                        + "#include \"lib/active_ext.glsl\"\n"
                        + "#if 0\n"
                        + "#include \"lib/inactive_ext.glsl\"\n"
                        + "#endif\n"
                        + "void main() { gl_FragColor = sampleLod(colortex0, vec2(0.5)); }\n")
                        .getBytes(StandardCharsets.UTF_8));

        PackEnvironment env = PackEnvironment.offline(460, 460);
        FinalPack loaded = FinalPack.read(root, "m1-ext", env);
        SourceMap.MappedSource prepared = ShaderPreprocessor.prepareGlsl(
                new SourceMap.MappedSource(loaded.fragment, loaded.sourceMap("final.fsh")), env.defines);

        String[] lines = prepared.source.split("\n", -1);
        assert lines[0].trim().equals("#version 120") : "Line 1 must be #version: " + lines[0];
        assert lines[1].trim().equals("#extension GL_ARB_shader_texture_lod : enable") : "Line 2 must hoist active extension: " + lines[1];
        assert prepared.sourceMap.resolve(1).equals(new SourceMap.Origin("final.fsh", 1)) : prepared.sourceMap.resolve(1);
        assert prepared.sourceMap.resolve(2).equals(new SourceMap.Origin("lib/active_ext.glsl", 1)) : prepared.sourceMap.resolve(2);

        // Active extension must not be duplicated later, and inactive extension must NOT be hoisted to top header!
        int firstNonDirective = -1;
        for (int i = 0; i < lines.length; i++) {
            String t = lines[i].trim();
            if (!t.isEmpty() && !t.startsWith("#")) {
                firstNonDirective = i;
                break;
            }
        }
        assert firstNonDirective > 2;
        for (int i = 0; i < firstNonDirective; i++) {
            assert !lines[i].contains("GL_ARB_gpu_shader5") : "Inactive extension was hoisted: " + lines[i];
        }
        int activeExtCount = 0;
        for (String line : lines) {
            if (line.contains("GL_ARB_shader_texture_lod")) activeExtCount++;
        }
        assert activeExtCount == 1 : "Active extension should appear once, found " + activeExtCount;

        // Also check preprocessGlsl drops inactive extension and hoists active extension right after #version.
        String preprocessed = ShaderPreprocessor.preprocessGlsl(loaded.fragment, env.defines);
        assert preprocessed.startsWith("#version 120\n#extension GL_ARB_shader_texture_lod : enable\n") : preprocessed;
        assert !preprocessed.contains("GL_ARB_gpu_shader5") : preprocessed;
    }

    private static void checkLineContinuations() {
        Map<String, String> env = ShaderPreprocessor.systemDefines(460, 460, "NVIDIA");
        String src = "#version 120\n"
                + "#define MULTI_SUM(a, b) \\\n"
                + "    ((a) + \\\n"
                + "     (b))\n"
                + "#if MULTI_SUM(10, \\\n"
                + "    20) == 30\n"
                + "#define CONT_OK 1\n"
                + "#endif\n";
        Map<String, String> defs = ShaderPreprocessor.collectCandidateDefines(src, env);
        assert "1".equals(defs.get("CONT_OK")) : defs;
    }

    private static void checkOperatorPrecedenceNegativeModuloShortCircuit() {
        Map<String, String> empty = Collections.emptyMap();
        assert ShaderPreprocessor.evalStrictCondition("1 + 2 * 3 == 7", empty);
        assert ShaderPreprocessor.evalStrictCondition("(1 + 2) * 3 == 9", empty);
        assert ShaderPreprocessor.evalStrictCondition("10 - 3 - 2 == 5", empty);
        assert ShaderPreprocessor.evalStrictCondition("-7 % 3 == -1", empty);
        assert ShaderPreprocessor.evalStrictCondition("-5 + 2 == -3", empty);
        assert ShaderPreprocessor.evalStrictCondition("1 << 3 == 8 && 16 >> 2 == 4", empty);
        assert ShaderPreprocessor.evalStrictCondition("(6 ^ 3) == 5 && (6 | 1) == 7 && (6 & 3) == 2 && (~0 == -1)", empty);
        assert ShaderPreprocessor.evalStrictCondition("0 ? (1 / 0) : 42 == 42", empty);
        assert ShaderPreprocessor.evalStrictCondition("1 ? 7 : (1 / 0) == 7", empty);
        assert !ShaderPreprocessor.evalStrictCondition("0 && (1 / 0)", empty);
        assert ShaderPreprocessor.evalStrictCondition("1 || (1 / 0)", empty);
        assert ShaderPreprocessor.evalStrictCondition("0 || 1 && 1", empty);
        assert !ShaderPreprocessor.evalStrictCondition("0 && 1 || 0", empty);
        try {
            ShaderPreprocessor.evalStrictCondition("1 && (1 / 0)", empty);
            throw new AssertionError("Accepted evaluated divide-by-zero");
        } catch (IllegalArgumentException expected) {
            assert expected.getMessage().contains("Zero conditional divisor") : expected.getMessage();
        }
        try {
            ShaderPreprocessor.evalStrictCondition("1 && (5 % 0)", empty);
            throw new AssertionError("Accepted evaluated modulo-by-zero");
        } catch (IllegalArgumentException expected) {
            assert expected.getMessage().contains("Zero conditional divisor") : expected.getMessage();
        }
    }

    private static void checkIdentifierShadowingTransforms() {
        String vert = "#version 120\n"
                + "// attribute vec4 at_tangent; comment should stay\n"
                + "attribute vec4 at_tangent;\n"
                + "struct S { vec4 at_tangent; };\n"
                + "float helperParam(vec4 at_tangent) { return at_tangent.x; }\n"
                + "float helperLocal() { vec4 at_tangent = vec4(1.0); return at_tangent.y; }\n"
                + "void main() {\n"
                + "    S s;\n"
                + "    float a = s.at_tangent.x;\n"
                + "    vec3 t = at_tangent.xyz;\n"
                + "}\n";
        String synth = ShaderPreprocessor.synthesizeTangent(vert);
        assert synth.contains("// attribute vec4 at_tangent; comment should stay") : synth;
        assert synth.contains("struct S { vec4 at_tangent; };") : synth;
        assert synth.contains("float helperParam(vec4 at_tangent) { return at_tangent.x; }") : synth;
        assert synth.contains("float helperLocal() { vec4 at_tangent = vec4(1.0); return at_tangent.y; }") : synth;
        assert synth.contains("float a = s.at_tangent.x;") : synth;
        assert synth.contains("vec3 t = korisComputeTangent().xyz;") : synth;

        String shadowFrag = "#version 120\n"
                + "// uniform sampler2DShadow shadowcolor0;\n"
                + "uniform sampler2DShadow shadowcolor0;\n"
                + "vec4 shadowed(sampler2DShadow shadowcolor0, vec3 p) { return shadow2D(shadowcolor0, p); }\n"
                + "void main() { gl_FragColor = shadow2D(shadowcolor0, vec3(0.5)); }\n";
        String rewritten = ShaderPreprocessor.rewriteLegacyShadowColor(shadowFrag);
        assert rewritten.contains("// uniform sampler2DShadow shadowcolor0;") : rewritten;
        assert rewritten.contains("vec4 shadowed(sampler2DShadow shadowcolor0, vec3 p) { return shadow2D(shadowcolor0, p); }") : rewritten;
        assert rewritten.contains("gl_FragColor = korisReadShadowColor(shadowcolor0, vec3(0.5));") : rewritten;
    }

    private static void checkNestedIncludeSourceMapAndErrorFormatting(Path root) throws Exception {
        Path pack = Files.createDirectories(root.resolve("m1-sourcemap/shaders/lib/nested")).getParent().getParent();
        Files.write(pack.resolve("final.vsh"), "#version 120\nvoid main() {}\n".getBytes(StandardCharsets.UTF_8));
        Files.write(pack.resolve("lib/mid.glsl"),
                ("#extension GL_ARB_shader_texture_lod : enable\n"
                        + "float helperOk() { return 1.0; }\n"
                        + "#include \"nested/broken_leaf.glsl\"\n")
                        .getBytes(StandardCharsets.UTF_8));
        Files.write(pack.resolve("lib/nested/broken_leaf.glsl"),
                ("// line 1\n"
                        + "// line 2\n"
                        + "float brokenFn() {\n"
                        + "    return INVALID_SYMBOL_M1;\n"
                        + "}\n")
                        .getBytes(StandardCharsets.UTF_8));
        Files.write(pack.resolve("final.fsh"),
                ("#version 120\n"
                        + "#include \"lib/mid.glsl\"\n"
                        + "void main() { gl_FragColor = vec4(brokenFn()); }\n")
                        .getBytes(StandardCharsets.UTF_8));

        PackEnvironment env = PackEnvironment.offline(460, 460);
        FinalPack loaded = FinalPack.read(root, "m1-sourcemap", env);
        SourceMap.MappedSource prepared = ShaderPreprocessor.prepareGlsl(
                new SourceMap.MappedSource(loaded.fragment, loaded.sourceMap("final.fsh")), env.defines);

        String[] lines = prepared.source.split("\n", -1);
        int errorLine = -1;
        for (int i = 0; i < lines.length; i++) {
            if (lines[i].contains("INVALID_SYMBOL_M1")) {
                errorLine = i + 1;
                break;
            }
        }
        assert errorLine > 0 : "Could not locate injected error line";
        SourceMap.Origin resolved = prepared.sourceMap.resolve(errorLine);
        assert resolved.equals(new SourceMap.Origin("lib/nested/broken_leaf.glsl", 4)) : "Got " + resolved;

        String nvidiaFormatted = SourceMap.formatCompilerError(
                "final.fsh", "0(" + errorLine + ") : error C1503: undefined variable \"INVALID_SYMBOL_M1\"", prepared.sourceMap);
        assert nvidiaFormatted.startsWith("lib/nested/broken_leaf.glsl:4 (final.fsh):") : nvidiaFormatted;

        String mesaFormatted = SourceMap.formatCompilerError(
                "final.fsh", "0:" + errorLine + "(12): error: `INVALID_SYMBOL_M1' undeclared", prepared.sourceMap);
        assert mesaFormatted.startsWith("lib/nested/broken_leaf.glsl:4 (final.fsh):") : mesaFormatted;
    }

    private static void checkMultilineCommentBeforeVersionAndExtension() {
        Map<String, String> defs = ShaderPreprocessor.systemDefines(460, 460, "NVIDIA");

        String src = "/* multi\nline */ #version 120\nvoid main() { gl_FragColor = vec4(1.0); }\n";
        SourceMap.MappedSource prepared = ShaderPreprocessor.prepareGlsl(SourceMap.of("final.fsh", src), defs);
        String[] lines = prepared.source.split("\n", -1);
        assert lines[0].equals("#version 120") : "Hoisted version should exclude comment closure: " + lines[0];
        assert prepared.sourceMap.resolve(1).equals(new SourceMap.Origin("final.fsh", 2))
                : "Hoisted version origin: " + prepared.sourceMap.resolve(1);
        assert countOccurrences(prepared.source, "/*") == 1 && countOccurrences(prepared.source, "*/") == 1
                : "Unbalanced comment after #version hoist:\n" + prepared.source;
        assert prepared.source.contains("/* multi\n*/\nvoid main()") : prepared.source;

        String bothSides = "/* multi\nline */ #version 120 /* trailing\ncomment */\nvoid main() {}\n";
        SourceMap.MappedSource preparedBoth = ShaderPreprocessor.prepareGlsl(SourceMap.of("final.fsh", bothSides), defs);
        assert preparedBoth.source.startsWith("#version 120\n") : preparedBoth.source;
        assert countOccurrences(preparedBoth.source, "/*") == 1 && countOccurrences(preparedBoth.source, "*/") == 1
                : "Unbalanced comment when both sides span lines:\n" + preparedBoth.source;

        String extSrc = "#version 120\n/* multi\nline */ #extension GL_ARB_shader_texture_lod : enable\nvoid main() {}\n";
        SourceMap.MappedSource preparedExt = ShaderPreprocessor.prepareGlsl(SourceMap.of("final.fsh", extSrc), defs);
        String[] extLines = preparedExt.source.split("\n", -1);
        assert extLines[0].equals("#version 120") : extLines[0];
        assert extLines[1].equals("#extension GL_ARB_shader_texture_lod : enable") : extLines[1];
        assert preparedExt.sourceMap.resolve(2).equals(new SourceMap.Origin("final.fsh", 3))
                : preparedExt.sourceMap.resolve(2);
        assert countOccurrences(preparedExt.source, "/*") == 1 && countOccurrences(preparedExt.source, "*/") == 1
                : preparedExt.source;
    }

    private static void checkConditionalNestingLimits(Path root) throws Exception {
        Map<String, String> empty = Collections.emptyMap();
        assert !ShaderPreprocessor.evalStrictCondition("!!!!!!!!0", empty);
        assert ShaderPreprocessor.evalStrictCondition("!!!!!!!!!0", empty);
        assert ShaderPreprocessor.evalStrictCondition("-(-5) == 5 && ~0 == -1", empty);

        StringBuilder manyBang = new StringBuilder(30005);
        for (int i = 0; i < 30001; i++) {
            manyBang.append('!');
        }
        manyBang.append('0');
        String unaryOverflow = manyBang.toString();

        expectNestingLimit(() -> ShaderPreprocessor.evalStrictCondition(unaryOverflow, empty));
        expectNestingLimit(() -> ShaderPreprocessor.collectCandidateDefines("#if " + unaryOverflow + "\n#endif\n", empty));
        expectNestingLimit(() -> ShaderPreprocessor.preprocessProperties("#if " + unaryOverflow + "\n#endif\n", empty));
        expectNestingLimit(() -> ShaderPreprocessor.prepareGlsl(
                SourceMap.of("final.fsh", "#version 120\n#if " + unaryOverflow + "\n#endif\nvoid main() {}\n"), empty));

        StringBuilder manyParens = new StringBuilder(210);
        for (int i = 0; i < 100; i++) manyParens.append('(');
        manyParens.append('0');
        for (int i = 0; i < 100; i++) manyParens.append(')');
        expectNestingLimit(() -> ShaderPreprocessor.evalStrictCondition(manyParens.toString(), empty));

        StringBuilder manyTernary = new StringBuilder(700);
        for (int i = 0; i < 100; i++) manyTernary.append("1 ? ");
        manyTernary.append('1');
        for (int i = 0; i < 100; i++) manyTernary.append(" : 0");
        expectNestingLimit(() -> ShaderPreprocessor.evalStrictCondition(manyTernary.toString(), empty));

        Path pack = Files.createDirectories(root.resolve("m1-unary-overflow/shaders"));
        Files.write(pack.resolve("final.vsh"), "#version 120\nvoid main() {}\n".getBytes(StandardCharsets.UTF_8));
        Files.write(pack.resolve("final.fsh"),
                ("#version 120\n#if " + unaryOverflow + "\n#endif\nvoid main() {}\n").getBytes(StandardCharsets.UTF_8));
        try {
            FinalPack.read(root, "m1-unary-overflow", PackEnvironment.offline(460, 460));
            throw new AssertionError("Accepted pack with 30,001 unary ! in #if");
        } catch (IOException expected) {
            assert expected.getMessage().contains("nesting limit exceeded") : expected.getMessage();
        }
    }

    private static void expectNestingLimit(Runnable action) {
        try {
            action.run();
            throw new AssertionError("Accepted excessive conditional nesting");
        } catch (IllegalArgumentException expected) {
            assert expected.getMessage().contains("nesting limit exceeded") : expected.getMessage();
        }
    }

    private static void checkMultilineCommentBeforeInclude(Path root) throws Exception {
        Path pack = Files.createDirectories(root.resolve("m1-comment-include/shaders/lib")).getParent();
        Files.write(pack.resolve("final.vsh"), "#version 120\nvoid main() {}\n".getBytes(StandardCharsets.UTF_8));
        Files.write(pack.resolve("lib/part.glsl"),
                "float fromIncluded() { return 1.0; }\n".getBytes(StandardCharsets.UTF_8));
        Files.write(pack.resolve("final.fsh"),
                ("#version 120\n"
                        + "/* multi\n"
                        + "comment */ #include \"lib/part.glsl\"\n"
                        + "void main() { gl_FragColor = vec4(fromIncluded()); }\n")
                        .getBytes(StandardCharsets.UTF_8));

        FinalPack loaded = FinalPack.read(root, "m1-comment-include", PackEnvironment.offline(460, 460));
        assert loaded.fragment.contains("float fromIncluded()") : loaded.fragment;
        assert !loaded.fragment.contains("#include") : loaded.fragment;
        assert countOccurrences(loaded.fragment, "/*") == 1 && countOccurrences(loaded.fragment, "*/") == 1
                : loaded.fragment;
        SourceMap map = loaded.sourceMap("final.fsh");
        String[] lines = loaded.fragment.split("\n", -1);
        int includedLine = -1;
        for (int i = 0; i < lines.length; i++) {
            if (lines[i].contains("float fromIncluded()")) {
                includedLine = i + 1;
                break;
            }
        }
        assert includedLine > 0 : loaded.fragment;
        assert map.resolve(includedLine).equals(new SourceMap.Origin("lib/part.glsl", 1))
                : "Got " + map.resolve(includedLine);

        // Also check multiline comment closure before #include AND new multiline comment opening after #include.
        Path packBoth = Files.createDirectories(root.resolve("m1-comment-include-both/shaders/lib")).getParent();
        Files.write(packBoth.resolve("final.vsh"), "#version 120\nvoid main() {}\n".getBytes(StandardCharsets.UTF_8));
        Files.write(packBoth.resolve("lib/part.glsl"),
                "float fromIncluded() { return 1.0; }\n".getBytes(StandardCharsets.UTF_8));
        Files.write(packBoth.resolve("final.fsh"),
                ("#version 120\n"
                        + "/* open1\n"
                        + "close1 */ #include \"lib/part.glsl\" /* open2\n"
                        + "close2 */\n"
                        + "void main() { gl_FragColor = vec4(fromIncluded()); }\n")
                        .getBytes(StandardCharsets.UTF_8));
        FinalPack loadedBoth = FinalPack.read(root, "m1-comment-include-both", PackEnvironment.offline(460, 460));
        assert loadedBoth.fragment.contains("float fromIncluded()") : loadedBoth.fragment;
        assert !loadedBoth.fragment.contains("#include") : loadedBoth.fragment;
        assert countOccurrences(loadedBoth.fragment, "/*") == 2 && countOccurrences(loadedBoth.fragment, "*/") == 2
                : loadedBoth.fragment;
    }

    private static int countOccurrences(String text, String sub) {
        int count = 0;
        int idx = 0;
        while ((idx = text.indexOf(sub, idx)) >= 0) {
            count++;
            idx += sub.length();
        }
        return count;
    }
}

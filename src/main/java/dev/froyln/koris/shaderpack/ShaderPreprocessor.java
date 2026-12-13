package dev.froyln.koris.shaderpack;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class ShaderPreprocessor {
    public static final int MC_VERSION = 11202;
    public static final int MAX_MACRO_DEPTH = 32;
    public static final int MAX_MACRO_OUTPUT = 65536;
    public static final int MAX_MACROS = 8192;
    public static final int MAX_CONDITION_DEPTH = 64;

    private static final Pattern VERSION_DIRECTIVE = Pattern.compile("^\\s*#\\s*version\\b(.*)$");
    private static final Pattern VERSION_NUMBER = Pattern.compile("^\\s*(\\d+)(?:\\s+(?:core|compatibility|es))?\\s*$");
    private static final Pattern EXTENSION_DIRECTIVE = Pattern.compile("^\\s*#\\s*extension\\b(.*)$");
    private static final Pattern DIRECTIVE = Pattern.compile(
            "^\\s*#\\s*(ifdef|ifndef|if|elif|else|endif|define|undef)\\b(.*)$");
    private static final Pattern RESERVED_MACRO = Pattern.compile(
            "MC_(?:VERSION|GL_VERSION|GLSL_VERSION|OS_\\w+|GL_VENDOR_\\w+|RENDER_QUALITY|SHADOW_QUALITY|HAND_DEPTH)|IRIS_FEATURE_\\w+|__VERSION__");
    private static final Pattern PREDEFINED_MACRO = Pattern.compile("__(?:[A-Z0-9_]+)__|GL_[A-Za-z0-9_]+");

    private static final Set<String> GLSL_TYPE_KEYWORDS = new HashSet<>();
    private static final Set<String> GLSL_QUALIFIER_KEYWORDS = new HashSet<>();

    static {
        Collections.addAll(GLSL_TYPE_KEYWORDS,
                "void", "bool", "int", "uint", "float", "double",
                "vec2", "vec3", "vec4", "ivec2", "ivec3", "ivec4",
                "uvec2", "uvec3", "uvec4", "bvec2", "bvec3", "bvec4",
                "dvec2", "dvec3", "dvec4",
                "mat2", "mat3", "mat4", "mat2x2", "mat2x3", "mat2x4",
                "mat3x2", "mat3x3", "mat3x4", "mat4x2", "mat4x3", "mat4x4",
                "sampler1D", "sampler2D", "sampler3D", "samplerCube",
                "sampler2DShadow", "sampler1DShadow", "sampler2DArray", "isampler2D", "usampler2D");
        Collections.addAll(GLSL_QUALIFIER_KEYWORDS,
                "const", "in", "out", "inout", "attribute", "uniform", "varying",
                "highp", "mediump", "lowp", "flat", "smooth", "noperspective",
                "centroid", "invariant", "precise");
    }

    private ShaderPreprocessor() {
    }

    public static String normalizeText(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        int start = text.charAt(0) == '\uFEFF' ? 1 : 0;
        StringBuilder sb = new StringBuilder(text.length() - start);
        for (int i = start; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\u0000') {
                continue;
            }
            if (c == '\r') {
                if (i + 1 < text.length() && text.charAt(i + 1) == '\n') {
                    i++;
                }
                sb.append('\n');
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    public static Map<String, String> systemDefines(int glVersion, String glVendor) {
        return systemDefines(glVersion, 0, glVendor);
    }

    public static Map<String, String> systemDefines(int glVersion, int glslVersion, String glVendor) {
        Map<String, String> defines = new LinkedHashMap<>();
        defines.put("MC_VERSION", Integer.toString(MC_VERSION));
        int version = Math.max(0, glVersion);
        defines.put("MC_GL_VERSION", Integer.toString(version));
        defines.put("MC_GLSL_VERSION", Integer.toString(Math.max(0, glslVersion)));
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.contains("win")) {
            defines.put("MC_OS_WINDOWS", "");
        } else if (os.contains("mac")) {
            defines.put("MC_OS_MAC", "");
        } else {
            defines.put("MC_OS_LINUX", "");
        }
        if (glVendor != null) {
            String vendor = glVendor.toLowerCase(Locale.ROOT);
            if (vendor.contains("nvidia")) {
                defines.put("MC_GL_VENDOR_NVIDIA", "");
            } else if (vendor.contains("amd") || vendor.contains("ati")) {
                defines.put("MC_GL_VENDOR_AMD", "");
                defines.put("MC_GL_VENDOR_ATI", "");
            } else if (vendor.contains("intel")) {
                defines.put("MC_GL_VENDOR_INTEL", "");
            } else {
                defines.put("MC_GL_VENDOR_OTHER", "");
            }
        }
        defines.put("MC_RENDER_QUALITY", "1.0");
        defines.put("MC_SHADOW_QUALITY", "1.0");
        defines.put("MC_HAND_DEPTH", "0.125");
        defines.put("MC_NORMAL_MAP", "");
        defines.put("MC_SPECULAR_MAP", "");
        defines.put("IS_IRIS", "");
        defines.put("MC_RENDER_STAGE_NONE", "0");
        defines.put("MC_RENDER_STAGE_SKY", "1");
        defines.put("MC_RENDER_STAGE_SUNSET", "2");
        defines.put("MC_RENDER_STAGE_CUSTOM_SKY", "3");
        defines.put("MC_RENDER_STAGE_SUN", "4");
        defines.put("MC_RENDER_STAGE_MOON", "5");
        defines.put("MC_RENDER_STAGE_STARS", "6");
        defines.put("MC_RENDER_STAGE_VOID", "7");
        defines.put("MC_RENDER_STAGE_TERRAIN_SOLID", "8");
        defines.put("MC_RENDER_STAGE_TERRAIN_CUTOUT_MIPPED", "9");
        defines.put("MC_RENDER_STAGE_TERRAIN_CUTOUT", "10");
        defines.put("MC_RENDER_STAGE_ENTITIES", "11");
        defines.put("MC_RENDER_STAGE_BLOCK_ENTITIES", "12");
        defines.put("MC_RENDER_STAGE_DESTROY", "13");
        defines.put("MC_RENDER_STAGE_OUTLINE", "14");
        defines.put("MC_RENDER_STAGE_DEBUG", "15");
        defines.put("MC_RENDER_STAGE_HAND_SOLID", "16");
        defines.put("MC_RENDER_STAGE_TERRAIN_TRANSLUCENT", "17");
        defines.put("MC_RENDER_STAGE_TRIPWIRE", "18");
        defines.put("MC_RENDER_STAGE_PARTICLES", "19");
        defines.put("MC_RENDER_STAGE_CLOUDS", "20");
        defines.put("MC_RENDER_STAGE_RAIN_SNOW", "21");
        defines.put("MC_RENDER_STAGE_WORLD_BORDER", "22");
        defines.put("MC_RENDER_STAGE_HAND_TRANSLUCENT", "23");
        return defines;
    }

    public static Map<String, String> defaultSystemDefines() {
        return systemDefines(0, 0, null);
    }

    public static Map<String, String> collectDefines(String source, Map<String, String> baseDefines) {
        Map<String, MacroDef> macros = toMacroMap(baseDefines);
        process(source, macros, false, false, false, BodyMode.RAW);
        return toStringMap(macros);
    }

    public static Map<String, String> collectCandidateDefines(String source, Map<String, String> baseDefines) {
        Map<String, MacroDef> macros = toMacroMap(baseDefines);
        process(source, macros, false, false, true, BodyMode.RAW);
        return toStringMap(macros);
    }

    public static String preprocessProperties(String text, Map<String, String> baseDefines) {
        Map<String, MacroDef> macros = toMacroMap(baseDefines);
        return process(text, macros, true, true, true, BodyMode.RAW);
    }

    public static void validateConditions(String text, String path) throws IOException {
        String normalized = normalizeText(text);
        Deque<Boolean> branches = new ArrayDeque<>();
        boolean inBlockComment = false;
        String[] rawLines = normalized.split("\n", -1);
        int i = 0;
        while (i < rawLines.length) {
            int lineNum = i + 1;
            String raw = rawLines[i];
            if (isPropertiesCommentLine(raw, inBlockComment)) {
                i++;
                continue;
            }
            // Splice continuations for preprocessor directive lines only (so '#' directives
            // inside \-continued property values aren't swallowed).
            StringBuilder logical = new StringBuilder(raw);
            if (isDirectiveLineStart(raw, inBlockComment)) {
                while (logical.length() > 0 && logical.charAt(logical.length() - 1) == '\\' && i + 1 < rawLines.length) {
                    logical.setLength(logical.length() - 1);
                    i++;
                    logical.append(rawLines[i]);
                }
            }
            i++;
            ScannedLine scanned = scanLine(logical.toString(), inBlockComment);
            inBlockComment = scanned.nextInBlock;
            Matcher match = DIRECTIVE.matcher(scanned.stripped);
            if (!match.matches()) continue;
            String command = match.group(1);
            if (command.equals("if") || command.equals("ifdef") || command.equals("ifndef")) {
                if (branches.size() >= MAX_CONDITION_DEPTH) {
                    throw new IOException(path + ":" + lineNum + ": Too many nested conditions");
                }
                branches.push(false);
            } else if (command.equals("else") || command.equals("elif")) {
                if (branches.isEmpty() || branches.peek()) {
                    throw new IOException(path + ":" + lineNum + ": Unexpected #" + command);
                }
                if (command.equals("else")) {
                    branches.pop();
                    branches.push(true);
                }
            } else if (command.equals("endif")) {
                if (branches.isEmpty()) {
                    throw new IOException(path + ":" + lineNum + ": Unexpected #endif");
                }
                branches.pop();
            }
        }
        if (!branches.isEmpty()) {
            // Lenient EOF close for .properties files (matches OptiFine/Iris).
            branches.clear();
        }
    }

    public static String preprocessGlsl(String source, Map<String, String> baseDefines) {
        return preprocessGlsl(source, baseDefines, false);
    }

    public static String preprocessGlsl(String source, Map<String, String> baseDefines, boolean expandBodyMacros) {
        Map<String, MacroDef> macros = toMacroMap(baseDefines);
        return process(source, macros, false, true, false, expandBodyMacros ? BodyMode.EXPAND : BodyMode.RAW);
    }

    public static String injectSystemDefines(String source, Map<String, String> defines) {
        return prepareGlsl(SourceMap.of("<shader>", normalizeText(source)), defines).source;
    }

    /**
     * Prepares driver-native GLSL with exact SourceMap provenance:
     * 1. Places active #version first (keeping its original SourceMap origin).
     * 2. Hoists ONLY active #extension directives immediately after #version (keeping their original SourceMap origins).
     * 3. Injects immutable system #define directives after #version and hoisted #extension lines.
     * 4. Strips reserved MC_*, IRIS_FEATURE_*, and __VERSION__ #define/#undef directives (comment-aware)
     *    while keeping block-comment delimiters balanced and preserving line provenance.
     */
    public static SourceMap.MappedSource prepareGlsl(SourceMap.MappedSource input, Map<String, String> defines) {
        String normalized = normalizeText(input.source);
        String[] lines = normalized.split("\n", -1);
        SourceMap inMap = input.sourceMap;

        // First pass: evaluate conditionals to identify active #version, active #extension, and reserved directives.
        Map<String, MacroDef> macros = toMacroMap(defines);
        macros.put("__VERSION__", MacroDef.object("__VERSION__", "110"));
        Deque<Branch> stack = new ArrayDeque<>();
        boolean active = true;
        boolean inBlock = false;

        int activeVersionStart = -1;
        int activeVersionEnd = -1;
        String activeVersionText = null;
        SourceMap.Origin activeVersionOrigin = null;

        List<HoistedLine> hoistedExtensions = new ArrayList<>();
        Set<String> seenExtensions = new LinkedHashSet<>();
        boolean[] stripLine = new boolean[lines.length];
        String[] replacementLine = new String[lines.length];

        int i = 0;
        while (i < lines.length) {
            int start = i;
            boolean startInBlock = inBlock;
            StringBuilder logical = new StringBuilder(lines[i]);
            boolean continued = false;
            while (endsWithUnescapedBackslash(logical) && i + 1 < lines.length) {
                logical.setLength(logical.length() - 1);
                i++;
                logical.append(lines[i]);
                continued = true;
            }
            int end = i;
            i++;

            String logicalStr = logical.toString();
            ScannedLine scanned = scanLine(logicalStr, startInBlock);
            inBlock = scanned.nextInBlock;

            // Always strip reserved #define/#undef regardless of active branch (preserving M0-2).
            if (isReservedDirective(scanned.stripped)) {
                markStripped(start, end, startInBlock, scanned.nextInBlock, stripLine, replacementLine);
                continue;
            }

            Matcher verMatch = VERSION_DIRECTIVE.matcher(scanned.stripped);
            if (verMatch.matches()) {
                if (active) {
                    Matcher number = VERSION_NUMBER.matcher(verMatch.group(1));
                    if (number.matches()) {
                        macros.put("__VERSION__", MacroDef.object("__VERSION__", number.group(1)));
                    }
                    if (activeVersionText == null) {
                        activeVersionStart = start;
                        activeVersionEnd = end;
                        activeVersionText = scanned.stripped.trim();
                        activeVersionOrigin = originAt(inMap, start + 1);
                        markStripped(start, end, startInBlock, scanned.nextInBlock, stripLine, replacementLine);
                    }
                }
                continue;
            }

            Matcher extMatch = EXTENSION_DIRECTIVE.matcher(scanned.stripped);
            if (extMatch.matches()) {
                if (active) {
                    String extText = scanned.stripped.trim();
                    if (seenExtensions.add(extText)) {
                        hoistedExtensions.add(new HoistedLine(extText, originAt(inMap, start + 1)));
                    }
                    markStripped(start, end, startInBlock, scanned.nextInBlock, stripLine, replacementLine);
                }
                continue;
            }

            Matcher dirMatch = DIRECTIVE.matcher(scanned.stripped);
            if (dirMatch.matches()) {
                active = handleDirective(dirMatch.group(1), dirMatch.group(2), stack, active, macros, false);
            }
        }

        // Second pass: assemble header (#version, active #extensions, system #defines) + body with exact SourceMap.
        SourceMap.Builder out = new SourceMap.Builder();
        SourceMap.Origin sysOrigin = new SourceMap.Origin("<system-defines>", 0);

        int emittedVersionNum = 0;
        if (activeVersionText != null) {
            String emittedVersion = activeVersionText.replaceAll("\\bcore\\b", "compatibility");
            Matcher vmNum = Pattern.compile("^\\s*#\\s*version\\s+(\\d+)").matcher(emittedVersion);
            if (vmNum.find()) {
                emittedVersionNum = Integer.parseInt(vmNum.group(1));
            }
            if (!emittedVersion.contains("compatibility") && !emittedVersion.contains("es")) {
                Matcher vm = Pattern.compile("^(\\s*#\\s*version\\s+)(\\d+)\\s*$").matcher(emittedVersion);
                if (vm.matches() && Integer.parseInt(vm.group(2)) >= 150) {
                    emittedVersion = vm.group(1) + vm.group(2) + " compatibility";
                }
            }
            out.appendLine(emittedVersion, activeVersionOrigin);
        }
        boolean hasGpuShader4 = false;
        boolean hasTextureLod = false;
        for (HoistedLine ext : hoistedExtensions) {
            if (ext.text.contains("GL_EXT_gpu_shader4")) {
                hasGpuShader4 = true;
            }
            if (ext.text.contains("GL_ARB_shader_texture_lod")) {
                hasTextureLod = true;
            }
            out.appendLine(ext.text, ext.origin);
        }
        if (emittedVersionNum > 0 && emittedVersionNum <= 120) {
            if (!hasGpuShader4) {
                out.appendLine("#extension GL_EXT_gpu_shader4 : enable", sysOrigin);
            }
            if (!hasTextureLod) {
                out.appendLine("#extension GL_ARB_shader_texture_lod : enable", sysOrigin);
            }
        }
        for (Map.Entry<String, String> entry : defines.entrySet()) {
            String defLine = entry.getValue().isEmpty()
                    ? "#define " + entry.getKey()
                    : "#define " + entry.getKey() + " " + entry.getValue();
            out.appendLine(defLine, sysOrigin);
        }

        for (int lineIdx = 0; lineIdx < lines.length; lineIdx++) {
            String text = stripLine[lineIdx] ? replacementLine[lineIdx] : lines[lineIdx];
            if (emittedVersionNum >= 400 && text.contains("clamp(")) {
                text = fixMixedClampBounds(text);
            }
            // Avoid emitting an extra trailing empty line from split("\n", -1) when input ended with '\n'.
            if (lineIdx == lines.length - 1 && text.isEmpty() && normalized.endsWith("\n")) {
                break;
            }
            boolean hasNewline = lineIdx + 1 < lines.length || normalized.endsWith("\n");
            out.appendRawLine(text, hasNewline, originAt(inMap, lineIdx + 1));
        }
        return out.build();
    }

    private static void markStripped(int start, int end, boolean startInBlock, boolean endInBlock,
                                     boolean[] stripLine, String[] replacementLine) {
        for (int k = start; k <= end; k++) {
            stripLine[k] = true;
            replacementLine[k] = "";
        }
        if (startInBlock && !endInBlock) {
            replacementLine[start] = "*/";
        } else if (!startInBlock && endInBlock) {
            replacementLine[end] = "/*";
        }
    }

    private static final Pattern BARE_INT_LIT = Pattern.compile("^[+-]?\\d+$");
    private static final Pattern FLOAT_LIT = Pattern.compile("^[+-]?(?:\\d+\\.\\d*|\\.\\d+)(?:[eE][+-]?\\d+)?[fF]?$");

    /**
     * In GLSL 400+ on NVIDIA, clamp(float/vec, intLit, floatLit) or clamp(float/vec, floatLit, intLit)
     * triggers C1101 (ambiguous float vs double overload). Promote the paired integer literal to float.
     */
    private static String fixMixedClampBounds(String line) {
        String current = line;
        for (int pass = 0; pass < 16; pass++) {
            int searchFrom = 0;
            StringBuilder out = null;
            int copied = 0;
            while (true) {
                int pos = current.indexOf("clamp(", searchFrom);
                if (pos < 0) {
                    break;
                }
                if (pos > 0 && Character.isJavaIdentifierPart(current.charAt(pos - 1))) {
                    searchFrom = pos + 6;
                    continue;
                }
                int open = pos + 5;
                int depth = 1;
                int comma1 = -1;
                int comma2 = -1;
                int extraComma = -1;
                int close = -1;
                for (int i = open + 1; i < current.length(); i++) {
                    char c = current.charAt(i);
                    if (c == '(') {
                        depth++;
                    } else if (c == ')') {
                        depth--;
                        if (depth == 0) {
                            close = i;
                            break;
                        }
                    } else if (c == ',' && depth == 1) {
                        if (comma1 < 0) {
                            comma1 = i;
                        } else if (comma2 < 0) {
                            comma2 = i;
                        } else {
                            extraComma = i;
                        }
                    }
                }
                if (close < 0 || comma1 < 0 || comma2 < 0 || extraComma >= 0) {
                    searchFrom = open + 1;
                    continue;
                }
                String a2 = current.substring(comma1 + 1, comma2).trim();
                String a3 = current.substring(comma2 + 1, close).trim();
                boolean a2Int = BARE_INT_LIT.matcher(a2).matches();
                boolean a3Int = BARE_INT_LIT.matcher(a3).matches();
                boolean a2Float = FLOAT_LIT.matcher(a2).matches();
                boolean a3Float = FLOAT_LIT.matcher(a3).matches();
                if ((a2Int && a3Float) || (a2Float && a3Int)) {
                    if (out == null) {
                        out = new StringBuilder(current.length() + 8);
                    }
                    out.append(current, copied, comma1 + 1);
                    out.append(' ').append(a2Int ? a2 + ".0" : a2);
                    out.append(", ").append(a3Int ? a3 + ".0" : a3);
                    copied = close;
                    searchFrom = close + 1;
                } else {
                    searchFrom = open + 1;
                }
            }
            if (out == null) {
                return current;
            }
            out.append(current, copied, current.length());
            current = out.toString();
        }
        return current;
    }

    private static SourceMap.Origin originAt(SourceMap map, int line1Based) {
        if (map == null) {
            return new SourceMap.Origin("<shader>", line1Based);
        }
        SourceMap.Origin origin = map.resolve(line1Based);
        return origin != null ? origin : new SourceMap.Origin("<shader>", line1Based);
    }

    private static final class HoistedLine {
        final String text;
        final SourceMap.Origin origin;

        HoistedLine(String text, SourceMap.Origin origin) {
            this.text = text;
            this.origin = origin;
        }
    }

    /**
     * Synthesizes a block-face-exact tangent vector from gl_Normal when a vertex shader declares
     * at_tangent without a custom tangent vertex attribute array. Uses token/scope analysis so
     * comments, strings, struct fields, and shadowed local/parameter variables are preserved.
     */
    public static SourceMap.MappedSource rewriteIrisCoreVertex(SourceMap.MappedSource input) {
        String src = input.source;
        if (src.contains("blockEntityId")) {
            String fixed = Pattern.compile("(?m)^(\\s*)attribute\\s+int\\s+blockEntityId\\s*;")
                    .matcher(src).replaceAll("$1uniform int blockEntityId;");
            if (!fixed.equals(src)) {
                input = new SourceMap.MappedSource(fixed, input.sourceMap);
                src = fixed;
            }
        }
        if (!src.contains("vaPosition") && !src.contains("vaColor") && !src.contains("vaUV0")
                && !src.contains("vaUV1") && !src.contains("vaUV2") && !src.contains("vaNormal")
                && !src.contains("modelViewMatrix") && !src.contains("projectionMatrix")
                && !src.contains("normalMatrix") && !src.contains("textureMatrix")
                && !src.contains("chunkOffset") && !src.contains("iris_Fog") && !src.contains("iris_ColorModulator")) {
            return input;
        }
        StringBuilder defines = new StringBuilder();
        String[][] attrMap = {
                { "vaPosition", "(gl_Vertex.xyz)" },
                { "vaColor", "(gl_Color)" },
                { "vaUV0", "(gl_MultiTexCoord0.xy)" },
                { "vaUV1", "(ivec2(0, 10))" },
                { "vaUV2", "(ivec2(gl_MultiTexCoord1.xy))" },
                { "vaNormal", "(gl_Normal)" }
        };
        String[][] unifMap = {
                { "modelViewMatrix", "(gl_ModelViewMatrix)" },
                { "modelViewMatrixInverse", "(gl_ModelViewMatrixInverse)" },
                { "projectionMatrix", "(gl_ProjectionMatrix)" },
                { "projectionMatrixInverse", "(gl_ProjectionMatrixInverse)" },
                { "normalMatrix", "(gl_NormalMatrix)" },
                { "textureMatrix", "(gl_TextureMatrix[0])" },
                { "chunkOffset", "(vec3(0.0))" },
                { "iris_FogStart", "(gl_Fog.start)" },
                { "iris_FogEnd", "(gl_Fog.end)" },
                { "iris_FogColor", "(gl_Fog.color)" },
                { "iris_ColorModulator", "(vec4(1.0))" }
        };
        String rewritten = src;
        for (String[] pair : attrMap) {
            Pattern decl = Pattern.compile("(?m)^\\s*(?:layout\\s*\\([^)]*\\)\\s*)?(?:in|attribute)\\s+(vec[234]|ivec2)\\s+" + pair[0] + "\\s*;");
            Matcher dm = decl.matcher(rewritten);
            if (dm.find()) {
                String declaredType = dm.group(1);
                String expr = pair[1];
                if ("vaUV2".equals(pair[0]) && "vec2".equals(declaredType)) {
                    expr = "(gl_MultiTexCoord1.xy)";
                } else if ("vaUV1".equals(pair[0]) && "vec2".equals(declaredType)) {
                    expr = "(vec2(0.0, 10.0))";
                }
                rewritten = decl.matcher(rewritten).replaceAll("");
                defines.append("#define ").append(pair[0]).append(' ').append(expr).append('\n');
            }
        }
        for (String[] pair : unifMap) {
            Pattern decl = Pattern.compile("(?m)^\\s*uniform\\s+(?:mat[34]|vec[34]|float)\\s+" + pair[0] + "\\s*;");
            if (decl.matcher(rewritten).find()) {
                rewritten = decl.matcher(rewritten).replaceAll("");
                defines.append("#define ").append(pair[0]).append(' ').append(pair[1]).append('\n');
            }
        }
        if (defines.length() == 0) {
            return input;
        }
        // Insert #define lines right after #version (preprocessor #define is valid before #extension
        // and must precede any code that references the rewritten identifiers).
        Matcher ver = Pattern.compile("(?m)^\\s*#\\s*version\\b[^\\r\\n]*\\r?\\n").matcher(rewritten);
        if (ver.find()) {
            rewritten = rewritten.substring(0, ver.end()) + defines + rewritten.substring(ver.end());
        } else {
            rewritten = defines + rewritten;
        }
        return new SourceMap.MappedSource(rewritten, input.sourceMap);
    }

    public static String synthesizeTangent(String vertexSource) {
        return synthesizeTangent(SourceMap.of("<vertex>", normalizeText(vertexSource))).source;
    }

    public static SourceMap.MappedSource synthesizeTangent(SourceMap.MappedSource input) {
        String source = input.source;
        List<GlslToken> tokens = lexGlsl(source);
        // Find top-level (braceDepth == 0) `attribute|in [precision] vec4 at_tangent;`
        List<int[]> declRanges = new ArrayList<>();
        int braceDepth = 0;
        for (int i = 0; i < tokens.size(); i++) {
            GlslToken tok = tokens.get(i);
            if (tok.kind == GlslToken.Kind.PUNCT) {
                if (tok.text.equals("{")) braceDepth++;
                else if (tok.text.equals("}")) braceDepth = Math.max(0, braceDepth - 1);
            }
            if (braceDepth == 0 && tok.kind == GlslToken.Kind.IDENT
                    && (tok.text.equals("attribute") || tok.text.equals("in"))) {
                int j = nextCode(tokens, i + 1);
                if (j < tokens.size() && tokens.get(j).kind == GlslToken.Kind.IDENT
                        && (tokens.get(j).text.equals("highp") || tokens.get(j).text.equals("mediump") || tokens.get(j).text.equals("lowp"))) {
                    j = nextCode(tokens, j + 1);
                }
                if (j < tokens.size() && tokens.get(j).kind == GlslToken.Kind.IDENT && tokens.get(j).text.equals("vec4")) {
                    int k = nextCode(tokens, j + 1);
                    if (k < tokens.size() && tokens.get(k).kind == GlslToken.Kind.IDENT && tokens.get(k).text.equals("at_tangent")) {
                        int semi = nextCode(tokens, k + 1);
                        if (semi < tokens.size() && tokens.get(semi).kind == GlslToken.Kind.PUNCT && tokens.get(semi).text.equals(";")) {
                            declRanges.add(new int[] {tok.start, tokens.get(semi).end, tok.line});
                            i = semi;
                        }
                    }
                }
            }
        }
        if (declRanges.isEmpty()) {
            return input;
        }
        String helper = "\nvec4 korisComputeTangent() {\n"
                + "    vec3 n = gl_Normal;\n"
                + "    if (abs(n.y) > 0.5) {\n"
                + "        return vec4(1.0, 0.0, 0.0, 1.0);\n"
                + "    }\n"
                + "    vec3 t = vec3(n.z, 0.0, -n.x);\n"
                + "    float lenSq = dot(t, t);\n"
                + "    return vec4(lenSq > 1e-8 ? t * inversesqrt(lenSq) : vec3(1.0, 0.0, 0.0), 1.0);\n"
                + "}\n";

        List<TextEdit> edits = new ArrayList<>();
        int insertPos = 0;
        Matcher header = Pattern.compile("(?m)^\\s*#\\s*version\\b[^\\r\\n]*(?:\\r?\\n|$)").matcher(source);
        if (header.find()) {
            insertPos = header.end();
        }
        // Advance only past contiguous leading #extension / blank lines immediately following #version
        // (never jump over mid-file #extension lines inside #ifdefs).
        Matcher leadingExt = Pattern.compile("\\G(?:[ \\t]*#\\s*extension\\b[^\\r\\n]*(?:\\r?\\n|$)|[ \\t]*\\r?\\n)+").matcher(source);
        if (leadingExt.find(insertPos)) {
            insertPos = leadingExt.end();
        }
        edits.add(new TextEdit(insertPos, insertPos, helper));
        for (int idx = 0; idx < declRanges.size(); idx++) {
            int[] range = declRanges.get(idx);
            edits.add(new TextEdit(range[0], range[1], ""));
        }
        // Replace all non-shadowed, non-member identifier references to at_tangent outside declarations.
        List<GlslToken> unshadowed = findUnshadowedIdentifierRefs(tokens, "at_tangent", declRanges);
        for (GlslToken ref : unshadowed) {
            edits.add(new TextEdit(ref.start, ref.end, "korisComputeTangent()"));
        }
        return applyTextEdits(input, edits);
    }

    public static String rewriteLegacyShadowColor(String source) {
        return rewriteLegacyShadowColor(SourceMap.of("<shader>", normalizeText(source))).source;
    }

    public static SourceMap.MappedSource rewriteLegacyShadowColor(SourceMap.MappedSource input) {
        List<GlslToken> tokens = lexGlsl(input.source);
        List<int[]> declRanges = new ArrayList<>();
        int braceDepth = 0;
        for (int i = 0; i < tokens.size(); i++) {
            GlslToken tok = tokens.get(i);
            if (tok.kind == GlslToken.Kind.PUNCT) {
                if (tok.text.equals("{")) braceDepth++;
                else if (tok.text.equals("}")) braceDepth = Math.max(0, braceDepth - 1);
            }
            if (braceDepth == 0 && tok.kind == GlslToken.Kind.IDENT && tok.text.equals("uniform")) {
                int j = nextCode(tokens, i + 1);
                if (j < tokens.size() && tokens.get(j).kind == GlslToken.Kind.IDENT && tokens.get(j).text.equals("sampler2DShadow")) {
                    int k = nextCode(tokens, j + 1);
                    if (k < tokens.size() && tokens.get(k).kind == GlslToken.Kind.IDENT && tokens.get(k).text.equals("shadowcolor0")) {
                        int semi = nextCode(tokens, k + 1);
                        if (semi < tokens.size() && tokens.get(semi).kind == GlslToken.Kind.PUNCT && tokens.get(semi).text.equals(";")) {
                            declRanges.add(new int[] {tok.start, tokens.get(semi).end, tok.line});
                            i = semi;
                        }
                    }
                }
            }
        }
        if (declRanges.isEmpty()) {
            return input;
        }
        String declReplacement = "uniform sampler2D shadowcolor0;\n"
                + "vec4 korisReadShadowColor(sampler2D image, vec3 pos) { return texture2D(image, pos.xy); }\n";
        List<TextEdit> edits = new ArrayList<>();
        for (int idx = 0; idx < declRanges.size(); idx++) {
            int[] range = declRanges.get(idx);
            edits.add(new TextEdit(range[0], range[1], idx == 0 ? declReplacement : ""));
        }

        // Replace non-shadowed `shadow2D(shadowcolor0,` call sites.
        Set<Integer> unshadowedOffsets = new HashSet<>();
        for (GlslToken ref : findUnshadowedIdentifierRefs(tokens, "shadowcolor0", declRanges)) {
            unshadowedOffsets.add(ref.start);
        }
        for (int i = 0; i < tokens.size(); i++) {
            GlslToken tok = tokens.get(i);
            if (tok.kind == GlslToken.Kind.IDENT && tok.text.equals("shadow2D")) {
                int prev = prevCode(tokens, i - 1);
                if (prev >= 0 && tokens.get(prev).kind == GlslToken.Kind.PUNCT && tokens.get(prev).text.equals(".")) {
                    continue;
                }
                int lp = nextCode(tokens, i + 1);
                if (lp < tokens.size() && tokens.get(lp).kind == GlslToken.Kind.PUNCT && tokens.get(lp).text.equals("(")) {
                    int arg = nextCode(tokens, lp + 1);
                    if (arg < tokens.size() && unshadowedOffsets.contains(tokens.get(arg).start)) {
                        int comma = nextCode(tokens, arg + 1);
                        if (comma < tokens.size() && tokens.get(comma).kind == GlslToken.Kind.PUNCT && tokens.get(comma).text.equals(",")) {
                            edits.add(new TextEdit(tok.start, tokens.get(comma).end, "korisReadShadowColor(shadowcolor0,"));
                        }
                    }
                }
            }
        }
        return applyTextEdits(input, edits);
    }

    static List<GlslToken> findUnshadowedIdentifierRefs(List<GlslToken> tokens, String target, List<int[]> skipRanges) {
        List<GlslToken> result = new ArrayList<>();
        Deque<Set<String>> scopes = new ArrayDeque<>();
        Set<String> pendingParams = null;
        int i = 0;
        while (i < tokens.size()) {
            GlslToken tok = tokens.get(i);
            if (tok.kind == GlslToken.Kind.COMMENT || tok.kind == GlslToken.Kind.STRING
                    || tok.kind == GlslToken.Kind.CHAR || tok.kind == GlslToken.Kind.SPACE) {
                i++;
                continue;
            }
            if (tok.kind == GlslToken.Kind.PUNCT) {
                if (tok.text.equals("{")) {
                    Set<String> scope = pendingParams != null ? pendingParams : new HashSet<>();
                    pendingParams = null;
                    scopes.push(scope);
                    i++;
                    continue;
                }
                if (tok.text.equals("}")) {
                    if (!scopes.isEmpty()) scopes.pop();
                    i++;
                    continue;
                }
                if (tok.text.equals(";")) {
                    pendingParams = null;
                    i++;
                    continue;
                }
            }

            // Detect function parameter list at top-level: `type fnName ( params ) {`
            if (scopes.isEmpty() && isTypeOrQualifier(tok)) {
                int parenIdx = findFunctionHeaderParen(tokens, i);
                if (parenIdx >= 0) {
                    int closeParen = findMatchingParen(tokens, parenIdx);
                    if (closeParen > parenIdx) {
                        int afterParen = nextCode(tokens, closeParen + 1);
                        if (afterParen < tokens.size() && tokens.get(afterParen).kind == GlslToken.Kind.PUNCT
                                && tokens.get(afterParen).text.equals("{")) {
                            pendingParams = extractParamNames(tokens, parenIdx + 1, closeParen);
                            i = afterParen;
                            continue;
                        }
                    }
                }
            }

            // Detect local variable declaration inside a block: `[qualifiers] type name [= ..., name2];`
            if (!scopes.isEmpty() && isTypeOrQualifier(tok)) {
                int declEnd = collectLocalDeclNames(tokens, i, scopes.peek());
                if (declEnd > i) {
                    // Still inspect initializer expressions inside the declaration for references to `target`
                    // (except the declared name itself if it matches `target`).
                    for (int k = i; k < declEnd; k++) {
                        GlslToken inner = tokens.get(k);
                        if (inner.kind == GlslToken.Kind.IDENT && inner.text.equals(target)
                                && !isInRanges(inner.start, skipRanges)
                                && !isPrecededByDot(tokens, k)
                                && !isShadowed(scopes, target)) {
                            result.add(inner);
                        }
                    }
                    i = declEnd;
                    continue;
                }
            }

            if (tok.kind == GlslToken.Kind.IDENT && tok.text.equals(target)
                    && !isInRanges(tok.start, skipRanges)
                    && !isPrecededByDot(tokens, i)
                    && !isShadowed(scopes, target)) {
                result.add(tok);
            }
            i++;
        }
        return result;
    }

    private static boolean isShadowed(Deque<Set<String>> scopes, String name) {
        for (Set<String> s : scopes) {
            if (s.contains(name)) return true;
        }
        return false;
    }

    private static boolean isPrecededByDot(List<GlslToken> tokens, int idx) {
        int prev = prevCode(tokens, idx - 1);
        return prev >= 0 && tokens.get(prev).kind == GlslToken.Kind.PUNCT && tokens.get(prev).text.equals(".");
    }

    private static boolean isInRanges(int offset, List<int[]> ranges) {
        for (int[] r : ranges) {
            if (offset >= r[0] && offset < r[1]) return true;
        }
        return false;
    }

    private static boolean isTypeOrQualifier(GlslToken tok) {
        return tok.kind == GlslToken.Kind.IDENT
                && (GLSL_TYPE_KEYWORDS.contains(tok.text) || GLSL_QUALIFIER_KEYWORDS.contains(tok.text));
    }

    private static int findFunctionHeaderParen(List<GlslToken> tokens, int start) {
        int j = start;
        boolean sawType = false;
        while (j < tokens.size() && isTypeOrQualifier(tokens.get(j))) {
            if (GLSL_TYPE_KEYWORDS.contains(tokens.get(j).text)) sawType = true;
            j = nextCode(tokens, j + 1);
        }
        if (!sawType || j >= tokens.size() || tokens.get(j).kind != GlslToken.Kind.IDENT) {
            return -1;
        }
        int lp = nextCode(tokens, j + 1);
        if (lp < tokens.size() && tokens.get(lp).kind == GlslToken.Kind.PUNCT && tokens.get(lp).text.equals("(")) {
            return lp;
        }
        return -1;
    }

    private static int findMatchingParen(List<GlslToken> tokens, int openIdx) {
        int depth = 0;
        for (int i = openIdx; i < tokens.size(); i++) {
            GlslToken t = tokens.get(i);
            if (t.kind == GlslToken.Kind.PUNCT) {
                if (t.text.equals("(")) depth++;
                else if (t.text.equals(")")) {
                    depth--;
                    if (depth == 0) return i;
                }
            }
        }
        return -1;
    }

    private static Set<String> extractParamNames(List<GlslToken> tokens, int from, int to) {
        Set<String> names = new HashSet<>();
        int i = from;
        while (i < to) {
            int segEnd = i;
            int depth = 0;
            while (segEnd < to) {
                GlslToken t = tokens.get(segEnd);
                if (t.kind == GlslToken.Kind.PUNCT) {
                    if (t.text.equals("(") || t.text.equals("[")) depth++;
                    else if (t.text.equals(")") || t.text.equals("]")) depth--;
                    else if (t.text.equals(",") && depth == 0) break;
                }
                segEnd++;
            }
            // In a parameter segment `[qualifiers] type name [array]`, pick the identifier after the type.
            int k = nextCode(tokens, i);
            boolean sawType = false;
            while (k < segEnd) {
                GlslToken t = tokens.get(k);
                if (t.kind == GlslToken.Kind.IDENT) {
                    if (!sawType && GLSL_QUALIFIER_KEYWORDS.contains(t.text)) {
                        k = nextCode(tokens, k + 1);
                        continue;
                    }
                    if (!sawType) {
                        sawType = true;
                        k = nextCode(tokens, k + 1);
                        continue;
                    }
                    names.add(t.text);
                    break;
                }
                k = nextCode(tokens, k + 1);
            }
            i = segEnd + 1;
        }
        return names;
    }

    private static int collectLocalDeclNames(List<GlslToken> tokens, int start, Set<String> scope) {
        int prev = prevCode(tokens, start - 1);
        if (prev >= 0 && tokens.get(prev).kind == GlslToken.Kind.PUNCT) {
            String p = tokens.get(prev).text;
            if (!p.equals(";") && !p.equals("{") && !p.equals("}") && !p.equals("(")) {
                return -1;
            }
        }
        int j = start;
        boolean sawType = false;
        while (j < tokens.size() && isTypeOrQualifier(tokens.get(j))) {
            if (GLSL_TYPE_KEYWORDS.contains(tokens.get(j).text)) sawType = true;
            j = nextCode(tokens, j + 1);
        }
        if (!sawType || j >= tokens.size() || tokens.get(j).kind != GlslToken.Kind.IDENT) {
            return -1;
        }
        // Reject constructor calls like `vec3(...)`
        int afterFirst = nextCode(tokens, j + 1);
        if (afterFirst < tokens.size() && tokens.get(afterFirst).kind == GlslToken.Kind.PUNCT
                && tokens.get(afterFirst).text.equals("(")) {
            return -1;
        }
        // Advance to ';' collecting declared names at parenDepth == 0.
        List<String> declared = new ArrayList<>();
        declared.add(tokens.get(j).text);
        int paren = 0;
        int k = afterFirst;
        boolean expectName = false;
        while (k < tokens.size()) {
            GlslToken t = tokens.get(k);
            if (t.kind == GlslToken.Kind.PUNCT) {
                if (t.text.equals("(") || t.text.equals("[")) paren++;
                else if (t.text.equals(")") || t.text.equals("]")) paren = Math.max(0, paren - 1);
                else if (paren == 0 && t.text.equals(",")) {
                    expectName = true;
                } else if (paren == 0 && t.text.equals(";")) {
                    scope.addAll(declared);
                    return k + 1;
                } else if (paren == 0 && (t.text.equals("{") || t.text.equals("}"))) {
                    return -1;
                }
            } else if (expectName && paren == 0 && t.kind == GlslToken.Kind.IDENT) {
                declared.add(t.text);
                expectName = false;
            }
            k++;
        }
        return -1;
    }

    static final class TextEdit {
        final int start;
        final int end;
        final String replacement;

        TextEdit(int start, int end, String replacement) {
            this.start = start;
            this.end = end;
            this.replacement = replacement;
        }
    }

    static SourceMap.MappedSource applyTextEdits(SourceMap.MappedSource input, List<TextEdit> edits) {
        if (edits.isEmpty()) {
            return input;
        }
        List<TextEdit> sorted = new ArrayList<>(edits);
        sorted.sort((a, b) -> Integer.compare(a.start, b.start));
        String src = input.source;
        SourceMap inMap = input.sourceMap;

        // Precompute line start offsets for O(log N) offset -> 1-based line lookup.
        List<Integer> lineStarts = new ArrayList<>();
        lineStarts.add(0);
        for (int i = 0; i < src.length(); i++) {
            if (src.charAt(i) == '\n') {
                lineStarts.add(i + 1);
            }
        }

        // Build edited string and corresponding SourceMap per emitted line.
        SourceMap.Builder out = new SourceMap.Builder();
        StringBuilder currentLine = new StringBuilder();
        SourceMap.Origin currentOrigin = originAt(inMap, 1);
        int cursor = 0;
        for (TextEdit edit : sorted) {
            if (edit.start < cursor) {
                continue;
            }
            appendSegmentWithMap(src, cursor, edit.start, lineStarts, inMap, currentLine, new SourceMap.Origin[] {currentOrigin}, out, null);
            int anchorLine = lineForOffset(lineStarts, edit.start);
            SourceMap.Origin anchorOrigin = originAt(inMap, anchorLine);
            appendSegmentWithMap(edit.replacement, 0, edit.replacement.length(), null, inMap, currentLine, new SourceMap.Origin[] {currentOrigin}, out, anchorOrigin);
            currentOrigin = anchorOrigin;
            cursor = edit.end;
        }
        SourceMap.Origin[] holder = {currentOrigin};
        appendSegmentWithMap(src, cursor, src.length(), lineStarts, inMap, currentLine, holder, out, null);
        if (currentLine.length() > 0) {
            out.appendRawLine(currentLine.toString(), false, holder[0]);
        }
        return out.build();
    }

    private static void appendSegmentWithMap(String text, int from, int to, List<Integer> lineStarts,
                                             SourceMap inMap, StringBuilder currentLine,
                                             SourceMap.Origin[] currentOrigin, SourceMap.Builder out,
                                             SourceMap.Origin fixedOrigin) {
        for (int i = from; i < to; i++) {
            char c = text.charAt(i);
            if (c == '\n') {
                SourceMap.Origin orig = fixedOrigin != null ? fixedOrigin
                        : originAt(inMap, lineForOffset(lineStarts, Math.max(0, i - 1)));
                out.appendLine(currentLine.toString(), currentLine.length() == 0 ? orig : currentOrigin[0]);
                currentLine.setLength(0);
                currentOrigin[0] = fixedOrigin != null ? fixedOrigin : originAt(inMap, lineForOffset(lineStarts, i + 1));
            } else {
                if (currentLine.length() == 0) {
                    currentOrigin[0] = fixedOrigin != null ? fixedOrigin : originAt(inMap, lineForOffset(lineStarts, i));
                }
                currentLine.append(c);
            }
        }
    }

    private static int lineForOffset(List<Integer> lineStarts, int offset) {
        int idx = Collections.binarySearch(lineStarts, offset);
        return idx >= 0 ? idx + 1 : (-idx - 1);
    }

    static int nextCode(List<GlslToken> tokens, int idx) {
        while (idx < tokens.size()) {
            GlslToken.Kind k = tokens.get(idx).kind;
            if (k != GlslToken.Kind.SPACE && k != GlslToken.Kind.COMMENT) {
                return idx;
            }
            idx++;
        }
        return tokens.size();
    }

    static int prevCode(List<GlslToken> tokens, int idx) {
        while (idx >= 0) {
            GlslToken.Kind k = tokens.get(idx).kind;
            if (k != GlslToken.Kind.SPACE && k != GlslToken.Kind.COMMENT) {
                return idx;
            }
            idx--;
        }
        return -1;
    }

    static final class GlslToken {
        enum Kind { IDENT, NUMBER, STRING, CHAR, COMMENT, SPACE, PUNCT }

        final Kind kind;
        final String text;
        final int start;
        final int end;
        final int line;

        GlslToken(Kind kind, String text, int start, int end, int line) {
            this.kind = kind;
            this.text = text;
            this.start = start;
            this.end = end;
            this.line = line;
        }
    }

    static List<GlslToken> lexGlsl(String s) {
        List<GlslToken> tokens = new ArrayList<>();
        int n = s.length();
        int i = 0;
        int line = 1;
        while (i < n) {
            char c = s.charAt(i);
            int start = i;
            int startLine = line;
            if (c == '/' && i + 1 < n && s.charAt(i + 1) == '/') {
                i += 2;
                while (i < n && s.charAt(i) != '\n') i++;
                tokens.add(new GlslToken(GlslToken.Kind.COMMENT, s.substring(start, i), start, i, startLine));
            } else if (c == '/' && i + 1 < n && s.charAt(i + 1) == '*') {
                i += 2;
                while (i + 1 < n && !(s.charAt(i) == '*' && s.charAt(i + 1) == '/')) {
                    if (s.charAt(i) == '\n') line++;
                    i++;
                }
                i = Math.min(n, i + 2);
                tokens.add(new GlslToken(GlslToken.Kind.COMMENT, s.substring(start, i), start, i, startLine));
            } else if (c == '"' || c == '\'') {
                char quote = c;
                i++;
                while (i < n && s.charAt(i) != quote && s.charAt(i) != '\n') {
                    if (s.charAt(i) == '\\' && i + 1 < n) i += 2;
                    else i++;
                }
                if (i < n && s.charAt(i) == quote) i++;
                tokens.add(new GlslToken(quote == '"' ? GlslToken.Kind.STRING : GlslToken.Kind.CHAR,
                        s.substring(start, i), start, i, startLine));
            } else if (Character.isWhitespace(c)) {
                while (i < n && Character.isWhitespace(s.charAt(i))) {
                    if (s.charAt(i) == '\n') line++;
                    i++;
                }
                tokens.add(new GlslToken(GlslToken.Kind.SPACE, s.substring(start, i), start, i, startLine));
            } else if (Character.isLetter(c) || c == '_') {
                i++;
                while (i < n && (Character.isLetterOrDigit(s.charAt(i)) || s.charAt(i) == '_')) i++;
                tokens.add(new GlslToken(GlslToken.Kind.IDENT, s.substring(start, i), start, i, startLine));
            } else if (Character.isDigit(c)) {
                i++;
                while (i < n && (Character.isLetterOrDigit(s.charAt(i)) || s.charAt(i) == '_' || s.charAt(i) == '.')) i++;
                tokens.add(new GlslToken(GlslToken.Kind.NUMBER, s.substring(start, i), start, i, startLine));
            } else {
                // Multi-char punctuators
                if (i + 1 < n) {
                    String two = s.substring(i, i + 2);
                    if (two.equals("##") || two.equals("==") || two.equals("!=") || two.equals("<=")
                            || two.equals(">=") || two.equals("&&") || two.equals("||")
                            || two.equals("<<") || two.equals(">>")) {
                        i += 2;
                        tokens.add(new GlslToken(GlslToken.Kind.PUNCT, two, start, i, startLine));
                        continue;
                    }
                }
                i++;
                tokens.add(new GlslToken(GlslToken.Kind.PUNCT, s.substring(start, i), start, i, startLine));
            }
        }
        return tokens;
    }

    // ---- Core Deterministic Preprocessor Engine ----

    private enum BodyMode { RAW, EXPAND, SETTINGS }

    static String preprocessSettings(String source, Map<String, String> defines) {
        return process(source, toMacroMap(defines), false, true, false, BodyMode.SETTINGS);
    }

    private static final Pattern SETTING_IDENTIFIER = Pattern.compile("\\b[A-Za-z_]\\w*\\b");
    private static final Pattern SETTING_NUMBER = Pattern.compile("[+-]?(?:[0-9]+\\.?[0-9]*|\\.[0-9]+)(?:[eE][+-]?[0-9]+)?[fF]?");

    static String unwrapSettingLiteral(String value) {
        int start = 0;
        int end = value.length();
        while (end - start >= 2 && value.charAt(start) == '(' && value.charAt(end - 1) == ')') {
            start++;
            end--;
            while (start < end && Character.isWhitespace(value.charAt(start))) start++;
            while (end > start && Character.isWhitespace(value.charAt(end - 1))) end--;
        }
        return value.substring(start, end);
    }

    // Resolve only simple object macros while their definitions are in scope.
    // Expanding arbitrary shader bodies here can break multiline function calls.
    private static String expandSettingLiterals(String line, Map<String, MacroDef> macros) {
        Matcher names = SETTING_IDENTIFIER.matcher(line);
        StringBuffer result = new StringBuffer();
        while (names.find()) {
            String value = names.group();
            for (int depth = 0; depth < MAX_MACRO_DEPTH; depth++) {
                MacroDef macro = macros.get(value);
                if (macro == null || macro.functionLike) {
                    if (depth > 0 && SETTING_IDENTIFIER.matcher(value).matches()) {
                        names.appendReplacement(result, Matcher.quoteReplacement(value));
                    }
                    break;
                }
                String next = unwrapSettingLiteral(macro.bodyText.trim());
                if (next.equals(value) || next.isEmpty()) break;
                value = next;
                if (SETTING_NUMBER.matcher(value).matches()) {
                    names.appendReplacement(result, Matcher.quoteReplacement(value));
                    break;
                }
            }
        }
        return names.appendTail(result).toString();
    }

    private static String process(String text, Map<String, MacroDef> macros, boolean propertiesMode,
                                  boolean emitOutput, boolean strictConditions, BodyMode mode) {
        String normalized = normalizeText(text);
        StringBuilder out = emitOutput ? new StringBuilder(normalized.length()) : null;
        StringBuilder hoistedVersion = emitOutput && !propertiesMode ? new StringBuilder() : null;
        List<String> hoistedExtensions = emitOutput && !propertiesMode ? new ArrayList<>() : null;
        Set<String> seenExtensions = emitOutput && !propertiesMode ? new LinkedHashSet<>() : null;

        Deque<Branch> stack = new ArrayDeque<>();
        boolean active = true;
        boolean inBlockComment = false;
        MacroDef priorVersion = null;
        if (!propertiesMode) {
            priorVersion = macros.get("__VERSION__");
            macros.put("__VERSION__", MacroDef.object("__VERSION__", "110"));
        }
        try {
            String[] rawLines = normalized.split("\n", -1);
            int i = 0;
            while (i < rawLines.length) {
                String raw = rawLines[i];
                if (propertiesMode && isPropertiesCommentLine(raw, inBlockComment)) {
                    if (emitOutput && active) {
                        out.append(raw);
                    }
                    if (emitOutput && i + 1 < rawLines.length) {
                        out.append('\n');
                    }
                    i++;
                    continue;
                }

                // Splice backslash continuations:
                // In GLSL mode: splice all logical lines.
                // In properties mode: splice only preprocessor directive lines so Properties.load keeps value continuations.
                boolean isDirectiveCandidate = !propertiesMode || isDirectiveLineStart(raw, inBlockComment);
                StringBuilder logical = new StringBuilder(raw);
                int joined = 0;
                if (isDirectiveCandidate) {
                    while (endsWithUnescapedBackslash(logical) && i + 1 < rawLines.length) {
                        logical.setLength(logical.length() - 1);
                        i++;
                        joined++;
                        logical.append(rawLines[i]);
                    }
                }
                int lastIdx = i;
                i++;

                String logicalRaw = logical.toString();
                ScannedLine scanned = scanLine(logicalRaw, inBlockComment);
                inBlockComment = scanned.nextInBlock;

                if (!propertiesMode) {
                    Matcher version = VERSION_DIRECTIVE.matcher(scanned.stripped);
                    if (version.matches()) {
                        if (active) {
                            Matcher number = VERSION_NUMBER.matcher(version.group(1));
                            if (number.matches()) {
                                macros.put("__VERSION__", MacroDef.object("__VERSION__", number.group(1)));
                            } else if (strictConditions) {
                                throw new IllegalArgumentException("Unsupported shader #version directive: " + scanned.stripped.trim());
                            }
                            if (emitOutput && hoistedVersion.length() == 0) {
                                hoistedVersion.append(scanned.stripped.trim()).append('\n');
                            }
                        }
                        if (emitOutput && lastIdx + 1 < rawLines.length) {
                            out.append('\n');
                        }
                        continue;
                    }
                    Matcher ext = EXTENSION_DIRECTIVE.matcher(scanned.stripped);
                    if (ext.matches()) {
                        if (active && emitOutput) {
                            String trimmed = scanned.stripped.trim();
                            if (seenExtensions.add(trimmed)) {
                                hoistedExtensions.add(trimmed);
                            }
                        }
                        if (emitOutput && lastIdx + 1 < rawLines.length) {
                            out.append('\n');
                        }
                        continue;
                    }
                }

                Matcher directive = DIRECTIVE.matcher(scanned.stripped);
                if (directive.matches()) {
                    active = handleDirective(directive.group(1), directive.group(2), stack, active, macros, strictConditions);
                    if (emitOutput) {
                        out.append('\n');
                    }
                    continue;
                }

                if (emitOutput && active) {
                    if (mode == BodyMode.SETTINGS) {
                        out.append(expandSettingLiterals(scanned.stripped, macros));
                    } else if (mode == BodyMode.EXPAND && !propertiesMode) {
                        out.append(expandLinePreservingCommentsAndStrings(logicalRaw, macros));
                    } else {
                        out.append(logicalRaw);
                    }
                }
                if (emitOutput && lastIdx + 1 < rawLines.length) {
                    out.append('\n');
                }
            }
            if (!emitOutput) {
                return "";
            }
            if (!propertiesMode && (hoistedVersion.length() > 0 || !hoistedExtensions.isEmpty())) {
                StringBuilder assembled = new StringBuilder(out.length() + 128);
                assembled.append(hoistedVersion);
                for (String ext : hoistedExtensions) {
                    assembled.append(ext).append('\n');
                }
                assembled.append(out);
                return assembled.toString();
            }
            return out.toString();
        } finally {
            if (!propertiesMode) {
                if (priorVersion == null) {
                    macros.remove("__VERSION__");
                } else {
                    macros.put("__VERSION__", priorVersion);
                }
            }
        }
    }

    private static boolean endsWithUnescapedBackslash(StringBuilder sb) {
        return sb.length() > 0 && sb.charAt(sb.length() - 1) == '\\';
    }

    private static boolean isDirectiveLineStart(String raw, boolean inBlock) {
        ScannedLine s = scanLine(raw, inBlock);
        return DIRECTIVE.matcher(s.stripped).matches();
    }

    private static boolean handleDirective(String command, String rest, Deque<Branch> stack,
                                           boolean active, Map<String, MacroDef> macros, boolean strictConditions) {
        switch (command) {
            case "ifdef": {
                if (stack.size() >= MAX_CONDITION_DEPTH) {
                    throw new IllegalArgumentException("Preprocessor conditional nesting limit exceeded");
                }
                boolean matched = false;
                if (active) {
                    String name = firstToken(rest);
                    if (strictConditions && isUnresolvedPredefinedMacro(name, macros)) {
                        throw new IllegalArgumentException("Unresolved GLSL predefined macro: " + name);
                    }
                    matched = name != null && macros.containsKey(name);
                }
                stack.push(new Branch(active, matched));
                return matched;
            }
            case "ifndef": {
                if (stack.size() >= MAX_CONDITION_DEPTH) {
                    throw new IllegalArgumentException("Preprocessor conditional nesting limit exceeded");
                }
                boolean matched = false;
                if (active) {
                    String name = firstToken(rest);
                    if (strictConditions && isUnresolvedPredefinedMacro(name, macros)) {
                        throw new IllegalArgumentException("Unresolved GLSL predefined macro: " + name);
                    }
                    matched = name == null || !macros.containsKey(name);
                }
                stack.push(new Branch(active, matched));
                return matched;
            }
            case "if": {
                if (stack.size() >= MAX_CONDITION_DEPTH) {
                    throw new IllegalArgumentException("Preprocessor conditional nesting limit exceeded");
                }
                boolean matched = active && evaluateCondition(rest, macros, strictConditions);
                stack.push(new Branch(active, matched));
                return matched;
            }
            case "elif": {
                if (stack.isEmpty()) {
                    return active;
                }
                Branch top = stack.peek();
                if (!top.parentActive || top.anyMatched) {
                    return false;
                }
                boolean matched = evaluateCondition(rest, macros, strictConditions);
                if (matched) {
                    top.anyMatched = true;
                }
                return matched;
            }
            case "else": {
                if (stack.isEmpty()) {
                    return active;
                }
                Branch top = stack.peek();
                if (!top.parentActive || top.anyMatched) {
                    return false;
                }
                top.anyMatched = true;
                return true;
            }
            case "endif": {
                if (stack.isEmpty()) {
                    return true;
                }
                return stack.pop().parentActive;
            }
            case "define": {
                if (active) {
                    MacroDef def = parseDefine(rest);
                    if (def != null && !isReservedMacro(def.name)) {
                        if (!macros.containsKey(def.name) && macros.size() >= MAX_MACROS) {
                            throw new IllegalArgumentException("Macro table limit exceeded (" + MAX_MACROS + ")");
                        }
                        macros.put(def.name, def);
                    }
                }
                return active;
            }
            case "undef": {
                if (active) {
                    String name = firstToken(rest);
                    if (name != null && !isReservedMacro(name)) {
                        macros.remove(name);
                    }
                }
                return active;
            }
            default:
                return active;
        }
    }

    private static MacroDef parseDefine(String rest) {
        int i = 0;
        int n = rest.length();
        while (i < n && Character.isWhitespace(rest.charAt(i))) i++;
        if (i >= n || !(Character.isLetter(rest.charAt(i)) || rest.charAt(i) == '_')) {
            return null;
        }
        int nameStart = i;
        while (i < n && (Character.isLetterOrDigit(rest.charAt(i)) || rest.charAt(i) == '_')) i++;
        String name = rest.substring(nameStart, i);
        // C/GLSL rule: '(' immediately after macro name with NO whitespace starts a function-like macro.
        if (i < n && rest.charAt(i) == '(') {
            i++;
            List<String> params = new ArrayList<>();
            int close = rest.indexOf(')', i);
            if (close < 0) {
                return null;
            }
            String paramText = rest.substring(i, close).trim();
            if (!paramText.isEmpty()) {
                for (String rawParam : paramText.split(",")) {
                    String p = rawParam.trim();
                    if (p.isEmpty() || !p.matches("[A-Za-z_]\\w*")) {
                        return null;
                    }
                    params.add(p);
                }
            }
            String bodyText = rest.substring(close + 1).trim();
            return MacroDef.function(name, params, bodyText);
        }
        String bodyText = rest.substring(i).trim();
        return MacroDef.object(name, bodyText);
    }

    private static String expandLinePreservingCommentsAndStrings(String line, Map<String, MacroDef> macros) {
        List<GlslToken> tokens = lexGlsl(line);
        int[] budget = {MAX_MACRO_OUTPUT};
        List<GlslToken> expanded = expandTokenList(tokens, macros, Collections.emptySet(), 0, budget, false, false);
        StringBuilder sb = new StringBuilder(line.length());
        for (GlslToken t : expanded) {
            sb.append(t.text);
        }
        return sb.toString();
    }

    private static List<GlslToken> expandTokenList(List<GlslToken> tokens, Map<String, MacroDef> macros,
                                                   Set<String> disabled, int depth, int[] budget,
                                                   boolean inIfCondition, boolean strict) {
        if (depth > MAX_MACRO_DEPTH) {
            throw new IllegalArgumentException("Macro expansion limit exceeded (depth > " + MAX_MACRO_DEPTH + ")");
        }
        List<GlslToken> out = new ArrayList<>(tokens.size());
        int i = 0;
        while (i < tokens.size()) {
            GlslToken tok = tokens.get(i);
            if (tok.kind == GlslToken.Kind.STRING || tok.kind == GlslToken.Kind.CHAR
                    || tok.kind == GlslToken.Kind.COMMENT || tok.kind == GlslToken.Kind.SPACE
                    || tok.kind == GlslToken.Kind.NUMBER || tok.kind == GlslToken.Kind.PUNCT) {
                consumeBudget(budget, tok.text.length());
                out.add(tok);
                i++;
                continue;
            }
            // IDENT
            if (inIfCondition && tok.text.equals("defined")) {
                int j = nextCode(tokens, i + 1);
                String target = null;
                int endIdx = i + 1;
                if (j < tokens.size() && tokens.get(j).kind == GlslToken.Kind.PUNCT && tokens.get(j).text.equals("(")) {
                    int nameIdx = nextCode(tokens, j + 1);
                    int closeIdx = nextCode(tokens, nameIdx + 1);
                    if (nameIdx < tokens.size() && tokens.get(nameIdx).kind == GlslToken.Kind.IDENT
                            && closeIdx < tokens.size() && tokens.get(closeIdx).kind == GlslToken.Kind.PUNCT
                            && tokens.get(closeIdx).text.equals(")")) {
                        target = tokens.get(nameIdx).text;
                        endIdx = closeIdx + 1;
                    } else if (strict) {
                        throw new IllegalArgumentException("Malformed defined() operator");
                    }
                } else if (j < tokens.size() && tokens.get(j).kind == GlslToken.Kind.IDENT) {
                    target = tokens.get(j).text;
                    endIdx = j + 1;
                } else if (strict) {
                    throw new IllegalArgumentException("Malformed defined operator");
                }
                if (target != null) {
                    if (strict && isUnresolvedPredefinedMacro(target, macros)) {
                        throw new IllegalArgumentException("Unresolved GLSL predefined macro: " + target);
                    }
                    String val = macros.containsKey(target) ? "1" : "0";
                    consumeBudget(budget, 1);
                    out.add(new GlslToken(GlslToken.Kind.NUMBER, val, tok.start, tok.end, tok.line));
                    i = endIdx;
                    continue;
                }
            }

            MacroDef def = macros.get(tok.text);
            if (def == null || disabled.contains(tok.text)) {
                consumeBudget(budget, tok.text.length());
                out.add(tok);
                i++;
                continue;
            }

            if (!def.functionLike) {
                List<GlslToken> pasted = pasteTokens(def.bodyTokens);
                Set<String> nextDisabled = new HashSet<>(disabled);
                nextDisabled.add(def.name);
                List<GlslToken> expanded = expandTokenList(pasted, macros, nextDisabled, depth + 1, budget, inIfCondition, strict);
                out.addAll(expanded);
                i++;
                continue;
            }

            // Function-like macro: requires '(' as next non-space token.
            int lp = nextCode(tokens, i + 1);
            if (lp >= tokens.size() || tokens.get(lp).kind != GlslToken.Kind.PUNCT || !tokens.get(lp).text.equals("(")) {
                consumeBudget(budget, tok.text.length());
                out.add(tok);
                i++;
                continue;
            }

            // Parse call arguments.
            List<List<GlslToken>> rawArgs = new ArrayList<>();
            int close = parseMacroArguments(tokens, lp, rawArgs);
            if (close < 0) {
                throw new IllegalArgumentException("Unclosed macro invocation: " + def.name);
            }
            if (def.params.isEmpty() && rawArgs.size() == 1 && isAllSpace(rawArgs.get(0))) {
                rawArgs.clear();
            }
            if (rawArgs.size() != def.params.size()) {
                throw new IllegalArgumentException("Macro " + def.name + " expects " + def.params.size()
                        + " arguments, got " + rawArgs.size());
            }

            Map<String, List<GlslToken>> rawMap = new HashMap<>();
            Map<String, List<GlslToken>> expandedMap = new HashMap<>();
            for (int p = 0; p < def.params.size(); p++) {
                String pName = def.params.get(p);
                List<GlslToken> trimmed = trimSpaceTokens(rawArgs.get(p));
                rawMap.put(pName, trimmed);
                expandedMap.put(pName, expandTokenList(trimmed, macros, disabled, depth + 1, budget, inIfCondition, strict));
            }

            List<GlslToken> substituted = substituteParams(def.bodyTokens, rawMap, expandedMap, budget);
            List<GlslToken> pasted = pasteTokens(substituted);
            Set<String> nextDisabled = new HashSet<>(disabled);
            nextDisabled.add(def.name);
            List<GlslToken> expanded = expandTokenList(pasted, macros, nextDisabled, depth + 1, budget, inIfCondition, strict);
            out.addAll(expanded);
            i = close + 1;
        }
        return out;
    }

    private static int parseMacroArguments(List<GlslToken> tokens, int openIdx, List<List<GlslToken>> outArgs) {
        int depth = 0;
        List<GlslToken> current = new ArrayList<>();
        for (int i = openIdx + 1; i < tokens.size(); i++) {
            GlslToken t = tokens.get(i);
            if (t.kind == GlslToken.Kind.PUNCT) {
                if (t.text.equals("(")) {
                    depth++;
                    current.add(t);
                    continue;
                }
                if (t.text.equals(")")) {
                    if (depth == 0) {
                        outArgs.add(current);
                        return i;
                    }
                    depth--;
                    current.add(t);
                    continue;
                }
                if (t.text.equals(",") && depth == 0) {
                    outArgs.add(current);
                    current = new ArrayList<>();
                    continue;
                }
            }
            current.add(t);
        }
        return -1;
    }

    private static List<GlslToken> substituteParams(List<GlslToken> body, Map<String, List<GlslToken>> rawMap,
                                                    Map<String, List<GlslToken>> expandedMap, int[] budget) {
        List<GlslToken> out = new ArrayList<>(body.size());
        for (int i = 0; i < body.size(); i++) {
            GlslToken t = body.get(i);
            if (t.kind == GlslToken.Kind.PUNCT && t.text.equals("#")) {
                int next = nextCode(body, i + 1);
                if (next < body.size() && body.get(next).kind == GlslToken.Kind.IDENT
                        && rawMap.containsKey(body.get(next).text)) {
                    String str = stringifyTokens(rawMap.get(body.get(next).text));
                    consumeBudget(budget, str.length());
                    out.add(new GlslToken(GlslToken.Kind.STRING, str, t.start, t.end, t.line));
                    i = next;
                    continue;
                }
            }
            if (t.kind == GlslToken.Kind.IDENT && rawMap.containsKey(t.text)) {
                int prev = prevCode(body, i - 1);
                int next = nextCode(body, i + 1);
                boolean adjacentPaste = (prev >= 0 && body.get(prev).kind == GlslToken.Kind.PUNCT && body.get(prev).text.equals("##"))
                        || (next < body.size() && body.get(next).kind == GlslToken.Kind.PUNCT && body.get(next).text.equals("##"));
                List<GlslToken> rep = adjacentPaste ? rawMap.get(t.text) : expandedMap.get(t.text);
                for (GlslToken r : rep) {
                    consumeBudget(budget, r.text.length());
                    out.add(r);
                }
                continue;
            }
            consumeBudget(budget, t.text.length());
            out.add(t);
        }
        return out;
    }

    private static List<GlslToken> pasteTokens(List<GlslToken> tokens) {
        boolean hasPaste = false;
        for (GlslToken t : tokens) {
            if (t.kind == GlslToken.Kind.PUNCT && t.text.equals("##")) {
                hasPaste = true;
                break;
            }
        }
        if (!hasPaste) {
            return tokens;
        }
        List<GlslToken> out = new ArrayList<>(tokens.size());
        int i = 0;
        while (i < tokens.size()) {
            GlslToken t = tokens.get(i);
            if (t.kind == GlslToken.Kind.PUNCT && t.text.equals("##")) {
                while (!out.isEmpty() && out.get(out.size() - 1).kind == GlslToken.Kind.SPACE) {
                    out.remove(out.size() - 1);
                }
                int right = nextCode(tokens, i + 1);
                if (!out.isEmpty() && right < tokens.size()) {
                    GlslToken left = out.remove(out.size() - 1);
                    String combined = left.text + tokens.get(right).text;
                    out.addAll(lexGlsl(combined));
                    i = right + 1;
                    continue;
                }
                i++;
                continue;
            }
            out.add(t);
            i++;
        }
        return out;
    }

    private static String stringifyTokens(List<GlslToken> tokens) {
        StringBuilder sb = new StringBuilder("\"");
        boolean lastSpace = false;
        for (GlslToken t : tokens) {
            if (t.kind == GlslToken.Kind.SPACE || t.kind == GlslToken.Kind.COMMENT) {
                if (!lastSpace && sb.length() > 1) {
                    sb.append(' ');
                    lastSpace = true;
                }
            } else {
                lastSpace = false;
                for (int i = 0; i < t.text.length(); i++) {
                    char c = t.text.charAt(i);
                    if (c == '"' || c == '\\') sb.append('\\');
                    sb.append(c);
                }
            }
        }
        return sb.append('"').toString();
    }

    private static boolean isAllSpace(List<GlslToken> list) {
        for (GlslToken t : list) {
            if (t.kind != GlslToken.Kind.SPACE && t.kind != GlslToken.Kind.COMMENT) return false;
        }
        return true;
    }

    private static List<GlslToken> trimSpaceTokens(List<GlslToken> list) {
        int s = 0;
        int e = list.size();
        while (s < e && list.get(s).kind == GlslToken.Kind.SPACE) s++;
        while (e > s && list.get(e - 1).kind == GlslToken.Kind.SPACE) e--;
        return s == 0 && e == list.size() ? list : list.subList(s, e);
    }

    private static void consumeBudget(int[] budget, int amount) {
        budget[0] -= amount;
        if (budget[0] < 0) {
            throw new IllegalArgumentException("Macro expansion limit exceeded (output > " + MAX_MACRO_OUTPUT + " chars)");
        }
    }

    private static boolean isReservedMacro(String name) {
        return name != null && RESERVED_MACRO.matcher(name).matches();
    }

    private static boolean isReservedDirective(String stripped) {
        Matcher directive = DIRECTIVE.matcher(stripped);
        if (!directive.matches()) {
            return false;
        }
        String command = directive.group(1);
        if (command.equals("define")) {
            MacroDef def = parseDefine(directive.group(2));
            return def != null && isReservedMacro(def.name);
        }
        if (command.equals("undef")) {
            return isReservedMacro(firstToken(directive.group(2)));
        }
        return false;
    }

    private static boolean isUnresolvedPredefinedMacro(String name, Map<String, MacroDef> macros) {
        return name != null && PREDEFINED_MACRO.matcher(name).matches() && !macros.containsKey(name);
    }

    private static boolean isPropertiesCommentLine(String raw, boolean inBlock) {
        if (inBlock || !raw.trim().startsWith("#")) {
            return false;
        }
        return !DIRECTIVE.matcher(scanLine(raw, false).stripped).matches();
    }

    private static String firstToken(String text) {
        String trimmed = text.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        int end = 0;
        while (end < trimmed.length() && (Character.isLetterOrDigit(trimmed.charAt(end)) || trimmed.charAt(end) == '_')) {
            end++;
        }
        return end == 0 ? null : trimmed.substring(0, end);
    }

    static ScannedLine scanLine(String line, boolean inBlock) {
        StringBuilder out = new StringBuilder(line.length());
        int i = 0;
        while (i < line.length()) {
            if (inBlock) {
                int end = line.indexOf("*/", i);
                if (end < 0) {
                    break;
                }
                out.append(' ');
                inBlock = false;
                i = end + 2;
            } else if (line.charAt(i) == '"' || line.charAt(i) == '\'') {
                char quote = line.charAt(i);
                out.append(quote);
                i++;
                while (i < line.length() && line.charAt(i) != quote) {
                    if (line.charAt(i) == '\\' && i + 1 < line.length()) {
                        out.append(line.charAt(i)).append(line.charAt(i + 1));
                        i += 2;
                    } else {
                        out.append(line.charAt(i++));
                    }
                }
                if (i < line.length()) {
                    out.append(line.charAt(i++));
                }
            } else if (i + 1 < line.length() && line.charAt(i) == '/' && line.charAt(i + 1) == '/') {
                break;
            } else if (i + 1 < line.length() && line.charAt(i) == '/' && line.charAt(i + 1) == '*') {
                inBlock = true;
                i += 2;
            } else {
                out.append(line.charAt(i++));
            }
        }
        return new ScannedLine(out.toString(), inBlock);
    }

    static final class ScannedLine {
        final String stripped;
        final boolean nextInBlock;

        ScannedLine(String stripped, boolean nextInBlock) {
            this.stripped = stripped;
            this.nextInBlock = nextInBlock;
        }
    }

    public static boolean evalCondition(String expr, Map<String, String> defines) {
        return evaluateCondition(expr, toMacroMap(defines), false);
    }

    public static boolean evalStrictCondition(String expr, Map<String, String> defines) {
        return evaluateCondition(expr, toMacroMap(defines), true);
    }

    private static boolean evaluateCondition(String expr, Map<String, MacroDef> macros, boolean strict) {
        try {
            List<GlslToken> rawTokens = lexGlsl(expr);
            int[] budget = {MAX_MACRO_OUTPUT};
            List<GlslToken> expanded = expandTokenList(rawTokens, macros, Collections.emptySet(), 0, budget, true, strict);
            List<GlslToken> compact = new ArrayList<>(expanded.size());
            for (GlslToken t : expanded) {
                if (t.kind != GlslToken.Kind.SPACE && t.kind != GlslToken.Kind.COMMENT) {
                    compact.add(t);
                }
            }
            return new CondParser(compact, strict).parse() != 0L;
        } catch (IllegalArgumentException failure) {
            String preview = expr.length() > 120
                    ? expr.substring(0, 120) + "... (" + expr.length() + " chars)" : expr;
            throw new IllegalArgumentException("Unsupported shader conditional expression: " + preview
                    + " (" + failure.getMessage() + ")", failure);
        }
    }

    private static Map<String, MacroDef> toMacroMap(Map<String, String> defines) {
        Map<String, MacroDef> map = new LinkedHashMap<>();
        if (defines != null) {
            for (Map.Entry<String, String> entry : defines.entrySet()) {
                map.put(entry.getKey(), MacroDef.object(entry.getKey(), entry.getValue()));
            }
        }
        return map;
    }

    private static Map<String, String> toStringMap(Map<String, MacroDef> macros) {
        Map<String, String> map = new LinkedHashMap<>();
        for (Map.Entry<String, MacroDef> entry : macros.entrySet()) {
            if (!entry.getValue().functionLike) {
                map.put(entry.getKey(), entry.getValue().bodyText);
            }
        }
        return map;
    }

    private static final class MacroDef {
        final String name;
        final boolean functionLike;
        final List<String> params;
        final String bodyText;
        final List<GlslToken> bodyTokens;

        private MacroDef(String name, boolean functionLike, List<String> params, String bodyText) {
            this.name = name;
            this.functionLike = functionLike;
            this.params = params;
            this.bodyText = bodyText == null ? "" : bodyText;
            this.bodyTokens = lexGlsl(this.bodyText);
        }

        static MacroDef object(String name, String body) {
            return new MacroDef(name, false, null, body);
        }

        static MacroDef function(String name, List<String> params, String body) {
            return new MacroDef(name, true, Collections.unmodifiableList(params), body);
        }
    }

    private static final class Branch {
        final boolean parentActive;
        boolean anyMatched;

        Branch(boolean parentActive, boolean matched) {
            this.parentActive = parentActive;
            this.anyMatched = matched;
        }
    }

    private static final class ExpressionLimitException extends IllegalArgumentException {
        ExpressionLimitException(String message) {
            super(message);
        }
    }

    private static final class CondParser {
        private static final int MAX_EXPR_DEPTH = 64;
        private final List<GlslToken> tokens;
        private final boolean strict;
        private int pos;

        CondParser(List<GlslToken> tokens, boolean strict) {
            this.tokens = tokens;
            this.strict = strict;
        }

        long parse() {
            if (strict) {
                long value = parseTernary(true, 0);
                if (pos != tokens.size()) {
                    throw new IllegalArgumentException("Unexpected conditional token: " + tokens.get(pos).text);
                }
                return value;
            }
            try {
                return parseTernary(true, 0);
            } catch (ExpressionLimitException limit) {
                throw limit;
            } catch (RuntimeException e) {
                return 0L;
            }
        }

        private boolean take(String tok) {
            if (pos < tokens.size() && tokens.get(pos).kind == GlslToken.Kind.PUNCT
                    && tokens.get(pos).text.equals(tok)) {
                pos++;
                return true;
            }
            return false;
        }

        private void checkDepth(int depth) {
            if (depth > MAX_EXPR_DEPTH) {
                throw new ExpressionLimitException("Conditional expression nesting limit exceeded (" + MAX_EXPR_DEPTH + ")");
            }
        }

        private long parseTernary(boolean eval, int depth) {
            checkDepth(depth);
            long cond = parseOr(eval, depth);
            if (take("?")) {
                long tVal = parseTernary(eval && cond != 0L, depth + 1);
                if (!take(":")) {
                    if (strict) throw new IllegalArgumentException("Missing ':' in ternary conditional");
                    return 0L;
                }
                long fVal = parseTernary(eval && cond == 0L, depth + 1);
                return cond != 0L ? tVal : fVal;
            }
            return cond;
        }

        private long parseOr(boolean eval, int depth) {
            long v = parseAnd(eval, depth);
            while (take("||")) {
                long r = parseAnd(eval && v == 0L, depth);
                v = (v != 0L || r != 0L) ? 1L : 0L;
            }
            return v;
        }

        private long parseAnd(boolean eval, int depth) {
            long v = parseBitOr(eval, depth);
            while (take("&&")) {
                long r = parseBitOr(eval && v != 0L, depth);
                v = (v != 0L && r != 0L) ? 1L : 0L;
            }
            return v;
        }

        private long parseBitOr(boolean eval, int depth) {
            long v = parseBitXor(eval, depth);
            while (take("|")) {
                long r = parseBitXor(eval, depth);
                v = eval ? (v | r) : 0L;
            }
            return v;
        }

        private long parseBitXor(boolean eval, int depth) {
            long v = parseBitAnd(eval, depth);
            while (take("^")) {
                long r = parseBitAnd(eval, depth);
                v = eval ? (v ^ r) : 0L;
            }
            return v;
        }

        private long parseBitAnd(boolean eval, int depth) {
            long v = parseEq(eval, depth);
            while (take("&")) {
                long r = parseEq(eval, depth);
                v = eval ? (v & r) : 0L;
            }
            return v;
        }

        private long parseEq(boolean eval, int depth) {
            long v = parseRel(eval, depth);
            while (true) {
                if (take("==")) {
                    long r = parseRel(eval, depth);
                    v = eval && v == r ? 1L : 0L;
                } else if (take("!=")) {
                    long r = parseRel(eval, depth);
                    v = eval && v != r ? 1L : 0L;
                } else {
                    return v;
                }
            }
        }

        private long parseRel(boolean eval, int depth) {
            long v = parseShift(eval, depth);
            while (true) {
                if (take("<=")) {
                    long r = parseShift(eval, depth);
                    v = eval && v <= r ? 1L : 0L;
                } else if (take(">=")) {
                    long r = parseShift(eval, depth);
                    v = eval && v >= r ? 1L : 0L;
                } else if (take("<")) {
                    long r = parseShift(eval, depth);
                    v = eval && v < r ? 1L : 0L;
                } else if (take(">")) {
                    long r = parseShift(eval, depth);
                    v = eval && v > r ? 1L : 0L;
                } else {
                    return v;
                }
            }
        }

        private long parseShift(boolean eval, int depth) {
            long v = parseAdd(eval, depth);
            while (true) {
                if (take("<<")) {
                    long r = parseAdd(eval, depth);
                    v = eval ? (v << r) : 0L;
                } else if (take(">>")) {
                    long r = parseAdd(eval, depth);
                    v = eval ? (v >> r) : 0L;
                } else {
                    return v;
                }
            }
        }

        private long parseAdd(boolean eval, int depth) {
            long v = parseMul(eval, depth);
            while (true) {
                if (take("+")) {
                    long r = parseMul(eval, depth);
                    v = eval ? (v + r) : 0L;
                } else if (take("-")) {
                    long r = parseMul(eval, depth);
                    v = eval ? (v - r) : 0L;
                } else {
                    return v;
                }
            }
        }

        private long parseMul(boolean eval, int depth) {
            long v = parseUnary(eval, depth);
            while (true) {
                if (take("*")) {
                    long r = parseUnary(eval, depth);
                    v = eval ? (v * r) : 0L;
                } else if (take("/")) {
                    long r = parseUnary(eval, depth);
                    if (eval) {
                        if (strict && r == 0L) throw new IllegalArgumentException("Zero conditional divisor");
                        v = r == 0L ? 0L : v / r;
                    }
                } else if (take("%")) {
                    long r = parseUnary(eval, depth);
                    if (eval) {
                        if (strict && r == 0L) throw new IllegalArgumentException("Zero conditional divisor");
                        v = r == 0L ? 0L : v % r;
                    }
                } else {
                    return v;
                }
            }
        }

        private long parseUnary(boolean eval, int depth) {
            char[] ops = new char[MAX_EXPR_DEPTH];
            int count = 0;
            while (true) {
                char op;
                if (take("!")) op = '!';
                else if (take("~")) op = '~';
                else if (take("-")) op = '-';
                else if (take("+")) op = '+';
                else break;
                if (depth + count >= MAX_EXPR_DEPTH) {
                    throw new ExpressionLimitException("Conditional expression nesting limit exceeded (" + MAX_EXPR_DEPTH + ")");
                }
                ops[count++] = op;
            }
            long v = parsePrimary(eval, depth + count);
            if (!eval) {
                return 0L;
            }
            for (int i = count - 1; i >= 0; i--) {
                switch (ops[i]) {
                    case '!': v = (v == 0L ? 1L : 0L); break;
                    case '~': v = ~v; break;
                    case '-': v = -v; break;
                    case '+': break;
                    default: throw new AssertionError(ops[i]);
                }
            }
            return v;
        }

        private long parsePrimary(boolean eval, int depth) {
            checkDepth(depth);
            if (take("(")) {
                long v = parseTernary(eval, depth + 1);
                if (!take(")") && strict) {
                    throw new IllegalArgumentException("Missing closing parenthesis");
                }
                return v;
            }
            if (pos >= tokens.size()) {
                if (strict) throw new IllegalArgumentException("Missing conditional operand");
                return 0L;
            }
            GlslToken tok = tokens.get(pos);
            if (tok.kind == GlslToken.Kind.NUMBER) {
                pos++;
                return parseIntLiteral(tok.text);
            }
            if (tok.kind == GlslToken.Kind.IDENT) {
                pos++;
                if (tok.text.equals("true")) return 1L;
                if (tok.text.equals("false")) return 0L;
                if (strict && eval && PREDEFINED_MACRO.matcher(tok.text).matches()) {
                    throw new IllegalArgumentException("Unresolved GLSL predefined macro: " + tok.text);
                }
                return 0L;
            }
            if (strict) {
                throw new IllegalArgumentException("Unexpected conditional token: " + tok.text);
            }
            pos++;
            return 0L;
        }

        private long parseIntLiteral(String raw) {
            String num = raw;
            boolean isHex = num.startsWith("0x") || num.startsWith("0X");
            boolean isFloat = !isHex && (num.contains(".") || num.endsWith("f") || num.endsWith("F"));
            if (strict && isFloat) {
                throw new IllegalArgumentException("Non-integer conditional literal: " + raw);
            }
            while (!num.isEmpty()) {
                char last = num.charAt(num.length() - 1);
                if (last == 'u' || last == 'U' || last == 'l' || last == 'L' || (!isHex && (last == 'f' || last == 'F'))) {
                    num = num.substring(0, num.length() - 1);
                } else {
                    break;
                }
            }
            if (isFloat) {
                return Math.round(Double.parseDouble(num));
            }
            if (isHex) {
                return Long.parseLong(num.substring(2), 16);
            }
            if (num.length() > 1 && num.charAt(0) == '0') {
                return Long.parseLong(num.substring(1), 8);
            }
            return Long.parseLong(num);
        }
    }
}

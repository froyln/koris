package dev.froyln.koris.shaderpack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Immutable resolved program set separating direct source presence from fallback resolution.
 * Disabled programs are excluded before resolution; fallback chooses behavior without renaming sources.
 */
public final class ProgramSet {
    public static final ProgramSet EMPTY = new ProgramSet(
            null, false, false, false,
            Collections.emptyMap(), Collections.emptyMap());

    public final String name;
    public final boolean present;
    public final boolean finalPassthrough;
    public final boolean prepareBeforeShadow;
    private final Map<ProgramId, ProgramSource> directPrograms;
    private final Map<ProgramId, ProgramId> resolvedIds;
    private final Map<ProgramArrayId, List<ProgramSource>> arrayPrograms;
    private final Map<ProgramArrayId, List<ComputeSource>> computePrograms;

    public ProgramSet(String name, boolean present, boolean finalPassthrough, boolean prepareBeforeShadow,
                      Map<ProgramId, ProgramSource> direct,
                      Map<ProgramArrayId, List<ProgramSource>> arrays) {
        this(name, present, finalPassthrough, prepareBeforeShadow, direct, arrays, Collections.emptyMap());
    }

    public ProgramSet(String name, boolean present, boolean finalPassthrough, boolean prepareBeforeShadow,
                      Map<ProgramId, ProgramSource> direct,
                      Map<ProgramArrayId, List<ProgramSource>> arrays,
                      Map<ProgramArrayId, List<ComputeSource>> computes) {
        this.name = name;
        this.present = present;
        this.finalPassthrough = finalPassthrough;
        this.prepareBeforeShadow = prepareBeforeShadow;

        EnumMap<ProgramId, ProgramSource> directCopy = new EnumMap<>(ProgramId.class);
        if (direct != null) {
            for (Map.Entry<ProgramId, ProgramSource> e : direct.entrySet()) {
                if (e.getKey() != null && e.getValue() != null) {
                    directCopy.put(e.getKey(), e.getValue());
                }
            }
        }
        this.directPrograms = Collections.unmodifiableMap(directCopy);

        EnumMap<ProgramId, ProgramId> resolved = new EnumMap<>(ProgramId.class);
        for (ProgramId id : ProgramId.values()) {
            ProgramId target = walkFallback(id, directCopy);
            if (target != null) {
                resolved.put(id, target);
            }
        }
        this.resolvedIds = Collections.unmodifiableMap(resolved);

        EnumMap<ProgramArrayId, List<ProgramSource>> arrayCopy = new EnumMap<>(ProgramArrayId.class);
        for (ProgramArrayId arrayId : ProgramArrayId.values()) {
            List<ProgramSource> list = arrays == null ? null : arrays.get(arrayId);
            if (list == null || list.isEmpty()) {
                arrayCopy.put(arrayId, Collections.emptyList());
            } else {
                List<ProgramSource> sorted = new ArrayList<>(list);
                sorted.sort(Comparator.comparingInt(s -> s.arrayIndex));
                arrayCopy.put(arrayId, Collections.unmodifiableList(sorted));
            }
        }
        this.arrayPrograms = Collections.unmodifiableMap(arrayCopy);

        EnumMap<ProgramArrayId, List<ComputeSource>> computeCopy = new EnumMap<>(ProgramArrayId.class);
        for (ProgramArrayId arrayId : ProgramArrayId.values()) {
            List<ComputeSource> list = computes == null ? null : computes.get(arrayId);
            if (list == null || list.isEmpty()) {
                computeCopy.put(arrayId, Collections.emptyList());
            } else {
                List<ComputeSource> sorted = new ArrayList<>(list);
                sorted.sort(Comparator.comparingInt((ComputeSource s) -> s.arrayIndex)
                        .thenComparingInt(s -> s.letterSuffix));
                computeCopy.put(arrayId, Collections.unmodifiableList(sorted));
            }
        }
        this.computePrograms = Collections.unmodifiableMap(computeCopy);
    }

    private static ProgramId walkFallback(ProgramId id, Map<ProgramId, ProgramSource> direct) {
        ProgramId cur = id;
        while (cur != null) {
            if (direct.containsKey(cur)) {
                return cur;
            }
            cur = cur.fallback;
        }
        return null;
    }

    public boolean hasDirect(ProgramId id) {
        return directPrograms.containsKey(id);
    }

    public ProgramSource direct(ProgramId id) {
        return directPrograms.get(id);
    }

    public Map<ProgramId, ProgramSource> directPrograms() {
        return directPrograms;
    }

    public ProgramId resolvedId(ProgramId id) {
        return resolvedIds.get(id);
    }

    public ProgramSource resolve(ProgramId id) {
        ProgramId target = resolvedIds.get(id);
        return target == null ? null : directPrograms.get(target);
    }

    public List<ProgramSource> array(ProgramArrayId arrayId) {
        List<ProgramSource> list = arrayPrograms.get(arrayId);
        return list == null ? Collections.emptyList() : list;
    }

    public List<ComputeSource> compute(ProgramArrayId arrayId) {
        List<ComputeSource> list = computePrograms.get(arrayId);
        return list == null ? Collections.emptyList() : list;
    }

    public ProgramSource finalProgram() {
        return directPrograms.get(ProgramId.FINAL);
    }

    public List<String> allActiveFragmentSources() {
        List<String> out = new ArrayList<>();
        for (ProgramSource src : directPrograms.values()) {
            if (src.fragment != null) {
                out.add(src.fragment);
            }
        }
        for (ProgramArrayId arrayId : ProgramArrayId.values()) {
            for (ProgramSource src : array(arrayId)) {
                if (src.fragment != null) {
                    out.add(src.fragment);
                }
            }
        }
        return out;
    }

    private static void addSources(List<String> out, ProgramSource src) {
        if (src.vertex != null) out.add(src.vertex);
        if (src.geometry != null) out.add(src.geometry);
        if (src.fragment != null) out.add(src.fragment);
    }

    public List<String> allActiveSources() {
        List<String> out = new ArrayList<>();
        for (ProgramSource src : directPrograms.values()) addSources(out, src);
        for (ProgramArrayId arrayId : ProgramArrayId.values()) {
            for (ProgramSource src : array(arrayId)) addSources(out, src);
            for (ComputeSource src : compute(arrayId)) out.add(src.compute);
        }
        return out;
    }

    /**
     * Pure CPU scan of active preprocessed GLSL uniform sampler declarations for PassPlan resource read tracking.
     */
    public static Set<String> extractSamplerReads(ProgramSource source, Map<String, String> systemDefines) {
        Set<String> reads = new LinkedHashSet<>();
        scanSamplers(source.vertex, systemDefines, reads);
        scanSamplers(source.geometry, systemDefines, reads);
        scanSamplers(source.fragment, systemDefines, reads);
        return Collections.unmodifiableSet(reads);
    }

    public static Set<String> extractSamplerReads(String vertex, String fragment, Map<String, String> systemDefines) {
        Set<String> reads = new LinkedHashSet<>();
        scanSamplers(vertex, systemDefines, reads);
        scanSamplers(fragment, systemDefines, reads);
        return Collections.unmodifiableSet(reads);
    }

    private static void scanSamplers(String raw, Map<String, String> systemDefines, Set<String> out) {
        if (raw == null || raw.isEmpty()) {
            return;
        }
        String pre = ShaderPreprocessor.preprocessGlsl(raw, systemDefines);
        List<ShaderPreprocessor.GlslToken> tokens = ShaderPreprocessor.lexGlsl(pre);
        int braceDepth = 0;
        for (int i = 0; i < tokens.size(); i++) {
            ShaderPreprocessor.GlslToken tok = tokens.get(i);
            if (tok.kind == ShaderPreprocessor.GlslToken.Kind.PUNCT) {
                if ("{".equals(tok.text)) braceDepth++;
                else if ("}".equals(tok.text)) braceDepth = Math.max(0, braceDepth - 1);
                continue;
            }
            if (braceDepth == 0 && tok.kind == ShaderPreprocessor.GlslToken.Kind.IDENT && "uniform".equals(tok.text)) {
                int typeIdx = ShaderPreprocessor.nextCode(tokens, i + 1);
                if (typeIdx < tokens.size() && tokens.get(typeIdx).kind == ShaderPreprocessor.GlslToken.Kind.IDENT) {
                    String maybePrec = tokens.get(typeIdx).text;
                    if ("highp".equals(maybePrec) || "mediump".equals(maybePrec) || "lowp".equals(maybePrec)) {
                        typeIdx = ShaderPreprocessor.nextCode(tokens, typeIdx + 1);
                    }
                }
                int nameIdx = ShaderPreprocessor.nextCode(tokens, typeIdx + 1);
                if (typeIdx < tokens.size() && nameIdx < tokens.size()
                        && tokens.get(typeIdx).kind == ShaderPreprocessor.GlslToken.Kind.IDENT
                        && tokens.get(nameIdx).kind == ShaderPreprocessor.GlslToken.Kind.IDENT) {
                    String type = tokens.get(typeIdx).text;
                    if (type.startsWith("sampler") || type.startsWith("isampler") || type.startsWith("usampler")) {
                        int cur = nameIdx;
                        while (cur < tokens.size()) {
                            ShaderPreprocessor.GlslToken nt = tokens.get(cur);
                            if (nt.kind == ShaderPreprocessor.GlslToken.Kind.IDENT) {
                                out.add(nt.text);
                            }
                            int next = ShaderPreprocessor.nextCode(tokens, cur + 1);
                            while (next < tokens.size() && tokens.get(next).kind == ShaderPreprocessor.GlslToken.Kind.PUNCT
                                    && "[".equals(tokens.get(next).text)) {
                                // Skip optional array bounds like [2]
                                next = ShaderPreprocessor.nextCode(tokens, next + 1);
                                while (next < tokens.size() && !(tokens.get(next).kind == ShaderPreprocessor.GlslToken.Kind.PUNCT
                                        && "]".equals(tokens.get(next).text))) {
                                    next = ShaderPreprocessor.nextCode(tokens, next + 1);
                                }
                                next = ShaderPreprocessor.nextCode(tokens, next + 1);
                            }
                            if (next < tokens.size() && tokens.get(next).kind == ShaderPreprocessor.GlslToken.Kind.PUNCT
                                    && ",".equals(tokens.get(next).text)) {
                                cur = ShaderPreprocessor.nextCode(tokens, next + 1);
                                continue;
                            }
                            break;
                        }
                    }
                }
            }
        }
    }

    public static final class ComputeSource {
        public final String name;
        public final ProgramArrayId arrayId;
        public final int arrayIndex;
        public final char letterSuffix;
        public final String compute;
        public final SourceMap computeMap;

        public ComputeSource(String name, ProgramArrayId arrayId, int arrayIndex, char letterSuffix,
                             String compute, SourceMap computeMap) {
            this.name = name;
            this.arrayId = arrayId;
            this.arrayIndex = arrayIndex;
            this.letterSuffix = letterSuffix;
            this.compute = compute;
            this.computeMap = computeMap;
        }
    }

    public static final class ProgramSource {
        public final String name;
        public final ProgramId programId;
        public final ProgramArrayId arrayId;
        public final int arrayIndex;
        public final String vertex;
        public final String fragment;
        public final SourceMap vertexMap;
        public final SourceMap fragmentMap;
        public final String geometry;
        public final SourceMap geometryMap;
        public final String tessControl;
        public final SourceMap tessControlMap;
        public final String tessEval;
        public final SourceMap tessEvalMap;
        public final float scale;
        public final boolean passthrough;

        public ProgramSource(String name, ProgramId programId, ProgramArrayId arrayId, int arrayIndex,
                             String vertex, String fragment, SourceMap vertexMap, SourceMap fragmentMap,
                             float scale, boolean passthrough) {
            this(name, programId, arrayId, arrayIndex, vertex, fragment, vertexMap, fragmentMap,
                    null, null, null, null, null, null, scale, passthrough);
        }

        public ProgramSource(String name, ProgramId programId, ProgramArrayId arrayId, int arrayIndex,
                             String vertex, String fragment, SourceMap vertexMap, SourceMap fragmentMap,
                             String geometry, SourceMap geometryMap,
                             String tessControl, SourceMap tessControlMap,
                             String tessEval, SourceMap tessEvalMap,
                             float scale, boolean passthrough) {
            this.name = name;
            this.programId = programId;
            this.arrayId = arrayId;
            this.arrayIndex = arrayIndex;
            this.vertex = vertex;
            this.fragment = fragment;
            this.vertexMap = vertexMap;
            this.fragmentMap = fragmentMap;
            this.geometry = geometry;
            this.geometryMap = geometryMap;
            this.tessControl = tessControl;
            this.tessControlMap = tessControlMap;
            this.tessEval = tessEval;
            this.tessEvalMap = tessEvalMap;
            this.scale = scale;
            this.passthrough = passthrough;
        }
    }
}

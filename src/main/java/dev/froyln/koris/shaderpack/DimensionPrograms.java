package dev.froyln.koris.shaderpack;

import java.io.IOException;
import java.io.StringReader;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;

/**
 * Vanilla 1.12.2 dimension (-1/0/1) routing and whole-ProgramSet selection (no root merge).
 */
public final class DimensionPrograms {
    public static final int NETHER = -1;
    public static final int OVERWORLD = 0;
    public static final int THE_END = 1;

    public static final String PASSTHROUGH_FINAL_VSH =
            "#version 120\n"
            + "varying vec2 korisPassthroughUv;\n"
            + "void main() {\n"
            + "    gl_Position = ftransform();\n"
            + "    korisPassthroughUv = gl_MultiTexCoord0.xy;\n"
            + "}\n";

    public static final String PASSTHROUGH_FINAL_FSH =
            "#version 120\n"
            + "uniform sampler2D colortex0;\n"
            + "varying vec2 korisPassthroughUv;\n"
            + "void main() {\n"
            + "    gl_FragColor = vec4(texture2D(colortex0, korisPassthroughUv).rgb, 1.0);\n"
            + "}\n";

    private DimensionPrograms() {
    }

    public static boolean isVanillaDimension(int dimension) {
        return dimension == NETHER || dimension == OVERWORLD || dimension == THE_END;
    }

    public static boolean isVanillaFolder(String folder) {
        return "world-1".equals(folder) || "world0".equals(folder) || "world1".equals(folder);
    }

    public static String defaultFolder(int dimension) {
        return "world" + dimension;
    }

    public static String defaultDimensionName(int dimension) {
        switch (dimension) {
            case NETHER: return "the_nether";
            case OVERWORLD: return "overworld";
            case THE_END: return "the_end";
            default: return "dimension_" + dimension;
        }
    }

    public static DimensionMapping parseMapping(String rawProperties, Map<String, String> defines,
                                                PackDiagnostics diagnostics) throws IOException {
        if (rawProperties == null || rawProperties.trim().isEmpty()) {
            return DimensionMapping.DEFAULT;
        }
        ShaderPreprocessor.validateConditions(rawProperties, "dimension.properties");
        String preprocessed;
        try {
            preprocessed = ShaderPreprocessor.preprocessProperties(rawProperties, defines);
        } catch (IllegalArgumentException failure) {
            throw diagnostics.reject(failure.getMessage());
        }
        Properties props = new Properties();
        props.load(new StringReader(preprocessed));
        if (props.isEmpty()) return DimensionMapping.DEFAULT;
        Map<Integer, String> dimToFolder = new LinkedHashMap<>();
        String wildcardFolder = null;
        Set<String> destinations = new TreeSet<>();
        for (String key : new TreeSet<>(props.stringPropertyNames())) {
            String value = props.getProperty(key, "").trim();
            if (!key.startsWith("dimension.")) {
                diagnostics.rejectedProperty("dimension.properties:" + key);
                throw diagnostics.reject("Unsupported dimension.properties key: " + key);
            }
            String folder = key.substring("dimension.".length()).trim();
            if (!isVanillaFolder(folder)) {
                diagnostics.rejectedProperty("dimension.properties:" + key);
                throw diagnostics.reject("Unsupported dimension.properties mapping: " + key + "=" + value
                        + " (Koris supports only vanilla world-1, world0, world1)");
            }
            if (value.isEmpty()) {
                diagnostics.rejectedProperty("dimension.properties:" + key);
                throw diagnostics.reject("Empty dimension.properties mapping: " + key);
            }
            destinations.add(folder);
            for (String token : value.split("\\s+")) {
                if (token.isEmpty()) {
                    continue;
                }
                if (token.equals("*")) {
                    if (wildcardFolder != null && !wildcardFolder.equals(folder)) {
                        throw diagnostics.reject("Conflicting dimension.properties wildcard: "
                                + wildcardFolder + " vs " + folder);
                    }
                    wildcardFolder = folder;
                    continue;
                }
                Integer mapped = parseVanillaDimensionToken(token);
                if (mapped == null) {
                    diagnostics.rejectedProperty("dimension.properties:" + key);
                    throw diagnostics.reject("Unsupported dimension.properties mapping: " + key + "=" + token
                            + " (Koris supports only explicit vanilla -1/0/1 dimension mappings)");
                }
                String existing = dimToFolder.get(mapped);
                if (existing != null && !existing.equals(folder)) {
                    diagnostics.rejectedProperty("dimension.properties:" + key);
                    throw diagnostics.reject("Conflicting dimension.properties mapping for dimension "
                            + mapped + ": " + existing + " vs " + folder);
                }
                dimToFolder.put(mapped, folder);
            }
        }
        return new DimensionMapping(dimToFolder, true, wildcardFolder, destinations);
    }

    private static Integer parseVanillaDimensionToken(String rawToken) {
        String token = rawToken.trim().toLowerCase(Locale.ROOT);
        switch (token) {
            case "0":
            case "overworld":
            case "minecraft:overworld":
                return OVERWORLD;
            case "-1":
            case "nether":
            case "the_nether":
            case "minecraft:nether":
            case "minecraft:the_nether":
                return NETHER;
            case "1":
            case "end":
            case "the_end":
            case "minecraft:end":
            case "minecraft:the_end":
                return THE_END;
            default:
                return null;
        }
    }

    public static Selection selectProgramSet(int dimension, String dimensionName, String providerClass,
                                             DimensionMapping mapping,
                                             Set<String> rootEntries,
                                             Map<String, Set<String>> dimensionEntries,
                                             PackDiagnostics diagnostics) throws IOException {
        if (!isVanillaDimension(dimension)) {
            throw diagnostics.reject("Unsupported dimension " + dimension + " (" + dimensionName
                    + ", provider=" + providerClass + "); Koris supports only vanilla dimensions -1, 0, 1");
        }
        for (String destination : mapping.destinations) {
            if (!dimensionEntries.containsKey(destination)) {
                throw diagnostics.reject("Missing dimension.properties destination: " + destination);
            }
        }
        String folder = mapping.folderFor(dimension);
        Set<String> dimFiles = dimensionEntries.get(folder);
        if (dimFiles != null && (mapping.fromProperties || !dimFiles.isEmpty())) {
            return new Selection(dimension, folder, folder + "/", dimFiles, false, true);
        }
        if (rootEntries != null && !rootEntries.isEmpty()) {
            return new Selection(dimension, "root", "", rootEntries, true, true);
        }
        boolean anyVanillaPresent = false;
        for (Map.Entry<String, Set<String>> entry : dimensionEntries.entrySet()) {
            if (isVanillaFolder(entry.getKey()) && !entry.getValue().isEmpty()) {
                anyVanillaPresent = true;
                break;
            }
        }
        if (anyVanillaPresent) {
            return new Selection(dimension, null, "", Collections.emptySet(), false, false);
        }
        throw new IOException("Missing shader source: final.vsh");
    }

    public static final class DimensionMapping {
        public static final DimensionMapping DEFAULT = new DimensionMapping(Collections.emptyMap(), false);

        public final Map<Integer, String> dimToFolder;
        public final boolean fromProperties;
        public final String wildcardFolder;
        public final Set<String> destinations;

        DimensionMapping(Map<Integer, String> dimToFolder, boolean fromProperties) {
            this(dimToFolder, fromProperties, null, Collections.emptySet());
        }

        DimensionMapping(Map<Integer, String> dimToFolder, boolean fromProperties,
                         String wildcardFolder, Set<String> destinations) {
            this.dimToFolder = Collections.unmodifiableMap(new LinkedHashMap<>(dimToFolder));
            this.fromProperties = fromProperties;
            this.wildcardFolder = wildcardFolder;
            this.destinations = Collections.unmodifiableSet(new TreeSet<>(destinations));
        }

        public String folderFor(int dimension) {
            String mapped = dimToFolder.get(dimension);
            return mapped != null ? mapped : fromProperties ? wildcardFolder : defaultFolder(dimension);
        }
    }

    public static final class Selection {
        public final int dimension;
        public final String programSetName;
        public final String directoryPrefix;
        public final Set<String> entries;
        public final boolean fallbackToRoot;
        public final boolean present;

        Selection(int dimension, String programSetName, String directoryPrefix,
                  Set<String> entries, boolean fallbackToRoot, boolean present) {
            this.dimension = dimension;
            this.programSetName = programSetName;
            this.directoryPrefix = directoryPrefix;
            this.entries = Collections.unmodifiableSet(new LinkedHashSet<>(entries));
            this.fallbackToRoot = fallbackToRoot;
            this.present = present;
        }
    }
}

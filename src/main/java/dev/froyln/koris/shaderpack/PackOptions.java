package dev.froyln.koris.shaderpack;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Shader pack option discovery, deduplication/conflict detection, profile inheritance,
 * pre-preprocessing source substitution, external persistence, and menu metadata.
 */
public final class PackOptions {
    public static final int MAX_PERSIST_BYTES = 256 * 1024;
    private static final Pattern PROGRAM_DISABLE_TARGET = Pattern.compile(
            "^(?:(world(?:-1|0|1))/)?([A-Za-z_][A-Za-z0-9_]*)$");
    private static final Pattern RESERVED_NAME = Pattern.compile(
            "MC_.*|IRIS_FEATURE_.*|__.*|GL_.*");
    private static final Pattern DEF_VALUE = Pattern.compile(
            "^(\\s*)#\\s*define\\s+([A-Za-z_]\\w*)\\s+([^\\s/][^\\n]*?)\\s*//\\s*\\[([^\\]]+)\\](.*)$");
    private static final Pattern DEF_BOOL = Pattern.compile(
            "^(\\s*)(//\\s*)?#\\s*define\\s+([A-Za-z_]\\w*)(\\s*(?://.*)?)?$");
    private static final Pattern CONST_VALUE = Pattern.compile(
            "^(\\s*)const\\s+(int|float|bool)\\s+([A-Za-z_]\\w*)\\s*=\\s*([^;]+);\\s*//\\s*\\[([^\\]]+)\\](.*)$");
    private static final Pattern CONST_BOOL_BARE = Pattern.compile(
            "^(\\s*)const\\s+bool\\s+([A-Za-z_]\\w*)\\s*=\\s*(true|false)\\s*;(\\s*(?://.*)?)?$");
    private static final Pattern IDENT = Pattern.compile("[A-Za-z_]\\w*");

    private static final Set<String> KNOWN_CONST_BOOL_OPTIONS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "shadowHardwareFiltering", "shadowHardwareFiltering0", "shadowHardwareFiltering1",
            "generateShadowMipmap", "generateShadowColorMipmap",
            "shadowtexMipmap", "shadowtex0Mipmap", "shadowtex1Mipmap",
            "shadowcolor0Mipmap", "shadowColor0Mipmap", "shadowcolor1Mipmap", "shadowColor1Mipmap",
            "shadowtexNearest", "shadowtex0Nearest", "shadow0MinMagNearest",
            "shadowtex1Nearest", "shadow1MinMagNearest",
            "shadowcolor0Nearest", "shadowColor0Nearest", "shadowColor0MinMagNearest",
            "shadowcolor1Nearest", "shadowColor1Nearest", "shadowColor1MinMagNearest"
    )));

    public final Map<String, OptionDef> options;
    public final Map<String, ProfileDef> profiles;
    public final Selection selection;
    public final Map<String, String> effectiveValues;
    public final Set<String> profileDisabledPrograms;
    public final String activeProfile;
    public final MenuModel menu;
    public final Map<String, String> lang;

    private PackOptions(Map<String, OptionDef> options, Map<String, ProfileDef> profiles,
                        Selection selection, Map<String, String> effectiveValues,
                        Set<String> profileDisabledPrograms, String activeProfile,
                        MenuModel menu, Map<String, String> lang) {
        this.options = Collections.unmodifiableMap(options);
        this.profiles = Collections.unmodifiableMap(profiles);
        this.selection = selection;
        this.effectiveValues = Collections.unmodifiableMap(effectiveValues);
        this.profileDisabledPrograms = Collections.unmodifiableSet(profileDisabledPrograms);
        this.activeProfile = activeProfile;
        this.menu = menu;
        this.lang = Collections.unmodifiableMap(lang);
    }

    public static PackOptions empty() {
        return new PackOptions(Collections.emptyMap(), Collections.emptyMap(),
                Selection.DEFAULT, Collections.emptyMap(), Collections.emptySet(), null,
                MenuModel.empty(), Collections.emptyMap());
    }

    public enum Kind {
        DEFINE_BOOL,
        DEFINE_VALUE,
        CONST_BOOL,
        CONST_INT,
        CONST_FLOAT;

        public boolean isBoolean() {
            return this == DEFINE_BOOL || this == CONST_BOOL;
        }
    }

    public static final class OptionDef {
        public final String name;
        public final Kind kind;
        public final String defaultValue;
        public final List<String> allowedValues;
        public final String firstSource;
        public final int firstLine;
        public final boolean conditional;

        OptionDef(String name, Kind kind, String defaultValue, List<String> allowedValues,
                  String firstSource, int firstLine, boolean conditional) {
            this.name = name;
            this.kind = kind;
            this.defaultValue = defaultValue;
            this.allowedValues = Collections.unmodifiableList(new ArrayList<>(allowedValues));
            this.firstSource = firstSource;
            this.firstLine = firstLine;
            this.conditional = conditional;
        }

        public boolean isBoolean() {
            return kind.isBoolean();
        }

        public boolean isValidValue(String value) {
            return value != null && allowedValues.contains(value);
        }

        public boolean compatibleWith(OptionDef other) {
            return kind == other.kind
                    && defaultValue.equals(other.defaultValue)
                    && allowedValues.equals(other.allowedValues);
        }

        public String nextValue(String current, int delta) {
            int idx = allowedValues.indexOf(current);
            if (idx < 0) {
                idx = allowedValues.indexOf(defaultValue);
            }
            if (idx < 0) {
                return defaultValue;
            }
            int size = allowedValues.size();
            int next = ((idx + delta) % size + size) % size;
            return allowedValues.get(next);
        }
    }

    public static final class ProfileDef {
        public final String name;
        public final Map<String, String> values;
        public final Set<String> disabledPrograms;

        ProfileDef(String name, Map<String, String> values, Set<String> disabledPrograms) {
            this.name = name;
            this.values = Collections.unmodifiableMap(new LinkedHashMap<>(values));
            this.disabledPrograms = Collections.unmodifiableSet(new LinkedHashSet<>(disabledPrograms));
        }
    }

    public static final class Selection {
        public static final Selection DEFAULT = new Selection(null, Collections.emptyMap());

        public final String profile;
        public final Map<String, String> overrides;

        public Selection(String profile, Map<String, String> overrides) {
            String trimmed = profile == null ? null : profile.trim();
            this.profile = (trimmed == null || trimmed.isEmpty()) ? null : trimmed;
            Map<String, String> copy = new LinkedHashMap<>();
            if (overrides != null) {
                for (Map.Entry<String, String> entry : overrides.entrySet()) {
                    if (entry.getKey() != null && entry.getValue() != null) {
                        copy.put(entry.getKey().trim(), entry.getValue().trim());
                    }
                }
            }
            this.overrides = Collections.unmodifiableMap(copy);
        }

        public boolean isEmpty() {
            return profile == null && overrides.isEmpty();
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) return true;
            if (!(other instanceof Selection)) return false;
            Selection that = (Selection) other;
            return (profile == null ? that.profile == null : profile.equals(that.profile))
                    && overrides.equals(that.overrides);
        }

        @Override
        public int hashCode() {
            return (profile == null ? 0 : profile.hashCode() * 31) + overrides.hashCode();
        }

        @Override
        public String toString() {
            return "Selection{profile=" + profile + ", overrides=" + overrides + "}";
        }
    }

    public static Map<String, OptionDef> discover(Map<String, String> rawSources) throws IOException {
        Map<String, OptionDef> discovered = new LinkedHashMap<>();
        List<String> paths = new ArrayList<>(rawSources.keySet());
        Collections.sort(paths);
        for (String path : paths) {
            String text = rawSources.get(path);
            if (text == null || text.isEmpty()) {
                continue;
            }
            scanSource(path, text, discovered);
        }
        return Collections.unmodifiableMap(discovered);
    }

    private static void scanSource(String path, String text, Map<String, OptionDef> discovered) throws IOException {
        String normalized = ShaderPreprocessor.normalizeText(text);
        String[] lines = normalized.split("\n", -1);
        boolean inBlock = false;
        int condDepth = 0;
        for (int idx = 0; idx < lines.length; idx++) {
            String line = lines[idx];
            int lineNum = idx + 1;
            boolean startedInBlock = inBlock;
            ShaderPreprocessor.ScannedLine scanned = ShaderPreprocessor.scanLine(line, inBlock);
            inBlock = scanned.nextInBlock;
            if (startedInBlock) {
                continue;
            }
            String trimmed = scanned.stripped.trim();
            if (trimmed.matches("^#\\s*(?:if|ifdef|ifndef)\\b.*")) {
                condDepth++;
                continue;
            }
            if (trimmed.matches("^#\\s*endif\\b.*")) {
                condDepth = Math.max(0, condDepth - 1);
                continue;
            }
            OptionDef found = parseOptionLine(line, path, lineNum, condDepth > 0);
            if (found == null) {
                continue;
            }
            OptionDef existing = discovered.get(found.name);
            if (existing == null) {
                discovered.put(found.name, found);
            } else if (!existing.compatibleWith(found)) {
                if (existing.kind == found.kind
                        && existing.defaultValue.equals(found.defaultValue)
                        && existing.firstSource.equals(found.firstSource)) {
                    java.util.LinkedHashSet<String> merged = new java.util.LinkedHashSet<>(existing.allowedValues);
                    merged.addAll(found.allowedValues);
                    discovered.put(found.name, new OptionDef(existing.name, existing.kind,
                            existing.defaultValue, new ArrayList<>(merged), existing.firstSource, existing.firstLine,
                            existing.conditional && found.conditional));
                } else {
                    throw new IOException("Conflicting shader option '" + found.name + "': "
                            + existing.firstSource + ":" + existing.firstLine + " (" + existing.kind + "=" + existing.defaultValue
                            + " " + existing.allowedValues + ") vs "
                            + found.firstSource + ":" + found.firstLine + " (" + found.kind + "=" + found.defaultValue
                            + " " + found.allowedValues + ")");
                }
            } else if (existing.conditional && !found.conditional) {
                discovered.put(found.name, found);
            }
        }
    }

    private static OptionDef parseOptionLine(String line, String path, int lineNum, boolean conditional) throws IOException {
        Matcher dv = DEF_VALUE.matcher(line);
        if (dv.matches()) {
            String name = dv.group(2);
            if (isReserved(name)) {
                return null;
            }
            String defVal = dv.group(3).trim();
            List<String> allowed = parseAllowedValues(dv.group(4), defVal, path, lineNum, name);
            return new OptionDef(name, Kind.DEFINE_VALUE, defVal, allowed, path, lineNum, conditional);
        }
        Matcher cv = CONST_VALUE.matcher(line);
        if (cv.matches()) {
            String type = cv.group(2);
            String name = cv.group(3);
            if (isReserved(name)) {
                return null;
            }
            String defVal = cv.group(4).trim();
            Kind kind = type.equals("int") ? Kind.CONST_INT
                    : (type.equals("float") ? Kind.CONST_FLOAT : Kind.CONST_BOOL);
            List<String> allowed = parseAllowedValues(cv.group(5), defVal, path, lineNum, name);
            return new OptionDef(name, kind, defVal, allowed, path, lineNum, conditional);
        }
        Matcher cb = CONST_BOOL_BARE.matcher(line);
        if (cb.matches()) {
            String name = cb.group(2);
            if (KNOWN_CONST_BOOL_OPTIONS.contains(name)) {
                return new OptionDef(name, Kind.CONST_BOOL, cb.group(3),
                        Arrays.asList("false", "true"), path, lineNum, conditional);
            }
        }
        Matcher db = DEF_BOOL.matcher(line);
        if (db.matches()) {
            String name = db.group(3);
            if (isReserved(name)) {
                return null;
            }
            boolean enabled = db.group(2) == null;
            return new OptionDef(name, Kind.DEFINE_BOOL, enabled ? "true" : "false",
                    Arrays.asList("false", "true"), path, lineNum, conditional);
        }
        return null;
    }

    private static boolean isReserved(String name) {
        return RESERVED_NAME.matcher(name).matches();
    }

    private static List<String> parseAllowedValues(String bracketBody, String defaultValue,
                                                   String path, int lineNum, String name) throws IOException {
        List<String> values = new ArrayList<>();
        for (String tok : bracketBody.trim().split("\\s+")) {
            if (!tok.isEmpty() && !values.contains(tok)) {
                values.add(tok);
            }
        }
        if (values.isEmpty()) {
            throw new IOException("Shader source " + path + ":" + lineNum
                    + ": empty allowed values list for option " + name);
        }
        if (!values.contains(defaultValue)) {
            values.add(0, defaultValue);
        }
        return values;
    }

    /**
     * Substitutes resolved option values into raw source text before preprocessing,
     * preserving exact line counts so SourceMap line numbers remain 1:1.
     */
    public static String substitute(String rawSource, Map<String, OptionDef> options,
                                    Map<String, String> effectiveValues) {
        if (rawSource == null || rawSource.isEmpty() || effectiveValues.isEmpty()) {
            return rawSource;
        }
        String normalized = ShaderPreprocessor.normalizeText(rawSource);
        String[] lines = normalized.split("\n", -1);
        int count = lines.length;
        boolean trailingNewline = normalized.endsWith("\n");
        if (trailingNewline && count > 0 && lines[count - 1].isEmpty()) {
            count--;
        }
        StringBuilder out = new StringBuilder(normalized.length() + 64);
        boolean inBlock = false;
        for (int i = 0; i < count; i++) {
            String line = lines[i];
            boolean startedInBlock = inBlock;
            ShaderPreprocessor.ScannedLine scanned = ShaderPreprocessor.scanLine(line, inBlock);
            inBlock = scanned.nextInBlock;
            String emitted = startedInBlock ? line : substituteLine(line, options, effectiveValues);
            out.append(emitted);
            if (i + 1 < count || trailingNewline) {
                out.append('\n');
            }
        }
        return out.toString();
    }

    private static String substituteLine(String line, Map<String, OptionDef> options,
                                         Map<String, String> effectiveValues) {
        Matcher dv = DEF_VALUE.matcher(line);
        if (dv.matches()) {
            String name = dv.group(2);
            OptionDef def = options.get(name);
            String val = effectiveValues.get(name);
            if (def != null && def.kind == Kind.DEFINE_VALUE && val != null) {
                return dv.group(1) + "#define " + name + " " + val + " //[" + dv.group(4) + "]" + dv.group(5);
            }
            return line;
        }
        Matcher cv = CONST_VALUE.matcher(line);
        if (cv.matches()) {
            String name = cv.group(3);
            OptionDef def = options.get(name);
            String val = effectiveValues.get(name);
            if (def != null && val != null && (def.kind == Kind.CONST_INT || def.kind == Kind.CONST_FLOAT || def.kind == Kind.CONST_BOOL)) {
                return cv.group(1) + "const " + cv.group(2) + " " + name + " = " + val + "; //[" + cv.group(5) + "]" + cv.group(6);
            }
            return line;
        }
        Matcher cb = CONST_BOOL_BARE.matcher(line);
        if (cb.matches()) {
            String name = cb.group(2);
            OptionDef def = options.get(name);
            String val = effectiveValues.get(name);
            if (def != null && def.kind == Kind.CONST_BOOL && val != null) {
                String tail = cb.group(4) == null ? "" : cb.group(4);
                return cb.group(1) + "const bool " + name + " = " + val + ";" + tail;
            }
            return line;
        }
        Matcher db = DEF_BOOL.matcher(line);
        if (db.matches()) {
            String name = db.group(3);
            OptionDef def = options.get(name);
            String val = effectiveValues.get(name);
            if (def != null && def.kind == Kind.DEFINE_BOOL && val != null) {
                String tail = db.group(4) == null ? "" : db.group(4);
                boolean enable = "true".equals(val);
                return db.group(1) + (enable ? "#define " : "//#define ") + name + tail;
            }
            return line;
        }
        return line;
    }

    public static Map<String, ProfileDef> parseProfiles(String preprocessedProperties,
                                                        Map<String, OptionDef> options,
                                                        Set<String> availablePrograms,
                                                        PackDiagnostics diagnostics) throws IOException {
        Properties props = new Properties();
        props.load(new StringReader(preprocessedProperties));
        Map<String, List<String>> rawProfiles = new LinkedHashMap<>();
        for (String key : orderedPropertyKeys(preprocessedProperties, props)) {
            if (!key.startsWith("profile.")) {
                continue;
            }
            String profileName = key.substring("profile.".length()).trim();
            if (profileName.isEmpty()) {
                throw diagnostics.reject("Empty shader profile name");
            }
            String val = props.getProperty(key, "").trim();
            List<String> tokens = new ArrayList<>();
            if (!val.isEmpty()) {
                for (String tok : val.split("\\s+")) {
                    if (!tok.isEmpty()) {
                        tokens.add(tok);
                    }
                }
            }
            rawProfiles.put(profileName, tokens);
        }
        Set<String> inventory = availablePrograms == null ? Collections.emptySet() : availablePrograms;
        Map<String, ProfileDef> resolved = new LinkedHashMap<>();
        for (String name : rawProfiles.keySet()) {
            resolveProfile(name, rawProfiles, options, inventory, resolved, new ArrayDeque<>(), diagnostics);
        }
        return Collections.unmodifiableMap(resolved);
    }

    private static ProfileDef resolveProfile(String name, Map<String, List<String>> rawProfiles,
                                             Map<String, OptionDef> options, Set<String> availablePrograms,
                                             Map<String, ProfileDef> resolved,
                                             Deque<String> stack, PackDiagnostics diagnostics) throws IOException {
        ProfileDef existing = resolved.get(name);
        if (existing != null) {
            return existing;
        }
        if (stack.contains(name)) {
            StringBuilder chain = new StringBuilder();
            boolean started = false;
            for (String s : stack) {
                if (s.equals(name)) started = true;
                if (started) {
                    if (chain.length() > 0) chain.append(" -> ");
                    chain.append(s);
                }
            }
            chain.append(" -> ").append(name);
            throw diagnostics.reject("Shader profile inheritance cycle: " + chain);
        }
        List<String> tokens = rawProfiles.get(name);
        if (tokens == null) {
            throw diagnostics.reject("Unknown shader profile: " + name);
        }
        stack.addLast(name);
        Map<String, String> values = new LinkedHashMap<>();
        Set<String> disabledPrograms = new LinkedHashSet<>();
        for (String tok : tokens) {
            if (tok.startsWith("profile.")) {
                String parentName = tok.substring("profile.".length()).trim();
                if (!rawProfiles.containsKey(parentName)) {
                    throw diagnostics.reject("Unknown parent shader profile '" + parentName + "' in profile '" + name + "'");
                }
                ProfileDef parent = resolveProfile(parentName, rawProfiles, options, availablePrograms, resolved, stack, diagnostics);
                values.putAll(parent.values);
                disabledPrograms.addAll(parent.disabledPrograms);
            } else if (tok.startsWith("!program.")) {
                String stage = tok.substring("!program.".length()).trim();
                validateProgramDisableTarget(name, tok, stage, availablePrograms, diagnostics);
                disabledPrograms.add(stage);
            } else if (tok.startsWith("program.") && tok.endsWith(".enabled=false")) {
                String stage = tok.substring("program.".length(), tok.length() - ".enabled=false".length()).trim();
                validateProgramDisableTarget(name, tok, stage, availablePrograms, diagnostics);
                disabledPrograms.add(stage);
            } else if (tok.startsWith("!")) {
                String optName = tok.substring(1);
                OptionDef def = options.get(optName);
                if (def == null) {
                    throw diagnostics.reject("Unknown shader option '" + optName + "' in profile '" + name + "'");
                }
                if (!def.isBoolean()) {
                    throw diagnostics.reject("Cannot negate non-boolean shader option '" + optName + "' in profile '" + name + "'");
                }
                values.put(optName, "false");
            } else if (tok.indexOf('=') > 0) {
                int eq = tok.indexOf('=');
                String optName = tok.substring(0, eq).trim();
                String optVal = tok.substring(eq + 1).trim();
                OptionDef def = options.get(optName);
                if (def == null) {
                    throw diagnostics.reject("Unknown shader option '" + optName + "' in profile '" + name + "'");
                }
                if (!def.isValidValue(optVal)) {
                    if (def.kind == Kind.DEFINE_BOOL || def.kind == Kind.CONST_BOOL
                            || !optVal.matches("[A-Za-z0-9_.-]+")) {
                        throw diagnostics.reject("Invalid value '" + optVal + "' for shader option '" + optName
                                + "' in profile '" + name + "' (allowed: " + def.allowedValues + ")");
                    }
                }
                values.put(optName, optVal);
            } else {
                OptionDef def = options.get(tok);
                if (def == null) {
                    throw diagnostics.reject("Unknown shader option '" + tok + "' in profile '" + name + "'");
                }
                if (!def.isBoolean()) {
                    throw diagnostics.reject("Missing value for non-boolean shader option '" + tok + "' in profile '" + name + "'");
                }
                values.put(tok, "true");
            }
        }
        stack.removeLast();
        ProfileDef def = new ProfileDef(name, values, disabledPrograms);
        resolved.put(name, def);
        return def;
    }

    private static void validateProgramDisableTarget(String profileName, String token, String target,
                                                     Set<String> availablePrograms,
                                                     PackDiagnostics diagnostics) throws IOException {
        if (!PROGRAM_DISABLE_TARGET.matcher(target).matches()) {
            throw diagnostics.reject("Invalid program disable target in profile '" + profileName + "': " + token
                    + " (expected !program.<stage> or !program.<world-1|world0|world1>/<stage>)");
        }
        if (!availablePrograms.contains(target)) {
            throw diagnostics.reject("Unknown program disable target in profile '" + profileName + "': " + token
                    + " (not found in pack program inventory)");
        }
    }

    /**
     * Applies a single option edit while retaining any active profile as the base for overrides
     * so profile program disables and non-overridden profile values remain intact.
     */
    public static Selection applyOptionEdit(PackOptions options, Selection current, String name, String value) {
        PackOptions opts = options == null ? empty() : options;
        Selection sel = current == null ? Selection.DEFAULT : current;
        OptionDef def = opts.options.get(name);
        if (def == null || !def.isValidValue(value)) {
            return sel;
        }
        String baseProfile = sel.profile;
        String baseValue = def.defaultValue;
        if (baseProfile != null) {
            ProfileDef prof = opts.profiles.get(baseProfile);
            if (prof != null && prof.values.containsKey(name)) {
                baseValue = prof.values.get(name);
            }
        }
        Map<String, String> nextOverrides = new LinkedHashMap<>(sel.overrides);
        if (value.equals(baseValue)) {
            nextOverrides.remove(name);
        } else {
            nextOverrides.put(name, value);
        }
        return new Selection(baseProfile, nextOverrides);
    }

    /**
     * Resolves option values in strict default -> profile -> user precedence order.
     */
    public static PackOptions resolve(Map<String, OptionDef> options, Map<String, ProfileDef> profiles,
                                      Selection rawSelection, MenuModel menu, Map<String, String> lang,
                                      PackDiagnostics diagnostics) throws IOException {
        Selection selection = rawSelection == null ? Selection.DEFAULT : rawSelection;
        Map<String, String> effective = new LinkedHashMap<>();
        // 1. Defaults
        for (OptionDef def : options.values()) {
            effective.put(def.name, def.defaultValue);
        }
        // 2. Profile
        Set<String> disabledPrograms = new LinkedHashSet<>();
        String activeProfile = null;
        if (selection.profile != null) {
            ProfileDef prof = profiles.get(selection.profile);
            if (prof == null) {
                throw diagnostics.reject("Unknown shader profile: " + selection.profile);
            }
            effective.putAll(prof.values);
            disabledPrograms.addAll(prof.disabledPrograms);
            activeProfile = prof.name;
        }
        // 3. User overrides
        for (Map.Entry<String, String> entry : selection.overrides.entrySet()) {
            String optName = entry.getKey();
            String optVal = entry.getValue();
            OptionDef def = options.get(optName);
            if (def == null) {
                throw diagnostics.reject("Unknown shader option: " + optName);
            }
            if (!def.isValidValue(optVal)) {
                throw diagnostics.reject("Invalid value '" + optVal + "' for shader option '" + optName
                        + "' (allowed: " + def.allowedValues + ")");
            }
            effective.put(optName, optVal);
        }
        // If no explicit profile selected, detect if effective values match a declared profile.
        if (activeProfile == null && !profiles.isEmpty() && !selection.overrides.isEmpty()) {
            activeProfile = matchProfile(profiles, effective);
        }
        return new PackOptions(options, profiles, selection, effective, disabledPrograms, activeProfile, menu, lang);
    }

    public static String matchProfile(Map<String, ProfileDef> profiles, Map<String, String> effective) {
        for (ProfileDef prof : profiles.values()) {
            if (prof.values.isEmpty()) {
                continue;
            }
            boolean match = true;
            for (Map.Entry<String, String> entry : prof.values.entrySet()) {
                if (!entry.getValue().equals(effective.get(entry.getKey()))) {
                    match = false;
                    break;
                }
            }
            if (match) {
                return prof.name;
            }
        }
        return null;
    }

    public static Map<String, String> defaultOptionDefines(Map<String, OptionDef> options,
                                                           Map<String, String> effectiveValues) {
        Map<String, String> defs = new LinkedHashMap<>();
        for (OptionDef def : options.values()) {
            if (def.conditional) {
                continue;
            }
            String val = effectiveValues.getOrDefault(def.name, def.defaultValue);
            if (def.kind == Kind.DEFINE_BOOL) {
                if ("true".equals(val)) {
                    defs.put(def.name, "");
                }
            } else if (def.kind == Kind.DEFINE_VALUE) {
                defs.put(def.name, val);
            }
        }
        return defs;
    }

    public boolean isProgramDisabledByProfile(String stageName, String dimPrefix) {
        if (profileDisabledPrograms.isEmpty()) {
            return false;
        }
        if (dimPrefix != null && !dimPrefix.isEmpty()) {
            String qualified = dimPrefix.endsWith("/") ? dimPrefix + stageName : dimPrefix + "/" + stageName;
            if (profileDisabledPrograms.contains(qualified)) {
                return true;
            }
        }
        return profileDisabledPrograms.contains(stageName);
    }

    public static MenuModel parseMenu(String preprocessedProperties, Map<String, OptionDef> options,
                                      Map<String, ProfileDef> profiles, PackDiagnostics diagnostics) throws IOException {
        Properties props = new Properties();
        props.load(new StringReader(preprocessedProperties));
        Set<String> sliders = new LinkedHashSet<>();
        String slidersRaw = props.getProperty("sliders", "").trim();
        if (!slidersRaw.isEmpty()) {
            for (String tok : slidersRaw.split("\\s+")) {
                if (!tok.isEmpty() && !tok.equals("<empty>")) {
                    sliders.add(tok);
                }
            }
        }

        int mainColumns = parseColumnCount(props.getProperty("screen.columns"), "screen.columns", diagnostics);
        Map<String, ScreenDef> subScreens = new LinkedHashMap<>();
        Map<String, Integer> subColumns = new LinkedHashMap<>();
        for (String key : props.stringPropertyNames()) {
            if (key.startsWith("screen.") && key.endsWith(".columns") && key.length() > "screen..columns".length()) {
                String subName = key.substring("screen.".length(), key.length() - ".columns".length());
                subColumns.put(subName, parseColumnCount(props.getProperty(key), key, diagnostics));
            }
        }

        Set<String> placedOptions = new LinkedHashSet<>();
        for (String key : orderedPropertyKeys(preprocessedProperties, props)) {
            if (key.startsWith("screen.") && !key.endsWith(".columns")) {
                String subName = key.substring("screen.".length());
                List<ScreenElement> elements = parseScreenTokens(props.getProperty(key, ""), options, sliders, placedOptions);
                int cols = subColumns.getOrDefault(subName, 2);
                subScreens.put(subName, new ScreenDef(subName, cols, elements));
            }
        }

        ScreenDef mainScreen;
        if (props.containsKey("screen")) {
            List<ScreenElement> elements = parseScreenTokens(props.getProperty("screen", ""), options, sliders, placedOptions);
            // Expand '*' placeholder if present
            elements = expandWildcard(elements, options, sliders, placedOptions);
            mainScreen = new ScreenDef("", mainColumns, elements);
        } else {
            List<ScreenElement> auto = new ArrayList<>();
            if (!profiles.isEmpty()) {
                auto.add(new ScreenElement(ElementType.PROFILE, "<profile>"));
            }
            for (OptionDef def : options.values()) {
                ElementType type = sliders.contains(def.name) && def.allowedValues.size() > 1
                        ? ElementType.SLIDER : ElementType.OPTION;
                auto.add(new ScreenElement(type, def.name));
            }
            mainScreen = new ScreenDef("", mainColumns, auto);
        }

        return new MenuModel(mainScreen, subScreens, sliders);
    }

    private static int parseColumnCount(String raw, String key, PackDiagnostics diagnostics) throws IOException {
        if (raw == null || raw.trim().isEmpty()) {
            return 2;
        }
        try {
            int cols = Integer.parseInt(raw.trim());
            if (cols < 1 || cols > 6) {
                throw diagnostics.reject("Invalid column count for " + key + ": " + raw);
            }
            return cols;
        } catch (NumberFormatException e) {
            throw diagnostics.reject("Invalid column count for " + key + ": " + raw);
        }
    }

    private static List<ScreenElement> parseScreenTokens(String raw, Map<String, OptionDef> options,
                                                         Set<String> sliders, Set<String> placedOptions) {
        List<ScreenElement> out = new ArrayList<>();
        String trimmed = raw == null ? "" : raw.trim();
        if (trimmed.isEmpty()) {
            return out;
        }
        for (String tok : trimmed.split("\\s+")) {
            if (tok.isEmpty()) continue;
            if (tok.equals("<empty>")) {
                out.add(new ScreenElement(ElementType.EMPTY, ""));
            } else if (tok.equals("<profile>")) {
                out.add(new ScreenElement(ElementType.PROFILE, "<profile>"));
            } else if (tok.equals("*")) {
                out.add(new ScreenElement(ElementType.WILDCARD, "*"));
            } else if (tok.startsWith("[") && tok.endsWith("]") && tok.length() > 2) {
                out.add(new ScreenElement(ElementType.SUBSCREEN, tok.substring(1, tok.length() - 1)));
            } else if (options.containsKey(tok)) {
                placedOptions.add(tok);
                OptionDef def = options.get(tok);
                ElementType type = sliders.contains(tok) && def.allowedValues.size() > 1
                        ? ElementType.SLIDER : ElementType.OPTION;
                out.add(new ScreenElement(type, tok));
            } else {
                out.add(new ScreenElement(ElementType.INFO, tok));
            }
        }
        return out;
    }

    private static List<ScreenElement> expandWildcard(List<ScreenElement> elements, Map<String, OptionDef> options,
                                                      Set<String> sliders, Set<String> placedOptions) {
        List<ScreenElement> out = new ArrayList<>();
        for (ScreenElement el : elements) {
            if (el.type == ElementType.WILDCARD) {
                for (OptionDef def : options.values()) {
                    if (!placedOptions.contains(def.name)) {
                        ElementType type = sliders.contains(def.name) && def.allowedValues.size() > 1
                                ? ElementType.SLIDER : ElementType.OPTION;
                        out.add(new ScreenElement(type, def.name));
                    }
                }
            } else {
                out.add(el);
            }
        }
        return out;
    }

    public static Map<String, String> parseLang(String text) {
        if (text == null || text.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<String, String> map = new LinkedHashMap<>();
        String normalized = ShaderPreprocessor.normalizeText(text);
        for (String raw : normalized.split("\n")) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            int eq = line.indexOf('=');
            if (eq > 0) {
                String k = line.substring(0, eq).trim();
                String v = line.substring(eq + 1).trim();
                map.put(k, v);
            }
        }
        return Collections.unmodifiableMap(map);
    }

    public String optionLabel(String name) {
        String label = lang.get("option." + name);
        return label != null && !label.isEmpty() ? label : name;
    }

    public String valueLabel(String optionName, String value) {
        String label = lang.get("value." + optionName + "." + value);
        if (label != null && !label.isEmpty()) {
            return label;
        }
        OptionDef def = options.get(optionName);
        if (def != null && def.isBoolean()) {
            return "true".equals(value) ? "ON" : "OFF";
        }
        return value;
    }

    public String screenLabel(String screenName) {
        String label = lang.get("screen." + screenName);
        return label != null && !label.isEmpty() ? label : screenName;
    }

    public String profileLabel(String profileName) {
        if (profileName == null) {
            return "Custom";
        }
        String label = lang.get("profile." + profileName);
        return label != null && !label.isEmpty() ? label : profileName;
    }

    // --- External persistence keyed by pack identity (never edits pack archive bytes) ---

    public static Path optionsFile(Path configDir, String packName) throws IOException {
        if (packName == null || packName.isEmpty() || packName.equals(".") || packName.equals("..")
                || packName.contains("/") || packName.contains("\\")) {
            throw new IOException("Invalid shader pack identity: " + packName);
        }
        return configDir.resolve("koris-options").resolve(packKey(packName) + ".properties");
    }

    public static String packKey(String packName) {
        StringBuilder safe = new StringBuilder();
        for (int i = 0; i < packName.length() && safe.length() < 48; i++) {
            char c = packName.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '-' || c == '_' || c == '.') {
                safe.append(c);
            } else {
                safe.append('_');
            }
        }
        if (safe.length() == 0) {
            safe.append("pack");
        }
        return safe.toString() + "_" + sha256Hex(packName).substring(0, 16);
    }

    private static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                hex.append(String.format(Locale.ROOT, "%02x", b & 0xFF));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    public static Selection readSelection(Path configDir, String packName) throws IOException {
        Path file = optionsFile(configDir, packName);
        return readSelectionFromFile(file);
    }

    public static byte[] readBoundedBytes(Path file) throws IOException {
        if (Files.size(file) > MAX_PERSIST_BYTES) {
            throw new IOException("Koris shader options file is too large: " + file.getFileName());
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (InputStream in = Files.newInputStream(file)) {
            byte[] buf = new byte[4096];
            int read;
            int total = 0;
            while ((read = in.read(buf)) != -1) {
                total += read;
                if (total > MAX_PERSIST_BYTES) {
                    throw new IOException("Koris shader options file is too large: " + file.getFileName());
                }
                out.write(buf, 0, read);
            }
        }
        return out.toByteArray();
    }

    public static void writeBytesAtomically(Path file, byte[] bytes) throws IOException {
        if (bytes.length > MAX_PERSIST_BYTES) {
            throw new IOException("Koris shader options exceed size limit");
        }
        Path parent = file.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Path temporary = Files.createTempFile(parent, "koris-opt-", ".tmp");
        try {
            Files.write(temporary, bytes);
            Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    public static Selection readSelectionFromFile(Path file) throws IOException {
        byte[] raw;
        try {
            raw = readBoundedBytes(file);
        } catch (NoSuchFileException e) {
            return Selection.DEFAULT;
        }
        String text = new String(raw, StandardCharsets.UTF_8);
        Properties props = new Properties();
        props.load(new StringReader(text));
        String profile = props.getProperty("koris.profile");
        if (profile != null) {
            profile = profile.trim();
            if (profile.isEmpty()) {
                profile = null;
            }
        }
        Map<String, String> overrides = new TreeMap<>();
        for (String key : props.stringPropertyNames()) {
            if (key.startsWith("option.")) {
                String optName = key.substring("option.".length()).trim();
                if (!optName.isEmpty()) {
                    overrides.put(optName, props.getProperty(key, "").trim());
                }
            }
        }
        return new Selection(profile, overrides);
    }

    public static void writeSelection(Path configDir, String packName, Selection selection) throws IOException {
        Path file = optionsFile(configDir, packName);
        writeSelectionToFile(file, packName, selection);
    }

    public static void writeSelectionToFile(Path file, String packName, Selection selection) throws IOException {
        Selection sel = selection == null ? Selection.DEFAULT : selection;
        StringBuilder sb = new StringBuilder();
        sb.append("# Koris external shader pack options (do not edit pack archive)\n");
        sb.append("koris.pack=").append(escapePropertyValue(packName == null ? "" : packName)).append('\n');
        if (sel.profile != null) {
            sb.append("koris.profile=").append(escapePropertyValue(sel.profile)).append('\n');
        }
        TreeMap<String, String> sorted = new TreeMap<>(sel.overrides);
        for (Map.Entry<String, String> entry : sorted.entrySet()) {
            sb.append("option.").append(entry.getKey()).append('=')
                    .append(escapePropertyValue(entry.getValue())).append('\n');
        }
        writeBytesAtomically(file, sb.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static String escapePropertyValue(String value) {
        return value.replace("\\", "\\\\").replace("\n", "\\n").replace("\r", "\\r");
    }

    private static List<String> orderedPropertyKeys(String preprocessed, Properties props) {
        List<String> ordered = new ArrayList<>();
        for (String raw : preprocessed.split("\\R")) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("!")) {
                continue;
            }
            int eq = line.indexOf('=');
            if (eq > 0) {
                String k = line.substring(0, eq).trim();
                if (props.containsKey(k) && !ordered.contains(k)) {
                    ordered.add(k);
                }
            }
        }
        for (String k : props.stringPropertyNames()) {
            if (!ordered.contains(k)) {
                ordered.add(k);
            }
        }
        return ordered;
    }

    public enum ElementType {
        EMPTY, PROFILE, SUBSCREEN, OPTION, SLIDER, INFO, WILDCARD
    }

    public static final class ScreenElement {
        public final ElementType type;
        public final String target;

        ScreenElement(ElementType type, String target) {
            this.type = type;
            this.target = target;
        }
    }

    public static final class ScreenDef {
        public final String name;
        public final int columns;
        public final List<ScreenElement> elements;

        ScreenDef(String name, int columns, List<ScreenElement> elements) {
            this.name = name;
            this.columns = columns;
            this.elements = Collections.unmodifiableList(new ArrayList<>(elements));
        }
    }

    public static final class MenuModel {
        public final ScreenDef mainScreen;
        public final Map<String, ScreenDef> subScreens;
        public final Set<String> sliders;

        MenuModel(ScreenDef mainScreen, Map<String, ScreenDef> subScreens, Set<String> sliders) {
            this.mainScreen = mainScreen;
            this.subScreens = Collections.unmodifiableMap(new LinkedHashMap<>(subScreens));
            this.sliders = Collections.unmodifiableSet(new LinkedHashSet<>(sliders));
        }

        static MenuModel empty() {
            return new MenuModel(new ScreenDef("", 2, Collections.emptyList()),
                    Collections.emptyMap(), Collections.emptySet());
        }
    }
}

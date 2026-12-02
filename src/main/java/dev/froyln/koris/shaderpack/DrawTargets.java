package dev.froyln.koris.shaderpack;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class DrawTargets {
    public static final int MAX_TARGETS = 32;
    private static final int MAX_ATTACHMENTS = 8;
    private static final Pattern TARGETS = Pattern.compile("(DRAWBUFFERS|RENDERTARGETS)\\s*:\\s*([^*/\\r\\n]+)");

    private DrawTargets() {
    }

    public static int[] read(String pass, String source) {
        return read(pass, source, ShaderPreprocessor.defaultSystemDefines());
    }

    public static int[] read(String pass, String source, Map<String, String> systemDefines) {
        String active = ShaderPreprocessor.preprocessGlsl(source, systemDefines);
        int[] targets = null;
        Matcher declaration = TARGETS.matcher(active);
        while (declaration.find()) {
            // OptiFine/Iris semantics: the last active DRAWBUFFERS/RENDERTARGETS directive wins.
            targets = parse(pass, declaration.group(1), declaration.group(2).trim());
        }
        return targets == null ? new int[] {0} : targets;
    }

    private static int[] parse(String pass, String directive, String value) {
        int[] targets;
        if (directive.equals("RENDERTARGETS")) {
            if (!value.matches("(?:[0-9]{1,2}|N|none)(?:\\s*,\\s*(?:[0-9]{1,2}|N|none)){0,7}")) {
                throw new IllegalStateException(pass + " requires unsupported draw targets: " + value);
            }
            String[] parts = value.split("\\s*,\\s*");
            targets = new int[parts.length];
            for (int i = 0; i < parts.length; i++) {
                targets[i] = parts[i].equals("N") || parts[i].equals("none") ? -1 : Integer.parseInt(parts[i]);
            }
        } else {
            if (!value.matches("[0-9N]{1," + MAX_ATTACHMENTS + "}")) {
                throw new IllegalStateException(pass + " requires unsupported draw targets: " + value);
            }
            targets = new int[value.length()];
            for (int i = 0; i < value.length(); i++) {
                targets[i] = value.charAt(i) == 'N' ? -1 : value.charAt(i) - '0';
            }
        }
        int used = 0;
        for (int target : targets) {
            if (target == -1) continue;
            if (target < 0 || target >= MAX_TARGETS) {
                throw new IllegalStateException(pass + " requires unsupported draw target " + target);
            }
            int flag = 1 << target;
            if ((used & flag) != 0) {
                throw new IllegalStateException(pass + " declares duplicate draw target " + target);
            }
            used |= flag;
        }
        return targets;
    }
}

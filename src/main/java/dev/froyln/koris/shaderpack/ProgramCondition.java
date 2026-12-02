package dev.froyln.koris.shaderpack;

import java.io.IOException;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class ProgramCondition {
    private static final Pattern NAME = Pattern.compile("[A-Za-z_]\\w*");
    private static final Pattern DIRECTIVE = Pattern.compile(
            "^\\s*#\\s*(define|undef|if|ifdef|ifndef|endif)\\b(?:\\s+([A-Za-z_]\\w*))?.*$");

    private final String expression;
    private final Set<String> enabled = new HashSet<>();
    private final Set<String> conditional = new HashSet<>();
    private int index;

    ProgramCondition(String expression) {
        this.expression = expression;
    }

    boolean evaluate(String vertex, String fragment) throws IOException {
        enabled.clear();
        conditional.clear();
        index = 0;
        scan(vertex);
        scan(fragment);
        return evaluateParsed();
    }

    boolean evaluate(Map<String, String> vertexDefines, Map<String, String> fragmentDefines) throws IOException {
        enabled.clear();
        conditional.clear();
        index = 0;
        if (vertexDefines != null) {
            enabled.addAll(vertexDefines.keySet());
        }
        if (fragmentDefines != null) {
            enabled.addAll(fragmentDefines.keySet());
        }
        return evaluateParsed();
    }

    private boolean evaluateParsed() throws IOException {
        boolean result = or(0, true);
        if (!expression.substring(index).trim().isEmpty()) {
            throw new IOException("Unexpected program condition token: " + expression.substring(index));
        }
        return result;
    }

    private void scan(String source) {
        if (source == null || source.isEmpty()) {
            return;
        }
        String normalized = ShaderPreprocessor.normalizeText(source);
        String[] lines = normalized.split("\n", -1);
        int nesting = 0;
        boolean inBlock = false;
        int i = 0;
        while (i < lines.length) {
            StringBuilder logical = new StringBuilder(lines[i]);
            while (logical.length() > 0 && logical.charAt(logical.length() - 1) == '\\' && i + 1 < lines.length) {
                logical.setLength(logical.length() - 1);
                i++;
                logical.append(lines[i]);
            }
            i++;
            ShaderPreprocessor.ScannedLine scanned = ShaderPreprocessor.scanLine(logical.toString(), inBlock);
            inBlock = scanned.nextInBlock;
            Matcher directive = DIRECTIVE.matcher(scanned.stripped);
            if (!directive.matches()) {
                continue;
            }
            String command = directive.group(1);
            String name = directive.group(2);
            if (command.startsWith("if")) {
                nesting++;
            } else if (command.equals("endif")) {
                nesting = Math.max(0, nesting - 1);
            } else if (name != null) {
                if (nesting != 0) {
                    conditional.add(name);
                } else if (command.equals("define")) {
                    enabled.add(name);
                } else {
                    enabled.remove(name);
                }
            }
        }
    }

    private boolean or(int depth, boolean eval) throws IOException {
        boolean result = and(depth, eval);
        while (take("||")) {
            boolean rhs = and(depth, eval && !result);
            result = result || rhs;
        }
        return result;
    }

    private boolean and(int depth, boolean eval) throws IOException {
        boolean result = operand(depth, eval);
        while (take("&&")) {
            boolean rhs = operand(depth, eval && result);
            result = result && rhs;
        }
        return result;
    }

    private boolean operand(int depth, boolean eval) throws IOException {
        if (depth > 24) {
            throw new IOException("Program condition nesting limit");
        }
        if (take("!")) {
            return !operand(depth + 1, eval);
        }
        if (take("(")) {
            boolean result = or(depth + 1, eval);
            if (!take(")")) {
                throw new IOException("Missing closing parenthesis in program condition");
            }
            return result;
        }
        skipWs();
        Matcher matcher = NAME.matcher(expression);
        matcher.region(index, expression.length());
        if (!matcher.lookingAt()) {
            throw new IOException("Expected shader option in program condition");
        }
        index = matcher.end();
        String name = matcher.group();
        if (conditional.contains(name)) {
            throw new IOException("Program condition references a conditional shader option: " + name);
        }
        if (!eval) {
            return false;
        }
        return name.equals("true") || (!name.equals("false") && enabled.contains(name));
    }

    private void skipWs() {
        while (index < expression.length() && Character.isWhitespace(expression.charAt(index))) {
            index++;
        }
    }

    private boolean take(String token) {
        skipWs();
        if (!expression.startsWith(token, index)) {
            return false;
        }
        index += token.length();
        return true;
    }
}

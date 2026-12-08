package dev.froyln.koris.render;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

final class TargetPlan {
    final Map<String, Map<Integer, Boolean>> flips = new LinkedHashMap<>();
    final Map<String, float[]> viewports = new LinkedHashMap<>();
    final String[][] sizes = new String[ColorTargets.COUNT][];
    private final boolean[] alternate = new boolean[ColorTargets.COUNT];

    TargetPlan(Map<String, String> properties) {
        for (Map.Entry<String, String> entry : properties.entrySet()) {
            String key = entry.getKey(), value = entry.getValue();
            String[] parts = value.trim().split("\\s+");
            if (key.startsWith("flip.")) {
                String[] names = key.substring(5).split("\\.");
                if (names.length != 2 || !names[0].matches("(?:setup|begin|prepare|deferred|composite)(?:(?:[1-9][0-9]?)|_pre)?")
                        || !(value.equals("true") || value.equals("false"))) fail(key, value);
                int target = target(names[1]);
                flips.computeIfAbsent(names[0], ignored -> new LinkedHashMap<>()).put(target, Boolean.parseBoolean(value));
            } else if (key.startsWith("size.buffer.")) {
                int target = target(key.substring(12));
                if (parts.length != 2) fail(key, value);
                validateDimension(parts[0]);
                validateDimension(parts[1]);
                sizes[target] = parts;
            } else if (key.matches("scale\\.(?:setup|begin|prepare|deferred|composite)(?:[1-9][0-9]?)?")) {
                if (parts.length != 1 && parts.length != 3) fail(key, value);
                float scale = number(parts[0]), x = parts.length == 3 ? number(parts[1]) : 0,
                        y = parts.length == 3 ? number(parts[2]) : 0;
                if (scale <= 0 || scale > 1 || x < 0 || y < 0 || x + scale > 1 || y + scale > 1) fail(key, value);
                viewports.put(key.substring(6), new float[] {scale, x, y});
            } else fail(key, value);
        }
    }

    static int target(String name) {
        String[] aliases = {"gcolor", "gdepth", "gnormal", "composite", "gaux1", "gaux2", "gaux3", "gaux4"};
        for (int i = 0; i < aliases.length; i++) if (aliases[i].equals(name)) return i;
        if (!name.matches("colortex(?:[0-9]|[12][0-9]|3[01])")) throw new IllegalStateException("Invalid color target: " + name);
        return Integer.parseInt(name.substring(8));
    }

    static float number(String value) {
        try {
            float result = Float.parseFloat(value);
            if (Float.isFinite(result)) return result;
        } catch (NumberFormatException ignored) { }
        throw new IllegalStateException("Invalid target number: " + value);
    }

    static int dimension(String text, int extent, int limit) {
        double result;
        if (text.matches("[0-9]+")) {
            try { result = Long.parseLong(text); }
            catch (NumberFormatException e) { throw new IllegalStateException("Invalid target size: " + text, e); }
        } else result = Math.floor(number(text) * extent);
        if (result < 1 || result > limit) throw new IllegalStateException("Target size exceeds limits: " + text);
        return (int) result;
    }

    private static void validateDimension(String text) {
        if (text.matches("[0-9]+")) dimension(text, 1, Integer.MAX_VALUE);
        else if (number(text) <= 0) throw new IllegalStateException("Invalid relative target size: " + text);
    }

    int width(int target, int extent, int limit) { return sizes[target] == null ? extent : dimension(sizes[target][0], extent, limit); }
    int height(int target, int extent, int limit) { return sizes[target] == null ? extent : dimension(sizes[target][1], extent, limit); }
    boolean alternate(int target) { return alternate[target]; }
    void reset() { Arrays.fill(alternate, false); }

    boolean hasPreFlip(String group) {
        Map<Integer, Boolean> settings = flips.get(group + "_pre");
        return settings != null && settings.containsValue(Boolean.TRUE);
    }

    void preFlip(String group) {
        Map<Integer, Boolean> settings = flips.get(group + "_pre");
        if (settings != null) settings.forEach((target, flip) -> { if (flip) alternate[target] = !alternate[target]; });
    }

    void finish(String name, int[] outputs) {
        Map<Integer, Boolean> settings = flips.get(name);
        int flippedMask = 0;
        for (int target : outputs) {
            if (target >= 0 && (settings == null || !Boolean.FALSE.equals(settings.get(target)))) {
                alternate[target] = !alternate[target];
                flippedMask |= (1 << target);
            }
        }
        if (settings != null) {
            final int alreadyFlipped = flippedMask;
            settings.forEach((target, flip) -> {
                if (flip && (alreadyFlipped & (1 << target)) == 0) {
                    alternate[target] = !alternate[target];
                }
            });
        }
    }

    static void validateOutputs(int[] outputs, int slots) {
        if (outputs.length > slots) throw new IllegalStateException("Draw slots exceed GPU limit: " + outputs.length + " > " + slots);
        int mask = 0;
        for (int target : outputs) {
            if (target == -1) continue;
            if (target < 0 || target >= ColorTargets.COUNT || (mask & (1 << target)) != 0)
                throw new IllegalStateException("Invalid/duplicate draw target: " + target);
            mask |= 1 << target;
        }
    }

    private static void fail(String key, String value) { throw new IllegalStateException("Invalid target property " + key + "=" + value); }
}

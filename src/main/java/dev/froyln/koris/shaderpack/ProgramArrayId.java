package dev.froyln.koris.shaderpack;

/**
 * Numbered fullscreen raster pass families (0..99, where index 0 omits numeric suffix).
 */
public enum ProgramArrayId {
    SETUP("setup", 100),
    BEGIN("begin", 100),
    SHADOWCOMP("shadowcomp", 100),
    PREPARE("prepare", 100),
    DEFERRED("deferred", 100),
    COMPOSITE("composite", 100);

    public final String prefix;
    public final int maxCount;

    ProgramArrayId(String prefix, int maxCount) {
        this.prefix = prefix;
        this.maxCount = maxCount;
    }

    public String stageName(int index) {
        if (index < 0 || index >= maxCount) {
            throw new IllegalArgumentException("Stage index out of range 0.." + (maxCount - 1) + ": " + index);
        }
        return index == 0 ? prefix : prefix + index;
    }

    public static ParsedArrayStage parseStageName(String stageName) {
        if (stageName == null || stageName.isEmpty()) {
            return null;
        }
        for (ProgramArrayId id : values()) {
            if (stageName.equals(id.prefix)) {
                return new ParsedArrayStage(id, 0);
            }
            if (stageName.startsWith(id.prefix)) {
                String suffix = stageName.substring(id.prefix.length());
                if (suffix.isEmpty() || suffix.charAt(0) == '0') {
                    return null;
                }
                for (int i = 0; i < suffix.length(); i++) {
                    char c = suffix.charAt(i);
                    if (c < '0' || c > '9') {
                        return null;
                    }
                }
                if (suffix.length() > 2) {
                    return null;
                }
                int index = Integer.parseInt(suffix);
                if (index >= 1 && index < id.maxCount) {
                    return new ParsedArrayStage(id, index);
                }
                return null;
            }
        }
        return null;
    }

    public static final class ParsedArrayStage {
        public final ProgramArrayId arrayId;
        public final int index;

        ParsedArrayStage(ProgramArrayId arrayId, int index) {
            this.arrayId = arrayId;
            this.index = index;
        }
    }
}

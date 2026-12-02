package dev.froyln.koris.shaderpack;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class SourceMap {
    private static final Pattern MESA_ERROR = Pattern.compile("(?:^|\\s|ERROR:\\s*)\\d+:(\\d+)(?:\\(\\d+\\))?\\s*:");
    private static final Pattern NVIDIA_ERROR = Pattern.compile("(?:^|\\s)\\d+\\((\\d+)\\)\\s*:");
    private static final Pattern GENERIC_LINE = Pattern.compile("\\bline\\s+(\\d+)\\b", Pattern.CASE_INSENSITIVE);

    private final List<String> files;
    private final int[] fileIds;
    private final int[] originalLines;

    private SourceMap(List<String> files, int[] fileIds, int[] originalLines) {
        this.files = Collections.unmodifiableList(files);
        this.fileIds = fileIds;
        this.originalLines = originalLines;
    }

    public static SourceMap identity(String file, String source) {
        String[] lines = source.split("\n", -1);
        int count = lines.length;
        int[] fileIds = new int[count];
        int[] origLines = new int[count];
        for (int i = 0; i < count; i++) {
            fileIds[i] = 0;
            origLines[i] = i + 1;
        }
        return new SourceMap(Collections.singletonList(file), fileIds, origLines);
    }

    public static MappedSource of(String file, String source) {
        return new MappedSource(source, identity(file, source));
    }

    public int lineCount() {
        return originalLines.length;
    }

    public Origin resolve(int emittedLine) {
        if (originalLines.length == 0) {
            return null;
        }
        int idx = emittedLine - 1;
        if (idx < 0) {
            idx = 0;
        } else if (idx >= originalLines.length) {
            idx = originalLines.length - 1;
        }
        int fid = fileIds[idx];
        if (fid < 0 || fid >= files.size()) {
            return null;
        }
        return new Origin(files.get(fid), originalLines[idx]);
    }

    public static String formatCompilerError(String stageName, String driverLog, SourceMap map) {
        String cleaned = driverLog == null ? "Unknown GLSL compile error" : driverLog.trim();
        if (cleaned.isEmpty()) {
            cleaned = "Unknown GLSL compile error";
        }
        if (map == null || map.lineCount() == 0) {
            return stageName + ": " + cleaned;
        }
        String[] logLines = cleaned.split("\\R");
        Origin firstOrigin = null;
        String firstDetail = null;
        StringBuilder mapped = new StringBuilder();
        for (String raw : logLines) {
            String line = raw.trim();
            if (line.isEmpty()) {
                continue;
            }
            int emittedLine = extractLineNumber(line);
            Origin origin = emittedLine > 0 ? map.resolve(emittedLine) : null;
            if (firstOrigin == null && origin != null) {
                firstOrigin = origin;
                firstDetail = line;
            }
            if (mapped.length() > 0) {
                mapped.append(" | ");
            }
            if (origin != null) {
                mapped.append(origin).append(" (").append(stageName).append("): ").append(line);
            } else {
                mapped.append(stageName).append(": ").append(line);
            }
        }
        if (firstOrigin != null && mapped.length() > 0) {
            if (logLines.length == 1) {
                return mapped.toString();
            }
            return firstOrigin + " (" + stageName + "): " + firstDetail
                    + (mapped.length() > firstDetail.length() ? " [" + mapped + "]" : "");
        }
        return stageName + ": " + cleaned;
    }

    public static int extractLineNumber(String logLine) {
        Matcher m = MESA_ERROR.matcher(logLine);
        if (m.find()) {
            return parsePositiveInt(m.group(1));
        }
        m = NVIDIA_ERROR.matcher(logLine);
        if (m.find()) {
            return parsePositiveInt(m.group(1));
        }
        m = GENERIC_LINE.matcher(logLine);
        if (m.find()) {
            return parsePositiveInt(m.group(1));
        }
        return -1;
    }

    private static int parsePositiveInt(String digits) {
        try {
            int v = Integer.parseInt(digits);
            return v > 0 ? v : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    public static final class Origin {
        public final String file;
        public final int line;

        public Origin(String file, int line) {
            this.file = file;
            this.line = line;
        }

        @Override
        public String toString() {
            return line > 0 ? file + ":" + line : file;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof Origin)) return false;
            Origin other = (Origin) o;
            return line == other.line && file.equals(other.file);
        }

        @Override
        public int hashCode() {
            return 31 * file.hashCode() + line;
        }
    }

    public static final class MappedSource {
        public final String source;
        public final SourceMap sourceMap;

        public MappedSource(String source, SourceMap sourceMap) {
            this.source = source;
            this.sourceMap = sourceMap;
        }
    }

    public static final class Builder {
        private final StringBuilder text = new StringBuilder();
        private final List<String> files = new ArrayList<>();
        private final Map<String, Integer> fileIndex = new HashMap<>();
        private int[] fileIds = new int[64];
        private int[] origLines = new int[64];
        private int count;

        private int intern(String file) {
            String key = file == null ? "<generated>" : file;
            Integer existing = fileIndex.get(key);
            if (existing != null) {
                return existing;
            }
            int id = files.size();
            files.add(key);
            fileIndex.put(key, id);
            return id;
        }

        private void pushLine(int fileId, int origLine) {
            if (count == fileIds.length) {
                int next = fileIds.length * 2;
                fileIds = Arrays.copyOf(fileIds, next);
                origLines = Arrays.copyOf(origLines, next);
            }
            fileIds[count] = fileId;
            origLines[count] = origLine;
            count++;
        }

        public Builder appendLine(String line, String file, int origLine) {
            text.append(line).append('\n');
            pushLine(intern(file), origLine);
            return this;
        }

        public Builder appendLine(String line, Origin origin) {
            return appendLine(line, origin == null ? "<generated>" : origin.file, origin == null ? 0 : origin.line);
        }

        public Builder appendRawLine(String line, boolean withNewline, Origin origin) {
            text.append(line);
            if (withNewline) {
                text.append('\n');
            }
            pushLine(intern(origin == null ? "<generated>" : origin.file), origin == null ? 0 : origin.line);
            return this;
        }

        public Builder appendBlock(String block, Origin origin) {
            String[] lines = block.split("\n", -1);
            int fid = intern(origin == null ? "<generated>" : origin.file);
            int ln = origin == null ? 0 : origin.line;
            for (int i = 0; i < lines.length; i++) {
                text.append(lines[i]);
                if (i + 1 < lines.length) {
                    text.append('\n');
                }
                pushLine(fid, ln);
            }
            return this;
        }

        public int textLength() {
            return text.length();
        }

        public MappedSource build() {
            return new MappedSource(text.toString(),
                    new SourceMap(new ArrayList<>(files), Arrays.copyOf(fileIds, count), Arrays.copyOf(origLines, count)));
        }
    }
}

package dev.froyln.koris.render;

import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL43;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.LinkedHashMap;
import java.util.Map;

public final class StorageBuffers {
    private static final long MAX_SSBO_BYTES = 128L * 1024L * 1024L;

    public static final class Spec {
        public final int index;
        public final long sizeBytes;
        public final boolean relative;
        public final float scaleX;
        public final float scaleY;

        public Spec(int index, long sizeBytes, boolean relative, float scaleX, float scaleY) {
            this.index = index;
            this.sizeBytes = sizeBytes;
            this.relative = relative;
            this.scaleX = scaleX;
            this.scaleY = scaleY;
        }

        public static Spec parse(int index, String value) throws IOException {
            if (index < 0 || index > 31) {
                throw new IOException("bufferObject index out of range 0..31: " + index);
            }
            String[] p = value.trim().split("\\s+");
            if (p.length == 1) {
                long size;
                try {
                    size = Long.parseLong(p[0]);
                } catch (NumberFormatException e) {
                    throw new IOException("Invalid bufferObject." + index + " size: " + value, e);
                }
                if (size < 4 || size > MAX_SSBO_BYTES) {
                    throw new IOException("bufferObject." + index + " size out of bounds: " + size);
                }
                return new Spec(index, size, false, 1.0f, 1.0f);
            }
            if (p.length >= 3) {
                try {
                    long elemSize = Long.parseLong(p[0]);
                    float sx = Float.parseFloat(p[1]);
                    float sy = Float.parseFloat(p[2]);
                    if (elemSize < 1 || !Float.isFinite(sx) || !Float.isFinite(sy) || sx <= 0 || sy <= 0) {
                        throw new IOException("Invalid relative bufferObject." + index + ": " + value);
                    }
                    return new Spec(index, elemSize, true, sx, sy);
                } catch (NumberFormatException e) {
                    throw new IOException("Invalid relative bufferObject." + index + ": " + value, e);
                }
            }
            throw new IOException("Invalid bufferObject." + index + " syntax: " + value);
        }
    }

    private static final class Entry {
        final Spec spec;
        int handle;
        long allocatedBytes;

        Entry(Spec spec) {
            this.spec = spec;
        }
    }

    private final Map<Integer, Entry> buffers = new LinkedHashMap<>();
    private int lastViewW;
    private int lastViewH;

    public StorageBuffers(Map<Integer, Spec> specs) {
        if (specs != null) {
            for (Spec s : specs.values()) {
                buffers.put(s.index, new Entry(s));
            }
        }
    }

    public boolean isEmpty() {
        return buffers.isEmpty();
    }

    public int handleFor(int index) {
        Entry e = buffers.get(index);
        return e == null ? 0 : e.handle;
    }

    public long sizeFor(int index) {
        Entry e = buffers.get(index);
        return e == null ? 0L : e.allocatedBytes;
    }

    public void ensureAllocated(int viewW, int viewH) {
        if (buffers.isEmpty()) {
            return;
        }
        boolean resized = (viewW != lastViewW || viewH != lastViewH);
        lastViewW = viewW;
        lastViewH = viewH;
        long total = 0L;
        for (Entry e : buffers.values()) {
            long bytes = e.spec.relative
                    ? e.spec.sizeBytes * Math.max(1L, (long) Math.ceil(viewW * e.spec.scaleX))
                    * Math.max(1L, (long) Math.ceil(viewH * e.spec.scaleY))
                    : e.spec.sizeBytes;
            total += bytes;
            if (bytes <= 0 || bytes > MAX_SSBO_BYTES || total > MAX_SSBO_BYTES * 2L) {
                throw new IllegalStateException("SSBO memory budget exceeded for bufferObject." + e.spec.index);
            }
            if (e.handle == 0 || (e.spec.relative && resized && bytes != e.allocatedBytes)) {
                if (e.handle == 0) {
                    e.handle = GL15.glGenBuffers();
                }
                e.allocatedBytes = bytes;
                GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, e.handle);
                ByteBuffer zeros = BufferUtils.createByteBuffer((int) bytes);
                GL15.glBufferData(GL43.GL_SHADER_STORAGE_BUFFER, zeros, GL15.GL_DYNAMIC_DRAW);
                GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, 0);
            }
        }
    }

    public void bindAll() {
        for (Entry e : buffers.values()) {
            if (e.handle != 0) {
                GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, e.spec.index, e.handle);
            }
        }
    }

    public void delete() {
        for (Entry e : buffers.values()) {
            if (e.handle != 0) {
                GL15.glDeleteBuffers(e.handle);
                e.handle = 0;
            }
        }
    }
}

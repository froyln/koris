package dev.froyln.koris.render;

import dev.froyln.koris.shaderpack.DrawTargets;
import dev.froyln.koris.shaderpack.ProgramArrayId;
import dev.froyln.koris.shaderpack.ProgramId;
import dev.froyln.koris.shaderpack.ProgramSet;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Pure, GL-free legacy raster stage schedule and runtime per-frame trace model.
 */
public final class PassPlan {
    public enum Phase {
        SETUP,
        BEGIN,
        PREPARE,
        SHADOW,
        SHADOWCOMP,
        GEOMETRY_OPAQUE,
        DEFERRED,
        GEOMETRY_TRANSLUCENT,
        COMPOSITE,
        FINAL,
        HUD
    }

    public static final PassPlan EMPTY = new PassPlan(
            null, false,
            Collections.emptyList(), Collections.emptyList(), Collections.emptyList(),
            null, Collections.emptyList(), Collections.emptyList(), Collections.emptyList(), null);

    public final String programSetName;
    public final boolean prepareBeforeShadow;
    public final List<PassStep> setupPasses;
    public final List<PassStep> beginPasses;
    public final List<PassStep> preparePasses;
    public final PassStep shadowPass;
    public final List<PassStep> shadowCompPasses;
    public final List<PassStep> deferredPasses;
    public final List<PassStep> compositePasses;
    public final PassStep finalPass;

    private PassPlan(String programSetName, boolean prepareBeforeShadow,
                     List<PassStep> setupPasses, List<PassStep> beginPasses, List<PassStep> preparePasses,
                     PassStep shadowPass, List<PassStep> shadowCompPasses,
                     List<PassStep> deferredPasses, List<PassStep> compositePasses, PassStep finalPass) {
        this.programSetName = programSetName;
        this.prepareBeforeShadow = prepareBeforeShadow;
        this.setupPasses = Collections.unmodifiableList(setupPasses);
        this.beginPasses = Collections.unmodifiableList(beginPasses);
        this.preparePasses = Collections.unmodifiableList(preparePasses);
        this.shadowPass = shadowPass;
        this.shadowCompPasses = Collections.unmodifiableList(shadowCompPasses);
        this.deferredPasses = Collections.unmodifiableList(deferredPasses);
        this.compositePasses = Collections.unmodifiableList(compositePasses);
        this.finalPass = finalPass;
    }

    public static PassPlan build(ProgramSet set, Map<String, String> systemDefines) {
        if (set == null || !set.present) {
            return EMPTY;
        }
        Map<String, String> defs = systemDefines == null ? Collections.emptyMap() : systemDefines;
        List<PassStep> setup = buildArraySteps(Phase.SETUP, set.array(ProgramArrayId.SETUP), defs);
        List<PassStep> begin = buildArraySteps(Phase.BEGIN, set.array(ProgramArrayId.BEGIN), defs);
        List<PassStep> prepare = buildArraySteps(Phase.PREPARE, set.array(ProgramArrayId.PREPARE), defs);
        ProgramSet.ProgramSource shadowSrc = set.direct(ProgramId.SHADOW);
        PassStep shadow = shadowSrc == null ? null : buildNamedStep(Phase.SHADOW, shadowSrc, defs);
        // shadowcomp raster passes execute immediately after shadow when shadow is active.
        List<PassStep> shadowComp = shadow == null
                ? Collections.emptyList()
                : buildArraySteps(Phase.SHADOWCOMP, set.array(ProgramArrayId.SHADOWCOMP), defs);
        List<PassStep> deferred = buildArraySteps(Phase.DEFERRED, set.array(ProgramArrayId.DEFERRED), defs);
        List<PassStep> composite = buildArraySteps(Phase.COMPOSITE, set.array(ProgramArrayId.COMPOSITE), defs);
        ProgramSet.ProgramSource finalSrc = set.finalProgram();
        PassStep finalStep = finalSrc == null ? null : buildFinalStep(finalSrc, defs);
        return new PassPlan(set.name, set.prepareBeforeShadow,
                setup, begin, prepare, shadow, shadowComp, deferred, composite, finalStep);
    }

    private static List<PassStep> buildArraySteps(Phase phase, List<ProgramSet.ProgramSource> sources,
                                                  Map<String, String> systemDefines) {
        if (sources.isEmpty()) {
            return Collections.emptyList();
        }
        List<PassStep> steps = new ArrayList<>(sources.size());
        for (ProgramSet.ProgramSource src : sources) {
            int[] outputs = DrawTargets.read(src.name, src.fragment, systemDefines);
            Set<String> reads = extractSamplerReads(src.vertex, src.fragment, systemDefines);
            steps.add(new PassStep(phase, src.name, null, src.arrayId, src.arrayIndex,
                    src.passthrough, src.scale, outputs, reads));
        }
        return steps;
    }

    private static PassStep buildNamedStep(Phase phase, ProgramSet.ProgramSource src,
                                           Map<String, String> systemDefines) {
        int[] outputs = DrawTargets.read(src.name, src.fragment, systemDefines);
        Set<String> reads = extractSamplerReads(src.vertex, src.fragment, systemDefines);
        return new PassStep(phase, src.name, src.programId, null, -1,
                src.passthrough, src.scale, outputs, reads);
    }

    private static PassStep buildFinalStep(ProgramSet.ProgramSource src, Map<String, String> systemDefines) {
        Set<String> reads = extractSamplerReads(src.vertex, src.fragment, systemDefines);
        String name = src.passthrough ? "final (passthrough)" : "final";
        return new PassStep(Phase.FINAL, name, ProgramId.FINAL, null, -1,
                src.passthrough, 1.0f, new int[] { 0 }, reads);
    }

    /**
     * Pure GL-free frame scheduler simulation returning ordered phase events and resource reads.
     */
    public List<FrameEvent> planFrame(boolean setupNeeded) {
        return planFrame(setupNeeded, Collections.emptyList(), Collections.emptyList());
    }

    public List<FrameEvent> planFrame(boolean setupNeeded,
                                      List<ProgramId> opaqueGeometry,
                                      List<ProgramId> translucentGeometry) {
        List<FrameEvent> events = new ArrayList<>();
        if (setupNeeded) {
            for (PassStep step : setupPasses) {
                events.add(FrameEvent.ofStep(step));
            }
        }
        for (PassStep step : beginPasses) {
            events.add(FrameEvent.ofStep(step));
        }
        if (prepareBeforeShadow) {
            for (PassStep step : preparePasses) {
                events.add(FrameEvent.ofStep(step));
            }
            if (shadowPass != null) {
                events.add(FrameEvent.ofStep(shadowPass));
                for (PassStep step : shadowCompPasses) {
                    events.add(FrameEvent.ofStep(step));
                }
            }
        } else {
            if (shadowPass != null) {
                events.add(FrameEvent.ofStep(shadowPass));
                for (PassStep step : shadowCompPasses) {
                    events.add(FrameEvent.ofStep(step));
                }
            }
            for (PassStep step : preparePasses) {
                events.add(FrameEvent.ofStep(step));
            }
        }
        if (opaqueGeometry != null) {
            for (ProgramId id : opaqueGeometry) {
                events.add(new FrameEvent(Phase.GEOMETRY_OPAQUE, id.sourceName, id.sourceName,
                        new int[0], Collections.emptySet(), 0L));
            }
        }
        for (PassStep step : deferredPasses) {
            events.add(FrameEvent.ofStep(step));
        }
        if (translucentGeometry != null) {
            for (ProgramId id : translucentGeometry) {
                events.add(new FrameEvent(Phase.GEOMETRY_TRANSLUCENT, id.sourceName, id.sourceName,
                        new int[0], Collections.emptySet(), 0L));
            }
        }
        for (PassStep step : compositePasses) {
            events.add(FrameEvent.ofStep(step));
        }
        if (finalPass != null) {
            events.add(FrameEvent.ofStep(finalPass));
        }
        events.add(new FrameEvent(Phase.HUD, "hud", "vanilla", new int[0], Collections.emptySet(), 0L));
        return Collections.unmodifiableList(events);
    }

    public static Set<String> extractSamplerReads(String vertex, String fragment, Map<String, String> systemDefines) {
        return ProgramSet.extractSamplerReads(vertex, fragment, systemDefines);
    }

    public static final class PassStep {
        public final Phase phase;
        public final String name;
        public final ProgramId programId;
        public final ProgramArrayId arrayId;
        public final int arrayIndex;
        public final boolean passthrough;
        public final float scale;
        public final int[] colorOutputs;
        public final Set<String> resourceReads;

        PassStep(Phase phase, String name, ProgramId programId, ProgramArrayId arrayId, int arrayIndex,
                 boolean passthrough, float scale, int[] colorOutputs, Set<String> resourceReads) {
            this.phase = phase;
            this.name = name;
            this.programId = programId;
            this.arrayId = arrayId;
            this.arrayIndex = arrayIndex;
            this.passthrough = passthrough;
            this.scale = scale;
            this.colorOutputs = colorOutputs == null ? new int[0] : Arrays.copyOf(colorOutputs, colorOutputs.length);
            this.resourceReads = Collections.unmodifiableSet(new LinkedHashSet<>(resourceReads));
        }

        public int[] colorOutputs() {
            return Arrays.copyOf(colorOutputs, colorOutputs.length);
        }
    }

    public static final class FrameEvent {
        public final Phase phase;
        public final String name;
        public final String resolvedSource;
        public final int[] colorOutputs;
        public final Set<String> resourceReads;
        public final long cpuNanos;

        public FrameEvent(Phase phase, String name, String resolvedSource,
                          int[] colorOutputs, Set<String> resourceReads, long cpuNanos) {
            this.phase = phase;
            this.name = name;
            this.resolvedSource = resolvedSource;
            this.colorOutputs = colorOutputs == null ? new int[0] : Arrays.copyOf(colorOutputs, colorOutputs.length);
            this.resourceReads = Collections.unmodifiableSet(new LinkedHashSet<>(resourceReads));
            this.cpuNanos = cpuNanos;
        }

        static FrameEvent ofStep(PassStep step) {
            return new FrameEvent(step.phase, step.name, step.name, step.colorOutputs, step.resourceReads, 0L);
        }

        @Override
        public String toString() {
            return phase + ":" + name
                    + (resolvedSource != null && !resolvedSource.equals(name) ? "->" + resolvedSource : "")
                    + (cpuNanos > 0 ? "(" + cpuNanos + "ns)" : "");
        }
    }

    public static final class FrameTrace {
        public final long frameNumber;
        public final String packName;
        public final String programSet;
        public final int dimension;
        public final boolean prepareBeforeShadow;
        public final boolean setupExecuted;
        public final List<FrameEvent> events;

        public FrameTrace(long frameNumber, String packName, String programSet, int dimension,
                          boolean prepareBeforeShadow, boolean setupExecuted, List<FrameEvent> events) {
            this.frameNumber = frameNumber;
            this.packName = packName;
            this.programSet = programSet;
            this.dimension = dimension;
            this.prepareBeforeShadow = prepareBeforeShadow;
            this.setupExecuted = setupExecuted;
            this.events = Collections.unmodifiableList(new ArrayList<>(events));
        }

        @Override
        public String toString() {
            return "frame=" + frameNumber + ", pack=" + packName + ", set=" + programSet
                    + ", dim=" + dimension + ", prepareBeforeShadow=" + prepareBeforeShadow
                    + ", setupExecuted=" + setupExecuted + ", events=" + events;
        }
    }
}

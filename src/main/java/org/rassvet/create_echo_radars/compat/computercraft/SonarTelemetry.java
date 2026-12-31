package org.rassvet.create_echo_radars.compat.computercraft;

import org.rassvet.create_echo_radars.content.sonar.EchoSounderDepth;
import org.rassvet.create_echo_radars.content.sonar.SonarFrame;
import org.rassvet.create_echo_radars.content.sonar.SonarMonitorSnapshot;
import org.rassvet.create_echo_radars.content.sonar.SonarReturn;
import org.rassvet.create_echo_radars.content.sonar.SonarType;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Bounded, relative measurements from the monitor's existing immutable frames. */
final class SonarTelemetry {
    static final int DEFAULT_SAMPLES = 16;
    static final int MAX_SAMPLES = 64;

    private SonarFrame depthFrame;
    private int depthRange;
    private float depth;

    static SonarFrame latest(SonarMonitorSnapshot snapshot) {
        if (snapshot == null || snapshot.dry()) return null;
        var frames = snapshot.frames();
        for (int i = frames.size() - 1; i >= 0; i--) {
            SonarFrame frame = frames.get(i);
            // A timed-out scan can have a completion tick without a complete set of rays.
            if (frame.completedTick() > 0 && frame.complete()) return frame;
        }
        return null;
    }

    static String state(SonarMonitorSnapshot snapshot, SonarFrame frame, boolean powered) {
        if (snapshot == null) return "waiting";
        if (snapshot.dry()) return "dry";
        if (!powered) return "no_rotation";
        return frame == null ? "waiting" : "ready";
    }

    float depth(SonarMonitorSnapshot snapshot, SonarFrame frame) {
        if (snapshot == null || snapshot.dry() || snapshot.sonarType() != SonarType.ECHO_SOUNDER_A
                || frame == null) return Float.NaN;
        if (depthFrame != frame || depthRange != snapshot.range()) {
            depthFrame = frame;
            depthRange = snapshot.range();
            depth = EchoSounderDepth.fromFrames(List.of(frame), depthRange);
        }
        return depth;
    }

    static Map<String, Object> ping(SonarFrame frame, int range, long now, int limit) {
        List<SonarReturn> hits = frame.returns();
        int count = Math.clamp(limit, 0, Math.min(MAX_SAMPLES, hits.size()));
        List<Map<String, Object>> samples = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            // Samples span the entire beam-sorted frame, even when only a few are requested.
            int index = count == 1 ? hits.size() / 2 : (int) ((long) i * (hits.size() - 1) / (count - 1));
            SonarReturn hit = hits.get(index);
            samples.add(Map.of("distance", hit.normalizedDistance() * range,
                    "bearing", hit.bearingDegrees(), "elevation", hit.elevationDegrees(),
                    "intensity", hit.intensity()));
        }
        return Map.of("epoch", frame.epoch(), "completedTick", frame.completedTick(),
                "ageTicks", Math.max(0, now - frame.completedTick()), "range", range,
                "total", hits.size(), "samples", samples);
    }
}

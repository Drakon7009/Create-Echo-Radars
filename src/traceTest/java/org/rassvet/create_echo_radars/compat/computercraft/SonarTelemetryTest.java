package org.rassvet.create_echo_radars.compat.computercraft;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import org.rassvet.create_echo_radars.content.sonar.SonarFrame;
import org.rassvet.create_echo_radars.content.sonar.SonarMonitorSnapshot;
import org.rassvet.create_echo_radars.content.sonar.SonarReturn;
import org.rassvet.create_echo_radars.content.sonar.SonarType;

import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class SonarTelemetryTest {
    @Test
    void selectsTheLastCompletePingAndNeverReportsADryOrTimedOutOne() {
        var first = frame(1, 100, true, 2);
        var latest = frame(2, 110, true, 3);
        var timeout = frame(3, 120, false, 1);
        var active = frame(4, 0, false, 4);
        var snapshot = snapshot(false, first, latest, timeout, active);
        assertSame(latest, SonarTelemetry.latest(snapshot));
        assertNull(SonarTelemetry.latest(null));
        assertNull(SonarTelemetry.latest(snapshot(false, timeout, active)));
        assertNull(SonarTelemetry.latest(snapshot(true, latest)));
        assertEquals("dry", SonarTelemetry.state(snapshot(true), null, false));
        assertEquals("no_rotation", SonarTelemetry.state(snapshot, latest, false));
        assertEquals("waiting", SonarTelemetry.state(snapshot(false), null, true));
        assertEquals("ready", SonarTelemetry.state(snapshot, latest, true));
    }

    @Test
    void samplesSpanTheFrameAndExposeOnlyRelativeMeasurements() {
        var frame = frame(3, 30, true, 1001);
        var ping = SonarTelemetry.ping(frame, 100, 35, 3);
        assertEquals(1001, ping.get("total"));
        assertEquals(5L, ping.get("ageTicks"));
        assertEquals(0L, SonarTelemetry.ping(frame, 100, 0, 0).get("ageTicks"));
        List<?> samples = (List<?>) ping.get("samples");
        assertEquals(3, samples.size());
        assertEquals(-50f, ((Map<?, ?>) samples.getFirst()).get("bearing"));
        assertEquals(Map.of("bearing", 0f, "elevation", 0f, "intensity", 0.75f, "distance", 25f),
                samples.get(1));
        assertEquals(50f, ((Map<?, ?>) samples.getLast()).get("bearing"));
        assertEquals(samples.get(1), ((List<?>) SonarTelemetry.ping(frame, 100, 35, 1).get("samples")).getFirst());
        assertEquals(64, ((List<?>) SonarTelemetry.ping(frame, 100, 35, Integer.MAX_VALUE).get("samples")).size());
        assertEquals(List.of(), SonarTelemetry.ping(frame, 100, 35, 0).get("samples"));
        assertEquals(List.of(), SonarTelemetry.ping(frame(5, 37, true, 0), 100, 37, 64).get("samples"));
    }

    @Test
    void depthFollowsTheLatestEchoAndDoesNotPersistWhenTheBottomDisappears() {
        var telemetry = new SonarTelemetry();
        var ping = frame(1, 10, true, 1001);
        var blank = frame(2, 20, true, 0);
        assertEquals(25f, telemetry.depth(snapshot(false, ping), ping));
        assertTrue(Float.isNaN(telemetry.depth(snapshot(false, blank), blank)));
        assertTrue(Float.isNaN(telemetry.depth(snapshot(true, ping), ping)));
        assertTrue(Float.isNaN(telemetry.depth(null, null)));
    }

    private static SonarFrame frame(int epoch, int completed, boolean complete, int count) {
        var hits = IntStream.range(0, count)
                .mapToObj(i -> new SonarReturn(i, 25, (i - 500) / 10f, 0.25f, 0.75f)).toList();
        return new SonarFrame(epoch, epoch * 10L, completed, complete, hits);
    }

    private static SonarMonitorSnapshot snapshot(boolean dry, SonarFrame... frames) {
        return new SonarMonitorSnapshot(List.of(frames), 100, 100, 60, 60, 20,
                SonarType.ECHO_SOUNDER_A, 0, 0, 1, false, false, dry,
                Vec3.ZERO, new Vec3(0, -1, 0), new Vec3(1, 0, 0), new Vec3(0, 0, -1));
    }
}

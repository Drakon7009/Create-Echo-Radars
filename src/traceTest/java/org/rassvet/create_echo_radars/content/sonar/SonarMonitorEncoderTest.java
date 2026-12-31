package org.rassvet.create_echo_radars.content.sonar;

import net.minecraft.SharedConstants;
import net.minecraft.nbt.Tag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.rassvet.create_echo_radars.compat.RadarsApi;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class SonarMonitorEncoderTest {
    @BeforeAll static void bootstrap() {
        net.neoforged.fml.loading.LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test void sharingPayloadCannotLeakEditsBetweenMonitors() {
        var encoder = new SonarMonitorEncoder();
        var first = frame(3, 5);
        var snapshot = window(first);
        var data = encoder.encode(snapshot);
        assertSame(data, encoder.encode(snapshot));
        var copy = data.entries().get(RadarsApi.SONAR);
        copy.getList("Frames", Tag.TAG_COMPOUND).getCompound(0).getIntArray("ReturnsPacked")[0] = 999;
        data.get(RadarsApi.SONAR).orElseThrow().getList("Frames", Tag.TAG_COMPOUND).clear();
        assertEquals(snapshot.save(), encoder.encode(snapshot).get(RadarsApi.SONAR).orElseThrow());
        encoder.invalidate();
        assertNotSame(data, encoder.encode(snapshot));
        var next = window(first, frame(4, 6));
        assertEquals(next.save(), encoder.encode(next).get(RadarsApi.SONAR).orElseThrow());
    }

    @Test void changingFramesInTheSameEpochAndEmptyWindowsAreNotStale() {
        var encoder = new SonarMonitorEncoder();
        var before = frame(1, 5);
        var changed = frame(1, 15);
        var pending = new SonarFrame(1, 10, 0, false, 0.6f, before.returns());
        for (var s : List.of(window(pending), window(before), window(changed), window(), window(before))) {
            var actual = encoder.encode(s).get(RadarsApi.SONAR).orElseThrow();
            assertEquals(s.save(), actual);
            assertEquals(s, SonarMonitorSnapshot.load(actual));
        }
    }

    private static SonarFrame frame(int epoch, int beam) {
        return new SonarFrame(epoch, 10, 15, true, 1,
                List.of(new SonarReturn(beam, 2, 1, .7f, .8f)), List.of(5f));
    }

    private static SonarMonitorSnapshot window(SonarFrame... frames) {
        return new SonarMonitorSnapshot(List.of(frames), 96, 60, Vec3.ZERO,
                new Vec3(0, 0, -1), new Vec3(1, 0, 0), new Vec3(0, 1, 0));
    }
}

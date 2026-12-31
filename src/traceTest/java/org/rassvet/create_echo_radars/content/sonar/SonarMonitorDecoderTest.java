package org.rassvet.create_echo_radars.content.sonar;

import com.happysg.radar.api.monitor.MonitorExtensionState;
import com.happysg.radar.api.monitor.MonitorRadarData;
import com.happysg.radar.api.monitor.MonitorRadarSnapshot;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import org.rassvet.create_echo_radars.compat.RadarsApi;
import org.rassvet.create_echo_radars.compat.SonarSourceSelector;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class SonarMonitorDecoderTest {
    @Test
    void reusesOnlyIdenticalCompletedFramesAndReadsFreshGeometry() {
        var decoder = new SonarMonitorDecoder();
        var ping = frame(3, 64);
        var live = new SonarFrame(4, 101, 0, false, .5f, ping.returns());
        var before = decoder.decode(RadarsApi.data(snapshot(List.of(frame(2, 64), ping, live), Vec3.ZERO)));
        var next = snapshot(List.of(ping, live), new Vec3(8, 2, 5));
        var after = decoder.decode(RadarsApi.data(next));
        assertEquals(next, after);
        assertSame(before.frames().get(1), after.frames().getFirst());
        assertNotSame(before.frames().get(2), after.frames().getLast());

        var changed = next.save();
        var encoded = changed.getList("Frames", Tag.TAG_COMPOUND).getCompound(0);
        encoded.getIntArray("ReturnsPacked")[0] = 123;
        var replaced = decoder.decode(payload(changed));
        assertEquals(SonarMonitorSnapshot.load(changed), replaced);
        assertNotSame(after.frames().getFirst(), replaced.frames().getFirst());
        encoded.putLong("Started", 7);
        var revised = decoder.decode(payload(changed));
        assertEquals(7, revised.frames().getFirst().startedTick());
        assertNotSame(replaced.frames().getFirst(), revised.frames().getFirst());
    }

    @Test
    void boundedToNewestEightAndSkipsOversizedFrames() {
        var decoder = new SonarMonitorDecoder();
        List<SonarFrame> frames = new ArrayList<>();
        for (int i = 1; i <= 9; i++) frames.add(frame(i, 64));
        frames.add(frame(10, 2048));
        var data = RadarsApi.data(snapshot(frames, Vec3.ZERO));
        var before = decoder.decode(data);
        var after = decoder.decode(data);
        assertEquals(before, after);
        assertNotSame(before.frames().getFirst(), after.frames().getFirst());
        assertNotSame(before.frames().getLast(), after.frames().getLast());
        for (int i = 1; i < 9; i++) assertSame(before.frames().get(i), after.frames().get(i));

        // Two frames this size exceed the combined budget, even below the count cap.
        var large = RadarsApi.data(snapshot(List.of(frame(11, 900), frame(12, 900)), Vec3.ZERO));
        before = decoder.decode(large);
        after = decoder.decode(large);
        assertNotSame(before.frames().getFirst(), after.frames().getFirst());
        assertSame(before.frames().getLast(), after.frames().getLast());
    }

    @Test
    void sourceChangesDrySignalsAndMissingDataDropHistory() {
        var selector = new SonarSourceSelector();
        var snapshot = snapshot(List.of(frame(1, 64)), Vec3.ZERO);
        var first = radar(BlockPos.ZERO, snapshot);
        var other = radar(BlockPos.ZERO.east(), snapshot);
        selector.update(List.of(first, other));
        var active = selector.snapshot();
        assertSame(active, selector.snapshot());
        selector.update(List.of(radar(BlockPos.ZERO, snapshot), other));
        assertSame(active.frames().getFirst(), selector.snapshot().frames().getFirst());
        assertTrue(selector.cycle(1));
        var switched = selector.snapshot();
        assertNotSame(active.frames().getFirst(), switched.frames().getFirst());
        selector.update(List.of(first));
        assertNotSame(switched.frames().getFirst(), selector.snapshot().frames().getFirst());
        selector.update(List.of());
        assertNull(selector.snapshot());

        var decoder = new SonarMonitorDecoder();
        var wet = RadarsApi.data(snapshot);
        var a = decoder.decode(wet);
        var dry = snapshot.save();
        dry.putBoolean("Dry", true);
        assertTrue(decoder.decode(payload(dry)).frames().isEmpty());
        var b = decoder.decode(wet);
        assertNotSame(a.frames().getFirst(), b.frames().getFirst());
        assertNull(decoder.decode(MonitorRadarData.empty()));
        assertNotSame(b.frames().getFirst(), decoder.decode(wet).frames().getFirst());
    }

    @Test
    void preservesBothHistoricalEncodingsWithoutSharingMutableNbt() {
        var decoder = new SonarMonitorDecoder();
        var tag = snapshot(List.of(frame(1, 64)), Vec3.ZERO).save();
        var first = tag.getList("Frames", Tag.TAG_COMPOUND).getCompound(0);
        var data = payload(tag);
        var decoded = decoder.decode(data);
        data.get(RadarsApi.SONAR).orElseThrow().getList("Frames", Tag.TAG_COMPOUND)
                .getCompound(0).getIntArray("ReturnsPacked")[0] = 999;
        decoded.save().getList("Frames", Tag.TAG_COMPOUND).getCompound(0).getIntArray("ReturnsPacked")[0] = 999;
        assertEquals(decoded, decoder.decode(data));
        assertEquals(0, decoder.decode(data).frames().getFirst().returns().getFirst().beam());
        first.putIntArray("ReturnsPacked", Arrays.copyOf(first.getIntArray("ReturnsPacked"), 6));
        first.remove("ReturnStride");
        assertEquals(SonarMonitorSnapshot.load(tag), decoder.decode(payload(tag)));
        var returns = new ListTag();
        returns.add(frame(1, 1).returns().getFirst().save());
        first.remove("ReturnsPacked");
        first.put("Returns", returns);
        assertEquals(SonarMonitorSnapshot.load(tag), decoder.decode(payload(tag)));
    }

    private static SonarFrame frame(int epoch, int returns) {
        return new SonarFrame(epoch, 100, 101, true, 1,
                Collections.nCopies(returns, new SonarReturn(0, 3, 2, .5f, .8f)), List.of(2f));
    }

    private static SonarMonitorSnapshot snapshot(List<SonarFrame> frames, Vec3 origin) {
        return new SonarMonitorSnapshot(frames, 96, 60, origin, new Vec3(0, 0, -1),
                new Vec3(1, 0, 0), new Vec3(0, 1, 0));
    }

    private static MonitorRadarData payload(CompoundTag tag) {
        return new MonitorRadarData(Map.of(RadarsApi.SONAR, tag));
    }

    private static MonitorRadarSnapshot radar(BlockPos pos, SonarMonitorSnapshot sonar) {
        return new MonitorRadarSnapshot(pos, sonar.origin(), 96, true, RadarsApi.DISPLAY,
                0, 0, 0, 60, null, null, null, RadarsApi.data(sonar), MonitorExtensionState.empty());
    }
}

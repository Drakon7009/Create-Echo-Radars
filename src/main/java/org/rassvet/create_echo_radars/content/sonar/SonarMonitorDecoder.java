package org.rassvet.create_echo_radars.content.sonar;

import com.happysg.radar.api.monitor.MonitorRadarData;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import org.rassvet.create_echo_radars.compat.RadarsApi;

import java.util.ArrayDeque;

/** Reuses only completed frames from the last update of one selected monitor source. */
public final class SonarMonitorDecoder {
    // A rotating sonar sends overlapping windows. Keep the newest part of the window,
    // accounting for both the private NBT and decoded objects even if rendering pauses.
    private static final int MAX_FRAMES = 8;
    private static final int MAX_ESTIMATED_BYTES = 128 * 1024;
    private ArrayDeque<Entry> retained;
    private int retainedBytes;

    public SonarMonitorSnapshot decode(MonitorRadarData data) {
        // Radars returns a deep copy. Never keep a tag passed in by a caller or
        // expose a mutable frame tag through SonarMonitorSnapshot.save().
        CompoundTag tag = data.get(RadarsApi.SONAR).orElse(null);
        var previous = retained;
        retained = null;
        retainedBytes = 0;
        if (tag == null) return null;
        if (tag.getBoolean("Dry")) return SonarMonitorSnapshot.load(tag);
        return SonarMonitorSnapshot.load(tag, encoded -> decodeFrame(encoded, previous));
    }

    private SonarFrame decodeFrame(CompoundTag tag, ArrayDeque<Entry> previous) {
        // Tiny, partial and unpacked frames stay on the ordinary decode path.
        if (tag.getLong("Completed") <= 0 || !tag.getBoolean("Complete")
                || !tag.contains("ReturnsPacked", Tag.TAG_INT_ARRAY)
                || tag.getIntArray("ReturnsPacked").length < 8 * 32) {
            return SonarFrame.load(tag);
        }
        if (previous != null) {
            long epoch = tag.getLong("Epoch");
            for (Entry entry : previous) {
                // Epochs restart after reconfiguration. Compare arrays and metadata too.
                if (entry.frame.epoch() == epoch && entry.tag.equals(tag)) {
                    retain(entry);
                    return entry.frame;
                }
            }
        }
        SonarFrame frame = SonarFrame.load(tag);
        long cost = 256L + tag.sizeInBytes() + 56L * frame.returns().size() + 24L * frame.scanAngles().size();
        if (cost > 0 && cost <= MAX_ESTIMATED_BYTES) retain(new Entry(tag, frame, (int) cost));
        return frame;
    }

    private void retain(Entry entry) {
        if (retained == null) retained = new ArrayDeque<>(MAX_FRAMES);
        while (retained.size() >= MAX_FRAMES || retainedBytes + entry.bytes > MAX_ESTIMATED_BYTES) {
            retainedBytes -= retained.removeFirst().bytes;
        }
        retained.addLast(entry);
        retainedBytes += entry.bytes;
    }

    private record Entry(CompoundTag tag, SonarFrame frame, int bytes) {}
}

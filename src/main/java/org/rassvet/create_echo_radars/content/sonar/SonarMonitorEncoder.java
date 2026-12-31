package org.rassvet.create_echo_radars.content.sonar;

import com.happysg.radar.api.monitor.MonitorRadarData;
import net.minecraft.nbt.CompoundTag;
import org.rassvet.create_echo_radars.compat.RadarsApi;

import java.util.IdentityHashMap;
import java.util.Map;

/** Owned by one server scan job. Never expose the mutable tags outside the encoder. */
final class SonarMonitorEncoder {
    private SonarMonitorSnapshot last;
    private MonitorRadarData payload;
    private Map<SonarFrame, CompoundTag> completed = Map.of();

    MonitorRadarData encode(SonarMonitorSnapshot snapshot) {
        if (snapshot == last) return payload;
        // Adjacent mechanical sweeps usually share most of their visible frames.
        // Key by identity so lookup never hashes all the returns in a frame.
        var next = new IdentityHashMap<SonarFrame, CompoundTag>(snapshot.frames().size());
        CompoundTag tag = snapshot.save(frame -> {
            if (!frame.complete()) return frame.save();
            CompoundTag encoded = completed.get(frame);
            if (encoded == null) encoded = frame.save();
            next.put(frame, encoded);
            return encoded;
        });
        // Create: Radars copies the input and returns defensive copies from get/entries.
        payload = new MonitorRadarData(Map.of(RadarsApi.SONAR, tag));
        completed = next;
        last = snapshot;
        return payload;
    }

    void invalidate() {
        last = null;
        payload = null;
    }
}

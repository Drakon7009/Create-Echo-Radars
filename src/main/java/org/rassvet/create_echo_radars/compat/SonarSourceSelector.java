package org.rassvet.create_echo_radars.compat;

import com.happysg.radar.api.monitor.MonitorRadarData;
import com.happysg.radar.api.monitor.MonitorRadarSnapshot;
import net.minecraft.core.BlockPos;
import org.rassvet.create_echo_radars.content.sonar.SonarMonitorDecoder;
import org.rassvet.create_echo_radars.content.sonar.SonarMonitorSnapshot;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Local to one monitor controller. A switch never changes the network or another viewer's selection. */
public final class SonarSourceSelector {
    private final List<MonitorRadarSnapshot> sources = new ArrayList<>();
    private BlockPos preferred;
    private int index;
    private MonitorRadarData decodedData;
    private SonarMonitorSnapshot decoded;
    private SonarMonitorDecoder decoder;

    public void update(List<MonitorRadarSnapshot> radars) {
        BlockPos previous = position();
        sources.clear();
        // Keep a stopped source for diagnostics when there are no running emitters.
        MonitorRadarSnapshot stopped = null;
        for (MonitorRadarSnapshot radar : radars) {
            if (!radar.data().has(RadarsApi.SONAR)) continue;
            if (radar.running()) sources.add(radar);
            else if (stopped == null || radar.radarPos().compareTo(stopped.radarPos()) < 0) stopped = radar;
        }
        if (sources.isEmpty() && stopped != null) sources.add(stopped);
        if (sources.size() > 1) sources.sort(Comparator.comparing(MonitorRadarSnapshot::radarPos));
        index = 0;
        for (int i = 0; i < sources.size(); i++) {
            if (sources.get(i).radarPos().equals(preferred)) {
                index = i;
                break;
            }
        }
        if (sources.isEmpty() || !position().equals(previous) || decodedData == null) {
            invalidate();
        } else if (sources.get(index).data() != decodedData) {
            // Keep at most one update of frame history while awaiting the next render.
            decoded = null;
            decodedData = null;
        }
    }

    private void invalidate() {
        decoder = null;
        decoded = null;
        decodedData = null;
    }

    public boolean cycle(int delta) {
        if (sources.size() < 2 || delta == 0) return false;
        index = Math.floorMod(index + delta, sources.size());
        preferred = sources.get(index).radarPos();
        invalidate();
        return true;
    }

    public int count() { return sources.size(); }
    public int index() { return index; }
    public BlockPos position() { return sources.isEmpty() ? null : sources.get(index).radarPos(); }

    public SonarMonitorSnapshot snapshot() {
        if (sources.isEmpty()) return null;
        MonitorRadarSnapshot current = sources.get(index);
        if (current.data() != decodedData) {
            if (decoder == null) decoder = new SonarMonitorDecoder();
            decoded = decoder.decode(current.data());
            decodedData = current.data();
        }
        return decoded;
    }
}

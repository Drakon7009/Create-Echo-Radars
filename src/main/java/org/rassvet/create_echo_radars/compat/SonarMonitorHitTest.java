package org.rassvet.create_echo_radars.compat;

import com.happysg.radar.api.monitor.MonitorContactSnapshot;
import com.happysg.radar.api.monitor.MonitorWorldHitTestContext;
import com.happysg.radar.block.monitor.MonitorBlockEntity;
import com.happysg.radar.block.radar.track.RadarTrack;
import org.rassvet.create_echo_radars.client.SonarMonitorRenderer;
import org.rassvet.create_echo_radars.content.sonar.SonarDisplayLayout;
import org.rassvet.create_echo_radars.content.sonar.SonarMonitorExtension;

/** Client-side picking on a monitor face, in the same coordinates as the rendered markers. */
public final class SonarMonitorHitTest {
    private SonarMonitorHitTest() {}

    public static MonitorContactSnapshot findContact(MonitorWorldHitTestContext context) {
        if (!(context.level().getBlockEntity(context.monitorPos()) instanceof MonitorBlockEntity monitor)) return null;
        SonarMonitorExtension extension = (SonarMonitorExtension) monitor;
        var snapshot = extension.createEchoRadars$getSonarSnapshot();
        if (snapshot == null || snapshot.dry()) return null;
        var display = SonarDisplayLayout.area(extension.createEchoRadars$getMonitorDimensions());
        var plot = SonarMonitorRenderer.plot(monitor, snapshot, false);
        var hit = plot.worldHit(display, context.normalizedX(), context.normalizedZ());
        if (hit == null) return null;
        RadarTrack best = null;
        // A small margin around the sprite also works on single-block displays.
        double radius = display.minSize() * 0.045;
        double bestDistance = radius * radius;
        for (RadarTrack track : monitor.getTracks()) {
            var point = plot.marker(track.position());
            if (point == null) continue;
            double dx = point.x() - hit.x();
            double dz = point.z() - hit.z();
            double distance = dx * dx + dz * dz;
            if (distance < bestDistance) {
                bestDistance = distance;
                best = track;
            }
        }
        return best == null ? null : new MonitorContactSnapshot(best.id(), best.position(), true, RadarsApi.SONAR.toString());
    }
}

package org.rassvet.create_echo_radars.client;

import com.happysg.radar.api.monitor.client.MonitorRadarRenderRegistry;
import com.happysg.radar.api.monitor.client.MonitorRadarRenderer;
import com.happysg.radar.api.monitor.client.MonitorRadarWorldRenderContext;
import com.happysg.radar.api.monitor.client.MonitorScreenRegistry;
import com.happysg.radar.block.monitor.MonitorBlockEntity;
import org.rassvet.create_echo_radars.compat.RadarsApi;

import com.happysg.radar.api.monitor.MonitorWorldHitTestRegistry;
import org.rassvet.create_echo_radars.compat.SonarMonitorHitTest;
import org.rassvet.create_echo_radars.content.sonar.SonarMonitorExtension;
import org.rassvet.create_echo_radars.content.sonar.SonarMonitorSnapshot;

public final class RadarsClientIntegration {
    private RadarsClientIntegration() {}

    public static void register() {
        MonitorWorldHitTestRegistry.register(RadarsApi.SONAR, SonarMonitorHitTest::findContact);
        MonitorScreenRegistry.register(RadarsApi.SONAR, (level, pos, radars) ->
                radars.stream().anyMatch(radar -> radar.data().has(RadarsApi.SONAR))
                        ? new SonarMonitorScreen(pos) : null);
        MonitorRadarRenderRegistry.register(RadarsApi.SONAR, new MonitorRadarRenderer() {
            @Override
            public boolean renderWorld(MonitorRadarWorldRenderContext context) {
                if (!(context.level().getBlockEntity(context.monitorPos()) instanceof MonitorBlockEntity monitor)) return false;
                var sources = ((SonarMonitorExtension) monitor).createEchoRadars$sources();
                // The registry invokes us once per radar. Only one opaque sonar face fits.
                if (!context.radar().radarPos().equals(sources.position())) return true;
                SonarMonitorSnapshot snapshot = sources.snapshot();
                if (snapshot == null) return false;
                context.poseStack().pushPose();
                try {
                    SonarMonitorRenderer.renderOnMonitorFace(monitor, snapshot,
                            context.poseStack(), context.bufferSource(), context.partialTicks());
                } finally {
                    context.poseStack().popPose();
                }
                return true;
            }
        });
    }
}

package org.rassvet.create_echo_radars.content.sonar;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SonarPlotTest {
    @Test
    void monitorFaceInputIsRelativeToTheWholePanelEvenWhenThePlotIsInset() {
        for (int n : new int[]{1, 3, 5}) {
            var display = SonarDisplayLayout.area(new SonarMonitorDimensions(n, n));
            for (boolean mirror : List.of(false, true)) {
                for (SonarType type : SonarType.values()) {
                    var area = switch (type) {
                        case ECHO_SOUNDER_A -> EchoSounderDepth.worldMapArea(display);
                        case SIDE_SCAN_D -> SonarPlot.sideArea(EchoSounderDepth.worldScreenArea(display));
                        default -> EchoSounderDepth.worldScreenArea(display);
                    };
                    var plot = plot(type, area, false, false, mirror);
                    var point = plot.marker(new Vec3(12, 0, -25));
                    assertNotNull(point);
                    double nx = (point.x() - display.centerX()) * 2 / n * (mirror ? -1 : 1);
                    double nz = (point.z() - display.centerZ()) * 2 / n;
                    var picked = plot.worldHit(display, nx, nz);
                    assertEquals(point.x(), picked.x(), 1e-6);
                    assertEquals(point.z(), picked.z(), 1e-6);
                    assertNull(plot.worldHit(display, 1.1, 0));
                    assertNull(plot.worldHit(display, 0, Double.NaN));
                }
            }
        }
    }

    private static final SonarDisplayLayout.Area DISPLAY =
            SonarDisplayLayout.area(new SonarMonitorDimensions(5, 3));

    @Test
    void forwardRulerInvertsEveryDrawnMarkerIncludingMirrorsAndAutoRange() {
        for (boolean mirror : List.of(false, true)) {
            var plot = plot(SonarType.FORWARD_LOOKING_F, DISPLAY, false, false, mirror);
            for (double angle : new double[] {-59.9, -20, 0, 40, 59.9}) {
                for (double range : new double[] {1, 23, 63.99}) {
                    var point = plot.marker(plot.orientation().direction(angle, 0).scale(range));
                    assertNotNull(point);
                    double screenX = mirror ? DISPLAY.left() + DISPLAY.right() - point.x() : point.x();
                    var reading = plot.measure(plot.sourceX(DISPLAY, screenX), point.z());
                    assertNotNull(reading);
                    assertEquals(range, reading.metres(), 1e-5);
                    assertEquals(angle, reading.bearingDegrees(), 1e-5);
                }
            }
            assertNull(plot.marker(new Vec3(0, 0, -65)));
            assertNull(plot.marker(new Vec3(0, 0, 4)));
            assertNull(plot.measure(DISPLAY.left(), DISPLAY.top()));
            assertNull(plot.measure(Double.NaN, 0));
        }
    }

    @Test
    void mechanicalContactsUseTheCircleRadiusAndHorizontalRangeOnWidePanels() {
        var plot = plot(SonarType.MECHANICAL_IMAGING_C, DISPLAY, false, false, false);
        double radius = SonarDisplayLayout.circularGeometry(DISPLAY, 128).radius();
        var east = plot.marker(new Vec3(64, 15, 0));
        assertEquals(DISPLAY.centerX() + radius * 0.5, east.x(), 1e-7);
        assertEquals(DISPLAY.centerZ(), east.z(), 1e-7);
        assertEquals(64, plot.measure(east.x(), east.z()).metres(), 1e-5);
        var west = plot.marker(new Vec3(-64, 0, 0));
        assertEquals(270, plot.measure(west.x(), west.z()).bearingDegrees(), 1e-5);
        assertNull(plot.measure(DISPLAY.right(), DISPLAY.centerZ()));
        assertNull(plot.marker(new Vec3(126, 40, 0)));
    }

    @Test
    void sideScanTracksUseTheTransducerAxisAndAgeFollowsAllFourDirections() {
        var area = SonarPlot.sideArea(DISPLAY);
        for (boolean alongX : List.of(false, true)) {
            for (boolean minimum : List.of(false, true)) {
                var plot = plot(SonarType.SIDE_SCAN_D, area, alongX, minimum, false);
                var a = plot.marker(new Vec3(-0.2, -15, -20));
                var b = plot.marker(new Vec3(-0.2, -15, 20));
                assertTrue(alongX ? a.z() > b.z() : a.x() > b.x());
                assertEquals(25.0008, plot.measure(a.x(), a.z()).metres(), 1e-4);
                assertEquals(minimum ? 0 : 10, plot.ageSeconds(area.left(), area.bottom()));
                assertEquals(minimum ? 10 : 0, plot.ageSeconds(area.right(), area.top()));
                assertEquals(5, plot.ageSeconds(area.centerX(), area.centerZ()));
            }
        }
    }

    @Test
    void sounderTargetsLiveInTheDepthMapAndDryStateSurvivesNbt() {
        var map = EchoSounderDepth.mapArea(DISPLAY);
        var plot = plot(SonarType.ECHO_SOUNDER_A, map, false, false, true);
        var point = plot.marker(new Vec3(0, 0, -8));
        assertEquals(map.centerX(), point.x(), 1e-6);
        assertEquals(map.centerZ(), point.z(), 1e-6);
        assertNull(plot.measure(point.x(), point.z()));
        var tag = plot.snapshot().save();
        tag.putBoolean("Dry", true);
        var dry = SonarMonitorSnapshot.load(tag);
        assertTrue(dry.dry());
        assertTrue(dry.frames().isEmpty());
        assertNull(new SonarPlot(dry, map, 64, false, false).marker(new Vec3(0, 0, -8)));
    }

    private static SonarPlot plot(SonarType type, SonarDisplayLayout.Area area,
                                  boolean alongX, boolean minimum, boolean mirror) {
        var snapshot = new SonarMonitorSnapshot(List.of(new SonarFrame(1, 1, 2, true, List.of())),
                128, 64, 120, 60, 33, type, 0, 0, 1, true, mirror, Vec3.ZERO,
                new Vec3(0, 0, -1), new Vec3(1, 0, 0), new Vec3(0, 1, 0));
        return new SonarPlot(snapshot, area, snapshot.effectiveDisplayRange(), alongX, minimum);
    }
}

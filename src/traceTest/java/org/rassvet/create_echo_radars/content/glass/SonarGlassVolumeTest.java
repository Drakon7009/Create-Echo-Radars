package org.rassvet.create_echo_radars.content.glass;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import org.rassvet.create_echo_radars.content.sonar.SideScanGeometry;
import org.rassvet.create_echo_radars.content.sonar.SideScanGeometry.Emitters;
import org.rassvet.create_echo_radars.content.sonar.SonarAdaptiveTracePlan;
import org.rassvet.create_echo_radars.content.sonar.SonarContactVolume;
import org.rassvet.create_echo_radars.content.sonar.SonarMath;
import org.rassvet.create_echo_radars.content.sonar.SonarOrientation;
import org.rassvet.create_echo_radars.content.sonar.SonarType;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SonarGlassVolumeTest {
    private static final Vec3 ORIGIN = new Vec3(31.5, 65.46875, -74.5);
    private static final SonarOrientation BASE = SonarOrientation.flatFromForward(new Vec3(0, 0, -1));
    private static final List<SonarOrientation> BASES = List.of(BASE,
            new SonarOrientation(new Vec3(1, 0, 0), new Vec3(0, 1, 0), new Vec3(0, 0, 1)),
            new SonarOrientation(BASE.forward().scale(-1), BASE.right(), BASE.up().scale(-1)),
            new SonarOrientation(new Vec3(1, 1, -1), new Vec3(1, 0, 1), new Vec3(-1, 2, 1)));

    @Test void sectorsMatchContactVolumeForEachFaceTiltAndRoll() {
        for (var base : BASES) for (int tilt : new int[]{-15, 0, 15}) for (var mask : Emitters.values()) {
            var source = side(base, tilt, mask);
            var pairs = SonarGlassState.renderPairs(List.of(source), List.of());
            assertEquals(mask == Emitters.BOTH ? 2 : mask == Emitters.NONE ? 0 : 1, pairs.size());
            var contacts = SonarContactVolume.of(SonarType.SIDE_SCAN_D, ORIGIN, base, 64, 3, 60, tilt, mask);
            for (double bearing : new double[]{90, -90}) {
                var axis = SideScanGeometry.beamOrientation(base, bearing, tilt);
                var origin = ORIGIN.add(base.forward().scale(Math.copySign(0.501, bearing)));
                for (double yaw : new double[]{-1.51, -1.49, 0, 1.49, 1.51})
                    for (double pitch : new double[]{-30.01, -29.99, 0, 29.99, 30.01})
                        for (double distance : new double[]{0, .03, 63.99, 64.01}) {
                            Vec3 point = origin.add(axis.direction(yaw, pitch).scale(distance));
                            Vec3 seen = null;
                            for (var pair : pairs) {
                                var sector = pair.current();
                                assertEquals(SonarType.FORWARD_LOOKING_F, sector.sonarType());
                                if (SonarMath.insideCone(point.subtract(sector.origin()), basis(sector),
                                        sector.horizontalSector(), sector.verticalSector(), sector.range())) {
                                    seen = sector.origin();
                                    break;
                                }
                            }
                            assertEquals(contacts.sourceFor(point), seen);
                        }
            }
        }
    }

    @Test void everyEmittedRayHasTheSameLocalAxesAsTheDisplay() {
        var settings = SonarAdaptiveTracePlan.settings(64, 3, 60, 5, 9, 4, 1);
        for (var base : BASES) for (int tilt : new int[]{-15, 4, 15}) {
            var pairs = SonarGlassState.renderPairs(List.of(side(base, tilt, Emitters.BOTH)), List.of());
            for (var leaf : SideScanGeometry.createLeaves(5, 9)) {
                var beam = pairs.get(leaf.bearingOffset() > 0 ? 0 : 1).current();
                var expected = SideScanGeometry.rayDirection(base, settings, leaf, tilt);
                var actual = basis(beam).direction(SonarAdaptiveTracePlan.baseBearing(leaf.beam(), settings),
                        SonarAdaptiveTracePlan.basePitch(leaf.vertical(), settings));
                assertEquals(0, actual.distanceTo(expected), 1e-12);
                assertEquals(0, beam.origin().distanceTo(ORIGIN.add(base.forward().scale(
                        SideScanGeometry.emitterForwardOffset(leaf)))), 1e-12);
            }
        }
    }

    @Test void pairByLogicalSourceAndPhysicalFaceBeforeExpanding() {
        var forward = new SonarGlassState(ORIGIN, BASE.forward(), BASE.right(), BASE.up(),
                64, 120, 20, SonarType.FORWARD_LOOKING_F);
        var front = side(BASE, -15, Emitters.FRONT);
        var rear = side(BASE, 15, Emitters.REAR);
        var both = rear.withEmitters(Emitters.BOTH);
        var pairs = SonarGlassState.renderPairs(List.of(both, forward), List.of(rear, forward));
        assertEquals(3, pairs.size());
        assertNull(pairs.getFirst().previous());
        assertEquals(pairs.get(1).current(), pairs.get(1).previous());
        assertSame(forward, pairs.getLast().current());
        assertSame(forward, pairs.getLast().previous());
        pairs = SonarGlassState.renderPairs(List.of(front), List.of(rear));
        assertEquals(1, pairs.size());
        assertNull(pairs.getFirst().previous());
        assertSame(front, front.withEmitters(Emitters.FRONT));
        assertEquals(Emitters.REAR, rear.sideEmitters());
    }

    @Test void oldNbtDefaultsToTwoLevelEmittersAndRoundTripsNewMasks() {
        for (var mask : Emitters.values()) {
            var source = side(BASE, -13, mask);
            var tag = source.save();
            assertEquals(source, SonarGlassState.load(tag));
            tag.remove("SideEmitters");
            tag.remove("SideTilt");
            assertEquals(side(BASE, 0, Emitters.BOTH), SonarGlassState.load(tag));
            tag.putString("SideEmitters", "unknown-future-value");
            tag.putInt("SideTilt", 123);
            assertEquals(side(BASE, 15, Emitters.BOTH), SonarGlassState.load(tag));
        }
    }

    private static SonarGlassState side(SonarOrientation basis, int tilt, Emitters mask) {
        return new SonarGlassState(ORIGIN, basis.forward(), basis.right(), basis.up(),
                64, 3, 60, SonarType.SIDE_SCAN_D, tilt, mask);
    }

    private static SonarOrientation basis(SonarGlassState sector) {
        return new SonarOrientation(sector.forward(), sector.right(), sector.up());
    }
}

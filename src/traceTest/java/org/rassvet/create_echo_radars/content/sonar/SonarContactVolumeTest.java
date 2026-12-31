package org.rassvet.create_echo_radars.content.sonar;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SonarContactVolumeTest {
    private static final Vec3 ORIGIN = new Vec3(4.5, 15.46875, -3.5);
    private static final SonarOrientation BASE = SonarOrientation.flatFromForward(new Vec3(0, 0, -1));

    @Test
    void narrowHorizontalFanDoesNotBecomeACircularCone() {
        var volume = side(BASE, 0, SideScanGeometry.Emitters.BOTH);
        var beam = SideScanGeometry.beamOrientation(BASE, 90, 0);
        Vec3 emitter = ORIGIN.add(BASE.forward().scale(SideScanGeometry.EMITTER_FORWARD_OFFSET));
        assertEquals(emitter, volume.sourceFor(emitter.add(beam.direction(1.49, 29.99).scale(6))));
        assertNull(volume.sourceFor(emitter.add(beam.direction(1.51, 0).scale(6))));
        assertNull(volume.sourceFor(emitter.add(beam.direction(0, -30.01).scale(6))));
        assertNull(volume.sourceFor(emitter.add(beam.forward().scale(16.01))));
        assertNull(volume.sourceFor(ORIGIN));
    }

    @Test
    void waterMaskAndTiltChooseThePhysicalFaceEvenOnARolledShip() {
        var rolled = new SonarOrientation(new Vec3(1, 0, 0), new Vec3(0, 1, 0), new Vec3(0, 0, 1));
        for (SonarOrientation basis : new SonarOrientation[]{BASE, rolled}) {
            for (int tilt : new int[]{-15, 0, 15}) {
                for (var mask : SideScanGeometry.Emitters.values()) {
                    var volume = side(basis, tilt, mask);
                    for (int sign : new int[]{-1, 1}) {
                        Vec3 source = ORIGIN.add(basis.forward().scale(sign * SideScanGeometry.EMITTER_FORWARD_OFFSET));
                        var beam = SideScanGeometry.beamOrientation(basis, sign * 90, tilt);
                        Vec3 target = source.add(beam.forward().scale(15.99));
                        assertTrue(volume.bounds().contains(target));
                        assertEquals(mask.accepts(sign * 90) ? source : null, volume.sourceFor(target));
                    }
                }
            }
        }
    }

    @Test
    void fixedSingleBeamUsesItsOwnOriginAndAlreadyTiltedBasis() {
        var volume = SonarContactVolume.of(SonarType.FORWARD_LOOKING_F, ORIGIN, BASE,
                32, 90, 20, 45, SideScanGeometry.Emitters.NONE);
        assertEquals(ORIGIN, volume.sourceFor(ORIGIN.add(BASE.direction(44, -9).scale(30))));
        assertNull(volume.sourceFor(ORIGIN.add(BASE.direction(46, 0).scale(30))));
        assertNull(volume.sourceFor(ORIGIN.add(BASE.direction(0, 11).scale(30))));
    }

    private static SonarContactVolume side(SonarOrientation basis, int tilt, SideScanGeometry.Emitters mask) {
        return SonarContactVolume.of(SonarType.SIDE_SCAN_D, ORIGIN, basis, 16, 3, 60, tilt, mask);
    }
}

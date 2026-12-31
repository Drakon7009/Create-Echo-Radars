package org.rassvet.create_echo_radars.content.sonar;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MechanicalContactSweepTest {
    private static final SonarOrientation BASE = SonarOrientation.flatFromForward(new Vec3(0, 0, -1));
    private static final Vec3 PIVOT = new Vec3(2.5, 14.75, -1.5);

    @Test
    void slowAndFastShaftsDetectExactlyOnceAcrossTickBoundariesInBothDirections() {
        // 0.3 degrees/tick is 1 RPM and never crosses two degrees within a single tick.
        for (float speed : new float[]{0.3f, -0.3f, 19.2f, -19.2f}) {
            for (float yaw : new float[]{0, 0.2f, 1, 7.7f, 16, 359.9f}) {
                Vec3 target = PIVOT.add(BASE.direction(yaw, 0).scale(3));
                int hits = 0;
                float previous = speed > 0 ? 340 : 20;
                for (int tick = 0; tick < Math.ceil(40 / Math.abs(speed)); tick++) {
                    float current = SonarRotation.advance(previous, speed);
                    var sweep = new MechanicalContactSweep(PIVOT, BASE, previous, current, speed, 32, 60, 0, 32);
                    if (sweep.emitterFor(target) != null) hits++;
                    previous = current;
                }
                assertEquals(1, hits, "Speed " + speed + ", bearing " + yaw);
            }
        }
    }

    @Test
    void lastBearingIsRevisitedEvenWhenNoLongerInRangeOrAtTheSameElevation() {
        var sweep = new MechanicalContactSweep(PIVOT, BASE, 358, 2, 4, 16, 20, 0, 16);
        for (Vec3 target : new Vec3[]{PIVOT.add(0, 0, -20), PIVOT.add(0, 5, -4)}) {
            assertTrue(sweep.crosses(target));
            assertNull(sweep.emitterFor(target));
        }
        assertNotNull(sweep.emitterFor(PIVOT.add(0, 0, -16.5)));
        assertNull(sweep.emitterFor(PIVOT.add(0, 0, -16.7)));
        assertFalse(sweep.crosses(PIVOT.add(0, 0, 3)));
    }

    @Test
    void rolledShipAndTiltUseTheLocalMountAndMovingEmitter() {
        var rolled = new SonarOrientation(new Vec3(1, 0, 0), new Vec3(0, 1, 0), new Vec3(0, 0, 1));
        var sweep = new MechanicalContactSweep(PIVOT, rolled, 44, 46, 2, 32, 10, -30, 32);
        Vec3 emitter = PIVOT.add(0.6, 0.6, 0);
        Vec3 target = emitter.add(rolled.direction(45, -30).scale(5));
        var measured = sweep.emitterFor(target);
        assertNotNull(measured);
        assertEquals(0, measured.distanceTo(emitter), 1e-6);
        assertNull(sweep.emitterFor(emitter.add(rolled.direction(45, 0).scale(5))));
        assertTrue(sweep.bounds().contains(target));
    }
}

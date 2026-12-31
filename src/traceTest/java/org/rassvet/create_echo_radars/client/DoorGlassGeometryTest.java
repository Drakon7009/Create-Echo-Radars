package org.rassvet.create_echo_radars.client;

import net.minecraft.core.Direction;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.rassvet.create_echo_radars.client.DoorGlassGeometry.Leaf.*;
import static org.rassvet.create_echo_radars.client.DoorGlassGeometry.animate;

class DoorGlassGeometryTest {
    @Test
    void bothHingesStayJoinedAndSlidingTravelFollowsTheFacing() {
        for (Direction facing : Direction.Plane.HORIZONTAL) {
            for (boolean right : new boolean[]{true, false}) {
                for (int step = 0; step <= 100; step++) {
                    float progress = step / 100f;
                    var inner = animate(new Matrix4f(), HINGED, facing, right, progress);
                    var outer = animate(new Matrix4f(), FREE, facing, right, progress);
                    var firstPivot = inner.transformPosition(new Vector3f(0, 0, right ? 0 : .5f));
                    var secondPivot = outer.transformPosition(new Vector3f(0, 0, right ? .5f : 0));
                    assertEquals(0, firstPivot.distance(secondPivot), 1e-5f);
                    assertEquals(-1f / 512, firstPivot.y, 1e-6f);
                    assertEquals(1, inner.determinant(), 1e-5f);
                    assertEquals(1, outer.determinant(), 1e-5f);

                    var slide = animate(new Matrix4f(), SLIDING, facing, right, progress)
                            .transformPosition(new Vector3f());
                    var cw = facing.getClockWise();
                    float lateral = slide.x * cw.getStepX() + slide.z * cw.getStepZ();
                    float depth = slide.x * facing.getStepX() + slide.z * facing.getStepZ();
                    assertEquals((right ? 1 : -1) * progress * progress * 13 / 16, lateral, 1e-6f);
                    assertEquals(Math.min(1, progress * 10) / 32, depth, 1e-6f);
                }
            }
        }
    }
}

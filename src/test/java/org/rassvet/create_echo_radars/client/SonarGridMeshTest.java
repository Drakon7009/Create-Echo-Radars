package org.rassvet.create_echo_radars.client;

import org.junit.jupiter.api.Test;
import org.rassvet.create_echo_radars.content.sonar.SonarDisplayLayout.Area;
import org.rassvet.create_echo_radars.content.sonar.SonarDisplayProjection.Point;
import org.rassvet.create_echo_radars.content.sonar.SonarType;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class SonarGridMeshTest {
    @Test void mergingLinesPreservesEveryRasterCellAndTheFirstColourAtIntersections() {
        var grid = new SonarGridMesh(new Area(0, 256, 0, 256), false);
        int[] reference = new int[256 * 256];
        Random random = new Random(5311);
        for (int id = 1; id <= 384; id++) {
            int x = random.nextInt(256), z = random.nextInt(256);
            int endX = (id % 6 == 0) ? x : random.nextInt(256);
            int endZ = (id % 7 == 0) ? z : random.nextInt(256);
            grid.line(new Point(x, z), new Point(endX, endZ), id, 0, 0, 1);
            // Original single-cell Bresenham path, including the final endpoint.
            int deltaX = Math.abs(endX - x), stepX = x < endX ? 1 : -1;
            int deltaZ = -Math.abs(endZ - z), stepZ = z < endZ ? 1 : -1;
            int error = deltaX + deltaZ;
            while (true) {
                if (reference[z * 256 + x] == 0) reference[z * 256 + x] = id;
                if (x == endX && z == endZ) break;
                int twice = error * 2;
                if (twice >= deltaZ) { error += deltaZ; x += stepX; }
                if (twice <= deltaX) { error += deltaX; z += stepZ; }
            }
        }
        int[] actual = new int[reference.length];
        for (var span : grid.spans()) {
            assertTrue(span.right() - span.left() == 1 || span.top() - span.bottom() == 1);
            for (int z = (int) span.bottom(); z < span.top(); z++) {
                for (int x = (int) span.left(); x < span.right(); x++) {
                    assertEquals(0, actual[z * 256 + x], "Grid alpha applied twice");
                    actual[z * 256 + x] = (int) span.red();
                }
            }
        }
        assertArrayEquals(reference, actual);
    }

    @Test void sideScanGridFitsInThirtyNineQuadsInEitherOrientation() {
        for (boolean alongX : new boolean[]{true, false}) {
            var key = new SonarGridMesh.Key(new Area(0, 4, 0, 1), SonarType.SIDE_SCAN_D, 0, alongX);
            var spans = SonarGridMesh.build(key);
            // The first four lines are uninterrupted. The other seven cross each one.
            assertEquals(4 + 7 * 5, spans.size());
            assertEquals(5, spans.stream().filter(s -> s.alpha() == .72f).count());
            assertTrue(spans.stream().allMatch(s -> s.left() >= 0 && s.right() <= 4
                    && s.bottom() >= 0 && s.top() <= 1));
        }
    }

    @Test void sectorsAndCircularRastersRemainCenteredOnNonSquarePanels() {
        var area = new Area(-1, 2, 0, 1);
        var small = SonarGridMesh.build(new SonarGridMesh.Key(area, SonarType.FORWARD_LOOKING_F, 15, false));
        var wide = SonarGridMesh.build(new SonarGridMesh.Key(area, SonarType.FORWARD_LOOKING_F, 120, false));
        assertNotEquals(small, wide);
        var circle = SonarGridMesh.build(new SonarGridMesh.Key(area, SonarType.MECHANICAL_IMAGING_C, 0, false));
        assertEquals(1, circle.stream().filter(s -> s.left() < .5f && s.right() > .5f
                && s.bottom() < .5f && s.top() > .5f).count());
    }
}

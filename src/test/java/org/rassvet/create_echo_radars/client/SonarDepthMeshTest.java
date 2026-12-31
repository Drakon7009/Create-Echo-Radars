package org.rassvet.create_echo_radars.client;

import org.junit.jupiter.api.Test;
import org.rassvet.create_echo_radars.content.sonar.EchoSounderDepth;

import java.util.Arrays;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class SonarDepthMeshTest {
    @Test void flatSeaFloorUsesOneQuadAndUnobservedSurfaceUsesNone() {
        var depths = new float[48 * 48];
        Arrays.fill(depths, 18.5f);
        var mesh = new SonarDepthMesh(new EchoSounderDepth.Surface(48, depths));
        var hot = mesh.tiles(SonarPalette.HOT, 64);
        assertEquals(2, hot.length);
        assertEquals(0, SonarDepthMesh.left(hot[0]));
        assertEquals(0, SonarDepthMesh.bottom(hot[0]));
        assertEquals(48, SonarDepthMesh.right(hot[0]));
        assertEquals(48, SonarDepthMesh.top(hot[0]));
        assertSame(hot, mesh.tiles(SonarPalette.HOT, 64));
        assertNotEquals(hot[1], mesh.tiles(SonarPalette.HOT, 96)[1]);
        assertNotEquals(hot[1], mesh.tiles(SonarPalette.GREEN, 64)[1]);
        var empty = new SonarDepthMesh(new EchoSounderDepth.Surface(1, new float[]{Float.NaN}));
        assertEquals(0, empty.tiles(SonarPalette.MONO, 96).length);
    }

    @Test void randomDepthCellsAndGapsHaveExactlyTheSamePackedVertexColours() {
        var random = new Random(217);
        for (int side : new int[]{1, 7, 48, 129}) {
            float[] depths = new float[side * side];
            for (int i = 0; i < depths.length; i++) {
                depths[i] = random.nextInt(6) == 0 ? Float.NaN : 12 * random.nextInt(10);
            }
            var mesh = new SonarDepthMesh(new EchoSounderDepth.Surface(side, depths));
            for (var palette : SonarPalette.values()) {
                int[] actual = new int[depths.length];
                int[] tiles = mesh.tiles(palette, 80);
                for (int i = 0; i < tiles.length; i += 2) {
                    int box = tiles[i];
                    for (int z = SonarDepthMesh.bottom(box); z < SonarDepthMesh.top(box); z++) {
                        for (int x = SonarDepthMesh.left(box); x < SonarDepthMesh.right(box); x++) {
                            assertEquals(0, actual[z * side + x], "Overlapping tiles");
                            actual[z * side + x] = tiles[i + 1];
                        }
                    }
                }
                for (int i = 0; i < actual.length; i++) {
                    if (Float.isNaN(depths[i])) assertEquals(0, actual[i]);
                    else {
                        var c = palette.color(1 - Math.min(1, depths[i] / 80));
                        assertEquals(0xff000000 | (int) (255 * c.red()) << 16
                                | (int) (255 * c.green()) << 8 | (int) (255 * c.blue()), actual[i]);
                    }
                }
            }
        }
    }
}

package org.rassvet.create_echo_radars.client;

import org.junit.jupiter.api.Test;
import org.rassvet.create_echo_radars.content.sonar.SonarDisplayLayout;
import org.rassvet.create_echo_radars.content.sonar.SonarDisplayProjection;
import org.rassvet.create_echo_radars.content.sonar.SonarReturn;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class SonarForwardMeshTest {
    private static final SonarDisplayLayout.Area AREA = new SonarDisplayLayout.Area(-1.83f, .84f, -.67f, .87f);

    @Test
    void preservesPrimitiveOrderAndExactCoordinatesWithBothAngularLayouts() {
        Random random = new Random(7153834);
        List<SonarReturn> hits = new ArrayList<>();
        for (int i = 0; i < 512; i++) {
            hits.add(new SonarReturn(i % 64, random.nextInt(128), random.nextFloat(-60, 60), 0,
                    random.nextFloat(), random.nextFloat(), 1.9f, .3f));
        }
        var points = hits.stream().map(hit -> new SonarDisplayLayout.AngularPoint(
                hit.rangeBin(), hit.bearingDegrees(), hit.angularResolutionDegrees(), hit.intensity())).toList();
        for (boolean gaps : new boolean[]{true, false}) {
            for (var layout : List.of(SonarDisplayLayout.readableAngularLayout(points, 120f / 63, gaps, false),
                    SonarDisplayLayout.polarBlockLayout(points, 120))) {
                var mesh = new SonarForwardMesh(layout);
                for (int range : new int[]{128, 16, 95, 128}) {
                    verify(mesh, hits, layout, AREA, range, 120, gaps, 1, .1f, SonarPalette.HOT);
                }
            }
        }
    }

    @Test
    void independentGeometryAndPaletteChangesKeepTruncatedColorAndLiveAlpha() {
        List<SonarReturn> hits = List.of(
                new SonarReturn(5, 0, -60, .01f, 0),
                new SonarReturn(3, 5, 0, .3f, .44f),
                new SonarReturn(4, 5, 0, .35f, .77f),
                new SonarReturn(1, 7, 0, .5f, 1),
                new SonarReturn(7, 15, 60, .99f, .997f));
        var layout = new SonarDisplayLayout.AngularLayout(new float[]{2, 1, 1, 1, 2},
                new boolean[]{true, true, true, false, true}, new float[]{-60, 0, 0, 0, 60});
        var mesh = new SonarForwardMesh(layout);
        var resized = new SonarDisplayLayout.Area(-4, 1, -3, 1);
        verify(mesh, hits, layout, AREA, 16, 120, true, 1, 0, SonarPalette.HOT);
        float[] vertices = mesh.vertices();
        verify(mesh, hits, layout, resized, 16, 120, true, 1, 0, SonarPalette.HOT);
        verify(mesh, hits, layout, resized, 16, 120, false, 1, 0, SonarPalette.HOT);
        verify(mesh, hits, layout, resized, 16, 60, false, 1, 0, SonarPalette.HOT);
        for (SonarPalette palette : SonarPalette.values()) {
            for (float gain : new float[]{.2f, 1, 3}) {
                for (float speckle : new float[]{0, .04f, .2f}) {
                    verify(mesh, hits, layout, resized, 16, 60, false, gain, speckle, palette);
                }
            }
        }
        assertSame(vertices, mesh.vertices());
    }

    @Test
    void emptyLayoutAndClippedRangeCanBePreparedRepeatedly() {
        var empty = new SonarDisplayLayout.AngularLayout(new float[0], new boolean[0], new float[0]);
        var mesh = new SonarForwardMesh(empty);
        verify(mesh, List.of(), empty, AREA, 96, 120, false, 1, 0, SonarPalette.BLUE);
        verify(mesh, List.of(), empty, AREA, 96, 120, false, 1, 0, SonarPalette.BLUE);
        var layout = new SonarDisplayLayout.AngularLayout(new float[]{1}, new boolean[]{true}, new float[]{0});
        var single = new SonarForwardMesh(layout);
        var hits = List.of(new SonarReturn(0, 16, 0, .75f, .5f));
        verify(single, hits, layout, AREA, 16, 120, true, 1, .12f, SonarPalette.AMBER);
        verify(single, hits, layout, AREA, 17, 120, true, 1, .12f, SonarPalette.AMBER);
    }

    private static void verify(SonarForwardMesh mesh, List<SonarReturn> hits,
                               SonarDisplayLayout.AngularLayout layout, SonarDisplayLayout.Area area,
                               int range, int sector, boolean gaps, float gain, float speckle, SonarPalette palette) {
        mesh.prepare(hits, area, range, sector, gaps, gain, speckle, palette);
        int index = 0;
        for (int i = 0; i < hits.size(); i++) {
            var hit = hits.get(i);
            if (!layout.visible()[i] || hit.rangeBin() >= range) continue;
            assertEquals(hit.normalizedDistance(), mesh.distance(index));
            var cell = SonarDisplayProjection.echoCell(hit.rangeBin(), range,
                    layout.bearings()[i], layout.resolutions()[i], sector, gaps);
            int v = index * 8;
            for (var p : List.of(cell.outerLeft(), cell.outerRight(), cell.innerRight(), cell.innerLeft())) {
                assertEquals((float) (area.centerX() + p.x() * area.width() * .5), mesh.vertices()[v++]);
                assertEquals((float) (area.centerZ() + p.z() * area.height() * .5), mesh.vertices()[v++]);
            }
            int seed = hit.beam() / 3 * 7349 ^ hit.rangeBin() / 2 * 9151;
            seed ^= seed << 13;
            seed ^= seed >>> 17;
            seed ^= seed << 5;
            float noise = (seed & 0x7fffffff) / (float) Integer.MAX_VALUE;
            float grain = 1 - speckle + noise * speckle * 2;
            float linear = Math.max(0, Math.min(1, hit.intensity() * grain * gain));
            var c = palette.color((float) Math.pow(linear, .55));
            for (float alpha : new float[]{.001f, .3f, .501f, .99999f, 1}) {
                int argb = (int) (alpha * 255) << 24 | (int) (c.red() * 255) << 16
                        | (int) (c.green() * 255) << 8 | (int) (c.blue() * 255);
                assertEquals(argb, mesh.color(index, alpha));
            }
            index++;
        }
        assertEquals(index, mesh.size());
    }
}

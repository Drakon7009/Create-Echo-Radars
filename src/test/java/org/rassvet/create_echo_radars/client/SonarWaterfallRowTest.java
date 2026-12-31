package org.rassvet.create_echo_radars.client;

import org.junit.jupiter.api.Test;
import org.rassvet.create_echo_radars.content.sonar.SonarDisplayLayout;
import org.rassvet.create_echo_radars.content.sonar.SonarReturn;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SonarWaterfallRowTest {
    private static final SonarDisplayLayout.Area PLOT = new SonarDisplayLayout.Area(-2.87f, .8f, -1.32f, .68f);
    // Interleaved far and near returns exercise the compacted indices on range changes.
    private static final List<SonarReturn> HITS = List.of(
            new SonarReturn(1, 23, -83, .6f, .237f),
            new SonarReturn(0, 0, 0, 0, 0),
            new SonarReturn(1, 24, 90, .7f, .61f),
            new SonarReturn(0, 1, -90, .22f, 1),
            new SonarReturn(0, 2, 90, .25f, .005f));

    @Test
    void geometryAndTruncatedVertexColorsMatchPerHitCalculation() {
        var row = new SonarWaterfallRow(HITS);
        for (boolean alongX : new boolean[]{true, false}) {
            for (boolean gaps : new boolean[]{true, false}) {
                for (SonarPalette palette : SonarPalette.values()) {
                    for (float gain : new float[]{.4f, 1f, 2.5f}) {
                        for (boolean newestAtMinimum : new boolean[]{true, false}) {
                            verify(row, PLOT, 32, gaps, alongX, gain, palette, 8, 2, newestAtMinimum);
                            verify(row, PLOT, 32, gaps, alongX, gain, palette, 0, 0, newestAtMinimum);
                            verify(row, PLOT, 32, gaps, alongX, gain, palette, 999, 13, newestAtMinimum);
                        }
                    }
                }
            }
        }
    }

    @Test
    void clippedHitsReturnInOriginalOrderAfterZoomAndResize() {
        var row = new SonarWaterfallRow(HITS);
        for (int range : new int[]{32, 24, 2, 1, 25, 32}) {
            verify(row, PLOT, range, false, false, 1.1f, SonarPalette.AMBER, 3, 0, false);
        }
        var resized = new SonarDisplayLayout.Area(-5, 1, -7, 1);
        verify(row, resized, 32, false, false, 1.1f, SonarPalette.AMBER, 3, 0, false);
        verify(row, resized, 32, true, false, 1.1f, SonarPalette.AMBER, 3, 0, false);
        verify(row, resized, 32, true, true, 1.1f, SonarPalette.AMBER, 3, 0, false);
        verify(row, resized, 32, true, true, 1.1f, SonarPalette.GREEN, 3, 0, false);
    }

    @Test
    void emptyAndFullyClippedRowsHaveNoPixels() {
        for (List<SonarReturn> hits : List.of(List.<SonarReturn>of(), List.of(HITS.getFirst()))) {
            var row = new SonarWaterfallRow(hits);
            row.prepare(PLOT, 23, true, false, 1, SonarPalette.BLUE);
            assertEquals(0, row.size());
        }
    }

    private static void verify(SonarWaterfallRow row, SonarDisplayLayout.Area plot, int range,
                               boolean gaps, boolean alongX, float gain, SonarPalette palette,
                               int age, int nextAge, boolean newestAtMinimum) {
        row.prepare(plot, range, gaps, alongX, gain, palette);
        var span = row.span(age, nextAge, newestAtMinimum);
        int i = 0;
        for (var hit : HITS) {
            if (hit.rangeBin() >= range) continue;
            boolean right = hit.bearingDegrees() >= 0;
            var cell = SonarDisplayLayout.sideScanCell(plot, hit.rangeBin(), range, right,
                    age, gaps, alongX, newestAtMinimum);
            var next = SonarDisplayLayout.sideScanCell(plot, hit.rangeBin(), range, right,
                    nextAge, gaps, alongX, newestAtMinimum);
            assertEquals(Math.min(cell.left(), next.left()), alongX ? span.low() : row.low(i));
            assertEquals(Math.max(cell.right(), next.right()), alongX ? span.high() : row.high(i));
            assertEquals(Math.min(cell.bottom(), next.bottom()), alongX ? row.low(i) : span.low());
            assertEquals(Math.max(cell.top(), next.top()), alongX ? row.high(i) : span.high());
            float strength = (float) Math.pow(Math.max(0, Math.min(1, hit.intensity() * gain)), .55);
            var color = palette.color(strength);
            int argb = 0xff000000 | (int) (color.red() * 255) << 16
                    | (int) (color.green() * 255) << 8 | (int) (color.blue() * 255);
            assertEquals(argb, row.color(i++));
        }
        assertEquals(i, row.size());
    }
}

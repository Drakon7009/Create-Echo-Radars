package org.rassvet.create_echo_radars.client;

import org.rassvet.create_echo_radars.content.sonar.SonarDisplayLayout;
import org.rassvet.create_echo_radars.content.sonar.SonarReturn;

import java.util.List;

/** One side-scan ping. Only the history axis moves as the ping ages. */
final class SonarWaterfallRow {
    private final List<SonarReturn> strongest;
    private float[] low;
    private float[] high;
    private int[] colors;
    private int size;
    private SonarDisplayLayout.Area area;
    private int range;
    private boolean gaps;
    private boolean alongX;
    private float gain;
    private SonarPalette palette;

    SonarWaterfallRow(List<SonarReturn> strongest) {
        this.strongest = List.copyOf(strongest);
    }

    void prepare(SonarDisplayLayout.Area area, int range, boolean gaps, boolean alongX,
                 float gain, SonarPalette palette) {
        // A range change can change the set of visible bins and their compacted indices.
        boolean geometryChanged = this.range != range || this.alongX != alongX
                || this.gaps != gaps || !area.equals(this.area);
        boolean colorsChanged = this.range != range || this.gain != gain || this.palette != palette;
        if (!geometryChanged && !colorsChanged) return;
        if (low == null) {
            low = new float[strongest.size()];
            high = new float[strongest.size()];
            colors = new int[strongest.size()];
        }
        size = 0;
        for (SonarReturn hit : strongest) {
            if (hit.rangeBin() >= range) continue;
            if (geometryChanged) {
                var cell = SonarDisplayLayout.sideScanCell(area, hit.rangeBin(), range,
                        hit.bearingDegrees() >= 0, 0, gaps, alongX, false);
                low[size] = alongX ? cell.bottom() : cell.left();
                high[size] = alongX ? cell.top() : cell.right();
            }
            if (colorsChanged) {
                float strength = (float) Math.pow(Math.max(0, Math.min(1, hit.intensity() * gain)), 0.55);
                colors[size] = palette.color(strength).opaqueVertexColor();
            }
            size++;
        }
        this.area = area;
        this.range = range;
        this.gaps = gaps;
        this.alongX = alongX;
        this.gain = gain;
        this.palette = palette;
    }

    /** The history coordinate is independent of range bin and port/starboard side. */
    Span span(int age, int nextAge, boolean newestAtMinimum) {
        var cell = SonarDisplayLayout.sideScanCell(area, 0, range, true, age, gaps, alongX, newestAtMinimum);
        var next = SonarDisplayLayout.sideScanCell(area, 0, range, true, nextAge, gaps, alongX, newestAtMinimum);
        return alongX ? new Span(Math.min(cell.left(), next.left()), Math.max(cell.right(), next.right()))
                : new Span(Math.min(cell.bottom(), next.bottom()), Math.max(cell.top(), next.top()));
    }

    int size() { return size; }
    float low(int i) { return low[i]; }
    float high(int i) { return high[i]; }
    int color(int i) { return colors[i]; }

    record Span(float low, float high) {}
}

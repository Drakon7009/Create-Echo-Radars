package org.rassvet.create_echo_radars.client;

import org.rassvet.create_echo_radars.content.sonar.SonarDisplayLayout;
import org.rassvet.create_echo_radars.content.sonar.SonarDisplayProjection;
import org.rassvet.create_echo_radars.content.sonar.SonarReturn;

import java.util.List;

/** Projected echoes for one angular layout. Animation and the monitor transform stay live. */
final class SonarForwardMesh {
    private final SonarDisplayLayout.AngularLayout layout;
    private final float[] vertices;
    private final float[] distances;
    private final int[] rgb;
    private int size;
    private SonarDisplayLayout.Area area;
    private int displayRange;
    private int sector;
    private boolean gaps;
    private float gain;
    private float speckle;
    private SonarPalette palette;

    SonarForwardMesh(SonarDisplayLayout.AngularLayout layout) {
        this.layout = layout;
        int visible = 0;
        for (boolean included : layout.visible()) if (included) visible++;
        vertices = new float[visible * 8];
        distances = new float[visible];
        rgb = new int[visible];
    }

    /** The owner replaces this mesh whenever the return list or angular layout changes. */
    void prepare(List<SonarReturn> returns, SonarDisplayLayout.Area area, int displayRange, int sector,
                 boolean gaps, float gain, float speckle, SonarPalette palette) {
        boolean rangeChanged = displayRange != this.displayRange;
        boolean project = rangeChanged || !area.equals(this.area) || sector != this.sector || gaps != this.gaps;
        boolean recolor = rangeChanged || gain != this.gain || speckle != this.speckle || palette != this.palette;
        if (!project && !recolor) return;
        // Compact visible bins without sorting. The draw order matters for overlapping echoes.
        size = 0;
        for (int i = 0; i < returns.size(); i++) {
            if (!layout.visible()[i]) continue;
            SonarReturn hit = returns.get(i);
            if (hit.rangeBin() >= displayRange) continue;
            if (project) {
                var cell = SonarDisplayProjection.echoCell(hit.rangeBin(), displayRange,
                        layout.bearings()[i], layout.resolutions()[i], sector, gaps);
                int offset = size * 8;
                point(offset, cell.outerLeft(), area);
                point(offset + 2, cell.outerRight(), area);
                point(offset + 4, cell.innerRight(), area);
                point(offset + 6, cell.innerLeft(), area);
                distances[size] = hit.normalizedDistance();
            }
            if (recolor) {
                float grainNoise = noise(hit.beam() / 3 * 7349 ^ hit.rangeBin() / 2 * 9151);
                float grain = 1 - speckle + grainNoise * speckle * 2;
                float linearStrength = Math.max(0, Math.min(1, hit.intensity() * grain * gain));
                // Preserve the display-referred palette and the original float-to-byte truncation.
                float strength = (float) Math.pow(linearStrength, 0.55);
                rgb[size] = palette.color(strength).opaqueVertexColor() & 0x00ffffff;
            }
            size++;
        }
        this.area = area;
        this.displayRange = displayRange;
        this.sector = sector;
        this.gaps = gaps;
        this.gain = gain;
        this.speckle = speckle;
        this.palette = palette;
    }

    private void point(int offset, SonarDisplayProjection.Point point, SonarDisplayLayout.Area area) {
        vertices[offset] = (float) (area.centerX() + point.x() * area.width() * 0.5);
        vertices[offset + 1] = (float) (area.centerZ() + point.z() * area.height() * 0.5);
    }

    private static float noise(int value) {
        value ^= value << 13;
        value ^= value >>> 17;
        value ^= value << 5;
        return (value & 0x7fffffff) / (float) Integer.MAX_VALUE;
    }

    int size() { return size; }
    float[] vertices() { return vertices; }
    float distance(int i) { return distances[i]; }
    int color(int i, float alpha) { return rgb[i] | (int) (alpha * 255) << 24; }
}

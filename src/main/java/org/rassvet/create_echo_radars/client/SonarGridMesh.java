package org.rassvet.create_echo_radars.client;

import org.rassvet.create_echo_radars.content.sonar.SonarDisplayLayout;
import org.rassvet.create_echo_radars.content.sonar.SonarDisplayLayout.Area;
import org.rassvet.create_echo_radars.content.sonar.SonarDisplayProjection;
import org.rassvet.create_echo_radars.content.sonar.SonarDisplayProjection.Point;
import org.rassvet.create_echo_radars.content.sonar.SonarType;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

/** Static grid geometry. Collinear pixels share a quad, keeping the original raster and intersection colours. */
final class SonarGridMesh {
    private static final int ARC_STEPS = 48;
    private static final int RESOLUTION = 256;

    record Key(Area area, SonarType type, int sector, boolean historyAlongX) {}
    record Span(float left, float right, float bottom, float top,
                float red, float green, float blue, float alpha) {}

    private final Area area;
    private final int columns, rows;
    private final float pixelWidth, pixelHeight;
    private final BitSet occupied;
    private final List<Span> spans = new ArrayList<>();

    static List<Span> build(Key key) {
        var grid = new SonarGridMesh(key.area, key.type == SonarType.MECHANICAL_IMAGING_C);
        switch (key.type) {
            case FORWARD_LOOKING_F -> grid.fan(key.sector);
            case MECHANICAL_IMAGING_C -> grid.circle();
            case SIDE_SCAN_D -> grid.waterfall(key.historyAlongX);
            case ECHO_SOUNDER_A -> throw new IllegalArgumentException("The depth map draws its own scale");
        }
        return grid.spans();
    }

    SonarGridMesh(Area area, boolean centerPixel) {
        this.area = area;
        float unit = area.minSize() / RESOLUTION;
        // An odd raster puts the axes on the central pixel of a circular display.
        columns = Math.max(1, Math.round(area.width() / unit)) | (centerPixel ? 1 : 0);
        rows = Math.max(1, Math.round(area.height() / unit)) | (centerPixel ? 1 : 0);
        pixelWidth = area.width() / columns;
        pixelHeight = area.height() / rows;
        occupied = new BitSet(columns * rows);
    }

    List<Span> spans() {
        return List.copyOf(spans);
    }

    private void fan(int sector) {
        double halfSector = Math.toRadians(sector / 2.0);
        for (int ring = 1; ring <= 4; ring++) {
            float distance = ring / 4f;
            Point previous = displayPoint(SonarDisplayProjection.project(distance, -halfSector,
                    sector), area);
            for (int step = 1; step <= ARC_STEPS; step++) {
                double angle = -halfSector + 2 * halfSector * step / ARC_STEPS;
                Point next = displayPoint(SonarDisplayProjection.project(distance, angle,
                        sector), area);
                line(previous, next, 0.72f, 0.76f, 0.78f, 0.55f);
                previous = next;
            }
        }
        for (int ray = 0; ray <= 4; ray++) {
            double angle = -halfSector + 2 * halfSector * ray / 4.0;
            Point apex = displayPoint(SonarDisplayProjection.project(0, angle,
                    sector), area);
            Point edge = displayPoint(SonarDisplayProjection.project(1, angle,
                    sector), area);
            line(apex, edge, 0.72f, 0.76f, 0.78f, ray == 2 ? 0.72f : 0.55f);
        }
    }

    private void circle() {
        float maximum = SonarDisplayLayout.circularGeometry(area, 1).radius();
        for (int ring = 1; ring <= 4; ring++) {
            float radius = maximum * ring / 4f;
            Point previous = null;
            for (int step = 0; step <= ARC_STEPS * 2; step++) {
                double angle = Math.PI * 2 * step / (ARC_STEPS * 2.0);
                Point next = new Point(area.centerX() + Math.sin(angle) * radius,
                        area.centerZ() + Math.cos(angle) * radius);
                if (previous != null) line(previous, next,
                        0.55f, 0.65f, 0.68f, 0.45f);
                previous = next;
            }
        }
        line(new Point(area.centerX(), area.centerZ() - maximum),
                new Point(area.centerX(), area.centerZ() + maximum),
                0.55f, 0.65f, 0.68f, 0.45f);
        line(new Point(area.centerX() - maximum, area.centerZ()),
                new Point(area.centerX() + maximum, area.centerZ()),
                0.55f, 0.65f, 0.68f, 0.45f);
    }

    private void waterfall(boolean historyAlongX) {
        for (int division = 1; division < 5; division++) {
            if (historyAlongX) {
                float x = area.left() + area.width() * division / 5f;
                line(new Point(x, area.bottom()),
                        new Point(x, area.top()),
                        0.55f, 0.65f, 0.68f, 0.32f);
            } else {
                float z = area.bottom() + area.height() * division / 5f;
                line(new Point(area.left(), z),
                        new Point(area.right(), z),
                        0.55f, 0.65f, 0.68f, 0.32f);
            }
        }
        if (historyAlongX) {
            line(new Point(area.left(), area.centerZ()),
                    new Point(area.right(), area.centerZ()),
                    0.75f, 0.8f, 0.82f, 0.72f);
        } else {
            line(new Point(area.centerX(), area.bottom()),
                    new Point(area.centerX(), area.top()),
                    0.75f, 0.8f, 0.82f, 0.72f);
        }
        for (int division = 1; division <= 3; division++) {
            float offset = (historyAlongX ? area.height() : area.width())
                    * 0.47f * division / 3f;
            for (int side : new int[]{-1, 1}) {
                if (historyAlongX) {
                    float z = area.centerZ() + side * offset;
                    line(new Point(area.left(), z),
                            new Point(area.right(), z),
                            0.55f, 0.65f, 0.68f, division == 3 ? 0.5f : 0.3f);
                } else {
                    float x = area.centerX() + side * offset;
                    line(new Point(x, area.bottom()),
                            new Point(x, area.top()),
                            0.55f, 0.65f, 0.68f, division == 3 ? 0.5f : 0.3f);
                }
            }
        }
    }

    private static Point displayPoint(Point point, Area area) {
        return new Point(area.centerX() + point.x() * area.width() * 0.5,
                area.centerZ() + point.z() * area.height() * 0.5);
    }

    private int column(double x) {
        return Math.clamp((int) Math.floor(((float) x - area.left()) / pixelWidth), 0, columns - 1);
    }

    private int row(double z) {
        return Math.clamp((int) Math.floor(((float) z - area.bottom()) / pixelHeight), 0, rows - 1);
    }

    void line(Point first, Point second, float red, float green, float blue, float alpha) {
        int x = column(first.x()), z = row(first.z());
        int endX = column(second.x()), endZ = row(second.z());
        int dx = Math.abs(endX - x), stepX = x < endX ? 1 : -1;
        int dz = -Math.abs(endZ - z), stepZ = z < endZ ? 1 : -1;
        int error = dx + dz;
        int startX = x, startZ = z;
        boolean drawing = false;
        while (true) {
            int index = z * columns + x;
            if (!occupied.get(index)) {
                if (!drawing) {
                    drawing = true;
                    startX = x;
                    startZ = z;
                }
                occupied.set(index);
            }
            boolean last = x == endX && z == endZ;
            int doubled = 2 * error;
            boolean advanceX = doubled >= dz, advanceZ = doubled <= dx;
            int nextX = advanceX ? x + stepX : x;
            int nextZ = advanceZ ? z + stepZ : z;
            // End a run before turning a corner or touching an earlier, possibly brighter line.
            if (drawing && (last || (advanceX && advanceZ) || occupied.get(nextZ * columns + nextX))) {
                float left = area.left() + Math.min(startX, x) * pixelWidth;
                float right = area.left() + Math.max(startX, x) * pixelWidth + pixelWidth;
                float bottom = area.bottom() + Math.min(startZ, z) * pixelHeight;
                float top = area.bottom() + Math.max(startZ, z) * pixelHeight + pixelHeight;
                spans.add(new Span(left, right, bottom, top, red, green, blue, alpha));
                drawing = false;
            }
            if (last) return;
            if (advanceX) error += dz;
            if (advanceZ) error += dx;
            x = nextX;
            z = nextZ;
        }
    }
}

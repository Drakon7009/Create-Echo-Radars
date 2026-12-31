package org.rassvet.create_echo_radars.content.sonar;

/** Exact voxel DDA with a fast path for sections proven transparent by a snapshot.
 * Axis boundary times use the same repeated additions as the voxel walker, including
 * its X/Y/Z tie order. Skipping therefore cannot move a hit across a voxel boundary.
 */
public final class SonarSectionSkippingDda {
    private SonarSectionSkippingDda() {}

    public static void trace(double ox, double oy, double oz,
                             double dx, double dy, double dz, double from, double to,
                             Visitor visitor) {
        double distance = from + 1.0e-4;
        if (distance > to + 1.0e-6) return;
        double px = ox + dx * distance, py = oy + dy * distance, pz = oz + dz * distance;
        int x = (int) Math.floor(px), y = (int) Math.floor(py), z = (int) Math.floor(pz);
        int sx = dx > 0 ? 1 : dx < 0 ? -1 : 0;
        int sy = dy > 0 ? 1 : dy < 0 ? -1 : 0;
        int sz = dz > 0 ? 1 : dz < 0 ? -1 : 0;
        double tx = boundary(px, dx, distance, x, sx);
        double ty = boundary(py, dy, distance, y, sy);
        double tz = boundary(pz, dz, distance, z, sz);
        double ax = dx == 0 ? Double.POSITIVE_INFINITY : Math.abs(1 / dx);
        double ay = dy == 0 ? Double.POSITIVE_INFINITY : Math.abs(1 / dy);
        double az = dz == 0 ? Double.POSITIVE_INFINITY : Math.abs(1 / dz);
        double incidence = 1;
        while (true) {
            if (visitor.skipSection(x >> 4, y >> 4, z >> 4)) {
                double exitX = sectionExit(tx, ax, x, sx);
                double exitY = sectionExit(ty, ay, y, sy);
                double exitZ = sectionExit(tz, az, z, sz);
                // Across a run of transparent sections only the crossing axis
                // needs updating. Keep the others at their last known voxel.
                int axis;
                while (true) {
                    if (exitX <= exitY && exitX <= exitZ) {
                        if (exitX > to || !Double.isFinite(exitX)) return;
                        distance = exitX;
                        x = nextSectionCell(x, sx);
                        tx = distance + ax;
                        axis = 0;
                    } else if (exitY <= exitZ) {
                        if (exitY > to || !Double.isFinite(exitY)) return;
                        distance = exitY;
                        y = nextSectionCell(y, sy);
                        ty = distance + ay;
                        axis = 1;
                    } else {
                        if (exitZ > to || !Double.isFinite(exitZ)) return;
                        distance = exitZ;
                        z = nextSectionCell(z, sz);
                        tz = distance + az;
                        axis = 2;
                    }
                    if (!visitor.skipSection(x >> 4, y >> 4, z >> 4)) break;
                    if (axis == 0) exitX = fullSectionExit(tx, ax);
                    else if (axis == 1) exitY = fullSectionExit(ty, ay);
                    else exitZ = fullSectionExit(tz, az);
                }
                // Restore voxel coordinates only once, on entering a mixed
                // section. At a tie, X precedes Y and both precede Z.
                while (tx <= distance) { x += sx; tx += ax; }
                while (ty < distance || (axis == 2 && ty == distance)) { y += sy; ty += ay; }
                while (tz < distance) { z += sz; tz += az; }
                incidence = Math.abs(axis == 0 ? dx : axis == 1 ? dy : dz);
            }

            // In a mixed section, only the stepped coordinate can cross its edge.
            while (true) {
                if (!visitor.visit(x, y, z, distance, incidence)) return;
                if (tx <= ty && tx <= tz) {
                    if (tx > to) return;
                    x += sx; distance = tx; tx += ax; incidence = Math.abs(dx);
                    if ((x & 15) == (sx > 0 ? 0 : 15)) break;
                } else if (ty <= tz) {
                    if (ty > to) return;
                    y += sy; distance = ty; ty += ay; incidence = Math.abs(dy);
                    if ((y & 15) == (sy > 0 ? 0 : 15)) break;
                } else {
                    if (tz > to) return;
                    z += sz; distance = tz; tz += az; incidence = Math.abs(dz);
                    if ((z & 15) == (sz > 0 ? 0 : 15)) break;
                }
            }
        }
    }

    private static double fullSectionExit(double next, double delta) {
        // The first boundary has already been calculated. Keep the other 15
        // additions left-associative: multiplying by 15 changes rounding at ties.
        for (int i = 0; i < 15; i++) next += delta;
        return next;
    }

    private static int nextSectionCell(int cell, int step) {
        return step > 0 ? (cell | 15) + 1 : (cell & ~15) - 1;
    }

    private static double sectionExit(double next, double delta, int cell, int step) {
        if (step == 0) return Double.POSITIVE_INFINITY;
        int additional = step > 0 ? 15 - (cell & 15) : cell & 15;
        for (int i = 0; i < additional; i++) next += delta;
        return next;
    }

    private static double boundary(double point, double direction, double start, int cell, int step) {
        if (step == 0) return Double.POSITIVE_INFINITY;
        return start + ((step > 0 ? cell + 1.0 : cell) - point) / direction;
    }

    public interface Visitor extends SonarVoxelDda.CellVisitor {
        boolean skipSection(int x, int y, int z);
    }
}

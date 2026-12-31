package org.rassvet.create_echo_radars.content.sonar;

import net.minecraft.world.phys.Vec3;
import org.rassvet.create_echo_radars.content.sonar.SonarDisplayLayout.Area;
import org.rassvet.create_echo_radars.content.sonar.SonarDisplayProjection.Point;

/** Common monitor-plane coordinates for markers, picking and the cursor ruler.
 * The renderer mirrors the complete plot with a pose transform. Invert it once for input.
 */
public record SonarPlot(SonarMonitorSnapshot snapshot, Area area, int range,
                        boolean historyAlongX, boolean newestAtMinimum, SonarOrientation orientation) {
    public SonarPlot(SonarMonitorSnapshot snapshot, Area area, int range,
                     boolean historyAlongX, boolean newestAtMinimum) {
        this(snapshot, area, Math.max(1, range), historyAlongX, newestAtMinimum, snapshot.displayOrientation());
    }

    public static Area sideArea(Area area) {
        float inset = area.minSize() * 0.115f;
        return new Area(area.left() + inset, area.right() - inset,
                area.bottom() + inset, area.top() - inset);
    }

    public double sourceX(Area display, double x) {
        return snapshot.mirrorDisplay() ? display.left() + display.right() - x : x;
    }

    /** Radars has already undone the monitor facing and the 0.9 scale of a single panel. */
    public Point worldHit(Area display, double normalizedX, double normalizedZ) {
        if (!(Math.abs(normalizedX) <= 1 && Math.abs(normalizedZ) <= 1) || snapshot.dry()) return null;
        double x = display.centerX() + normalizedX * display.width() * 0.5;
        return new Point(sourceX(display, x), display.centerZ() + normalizedZ * display.height() * 0.5);
    }

    /** Returns the same unmirrored marker position for drawing and hit-testing. */
    public Point marker(Vec3 worldPosition) {
        if (snapshot.dry()) return null;
        Vec3 relative = worldPosition.subtract(snapshot.displayOrigin());
        if (relative.lengthSqr() > (double) snapshot.range() * snapshot.range()) return null;
        boolean mechanical = snapshot.sonarType() == SonarType.MECHANICAL_IMAGING_C;
        SonarMath.Projection projected = mechanical ? SonarMath.projectHorizontal(relative, orientation)
                : SonarMath.project(relative, orientation);
        if (!SonarDisplayLayout.trackInsideDisplayRange(projected.range(), range)) return null;
        if (mechanical) {
            double scale = SonarDisplayLayout.circularGeometry(area, range).radius() / range;
            return new Point(area.centerX() + projected.side() * scale,
                    area.centerZ() + projected.forward() * scale);
        }
        double normalized = projected.range() / range;
        if (snapshot.sonarType() == SonarType.SIDE_SCAN_D) {
            // SideScanGeometry places the paired emitters on the front and rear faces.
            double across = Math.copySign(normalized * 0.94, projected.forward());
            double edge = newestAtMinimum ? -0.9 : 0.9;
            return historyAlongX ? map(edge, across) : map(across, edge);
        }
        if (!SonarKinematics.insideCone(projected, snapshot.horizontalSector(),
                snapshot.verticalSector(), snapshot.range())) return null;
        Point local = snapshot.sonarType() == SonarType.ECHO_SOUNDER_A
                ? EchoSounderDepth.angularPoint(projected.bearingDegrees(),
                        Math.toDegrees(Math.atan2(projected.up(), Math.hypot(projected.forward(), projected.side()))),
                        snapshot.horizontalSector(), snapshot.verticalSector())
                : SonarDisplayProjection.project(normalized, Math.atan2(projected.side(), projected.forward()),
                        snapshot.horizontalSector());
        return local == null ? null : map(local.x(), local.z());
    }

    private Point map(double x, double z) {
        return new Point(area.centerX() + x * area.width() * 0.5,
                area.centerZ() + z * area.height() * 0.5);
    }

    /** A geometric ruler, independent of whether the current sweep returned an echo. */
    public Measurement measure(double x, double z) {
        if (snapshot.dry() || !Double.isFinite(x) || !Double.isFinite(z)
                || x < area.left() || x > area.right() || z < area.bottom() || z > area.top()) return null;
        double dx = x - area.centerX();
        double dz = z - area.centerZ();
        double lateral;
        double forward;
        switch (snapshot.sonarType()) {
            case FORWARD_LOOKING_F -> {
                double half = Math.toRadians(snapshot.horizontalSector() * 0.5);
                lateral = dx * 2 / area.width() * Math.max(0.01, Math.sin(half)) / 0.9;
                forward = 0.5 - dz / (area.height() * 0.9);
                if (Math.atan2(Math.abs(lateral), forward) > half + 1e-6) return null;
            }
            case MECHANICAL_IMAGING_C -> {
                double radius = SonarDisplayLayout.circularGeometry(area, range).radius();
                lateral = dx / radius;
                forward = dz / radius;
            }
            case SIDE_SCAN_D -> {
                double across = historyAlongX ? dz / area.height() : dx / area.width();
                double fraction = across / 0.47;
                if (Math.abs(fraction) > 1.000001) return null;
                return new Measurement(Math.min(1, Math.abs(fraction)) * range,
                        Math.copySign(90.0, fraction));
            }
            default -> { return null; } // The sounder reports sampled depth instead.
        }
        double distance = Math.hypot(lateral, forward);
        if (distance > 1.000001) return null;
        double bearing = distance < 1e-8 ? 0 : Math.toDegrees(Math.atan2(lateral, forward));
        if (snapshot.sonarType() == SonarType.MECHANICAL_IMAGING_C && bearing < 0) bearing += 360;
        return new Measurement(Math.min(1, distance) * range, bearing);
    }

    public static final int WATERFALL_TICKS = 200;

    public double ageSeconds(double x, double z) {
        double fraction = historyAlongX ? (x - area.left()) / area.width() : (z - area.bottom()) / area.height();
        if (!newestAtMinimum) fraction = 1 - fraction;
        return Math.round(Math.clamp(fraction, 0, 1) * WATERFALL_TICKS / 2) / 10.0;
    }

    public record Measurement(double metres, double bearingDegrees) {}
}

package org.rassvet.create_echo_radars.content.sonar;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** The same world-space transducers define contact acquisition and debug visibility rays. */
public final class SonarContactVolume {
    private final int range;
    private final int horizontal;
    private final int vertical;
    private final AABB bounds;
    private final @Nullable Beam front;
    private final @Nullable Beam rear;

    private SonarContactVolume(int range, int horizontal, int vertical, AABB bounds,
                               @Nullable Beam front, @Nullable Beam rear) {
        this.range = range;
        this.horizontal = horizontal;
        this.vertical = vertical;
        this.bounds = bounds;
        this.front = front;
        this.rear = rear;
    }

    public static SonarContactVolume of(SonarType type, Vec3 origin, SonarOrientation orientation,
                                        int range, int horizontal, int vertical, int tilt,
                                        SideScanGeometry.Emitters active) {
        AABB bounds = new AABB(origin, origin).inflate(range);
        if (type != SonarType.SIDE_SCAN_D) {
            // The supplied basis already includes head rotation and tilt.
            return new SonarContactVolume(range, horizontal, vertical, bounds,
                    new Beam(origin, orientation), null);
        }
        Vec3 offset = orientation.forward().scale(SideScanGeometry.EMITTER_FORWARD_OFFSET);
        double yaw = SideScanGeometry.CENTER_YAW_DEGREES;
        Beam front = active.accepts(yaw) ? new Beam(origin.add(offset),
                SideScanGeometry.beamOrientation(orientation, yaw, tilt)) : null;
        Beam rear = active.accepts(-yaw) ? new Beam(origin.subtract(offset),
                SideScanGeometry.beamOrientation(orientation, -yaw, tilt)) : null;
        return new SonarContactVolume(range, horizontal, vertical,
                bounds.inflate(Math.abs(offset.x), Math.abs(offset.y), Math.abs(offset.z)), front, rear);
    }

    public AABB bounds() {
        return bounds;
    }

    /** Returns the actual emitting face, or null if the target lies outside all live beams. */
    @Nullable
    public Vec3 sourceFor(Vec3 target) {
        if (contains(front, target)) return front.origin;
        if (contains(rear, target)) return rear.origin;
        return null;
    }

    private boolean contains(@Nullable Beam beam, Vec3 target) {
        return beam != null && SonarMath.insideCone(target.subtract(beam.origin), beam.orientation,
                horizontal, vertical, range);
    }

    private record Beam(Vec3 origin, SonarOrientation orientation) {}
}

package org.rassvet.create_echo_radars.content.sonar;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** The actual shaft travel this tick, independent of the terrain sampler's look-ahead. */
record MechanicalContactSweep(Vec3 pivot, SonarOrientation base, float previousAngle,
                              float angle, float speed, int range, int verticalSector,
                              int tilt, int heightLimit) {
    AABB bounds() {
        // The rotating emitter lies up to 0.6 * sqrt(2) blocks from the pivot.
        return new AABB(pivot, pivot).inflate(range + 1);
    }

    boolean crosses(Vec3 target) {
        return crosses(SonarMath.project(target.subtract(pivot), base));
    }

    private boolean crosses(SonarMath.Projection target) {
        return SonarRotation.crossedAngle(previousAngle, angle, (float) target.bearingDegrees(), speed);
    }

    /** Use the shaft axis for azimuth, then the actual moving emitter for range and elevation. */
    @Nullable
    Vec3 emitterFor(Vec3 target) {
        var local = SonarMath.project(target.subtract(pivot), base);
        if (!crosses(local)) return null;
        float yaw = (float) local.bearingDegrees();
        double offset = SonarRotation.mechanicalEmitterDistance(yaw);
        double horizontal = Math.hypot(local.forward(), local.side()) - offset;
        double up = local.up();
        if (horizontal < 0 || horizontal * horizontal + up * up > (double) range * range) return null;
        double pitch = Math.toDegrees(Math.atan2(up, horizontal));
        if (Math.abs(pitch - tilt) > verticalSector * 0.5) return null;
        double radians = Math.toRadians(tilt);
        if (Math.abs(up * Math.cos(radians) - horizontal * Math.sin(radians)) > heightLimit) return null;
        return pivot.add(base.direction(yaw, 0).scale(offset));
    }
}

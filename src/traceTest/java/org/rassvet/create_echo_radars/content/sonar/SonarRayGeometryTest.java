package org.rassvet.create_echo_radars.content.sonar;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import org.rassvet.create_echo_radars.content.sonar.SonarScanManager.Descriptor;
import org.rassvet.create_echo_radars.content.sonar.SonarScanManager.RayState;
import org.rassvet.create_echo_radars.content.sonar.SonarScanManager.ScanGeometry;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SonarRayGeometryTest {
    private static final Vec3 ORIGIN = new Vec3(-16.001, 12.5, 48);

    @Test
    void primaryAndRefinementRaysMatchTheOriginalPerRayMathOnARolledMount() {
        for (SonarType type : SonarType.values()) {
            for (int tilt : new int[]{-15, 0, 13}) {
                Descriptor pose = pose(type, ORIGIN, tilt);
                var geometry = new ScanGeometry(pose);
                var samples = List.of(356f, 358f, 0f, 2f, 90.25f, 181f);
                var rays = geometry.createRays(samples, SideScanGeometry.Emitters.BOTH);
                int columns = switch (type) {
                    case MECHANICAL_IMAGING_C -> samples.size();
                    case SIDE_SCAN_D -> SideScanGeometry.MAX_HORIZONTAL_BEAMS * 2;
                    default -> pose.horizontalBeams();
                };
                assertEquals(columns * pose.verticalBeams(), rays.size());
                for (int i = 0; i < rays.size(); i++) {
                    RayState ray = rays.get(i);
                    checkRay(pose, ray);
                    if (type == SonarType.MECHANICAL_IMAGING_C) {
                        assertSame(rays.get(i - i % pose.verticalBeams()).origin, ray.origin);
                        continue;
                    }
                    var children = type == SonarType.SIDE_SCAN_D
                            ? SonarAdaptiveTracePlan.sideScanRefinementsForHit(ray.leaf, 73.25, pose.traceSettings())
                            : SonarAdaptiveTracePlan.refinementsForHit(ray.leaf, 73.25, pose.traceSettings());
                    assertEquals(pose.additionalRays(), children.size());
                    for (var child : children) {
                        RayState refinement = geometry.ray(child);
                        assertSame(ray.origin, refinement.origin);
                        checkRay(pose, refinement);
                    }
                }
            }
        }
    }

    @Test
    void independentSideScansKeepTheirOwnPoseAndEmitterSelection() {
        Descriptor oldPose = pose(SonarType.SIDE_SCAN_D, ORIGIN, 13);
        Descriptor newPose = pose(SonarType.SIDE_SCAN_D, ORIGIN.add(32, -4, 12), -15);
        var oldScan = new ScanGeometry(oldPose);
        var newScan = new ScanGeometry(newPose);
        for (var emitters : SideScanGeometry.Emitters.values()) {
            var oldRays = oldScan.createRays(List.of(), emitters);
            var newRays = newScan.createRays(List.of(), emitters);
            assertEquals(SideScanGeometry.createLeaves(oldPose.horizontalBeams(), oldPose.verticalBeams(), emitters),
                    oldRays.stream().map(ray -> ray.leaf).toList());
            for (int i = 0; i < oldRays.size(); i++) {
                checkRay(oldPose, oldRays.get(i));
                checkRay(newPose, newRays.get(i));
                assertNotEquals(oldRays.get(i).origin, newRays.get(i).origin);
            }
        }
    }

    private static Descriptor pose(SonarType type, Vec3 origin, int tilt) {
        Vec3 forward = new Vec3(1, 2, -2).normalize();
        Vec3 right = new Vec3(2, 1, 2).normalize();
        Vec3 up = right.cross(forward).normalize();
        return new Descriptor(BlockPos.ZERO, origin, origin.add(0, 0.25, -0.5),
                forward, right, up, right, forward.scale(-1), up,
                type, 256, type.defaultHorizontalAngle(), type.defaultVerticalAngle(),
                tilt, 359.375f, 2f, 100, true, 9, 7, 8, true, 5, false, false);
    }

    private static void checkRay(Descriptor pose, RayState ray) {
        var settings = pose.traceSettings();
        var leaf = ray.leaf;
        var axes = new SonarOrientation(pose.forward(), pose.right(), pose.up());
        double pitch = SonarAdaptiveTracePlan.pitch(leaf, settings);
        Vec3 origin = pose.origin();
        Vec3 direction;
        if (pose.type() == SonarType.MECHANICAL_IMAGING_C) {
            var display = new SonarOrientation(pose.displayForward(), pose.displayRight(), pose.displayUp());
            float bearing = MechanicalScanPlan.absoluteBearing(leaf, pose.mechanicalAngle(), settings);
            origin = MechanicalScanPlan.emitterOrigin(pose.displayOrigin(), display, bearing);
            direction = MechanicalScanPlan.sampleOrientation(display, bearing, pose.tiltAngle()).direction(0, pitch);
        } else if (pose.type() == SonarType.SIDE_SCAN_D) {
            origin = origin.add(pose.forward().scale(SideScanGeometry.emitterForwardOffset(leaf)));
            direction = SideScanGeometry.rayDirection(axes, settings, leaf, pose.tiltAngle());
        } else {
            direction = axes.direction(SonarAdaptiveTracePlan.bearing(leaf, settings), pitch);
        }
        assertEquals(origin, ray.origin);
        assertEquals(direction, ray.direction);
        for (double distance : new double[]{0, 15.9999, 73.25, 256}) {
            Vec3 hit = origin.add(direction.scale(distance + 1.0e-4));
            assertEquals(new SideScanHitFilter.Cell((int) Math.floor(hit.x),
                    (int) Math.floor(hit.y), (int) Math.floor(hit.z)), ray.hitCell(distance));
        }
    }
}

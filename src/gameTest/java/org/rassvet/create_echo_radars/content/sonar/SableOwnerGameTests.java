package org.rassvet.create_echo_radars.content.sonar;

import com.happysg.radar.api.radar.RadarDetectionSettings;
import com.happysg.radar.block.radar.track.RadarTrackUtil;
import com.happysg.radar.block.radar.track.TrackCategory;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestGenerator;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.GameTestHooks;
import org.rassvet.create_echo_radars.CreateEchoRadars;

import java.util.List;

/** Opt-in, development-only. No fixture is registered in a player's world. */
@GameTestHolder(CreateEchoRadars.MOD_ID)
public final class SableOwnerGameTests {
    @GameTestGenerator
    public static List<TestFunction> generate() {
        if (!Boolean.getBoolean("echo.sableGameTest") || !GameTestHooks.isGametestServer()) return List.of();
        return List.of(new TestFunction("echo_sable", "sonar_sable_plot_owner",
                CreateEchoRadars.MOD_ID + ":sonar_test_room", 100, 0, true, SableOwnerGameTests::run));
    }

    private static void run(GameTestHelper test) {
        test.assertTrue(test.getLevel().getServer() instanceof GameTestServer,
                "Only the isolated GameTest server may allocate test plots");
        BlockPos world = test.absolutePos(new BlockPos(3, 4, 5));
        if (ModList.get().isLoaded("sable")) {
            WithSable.run(test, world.getCenter());
        } else {
            test.assertFalse(SableSonarCompat.hasLoadedSubLevels(test.getLevel()), "Unexpected Sable state");
            test.assertTrue(SableSonarCompat.visibilityTargets(test.getLevel(), world).isEmpty(),
                    "No-Sable debug lookup returned targets");
            test.assertTrue(SableSonarCompat.scanShipTracks(test.getLevel(), world, new AABB(world).inflate(8),
                    (id, position) -> true).isEmpty(), "No-Sable scan returned contacts");
            test.assertTrue(snapshot(test, world, world.getCenter(), new Vec3(1, 0, 0)).isEmpty(),
                    "No-Sable capture returned a plot");
        }
        test.succeed();
    }

    private static SableSonarCompat.Snapshot snapshot(GameTestHelper test, BlockPos sourceBlock,
                                                       Vec3 origin, Vec3 direction) {
        return SableSonarCompat.captureFromBlock(test.getLevel(), sourceBlock, origin,
                SonarOrientation.flatFromForward(direction), 16, 60, 40,
                List.of(new SableSonarCompat.RaySegment(origin, direction, 0, 6)));
    }

    // Keep every optional class reference in the nested class. Both ships exist
    // for a single server callback, with no simulation step between assertions.
    private static final class WithSable {
        static void run(GameTestHelper test, Vec3 center) {
            var container = SubLevelContainer.getContainer(test.getLevel());
            test.assertTrue(container != null, "Sable has no server container");
            int before = container.getLoadedCount();
            SubLevel first = allocate(container, center);
            try {
                SubLevel second = allocate(container, center);
                try {
                    build(test, first, 2, Blocks.IRON_BLOCK);
                    build(test, second, 4, Blocks.GOLD_BLOCK);
                    // The sensors coincide in world space but live in distinct storage chunks.
                    checkOverlap(test, first, second, center, 0);
                    checkOverlap(test, first, second, center.add(2, 1, 1), Math.PI / 2);
                    checkMechanical(test, first, second, center.add(3, 0, 0));
                } finally {
                    container.removeSubLevel(second, SubLevelRemovalReason.REMOVED);
                }
            } finally {
                container.removeSubLevel(first, SubLevelRemovalReason.REMOVED);
            }
            test.assertTrue(container.getLoadedCount() == before, "Test leaked a Sable plot");
        }

        private static SubLevel allocate(SubLevelContainer container, Vec3 center) {
            Pose3d pose = new Pose3d();
            pose.position().set(center.x, center.y, center.z);
            return container.allocateNewSubLevel(pose);
        }

        private static void build(GameTestHelper test, SubLevel ship, int distance, Block hull) {
            var plot = ship.getPlot();
            plot.newEmptyChunk(plot.getCenterChunk());
            var blocks = plot.getEmbeddedLevelAccessor();
            test.assertTrue(blocks.setBlock(BlockPos.ZERO, CreateEchoRadars.SONAR.get()
                    .defaultBlockState().setValue(SonarBlock.FACING, Direction.EAST), 3),
                    "Failed to place the plot sonar");
            test.assertTrue(blocks.setBlock(BlockPos.ZERO.east(distance), hull.defaultBlockState(), 3),
                    "Failed to place the plot hull");
            plot.updateBoundingBox();
        }

        private static void move(SubLevel ship, Vec3 center, double yaw) {
            Vec3 storage = ship.getPlot().getCenterBlock().getCenter();
            var pose = ship.logicalPose();
            pose.rotationPoint().set(storage.x, storage.y, storage.z);
            pose.position().set(center.x, center.y, center.z);
            pose.orientation().rotationY(yaw);
            ship.updateBoundingBox();
            ship.updateLastPose();
        }

        private static void checkMechanical(GameTestHelper test, SubLevel first, SubLevel second, Vec3 center) {
            var blocks = first.getPlot().getEmbeddedLevelAccessor();
            test.assertTrue(blocks.setBlock(BlockPos.ZERO, CreateEchoRadars.MECHANICAL_SCANNING_SONAR.get()
                    .defaultBlockState().setValue(SonarBlock.FACING, Direction.WEST), 3),
                    "Could not install the mechanical sonar");
            first.getPlot().updateBoundingBox();
            move(first, center, 0);
            move(second, center, 0);
            // Put the second ship's actual Radars contact directly west of the shaft.
            Vec3 target = center.add(-3.5, 0.25, 0);
            Vec3 targetPose = center.add(target.subtract(RadarTrackUtil.getPosition(second)));
            move(second, targetPose, 0);
            var sonar = (SonarBlockEntity) blocks.getBlockEntity(BlockPos.ZERO);
            BlockPos water = BlockPos.containing(center).west();
            var previous = test.getLevel().getBlockState(water);
            test.getLevel().setBlockAndUpdate(water, Blocks.WATER.defaultBlockState());
            try {
                sonar.setSpeed(-1);
                var shipsOnly = new RadarDetectionSettings(false, true, false, false, false, false, false);
                sonar.applyRadarDetectionSettings(shipsOnly);
                test.assertTrue(sonar.isRunning(), "Plot sensor could not find world water at " + water);
                String id = second.getUniqueId().toString();
                var nearby = SableSonarCompat.scanShipTracks(test.getLevel(), sonar.getBlockPos(),
                        new AABB(water).inflate(8), (candidate, position) -> true);
                test.assertTrue(nearby.stream().noneMatch(t -> t.id().equals(first.getUniqueId().toString())),
                        "A ship received a contact for its own sensor plot");
                test.assertTrue(nearby.stream().anyMatch(t -> t.id().equals(id)),
                        "Radars failed to return the nearby plot");
                sonar.scanMechanicalContacts(359.4f, 359.7f, 0.3f);
                test.assertTrue(sonar.getTracks().isEmpty(), "Ship detected ahead of the beam");
                sonar.scanMechanicalContacts(359.7f, 0, 0.3f);
                var tracks = sonar.getTracks();
                test.assertTrue(tracks.size() == 1, "Expected exactly one selectable ship, got " + tracks.size());
                var track = tracks.iterator().next();
                test.assertTrue(track.id().equals(id) && track.trackCategory() == TrackCategory.SABLE
                                && "Sable:ship".equals(track.entityType()) && track.position().distanceTo(target) < 1e-5,
                        "The contact did not preserve the Radars ship identity and position");
                move(second, targetPose.add(0, 0, -2), 0);
                sonar.scanMechanicalContacts(0, 18, 18);
                test.assertTrue(sonar.getTracks().size() == 1 && track.position().distanceTo(target) < 1e-5,
                        "The last measurement changed between beam passes");
                sonar.scanMechanicalContacts(1, 359, -2);
                test.assertTrue(sonar.getTracks().isEmpty(), "Old ship position survived a reverse pass");
                move(second, targetPose, 0);
                sonar.scanMechanicalContacts(359, 1, 2);
                test.assertTrue(sonar.getTracks().size() == 1, "Cannot reacquire the ship");
                sonar.applyRadarDetectionSettings(new RadarDetectionSettings(false, false, false, false,
                        false, false, false));
                sonar.scanMechanicalContacts(359, 1, 2);
                test.assertTrue(sonar.getTracks().isEmpty(), "Disabled ship detection returned a stale contact");
                sonar.applyRadarDetectionSettings(shipsOnly);
                test.assertTrue(sonar.getTracks().isEmpty(), "Re-enabling ships restored a stale contact");
            } finally {
                test.getLevel().setBlockAndUpdate(water, previous);
            }
        }

        private static void checkOverlap(GameTestHelper test, SubLevel first, SubLevel second,
                                         Vec3 center, double yaw) {
            move(first, center, yaw);
            move(second, center, yaw);
            BlockPos a = first.getPlot().getCenterBlock();
            BlockPos b = second.getPlot().getCenterBlock();
            test.assertFalse(a.equals(b), "Expected distinct plot coordinates");
            var targets = SableSonarCompat.visibilityTargets(test.getLevel(), a);
            test.assertTrue(targets.stream().noneMatch(t -> t.id().equals(first.getUniqueId().toString())),
                    "Debug rays selected their own plot");
            test.assertTrue(targets.stream().anyMatch(t -> t.id().equals(second.getUniqueId().toString())),
                    "Debug rays dropped the overlapping plot");
            Vec3 direction = new Vec3(Math.cos(yaw), 0, -Math.sin(yaw));
            Vec3 origin = center.add(direction.scale(0.55));
            assertHit(test, a, origin, direction, Blocks.GOLD_BLOCK, 2.95);
            assertHit(test, b, origin, direction, Blocks.IRON_BLOCK, 0.95);
            // A stationary source at these world coordinates owns neither plot.
            assertHit(test, BlockPos.containing(center), origin, direction, Blocks.IRON_BLOCK, 0.95);
        }

        private static void assertHit(GameTestHelper test, BlockPos sourceBlock, Vec3 origin,
                                      Vec3 direction, Block expected, double distance) {
            var hit = snapshot(test, sourceBlock, origin, direction).trace(origin, direction, 0, 6);
            test.assertTrue(hit.isPresent(), "Missing hull echo for source " + sourceBlock);
            var actual = hit.orElseThrow();
            test.assertTrue(actual.state().is(expected), "Wrong plot hit: " + actual.state());
            test.assertTrue(Math.abs(actual.distance() - distance) < 1e-5,
                    "Incorrect world-space distance: " + actual.distance());
        }
    }
}

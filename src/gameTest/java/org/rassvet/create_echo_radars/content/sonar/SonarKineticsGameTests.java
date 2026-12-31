package org.rassvet.create_echo_radars.content.sonar;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.util.Mth;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.rassvet.create_echo_radars.CreateEchoRadars;

@GameTestHolder(CreateEchoRadars.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SonarKineticsGameTests {
    private static final String ROOM = "sonar_test_room";
    private static final BlockPos HUB = new BlockPos(4, 5, 4);

    @GameTest(template = ROOM, timeoutTicks = 300)
    public static void motorReversesStopsAndRestartsSweep(GameTestHelper test) {
        // A square ring of water keeps the moving transducer submerged even at the corners.
        for (int x = -2; x <= 2; x++) {
            for (int z = -2; z <= 2; z++) {
                if (x == 0 && z == 0) continue;
                var cell = HUB.offset(x, 0, z);
                boolean wall = Math.max(Math.abs(x), Math.abs(z)) == 2;
                if (!wall) test.setBlock(cell.below(), Blocks.STONE);
                test.setBlock(cell, wall ? Blocks.STONE : Blocks.WATER);
            }
        }
        var rig = new Rig(test, CreateEchoRadars.MECHANICAL_SCANNING_SONAR.get());
        test.setBlock(HUB.below(), AllBlocks.CREATIVE_MOTOR.get().defaultBlockState()
                .setValue(BlockStateProperties.FACING, Direction.UP));
        CreativeMotorBlockEntity motor = test.getBlockEntity(HUB.below());
        rig.drive(motor, 20);
        test.startSequence()
                .thenWaitUntil(rig::awaitPing)
                .thenExecute(() -> {
                    rig.checkSweep(20);
                    rig.drive(motor, -20);
                })
                .thenWaitUntil(rig::awaitPing)
                .thenExecute(() -> {
                    rig.checkSweep(-20);
                    rig.drive(motor, 0);
                })
                .thenWaitUntil(() -> test.assertTrue(rig.sonar.getSpeed() == 0, "Shaft did not stop"))
                .thenExecute(() -> rig.stoppedAngle = rig.sonar.mechanicalAngle())
                // Completed batches may remain visible for the monitor sync window.
                .thenWaitUntil(() -> rig.awaitEmpty(false))
                .thenExecute(() -> {
                    var stopped = rig.read();
                    test.assertTrue(!rig.sonar.isRunning() && stopped.scanAngularSpeed() == 0
                                    && stopped.scanAngle() == rig.stoppedAngle && stopped.frames().isEmpty(),
                            "Paused motor advanced the head or retained expired sectors");
                    rig.drive(motor, 20);
                })
                .thenWaitUntil(rig::awaitPing)
                .thenExecute(() -> {
                    var resumed = rig.checkSweep(20);
                    test.assertTrue(resumed.frames().stream().allMatch(f -> f.startedTick() >= rig.changedAt),
                            "A pre-stop sector appeared after restarting the motor");
                })
                .thenSucceed();
    }

    @GameTest(template = ROOM, timeoutTicks = 360)
    public static void sideScanTracksEachEmitterSeparately(GameTestHelper test) {
        // Different floor heights make a swapped pair detectable even when both faces are wet.
        sideTank(test, Direction.NORTH, 2);
        sideTank(test, Direction.SOUTH, 3);
        var rig = new Rig(test, CreateEchoRadars.SIDE_SCAN_SONAR.get());
        test.startSequence()
                .thenWaitUntil(rig::awaitPing)
                .thenExecute(() -> {
                    rig.checkSides(true, true);
                    rig.openSides(false, true);
                })
                .thenWaitUntil(rig::awaitPing)
                .thenExecute(() -> {
                    rig.checkSides(false, true);
                    rig.openSides(true, false);
                })
                .thenWaitUntil(rig::awaitPing)
                .thenExecute(() -> {
                    rig.checkSides(true, false);
                    rig.openSides(false, false);
                })
                .thenWaitUntil(() -> rig.awaitEmpty(true))
                .thenExecute(() -> test.assertTrue(!rig.sonar.isRunning() && rig.read().dry(),
                        "A fully blocked pair still reported an active transducer"))
                .thenSucceed();
    }

    private static void sideTank(GameTestHelper test, Direction side, int floor) {
        for (int y = 0; y < floor; y++) {
            var row = HUB.below(y);
            if (y > 0) test.setBlock(row, Blocks.STONE);
            test.setBlock(row.relative(side, 4), Blocks.STONE);
            for (int n = 1; n <= 3; n++) {
                var cell = row.relative(side, n);
                test.setBlock(cell.east(), Blocks.STONE);
                test.setBlock(cell.west(), Blocks.STONE);
                if (y == floor - 1) test.setBlock(cell.below(), Blocks.STONE);
                test.setBlock(cell, Blocks.WATER);
            }
        }
    }

    private static final class Rig {
        final GameTestHelper test;
        final SonarBlockEntity sonar;
        final SonarScanManager scans;
        final SonarMonitorDecoder decoder = new SonarMonitorDecoder();
        long changedAt = Long.MIN_VALUE;
        float stoppedAngle;

        Rig(GameTestHelper test, SonarBlock block) {
            this.test = test;
            test.setBlock(HUB, block.defaultBlockState().setValue(SonarBlock.FACING, Direction.NORTH));
            sonar = test.getBlockEntity(HUB);
            var player = test.makeMockPlayer(GameType.SURVIVAL);
            player.setPos(sonar.getBlockPos().getCenter());
            test.assertTrue(sonar.applySettings(player, 16, 3, 4, 0, false, false), "Cannot configure sonar");
            scans = SonarScanManager.get(test.getLevel());
            scans.touch(sonar);
        }

        void drive(CreativeMotorBlockEntity motor, int rpm) {
            changedAt = test.getLevel().getGameTime();
            motor.generatedSpeed.setValue(rpm);
        }

        void openSides(boolean north, boolean south) {
            changedAt = test.getLevel().getGameTime();
            test.setBlock(HUB.north(), north ? Blocks.WATER : Blocks.STONE);
            test.setBlock(HUB.south(), south ? Blocks.WATER : Blocks.STONE);
        }

        void awaitPing() {
            var data = scans.snapshot(sonar.getBlockPos());
            test.assertTrue(data != null && !data.dry() && data.frames().stream()
                            .anyMatch(f -> f.complete() && f.startedTick() > changedAt),
                    "Waiting for a completed ping started after tick " + changedAt);
        }

        void awaitEmpty(boolean dry) {
            var data = scans.snapshot(sonar.getBlockPos());
            test.assertTrue(data != null && data.dry() == dry && data.frames().isEmpty(),
                    "Waiting for all previous frames to clear, dry=" + dry);
        }

        SonarMonitorSnapshot read() {
            var data = decoder.decode(sonar.getMonitorRadarData());
            var server = scans.snapshot(sonar.getBlockPos());
            test.assertTrue(data != null && server != null && data.sonarType() == sonar.getSonarType()
                            && data.dry() == server.dry() && data.frames().equals(server.frames())
                            && data.scanAngleTick() == test.getLevel().getGameTime(),
                    "Monitor lost frames or retained stale sectors");
            return data;
        }

        SonarFrame freshFrame(SonarMonitorSnapshot data) {
            return data.frames().stream().filter(f -> f.complete() && f.startedTick() > changedAt)
                    .findFirst().orElseThrow(() -> new IllegalStateException("Missing fresh frame on the monitor"));
        }

        SonarMonitorSnapshot checkSweep(int rpm) {
            var data = read();
            float delta = Mth.wrapDegrees(data.scanAngle() - sonar.getMechanicalAngle(0));
            test.assertTrue(sonar.isRunning() && sonar.getSpeed() == rpm && data.scanAngle() == sonar.mechanicalAngle()
                            && Math.abs(delta - data.scanAngularSpeed()) < 0.001f && delta * rpm < 0,
                    "Monitor and upright shaft disagree at " + rpm + " RPM");
            var frame = freshFrame(data);
            var angles = frame.scanAngles();
            test.assertTrue(angles.size() >= 2 && !frame.returns().isEmpty(), "Missing sweep or wall echoes");
            for (int i = 1; i < angles.size(); i++) {
                float step = Mth.wrapDegrees(angles.get(i) - angles.get(i - 1));
                test.assertTrue(step == Math.copySign(SonarRotation.MECHANICAL_SCAN_STEP_DEGREES, delta),
                        "Repeated, skipped or reversed sample in sweep at " + rpm + " RPM");
            }
            for (var hit : frame.returns()) {
                double bearing = Math.toRadians(hit.bearingDegrees());
                double axis = Math.max(Math.abs(Math.cos(bearing)), Math.abs(Math.sin(bearing)));
                double distance = hit.normalizedDistance() * data.range() * Math.cos(Math.toRadians(hit.elevationDegrees()));
                // The wall is 1.5 blocks from the centre, the emitter 0.6 blocks out along the dominant axis.
                test.assertTrue(angles.contains(hit.bearingDegrees()) && Math.abs(distance * axis - 0.9) < 0.01,
                        "Mechanical return outside its sector or at the wrong wall distance");
            }
            return data;
        }

        void checkSides(boolean north, boolean south) {
            var data = read();
            boolean positive = false, negative = false;
            for (var hit : freshFrame(data).returns()) {
                boolean front = hit.bearingDegrees() > 0;
                test.assertTrue(front ? north : south, "Obstructed emitter produced a false echo at "
                        + hit.normalizedDistance() * data.range() + " m");
                double drop = -Math.sin(Math.toRadians(hit.elevationDegrees())) * hit.normalizedDistance() * data.range();
                // The acoustic origin lies 1/32 block below centre. Both fans point down at 45 degrees.
                double expected = (front ? 2 : 3) - 0.5 - 1.0 / 32;
                test.assertTrue(Math.abs(Math.abs(hit.bearingDegrees()) - 90) < 2 && hit.intensity() > 0
                                && Math.abs(drop - expected) < 0.02,
                        "Unexpected side-scan return at " + hit.bearingDegrees() + " degrees, pitch "
                                + hit.elevationDegrees() + ", intensity " + hit.intensity() + ", drop " + drop
                                + " (expected " + expected + "), north=" + north + ", south=" + south);
                if (front) positive = true;
                else negative = true;
            }
            test.assertTrue(sonar.isRunning() && positive == north && negative == south,
                    "A submerged side-scan emitter stopped returning echoes");
        }
    }
}

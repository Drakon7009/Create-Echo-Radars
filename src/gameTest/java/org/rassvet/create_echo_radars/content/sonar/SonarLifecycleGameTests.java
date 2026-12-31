package org.rassvet.create_echo_radars.content.sonar;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.rassvet.create_echo_radars.CreateEchoRadars;

@GameTestHolder(CreateEchoRadars.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SonarLifecycleGameTests {
    private static final String ROOM = "sonar_test_room";

    @GameTest(template = ROOM)
    public static void sideContactsUseTwoNarrowFansAndLiveEmitters(GameTestHelper test) {
        BlockPos pos = new BlockPos(4, 5, 4);
        test.setBlock(pos.north(), Blocks.WATER);
        test.setBlock(pos.south(), Blocks.WATER);
        test.setBlock(pos, CreateEchoRadars.SIDE_SCAN_SONAR.get().defaultBlockState()
                .setValue(SonarBlock.FACING, Direction.NORTH));
        SonarBlockEntity sonar = test.getBlockEntity(pos);
        var front = test.spawnWithNoFreeWill(EntityType.PIG, pos.north(2).below(2));
        var rear = test.spawnWithNoFreeWill(EntityType.PIG, pos.south(2).below(2));
        var offAxis = test.spawnWithNoFreeWill(EntityType.PIG, pos.north(2).east().below(2));
        var center = sonar.emitterPosition();
        double drop = 2 - SideScanGeometry.EMITTER_FORWARD_OFFSET;
        front.setPos(center.add(0, -drop - front.getBbHeight() / 2, -2));
        rear.setPos(center.add(0, -drop - rear.getBbHeight() / 2, 2));
        offAxis.setPos(center.add(0.35, -drop - offAxis.getBbHeight() / 2, -2));
        Runnable ping = () -> sonar.scanEntitiesAtScanStart(center, sonar.orientation(), 16, 3, 60,
                sonar.activeSideEmitters());
        ping.run();
        var first = sonar.getTracks();
        test.assertTrue(first.size() == 2 && first.stream().noneMatch(t -> t.id().equals(offAxis.getStringUUID())),
                "A tall fan accepted a target outside its narrow horizontal beam");
        test.setBlock(pos.north(), Blocks.STONE);
        test.assertTrue(sonar.getTracks().size() == 1
                        && sonar.getTracks().iterator().next().id().equals(rear.getStringUUID()),
                "The blocked front track leaked into the next network read");
        ping.run();
        test.setBlock(pos.north(), Blocks.WATER);
        test.assertTrue(sonar.getTracks().size() == 1, "Opening a face resurrected an old contact");
        ping.run();
        test.assertTrue(sonar.getTracks().size() == 2, "Reopened side failed to reacquire the target");
        rear.discard();
        ping.run();
        test.assertTrue(sonar.getTracks().size() == 1
                        && sonar.getTracks().iterator().next().id().equals(front.getStringUUID()),
                "A departed target survived a complete new ping");
        test.succeed();
    }

    @GameTest(template = ROOM)
    public static void monitorPayloadIsSharedAndInvalidatedOnDrain(GameTestHelper test) {
        BlockPos pos = new BlockPos(4, 4, 4);
        test.setBlock(pos.north(), Blocks.WATER);
        test.setBlock(pos, CreateEchoRadars.SONAR.get().defaultBlockState()
                .setValue(SonarBlock.FACING, Direction.NORTH));
        SonarBlockEntity sonar = test.getBlockEntity(pos);
        var wet = sonar.getMonitorRadarData();
        test.assertTrue(wet == sonar.getMonitorRadarData(), "Same-tick monitor request rebuilt its payload");
        test.setBlock(pos.north(), Blocks.STONE);
        test.startSequence().thenIdle(2).thenExecute(() -> {
            var dry = sonar.getMonitorRadarData();
            var id = org.rassvet.create_echo_radars.compat.RadarsApi.SONAR;
            test.assertTrue(wet != dry && dry == sonar.getMonitorRadarData(), "Unexpected dry payload identity");
            test.assertFalse(wet.get(id).orElseThrow().getBoolean("Dry"), "Old payload changed in place");
            var snapshot = SonarMonitorSnapshot.load(dry.get(id).orElseThrow());
            test.assertTrue(snapshot.dry() && snapshot.frames().isEmpty(), "Dry payload retained old echoes");
        }).thenSucceed();
    }

    @GameTest(template = ROOM)
    public static void waterloggedHousingDoesNotSubmergeAnObstructedEmitter(GameTestHelper test) {
        BlockPos pos = new BlockPos(4, 4, 4);
        test.setBlock(pos, CreateEchoRadars.SONAR.get().defaultBlockState()
                .setValue(SonarBlock.FACING, Direction.NORTH).setValue(SonarBlock.WATERLOGGED, true));
        SonarBlockEntity sonar = test.getBlockEntity(pos);
        test.assertFalse(sonar.isEmitterSubmerged(), "Air in front of waterlogged housing counted as water");
        test.setBlock(pos.north(), Blocks.OAK_SLAB.defaultBlockState()
                .setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED, true));
        test.assertFalse(sonar.isRunning(), "Emitter behind a waterlogged collision shape counted as clear");
        test.setBlock(pos.north(), Blocks.WATER);
        test.assertTrue(sonar.isRunning(), "Unobstructed emitter did not restart");
        test.setBlock(pos, CreateEchoRadars.SIDE_SCAN_SONAR.get().defaultBlockState()
                .setValue(SonarBlock.FACING, Direction.NORTH));
        SonarBlockEntity paired = test.getBlockEntity(pos);
        test.assertTrue(paired.isRunning(), "Forward side-scan emitter was ignored");
        test.setBlock(pos.north(), Blocks.STONE);
        test.setBlock(pos.south(), Blocks.WATER);
        test.assertTrue(paired.isRunning(), "Rear side-scan emitter was ignored");
        test.setBlock(pos.south(), Blocks.STONE);
        test.assertFalse(paired.isRunning(), "Blocked pair reported water");
        test.succeed();
    }

    @GameTest(template = ROOM)
    public static void drainRemovesTracksBeforeNextPing(GameTestHelper test) {
        BlockPos pos = new BlockPos(4, 4, 7);
        for (int i = 1; i <= 4; i++) test.setBlock(pos.north(i), Blocks.WATER);
        test.setBlock(pos, CreateEchoRadars.SONAR.get().defaultBlockState()
                .setValue(SonarBlock.FACING, Direction.NORTH));
        SonarBlockEntity sonar = test.getBlockEntity(pos);
        var target = test.spawnWithNoFreeWill(EntityType.PIG, pos.north(3));
        String id = target.getUUID().toString();
        SonarScanManager.get(test.getLevel()).touch(sonar);
        test.assertTrue(sonar.getTracks().stream().anyMatch(track -> id.equals(track.id())),
                "Submerged sonar did not register the test target");
        for (int i = 1; i <= 4; i++) test.setBlock(pos.north(i), Blocks.AIR);
        test.assertTrue(sonar.getTracks().isEmpty(), "Dry sonar still exposes targets");
        target.discard();
        test.startSequence().thenIdle(2).thenExecute(() -> {
            test.setBlock(pos.north(), Blocks.WATER);
            test.assertTrue(sonar.isRunning(), "Emitter did not restart");
        }).thenIdle(2).thenExecute(() -> test.assertTrue(
                sonar.getTracks().stream().noneMatch(track -> id.equals(track.id())),
                "Pre-drain track returned before a new detection")).thenSucceed();
    }

    @GameTest(template = ROOM)
    public static void stoppedShaftDropsUnfinishedSweep(GameTestHelper test) {
        BlockPos pos = new BlockPos(4, 4, 4);
        test.setBlock(pos.north(), Blocks.WATER);
        test.setBlock(pos, CreateEchoRadars.MECHANICAL_SCANNING_SONAR.get().defaultBlockState()
                .setValue(SonarBlock.FACING, Direction.NORTH));
        SonarBlockEntity sonar = test.getBlockEntity(pos);
        SonarScanManager scans = SonarScanManager.get(test.getLevel());
        sonar.setSpeed(32);
        scans.touch(sonar);
        test.assertTrue(scans.snapshot(sonar.getBlockPos()).frames().stream()
                .anyMatch(frame -> frame.completedTick() == 0), "Expected an in-progress sweep");
        sonar.setSpeed(0);
        scans.touch(sonar);
        test.startSequence().thenIdle(2).thenExecute(() -> {
            var stopped = scans.snapshot(sonar.getBlockPos());
            test.assertTrue(!stopped.dry() && stopped.frames().isEmpty(),
                    "Stopped shaft retained a live sweep or reported a dry sensor");
        }).thenSucceed();
    }

    @GameTest(template = ROOM)
    public static void remoteEmitterAndSightLineDoNotLoadChunks(GameTestHelper test) {
        var level = test.getLevel();
        BlockPos local = test.absolutePos(new BlockPos(4, 4, 4));
        BlockPos remote = local.east(8192);
        test.assertTrue(SonarScanManager.loadedChunk(level, remote) == null, "Remote chunk already loaded");
        test.assertTrue(SonarBlockEntity.rayChunksLoaded(level, local.getCenter(), local.north().getCenter()),
                "Local sight line should be available");
        test.assertFalse(SonarBlockEntity.rayChunksLoaded(level, local.getCenter(), remote.getCenter()),
                "Sight line crossed an unloaded region");
        // Simulate an already-resolved offline descriptor without generating a remote chunk.
        var offline = new SonarBlockEntity(remote, CreateEchoRadars.SONAR.get().defaultBlockState()) {
            @Override
            public boolean isRunning() {
                return true;
            }
        };
        offline.setLevel(level);
        test.assertFalse(offline.isEmitterSubmerged(), "Unexpected fluid in an unavailable chunk");
        var scans = SonarScanManager.get(level);
        scans.touch(offline);
        test.assertTrue(scans.snapshot(remote) != null, "No offline scan was scheduled");
        test.assertTrue(SonarScanManager.loadedChunk(level, remote) == null, "Scan forced a synchronous chunk load");
        test.succeed();
    }
}

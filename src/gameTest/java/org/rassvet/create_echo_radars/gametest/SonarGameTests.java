package org.rassvet.create_echo_radars.gametest;

import com.happysg.radar.api.network.RadarNetworkApi;
import com.happysg.radar.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.rassvet.create_echo_radars.CreateEchoRadars;
import org.rassvet.create_echo_radars.compat.RadarsApi;
import org.rassvet.create_echo_radars.content.glass.SonarGlassBlockEntity;
import org.rassvet.create_echo_radars.content.glass.SonarGlassNetwork;
import org.rassvet.create_echo_radars.content.sonar.EchoSounderDepth;
import org.rassvet.create_echo_radars.content.sonar.SonarBlock;
import org.rassvet.create_echo_radars.content.sonar.SonarBlockEntity;
import org.rassvet.create_echo_radars.content.sonar.SonarFrame;
import org.rassvet.create_echo_radars.content.sonar.SonarMonitorSnapshot;
import org.rassvet.create_echo_radars.content.sonar.SonarScanManager;
import org.rassvet.create_echo_radars.content.sonar.SonarType;
import org.rassvet.create_echo_radars.content.summator.SonarSignalSummatorBlockEntity;

import java.util.List;
import java.util.Set;

/** Runs in an isolated NeoForge test world. All coordinates passed to GameTestHelper are relative. */
@GameTestHolder(CreateEchoRadars.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SonarGameTests {
    private static final String ROOM = "sonar_test_room";
    private static final BlockPos CENTER = new BlockPos(4, 4, 4);

    @GameTest(template = ROOM)
    public static void sonarWaterAndPower(GameTestHelper test) {
        List<SonarBlock> blocks = List.of(CreateEchoRadars.SONAR.get(), CreateEchoRadars.ECHO_SOUNDER.get(),
                CreateEchoRadars.SIDE_SCAN_SONAR.get(), CreateEchoRadars.MECHANICAL_SCANNING_SONAR.get());
        for (int i = 0; i < blocks.size(); i++) {
            SonarBlock block = blocks.get(i);
            BlockPos pos = new BlockPos(1 + i * 2, 4, 4);
            test.setBlock(pos, block);
            SonarBlockEntity sonar = test.getBlockEntity(pos);
            test.assertTrue(sonar.getSonarType() == block.sonarType(), "Wrong sonar block entity type");
            test.assertFalse(sonar.isEmitterSubmerged() || sonar.isRunning(), "Dry " + block + " is active");
            test.setBlock(pos, block.defaultBlockState().setValue(SonarBlock.WATERLOGGED, true));
            test.setBlock(block.sonarType() == SonarType.ECHO_SOUNDER_A ? pos.below() : pos.north(), Blocks.WATER);
            test.assertTrue(test.getBlockState(pos).getFluidState().is(FluidTags.WATER), "Missing water source");
            SonarBlockEntity wet = test.getBlockEntity(pos);
            test.assertTrue(wet.isEmitterSubmerged(), "Submerged " + block + " reports dry");
            boolean mechanical = block.sonarType() == SonarType.MECHANICAL_IMAGING_C;
            test.assertTrue(wet.isRunning() == !mechanical, "Incorrect kinetic power requirement for " + block);
            var state = test.getBlockState(pos);
            BlockPos absolute = test.absolutePos(pos);
            test.assertTrue(block.hasShaftTowards(test.getLevel(), absolute, state, Direction.DOWN) == mechanical,
                    "Incorrect shaft on base of " + block);
            var flipped = block.getRotatedBlockState(state, Direction.WEST);
            test.assertTrue(flipped.getValue(SonarBlock.WATERLOGGED) && flipped.getValue(SonarBlock.UPSIDE_DOWN),
                    "Wrench flip lost water or failed to invert the base");
            test.assertTrue(block.hasShaftTowards(test.getLevel(), absolute, flipped, Direction.UP) == mechanical
                            && !block.hasShaftTowards(test.getLevel(), absolute, flipped, Direction.DOWN),
                    "Incorrect shaft after flipping " + block);
        }
        test.succeed();
    }

    @GameTest(template = ROOM)
    public static void sonarSettingsRoundTrip(GameTestHelper test) {
        test.setBlock(CENTER, CreateEchoRadars.SONAR.get());
        SonarBlockEntity sonar = test.getBlockEntity(CENTER);
        Player player = playerAt(test, CENTER);
        test.assertTrue(sonar.applySettings(player, 16, 40, 20, -8, false, true), "Valid settings rejected");
        test.assertFalse(sonar.applySettings(player, 15, 20, 10, 0, true, false), "Short range accepted");
        test.assertFalse(sonar.applySettings(player, 16, 121, 10, 0, true, false), "Wide sector accepted");
        test.assertFalse(sonar.applySettings(player, 16, 20, 10, 91, true, false), "Invalid tilt accepted");
        player.setPos(sonar.getBlockPos().getCenter().add(9, 0, 0));
        test.assertFalse(sonar.applySettings(player, 16, 20, 10, 0, true, false), "Remote edit accepted");
        Player spectator = test.makeMockPlayer(GameType.SPECTATOR);
        spectator.setPos(sonar.getBlockPos().getCenter());
        test.assertFalse(sonar.applySettings(spectator, 16, 20, 10, 0, true, false), "Spectator edit accepted");

        var registries = test.getLevel().registryAccess();
        var saved = sonar.saveWithoutMetadata(registries);
        test.setBlock(CENTER, Blocks.AIR);
        test.setBlock(CENTER, CreateEchoRadars.SONAR.get());
        SonarBlockEntity restored = test.getBlockEntity(CENTER);
        restored.loadWithComponents(saved, registries);
        test.assertTrue(restored.getConfiguredSonarRange() == 16 && restored.getHorizontalSector() == 40
                        && restored.getVerticalSector() == 20 && restored.getTiltAngle() == -8
                        && !restored.isAutoHeight() && restored.isMirrorDisplay(),
                "A rejected edit or save/load changed the original settings");
        test.succeed();
    }

    @GameTest(template = ROOM)
    public static void sonarLinkCleanup(GameTestHelper test) {
        test.setBlock(CENTER, CreateEchoRadars.SONAR.get());
        SonarBlockEntity sonar = test.getBlockEntity(CENTER);
        BlockPos filterer = test.absolutePos(CENTER.east(2));
        BlockPos link = test.absolutePos(CENTER.above());
        test.setBlock(CENTER.above(), CreateEchoRadars.SONAR_DATA_LINK.get());
        test.assertTrue(sonar.installDataLink(filterer, link), "Cannot attach link");
        test.assertFalse(sonar.installDataLink(filterer.east(), link.east()), "Second link replaced the first");
        test.assertTrue(sonar.ownsDataLink(link) && filterer.equals(sonar.getDataLinkFiltererPos()),
                "Wrong link owner or controller");
        test.setBlock(CENTER.above(), Blocks.AIR);
        test.assertFalse(sonar.hasDataLink() || sonar.ownsDataLink(link), "Link removal left a ghost connection");
        test.setBlock(CENTER.above(), CreateEchoRadars.SONAR_DATA_LINK.get());
        test.assertTrue(sonar.installDataLink(filterer, link), "Cannot reconnect after removal");
        test.setBlock(CENTER, Blocks.AIR);
        test.assertBlockPresent(Blocks.AIR, CENTER.above());
        test.succeed();
    }

    @GameTest(template = ROOM)
    public static void sonarWindowAndSummator(GameTestHelper test) {
        test.setBlock(CENTER, CreateEchoRadars.COPPER_SONAR_GLASS.get());
        test.setBlock(CENTER.east(), CreateEchoRadars.IRON_SONAR_GLASS.get());
        test.setBlock(CENTER.east(2).above(), CreateEchoRadars.COPPER_SONAR_GLASS.get());
        BlockPos target = test.absolutePos(CENTER);
        var window = SonarGlassNetwork.find(test.getLevel(), target);
        test.assertTrue(!window.overflow() && window.blocks().equals(Set.of(target, target.east())),
                "Mixed window lost a face neighbour or gained a diagonal panel");
        BlockPos device = CENTER.south(2);
        test.setBlock(device, CreateEchoRadars.SIGNAL_SUMMATOR.get());
        SonarSignalSummatorBlockEntity summator = test.getBlockEntity(device);
        summator.setGlassTarget(target);
        test.assertTrue(summator.hasValidGlassTarget(test.getLevel()), "Adjacent glass target rejected");
        BlockPos missingController = target.west(2);
        test.assertTrue(summator.installAntenna(0, missingController) && summator.isAntennaBroken(0),
                "Missing network was not marked as disconnected");
        test.assertFalse(summator.installAntenna(1, missingController), "Duplicate antenna accepted");
        test.assertFalse(summator.installAntenna(4, missingController.east()), "Fifth antenna accepted");
        test.assertTrue(summator.removeAntenna(0) && !summator.hasAntenna(0) && !summator.isAntennaBroken(0),
                "Removed antenna left stale status");
        test.setBlock(CENTER, Blocks.AIR);
        test.assertFalse(summator.hasValidGlassTarget(test.getLevel()), "Removed glass target still accepted");
        test.succeed();
    }

    @GameTest(template = ROOM)
    public static void sonarRadarsNetwork(GameTestHelper test) {
        BlockPos source = CENTER.west(2);
        BlockPos pane = CENTER.east(2);
        test.setBlock(CENTER, ModBlocks.NETWORK_FILTERER_BLOCK.get());
        test.setBlock(source.north(), Blocks.WATER);
        test.setBlock(source, CreateEchoRadars.SONAR.get());
        test.setBlock(pane, CreateEchoRadars.IRON_SONAR_GLASS.get());
        Player player = playerAt(test, CENTER.south(2));
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ModBlocks.RADAR_LINK.asItem(), 2));
        useLink(test, player, CENTER);
        useLink(test, player, source);
        test.assertBlockPresent(CreateEchoRadars.SONAR_DATA_LINK.get(), source.above());
        test.assertTrue(RadarNetworkApi.getRadarPositions(test.getLevel(), test.absolutePos(CENTER))
                .contains(test.absolutePos(source)), "Radars did not register the source");
        useLink(test, player, CENTER);
        useLink(test, player, pane);
        test.assertTrue(player.getMainHandItem().isEmpty(), "Two links should consume two items");
        SonarGlassBlockEntity glass = test.getBlockEntity(pane);
        test.startSequence()
                .thenWaitUntil(() -> test.assertTrue(glass.currentStates().size() == 1
                                && glass.currentState().sonarType() == SonarType.FORWARD_LOOKING_F,
                        "Linked window did not receive the sonar signal"))
                .thenExecute(() -> test.setBlock(source, Blocks.AIR))
                .thenWaitUntil(() -> {
                    test.assertTrue(glass.currentStates().isEmpty(), "Window retained a removed sonar");
                    test.assertFalse(RadarNetworkApi.getRadarPositions(test.getLevel(), test.absolutePos(CENTER))
                            .contains(test.absolutePos(source)), "Removed sonar remains registered in Radars");
                })
                .thenSucceed();
    }

    private static void useLink(GameTestHelper test, Player player, BlockPos relative) {
        BlockPos pos = test.absolutePos(relative);
        var hit = new BlockHitResult(pos.getCenter().add(0, 0.5, 0), Direction.UP, pos, false);
        // The addon handles sonar placement in RightClickBlock. Glass uses the Radars item API.
        var event = CommonHooks.onRightClickBlock(player, InteractionHand.MAIN_HAND, pos, hit);
        var result = event.isCanceled() ? event.getCancellationResult()
                : player.getMainHandItem().getItem().useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, hit));
        test.assertTrue(result.consumesAction(), "Data Link interaction failed at " + relative + ": " + result);
    }

    @GameTest(template = ROOM, timeoutTicks = 400)
    public static void sonarForwardScanAfterDrain(GameTestHelper test) {
        BlockPos pos = new BlockPos(4, 4, 7);
        SonarBlockEntity sonar = tank(test, pos, Direction.NORTH, CreateEchoRadars.SONAR.get());
        SonarScanManager scans = SonarScanManager.get(test.getLevel());
        test.startSequence()
                .thenWaitUntil(() -> assertWall(test, scans.snapshot(sonar.getBlockPos()), 3.95))
                .thenExecute(() -> {
                    for (int i = 1; i <= 4; i++) test.setBlock(pos.north(i), Blocks.AIR);
                    test.assertFalse(sonar.isRunning(), "Drained emitter still running");
                })
                .thenIdle(2)
                .thenExecute(() -> {
                    var dry = scans.snapshot(sonar.getBlockPos());
                    test.assertTrue(dry != null && dry.dry() && dry.frames().isEmpty(),
                            "Drained sonar retained echoes from the previous ping");
                    var transmitted = SonarMonitorSnapshot.load(sonar.getMonitorRadarData().get(RadarsApi.SONAR).orElseThrow());
                    test.assertTrue(transmitted.dry() && transmitted.frames().isEmpty(),
                            "Radars did not transmit the dry state");
                    test.setBlock(pos.north(3), Blocks.STONE);
                    test.setBlock(pos.north(2), Blocks.WATER);
                    test.setBlock(pos.north(), Blocks.WATER);
                })
                .thenWaitUntil(() -> assertWall(test, scans.snapshot(sonar.getBlockPos()), 1.95))
                .thenSucceed();
    }

    @GameTest(template = ROOM, timeoutTicks = 240)
    public static void sonarDepthThroughRadars(GameTestHelper test) {
        SonarBlockEntity sonar = tank(test, new BlockPos(4, 7, 4), Direction.DOWN, CreateEchoRadars.ECHO_SOUNDER.get());
        test.succeedWhen(() -> {
            // Exercise the same packed data the Radars monitor receives, including mirrored mode.
            var data = sonar.getMonitorRadarData().get(RadarsApi.SONAR);
            test.assertTrue(data.isPresent(), "Missing sonar payload on the Radars API");
            var snapshot = SonarMonitorSnapshot.load(data.orElseThrow());
            test.assertTrue(snapshot.sonarType() == SonarType.ECHO_SOUNDER_A && snapshot.mirrorDisplay(),
                    "Monitor lost the sounder type or mirror setting");
            assertWall(test, snapshot, 3.999);
            float depth = EchoSounderDepth.fromFrames(snapshot.frames(), snapshot.range());
            test.assertTrue(Math.abs(depth - 4.0) < 0.02, "Expected 4 m depth, got " + depth);
        });
    }

    /** A sealed, one-block-wide water column, four sources long, terminated by stone. */
    private static SonarBlockEntity tank(GameTestHelper test, BlockPos pos, Direction axis, SonarBlock block) {
        test.setBlock(pos.relative(axis, 5), Blocks.STONE);
        for (int n = 1; n <= 4; n++) {
            BlockPos cell = pos.relative(axis, n);
            for (Direction side : Direction.values()) {
                if (side.getAxis() != axis.getAxis()) test.setBlock(cell.relative(side), Blocks.STONE);
            }
            test.setBlock(cell, Blocks.WATER);
        }
        test.setBlock(pos, block.defaultBlockState().setValue(SonarBlock.FACING, Direction.NORTH));
        SonarBlockEntity sonar = test.getBlockEntity(pos);
        test.assertTrue(sonar.applySettings(playerAt(test, pos), 16, 6, 6, 0, false, true),
                "Cannot configure test sonar");
        test.assertTrue(sonar.isRunning(), "Adjacent water did not activate emitter");
        SonarScanManager.get(test.getLevel()).touch(sonar);
        return sonar;
    }

    private static Player playerAt(GameTestHelper test, BlockPos pos) {
        Player player = test.makeMockPlayer(GameType.SURVIVAL);
        player.setPos(test.absolutePos(pos).getCenter());
        return player;
    }

    private static void assertWall(GameTestHelper test, SonarMonitorSnapshot snapshot, double expected) {
        test.assertTrue(snapshot != null && !snapshot.dry(), "Waiting for first submerged snapshot");
        SonarFrame frame = snapshot.frames().stream().filter(SonarFrame::complete).findFirst().orElse(null);
        test.assertTrue(frame != null && !frame.returns().isEmpty(), "Waiting for a complete ping with echoes");
        for (var hit : frame.returns()) {
            double metres = hit.normalizedDistance() * snapshot.range();
            if (!Double.isFinite(metres) || Math.abs(metres - expected) > 0.04 || !(hit.intensity() > 0)) {
                test.fail("Expected a return near " + expected + " m, got " + metres + " m at " + hit.intensity());
            }
        }
    }
}

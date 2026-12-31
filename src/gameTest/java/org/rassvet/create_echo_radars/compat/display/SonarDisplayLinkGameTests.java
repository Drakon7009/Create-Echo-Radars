package org.rassvet.create_echo_radars.compat.display;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.api.behaviour.display.DisplaySource;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;
import com.simibubi.create.content.redstone.displayLink.DisplayLinkBlock;
import com.simibubi.create.content.redstone.displayLink.DisplayLinkBlockEntity;
import com.simibubi.create.content.redstone.displayLink.DisplayLinkContext;
import com.simibubi.create.content.redstone.displayLink.target.DisplayTargetStats;
import com.simibubi.create.content.redstone.nixieTube.NixieTubeBlockEntity;
import com.simibubi.create.content.trains.display.FlapDisplayBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.rassvet.create_echo_radars.CreateEchoRadars;
import org.rassvet.create_echo_radars.content.sonar.SonarBlockEntity;
import org.rassvet.create_echo_radars.content.sonar.SonarScanManager;

import java.util.List;

@GameTestHolder(CreateEchoRadars.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SonarDisplayLinkGameTests {
    private static final String ROOM = "sonar_test_room";
    private static final BlockPos SOUNDER = new BlockPos(4, 6, 4);

    @GameTest(template = ROOM)
    public static void sonarDisplaySources(GameTestHelper test) {
        var status = source("sonar_status");
        var range = source("sonar_range");
        var depth = source("echo_depth");
        var pos = new BlockPos(3, 5, 4);
        for (var block : List.of(CreateEchoRadars.SONAR.get(), CreateEchoRadars.SIDE_SCAN_SONAR.get(),
                CreateEchoRadars.MECHANICAL_SCANNING_SONAR.get(), CreateEchoRadars.ECHO_SOUNDER.get())) {
            test.setBlock(pos, block);
            SonarBlockEntity sonar = test.getBlockEntity(pos);
            var sources = DisplaySource.getAll(test.getLevel(), sonar.getBlockPos());
            test.assertTrue(sources.contains(status) && sources.contains(range), "Missing source on " + block);
            boolean sounder = block == CreateEchoRadars.ECHO_SOUNDER.get();
            test.assertTrue(sources.contains(depth) == sounder, "Incorrect echo depth availability on " + block);
            var link = attach(test, pos);
            var context = new DisplayLinkContext(test.getLevel(), link);
            var compact = new DisplayTargetStats(1, 2, null);
            var wide = new DisplayTargetStats(1, 16, null);
            test.assertTrue("DR".equals(status.provideText(context, compact).getFirst().getString()),
                    "Dry sonar reported active");
            test.assertTrue(Integer.toString(sonar.getSonarRange()).equals(range.provideText(context, wide)
                    .getFirst().getString()), "Display Link range differs from effective range");
            var narrow = new DisplayTargetStats(1, 1, null);
            test.assertTrue("+".equals(range.provideText(context, narrow).getFirst().getString()),
                    "A truncated range looked like a valid measurement");
            BlockPos emitter = sounder ? pos.below() : pos.north();
            test.setBlock(emitter, Blocks.WATER);
            String expected = sounder ? ".." : block == CreateEchoRadars.MECHANICAL_SCANNING_SONAR.get() ? "0R" : "OK";
            test.assertTrue(expected.equals(status.provideText(context, compact).getFirst().getString()),
                    "Incorrect submerged status on " + block);
            if (sounder) {
                test.assertTrue("--".equals(depth.provideText(context, compact).getFirst().getString()),
                        "A new echo sounder reported a fictitious depth");
            }
            test.assertTrue(SonarScanManager.get(test.getLevel()).snapshot(sonar.getBlockPos()) == null,
                    "Reading a display source started a scan job");
            test.setBlock(emitter, Blocks.AIR);
            test.setBlock(pos.east(), Blocks.AIR);
            test.setBlock(pos, Blocks.AIR);
        }
        test.succeed();
    }

    @GameTest(template = ROOM, timeoutTicks = 240)
    public static void echoDepthOnNixieTube(GameTestHelper test) {
        BlockPos target = new BlockPos(2, 6, 2);
        test.setBlock(target.below(), Blocks.STONE);
        test.setBlock(target, AllBlocks.ORANGE_NIXIE_TUBE.get());
        NixieTubeBlockEntity tube = test.getBlockEntity(target);
        var link = depthLink(test, target);
        link.updateGatheredData();
        test.assertTrue("--".equals(tube.getFullText().getString()), "Nixie did not receive the initial placeholder");
        test.startSequence()
                .thenWaitUntil(() -> test.assertTrue("2".equals(tube.getFullText().getString()),
                        "Expected a 2 m sounding on one Nixie, got " + tube.getFullText().getString()))
                .thenExecute(() -> test.setBlock(SOUNDER.below(), Blocks.STONE))
                .thenWaitUntil(() -> test.assertTrue("--".equals(tube.getFullText().getString()),
                        "Nixie kept showing stale depth after the emitter was blocked"))
                .thenSucceed();
    }

    @GameTest(template = ROOM, timeoutTicks = 240)
    public static void echoDepthOnPoweredDisplayBoard(GameTestHelper test) {
        BlockPos target = new BlockPos(2, 6, 2);
        var boardState = AllBlocks.DISPLAY_BOARD.get().defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH);
        test.setBlock(target, boardState);
        test.setBlock(target.east(), boardState);
        test.setBlock(target.west(), AllBlocks.COGWHEEL.get().defaultBlockState()
                .setValue(BlockStateProperties.AXIS, Direction.Axis.Z));
        BlockPos motorPos = target.west().south();
        test.setBlock(motorPos, AllBlocks.CREATIVE_MOTOR.get().defaultBlockState()
                .setValue(BlockStateProperties.FACING, Direction.NORTH));
        CreativeMotorBlockEntity motor = test.getBlockEntity(motorPos);
        motor.generatedSpeed.setValue(64);
        FlapDisplayBlockEntity board = test.getBlockEntity(target);
        var link = depthLink(test, target);
        link.getSourceConfig().putString("Label", "D");
        test.succeedWhen(() -> {
            var controller = board.getController();
            test.assertTrue(controller != null && controller.xSize == 2, "Display Board did not assemble");
            test.assertTrue(controller.isSpeedRequirementFulfilled(), "Motor did not power Display Board");
            var sections = controller.getLines().getFirst().getSections();
            test.assertTrue(sections.size() == 2, "Display Board did not separate the label and value");
            var label = sections.getFirst().getText();
            var value = sections.getLast().getText();
            test.assertTrue(label != null && "D".equals(label.getString().strip()), "Display Board lost its label");
            test.assertTrue(value != null && "2.0".equals(value.getString()), "Display Board lost depth precision");
        });
    }

    private static DisplayLinkBlockEntity depthLink(GameTestHelper test, BlockPos target) {
        test.setBlock(SOUNDER.below(3), Blocks.STONE);
        test.setBlock(SOUNDER.below(2), Blocks.WATER);
        test.setBlock(SOUNDER.below(), Blocks.WATER);
        test.setBlock(SOUNDER, CreateEchoRadars.ECHO_SOUNDER.get());
        var link = attach(test, SOUNDER);
        link.activeSource = source("echo_depth");
        link.target(test.absolutePos(target));
        return link;
    }

    private static DisplayLinkBlockEntity attach(GameTestHelper test, BlockPos pos) {
        test.setBlock(pos.east(), AllBlocks.DISPLAY_LINK.get().defaultBlockState()
                .setValue(DisplayLinkBlock.FACING, Direction.EAST).setValue(DisplayLinkBlock.POWERED, false));
        return test.getBlockEntity(pos.east());
    }

    private static DisplaySource source(String name) {
        return DisplaySource.get(ResourceLocation.fromNamespaceAndPath(CreateEchoRadars.MOD_ID, name));
    }
}

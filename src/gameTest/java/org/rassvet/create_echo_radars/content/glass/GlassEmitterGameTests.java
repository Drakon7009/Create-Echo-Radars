package org.rassvet.create_echo_radars.content.glass;

import com.happysg.radar.block.behavior.networks.NetworkData;
import com.happysg.radar.registry.ModBlocks;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.decoration.copycat.CopycatBlockEntity;
import com.simibubi.create.content.decoration.copycat.CopycatPanelBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.rassvet.create_echo_radars.CreateEchoRadars;
import org.rassvet.create_echo_radars.content.sonar.SideScanGeometry.Emitters;
import org.rassvet.create_echo_radars.content.sonar.SonarBlockEntity;
import org.rassvet.create_echo_radars.content.sonar.SonarType;
import org.rassvet.create_echo_radars.content.summator.SonarSignalSummatorBlockEntity;

import java.util.concurrent.atomic.AtomicLong;

@GameTestHolder(CreateEchoRadars.MOD_ID)
@PrefixGameTestTemplate(false)
public final class GlassEmitterGameTests {
    private static final BlockPos SOURCE = new BlockPos(4, 4, 4);
    private static final BlockPos CONTROLLER = SOURCE.west(2);
    private static final BlockPos NATIVE = SOURCE.east(2);
    private static final BlockPos COPYCAT = SOURCE.south(3);

    @GameTest(template = "sonar_test_room", timeoutTicks = 80)
    public static void sideMaskChangesOnBothWindowsWithoutRestartingSweep(GameTestHelper test) {
        var level = test.getLevel();
        test.setBlock(SOURCE, CreateEchoRadars.SIDE_SCAN_SONAR.get());
        test.setBlock(SOURCE.north(), Blocks.STONE);
        test.setBlock(SOURCE.south(), Blocks.WATER);
        SonarBlockEntity sonar = test.getBlockEntity(SOURCE);
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        player.setPos(test.absolutePos(CONTROLLER.north()).getCenter());
        test.assertTrue(sonar.applySettings(player, 32, 3, 60, -11, false, false), "Side settings rejected");
        test.setBlock(CONTROLLER, ModBlocks.NETWORK_FILTERER_BLOCK.get());
        var data = NetworkData.get(level);
        data.attachRadar(level, data.getOrCreateGroup(level.dimension(), test.absolutePos(CONTROLLER)),
                test.absolutePos(SOURCE));
        test.setBlock(NATIVE, CreateEchoRadars.IRON_SONAR_GLASS.get());
        test.setBlock(COPYCAT, AllBlocks.COPYCAT_PANEL.get().defaultBlockState()
                .setValue(CopycatPanelBlock.FACING, Direction.UP));
        CopycatBlockEntity panel = test.getBlockEntity(COPYCAT);
        panel.setMaterial(CreateEchoRadars.COPPER_SONAR_GLASS.get().defaultBlockState());
        for (BlockPos target : new BlockPos[]{NATIVE, COPYCAT}) {
            BlockPos device = target.west();
            test.setBlock(device, CreateEchoRadars.SIGNAL_SUMMATOR.get());
            SonarSignalSummatorBlockEntity summator = test.getBlockEntity(device);
            summator.setGlassTarget(test.absolutePos(target));
            test.assertTrue(summator.installAntenna(0, test.absolutePos(CONTROLLER)), "Summator rejected input");
        }
        var cycle = new AtomicLong(-1);
        test.startSequence()
                .thenWaitUntil(() -> assertMask(test, Emitters.REAR, cycle))
                .thenExecute(() -> test.setBlock(SOURCE.north(), Blocks.WATER))
                .thenWaitUntil(() -> assertMask(test, Emitters.BOTH, cycle))
                .thenExecute(() -> test.setBlock(SOURCE.south(), Blocks.STONE))
                .thenWaitUntil(() -> assertMask(test, Emitters.FRONT, cycle))
                .thenExecute(() -> {
                    test.setBlock(SOURCE.north(), Blocks.STONE);
                    test.setBlock(SOURCE.south(), Blocks.WATER);
                })
                .thenWaitUntil(() -> assertMask(test, Emitters.REAR, cycle))
                .thenSucceed();
    }

    private static void assertMask(GameTestHelper test, Emitters expected, AtomicLong cycle) {
        SonarGlassBlockEntity glass = test.getBlockEntity(NATIVE);
        var payload = SonarGlassNetworkManager.get(test.getLevel()).virtualDisplay(test.absolutePos(COPYCAT));
        test.assertTrue(glass.currentStates().size() == 1 && payload != null && payload.current().size() == 1,
                "Both glass hosts must see exactly one logical scanner");
        var state = glass.currentState();
        test.assertTrue(state.sonarType() == SonarType.SIDE_SCAN_D && state.sideTilt() == -11
                        && state.sideEmitters() == expected && payload.current().getFirst().equals(state),
                "Expected " + expected + " on native and virtual glass");
        cycle.compareAndSet(-1, glass.cycleStartTick());
        test.assertTrue(glass.cycleStartTick() == cycle.get() && payload.cycleStart() == cycle.get()
                        && glass.previousStates().isEmpty() && payload.previous().isEmpty(),
                "Mask change restarted the sweep or replaced its history");
        var pairs = glass.renderPairs();
        test.assertTrue(pairs.size() == (expected == Emitters.BOTH ? 2 : 1)
                        && glass.renderPairs() == pairs,
                "Incorrect physical sectors or stale render cache");
    }
}

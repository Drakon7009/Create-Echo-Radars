package org.rassvet.create_echo_radars.gametest;

import com.happysg.radar.block.behavior.networks.NetworkData;
import com.happysg.radar.registry.ModBlocks;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.rassvet.create_echo_radars.CreateEchoRadars;
import org.rassvet.create_echo_radars.compat.SonarReadout;
import org.rassvet.create_echo_radars.config.ServerConfig;
import org.rassvet.create_echo_radars.content.glass.SonarGlassBlockEntity;
import org.rassvet.create_echo_radars.content.glass.SonarGlassState;
import org.rassvet.create_echo_radars.content.sonar.SonarBlock;
import org.rassvet.create_echo_radars.content.sonar.SonarBlockEntity;
import org.rassvet.create_echo_radars.content.sonar.SonarScanManager;
import org.rassvet.create_echo_radars.content.summator.SonarSignalSummatorBlockEntity;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

@GameTestHolder(CreateEchoRadars.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SonarReadoutGameTests {
    private static final String ROOM = "sonar_test_room";
    private static final BlockPos CENTER = new BlockPos(4, 4, 4);

    @GameTest(template = ROOM)
    public static void readoutFollowsEmitterAndLink(GameTestHelper test) {
        test.setBlock(CENTER, CreateEchoRadars.SONAR.get().defaultBlockState().setValue(SonarBlock.WATERLOGGED, true));
        SonarBlockEntity sonar = test.getBlockEntity(CENTER);
        var scans = SonarScanManager.get(test.getLevel());
        test.assertTrue(scans.snapshot(sonar.getBlockPos()) == null, "Unexpected scan before inspecting the sonar");
        // A flooded housing or a collision shape containing water cannot supply an open acoustic path.
        checkLine(test, lines(sonar, false).getFirst(), "dry", ChatFormatting.GOLD);
        test.setBlock(CENTER.north(), Blocks.STONE_SLAB.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true));
        checkLine(test, lines(sonar, false).getFirst(), "dry", ChatFormatting.GOLD);
        test.setBlock(CENTER.north(), Blocks.WATER);
        checkLine(test, lines(sonar, false).getFirst(), "no_link", ChatFormatting.YELLOW);
        test.setBlock(CENTER.above(), CreateEchoRadars.SONAR_DATA_LINK.get());
        test.assertTrue(sonar.installDataLink(test.absolutePos(CENTER.east()), test.absolutePos(CENTER.above())),
                "Could not install Data Link for readout");
        checkLine(test, lines(sonar, false).getFirst(), "ready", ChatFormatting.GREEN);
        test.setBlock(CENTER.north(), Blocks.AIR);
        checkLine(test, lines(sonar, true).getFirst(), "dry", ChatFormatting.GOLD);
        test.assertTrue(scans.snapshot(sonar.getBlockPos()) == null, "Inspecting the sonar started a scan");
        test.succeed();
    }

    @GameTest(template = ROOM)
    public static void readoutDistinguishesUnpoweredAndDry(GameTestHelper test) {
        test.setBlock(CENTER, CreateEchoRadars.MECHANICAL_SCANNING_SONAR.get());
        SonarBlockEntity sonar = test.getBlockEntity(CENTER);
        checkLine(test, lines(sonar, false).getFirst(), "dry", ChatFormatting.GOLD);
        test.setBlock(CENTER.north(), Blocks.WATER);
        checkLine(test, lines(sonar, false).getFirst(), "rotation", ChatFormatting.GOLD);
        sonar.setSpeed(-32);
        checkLine(test, lines(sonar, false).getFirst(), "no_link", ChatFormatting.YELLOW);
        sonar.setSpeed(0);
        checkLine(test, lines(sonar, false).getFirst(), "rotation", ChatFormatting.GOLD);
        test.succeed();
    }

    @GameTest(template = ROOM)
    public static void readoutExplainsLimitedRange(GameTestHelper test) {
        test.setBlock(CENTER, CreateEchoRadars.SONAR.get());
        SonarBlockEntity sonar = test.getBlockEntity(CENTER);
        var registry = test.getLevel().registryAccess();
        var saved = sonar.saveWithoutMetadata(registry);
        // A saved setting can exceed the effective range after changing the world configuration.
        int max = ServerConfig.maximumSonarRange();
        saved.putInt("Range", max);
        saved.putInt("Sector", 120);
        saved.putInt("VerticalSector", 80);
        saved.putInt("TiltAngle", -17);
        sonar.loadWithComponents(saved, registry);
        boolean limited = ServerConfig.angleRangeReduction();
        var compact = lines(sonar, false);
        var details = lines(sonar, true);
        test.assertTrue(compact.size() == 2 && details.size() == (limited ? 4 : 3),
                "Unexpected compact or expanded readout line count");
        checkLine(test, details.get(2), "beam", ChatFormatting.GRAY, 120, 80, -17);
        if (limited) {
            checkLine(test, compact.get(1), "limited_range", ChatFormatting.AQUA, Math.round(max * 0.5f), max);
            checkLine(test, details.get(3), "narrow_beam", ChatFormatting.YELLOW);
        } else {
            checkLine(test, compact.get(1), "range", ChatFormatting.AQUA, max);
        }
        saved.putInt("Sector", 40);
        saved.putInt("VerticalSector", 20);
        sonar.loadWithComponents(saved, registry);
        var narrow = lines(sonar, true);
        test.assertTrue(narrow.size() == 3, "Range warning persisted after narrowing the beam");
        checkLine(test, narrow.get(1), "range", ChatFormatting.AQUA, max);
        checkLine(test, narrow.get(2), "beam", ChatFormatting.GRAY, 40, 20, -17);
        test.succeed();
    }

    @GameTest(template = ROOM)
    public static void glassSyncAndPersistenceAreSeparate(GameTestHelper test) {
        test.setBlock(CENTER, CreateEchoRadars.IRON_SONAR_GLASS.get());
        test.setBlock(CENTER.east(), CreateEchoRadars.SONAR.get());
        test.setBlock(CENTER.west(), CreateEchoRadars.ECHO_SOUNDER.get());
        SonarGlassBlockEntity glass = test.getBlockEntity(CENTER);
        SonarGlassState first = SonarGlassState.from(test.getBlockEntity(CENTER.east()));
        SonarGlassState second = SonarGlassState.from(test.getBlockEntity(CENTER.west()));
        var registry = test.getLevel().registryAccess();
        glass.acceptState(first, 10);
        glass.acceptStates(List.of(second, first), 15);
        glass.beginDisconnect(19);
        var packet = glass.getUpdateTag(registry);
        var disk = glass.saveWithoutMetadata(registry);
        test.setBlock(CENTER, Blocks.AIR);
        test.setBlock(CENTER, CreateEchoRadars.IRON_SONAR_GLASS.get());
        SonarGlassBlockEntity restored = test.getBlockEntity(CENTER);
        restored.loadWithComponents(disk, registry);
        test.assertTrue(restored.currentStates().isEmpty() && restored.previousStates().isEmpty()
                        && restored.disconnectStartTick() < 0, "Disk load revived a disconnected window");
        restored.loadWithComponents(packet, registry);
        test.assertTrue(restored.currentStates().equals(List.of(second, first)) && restored.previousStates().equals(List.of(first))
                        && restored.cycleStartTick() == 15 && restored.disconnectStartTick() == 19,
                "Client update lost a source, its order, or the disconnect animation");
        restored.acceptState(second, 30);
        test.assertTrue(restored.disconnectStartTick() < 0 && restored.previousStates().size() == 2,
                "New signal did not cancel the old disconnect animation");
        test.succeed();
    }

    @GameTest(template = ROOM)
    public static void summatorRetainsSparseSlotsAndRecovers(GameTestHelper test) {
        var level = test.getLevel();
        var registry = level.registryAccess();
        BlockPos target = test.absolutePos(CENTER.north(2));
        BlockPos filterer = test.absolutePos(CENTER.west(2));
        BlockPos missing = test.absolutePos(CENTER.east(2));
        BlockPos source = test.absolutePos(CENTER.south(2));
        test.setBlock(CENTER.north(2), CreateEchoRadars.COPPER_SONAR_GLASS.get());
        test.setBlock(CENTER.west(2), ModBlocks.NETWORK_FILTERER_BLOCK.get());
        test.setBlock(CENTER.south(2), CreateEchoRadars.SONAR.get());
        test.setBlock(CENTER.south(), Blocks.WATER);
        var network = NetworkData.get(level);
        network.attachRadar(level, network.getOrCreateGroup(level.dimension(), filterer), source);
        test.setBlock(CENTER, CreateEchoRadars.SIGNAL_SUMMATOR.get());
        SonarSignalSummatorBlockEntity summator = test.getBlockEntity(CENTER);
        summator.setGlassTarget(target);
        test.assertTrue(summator.installAntenna(1, missing) && summator.installAntenna(3, filterer),
                "Failed to install disconnected and connected antennas");
        var saved = summator.saveWithoutMetadata(registry);
        test.setBlock(CENTER, Blocks.AIR);
        test.setBlock(CENTER, CreateEchoRadars.SIGNAL_SUMMATOR.get());
        SonarSignalSummatorBlockEntity restored = test.getBlockEntity(CENTER);
        restored.loadWithComponents(saved, registry);
        test.assertTrue(target.equals(restored.glassTarget()) && restored.hasValidGlassTarget(level)
                        && !restored.hasAntenna(0) && restored.isAntennaBroken(1) && !restored.hasAntenna(2)
                        && restored.hasAntenna(3) && !restored.isAntennaBroken(3)
                        && restored.hasFilterer(missing) && restored.hasFilterer(filterer)
                        && restored.linkedSonarPositions().equals(List.of(source)),
                "Summator save/load lost slot numbers, broken state, source or target");
        SonarGlassBlockEntity glass = test.getBlockEntity(CENTER.north(2));
        test.startSequence()
                .thenWaitUntil(() -> test.assertTrue(glass.currentStates().size() == 1,
                        "Restored summator failed to drive the window"))
                .thenExecute(() -> test.setBlock(CENTER.south(2), Blocks.AIR))
                .thenWaitUntil(() -> test.assertTrue(restored.isAntennaBroken(3)
                                && restored.linkedSonarPositions().isEmpty() && glass.currentStates().isEmpty(),
                        "Disconnected source remained visible after restoration"))
                .thenSucceed();
    }

    private static List<Component> lines(SonarBlockEntity sonar, boolean details) {
        List<Component> lines = new ArrayList<>();
        SonarReadout.append(sonar, details, lines::add);
        return lines;
    }

    private static void checkLine(GameTestHelper test, Component line, String key, ChatFormatting color, Object... args) {
        test.assertTrue(line.getContents() instanceof TranslatableContents text
                        && text.getKey().equals("readout.create_echo_radars." + key)
                        && Arrays.equals(text.getArgs(), args)
                        && TextColor.fromLegacyFormat(color).equals(line.getStyle().getColor()),
                "Unexpected readout, expected " + key + Arrays.toString(args) + ", got " + line);
    }
}

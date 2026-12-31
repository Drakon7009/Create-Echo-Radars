package org.rassvet.create_echo_radars.content.glass;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.rassvet.create_echo_radars.CreateEchoRadars;
import org.rassvet.create_echo_radars.content.summator.SonarSignalSummatorBlockEntity;

@GameTestHolder(CreateEchoRadars.MOD_ID)
@PrefixGameTestTemplate(false)
public final class GlassChunkGameTests {
    @GameTest(template = "sonar_test_room")
    public static void summatorDoesNotLoadRemoteController(GameTestHelper test) {
        var device = new BlockPos(4, 4, 4);
        test.setBlock(device, CreateEchoRadars.SIGNAL_SUMMATOR.get());
        var remote = test.absolutePos(device).east(16384);
        var level = test.getLevel();
        test.assertFalse(level.isLoaded(remote), "Test controller chunk was already loaded");
        SonarSignalSummatorBlockEntity summator = test.getBlockEntity(device);
        test.assertTrue(summator.installAntenna(0, remote), "Could not install a saved remote controller position");
        test.assertTrue(summator.linkedSonars(level).isEmpty(), "Unexpected source in an unloaded chunk");
        test.assertFalse(level.isLoaded(remote), "Resolving a summator antenna loaded the controller chunk");
        test.succeed();
    }
}

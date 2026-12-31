package org.rassvet.create_echo_radars.compat.computercraft;

import dan200.computercraft.api.filesystem.MountConstants;
import dan200.computercraft.shared.computer.blocks.ComputerBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestGenerator;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.GameTestHooks;
import org.rassvet.create_echo_radars.CreateEchoRadars;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** Boots an ordinary computer in the disposable GameTest world, with no fake peripheral or Lua host. */
@GameTestHolder(CreateEchoRadars.MOD_ID)
public final class SonarLuaGameTests {
    @GameTestGenerator
    public static List<TestFunction> generate() {
        if (!GameTestHooks.isGametestServer() || !ModList.get().isLoaded("computercraft")) return List.of();
        return List.of(new TestFunction("defaultBatch", "echosounderluaboot",
                CreateEchoRadars.MOD_ID + ":sonar_test_room", 600, 0, true, WithComputerCraft::boot));
    }

    // Keep CC implementation classes out of ordinary game and no-CC class loading.
    private static final class WithComputerCraft {
        private static final String STARTUP = "startup.lua";
        private static final String PROGRAM = """
                local ok, result = pcall(function()
                    local sonar = assert(peripheral.find("echo_sonar"), "no peripheral")
                    local status = sonar.getStatus()
                    assert(status.type == "echo_sounder", "wrong type")
                    for i = 1, 100 do
                        if status.state == "ready" then break end
                        sleep(0.1)
                        status = sonar.getStatus()
                    end
                    assert(status.state == "ready", status.state)
                    local settings = sonar.getSettings()
                    assert(settings.range >= 2, "range")
                    local depth, why = sonar.getDepth()
                    assert(depth and math.abs(depth - 2) < 0.03, why or "depth")
                    local ping = assert(sonar.getLastPing(1))
                    assert(ping.total >= 1 and #ping.samples == 1, "sample count")
                    assert(math.abs(ping.samples[1].distance - 2) < 0.05, "distance")
                    assert(ping.samples[1].intensity > 0, "intensity")
                    return ("Echo OK %.1fm"):format(depth)
                end)
                os.setComputerLabel(ok and result or ("ERR " .. tostring(result):sub(-26)))
                """;

        private static void boot(GameTestHelper test) {
            var sounder = new BlockPos(4, 6, 4);
            var computerPos = sounder.east();
            test.setBlock(sounder.below(3), Blocks.STONE);
            test.setBlock(sounder.below(2), Blocks.WATER);
            test.setBlock(sounder.below(), Blocks.WATER);
            test.setBlock(sounder, CreateEchoRadars.ECHO_SOUNDER.get());
            test.setBlock(computerPos, BuiltInRegistries.BLOCK.get(
                    ResourceLocation.fromNamespaceAndPath("computercraft", "computer_normal")));
            ComputerBlockEntity block = test.getBlockEntity(computerPos);
            test.assertTrue(block.getComputerID() < 0, "Expected a new, unassigned computer");
            // CC allocates a unique computer ID and resolves its own world-local disk path.
            var computer = block.createServerComputer();
            var disk = computer.createRootMount();
            try {
                test.assertFalse(disk.exists(STARTUP), "Refusing to overwrite an existing startup program");
                try (var channel = disk.openFile(STARTUP, MountConstants.WRITE_OPTIONS)) {
                    var bytes = StandardCharsets.UTF_8.encode(PROGRAM);
                    while (bytes.hasRemaining()) channel.write(bytes);
                }
            } catch (IOException error) {
                test.fail("Could not install the test program: " + error.getMessage());
                return;
            }
            computer.turnOn();
            test.startSequence()
                    .thenWaitUntil(() -> test.assertTrue(computer.getLabel() != null || test.getTick() >= 580,
                            "Waiting for CC:Tweaked to start Lua"))
                    .thenExecute(() -> {
                        String label = computer.getLabel();
                        computer.shutdown();
                        try {
                            disk.delete(STARTUP);
                        } catch (IOException error) {
                            test.fail("Could not remove the test program: " + error.getMessage());
                        }
                        test.setBlock(computerPos, Blocks.AIR);
                        test.assertTrue("Echo OK 2.0m".equals(label), "Lua boot result: " + label);
                        CreateEchoRadars.LOGGER.info("CC:Tweaked Lua GameTest passed with label {}", label);
                    })
                    .thenSucceed();
        }
    }
}

package org.rassvet.create_echo_radars.compat.computercraft;

import dan200.computercraft.api.lua.LuaException;
import dan200.computercraft.api.lua.ObjectArguments;
import dan200.computercraft.api.peripheral.PeripheralCapability;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.rassvet.create_echo_radars.CreateEchoRadars;
import org.rassvet.create_echo_radars.content.sonar.SonarBlockEntity;

import java.util.List;
import java.util.Map;

@GameTestHolder(CreateEchoRadars.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SonarPeripheralGameTests {
    @GameTest(template = "sonar_test_room", timeoutTicks = 240)
    public static void optionalComputerCraftPeripheral(GameTestHelper test) {
        var sounder = new BlockPos(4, 6, 4);
        test.setBlock(sounder.below(3), Blocks.STONE);
        test.setBlock(sounder.below(2), Blocks.WATER);
        test.setBlock(sounder.below(), Blocks.WATER);
        test.setBlock(sounder, CreateEchoRadars.ECHO_SOUNDER.get());
        SonarBlockEntity sonar = test.getBlockEntity(sounder);
        test.assertTrue(sonar.isRunning(), "Echo sounder did not start");
        if (ModList.get().isLoaded("computercraft")) {
            WithComputerCraft.verify(test, sounder, sonar);
        } else {
            test.succeed();
        }
    }

    // Keep references to optional API types out of the GameTest holder's method signatures.
    private static final class WithComputerCraft {
        private static void verify(GameTestHelper test, BlockPos sounder, SonarBlockEntity sonar) {
            var capability = PeripheralCapability.get();
            var front = test.getLevel().getCapability(capability, sonar.getBlockPos(), Direction.NORTH);
            var back = test.getLevel().getCapability(capability, sonar.getBlockPos(), Direction.SOUTH);
            test.assertTrue(front instanceof SonarPeripheral && front.equals(back)
                    && front.getType().equals("echo_sonar"), "Sonar peripheral not available on both sides");
            SonarPeripheral peripheral = (SonarPeripheral) front;
            test.succeedWhen(() -> {
                try {
                    var status = peripheral.getStatus();
                    test.assertTrue("ready".equals(status.get("state")), "Waiting for echo, state " + status);
                    test.assertTrue("echo_sounder".equals(status.get("type")), "Wrong sonar type");
                    test.assertTrue(peripheral.getSettings().get("range").equals(sonar.getSonarRange()),
                            "Wrong effective range");
                    var depth = peripheral.getDepth()[0];
                    test.assertTrue(depth instanceof Number n && Math.abs(n.doubleValue() - 2) < 0.03,
                            "Expected a 2 m sounding, got " + depth);
                    var ping = (Map<?, ?>) peripheral.getLastPing(new ObjectArguments(1))[0];
                    test.assertTrue(ping.get("samples") instanceof List<?> samples && samples.size() == 1,
                            "Expected exactly one sample");
                    var metadata = (Map<?, ?>) peripheral.getLastPing(new ObjectArguments(0))[0];
                    test.assertTrue(List.of().equals(metadata.get("samples")) &&
                            ping.get("epoch").equals(metadata.get("epoch")), "Metadata read changed the ping");
                    try {
                        peripheral.getLastPing(new ObjectArguments(65));
                        test.fail("Oversize echo request accepted");
                    } catch (LuaException expected) {
                        test.assertTrue(expected.getMessage().contains("64"), "Missing sample limit");
                    }
                    test.setBlock(sounder, Blocks.AIR);
                    try {
                        peripheral.getStatus();
                        test.fail("Detached peripheral remained readable");
                    } catch (LuaException expected) {
                        test.assertTrue(expected.getMessage().contains("attached"), "Missing detach error");
                    }
                } catch (LuaException exception) {
                    test.fail(exception.getMessage());
                }
            });
        }
    }
}

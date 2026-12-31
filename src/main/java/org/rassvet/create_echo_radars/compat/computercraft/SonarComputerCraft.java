package org.rassvet.create_echo_radars.compat.computercraft;

import dan200.computercraft.api.peripheral.PeripheralCapability;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import org.rassvet.create_echo_radars.CreateEchoRadars;

/** Loaded only when CC:Tweaked is present. */
public final class SonarComputerCraft {
    private SonarComputerCraft() {}

    public static void register(IEventBus modBus) {
        modBus.addListener(SonarComputerCraft::registerCapabilities);
    }

    private static void registerCapabilities(RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(PeripheralCapability.get(), CreateEchoRadars.SONAR_BLOCK_ENTITY.get(),
                (sonar, side) -> new SonarPeripheral(sonar));
    }
}

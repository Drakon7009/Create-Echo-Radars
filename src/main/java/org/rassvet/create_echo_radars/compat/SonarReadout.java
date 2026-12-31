package org.rassvet.create_echo_radars.compat;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import org.rassvet.create_echo_radars.content.sonar.SonarBlockEntity;
import org.rassvet.create_echo_radars.content.sonar.SonarType;

import java.util.function.Consumer;

/** Shared by Create goggles and Jade. Only reads local state, never requests a scan. */
public final class SonarReadout {
    private static final String PREFIX = "readout.create_echo_radars.";

    private SonarReadout() {}

    public static void append(SonarBlockEntity sonar, boolean details, Consumer<Component> line) {
        if (!sonar.isRunning()) {
            boolean needsRotation = sonar.getSonarType() == SonarType.MECHANICAL_IMAGING_C
                    && sonar.isEmitterSubmerged();
            line.accept(Component.translatable(PREFIX + (needsRotation ? "rotation" : "dry"))
                    .withStyle(ChatFormatting.GOLD));
        } else if (!sonar.hasDataLink()) {
            line.accept(Component.translatable(PREFIX + "no_link").withStyle(ChatFormatting.YELLOW));
        } else {
            line.accept(Component.translatable(PREFIX + "ready").withStyle(ChatFormatting.GREEN));
        }

        int range = sonar.getSonarRange();
        int configured = sonar.getConfiguredSonarRange();
        line.accept((range < configured
                ? Component.translatable(PREFIX + "limited_range", range, configured)
                : Component.translatable(PREFIX + "range", range)).withStyle(ChatFormatting.AQUA));
        if (!details) return;

        line.accept(Component.translatable(PREFIX + "beam", sonar.getHorizontalSector(),
                sonar.getVerticalSector(), sonar.getTiltAngle()).withStyle(ChatFormatting.GRAY));
        if (range < configured) {
            line.accept(Component.translatable(PREFIX + "narrow_beam").withStyle(ChatFormatting.YELLOW));
        }
    }
}

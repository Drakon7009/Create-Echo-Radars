package org.rassvet.create_echo_radars.compat.jade;

import com.simibubi.create.content.equipment.goggles.GogglesItem;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.rassvet.create_echo_radars.CreateEchoRadars;
import org.rassvet.create_echo_radars.compat.SonarReadout;
import org.rassvet.create_echo_radars.content.glass.SonarGlassBlock;
import org.rassvet.create_echo_radars.content.glass.SonarGlassBlockEntity;
import org.rassvet.create_echo_radars.content.sonar.SonarBlock;
import org.rassvet.create_echo_radars.content.sonar.SonarBlockEntity;
import org.rassvet.create_echo_radars.content.summator.SonarSignalSummatorBlock;
import org.rassvet.create_echo_radars.content.summator.SonarSignalSummatorBlockEntity;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.IBlockComponentProvider;
import snownee.jade.api.ITooltip;
import snownee.jade.api.IWailaClientRegistration;
import snownee.jade.api.IWailaPlugin;
import snownee.jade.api.WailaPlugin;
import snownee.jade.api.config.IPluginConfig;

import java.util.StringJoiner;

/** Jade discovers this class via annotation. No common startup path references the Jade API. */
@WailaPlugin
public final class EchoRadarsJadePlugin implements IWailaPlugin {
    @Override
    public void registerClient(IWailaClientRegistration registration) {
        registration.registerBlockComponent(Readout.SONAR, SonarBlock.class);
        registration.registerBlockComponent(Readout.SUMMATOR, SonarSignalSummatorBlock.class);
        registration.registerBlockComponent(Readout.GLASS, SonarGlassBlock.class);
    }

    private enum Readout implements IBlockComponentProvider {
        SONAR("sonar"), SUMMATOR("signal_summator"), GLASS("sonar_glass");

        private static final String PREFIX = "readout.create_echo_radars.";
        private final ResourceLocation uid;

        Readout(String path) {
            uid = ResourceLocation.fromNamespaceAndPath(CreateEchoRadars.MOD_ID, path);
        }

        @Override
        public ResourceLocation getUid() {
            return uid;
        }

        @Override
        public void appendTooltip(ITooltip tooltip, BlockAccessor accessor, IPluginConfig config) {
            var target = accessor.getBlockEntity();
            if (target instanceof SonarBlockEntity sonar) {
                var player = accessor.getPlayer();
                if (!player.isSpectator() && GogglesItem.isWearingGoggles(player)) return;
                SonarReadout.append(sonar, accessor.showDetails(), tooltip::add);
            } else if (target instanceof SonarSignalSummatorBlockEntity summator) {
                appendSummator(tooltip, summator, accessor.showDetails());
            } else if (target instanceof SonarGlassBlockEntity glass) {
                appendGlass(tooltip, glass, accessor.showDetails());
            }
        }

        private static void appendSummator(ITooltip tooltip, SonarSignalSummatorBlockEntity summator,
                                           boolean details) {
            int installed = 0;
            StringJoiner broken = new StringJoiner(", ");
            for (int slot = 0; slot < SonarSignalSummatorBlock.SLOT_COUNT; slot++) {
                if (!summator.hasAntenna(slot)) continue;
                installed++;
                if (summator.isAntennaBroken(slot)) broken.add(Integer.toString(slot + 1));
            }
            tooltip.add(Component.translatable(PREFIX + "antennas", installed,
                    SonarSignalSummatorBlock.SLOT_COUNT).withStyle(ChatFormatting.AQUA));
            if (broken.length() != 0) {
                tooltip.add(Component.translatable(PREFIX + "broken", broken.toString())
                        .withStyle(ChatFormatting.GOLD));
            }
            var target = summator.glassTarget();
            if (target == null) {
                tooltip.add(Component.translatable(PREFIX + "no_glass").withStyle(ChatFormatting.YELLOW));
            } else if (details) {
                tooltip.add(Component.translatable(PREFIX + "glass_target", target.getX(), target.getY(),
                        target.getZ()).withStyle(ChatFormatting.GRAY));
            }
        }

        private static void appendGlass(ITooltip tooltip, SonarGlassBlockEntity glass, boolean details) {
            // Only the linked pane receives state. Other panes may belong to a live window.
            var sources = glass.currentStates();
            if (sources.isEmpty()) return;
            if (glass.disconnectStartTick() >= 0) {
                tooltip.add(Component.translatable(PREFIX + "signal_lost").withStyle(ChatFormatting.GOLD));
                return;
            }
            tooltip.add(Component.translatable(PREFIX + "signals", sources.size()).withStyle(ChatFormatting.AQUA));
            if (!details) return;
            for (var source : sources) {
                var name = Component.translatable("block.create_echo_radars." + source.sonarType().registryName());
                tooltip.add(Component.translatable(PREFIX + "source", name, source.range())
                        .withStyle(ChatFormatting.GRAY));
            }
        }
    }
}

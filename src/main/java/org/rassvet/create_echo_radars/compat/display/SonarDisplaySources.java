package org.rassvet.create_echo_radars.compat.display;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.simibubi.create.api.behaviour.display.DisplaySource;
import com.simibubi.create.api.registry.CreateRegistries;
import com.simibubi.create.content.redstone.displayLink.DisplayLinkContext;
import com.simibubi.create.content.redstone.displayLink.source.NumericSingleLineDisplaySource;
import com.simibubi.create.content.redstone.displayLink.source.SingleLineDisplaySource;
import com.simibubi.create.content.redstone.displayLink.target.DisplayTargetStats;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.rassvet.create_echo_radars.CreateEchoRadars;
import org.rassvet.create_echo_radars.content.sonar.EchoSounderDepth;
import org.rassvet.create_echo_radars.content.sonar.SonarBlockEntity;
import org.rassvet.create_echo_radars.content.sonar.SonarFrame;
import org.rassvet.create_echo_radars.content.sonar.SonarScanManager;
import org.rassvet.create_echo_radars.content.sonar.SonarType;

import java.util.List;
import java.util.function.Supplier;

/** Passive Create Display Link sources. None of these keep a scan job alive. */
public final class SonarDisplaySources {
    private static final DeferredRegister<DisplaySource> SOURCES =
            DeferredRegister.create(CreateRegistries.DISPLAY_SOURCE, CreateEchoRadars.MOD_ID);
    private static final Supplier<DisplaySource> DEPTH = SOURCES.register("echo_depth", Depth::new);
    private static final Supplier<DisplaySource> STATUS = SOURCES.register("sonar_status", Status::new);
    private static final Supplier<DisplaySource> RANGE = SOURCES.register("sonar_range", Range::new);
    private static final int REFRESH_TICKS = 10;

    private SonarDisplaySources() {}

    public static void register(IEventBus modBus) {
        SOURCES.register(modBus);
        modBus.addListener(SonarDisplaySources::setup);
    }

    private static void setup(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            DisplaySource.BY_BLOCK.add(CreateEchoRadars.ECHO_SOUNDER.get(), DEPTH.get());
            DisplaySource.BY_BLOCK_ENTITY.add(CreateEchoRadars.SONAR_BLOCK_ENTITY.get(), STATUS.get());
            DisplaySource.BY_BLOCK_ENTITY.add(CreateEchoRadars.SONAR_BLOCK_ENTITY.get(), RANGE.get());
        });
    }

    private static int availableColumns(DisplayLinkContext context, DisplayTargetStats stats) {
        String label = context.sourceConfig().getString("Label");
        return Math.max(1, stats.maxColumns() - (label.isEmpty() ? 0 : label.length() + 1));
    }

    private static SonarFrame sounding(DisplayLinkContext context, SonarBlockEntity sonar) {
        return context.level() instanceof ServerLevel level
                ? SonarScanManager.get(level).completedSounding(sonar.getBlockPos()) : null;
    }

    private abstract static class Measurement extends NumericSingleLineDisplaySource {
        @Override public int getPassiveRefreshTicks() { return REFRESH_TICKS; }
        @Override protected boolean allowsLabeling(DisplayLinkContext context) { return true; }

        @Override
        protected MutableComponent provideLine(DisplayLinkContext context, DisplayTargetStats stats) {
            int width = availableColumns(context, stats);
            float value = context.getSourceBlockEntity() instanceof SonarBlockEntity sonar && !sonar.isRemoved()
                    ? meters(context, sonar) : Float.NaN;
            if (!Float.isFinite(value)) return Component.literal(width == 1 ? "-" : "--");
            if (this instanceof Depth && width >= 3) {
                int tenths = Math.round(value * 10);
                String decimal = tenths / 10 + "." + tenths % 10;
                if (decimal.length() <= width) return Component.literal(decimal);
            }
            String rounded = Integer.toString(Math.round(value));
            // A truncated range or sounding would look like a valid, much smaller measurement.
            if (rounded.length() > width) return Component.literal(width == 1 ? "+" : "++");
            return Component.literal(rounded);
        }

        abstract float meters(DisplayLinkContext context, SonarBlockEntity sonar);
    }

    private static final class Depth extends Measurement {
        // Guava weak keys use identity, so neither equality nor hashing walks the returns.
        // A linked group of displays computes a frame's vertical sounding only once.
        private final Cache<SonarFrame, Reading> readings = CacheBuilder.newBuilder()
                .weakKeys().maximumSize(512).build();

        @Override
        float meters(DisplayLinkContext context, SonarBlockEntity sonar) {
            SonarFrame frame = sounding(context, sonar);
            if (frame == null || !sonar.isRunning()) return Float.NaN;
            int range = sonar.getSonarRange();
            Reading cached = readings.getIfPresent(frame);
            if (cached != null && cached.range == range) return cached.depth;
            float depth = EchoSounderDepth.fromFrames(List.of(frame), range);
            readings.put(frame, new Reading(range, depth));
            return depth;
        }

        private record Reading(int range, float depth) {}
    }

    private static final class Range extends Measurement {
        @Override
        float meters(DisplayLinkContext context, SonarBlockEntity sonar) {
            return sonar.getSonarRange();
        }
    }

    private static final class Status extends SingleLineDisplaySource {
        @Override public int getPassiveRefreshTicks() { return REFRESH_TICKS; }
        @Override protected boolean allowsLabeling(DisplayLinkContext context) { return true; }

        @Override
        protected MutableComponent provideLine(DisplayLinkContext context, DisplayTargetStats stats) {
            int width = availableColumns(context, stats);
            if (!(context.getSourceBlockEntity() instanceof SonarBlockEntity sonar) || sonar.isRemoved()) {
                return Component.literal(width == 1 ? "-" : "--");
            }
            if (!sonar.isRunning()) {
                if (sonar.getSonarType() == SonarType.MECHANICAL_IMAGING_C && sonar.isEmitterSubmerged()) {
                    return status("stopped", "No rotation", "0R", width, 12);
                }
                return status("dry", "Dry", "DR", width, 8);
            }
            if (sonar.getSonarType() == SonarType.ECHO_SOUNDER_A && sounding(context, sonar) == null) {
                return status("waiting", "Waiting", "..", width, 8);
            }
            return status("ready", "Active", "OK", width, 8);
        }

        private static MutableComponent status(String key, String fallback, String code, int width, int minWidth) {
            if (width < minWidth) return Component.literal(width == 1 ? code.substring(0, 1) : code);
            return Component.translatableWithFallback(CreateEchoRadars.MOD_ID + ".display_status." + key, fallback);
        }
    }
}

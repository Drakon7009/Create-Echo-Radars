package org.rassvet.create_echo_radars.gametest;

import com.happysg.radar.api.monitor.MonitorRadarData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestGenerator;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.GameTestHooks;
import org.rassvet.create_echo_radars.CreateEchoRadars;
import org.rassvet.create_echo_radars.compat.RadarsApi;
import org.rassvet.create_echo_radars.config.ServerConfig;
import org.rassvet.create_echo_radars.content.sonar.EchoSounderDepth;
import org.rassvet.create_echo_radars.content.sonar.SonarBlockEntity;
import org.rassvet.create_echo_radars.content.sonar.SonarFrame;
import org.rassvet.create_echo_radars.content.sonar.SonarMonitorDecoder;
import org.rassvet.create_echo_radars.content.sonar.SonarMonitorSnapshot;
import org.rassvet.create_echo_radars.content.sonar.SonarScanManager;
import org.rassvet.create_echo_radars.content.sonar.SonarType;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/** Opt-in real-time soak. No test, listeners or report files are created on a normal run. */
@GameTestHolder(CreateEchoRadars.MOD_ID)
public final class SonarSoakTest {
    private static final long STEP_NS = TimeUnit.MILLISECONDS.toNanos(50);
    private static final int PING_TIMEOUT = 300;
    private static final int CYCLE_INTERVAL = 400;
    private static final int MONITOR_INTERVAL = 16;
    private static final int MONITORS_PER_LANE = 4;

    @GameTestGenerator
    public static List<TestFunction> generate() {
        int seconds = Integer.parseInt(System.getProperty("echo.soakSeconds", "0"));
        if (seconds == 0 || !GameTestHooks.isGametestServer()) return List.of();
        String label = System.getProperty("echo.soakLabel", "default");
        if (seconds < 5 || seconds > 86_400 || !label.matches("[a-zA-Z0-9._-]{1,48}")) {
            throw new IllegalArgumentException("Expected 5..86400 soak seconds and a simple 1..48 character label");
        }
        int maxTicks = seconds * 20 + 3 * PING_TIMEOUT + 40;
        return List.of(new TestFunction("echo_soak", "sonar_stability",
                CreateEchoRadars.MOD_ID + ":sonar_test_room", maxTicks, 0, true,
                test -> new Run(test, seconds, label).start(maxTicks)));
    }

    private enum Stage { FAR, DRY, NEAR, REMOVED, REBUILT }

    private static final class Run {
        private final GameTestHelper test;
        private final SonarScanManager scans;
        private final Player player;
        private final Lane[] lanes = new Lane[6];
        private final int seconds;
        private final String label;
        private final Consumer<ServerTickEvent.Post> pace = this::afterTick;
        private final long[] tickHistogram = new long[10_001];
        private final String mods = ModList.get().getMods().stream()
                .map(mod -> mod.getModId() + "=" + mod.getVersion()).sorted().collect(Collectors.joining("|"));
        private Path report;
        private Stage stage = Stage.FAR;
        private long stageStart, startNanos, nextTickNanos, nextSampleNanos;
        private long cycles, pings, echoes, dryChecks, replacements;
        private long monitorRequests, decoderChecks, priorSnapshotChecks, depthChecks, drySoundingChecks;
        private long ticks, totalNanos, maxNanos, overBudget, peakUsed;
        private boolean interrupted;

        Run(GameTestHelper test, int seconds, String label) {
            this.test = test;
            this.seconds = seconds;
            this.label = label;
            scans = SonarScanManager.get(test.getLevel());
            player = test.makeMockPlayer(GameType.SURVIVAL);
            // Three horizontal beams and three downward beams share the far wall, never the water.
            for (int i = 0; i < 3; i++) {
                int x = 1 + i * 3;
                lanes[i] = new Lane(new BlockPos(x, 3, 7), Direction.NORTH, i);
                lanes[i + 3] = new Lane(new BlockPos(x, 7, 1), Direction.DOWN, i + 3);
            }
        }

        void start(int maxTicks) {
            test.assertTrue(test.getLevel().getServer() instanceof GameTestServer, "Soak requires GameTestServer");
            try {
                Path directory = test.getLevel().getServer().getFile("echo-soak");
                Files.createDirectories(directory);
                report = Files.createTempFile(directory, Instant.now().toString().replace(':', '-') + "-" + label + "-", ".csv");
                Files.writeString(report, "utc,status,label,requested_s,elapsed_s,ticks,tps,stage,cycles,sonars,pings,echoes,"
                        + "dry_checks,replacements,mean_tick_ms,p95_tick_ms,max_tick_ms,ticks_over_50_ms,"
                        + "heap_used_bytes,heap_committed_bytes,heap_max_bytes,peak_sampled_heap_bytes,"
                        + "workers,ping_pause_ticks,mods,detail,monitor_requests,decoder_checks,prior_snapshot_checks,"
                        + "depth_checks,dry_sounding_checks\n");
                for (Lane lane : lanes) {
                    lane.build();
                    lane.install();
                }
                startNanos = System.nanoTime();
                nextTickNanos = startNanos + STEP_NS;
                nextSampleNanos = startNanos + TimeUnit.MINUTES.toNanos(1);
                record("START", "");
            } catch (IOException e) {
                test.fail("Cannot start stability report: " + e);
            }
            CreateEchoRadars.LOGGER.info("Sonar stability run: {} seconds, CSV {}", seconds, report.toAbsolutePath());
            NeoForge.EVENT_BUS.addListener(ServerTickEvent.Post.class, pace);
            // GameTestHelper.onEachTick preallocates one callback per tick. Keep one sequence instead.
            test.startSequence().thenExecuteFor(maxTicks - 1, this::tick)
                    .thenExecute(() -> fail("Exceeded test tick limit"));
        }

        private void tick() {
            try {
                long elapsed = System.nanoTime() - startNanos;
                if (interrupted) throw new IllegalStateException("Server thread interrupted");
                if (elapsed > TimeUnit.SECONDS.toNanos(seconds + 60L + seconds / 5)) {
                    throw new IllegalStateException("Exceeded wall-clock budget");
                }
                long age = test.getTick() - stageStart;
                switch (stage) {
                    case FAR, NEAR, REBUILT -> {
                        boolean ready = true;
                        for (Lane lane : lanes) ready &= lane.checkPing(stage == Stage.NEAR ? 2 : 4);
                        if (ready && stage == Stage.REBUILT) {
                            cycles++;
                            moveTo(Stage.FAR);
                        }
                        if (ready && stage == Stage.FAR && cycles > 0 && ticks >= seconds * 20L
                                && elapsed >= TimeUnit.SECONDS.toNanos(seconds)) {
                            record("PASS", "");
                            NeoForge.EVENT_BUS.unregister(pace);
                            CreateEchoRadars.LOGGER.info("Sonar stability passed: {} ticks, {} cycles, {} pings, {} echoes, {} ms",
                                    ticks, cycles, pings, echoes, TimeUnit.NANOSECONDS.toMillis(elapsed));
                            test.succeed();
                            return;
                        }
                        if (ready && stage == Stage.FAR && (cycles == 0 || test.getTick() - stageStart >= CYCLE_INTERVAL)) {
                            for (Lane lane : lanes) lane.fill(0);
                            moveTo(Stage.DRY);
                        } else if (ready && stage == Stage.NEAR) {
                            for (Lane lane : lanes) test.setBlock(lane.pos, Blocks.STONE);
                            moveTo(Stage.REMOVED);
                        }
                    }
                    case DRY -> {
                        if (age >= 2) {
                            for (Lane lane : lanes) {
                                lane.checkDry();
                                lane.fill(2);
                                lane.reset();
                            }
                            moveTo(Stage.NEAR);
                        }
                    }
                    case REMOVED -> {
                        if (age >= 2) {
                            for (Lane lane : lanes) {
                                if (scans.snapshot(lane.absolute) != null || scans.completedSounding(lane.absolute) != null) {
                                    throw new IllegalStateException("Removed sonar still scanning at " + lane.pos);
                                }
                                lane.install();
                                replacements++;
                            }
                            moveTo(Stage.REBUILT);
                        }
                    }
                }
                if (System.nanoTime() >= nextSampleNanos) {
                    record("SAMPLE", "");
                    nextSampleNanos = System.nanoTime() + TimeUnit.MINUTES.toNanos(1);
                }
            } catch (IOException | RuntimeException e) {
                fail(e.toString());
            }
        }

        private void moveTo(Stage next) {
            stage = next;
            stageStart = test.getTick();
        }

        private void fail(String reason) {
            NeoForge.EVENT_BUS.unregister(pace);
            try {
                record("FAIL", reason);
            } catch (IOException e) {
                reason += " (report write failed: " + e + ")";
            }
            test.fail("Sonar stability " + stage + " at tick " + test.getTick() + ": " + reason);
        }

        private final class Lane {
            private final BlockPos pos, absolute;
            private final Direction axis;
            private final SonarType type;
            private final SonarMonitorDecoder decoder = new SonarMonitorDecoder();
            private final int sampleOffset;
            private MonitorRadarData priorData;
            private SonarMonitorSnapshot priorDecoded;
            private int lanePings;
            private long lastPing, lastProgress;

            Lane(BlockPos pos, Direction axis, int index) {
                this.pos = pos;
                absolute = test.absolutePos(pos);
                this.axis = axis;
                sampleOffset = index * 2;
                type = axis == Direction.DOWN ? SonarType.ECHO_SOUNDER_A : SonarType.FORWARD_LOOKING_F;
            }

            void build() {
                test.setBlock(pos.relative(axis, 5), Blocks.STONE);
                for (int i = 1; i <= 4; i++) {
                    for (Direction side : Direction.values()) {
                        if (side.getAxis() != axis.getAxis()) test.setBlock(pos.relative(axis, i).relative(side), Blocks.STONE);
                    }
                }
            }

            void fill(int length) {
                for (int i = 1; i <= 4; i++) {
                    test.setBlock(pos.relative(axis, i), length == 0 ? Blocks.AIR : i <= length ? Blocks.WATER : Blocks.STONE);
                }
            }

            void install() {
                test.setBlock(pos, axis == Direction.DOWN ? CreateEchoRadars.ECHO_SOUNDER.get() : CreateEchoRadars.SONAR.get());
                fill(4);
                SonarBlockEntity sonar = test.getBlockEntity(pos);
                player.setPos(absolute.getCenter());
                test.assertTrue(sonar.applySettings(player, 16, 6, 6, 0, false, true), "Cannot set up sonar at " + pos);
                scans.touch(sonar);
                reset();
            }

            void reset() {
                lastPing = Long.MIN_VALUE;
                lastProgress = test.getTick();
            }

            void checkDry() {
                SonarBlockEntity sonar = test.getBlockEntity(pos);
                if (scans.completedSounding(absolute) != null) {
                    throw new IllegalStateException("Stale sounding after drainage at " + pos);
                }
                if (axis == Direction.DOWN) drySoundingChecks++;
                var dry = checkMonitors(sonar, null);
                test.assertTrue(!sonar.isRunning() && dry.dry() && dry.frames().isEmpty(), "Stale signal at " + pos);
                dryChecks++;
            }

            private SonarMonitorSnapshot checkMonitors(SonarBlockEntity sonar, SonarFrame completed) {
                // Simulate subscribers polling in the same server tick. Decode their shared payload once.
                MonitorRadarData data = sonar.getMonitorRadarData();
                monitorRequests++;
                for (int i = 1; i < MONITORS_PER_LANE; i++) {
                    monitorRequests++;
                    if (sonar.getMonitorRadarData() != data) {
                        throw new IllegalStateException("Monitor payload rebuilt within one tick at " + pos);
                    }
                }
                var expected = scans.snapshot(absolute);
                var decoded = decoder.decode(data);
                if (expected == null || decoded == null || decoded.dry() != expected.dry()
                        || (completed != null && !expected.frames().contains(completed))
                        || decoded.sonarType() != type || decoded.range() != expected.range()
                        || decoded.mirrorDisplay() != expected.mirrorDisplay()
                        || decoded.scanAngleTick() != expected.scanAngleTick()
                        || !decoded.frames().equals(expected.frames())) {
                    throw new IllegalStateException("Monitor decoded a missing or stale snapshot at " + pos);
                }
                decoderChecks++;
                // Retain only one prior sample per lane, even across drainage and block replacement.
                if (priorData != null) {
                    if (data == priorData || !priorDecoded.save().equals(priorData.get(RadarsApi.SONAR).orElseThrow())) {
                        throw new IllegalStateException("Previous monitor snapshot changed or was reused at " + pos);
                    }
                    priorSnapshotChecks++;
                }
                priorData = data;
                priorDecoded = decoded;
                return decoded;
            }

            private void checkSounding(SonarFrame frame, int length, int range) {
                var sounding = scans.completedSounding(absolute);
                if (axis != Direction.DOWN) {
                    if (sounding != null) throw new IllegalStateException("Horizontal sonar reported depth at " + pos);
                    return;
                }
                if (!frame.equals(sounding)) throw new IllegalStateException("Missing or stale sounding at " + pos);
                float depth = EchoSounderDepth.fromFrames(List.of(sounding), range);
                if (!Float.isFinite(depth) || Math.abs(depth - length) > 0.02f) {
                    throw new IllegalStateException("Bad depth at " + pos + ": expected " + length + " m, got " + depth);
                }
                depthChecks++;
            }

            boolean checkPing(int length) {
                SonarMonitorSnapshot snapshot = scans.snapshot(absolute);
                if (test.getTick() - lastProgress > PING_TIMEOUT) {
                    throw new IllegalStateException("No fresh ping in " + PING_TIMEOUT + " ticks at " + pos);
                }
                if (snapshot == null || snapshot.dry()) return false;
                if (snapshot.sonarType() != type || !snapshot.mirrorDisplay() || snapshot.range() != 16) {
                    throw new IllegalStateException("Incorrect snapshot settings at " + pos);
                }
                for (SonarFrame frame : snapshot.frames()) {
                    if (frame.completedTick() == 0 || frame.completedTick() == lastPing) continue;
                    if (!frame.complete() || frame.completedTick() < lastPing || frame.returns().isEmpty()) {
                        throw new IllegalStateException("Incomplete, stale or empty ping at " + pos);
                    }
                    double expected = length - (axis == Direction.DOWN ? 0.001 : 0.05);
                    for (var hit : frame.returns()) {
                        double metres = hit.normalizedDistance() * snapshot.range();
                        if (!Double.isFinite(metres) || Math.abs(metres - expected) > 0.04 || !(hit.intensity() > 0)) {
                            throw new IllegalStateException("Bad return at " + pos + ": expected " + expected + " m, got " + metres);
                        }
                    }
                    // Cover all transitions on the first cycle, then stagger expensive samples across lanes.
                    lanePings++;
                    if ((cycles == 0 && lastPing == Long.MIN_VALUE) || (lanePings + sampleOffset) % MONITOR_INTERVAL == 0) {
                        checkSounding(frame, length, snapshot.range());
                        checkMonitors(test.getBlockEntity(pos), frame);
                    }
                    lastPing = frame.completedTick();
                    lastProgress = test.getTick();
                    pings++;
                    echoes += frame.returns().size();
                }
                return lastPing != Long.MIN_VALUE;
            }
        }

        private void afterTick(ServerTickEvent.Post event) {
            if (event.getServer() != test.getLevel().getServer()) return;
            // Minecraft records the tick cost before firing Post. Sleeping here is excluded from MSPT.
            var server = event.getServer();
            long[] ring = server.getTickTimesNanos();
            long ns = ring[Math.floorMod(server.getTickCount(), ring.length)];
            ticks++;
            totalNanos += ns;
            maxNanos = Math.max(maxNanos, ns);
            if (ns > STEP_NS) overBudget++;
            tickHistogram[(int) Math.min(tickHistogram.length - 1, (ns + 99_999) / 100_000)]++;
            if (ticks % 100 == 0) sampleHeap();
            // GameTestServer.waitUntilNextTick only runs queued tasks. Avoid an uncapped server loop.
            long left = nextTickNanos - System.nanoTime();
            try {
                if (left > 0) TimeUnit.NANOSECONDS.sleep(left);
            } catch (InterruptedException e) {
                interrupted = true;
                Thread.currentThread().interrupt();
            }
            nextTickNanos = Math.max(nextTickNanos, System.nanoTime() - STEP_NS) + STEP_NS;
        }

        private long sampleHeap() {
            Runtime runtime = Runtime.getRuntime();
            long used = runtime.totalMemory() - runtime.freeMemory();
            peakUsed = Math.max(peakUsed, used);
            return used;
        }

        private void record(String status, String detail) throws IOException {
            double elapsed = (System.nanoTime() - startNanos) / 1e9;
            long cumulative = 0;
            int p95 = 0;
            for (; p95 < tickHistogram.length - 1; p95++) {
                cumulative += tickHistogram[p95];
                if (cumulative * 100 >= ticks * 95) break;
            }
            Runtime runtime = Runtime.getRuntime();
            String row = String.format(Locale.ROOT,
                    "%s,%s,%s,%d,%.3f,%d,%.3f,%s,%d,%d,%d,%d,%d,%d,%.4f,%.1f,%.4f,%d,%d,%d,%d,%d,%d,%d,%s,%s,"
                            + "%d,%d,%d,%d,%d%n",
                    Instant.now(), status, label, seconds, elapsed, ticks, ticks / Math.max(0.001, elapsed),
                    stage, cycles, lanes.length, pings, echoes, dryChecks, replacements, totalNanos / 1e6 / Math.max(1, ticks),
                    p95 / 10.0, maxNanos / 1e6, overBudget, sampleHeap(), runtime.totalMemory(), runtime.maxMemory(), peakUsed,
                    ServerConfig.traceWorkerThreads(), ServerConfig.pingPauseTicks(), quote(mods), quote(detail),
                    monitorRequests, decoderChecks, priorSnapshotChecks, depthChecks, drySoundingChecks);
            Files.writeString(report, row, StandardOpenOption.APPEND);
        }

        private static String quote(String text) {
            return "\"" + text.replace("\"", "\"\"").replace('\n', ' ').replace('\r', ' ') + "\"";
        }
    }
}

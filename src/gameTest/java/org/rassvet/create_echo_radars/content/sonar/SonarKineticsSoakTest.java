package org.rassvet.create_echo_radars.content.sonar;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestGenerator;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.GameTestHooks;
import org.rassvet.create_echo_radars.CreateEchoRadars;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** Opt-in isolated GameTest server. Run with -PsonarKineticSoakSeconds=7200. */
@GameTestHolder(CreateEchoRadars.MOD_ID)
public final class SonarKineticsSoakTest {
    private static final BlockPos ROTOR = new BlockPos(2, 5, 4);
    private static final BlockPos SIDE = new BlockPos(6, 5, 4);
    private static final int PHASE_TIMEOUT = 300;
    private static final long PERIOD_NS = TimeUnit.MILLISECONDS.toNanos(50);

    @GameTestGenerator
    public static List<TestFunction> generate() {
        if (!GameTestHooks.isGametestServer()) return List.of();
        int seconds = Integer.parseInt(System.getProperty("echo.kineticSoakSeconds", "0"));
        if (seconds == 0) return List.of();
        if (Integer.getInteger("echo.soakSeconds", 0) != 0) {
            throw new IllegalArgumentException("Run the two real-time soak scenarios in separate server sessions");
        }
        if (seconds < 5 || seconds > 86_400) throw new IllegalArgumentException("Expected 5..86400 kinetic soak seconds");
        // A run finishes only after checking both recovered devices, even for a short smoke test.
        int limit = seconds * 20 + 5 * PHASE_TIMEOUT + 10;
        return List.of(new TestFunction("echo_kinetic_soak", "sonar_kinetic_stability",
                CreateEchoRadars.MOD_ID + ":sonar_test_room", limit, 0, true,
                test -> new Run(test, seconds).start(limit)));
    }

    private enum Phase {
        // Unequal rotation intervals exercise different bearings on successive restarts.
        OPEN(20, true, true, 67), REVERSE(-20, false, true, 53),
        PAUSE(0, true, false, 28), SEALED(0, false, false, 5);

        final int rpm, minimumTicks;
        final boolean front, rear;

        Phase(int rpm, boolean front, boolean rear, int minimumTicks) {
            this.rpm = rpm;
            this.front = front;
            this.rear = rear;
            this.minimumTicks = minimumTicks;
        }
    }

    private static final class Run {
        private final GameTestHelper test;
        private final int seconds;
        private final SonarScanManager scans;
        private final SonarMonitorDecoder rotorDecoder = new SonarMonitorDecoder();
        private final SonarMonitorDecoder sideDecoder = new SonarMonitorDecoder();
        private final Consumer<ServerTickEvent.Post> pace = this::pace;
        private SonarBlockEntity rotor, side;
        private CreativeMotorBlockEntity motor;
        private Phase phase;
        private Path report;
        private long start, nextTick, nextSample, ticks, changedAt, restartedAt, lastSweep, lastPing;
        private long cycles, reversals, stops, dryChecks, sweeps, sidePings, monitorChecks;
        private float stationaryAngle = Float.NaN;

        Run(GameTestHelper test, int seconds) {
            this.test = test;
            this.seconds = seconds;
            scans = SonarScanManager.get(test.getLevel());
        }

        void start(int limit) {
            test.assertTrue(test.getLevel().getServer() instanceof GameTestServer, "Requires GameTestServer");
            // Both tanks fit in the existing 9x9x9 room and share no water cells.
            fill(ROTOR, 2, 1, 2, Blocks.STONE);
            fill(ROTOR, 1, 0, 1, Blocks.WATER);
            fill(SIDE, 1, 3, 4, Blocks.STONE);
            fill(SIDE, 0, 2, 3, Blocks.WATER);
            fill(SIDE.north(2).below(2), 0, 0, 1, Blocks.STONE);
            rotor = install(ROTOR, CreateEchoRadars.MECHANICAL_SCANNING_SONAR.get());
            side = install(SIDE, CreateEchoRadars.SIDE_SCAN_SONAR.get());
            test.setBlock(ROTOR.below(), AllBlocks.CREATIVE_MOTOR.get().defaultBlockState()
                    .setValue(BlockStateProperties.FACING, Direction.UP));
            motor = test.getBlockEntity(ROTOR.below());
            enter(Phase.OPEN);
            try {
                var dir = Files.createDirectories(test.getLevel().getServer().getFile("echo-soak"));
                report = Files.createTempFile(dir, "kinetic-" + Instant.now().toString().replace(':', '-') + "-", ".csv");
                Files.writeString(report, "utc,status,requested_s,elapsed_s,ticks,tps,phase,cycles,reversals,stops,"
                        + "dry_checks,sweeps,side_pings,monitor_checks,heap_used_bytes,detail\n");
                start = System.nanoTime();
                nextTick = start + PERIOD_NS;
                nextSample = start + TimeUnit.MINUTES.toNanos(1);
                record("START", "");
            } catch (IOException e) {
                test.fail("Cannot start kinetic soak report: " + e);
                return;
            }
            CreateEchoRadars.LOGGER.info("Kinetic sonar soak for {} s, CSV {}", seconds, report.toAbsolutePath());
            // onEachTick allocates every callback up front. Keep a single sequence for the entire run.
            test.startSequence().thenExecuteFor(limit - 1, this::tick).thenExecute(() -> fail("Tick budget exhausted"));
            NeoForge.EVENT_BUS.addListener(ServerTickEvent.Post.class, pace);
        }

        private void fill(BlockPos top, int x, int depth, int z, Block material) {
            for (var p : BlockPos.betweenClosed(top.offset(-x, -depth, -z), top.offset(x, 0, z))) {
                test.setBlock(p, material);
            }
        }

        private SonarBlockEntity install(BlockPos pos, SonarBlock block) {
            test.setBlock(pos, block.defaultBlockState().setValue(SonarBlock.FACING, Direction.NORTH));
            SonarBlockEntity sonar = test.getBlockEntity(pos);
            var player = test.makeMockPlayer(GameType.SURVIVAL);
            player.setPos(sonar.getBlockPos().getCenter());
            test.assertTrue(sonar.applySettings(player, 16, 3, 4, 0, false, false), "Failed to configure " + pos);
            scans.touch(sonar);
            return sonar;
        }

        private void enter(Phase next) {
            phase = next;
            changedAt = test.getLevel().getGameTime();
            if (next == Phase.OPEN) {
                restartedAt = changedAt;
                stationaryAngle = Float.NaN;
            }
            motor.generatedSpeed.setValue(next.rpm);
            test.setBlock(SIDE.north(), next.front ? Blocks.WATER : Blocks.STONE);
            test.setBlock(SIDE.south(), next.rear ? Blocks.WATER : Blocks.STONE);
        }

        private void tick() {
            try {
                long now = System.nanoTime();
                if (Thread.currentThread().isInterrupted()) throw new IllegalStateException("Server thread interrupted");
                if (now - start > TimeUnit.SECONDS.toNanos(seconds + 90L + seconds / 5)) {
                    throw new IllegalStateException("Wall-clock budget exhausted");
                }
                if (now >= nextSample) {
                    record("SAMPLE", "");
                    nextSample = now + TimeUnit.MINUTES.toNanos(1);
                }
                if (!advance(now - start)) return;
                record("PASS", "");
            } catch (RuntimeException | IOException e) {
                fail(e.toString());
                return;
            }
            NeoForge.EVENT_BUS.unregister(pace);
            CreateEchoRadars.LOGGER.info("Kinetic sonar soak passed: {} recoveries, {} sweeps, {} side pings",
                    cycles, sweeps, sidePings);
            test.succeed();
        }

        private boolean advance(long elapsed) {
            long now = test.getLevel().getGameTime();
            long age = now - changedAt;
            if (age < 2) return false; // Let the block entities and the scan manager observe the transition.
            test.assertTrue(age <= PHASE_TIMEOUT, "No fresh data or state change within " + PHASE_TIMEOUT + " ticks");
            var head = scans.snapshot(rotor.getBlockPos());
            var pair = scans.snapshot(side.getBlockPos());
            test.assertTrue(head != null && pair != null && !head.dry(), "Missing scan job or dry rotor");
            boolean ready = inspectRotor(head, now) & inspectSides(pair);
            if (!ready) return false;
            // Sample the packed monitor path at recovery and phase boundaries, not on every server tick.
            if (phase == Phase.OPEN && dryChecks > cycles) {
                verifyMonitors();
                cycles++;
            }
            if (phase == Phase.OPEN && cycles > 0 && ticks >= seconds * 20L
                    && elapsed >= TimeUnit.SECONDS.toNanos(seconds)) {
                verifyMonitors();
                return true;
            }
            if (age < phase.minimumTicks) return false;
            verifyMonitors();
            switch (phase) {
                case OPEN -> enter(Phase.REVERSE);
                case REVERSE -> { reversals++; enter(Phase.PAUSE); }
                case PAUSE -> { stops++; enter(Phase.SEALED); }
                case SEALED -> { dryChecks++; enter(Phase.OPEN); }
            }
            return false;
        }

        private boolean inspectRotor(SonarMonitorSnapshot data, long now) {
            test.assertTrue(rotor.getSpeed() == phase.rpm && rotor.isRunning() == (phase.rpm != 0),
                    "Create shaft did not reach the requested speed");
            if (phase.rpm == 0) {
                if (Float.isNaN(stationaryAngle)) stationaryAngle = rotor.mechanicalAngle();
                test.assertTrue(stationaryAngle == rotor.mechanicalAngle(), "Head drifted while stopped");
            } else {
                float delta = Mth.wrapDegrees(rotor.mechanicalAngle() - rotor.getMechanicalAngle(0));
                test.assertTrue(delta * phase.rpm < 0 && Math.abs(delta - rotor.mechanicalAngularSpeed()) < 0.001f,
                        "Head did not follow shaft reversal");
            }
            boolean fresh = false;
            for (var frame : data.frames()) {
                test.assertTrue(frame.startedTick() >= restartedAt, "Sector from before restart reappeared");
                if (phase.rpm == 0) {
                    test.assertTrue(frame.complete() && frame.completedTick() <= changedAt + 1,
                            "Paused shaft continued to produce sectors");
                }
                if (frame.completedTick() == 0) continue;
                // The manager retains 20 ticks. A GameTest callback can run before this tick's prune.
                test.assertTrue(frame.complete() && now - frame.completedTick() <= 21, "Expired sector still visible");
                if (phase.rpm == 0 || frame.startedTick() <= changedAt) continue;
                fresh = true;
                if (frame.completedTick() <= lastSweep) continue;
                var angles = frame.scanAngles();
                test.assertTrue(angles.size() >= 2 && !frame.returns().isEmpty(), "Empty mechanical sweep");
                for (int i = 1; i < angles.size(); i++) {
                    float step = Mth.wrapDegrees(angles.get(i) - angles.get(i - 1));
                    test.assertTrue(step == Math.copySign(SonarRotation.MECHANICAL_SCAN_STEP_DEGREES, -phase.rpm),
                            "Sweep retained the previous direction or skipped a sector");
                }
                var hit = frame.returns().getFirst();
                double d = hit.normalizedDistance() * data.range();
                test.assertTrue(d > 0.89 && d < 1.29 && angles.contains(hit.bearingDegrees()), "Return outside rotor tank");
                lastSweep = frame.completedTick();
                sweeps++;
            }
            return phase.rpm == 0 ? data.frames().isEmpty() : fresh;
        }

        private boolean inspectSides(SonarMonitorSnapshot data) {
            boolean wet = phase.front || phase.rear;
            test.assertTrue(data.dry() != wet && side.isRunning() == wet, "Incorrect side-scan water state");
            if (!wet) {
                test.assertTrue(data.frames().isEmpty(), "Both emitters blocked but old frames remain");
                return true;
            }
            boolean fresh = false;
            for (var frame : data.frames()) {
                test.assertTrue(frame.startedTick() >= changedAt, "Frame predates the current emitter mask");
                if (frame.complete()) fresh = true;
                if (frame.complete() && frame.completedTick() == lastPing) continue;
                boolean front = false, rear = false;
                for (var hit : frame.returns()) {
                    boolean positive = hit.bearingDegrees() > 0;
                    test.assertTrue(positive ? phase.front : phase.rear, "Echo from a blocked side");
                    double drop = -Math.sin(Math.toRadians(hit.elevationDegrees())) * hit.normalizedDistance() * data.range();
                    double expected = (positive ? 2 : 3) - 0.5 - 1.0 / 32;
                    test.assertTrue(hit.intensity() > 0 && Math.abs(drop - expected) < 0.02, "Wrong side-scan floor");
                    if (positive) front = true;
                    else rear = true;
                }
                if (!frame.complete()) continue;
                test.assertTrue(front == phase.front && rear == phase.rear && frame.completedTick() > lastPing,
                        "Side scan lost an open emitter or replayed a ping");
                lastPing = frame.completedTick();
                sidePings++;
            }
            return fresh;
        }

        private void verifyMonitors() {
            verify(rotor, rotorDecoder);
            verify(side, sideDecoder);
        }

        private void verify(SonarBlockEntity sonar, SonarMonitorDecoder decoder) {
            var decoded = decoder.decode(sonar.getMonitorRadarData());
            var data = scans.snapshot(sonar.getBlockPos());
            test.assertTrue(decoded != null && data != null && decoded.sonarType() == sonar.getSonarType()
                            && decoded.scanAngleTick() == test.getLevel().getGameTime() && decoded.dry() == data.dry()
                            && decoded.scanAngle() == sonar.mechanicalAngle() && decoded.scanAngularSpeed() == data.scanAngularSpeed()
                            && decoded.frames().equals(data.frames()), "Monitor replayed stale data");
            monitorChecks++;
        }

        private void pace(ServerTickEvent.Post event) {
            if (event.getServer() != test.getLevel().getServer()) return;
            // GameTestServer runs uncapped. Sleeping in Post leaves Minecraft's measured tick time intact.
            ticks++;
            try {
                TimeUnit.NANOSECONDS.sleep(nextTick - System.nanoTime());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            nextTick = Math.max(nextTick + PERIOD_NS, System.nanoTime());
        }

        private void fail(String reason) {
            NeoForge.EVENT_BUS.unregister(pace);
            try {
                record("FAIL", reason);
            } catch (IOException e) {
                reason += " (CSV failure: " + e + ")";
            }
            test.fail("Kinetic soak " + phase + " at tick " + test.getTick() + ": " + reason);
        }

        private void record(String status, String detail) throws IOException {
            var runtime = Runtime.getRuntime();
            double elapsed = (System.nanoTime() - start) / 1e9;
            String row = String.format(Locale.ROOT, "%s,%s,%d,%.3f,%d,%.3f,%s,%d,%d,%d,%d,%d,%d,%d,%d,\"%s\"%n",
                    Instant.now(), status, seconds, elapsed, ticks, ticks / Math.max(0.001, elapsed), phase, cycles,
                    reversals, stops, dryChecks, sweeps, sidePings, monitorChecks, runtime.totalMemory() - runtime.freeMemory(),
                    detail.replace("\"", "\"\"").replace('\r', ' ').replace('\n', ' '));
            Files.writeString(report, row, StandardOpenOption.APPEND);
        }
    }
}

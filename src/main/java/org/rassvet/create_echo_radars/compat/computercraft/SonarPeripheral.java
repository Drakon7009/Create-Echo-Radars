package org.rassvet.create_echo_radars.compat.computercraft;

import dan200.computercraft.api.lua.IArguments;
import dan200.computercraft.api.lua.LuaException;
import dan200.computercraft.api.lua.LuaFunction;
import dan200.computercraft.api.peripheral.IPeripheral;
import net.minecraft.server.level.ServerLevel;
import org.rassvet.create_echo_radars.content.sonar.SonarBlockEntity;
import org.rassvet.create_echo_radars.content.sonar.SonarFrame;
import org.rassvet.create_echo_radars.content.sonar.SonarMonitorSnapshot;
import org.rassvet.create_echo_radars.content.sonar.SonarScanManager;
import org.rassvet.create_echo_radars.content.sonar.SonarType;

import java.util.Map;

/** Read-only adapter. Every world access runs on Minecraft's server thread. */
public final class SonarPeripheral implements IPeripheral {
    private final SonarBlockEntity sonar;
    private final SonarTelemetry telemetry = new SonarTelemetry();

    SonarPeripheral(SonarBlockEntity sonar) {
        this.sonar = sonar;
    }

    @Override
    public String getType() {
        return "echo_sonar";
    }

    @Override
    public boolean equals(IPeripheral other) {
        return other instanceof SonarPeripheral peripheral && peripheral.sonar == sonar;
    }

    @LuaFunction(mainThread = true)
    public Map<String, Object> getStatus() throws LuaException {
        SonarMonitorSnapshot snapshot = snapshot(level());
        SonarFrame frame = SonarTelemetry.latest(snapshot);
        return Map.of("type", sonar.getSonarType().registryName(),
                "state", SonarTelemetry.state(snapshot, frame, powered()), "linked", sonar.hasDataLink());
    }

    @LuaFunction(mainThread = true)
    public Map<String, Object> getSettings() throws LuaException {
        level();
        return Map.of("range", sonar.getSonarRange(), "configuredRange", sonar.getConfiguredSonarRange(),
                "horizontalSector", sonar.getHorizontalSector(), "verticalSector", sonar.getVerticalSector(),
                "tilt", sonar.getTiltAngle(), "autoHeight", sonar.isAutoHeight(), "mirrored", sonar.isMirrorDisplay());
    }

    @LuaFunction(mainThread = true)
    public Object[] getDepth() throws LuaException {
        ServerLevel level = level();
        if (sonar.getSonarType() != SonarType.ECHO_SOUNDER_A) return new Object[]{null, "not_echo_sounder"};
        SonarMonitorSnapshot snapshot = snapshot(level);
        SonarFrame frame = SonarTelemetry.latest(snapshot);
        if (frame == null) return new Object[]{null, SonarTelemetry.state(snapshot, null, true)};
        float depth = telemetry.depth(snapshot, frame);
        return Float.isFinite(depth) ? new Object[]{depth} : new Object[]{null, "no_echo"};
    }

    @LuaFunction(mainThread = true)
    public Object[] getLastPing(IArguments arguments) throws LuaException {
        double limit = arguments.optFiniteDouble(0, SonarTelemetry.DEFAULT_SAMPLES);
        if (limit != Math.floor(limit) || limit < 0 || limit > SonarTelemetry.MAX_SAMPLES) {
            throw new LuaException("Expected an integer from 0 to " + SonarTelemetry.MAX_SAMPLES);
        }
        ServerLevel level = level();
        SonarMonitorSnapshot snapshot = snapshot(level);
        SonarFrame frame = SonarTelemetry.latest(snapshot);
        String state = SonarTelemetry.state(snapshot, frame, powered());
        if (!state.equals("ready")) return new Object[]{null, state};
        return new Object[]{SonarTelemetry.ping(frame, snapshot.range(), level.getGameTime(), (int) limit)};
    }

    private ServerLevel level() throws LuaException {
        if (sonar.isRemoved() || !(sonar.getLevel() instanceof ServerLevel level)) {
            throw new LuaException("Sonar is no longer attached");
        }
        var pos = sonar.getBlockPos();
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null || chunk.getBlockEntity(pos) != sonar) {
            throw new LuaException("Sonar is no longer attached");
        }
        return level;
    }

    private boolean powered() {
        return sonar.getSonarType() != SonarType.MECHANICAL_IMAGING_C || Math.abs(sonar.getSpeed()) > 1.0e-4f;
    }

    private SonarMonitorSnapshot snapshot(ServerLevel level) {
        // Do not call touch(), getTracks() or getMonitorRadarData() on behalf of a computer.
        return SonarScanManager.get(level).snapshot(sonar.getBlockPos());
    }
}

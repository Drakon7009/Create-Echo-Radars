package org.rassvet.create_echo_radars.content.glass;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.phys.Vec3;
import org.rassvet.create_echo_radars.content.sonar.SideScanGeometry;
import org.rassvet.create_echo_radars.content.sonar.SideScanGeometry.Emitters;
import org.rassvet.create_echo_radars.content.sonar.SonarBlockEntity;
import org.rassvet.create_echo_radars.content.sonar.SonarOrientation;
import org.rassvet.create_echo_radars.content.sonar.SonarType;

import java.util.ArrayList;
import java.util.List;

/**
 * Compact server-to-client state required by the sonar-glass depth shader.
 *
 * <p>Unlike a monitor snapshot, this intentionally contains no scan frames or
 * sonar returns. The glass renders the scanner volume, not measured echoes.</p>
 */
public record SonarGlassState(Vec3 origin, Vec3 forward, Vec3 right, Vec3 up,
                              int range, int horizontalSector, int verticalSector,
                              SonarType sonarType, int sideTilt, Emitters sideEmitters) {
    public SonarGlassState(Vec3 origin, Vec3 forward, Vec3 right, Vec3 up,
                           int range, int horizontalSector, int verticalSector, SonarType sonarType) {
        this(origin, forward, right, up, range, horizontalSector, verticalSector, sonarType, 0, Emitters.BOTH);
    }

    public SonarGlassState {
        range = Math.max(1, range);
        horizontalSector = Math.max(1, horizontalSector);
        verticalSector = Math.max(1, verticalSector);
        sonarType = sonarType == null ? SonarType.FORWARD_LOOKING_F : sonarType;
        sideTilt = sonarType == SonarType.SIDE_SCAN_D ? SideScanGeometry.clampTilt(sideTilt) : 0;
        if (sonarType != SonarType.SIDE_SCAN_D || sideEmitters == null) sideEmitters = Emitters.BOTH;
        forward = forward.normalize();
        right = right.normalize();
        up = up.normalize();
    }

    public static SonarGlassState from(SonarBlockEntity sonar) {
        return from(sonar, sonar.activeSideEmitters());
    }

    static SonarGlassState from(SonarBlockEntity sonar, Emitters sides) {
        SonarOrientation orientation = sonar.displayOrientation();
        return new SonarGlassState(sonar.displayOrigin(),
                orientation.forward(), orientation.right(), orientation.up(),
                sonar.getSonarRange(), sonar.getHorizontalSector(),
                sonar.getVerticalSector(), sonar.getSonarType(), sonar.getTiltAngle(), sides);
    }

    SonarGlassState withEmitters(Emitters sides) {
        return sides == sideEmitters ? this : new SonarGlassState(origin, forward, right, up,
                range, horizontalSector, verticalSector, sonarType, sideTilt, sides);
    }

    /** One physical face becomes an ordinary directional sector with its own local yaw/pitch axes. */
    private SonarGlassState sector(double bearing) {
        if (!sideEmitters.accepts(bearing)) return null;
        var basis = new SonarOrientation(forward, right, up);
        var beam = SideScanGeometry.beamOrientation(basis, bearing, sideTilt);
        var offset = forward.scale(Math.copySign(SideScanGeometry.EMITTER_FORWARD_OFFSET, bearing));
        return new SonarGlassState(origin.add(offset), beam.forward(), beam.right(), beam.up(),
                range, horizontalSector, verticalSector, SonarType.FORWARD_LOOKING_F);
    }

    /** Expand after pairing logical sources. A dry face must neither draw nor inherit the opposite echo. */
    static List<RenderPair> renderPairs(List<SonarGlassState> current, List<SonarGlassState> previous) {
        var result = new ArrayList<RenderPair>(current.size());
        for (int i = 0; i < current.size(); i++) {
            var state = current.get(i);
            var old = i < previous.size() ? previous.get(i) : null;
            if (state.sonarType != SonarType.SIDE_SCAN_D) {
                result.add(new RenderPair(state, old != null && old.sonarType == SonarType.SIDE_SCAN_D ? null : old));
                continue;
            }
            for (int sign = 1; sign >= -1; sign -= 2) {
                double bearing = sign * SideScanGeometry.CENTER_YAW_DEGREES;
                var now = state.sector(bearing);
                if (now == null) continue;
                var prior = old != null && old.sonarType == SonarType.SIDE_SCAN_D ? old.sector(bearing) : null;
                result.add(new RenderPair(now, prior));
            }
        }
        return List.copyOf(result);
    }

    public record RenderPair(SonarGlassState current, SonarGlassState previous) {}

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        putVec(tag, "Origin", origin);
        putVec(tag, "Forward", forward);
        putVec(tag, "Right", right);
        putVec(tag, "Up", up);
        tag.putInt("Range", range);
        tag.putInt("HorizontalSector", horizontalSector);
        tag.putInt("VerticalSector", verticalSector);
        tag.putString("SonarType", sonarType.name());
        if (sonarType == SonarType.SIDE_SCAN_D) {
            tag.putByte("SideTilt", (byte) sideTilt);
            tag.putString("SideEmitters", sideEmitters.name());
        }
        return tag;
    }

    public static SonarGlassState load(CompoundTag tag) {
        SonarType sonarType = SonarType.FORWARD_LOOKING_F;
        if (tag.contains("SonarType", Tag.TAG_STRING)) {
            try {
                sonarType = SonarType.valueOf(tag.getString("SonarType"));
            } catch (IllegalArgumentException ignored) {
            }
        }
        Emitters sides = Emitters.BOTH;
        if (tag.contains("SideEmitters", Tag.TAG_STRING)) {
            try {
                sides = Emitters.valueOf(tag.getString("SideEmitters"));
            } catch (IllegalArgumentException ignored) {
                sides = Emitters.BOTH;
            }
        }
        return new SonarGlassState(
                getVec(tag, "Origin"),
                getVec(tag, "Forward"),
                getVec(tag, "Right"),
                getVec(tag, "Up"),
                tag.getInt("Range"),
                tag.getInt("HorizontalSector"),
                tag.getInt("VerticalSector"),
                sonarType, tag.getInt("SideTilt"), sides);
    }

    private static void putVec(CompoundTag parent, String key, Vec3 vector) {
        CompoundTag tag = new CompoundTag();
        tag.putDouble("X", vector.x);
        tag.putDouble("Y", vector.y);
        tag.putDouble("Z", vector.z);
        parent.put(key, tag);
    }

    private static Vec3 getVec(CompoundTag parent, String key) {
        CompoundTag tag = parent.getCompound(key);
        return new Vec3(tag.getDouble("X"), tag.getDouble("Y"), tag.getDouble("Z"));
    }
}

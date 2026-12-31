package org.rassvet.create_echo_radars.content.glass;

import io.netty.handler.codec.DecoderException;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.rassvet.create_echo_radars.CreateEchoRadars;
import org.rassvet.create_echo_radars.content.sonar.SideScanGeometry.Emitters;
import org.rassvet.create_echo_radars.content.sonar.SonarType;

import java.util.ArrayList;
import java.util.List;

/** Snapshot for a glass material whose block entity belongs to another mod. Empty current = remove. */
public record VirtualGlassPayload(ResourceLocation dimension, BlockPos anchor, long cycleStart,
                                  long disconnectStart, List<SonarGlassState> current,
                                  List<SonarGlassState> previous) implements CustomPacketPayload {
    // Two cycles, at most 114 bytes per scanner. No block NBT, mesh, chunks or sonar returns go over the wire.
    static final int MAX_STATES = 256;
    public static final Type<VirtualGlassPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(CreateEchoRadars.MOD_ID, "virtual_glass"));
    public static final StreamCodec<RegistryFriendlyByteBuf, VirtualGlassPayload> STREAM_CODEC =
            StreamCodec.ofMember(VirtualGlassPayload::encode, VirtualGlassPayload::decode);

    public VirtualGlassPayload {
        anchor = anchor.immutable();
        if (current.size() > MAX_STATES || previous.size() > MAX_STATES) {
            throw new IllegalArgumentException("Too many virtual glass sources");
        }
        current = List.copyOf(current);
        previous = List.copyOf(previous);
    }

    private void encode(RegistryFriendlyByteBuf buffer) {
        buffer.writeResourceLocation(dimension);
        buffer.writeBlockPos(anchor);
        buffer.writeLong(cycleStart);
        buffer.writeLong(disconnectStart);
        writeStates(buffer, current);
        writeStates(buffer, previous);
    }

    private static VirtualGlassPayload decode(RegistryFriendlyByteBuf buffer) {
        return new VirtualGlassPayload(buffer.readResourceLocation(), buffer.readBlockPos(),
                buffer.readLong(), buffer.readLong(), readStates(buffer), readStates(buffer));
    }

    private static void writeStates(RegistryFriendlyByteBuf buffer, List<SonarGlassState> states) {
        buffer.writeVarInt(states.size());
        for (SonarGlassState state : states) {
            buffer.writeVec3(state.origin());
            buffer.writeVec3(state.forward());
            buffer.writeVec3(state.right());
            buffer.writeVec3(state.up());
            buffer.writeVarInt(state.range());
            buffer.writeVarInt(state.horizontalSector());
            buffer.writeVarInt(state.verticalSector());
            buffer.writeEnum(state.sonarType());
            if (state.sonarType() == SonarType.SIDE_SCAN_D) {
                buffer.writeByte(state.sideTilt());
                buffer.writeEnum(state.sideEmitters());
            }
        }
    }

    private static List<SonarGlassState> readStates(RegistryFriendlyByteBuf buffer) {
        int size = buffer.readVarInt();
        if (size < 0 || size > MAX_STATES) throw new DecoderException("Invalid virtual glass source count: " + size);
        if (size == 0) return List.of();
        List<SonarGlassState> states = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            var origin = buffer.readVec3();
            var forward = buffer.readVec3();
            var right = buffer.readVec3();
            var up = buffer.readVec3();
            int range = buffer.readVarInt(), horizontal = buffer.readVarInt(), vertical = buffer.readVarInt();
            var type = buffer.readEnum(SonarType.class);
            int tilt = type == SonarType.SIDE_SCAN_D ? buffer.readByte() : 0;
            var sides = type == SonarType.SIDE_SCAN_D ? buffer.readEnum(Emitters.class) : Emitters.BOTH;
            states.add(new SonarGlassState(origin, forward, right, up, range, horizontal, vertical, type, tilt, sides));
        }
        return states;
    }

    public static void handle(VirtualGlassPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> org.rassvet.create_echo_radars.client.VirtualGlassClient.accept(payload));
    }

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}

package org.rassvet.create_echo_radars.client;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Watches the chunks the flood fill used, including the accessible faces of a currently missing neighbour. */
final class GlassChunkCoverage {
    static final GlassChunkCoverage EMPTY = new GlassChunkCoverage(List.of());
    private final List<Watch> watches;

    private GlassChunkCoverage(List<Watch> watches) {
        this.watches = watches;
    }

    static GlassChunkCoverage capture(Set<BlockPos> blocks, Lookup chunks) {
        if (blocks.isEmpty()) return EMPTY;
        var keys = new LongOpenHashSet();
        for (BlockPos pos : blocks) {
            int x = pos.getX(), z = pos.getZ();
            int cx = x >> 4, cz = z >> 4;
            keys.add(ChunkPos.asLong(cx, cz));
            if ((x & 15) == 0) keys.add(ChunkPos.asLong(cx - 1, cz));
            if ((x & 15) == 15) keys.add(ChunkPos.asLong(cx + 1, cz));
            if ((z & 15) == 0) keys.add(ChunkPos.asLong(cx, cz - 1));
            if ((z & 15) == 15) keys.add(ChunkPos.asLong(cx, cz + 1));
        }
        var watches = new ArrayList<Watch>(keys.size());
        for (long key : keys) {
            int x = ChunkPos.getX(key), z = ChunkPos.getZ(key);
            Object chunk = chunks.get(x, z);
            watches.add(new Watch(x, z, chunk == null ? null : new WeakReference<>(chunk)));
        }
        return new GlassChunkCoverage(watches);
    }

    boolean changed(Lookup chunks) {
        for (Watch watch : watches) {
            Object current = chunks.get(watch.x, watch.z);
            if (watch.chunk == null ? current != null : current == null || !watch.chunk.refersTo(current)) return true;
        }
        return false;
    }

    @FunctionalInterface
    interface Lookup {
        Object get(int x, int z);
    }

    private record Watch(int x, int z, WeakReference<Object> chunk) {}
}

package org.rassvet.create_echo_radars.client;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class GlassChunkCoverageTest {
    @Test
    void followsFaceNeighboursAcrossNegativeCoordinatesButNotADiagonal() {
        var loaded = new HashMap<Long, Object>();
        GlassChunkCoverage.Lookup chunks = (x, z) -> loaded.get(ChunkPos.asLong(x, z));
        loaded.put(ChunkPos.asLong(-1, 0), new Object());
        var blocks = Set.of(new BlockPos(-1, 70, 0));
        var old = GlassChunkCoverage.capture(blocks, chunks);
        assertFalse(old.changed(chunks));
        loaded.put(ChunkPos.asLong(0, -1), new Object());
        assertFalse(old.changed(chunks), "A diagonally touching chunk is outside the aperture");
        loaded.put(ChunkPos.asLong(0, 0), new Object());
        assertTrue(old.changed(chunks), "Loading the east neighbour must grow the aperture");
        var grown = GlassChunkCoverage.capture(blocks, chunks);
        loaded.put(ChunkPos.asLong(0, 0), new Object());
        assertTrue(grown.changed(chunks), "Same-coordinate replacement went unnoticed");
        var reloaded = GlassChunkCoverage.capture(blocks, chunks);
        loaded.remove(ChunkPos.asLong(-1, 0));
        assertTrue(reloaded.changed(chunks), "An unloaded chunk retained its old mesh");
    }

    @Test
    void aFullSizeInteriorWindowChecksOneChunkAndDoesNotPollEveryBlock() {
        var blocks = new HashSet<BlockPos>();
        for (int i = 0; i < 4096; i++) blocks.add(new BlockPos(1 + i % 14, i / 196, 1 + i / 14 % 14));
        var reads = new AtomicInteger();
        Object loaded = new Object();
        GlassChunkCoverage.Lookup chunks = (x, z) -> {
            reads.incrementAndGet();
            return loaded;
        };
        var view = GlassChunkCoverage.capture(blocks, chunks);
        assertEquals(1, reads.getAndSet(0));
        assertFalse(view.changed(chunks));
        assertEquals(1, reads.get());
    }
}

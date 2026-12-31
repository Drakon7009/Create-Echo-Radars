package org.rassvet.create_echo_radars.content.sonar;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class SonarDenseWaterIndexTest {
    @BeforeAll
    static void bootstrap() {
        SonarWorldSnapshotTest.bootstrap();
    }

    private static PalettedContainer<BlockState> palette(BlockState state) {
        return new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, state,
                PalettedContainer.Strategy.SECTION_STATES);
    }

    @Test
    void heightFallbackDoesNotAliasBitsAndMissingColumnsStayUnknown() {
        var water = SonarChunkReader.SectionSnapshot.copy(palette(Blocks.WATER.defaultBlockState()));
        var stone = SonarChunkReader.SectionSnapshot.copy(palette(Blocks.STONE.defaultBlockState()));
        var chunks = new Long2ObjectOpenHashMap<SonarChunkReader.ChunkSnapshot>();
        chunks.put(ChunkPos.asLong(-2, -1), new SonarChunkReader.ChunkSnapshot(
                Map.of(-96, stone, -33, stone, -32, water, -31, stone,
                        0, water, 31, water, 32, stone, 33, water, 64, stone), true));
        chunks.put(ChunkPos.asLong(0, -1), new SonarChunkReader.ChunkSnapshot(Map.of(0, water), false));
        chunks.put(ChunkPos.asLong(-2, 0), new SonarChunkReader.ChunkSnapshot(Map.of(), true));
        var snapshot = new SonarChunkReader.SonarWorldSnapshot(chunks);
        chunks.clear();
        var cursor = snapshot.cursor();
        for (int y = -100; y <= 100; y++) {
            assertEquals(y == -32 || y == 0 || y == 31 || y == 33, cursor.isWaterSection(-2, y, -1));
            assertFalse(cursor.isWaterSection(-1, y, -1)); // hole inside the rectangle
            assertFalse(cursor.isWaterSection(0, y, -1));  // unavailable column
            assertFalse(cursor.isWaterSection(-2, y, 0));  // missing section in a known column
            assertFalse(cursor.isWaterSection(1, y, -1));  // outside the rectangle
        }
        assertEquals(SonarChunkReader.CellType.UNKNOWN, cursor.probe(-16, 0, -16).type());
        assertEquals(SonarChunkReader.CellType.UNKNOWN, cursor.probe(0, 0, -16).type());
        assertEquals(SonarChunkReader.CellType.AIR_BOUNDARY, cursor.probe(-32, 0, 0).type());
        assertEquals(SonarChunkReader.CellType.WATER, cursor.probe(-32, 33 * 16, -16).type());
    }

    @Test
    void sparseWorldBorderColumnsAndEmptyViewsUseExactLookup() {
        var water = SonarChunkReader.SectionSnapshot.copy(palette(Blocks.WATER.defaultBlockState()));
        var chunk = new SonarChunkReader.ChunkSnapshot(Map.of(0, water, 49, water), true);
        int edge = 1_874_999;
        var cursor = new SonarChunkReader.SonarWorldSnapshot(Map.of(
                ChunkPos.asLong(-edge, edge), chunk, ChunkPos.asLong(edge, -edge), chunk)).cursor();
        assertTrue(cursor.isWaterSection(-edge, 0, edge));
        assertTrue(cursor.isWaterSection(edge, 49, -edge));
        assertFalse(cursor.isWaterSection(edge, 0, edge));
        assertFalse(cursor.isWaterSection(-edge, 49, -edge));
        assertFalse(new SonarChunkReader.SonarWorldSnapshot(Map.of()).cursor().isWaterSection(0, 0, 0));
    }

    @Test
    void mixedSourceWaterFlowingWaterAndWaterloggedCollisionMatchClassicProbe() {
        var source = palette(Blocks.WATER.defaultBlockState());
        source.set(0, 0, 0, Blocks.OAK_SLAB.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true));
        source.set(1, 0, 0, Blocks.WATER.defaultBlockState().setValue(BlockStateProperties.LEVEL, 4));
        source.set(2, 0, 0, Blocks.AIR.defaultBlockState());
        var chunk = new SonarChunkReader.ChunkSnapshot(Map.of(0, SonarChunkReader.SectionSnapshot.copy(source)), true);
        var snapshot = new SonarChunkReader.SonarWorldSnapshot(Map.of(ChunkPos.asLong(0, 0), chunk));
        var cursor = snapshot.cursor();
        assertFalse(cursor.isWaterSection(0, 0, 0));
        for (int x = 0; x < 16; x++) {
            assertEquals(snapshot.probe(new BlockPos(x, 0, 0)), cursor.probe(x, 0, 0));
        }
        assertEquals(SonarChunkReader.CellType.OBSTACLE, cursor.probe(0, 0, 0).type());
    }
}

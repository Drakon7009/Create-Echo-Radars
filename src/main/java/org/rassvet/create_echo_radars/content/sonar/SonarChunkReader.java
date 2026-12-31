package org.rassvet.create_echo_radars.content.sonar;

import com.mojang.serialization.Codec;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntList;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerRO;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.tags.FluidTags;
import org.rassvet.create_echo_radars.CreateEchoRadars;
import org.rassvet.create_echo_radars.config.ServerConfig;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;
import java.util.function.LongFunction;

public final class SonarChunkReader {
    private static final Codec<PalettedContainerRO<BlockState>> BLOCK_STATES =
            PalettedContainer.codecRO(Block.BLOCK_STATE_REGISTRY, BlockState.CODEC,
                    PalettedContainer.Strategy.SECTION_STATES, Blocks.AIR.defaultBlockState());

    private final ServerLevel level;
    private final Map<Long, CompletableFuture<ChunkSnapshot>> snapshots = new ConcurrentHashMap<>();
    private final Queue<ChunkPos> queued = new ConcurrentLinkedQueue<>();
    private final AtomicInteger activeReads = new AtomicInteger();

    public SonarChunkReader(ServerLevel level) {
        this.level = level;
    }

    public Cell probe(BlockPos pos, LongSet usedChunks) {
        ChunkPos chunkPos = new ChunkPos(pos);
        LevelChunk loaded = level.getChunkSource().getChunkNow(chunkPos.x, chunkPos.z);
        if (loaded != null) return classify(loaded.getBlockState(pos), pos);

        long key = chunkPos.toLong();
        usedChunks.add(key);
        CompletableFuture<ChunkSnapshot> future = requestChunk(key);
        if (!future.isDone()) return Cell.pending();
        ChunkSnapshot snapshot = future.getNow(ChunkSnapshot.UNAVAILABLE);
        BlockState state = snapshot.getBlockState(pos);
        return state == null ? Cell.unknown() : classify(state, pos);
    }

    private CompletableFuture<ChunkSnapshot> requestChunk(long key) {
        CompletableFuture<ChunkSnapshot> current = snapshots.get(key);
        if (current != null) return current;
        CompletableFuture<ChunkSnapshot> created = new CompletableFuture<>();
        current = snapshots.putIfAbsent(key, created);
        if (current != null) return current;
        queued.add(new ChunkPos(key));
        return created;
    }

    public Optional<SonarWorldSnapshot> prepareSnapshot(LongSet sections, LongSet usedChunks) {
        var source = level.getChunkSource();
        return prepareSnapshot(sections, usedChunks,
                key -> source.getChunkNow(ChunkPos.getX(key), ChunkPos.getZ(key)),
                this::requestChunk, SonarChunkReader::copyLoadedChunk, ServerConfig.maxConcurrentChunkReads());
    }

    private static final class Column<T> {
        final IntArrayList sectionYs = new IntArrayList(2);
        T loaded;
    }

    static <T> Optional<SonarWorldSnapshot> prepareSnapshot(
            LongSet sections, LongSet usedChunks, LongFunction<T> findLoaded,
            LongFunction<CompletableFuture<ChunkSnapshot>> read,
            BiFunction<T, IntList, ChunkSnapshot> copyLoaded, int readAhead) {
        var columns = new Long2ObjectOpenHashMap<Column<T>>();
        for (LongIterator iterator = sections.iterator(); iterator.hasNext();) {
            long section = iterator.nextLong();
            long chunkKey = ChunkPos.asLong(SectionPos.x(section), SectionPos.z(section));
            usedChunks.add(chunkKey);
            // The input set already contains each section in a column only once.
            columns.computeIfAbsent(chunkKey, ignored -> new Column<>()).sectionYs.add(SectionPos.y(section));
        }

        // Check disk reads before copying any live palettes. A pending read
        // retries next tick, when today's copies would already be stale.
        var ready = new Long2ObjectOpenHashMap<ChunkSnapshot>(columns.size());
        int pending = 0;
        for (var entry : columns.long2ObjectEntrySet()) {
            long key = entry.getLongKey();
            Column<T> column = entry.getValue();
            column.loaded = findLoaded.apply(key);
            if (column.loaded != null) continue;
            // Fill the configured read window instead of serializing a large ping
            // behind the first missing column. tick() enforces the level-wide limit.
            ChunkSnapshot snapshot = read.apply(key).getNow(null);
            if (snapshot == null) {
                if (++pending >= readAhead) return Optional.empty();
                continue;
            }
            if (!snapshot.available()) return Optional.empty();
            ready.put(key, snapshot);
        }
        if (pending != 0) return Optional.empty();
        // Both passes run on the server thread in this call. Workers only
        // receive the finished snapshot, never the temporary LevelChunk refs.
        for (var entry : columns.long2ObjectEntrySet()) {
            Column<T> column = entry.getValue();
            if (column.loaded != null) {
                ready.put(entry.getLongKey(), copyLoaded.apply(column.loaded, column.sectionYs));
            }
        }
        return Optional.of(new SonarWorldSnapshot(ready));
    }

    public void tick() {
        int limit = ServerConfig.maxConcurrentChunkReads();
        while (activeReads.get() < limit) {
            ChunkPos pos = queued.poll();
            if (pos == null) break;
            CompletableFuture<ChunkSnapshot> target = snapshots.get(pos.toLong());
            if (target == null || target.isDone()) continue;
            activeReads.incrementAndGet();
            level.getChunkSource().chunkMap.read(pos)
                    .thenApplyAsync(this::decode, Util.backgroundExecutor())
                    .exceptionally(error -> {
                        CreateEchoRadars.LOGGER.warn("Could not read sonar chunk {}", pos, error);
                        return ChunkSnapshot.UNAVAILABLE;
                    })
                    .whenComplete((snapshot, error) -> {
                        target.complete(error == null ? snapshot : ChunkSnapshot.UNAVAILABLE);
                        activeReads.decrementAndGet();
                    });
        }
    }

    public void discard(LongSet chunks) {
        for (LongIterator iterator = chunks.iterator(); iterator.hasNext();)
            snapshots.remove(iterator.nextLong());
    }

    private ChunkSnapshot decode(Optional<CompoundTag> optional) {
        if (optional.isEmpty()) return ChunkSnapshot.UNAVAILABLE;
        try {
            Map<Integer, SectionSnapshot> sections = new ConcurrentHashMap<>();
            ListTag list = optional.get().getList("sections", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag section = list.getCompound(i);
                if (!section.contains("block_states", Tag.TAG_COMPOUND)) continue;
                PalettedContainerRO<BlockState> states = BLOCK_STATES
                        .parse(NbtOps.INSTANCE, section.getCompound("block_states"))
                        .resultOrPartial(message -> CreateEchoRadars.LOGGER.debug(
                                "Could not decode sonar block section: {}", message))
                        .orElse(null);
                if (states != null) sections.put((int) section.getByte("Y"), SectionSnapshot.decoded(states));
            }
            return new ChunkSnapshot(sections, true);
        } catch (RuntimeException error) {
            CreateEchoRadars.LOGGER.debug("Unsupported chunk data during sonar scan", error);
            return ChunkSnapshot.UNAVAILABLE;
        }
    }

    private static ChunkSnapshot copyLoadedChunk(LevelChunk chunk, IntList requestedSections) {
        Map<Integer, SectionSnapshot> copied = new HashMap<>();
        long waterMask = 0;
        for (int i = 0; i < requestedSections.size(); i++) {
            int sectionY = requestedSections.getInt(i);
            int index = chunk.getSectionIndexFromSectionY(sectionY);
            if (index < 0 || index >= chunk.getSections().length) {
                copied.put(sectionY, SectionSnapshot.air());
                continue;
            }
            SectionSnapshot section = SectionSnapshot.copy(chunk.getSections()[index].getStates());
            copied.put(sectionY, section);
            waterMask |= ChunkSnapshot.waterBit(sectionY, section);
        }
        return new ChunkSnapshot(Map.copyOf(copied), true, waterMask);
    }

    static Cell classify(BlockState state, BlockPos pos) {
        VoxelShape collision = state.getCollisionShape(EmptyBlockGetter.INSTANCE, pos);
        if (!collision.isEmpty()) return new Cell(CellType.OBSTACLE, state);
        if (state.getFluidState().is(FluidTags.WATER)) return new Cell(CellType.WATER, state);
        return new Cell(CellType.AIR_BOUNDARY, state);
    }

    public enum CellType {
        WATER, OBSTACLE, AIR_BOUNDARY, PENDING, UNKNOWN
    }

    public record Cell(CellType type, BlockState state) {
        static Cell pending() {
            return new Cell(CellType.PENDING, null);
        }

        static Cell unknown() {
            return new Cell(CellType.UNKNOWN, null);
        }
    }

    public static final class SonarWorldSnapshot {
        // Packed X/Z keys hash to X ^ Z in a boxed Long map. Large square
        // scans produce dense collision clusters (especially near the origin).
        // Own this copy and never mutate it once published to the workers.
        private final Long2ObjectOpenHashMap<ChunkSnapshot> chunks;

        private final WaterIndex water;
        private static final Cell WATER_SOURCE = new Cell(CellType.WATER, Blocks.WATER.defaultBlockState());

        SonarWorldSnapshot(Map<Long, ChunkSnapshot> chunks) {
            this(new Long2ObjectOpenHashMap<>(chunks));
        }

        // prepareSnapshot has already built a private map. Transfer it directly
        // instead of copying every column a second time on the server thread.
        private SonarWorldSnapshot(Long2ObjectOpenHashMap<ChunkSnapshot> ownedChunks) {
            this.chunks = ownedChunks;
            this.water = WaterIndex.create(ownedChunks);
        }

        // A compact scan can answer the common transparency query with one
        // array read. Sparse views and heights outside the mask use the exact
        // snapshot lookup. Non-water cells still go through the normal probe.
        private record WaterIndex(int minX, int minZ, int width, int depth, long[] masks) {
            private static final int MAX_COLUMNS = 16_384;

            static WaterIndex create(Long2ObjectOpenHashMap<ChunkSnapshot> chunks) {
                if (chunks.isEmpty() || chunks.size() > MAX_COLUMNS) return null;
                int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
                int maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
                for (LongIterator it = chunks.keySet().iterator(); it.hasNext();) {
                    long key = it.nextLong();
                    int x = ChunkPos.getX(key), z = ChunkPos.getZ(key);
                    minX = Math.min(minX, x); maxX = Math.max(maxX, x);
                    minZ = Math.min(minZ, z); maxZ = Math.max(maxZ, z);
                }
                long width = (long) maxX - minX + 1, depth = (long) maxZ - minZ + 1;
                if (width > MAX_COLUMNS || depth > MAX_COLUMNS
                        || width * depth > Math.min(MAX_COLUMNS, 4L * chunks.size())) return null;
                long[] masks = new long[(int) (width * depth)];
                for (var it = chunks.long2ObjectEntrySet().fastIterator(); it.hasNext();) {
                    var entry = it.next();
                    int x = ChunkPos.getX(entry.getLongKey()) - minX;
                    int z = ChunkPos.getZ(entry.getLongKey()) - minZ;
                    masks[z * (int) width + x] = entry.getValue().waterMask();
                }
                return new WaterIndex(minX, minZ, (int) width, (int) depth, masks);
            }

            boolean contains(int x, int y, int z) {
                int i = x - minX, j = z - minZ;
                return i >= 0 && i < width && j >= 0 && j < depth
                        && (masks[j * width + i] & (1L << (y - ChunkSnapshot.MASK_MIN_Y))) != 0;
            }
        }

        /** One cursor per worker range; never shared between tracing threads. */
        public Cursor cursor() {
            return new Cursor();
        }

        public final class Cursor {
            private int sectionX = Integer.MIN_VALUE, sectionY = Integer.MIN_VALUE, sectionZ = Integer.MIN_VALUE;
            private ChunkSnapshot chunk;
            private SectionSnapshot section;
            private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

            private void select(int x, int y, int z) {
                if (x != sectionX || z != sectionZ) {
                    chunk = chunks.get(ChunkPos.asLong(x, z));
                    sectionX = x;
                    sectionZ = z;
                } else if (y == sectionY) {
                    return;
                }
                sectionY = y;
                section = chunk == null || !chunk.available() ? null
                        : chunk.sections().getOrDefault(y, SectionSnapshot.air());
            }

            public boolean isWaterSection(int x, int y, int z) {
                if (water != null && y >= ChunkSnapshot.MASK_MIN_Y && y < ChunkSnapshot.MASK_MIN_Y + Long.SIZE) {
                    return water.contains(x, y, z);
                }
                select(x, y, z);
                return section != null && section.allWater();
            }

            public Cell probe(int x, int y, int z) {
                select(x >> 4, y >> 4, z >> 4);
                if (section == null) return Cell.unknown();
                BlockState state = section.get(x & 15, y & 15, z & 15);
                // Mixed palettes still contain many vanilla source blocks. As for
                // allWater, validate the fluid tag and never shortcut waterlogged blocks.
                if (state == WATER_SOURCE.state() && state.getFluidState().is(FluidTags.WATER)) return WATER_SOURCE;
                pos.set(x, y, z);
                return classify(state, pos);
            }
        }

        Cell probe(BlockPos pos) {
            ChunkSnapshot chunk = chunks.get(ChunkPos.asLong(Math.floorDiv(pos.getX(), 16),
                    Math.floorDiv(pos.getZ(), 16)));
            if (chunk == null) return Cell.unknown();
            BlockState state = chunk.getBlockState(pos);
            return state == null ? Cell.unknown() : classify(state, pos);
        }

        Cell probe(int x, int y, int z, BlockPos.MutableBlockPos pos) {
            ChunkSnapshot chunk = chunks.get(ChunkPos.asLong(
                    Math.floorDiv(x, 16), Math.floorDiv(z, 16)));
            if (chunk == null) return Cell.unknown();
            BlockState state = chunk.getBlockState(x, y, z);
            if (state == null) return Cell.unknown();
            pos.set(x, y, z);
            return classify(state, pos);
        }
    }

    record ChunkSnapshot(Map<Integer, SectionSnapshot> sections, boolean available, long waterMask) {
        // Covers the normal world height in a single word, with an exact
        // map fallback for custom dimensions beyond this range.
        private static final int MASK_MIN_Y = -32;
        private static final ChunkSnapshot UNAVAILABLE = new ChunkSnapshot(Map.of(), false);

        ChunkSnapshot(Map<Integer, SectionSnapshot> sections, boolean available) {
            this(sections, available, available ? waterMask(sections) : 0L);
        }

        private static long waterMask(Map<Integer, SectionSnapshot> sections) {
            long mask = 0;
            for (var entry : sections.entrySet()) mask |= waterBit(entry.getKey(), entry.getValue());
            return mask;
        }

        private static long waterBit(int y, SectionSnapshot section) {
            int bit = y - MASK_MIN_Y;
            return bit >= 0 && bit < Long.SIZE && section.allWater() ? 1L << bit : 0L;
        }

        BlockState getBlockState(BlockPos pos) {
            return getBlockState(pos.getX(), pos.getY(), pos.getZ());
        }

        BlockState getBlockState(int x, int y, int z) {
            if (!available) return null;
            SectionSnapshot states = sections.get(Math.floorDiv(y, 16));
            if (states == null) return Blocks.AIR.defaultBlockState();
            return states.get(x & 15, y & 15, z & 15);
        }
    }

    record SectionSnapshot(PalettedContainerRO<BlockState> states, boolean allAir, boolean allWater) {
        private static final BlockState AIR = Blocks.AIR.defaultBlockState();
        private static final SectionSnapshot AIR_SECTION = new SectionSnapshot(null, true, false);

        static SectionSnapshot copy(PalettedContainer<BlockState> source) {
            return decoded(source.copy());
        }

        static SectionSnapshot decoded(PalettedContainerRO<BlockState> source) {
            // Only vanilla water is proven transparent independent of position.
            // Waterlogged/modded blocks must still run collision classification.
            return new SectionSnapshot(source, false,
                    !source.maybeHas(state -> !state.is(Blocks.WATER)
                            || !state.getFluidState().is(FluidTags.WATER)));
        }

        static SectionSnapshot air() {
            return AIR_SECTION;
        }

        BlockState get(int x, int y, int z) {
            return allAir ? AIR : states.get(x, y, z);
        }
    }
}

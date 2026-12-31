package org.rassvet.create_echo_radars.content.glass;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

public final class SonarGlassNetwork {
    public static final int MAX_BLOCKS = 4096;
    private static final Direction[] FACES = Direction.values();

    private SonarGlassNetwork() {}

    public static Component find(Level level, BlockPos start) {
        // Scratch belongs to this search. Only immutable positions escape into the component.
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        long[] adjacent = new long[FACES.length];
        var result = SonarGlassFloodFill.find(start.asLong(),
                packed -> SonarGlass.isGlass(level, cursor.set(packed)), packed -> {
                    for (int i = 0; i < FACES.length; i++) adjacent[i] = BlockPos.offset(packed, FACES[i]);
                    return adjacent;
                }, MAX_BLOCKS);
        if (result.nodes().isEmpty()) return new Component(Set.of(), false);
        var blocks = LinkedHashSet.<BlockPos>newLinkedHashSet(result.nodes().size());
        var nodes = result.nodes().iterator();
        while (nodes.hasNext()) blocks.add(BlockPos.of(nodes.nextLong()));
        return new Component(Collections.unmodifiableSet(blocks), result.overflow());
    }

    public record Component(Set<BlockPos> blocks, boolean overflow) {}
}

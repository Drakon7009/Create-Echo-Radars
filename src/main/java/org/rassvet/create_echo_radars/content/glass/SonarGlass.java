package org.rassvet.create_echo_radars.content.glass;

import com.simibubi.create.content.decoration.copycat.CopycatBlock;
import com.simibubi.create.content.decoration.copycat.CopycatBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.fml.ModList;
import org.jetbrains.annotations.Nullable;

/** Native panes and the installed, physically present parts of a Copycat. */
public interface SonarGlass {
    static boolean isGlass(BlockState state) {
        return state.getBlock() instanceof SonarGlass;
    }

    static boolean isCopycat(BlockState state) {
        return state.hasBlockEntity() && (state.getBlock() instanceof CopycatBlock
                || "copycats".equals(state.getBlock().builtInRegistryHolder().key().location().getNamespace()));
    }

    static boolean isGlass(Level level, BlockPos pos) {
        // A window touching the edge of a loaded chunk must not load its neighbour.
        return level.hasChunkAt(pos) && material(level, pos) != null;
    }

    static @Nullable BlockState material(BlockAndTintGetter view, BlockPos pos) {
        return find(view, pos, null);
    }

    /** Test for a particular metal, including a non-default slot of a mixed block. */
    static boolean hasMaterial(BlockAndTintGetter view, BlockPos pos, BlockState expected) {
        return isGlass(expected) && find(view, pos, expected) != null;
    }

    private static @Nullable BlockState find(BlockAndTintGetter view, BlockPos pos, @Nullable BlockState expected) {
        BlockState state = view.getBlockState(pos);
        if (isGlass(state)) return matches(state, expected) ? state : null;
        if (!isCopycat(state)) return null;
        BlockEntity entity = view.getBlockEntity(pos);
        if (entity instanceof CopycatBlockEntity create) {
            BlockState applied = create.getMaterial();
            return matches(applied, expected) ? applied : null;
        }
        if (entity == null || !ModList.get().isLoaded("copycats")) return null;
        return CopycatsMaterials.find(state, entity, expected);
    }

    static boolean matches(@Nullable BlockState material, @Nullable BlockState expected) {
        return material != null && isGlass(material)
                && (expected == null || material.getBlock() == expected.getBlock());
    }
}

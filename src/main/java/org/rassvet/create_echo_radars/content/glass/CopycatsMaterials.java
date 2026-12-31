package org.rassvet.create_echo_radars.content.glass;

import com.copycatsplus.copycats.foundation.copycat.ICopycatBlockEntity;
import com.copycatsplus.copycats.foundation.copycat.multistate.IMultiStateCopycatBlock;
import com.copycatsplus.copycats.foundation.copycat.multistate.IMultiStateCopycatBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/** Loaded only with Copycats+. Slot names and presence come from the block, not a list of IDs. */
final class CopycatsMaterials {
    private CopycatsMaterials() {}

    static @Nullable BlockState find(BlockState state, BlockEntity entity, @Nullable BlockState expected) {
        if (entity instanceof IMultiStateCopycatBlockEntity multi) {
            if (!(state.getBlock() instanceof IMultiStateCopycatBlock parts)) return null;
            var storage = multi.getMaterialItemStorage();
            if (storage == null) return null;
            for (String part : storage.getAllProperties()) {
                // Slots can retain their old item after one half or byte was removed.
                if (!parts.partExists(state, part)) continue;
                var entry = storage.getMaterialItem(part);
                if (entry != null && SonarGlass.matches(entry.material(), expected)) return entry.material();
            }
            return null;
        }
        if (entity instanceof ICopycatBlockEntity single) {
            var material = single.getMaterial();
            if (SonarGlass.matches(material, expected)) return material;
        }
        return null;
    }
}

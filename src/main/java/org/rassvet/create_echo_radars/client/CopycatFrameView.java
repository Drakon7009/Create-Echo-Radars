package org.rassvet.create_echo_radars.client;

import com.copycatsplus.copycats.foundation.copycat.ICopycatBlockEntity;
import com.copycatsplus.copycats.foundation.copycat.model.FilteredBlockAndTintGetter;
import com.copycatsplus.copycats.foundation.copycat.model.ScaledBlockAndTintGetter;
import com.copycatsplus.copycats.foundation.copycat.multistate.IMultiStateCopycatBlock;
import com.copycatsplus.copycats.foundation.copycat.multistate.IMultiStateCopycatBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.rassvet.create_echo_radars.content.glass.SonarGlass;

/** Resolve Copycats' virtual coordinates before comparing the two connected frame materials. */
final class CopycatFrameView {
    private CopycatFrameView() {}

    static BlockState physical(BlockAndTintGetter view, BlockPos pos) {
        for (int i = 0; i < 4; i++) {
            if (view instanceof ScaledBlockAndTintGetter scaled) {
                pos = scaled.getTruePos(pos);
                view = scaled.getWrapped();
            } else if (view instanceof FilteredBlockAndTintGetter filtered) {
                view = filtered.wrapped;
            } else break;
        }
        return view.getBlockState(pos);
    }

    static boolean matches(BlockAndTintGetter view, BlockPos pos, BlockState state, BlockState glass) {
        // Door model cores assemble the seam between halves themselves. Matching the
        // neighbouring fixed pane to that material would remove its stationary frame.
        if (state.getBlock() instanceof DoorBlock) return false;
        var entity = view.getBlockEntity(pos);
        if (entity instanceof IMultiStateCopycatBlockEntity multi
                && state.getBlock() instanceof IMultiStateCopycatBlock block) {
            var storage = multi.getMaterialItemStorage();
            if (storage == null) return false;
            if (view instanceof ScaledBlockAndTintGetter scaled) {
                String key = scaled.getPropertyForRender(state, pos);
                if (key == null || !block.partExists(state, key)) return false;
                var entry = storage.getMaterialItem(key);
                return entry != null && entry.enableCT() && SonarGlass.matches(entry.material(), glass);
            }
            for (String key : storage.getAllProperties()) {
                if (!block.partExists(state, key)) continue;
                var entry = storage.getMaterialItem(key);
                if (entry != null && entry.enableCT() && SonarGlass.matches(entry.material(), glass)) return true;
            }
            return false;
        }
        return entity instanceof ICopycatBlockEntity single && single.isCTEnabled()
                && SonarGlass.matches(single.getMaterial(), glass);
    }
}

package org.rassvet.create_echo_radars.compat.cbcmoreshells;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import org.rassvet.create_echo_radars.mixin.CannonFuzeAccessor;
import rbasamoyai.createbigcannons.index.CBCItems;
import rbasamoyai.createbigcannons.munitions.big_cannon.FuzedBigCannonProjectile;

/** Warnautics resolves ship-space mounts to world-space projectiles during the same call. */
public final class WarnauticsLaunch {
    private static final ThreadLocal<Mount> CURRENT = new ThreadLocal<>();
    private record Mount(ServerLevel level, BlockPos pos) {}

    private WarnauticsLaunch() {}

    public static boolean isSeaBomb(Entity entity) {
        var id = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
        return id != null && id.getNamespace().equals("cbc_more_content")
                && (id.getPath().equals("sea_bomb") || id.getPath().equals("large_sea_bomb"));
    }

    public static void fromMount(ServerLevel level, BlockPos pos, Runnable release) {
        Mount previous = CURRENT.get();
        CURRENT.set(new Mount(level, pos.immutable()));
        try {
            release.run();
        } finally {
            if (previous == null) CURRENT.remove();
            else CURRENT.set(previous);
        }
    }

    public static void onSpawn(ServerLevel level, FuzedBigCannonProjectile projectile) {
        Mount mount = CURRENT.get();
        if (mount == null || level != mount.level() || !projectile.isAddedToLevel()
                || !projectile.isAlive() || !isSeaBomb(projectile)
                || !((CannonFuzeAccessor) projectile).createEchoRadars$getFuze().is(CBCItems.IMPACT_FUZE.get())) return;
        // An explicitly aimed hopper is the opt-in. Never take from unrelated inventories.
        for (Direction side : Direction.values()) {
            if (side == Direction.DOWN) continue;
            BlockPos pos = mount.pos().relative(side);
            var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            if (chunk == null) continue;
            var state = chunk.getBlockState(pos);
            if (!state.is(Blocks.HOPPER) || state.getValue(HopperBlock.FACING) != side.getOpposite()
                    || !(chunk.getBlockEntity(pos) instanceof HopperBlockEntity hopper)) continue;
            for (int slot = 0; slot < hopper.getContainerSize(); slot++) {
                if (!CbcmsTorpedoGuidance.isBoundFuze(hopper.getItem(slot))) continue;
                projectile.setFuze(hopper.removeItem(slot, 1));
                hopper.setChanged();
                return;
            }
        }
    }
}

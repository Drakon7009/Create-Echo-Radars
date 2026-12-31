package org.rassvet.create_echo_radars.compat.cbcmoreshells;

import com.simibubi.create.foundation.block.IBE;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.event.BlockEntityTypeAddBlocksEvent;

import java.util.List;

/** Some CBCMS versions declare a fuzed block entity but omit its torpedoes from the valid block set. */
public final class CbcmsTorpedoBlocks {
    private CbcmsTorpedoBlocks() {}

    public static void register(BlockEntityTypeAddBlocksEvent event) {
        var type = BuiltInRegistries.BLOCK_ENTITY_TYPE.getOptional(
                ResourceLocation.fromNamespaceAndPath("cbcmoreshells", "fuzed_block")).orElse(null);
        if (type == null) return;
        for (String name : List.of("airdropped_torpedo", "airdropped_shrapnel_torpedo",
                "deepwater_shrapnel_torpedo", "sharpnel_torpedo", "long_range_shrapnel_torpedo", "cannon_torpedo")) {
            var id = ResourceLocation.fromNamespaceAndPath("cbcmoreshells", name);
            var block = BuiltInRegistries.BLOCK.getOptional(id).orElse(null);
            if (block instanceof IBE<?> be && be.getBlockEntityType() == type && !type.isValid(block.defaultBlockState())) {
                event.modify(type, block);
            }
        }
    }
}

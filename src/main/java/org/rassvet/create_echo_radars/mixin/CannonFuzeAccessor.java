package org.rassvet.create_echo_radars.mixin;

import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import rbasamoyai.createbigcannons.munitions.big_cannon.FuzedBigCannonProjectile;

@Mixin(value = FuzedBigCannonProjectile.class, remap = false)
public interface CannonFuzeAccessor {
    @Accessor("fuze")
    ItemStack createEchoRadars$getFuze();
}

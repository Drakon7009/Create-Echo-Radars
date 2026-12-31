package org.rassvet.create_echo_radars.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.item.ItemStack;
import org.rassvet.create_echo_radars.compat.cbcmoreshells.CbcmsTorpedoGuidance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/** Allow a bound radar fuze through the small torpedo's compatibility check only. */
@Pseudo
@Mixin(targets = "com.kototop_cmb.createtorpedotroubles.munition.small.torpedo.small_torpedo_projectile",
        remap = false)
public abstract class TroublesTorpedoMixin {
    @WrapOperation(method = "tick", require = 0, at = @At(value = "INVOKE",
            target = "Lcom/kototop_cmb/createtorpedotroubles/munition/GuidedFuzeHandler;isGuidedFuze(Lnet/minecraft/world/item/ItemStack;)Z"))
    private boolean createEchoRadars$allowBoundFuze(ItemStack fuze, Operation<Boolean> original) {
        return original.call(fuze) && !CbcmsTorpedoGuidance.isBoundFuze(fuze);
    }
}

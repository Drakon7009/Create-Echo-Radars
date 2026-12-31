package org.rassvet.create_echo_radars.mixin;

import com.happysg.radar.item.GuidedFuzeItem;
import net.minecraft.world.item.ItemStack;
import org.rassvet.create_echo_radars.compat.cbcmoreshells.CbcmsTorpedoGuidance;
import org.rassvet.create_echo_radars.compat.cbcmoreshells.WarnauticsLaunch;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import rbasamoyai.createbigcannons.munitions.AbstractCannonProjectile;

@Mixin(value = GuidedFuzeItem.class, remap = false)
public abstract class GuidedFuzeTorpedoMixin {
    @Inject(method = "onProjectileTick", at = @At("HEAD"), cancellable = true)
    private void createEchoRadars$guideTorpedo(ItemStack fuze,
                                               AbstractCannonProjectile projectile,
                                               CallbackInfoReturnable<Boolean> cir) {
        if (!CbcmsTorpedoGuidance.isSupportedTorpedo(projectile)) return;
        // Sea bombs drive their own swimming motion outside CBC's normal fuze callback.
        if (!WarnauticsLaunch.isSeaBomb(projectile)) CbcmsTorpedoGuidance.guide(fuze, projectile);
        // Skip the ballistic apex gate only for torpedoes. Impact handling remains native.
        cir.setReturnValue(false);
    }
}

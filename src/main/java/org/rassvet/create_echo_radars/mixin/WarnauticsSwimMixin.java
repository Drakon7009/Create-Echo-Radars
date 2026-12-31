package org.rassvet.create_echo_radars.mixin;

import com.happysg.radar.item.GuidedFuzeItem;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.Vec3;
import org.rassvet.create_echo_radars.compat.cbcmoreshells.CbcmsTorpedoGuidance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import rbasamoyai.createbigcannons.munitions.big_cannon.FuzedBigCannonProjectile;

@Pseudo
@Mixin(targets = "com.cbc_more_content.munitions.SeaBombProjectile", remap = false)
public abstract class WarnauticsSwimMixin {
    @Shadow private Vec3 swimHeading;

    // The host saves X/Z only and flattens them on load. Preserve the vertical
    // component of a guided dive across saves without changing normal sea bombs.
    @Inject(method = "addAdditionalSaveData", at = @At("TAIL"), require = 0)
    private void createEchoRadars$savePitch(CompoundTag tag, CallbackInfo ci) {
        if (swimHeading.y != 0 && ((CannonFuzeAccessor) this).createEchoRadars$getFuze().getItem() instanceof GuidedFuzeItem)
            tag.putDouble("createEchoRadarsSwimY", swimHeading.y);
    }

    @Inject(method = "readAdditionalSaveData", at = @At("TAIL"), require = 0)
    private void createEchoRadars$loadPitch(CompoundTag tag, CallbackInfo ci) {
        if (!tag.contains("createEchoRadarsSwimY")
                || !(((CannonFuzeAccessor) this).createEchoRadars$getFuze().getItem() instanceof GuidedFuzeItem)) return;
        double y = tag.getDouble("createEchoRadarsSwimY");
        if (!Double.isFinite(y) || Math.abs(y) >= 1) return;
        double horizontal = Math.sqrt(1 - y * y);
        swimHeading = new Vec3(swimHeading.x * horizontal, y, swimHeading.z * horizontal);
    }

    // This field is read after the native client, sinking and water-contact checks.
    @Inject(method = "tickSwim", require = 0, at = @At(value = "FIELD", ordinal = 0,
            target = "Lcom/cbc_more_content/munitions/SeaBombProjectile;swimHeading:Lnet/minecraft/world/phys/Vec3;"))
    private void createEchoRadars$steer(CallbackInfo ci) {
        var projectile = (FuzedBigCannonProjectile) (Object) this;
        var fuze = ((CannonFuzeAccessor) projectile).createEchoRadars$getFuze();
        if (!(fuze.getItem() instanceof GuidedFuzeItem)) return;
        Vec3 before = projectile.getDeltaMovement();
        CbcmsTorpedoGuidance.guideInWater(fuze, projectile);
        Vec3 after = projectile.getDeltaMovement();
        if (!after.equals(before) && after.lengthSqr() > 1.0e-8) swimHeading = after.normalize();
    }
}

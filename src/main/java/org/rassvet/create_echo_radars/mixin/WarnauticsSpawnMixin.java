package org.rassvet.create_echo_radars.mixin;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.rassvet.create_echo_radars.compat.cbcmoreshells.WarnauticsLaunch;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import rbasamoyai.createbigcannons.munitions.big_cannon.FuzedBigCannonProjectile;

@Pseudo
@Mixin(targets = "com.cbc_more_content.util.DropBombUtil", remap = false)
public abstract class WarnauticsSpawnMixin {
    @Inject(method = "configureAndAdd", at = @At("RETURN"), require = 0)
    private static void createEchoRadars$fitFuze(ServerLevel level, FuzedBigCannonProjectile projectile,
                                                  Vec3 pos, Vec3 velocity, Vec3 orientation,
                                                  Entity owner, CallbackInfo ci) {
        WarnauticsLaunch.onSpawn(level, projectile);
    }
}

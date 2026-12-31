package org.rassvet.create_echo_radars.mixin;

import org.rassvet.create_echo_radars.client.IrisNativeWaterFog;
import org.rassvet.create_echo_radars.compat.IrisFogAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "net.irisshaders.iris.gl.program.Program", remap = false)
public abstract class IrisWaterFogProgramMixin {
    @Unique private int createEchoRadars$programId;

    @Inject(method = "use()V", at = @At("RETURN"), require = 0, remap = false)
    private void createEchoRadars$waterUniforms(CallbackInfo ci) {
        if (!IrisFogAccess.enabled()) return;
        if (createEchoRadars$programId == 0) createEchoRadars$programId = IrisFogAccess.programId(this);
        if (createEchoRadars$programId > 0) IrisNativeWaterFog.bind(createEchoRadars$programId);
    }

    @Inject(method = "destroyInternal()V", at = @At("HEAD"), require = 0, remap = false)
    private void createEchoRadars$forgetWaterUniforms(CallbackInfo ci) {
        if (createEchoRadars$programId > 0) IrisNativeWaterFog.forget(createEchoRadars$programId);
        createEchoRadars$programId = 0;
    }
}

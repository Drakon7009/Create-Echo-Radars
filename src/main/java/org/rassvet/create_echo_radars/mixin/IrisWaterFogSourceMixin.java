package org.rassvet.create_echo_radars.mixin;

import org.rassvet.create_echo_radars.client.IrisNativeWaterFog;
import org.rassvet.create_echo_radars.compat.IrisFogAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.util.Optional;

@Pseudo
@Mixin(targets = "net.irisshaders.iris.shaderpack.programs.ProgramSource", remap = false)
public abstract class IrisWaterFogSourceMixin {
    @Unique private String createEchoRadars$sourceName;

    @Inject(method = "getFragmentSource()Ljava/util/Optional;", at = @At("RETURN"),
            cancellable = true, require = 0, remap = false)
    private void createEchoRadars$nativeWater(CallbackInfoReturnable<Optional<String>> ci) {
        if (!IrisFogAccess.enabled()) return;
        Optional<?> fragment = ci.getReturnValue();
        if (fragment == null || !(fragment.orElse(null) instanceof String source)) return;
        if (createEchoRadars$sourceName == null) createEchoRadars$sourceName = IrisFogAccess.sourceName(this);
        if (!createEchoRadars$sourceName.startsWith("composite")) return;
        String patched = IrisNativeWaterFog.patch(createEchoRadars$sourceName, source);
        if (patched != source) ci.setReturnValue(Optional.of(patched));
    }
}

package org.rassvet.create_echo_radars.mixin;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.rassvet.create_echo_radars.client.SonarGlassOverlay;
import org.rassvet.create_echo_radars.content.glass.SonarGlass;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Invalidate only windows touching the edited block, including same-state material updates. */
@Mixin(ClientLevel.class)
public abstract class CopycatGlassUpdateMixin {
    @Inject(method = "sendBlockUpdated", at = @At("TAIL"))
    private void createEchoRadars$materialChanged(BlockPos pos, BlockState before, BlockState after,
                                                  int flags, CallbackInfo callback) {
        if (SonarGlass.isCopycat(before) || SonarGlass.isCopycat(after)) {
            SonarGlassOverlay.copycatChanged((ClientLevel) (Object) this, pos);
        }
    }

    @Inject(method = "setBlocksDirty", at = @At("TAIL"))
    private void createEchoRadars$shapeChanged(BlockPos pos, BlockState before, BlockState after,
                                               CallbackInfo callback) {
        if (before != after && (SonarGlass.isCopycat(before) || SonarGlass.isCopycat(after))) {
            SonarGlassOverlay.copycatChanged((ClientLevel) (Object) this, pos);
        }
    }
}

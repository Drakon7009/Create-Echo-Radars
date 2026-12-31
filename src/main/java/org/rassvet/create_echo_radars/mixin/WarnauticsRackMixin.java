package org.rassvet.create_echo_radars.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import org.rassvet.create_echo_radars.compat.cbcmoreshells.WarnauticsLaunch;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets = "com.cbc_more_content.block.DropBombBlock", remap = false)
public abstract class WarnauticsRackMixin {
    @WrapMethod(method = "ejectOne", require = 0)
    private void createEchoRadars$release(ServerLevel level, BlockPos pos, BlockState state,
                                          Operation<Void> original) {
        WarnauticsLaunch.fromMount(level, pos, () -> original.call(level, pos, state));
    }
}

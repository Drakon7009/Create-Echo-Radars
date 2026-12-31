package org.rassvet.create_echo_radars.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import org.rassvet.create_echo_radars.client.SonarGlassOverlay;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Keeps distant terrain available to the sonar depth pass without changing the
 * fog rendered by Deep Seas.
 *
 * <p>Sodium normally limits its visible-section search to the end of fully
 * opaque fog. That is a useful optimization for the normal world render, but it
 * also removes the terrain from the depth buffer used by sonar glass. While a
 * sonar display is active, use Sodium's normal chunk render distance instead.
 * The fog uniforms themselves remain untouched, so Deep Seas still hides the
 * regular world at its configured distance.</p>
 */
@Pseudo
@Mixin(
        targets = "net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager",
        remap = false
)
public abstract class SodiumSonarFogOcclusionMixin {
    // Let Sodium compute its own uncapped distance. The settings class was
    // renamed between 0.6 and 0.8. No field on the target class is required.
    @ModifyExpressionValue(
            method = "getSearchDistance()F",
            at = {
                    @At(value = "FIELD", target = "Lnet/caffeinemc/mods/sodium/client/gui/SodiumGameOptions$PerformanceSettings;useFogOcclusion:Z"),
                    @At(value = "FIELD", target = "Lnet/caffeinemc/mods/sodium/client/gui/SodiumOptions$PerformanceSettings;useFogOcclusion:Z")
            },
            remap = false,
            require = 0
    )
    private boolean createEchoRadars$keepDistantTerrainForSonar(boolean useFogOcclusion) {
        return useFogOcclusion && !SonarGlassOverlay.hasActiveDisplay();
    }
}

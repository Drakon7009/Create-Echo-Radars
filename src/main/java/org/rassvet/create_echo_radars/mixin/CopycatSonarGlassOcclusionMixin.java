package org.rassvet.create_echo_radars.mixin;

import com.google.common.collect.MapMaker;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.copycatsplus.copycats.foundation.copycat.model.assembly.neoforge.CopycatRenderContextNeoForge;
import com.copycatsplus.copycats.foundation.copycat.model.neoforge.CopycatModelNeoForge;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.rassvet.create_echo_radars.CreateEchoRadars;
import org.rassvet.create_echo_radars.content.glass.SonarGlass;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import java.util.concurrent.ConcurrentMap;

/**
 * Copycats normally removes every quad on a face hidden by an adjacent block.
 * Sonar glass needs more precise handling because its model contains two
 * independent layers: the connected frame and the translucent spot filter.
 */
@Pseudo
@Mixin(targets =
        "com.copycatsplus.copycats.foundation.copycat.model.neoforge.CopycatModelNeoForge",
        remap = false)
public abstract class CopycatSonarGlassOcclusionMixin {
    @Unique
    private static final ResourceLocation SONAR_GLASS_FILTER =
            ResourceLocation.fromNamespaceAndPath(
                    CreateEchoRadars.MOD_ID, "block/sonar_glass_filter");
    // OcclusionData belongs to one model build. Keep its identity weakly and
    // store the six faces as a bit mask so chunk builders can read concurrently.
    @Unique
    private static final ConcurrentMap<CopycatModelNeoForge.OcclusionData, Integer> FILTER_ONLY_FACES =
            new MapMaker().weakKeys().makeMap();

    @WrapOperation(
            require = 0,
            method = "gatherOcclusionData(Lnet/minecraft/world/level/BlockAndTintGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/state/BlockState;Lcom/copycatsplus/copycats/foundation/copycat/model/neoforge/CopycatModelNeoForge$OcclusionData;Lcom/copycatsplus/copycats/foundation/copycat/ICopycatBlock;)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/block/state/BlockState;hidesNeighborFace(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/Direction;)Z"))
    private boolean createEchoRadars$markNativeGlassOcclusion(
            BlockState neighbourState,
            BlockGetter world,
            BlockPos neighbourPos,
            BlockState material,
            Direction oppositeFace,
            Operation<Boolean> original,
            @Local(argsOnly = true)
            CopycatModelNeoForge.OcclusionData occlusionData) {
        boolean hidden = original.call(neighbourState, world, neighbourPos,
                material, oppositeFace);
        if (hidden && SonarGlass.isGlass(neighbourState)
                && neighbourState.getBlock() == material.getBlock()) {
            int mask = 1 << oppositeFace.getOpposite().get3DDataValue();
            FILTER_ONLY_FACES.merge(occlusionData, mask, (existing, added) -> existing | added);
        }
        return hidden;
    }

    @WrapOperation(
            require = 0,
            method = "getQuads(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/util/RandomSource;Lnet/neoforged/neoforge/client/model/data/ModelData;Lnet/minecraft/client/renderer/RenderType;)Ljava/util/List;",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/copycatsplus/copycats/foundation/copycat/model/neoforge/CopycatModelNeoForge$OcclusionData;isOccluded(Lnet/minecraft/core/Direction;)Z"))
    private boolean createEchoRadars$hideOnlyCoveredFilter(
            CopycatModelNeoForge.OcclusionData occlusionData,
            Direction face,
            Operation<Boolean> original,
            // The first BlockState is the Copycat itself, the next is its material.
            @Local(ordinal = 1) BlockState material,
            @Local CopycatRenderContextNeoForge.CopycatBakedQuad croppedQuad) {
        boolean occluded = original.call(occlusionData, face);
        if (!occluded || material == null || !SonarGlass.isGlass(material)
                || !isFilterOnlyFace(occlusionData, face)) return occluded;

        /*
         * Keep the copper/iron frame visible through the adjacent full glass.
         * Only the white spot/filter texture belongs to the internal surface
         * and must disappear where that surface is physically covered.
         */
        BakedQuad quad = croppedQuad;
        return SONAR_GLASS_FILTER.equals(
                quad.getSprite().contents().name());
    }

    @Unique
    private static boolean isFilterOnlyFace(
            CopycatModelNeoForge.OcclusionData occlusionData,
            Direction face) {
        if (face == null) return false;
        Integer mask = FILTER_ONLY_FACES.get(occlusionData);
        return mask != null && (mask & (1 << face.get3DDataValue())) != 0;
    }
}

package org.rassvet.create_echo_radars.client;

import com.copycatsplus.copycats.CCCopycatPartialModels;
import com.copycatsplus.copycats.content.copycat.sliding_door.CopycatSlidingDoorBlockEntity;
import com.copycatsplus.copycats.foundation.copycat.model.kinetic.WrappedRenderWorld;
import com.copycatsplus.copycats.utility.neoforge.ModelDataUtils;
import com.simibubi.create.content.decoration.slidingDoor.SlidingDoorBlock;
import net.createmod.catnip.math.AngleHelper;
import net.createmod.ponder.render.VirtualRenderHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.rassvet.create_echo_radars.CreateEchoRadars;
import org.rassvet.create_echo_radars.content.glass.SonarGlass;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Match the moving leaves of CopycatSlidingDoorRenderer, including the fully open pose. */
public final class DoorGlassGeometry {
    private static final Set<Class<?>> WARNED = ConcurrentHashMap.newKeySet();

    private DoorGlassGeometry() {}

    public static boolean supports(BlockState state) {
        // VISIBLE controls the chunk mesh. OPEN already becomes false at the start of closing.
        // The small BER/chunk overlap after closing must not submit the glass a second time.
        return state.getBlock() instanceof SlidingDoorBlock && !state.getValue(SlidingDoorBlock.VISIBLE)
                && "copycats".equals(state.getBlock().builtInRegistryHolder().key().location().getNamespace());
    }

    public static List<Part> collectParts(BlockAndTintGetter view, BlockPos pos, BlockState state) {
        if (!supports(state) || !ModList.get().isLoaded("copycats")) return List.of();
        try {
            return Loaded.collect(view, pos, state);
        } catch (RuntimeException | LinkageError error) {
            if (WARNED.add(state.getBlock().getClass())) {
                CreateEchoRadars.LOGGER.warn("Could not read moving sonar glass on {} at {}", state, pos, error);
            }
            return List.of();
        }
    }

    public enum Leaf { SLIDING, HINGED, FREE }

    public record Part(Leaf leaf, List<Vec3[]> faces) implements KineticGlassGeometry.Mesh {
        @Nullable
        Matrix4f transform(@Nullable BlockEntity entity, BlockPos pos, BlockPos base, float partialTick) {
            if (entity == null || !supports(entity.getBlockState())) return null;
            var state = entity.getBlockState();
            float progress = Loaded.progress(entity, partialTick);
            if (!Float.isFinite(progress)) return null;
            var matrix = new Matrix4f().translation(pos.getX() - base.getX(), pos.getY() - base.getY(),
                    pos.getZ() - base.getZ());
            return animate(matrix, leaf, state.getValue(DoorBlock.FACING),
                    state.getValue(DoorBlock.HINGE) == DoorHingeSide.RIGHT, progress);
        }
    }

    static Matrix4f animate(Matrix4f matrix, Leaf leaf, Direction facing, boolean right, float progress) {
        float forward = Mth.clamp(progress * 10, 0, 1) / 32f;
        matrix.translate(facing.getStepX() * forward, 0, facing.getStepZ() * forward);
        if (leaf == Leaf.SLIDING) {
            Direction slide = right ? facing.getClockWise() : facing.getCounterClockWise();
            float distance = progress * progress * 13f / 16f;
            return matrix.translate(slide.getStepX() * distance, 0, slide.getStepZ() * distance);
        }
        // The partial folding models are authored in one common direction. Apply
        // their base rotation before the hinge and the second leaf's local pivot.
        float hinge = right ? -1 : 1;
        matrix.translate(0, -1f / 512f, 0)
                .translate(.5f, .5f, .5f)
                .rotateY(Mth.DEG_TO_RAD * AngleHelper.horizontalAngle(facing.getClockWise()))
                .translate(-.5f, -.5f, -.5f);
        if (right) matrix.translate(0, 0, 1);
        matrix.rotateY(Mth.DEG_TO_RAD * (91f * hinge * progress * progress));
        if (leaf == Leaf.FREE) {
            matrix.translate(0, 0, hinge / 2)
                    .rotateY(Mth.DEG_TO_RAD * (-181f * hinge * progress * progress));
        }
        if (right) matrix.translate(0, 0, -.5f);
        return matrix;
    }

    // The outer class can be loaded on clients which only have Create installed.
    private static final class Loaded {
        static float progress(BlockEntity entity, float partialTick) {
            if (!(entity instanceof CopycatSlidingDoorBlockEntity door)
                    || !door.shouldRenderSpecial(door.getBlockState())) return Float.NaN;
            return door.animation().getValue(partialTick);
        }

        static List<Part> collect(BlockAndTintGetter view, BlockPos pos, BlockState state) {
            if (!(view.getBlockEntity(pos) instanceof CopycatSlidingDoorBlockEntity door)
                    || door.getLevel() == null || !SonarGlass.matches(door.getMaterial(), null)) return List.of();
            BlockAndTintGetter world = new WrappedRenderWorld(door);
            var input = ModelDataUtils.mergeData(door.getModelData(), VirtualRenderHelper.VIRTUAL_DATA).build();
            List<Part> result = new ArrayList<>(2);
            if (((SlidingDoorBlock) state.getBlock()).isFoldingDoor()) {
                boolean right = state.getValue(DoorBlock.HINGE) == DoorHingeSide.RIGHT;
                var leftModel = CCCopycatPartialModels.FOLDING_DOOR_LEFT;
                var rightModel = CCCopycatPartialModels.FOLDING_DOOR_RIGHT;
                append(result, Leaf.HINGED, right ? rightModel : leftModel, world, pos, state, input);
                append(result, Leaf.FREE, right ? leftModel : rightModel, world, pos, state, input);
            } else {
                append(result, Leaf.SLIDING, CCCopycatPartialModels.SLIDING_DOOR, world, pos, state, input);
            }
            return List.copyOf(result);
        }

        private static void append(List<Part> parts, Leaf leaf, CCCopycatPartialModels model,
                                   BlockAndTintGetter world, BlockPos pos, BlockState state, ModelData input) {
            var faces = KineticGlassGeometry.Loaded.partialFaces(model, world, pos, state, input);
            if (!faces.isEmpty()) parts.add(new Part(leaf, faces));
        }
    }
}

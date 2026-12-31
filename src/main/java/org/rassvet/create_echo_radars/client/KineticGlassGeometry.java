package org.rassvet.create_echo_radars.client;

import com.copycatsplus.copycats.CCCopycatPartialModels;
import com.copycatsplus.copycats.foundation.copycat.ICopycatBlockEntity;
import com.copycatsplus.copycats.foundation.copycat.model.kinetic.WrappedRenderWorld;
import com.copycatsplus.copycats.foundation.copycat.multistate.IMultiStateCopycatBlockEntity;
import com.copycatsplus.copycats.utility.neoforge.ModelDataUtils;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.content.kinetics.base.KineticBlockEntityRenderer;
import com.simibubi.create.content.kinetics.simpleRelays.BracketedKineticBlockEntityRenderer;
import com.simibubi.create.content.kinetics.simpleRelays.SimpleKineticBlockEntity;
import net.createmod.ponder.render.VirtualRenderHelper;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.rassvet.create_echo_radars.CreateEchoRadars;
import org.rassvet.create_echo_radars.content.glass.SonarGlass;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Block-local filter faces from the same partial models used by Copycats+ BER and Flywheel. */
public final class KineticGlassGeometry {
    private static final ResourceLocation FILTER = ResourceLocation.fromNamespaceAndPath(
            CreateEchoRadars.MOD_ID, "block/sonar_glass_filter");
    private static final Set<Class<?>> WARNED = ConcurrentHashMap.newKeySet();

    private KineticGlassGeometry() {}

    public static boolean supports(BlockState state) {
        var id = state.getBlock().builtInRegistryHolder().key().location();
        return "copycats".equals(id.getNamespace()) && switch (id.getPath()) {
            case "copycat_shaft", "copycat_cogwheel", "copycat_large_cogwheel" -> true;
            default -> false;
        };
    }

    /** Unrotated geometry, suitable for inspection and cached block-local meshes. */
    public static List<Vec3[]> collect(BlockAndTintGetter view, BlockPos pos, BlockState state) {
        List<Part> parts = collectParts(view, pos, state);
        if (parts.isEmpty()) return List.of();
        if (parts.size() == 1) return parts.getFirst().faces();
        List<Vec3[]> result = new ArrayList<>();
        for (Part part : parts) result.addAll(part.faces());
        return result;
    }

    /** Cache the result until the state, material or resource pack changes. */
    public static List<Part> collectParts(BlockAndTintGetter view, BlockPos pos, BlockState state) {
        if (!supports(state) || !ModList.get().isLoaded("copycats")) return List.of();
        try {
            return Loaded.collect(view, pos, state);
        } catch (RuntimeException | LinkageError error) {
            if (WARNED.add(state.getBlock().getClass())) {
                CreateEchoRadars.LOGGER.warn("Could not read kinetic sonar glass on {} at {}", state, pos, error);
            }
            return List.of();
        }
    }

    interface Mesh {
        List<Vec3[]> faces();
    }

    public record Part(boolean largeCogShaft, List<Vec3[]> faces) implements Mesh {
        /** Radians about the positive block axis through (0.5, 0.5, 0.5), before the ship transform. */
        public float angle(KineticBlockEntity entity) {
            var axis = entity.getBlockState().getValue(BlockStateProperties.AXIS);
            // CopycatCogWheelVisual calls RotatingInstance.setup for both parts.
            // Only the fallback block entity renderer offsets the large cog's shaft separately.
            if (largeCogShaft && entity instanceof SimpleKineticBlockEntity simple
                    && !Flywheel.enabled(entity.getLevel())) {
                return BracketedKineticBlockEntityRenderer.getAngleForLargeCogShaft(simple, axis);
            }
            return KineticBlockEntityRenderer.getAngleForBe(entity, entity.getBlockPos(), axis);
        }
    }

    // Flywheel is bundled at runtime by Create. Its API need not be a direct compile dependency.
    private static final class Flywheel {
        private static final MethodHandle SUPPORTS = lookup();

        private static MethodHandle lookup() {
            try {
                return MethodHandles.publicLookup().findStatic(Class.forName(
                        "dev.engine_room.flywheel.api.visualization.VisualizationManager"),
                        "supportsVisualization", MethodType.methodType(boolean.class, LevelAccessor.class));
            } catch (ReflectiveOperationException | LinkageError ignored) {
                return null;
            }
        }

        static boolean enabled(LevelAccessor level) {
            if (SUPPORTS == null || level == null) return false;
            try {
                return (boolean) SUPPORTS.invokeExact(level);
            } catch (RuntimeException | LinkageError ignored) {
                return false;
            } catch (Throwable failure) {
                if (failure instanceof Error error) throw error;
                return false;
            }
        }
    }

    // Keep references to optional Copycats+ classes out of the outer class's method descriptors.
    static final class Loaded {
        static List<Part> collect(BlockAndTintGetter view, BlockPos pos, BlockState state) {
            var entity = view.getBlockEntity(pos);
            if (!(entity instanceof ICopycatBlockEntity copycat) || entity.getLevel() == null) return List.of();
            List<Part> result = new ArrayList<>(2);
            BlockAndTintGetter world = new WrappedRenderWorld(copycat);
            ModelData input = ModelDataUtils.mergeData(entity.getModelData(), VirtualRenderHelper.VIRTUAL_DATA).build();
            if (copycat instanceof IMultiStateCopycatBlockEntity multi) {
                var storage = multi.getMaterialItemStorage();
                if (storage == null) return List.of();
                boolean large = state.getBlock().builtInRegistryHolder().key().location()
                        .getPath().equals("copycat_large_cogwheel");
                var cog = storage.getMaterialItem("cogwheel");
                if (cog != null && SonarGlass.matches(cog.material(), null)) {
                    append(result, large ? CCCopycatPartialModels.LARGE_COGWHEEL : CCCopycatPartialModels.COGWHEEL,
                            false, world, pos, state, input);
                }
                var shaft = storage.getMaterialItem("shaft");
                if (shaft != null && SonarGlass.matches(shaft.material(), null)) {
                    append(result, CCCopycatPartialModels.SHAFT, large, world, pos, state, input);
                }
            } else if (SonarGlass.matches(copycat.getMaterial(), null)) {
                append(result, CCCopycatPartialModels.SHAFT, false, world, pos, state, input);
            }
            return List.copyOf(result);
        }

        private static void append(List<Part> result, CCCopycatPartialModels partial, boolean largeCogShaft,
                                   BlockAndTintGetter world, BlockPos pos, BlockState state, ModelData input) {
            var faces = partialFaces(partial, world, pos, state, input);
            if (!faces.isEmpty()) result.add(new Part(largeCogShaft, faces));
        }

        static List<Vec3[]> partialFaces(CCCopycatPartialModels partial, BlockAndTintGetter world,
                                         BlockPos pos, BlockState state, ModelData input) {
            var model = partial.getModel();
            // Match KineticCopycatRendererImpl.prepareModelData, including both virtual flags.
            var output = ModelData.builder();
            ModelDataUtils.copyModelData(model.getModelData(world, pos, state, input), output);
            ModelData data = output.with(VirtualRenderHelper.VIRTUAL_PROPERTY, true).build();
            long seed = state.getSeed(pos);
            RandomSource random = RandomSource.create(seed);
            List<Vec3[]> faces = new ArrayList<>();
            for (int i = -1; i < 6; i++) {
                Direction face = i < 0 ? null : Direction.from3DDataValue(i);
                random.setSeed(seed);
                // The kinetic renderer tessellates with no chunk-layer restriction.
                for (BakedQuad quad : model.getQuads(state, face, random, data, null)) {
                    if (!FILTER.equals(quad.getSprite().contents().name())) continue;
                    Vec3[] corners = CopycatGlassGeometry.decode(quad.getVertices());
                    if (corners != null) faces.add(corners);
                }
            }
            return List.copyOf(faces);
        }
    }
}

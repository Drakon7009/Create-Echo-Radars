package org.rassvet.create_echo_radars.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.rassvet.create_echo_radars.CreateEchoRadars;
import org.rassvet.create_echo_radars.content.glass.SonarGlass;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Build a window from the actual cropped filter faces, including independent material slots. */
public final class CopycatGlassGeometry {
    private static final ResourceLocation FILTER = ResourceLocation.fromNamespaceAndPath(
            CreateEchoRadars.MOD_ID, "block/sonar_glass_filter");
    private static final Set<Class<?>> WARNED = ConcurrentHashMap.newKeySet();

    private CopycatGlassGeometry() {}

    public static List<Vec3[]> collect(BlockAndTintGetter view, BlockPos pos, BlockState state) {
        if (!SonarGlass.isCopycat(state) || SonarGlass.material(view, pos) == null) return List.of();
        if (KineticGlassGeometry.supports(state)) return KineticGlassGeometry.collect(view, pos, state);
        var entity = view.getBlockEntity(pos);
        if (entity == null) return List.of();
        var result = new ArrayList<Vec3[]>();
        try {
            var model = Minecraft.getInstance().getBlockRenderer().getBlockModel(state);
            ModelData data = model.getModelData(view, pos, state, entity.getModelData());
            long seed = state.getSeed(pos);
            RandomSource random = RandomSource.create(seed);
            // The unculled list carries sloping and inset quads. Face buckets carry flush panes.
            for (int pass = 0; pass < 2 && result.isEmpty(); pass++) {
                RenderType layer = pass == 0 ? RenderType.translucent() : null;
                for (int i = -1; i < 6; i++) {
                    Direction face = i < 0 ? null : Direction.from3DDataValue(i);
                    random.setSeed(seed);
                    for (BakedQuad quad : model.getQuads(state, face, random, data, layer)) {
                        if (!FILTER.equals(quad.getSprite().contents().name())) continue;
                        Vec3[] corners = decode(quad.getVertices());
                        if (corners != null) result.add(corners);
                    }
                }
            }
        } catch (RuntimeException | LinkageError error) {
            if (WARNED.add(state.getBlock().getClass())) {
                CreateEchoRadars.LOGGER.warn("Could not read the sonar filter on {} at {}", state, pos, error);
            }
            result.clear();
        }
        return result;
    }

    /** NeoForge stores four packed vertices, with position at the start of each vertex. */
    static Vec3[] decode(int[] vertices) {
        if (vertices.length < 12 || vertices.length % 4 != 0) return null;
        int stride = vertices.length / 4;
        Vec3[] corners = new Vec3[4];
        for (int i = 0; i < 4; i++) {
            int offset = i * stride;
            float x = Float.intBitsToFloat(vertices[offset]);
            float y = Float.intBitsToFloat(vertices[offset + 1]);
            float z = Float.intBitsToFloat(vertices[offset + 2]);
            if (!Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(z)) return null;
            corners[i] = new Vec3(x, y, z);
        }
        // Triangular wedges have one repeated vertex. Only reject faces with zero total area.
        Vec3 diagonal = corners[2].subtract(corners[0]);
        if (diagonal.cross(corners[3].subtract(corners[1])).lengthSqr() < 1e-14) return null;
        return corners;
    }
}

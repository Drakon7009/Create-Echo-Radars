package org.rassvet.create_echo_radars.client;

import com.happysg.radar.api.physics.RadarPhysics;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.fml.ModList;
import org.joml.Matrix4f;
import org.rassvet.create_echo_radars.CreateEchoRadars;
import org.rassvet.create_echo_radars.content.glass.SonarGlass;
import org.rassvet.create_echo_radars.content.glass.SonarGlassAnimation;
import org.rassvet.create_echo_radars.content.glass.SonarGlassBlockEntity;
import org.rassvet.create_echo_radars.content.glass.SonarGlassNetwork;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Depth-based sonar-glass rendering.
 *
 * <p>The terrain grid is generated entirely by a fragment shader from a copy
 * of Minecraft's world depth. Java only keeps a small, static aperture VBO for
 * each connected window and updates its world/Sable transform.</p>
 */
public final class SonarGlassOverlay {
    private static final boolean SODIUM_LOADED =
            ModList.get().isLoaded("sodium");
    private static final Map<Long, SonarGlassBlockEntity> ENDPOINTS = new HashMap<>();
    private static final Map<Long, Long> PULSES = new HashMap<>();
    private static final Map<Long, MaskLayout> MASK_LAYOUTS = new HashMap<>();
    private static final Map<Long, DepthAperture> DEPTH_APERTURES = new HashMap<>();

    private static Matrix4f viewProjection;
    private static Matrix4f projectionMatrix;
    private static Matrix4f modelViewMatrix;
    private static Vec3 cameraPosition = Vec3.ZERO;
    private static float framePartialTick;
    private static long geometryGeneration;
    private static boolean sodiumOpaqueDepthCaptured;
    private static boolean sodiumWorldCutoutDepthCaptured;
    private static boolean sodiumOpaqueCaptureLogged;
    private static boolean sodiumWorldCutoutCaptureLogged;
    private static boolean irisPostRenderLogged;
    private static String fallbackNotifiedReason;

    private SonarGlassOverlay() {
    }

    public static void track(SonarGlassBlockEntity blockEntity) {
        if (!RenderSystem.isOnRenderThread()) {
            RenderSystem.recordRenderCall(() -> {
                var level = Minecraft.getInstance().level;
                if (level != null && level == blockEntity.getLevel() && !blockEntity.isRemoved()
                        && level.hasChunkAt(blockEntity.getBlockPos())
                        && level.getBlockEntity(blockEntity.getBlockPos()) == blockEntity) track(blockEntity);
            });
            return;
        }
        if (blockEntity.isRemoved() || blockEntity.getLevel() == null
                || blockEntity.getLevel() != Minecraft.getInstance().level) return;
        long key = blockEntity.getBlockPos().asLong();
        SonarGlassBlockEntity previous = ENDPOINTS.put(key, blockEntity);
        if (previous == blockEntity) return;
        if (previous != null) discardEndpoint(key);
        invalidate();
    }

    public static void untrack(SonarGlassBlockEntity blockEntity) {
        if (!RenderSystem.isOnRenderThread()) {
            RenderSystem.recordRenderCall(() -> untrack(blockEntity));
            return;
        }
        long key = blockEntity.getBlockPos().asLong();
        // A delayed setRemoved from a replaced pane must not drop its successor's mesh.
        if (!ENDPOINTS.remove(key, blockEntity)) return;
        discardEndpoint(key);
        invalidate();
    }

    private static void discardEndpoint(long key) {
        PULSES.remove(key);
        MASK_LAYOUTS.remove(key);
        closeDepthAperture(DEPTH_APERTURES.remove(key));
    }

    public static void clearLevel(boolean logout) {
        RenderSystem.assertOnRenderThread();
        ENDPOINTS.clear();
        PULSES.clear();
        MASK_LAYOUTS.clear();
        DEPTH_APERTURES.values().forEach(SonarGlassOverlay::closeDepthAperture);
        DEPTH_APERTURES.clear();
        geometryGeneration = 0;
        viewProjection = projectionMatrix = modelViewMatrix = null;
        cameraPosition = Vec3.ZERO;
        framePartialTick = 0;
        sodiumOpaqueDepthCaptured = sodiumWorldCutoutDepthCaptured = false;
        if (logout) fallbackNotifiedReason = null;
        IrisNativeWaterFog.clearLevel();
        SonarGlassDepthCapture.release();
    }

    public static void invalidate() {
        geometryGeneration++;
    }

    // Whole chunk packets bypass the block-update mixin. Check only the boundary and occupied chunks
    // of existing apertures. getChunkNow never generates terrain or requests a missing neighbour.
    static void recheckChunks(net.minecraft.client.multiplayer.ClientLevel level) {
        if (MASK_LAYOUTS.isEmpty()) return;
        GlassChunkCoverage.Lookup chunks = level.getChunkSource()::getChunkNow;
        MASK_LAYOUTS.entrySet().removeIf(entry -> {
            if (!entry.getValue().coverage.changed(chunks)) return false;
            closeDepthAperture(DEPTH_APERTURES.remove(entry.getKey()));
            return true;
        });
    }

    /** Material edits change only the Copycat's model data, often without changing its BlockState. */
    public static void copycatChanged(net.minecraft.client.multiplayer.ClientLevel world, BlockPos pos) {
        if (!RenderSystem.isOnRenderThread()) {
            BlockPos copy = pos.immutable();
            RenderSystem.recordRenderCall(() -> copycatChanged(world, copy));
            return;
        }
        if (world != Minecraft.getInstance().level || MASK_LAYOUTS.isEmpty()) return;
        MASK_LAYOUTS.entrySet().removeIf(entry -> {
            if (!entry.getValue().touches(pos)) return false;
            closeDepthAperture(DEPTH_APERTURES.remove(entry.getKey()));
            return true;
        });
    }

    public static void pulse(BlockPos anchor, long serverTick) {
        if (Minecraft.getInstance().level == null) return;
        PULSES.put(anchor.asLong(), serverTick);
    }

    public static boolean hasActiveDisplay() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null || ENDPOINTS.isEmpty()) return false;
        Vec3 viewer = minecraft.gameRenderer.getMainCamera().getPosition();
        double maximumDistance = ClientConfig.sonarGlassActivationDistance();
        for (SonarGlassBlockEntity endpoint : ENDPOINTS.values()) {
            if (isRenderable(endpoint, minecraft, viewer, maximumDistance)) return true;
        }
        return false;
    }

    public static void onRenderLevel(RenderLevelStageEvent event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SOLID_BLOCKS) {
            if ((!SODIUM_LOADED || !sodiumOpaqueDepthCaptured)
                    && minecraft.level != null && minecraft.player != null
                    && (hasActiveDisplay() || DeepSeasFogState.shouldRender())) {
                // This is the actual surface on which the grid is projected.
                // The fallback also keeps the renderer alive if an unknown
                // Sodium version moves the internal injection point.
                SonarGlassDepthCapture.captureOpaqueDepth();
            }
            sodiumOpaqueDepthCaptured = false;
            return;
        }
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_CUTOUT_BLOCKS) {
            if (minecraft.level != null && minecraft.player != null
                    && (hasActiveDisplay() || DeepSeasFogState.shouldRender())) {
                if (!SODIUM_LOADED || !sodiumWorldCutoutDepthCaptured) {
                    SonarGlassDepthCapture.captureWorldCutoutDepth();
                }
                // With Sodium+Sable this contains sublevel construction
                // geometry drawn after the main world's cutout pass.
                SonarGlassDepthCapture.captureSceneDepth();
            }
            sodiumWorldCutoutDepthCaptured = false;
            return;
        }
        if (event.getStage()
                == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            projectionMatrix = new Matrix4f(event.getProjectionMatrix());
            modelViewMatrix = new Matrix4f(event.getModelViewMatrix());
            viewProjection = new Matrix4f(projectionMatrix).mul(modelViewMatrix);
            Camera camera = event.getCamera();
            cameraPosition = camera.getPosition();
            framePartialTick =
                    event.getPartialTick().getGameTimeDeltaPartialTick(true);
            IrisNativeWaterFog.prepare(viewProjection, modelViewMatrix, cameraPosition);
            renderPulses(event);
            return;
        }
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            if (!IrisShaderCompat.isShaderPackInUse()) {
                minecraft.getMainRenderTarget().bindWrite(true);
                renderDepthWorld(framePartialTick);
            }
        }
    }

    /** Called after Iris has completed its final shaderpack composite. */
    public static void onIrisLevelRendered() {
        if (!IrisShaderCompat.isShaderPackInUse() || viewProjection == null) return;
        Minecraft.getInstance().getMainRenderTarget().bindWrite(true);
        Matrix4f inverseViewProjection = new Matrix4f(viewProjection).invert();
        AABB ownerBounds = DeepSeasFogState.ownerBounds();
        DeepSeasShaderFogRenderer.render(
                inverseViewProjection, cameraPosition, ownerBounds, 1.0f);
        boolean glassVisible = hasActiveDisplay()
                && SonarGlassDepthCapture.isValid();
        if (!irisPostRenderLogged && glassVisible) {
            irisPostRenderLogged = true;
            CreateEchoRadars.LOGGER.info(
                    "Sonar glass is drawing after the Iris final composite");
        }
        renderDepthWorld(framePartialTick);
        if (glassVisible) {
            // The grid is in the water view too. A lighter second veil lets
            // its distant lines recede without hiding the sonar display.
            DeepSeasShaderFogRenderer.render(
                    inverseViewProjection, cameraPosition, ownerBounds, 0.35f);
        }
    }

    /**
     * Called by the optional Sodium mixin after Sodium's solid terrain pass
     * and before its combined cutout pass.
     */
    public static void captureSodiumOpaqueDepth() {
        Minecraft minecraft = Minecraft.getInstance();
        if (!SODIUM_LOADED || minecraft.level == null
                || minecraft.player == null
                || !(hasActiveDisplay() || DeepSeasFogState.shouldRender())) return;
        SonarGlassDepthCapture.captureOpaqueDepth();
        sodiumOpaqueDepthCaptured = true;
        if (!sodiumOpaqueCaptureLogged) {
            sodiumOpaqueCaptureLogged = true;
            CreateEchoRadars.LOGGER.info(
                    "Sonar glass captured Sodium solid-only terrain depth "
                            + "before the cutout pass");
        }
    }

    /**
     * Called after Sodium's main-world cutout pass but before Sable appends
     * transformed sublevel construction geometry.
     */
    public static void captureSodiumWorldCutoutDepth() {
        Minecraft minecraft = Minecraft.getInstance();
        if (!SODIUM_LOADED || minecraft.level == null
                || minecraft.player == null
                || !(hasActiveDisplay() || DeepSeasFogState.shouldRender())) return;
        SonarGlassDepthCapture.captureWorldCutoutDepth();
        sodiumWorldCutoutDepthCaptured = true;
        if (!sodiumWorldCutoutCaptureLogged) {
            sodiumWorldCutoutCaptureLogged = true;
            CreateEchoRadars.LOGGER.info(
                    "Sonar glass captured Sodium main-world cutout depth "
                            + "before Sable sublevel rendering");
        }
    }

    private static boolean isRenderable(SonarGlassBlockEntity endpoint, Minecraft minecraft,
                                        Vec3 viewer, double maximumDistance) {
        return !endpoint.isRemoved() && endpoint.getLevel() == minecraft.level
                && !endpoint.currentStates().isEmpty()
                && isWithinActivationDistance(endpoint, viewer, maximumDistance);
    }

    private static List<SonarGlassBlockEntity> renderableEndpoints(
            Minecraft minecraft) {
        if (minecraft.player == null || ENDPOINTS.isEmpty()) return List.of();
        Vec3 viewer = minecraft.gameRenderer.getMainCamera().getPosition();
        double maximumDistance = ClientConfig.sonarGlassActivationDistance();
        List<SonarGlassBlockEntity> visible = new ArrayList<>();
        for (SonarGlassBlockEntity endpoint : ENDPOINTS.values()) {
            if (isRenderable(endpoint, minecraft, viewer, maximumDistance)) visible.add(endpoint);
        }
        return visible;
    }

    /**
     * Measures against every block in the connected aperture rather than the
     * endpoint block. Large windows therefore remain active when the endpoint
     * itself is farther away, and the local-space calculation also follows
     * moving Sable structures.
     */
    private static boolean isWithinActivationDistance(
            SonarGlassBlockEntity endpoint, Vec3 viewer,
            double maximumDistance) {
        MaskLayout layout = maskLayout(endpoint);
        WorldTransform transform = worldTransform(endpoint);
        Vec3 localViewer = transform.toLocal(viewer);
        double maximumDistanceSquared = maximumDistance * maximumDistance;
        if (layout.blocks.isEmpty()) {
            return distanceToBlockSquared(localViewer,
                    endpoint.getBlockPos()) <= maximumDistanceSquared;
        }
        for (BlockPos pos : layout.blocks) {
            if (distanceToBlockSquared(localViewer, pos)
                    <= maximumDistanceSquared) return true;
        }
        return false;
    }

    private static double distanceToBlockSquared(Vec3 point, BlockPos block) {
        double dx = axisDistance(point.x, block.getX(), block.getX() + 1);
        double dy = axisDistance(point.y, block.getY(), block.getY() + 1);
        double dz = axisDistance(point.z, block.getZ(), block.getZ() + 1);
        return dx * dx + dy * dy + dz * dz;
    }

    private static double axisDistance(double value, double minimum,
                                       double maximum) {
        if (value < minimum) return minimum - value;
        if (value > maximum) return value - maximum;
        return 0;
    }

    private static void renderDepthWorld(float partial) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null
                || viewProjection == null || projectionMatrix == null
                || modelViewMatrix == null) return;

        List<SonarGlassBlockEntity> endpoints = renderableEndpoints(minecraft);
        notifyFallbackIfNeeded(minecraft, !endpoints.isEmpty());
        if (endpoints.isEmpty()) return;

        Matrix4f inverseViewProjection = new Matrix4f(viewProjection).invert();
        long now = minecraft.level.getGameTime();
        List<SonarGlassDepthDraw> draws = new ArrayList<>();
        for (SonarGlassBlockEntity endpoint : endpoints) {
            DepthAperture aperture = depthAperture(endpoint);
            if (aperture == null || !aperture.valid()) continue;

            float disconnect = endpoint.disconnectStartTick() < 0 ? 1
                    : SonarGlassAnimation.disconnectAlpha(
                            (long) (now + partial - endpoint.disconnectStartTick()));
            if (disconnect <= 0) continue;
            float age = Mth.clamp(now + partial - endpoint.cycleStartTick(), 0,
                    SonarGlassAnimation.CYCLE_TICKS);
            Matrix4f modelView = depthModelView(worldTransform(endpoint));
            if (aperture.buffer != null) {
                appendDraws(draws, endpoint, aperture.buffer, modelView, inverseViewProjection, age, disconnect);
            }
            for (MovingAperture moving : aperture.moving) {
                Matrix4f part = moving.mask.transform(endpoint);
                if (part != null) appendDraws(draws, endpoint, moving.buffer, new Matrix4f(modelView).mul(part),
                        inverseViewProjection, age, disconnect);
            }
        }
        SonarGlassRenderBackend.renderDepth(draws);
    }

    private static void appendDraws(List<SonarGlassDepthDraw> draws, SonarGlassBlockEntity endpoint,
                                    VertexBuffer buffer, Matrix4f modelView, Matrix4f inverseViewProjection,
                                    float age, float disconnect) {
        for (var pair : endpoint.renderPairs()) {
            draws.add(new SonarGlassDepthDraw(buffer, modelView, projectionMatrix, inverseViewProjection,
                    cameraPosition, pair.current(), pair.previous(), age, disconnect));
        }
    }

    private static void notifyFallbackIfNeeded(Minecraft minecraft, boolean glassActive) {
        if (!glassActive || minecraft.player == null
                || SonarGlassRenderBackend.isVeilEnabled()) return;
        String reason = SonarGlassRenderBackend.fallbackReason();
        if (reason.equals(fallbackNotifiedReason)) return;

        Component reasonText = "missing".equals(reason)
                ? Component.translatable(
                        "message.create_echo_radars.sonar_glass_fallback_reason_missing")
                : Component.translatable(
                        "message.create_echo_radars.sonar_glass_fallback_reason_error",
                        reason);
        minecraft.player.displayClientMessage(Component.translatable(
                "message.create_echo_radars.sonar_glass_fallback", reasonText), false);
        fallbackNotifiedReason = reason;
    }

    private static MaskLayout maskLayout(SonarGlassBlockEntity endpoint) {
        long key = endpoint.getBlockPos().asLong();
        MaskLayout layout = MASK_LAYOUTS.get(key);
        if (layout == null || layout.generation != geometryGeneration) {
            layout = buildMaskLayout(endpoint);
            MASK_LAYOUTS.put(key, layout);
        }
        return layout;
    }

    private static MaskLayout buildMaskLayout(SonarGlassBlockEntity endpoint) {
        if (endpoint.getLevel() == null) {
            return new MaskLayout(geometryGeneration, List.of());
        }
        List<LocalMask> result = new ArrayList<>();
        List<MovingMask> moving = new ArrayList<>();
        SonarGlassNetwork.Component component = SonarGlassNetwork.find(
                endpoint.getLevel(), endpoint.getBlockPos());
        for (BlockPos pos : component.blocks()) {
            BlockState state = endpoint.getLevel().getBlockState(pos);
            if (KineticGlassGeometry.supports(state)) {
                for (var part : KineticGlassGeometry.collectParts(endpoint.getLevel(), pos, state)) {
                    moving.add(new MovingMask(pos, part));
                }
            } else if (DoorGlassGeometry.supports(state)) {
                for (var part : DoorGlassGeometry.collectParts(endpoint.getLevel(), pos, state)) {
                    moving.add(new MovingMask(pos, part));
                }
            } else if (SonarGlass.isCopycat(state)) {
                for (Vec3[] face : CopycatGlassGeometry.collect(endpoint.getLevel(), pos, state)) {
                    result.add(new LocalMask(pos, face));
                }
            } else if (SonarGlass.isGlass(state)) {
                result.add(new LocalMask(pos, null));
            }
        }
        return new MaskLayout(geometryGeneration, List.copyOf(result), component.blocks(), List.copyOf(moving),
                GlassChunkCoverage.capture(component.blocks(), endpoint.getLevel().getChunkSource()::getChunkNow));
    }

    private static DepthAperture depthAperture(SonarGlassBlockEntity endpoint) {
        long key = endpoint.getBlockPos().asLong();
        DepthAperture cached = DEPTH_APERTURES.get(key);
        if (cached != null && cached.generation == geometryGeneration
                && cached.valid()) return cached;

        if (cached != null) closeDepthAperture(DEPTH_APERTURES.remove(key));
        if (endpoint.getLevel() == null) return null;
        MaskLayout layout = maskLayout(endpoint);
        Vec3 localBase = Vec3.atLowerCornerOf(endpoint.getBlockPos());
        BufferBuilder buffer = Tesselator.getInstance().begin(
                VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
        for (LocalMask mask : layout.masks) {
            if (mask.corners != null) {
                addLocalApertureQuad(buffer, localBase, mask.pos, mask.corners, true);
                continue;
            }
            for (Direction direction : Direction.values()) {
                // Only a full pane covers the entire adjoining face. A neighbouring
                // stair or half pane must not cut a full-block hole in this window.
                BlockPos neighbour = mask.pos.relative(direction);
                if (endpoint.getLevel().hasChunkAt(neighbour)
                        && SonarGlass.isGlass(endpoint.getLevel().getBlockState(neighbour))) continue;
                addLocalApertureQuad(buffer, localBase, mask.pos,
                        connectedFaceQuad(endpoint.getLevel(), mask.pos,
                                direction, .07), false);
            }
        }

        VertexBuffer fixed = upload(buffer.build());
        List<MovingAperture> moving = new ArrayList<>();
        try {
            for (MovingMask mask : layout.moving) {
                BufferBuilder part = Tesselator.getInstance().begin(
                        VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
                for (Vec3[] face : mask.part.faces()) {
                    addLocalApertureQuad(part, Vec3.ZERO, BlockPos.ZERO, face, true);
                }
                VertexBuffer uploaded = upload(part.build());
                if (uploaded != null) moving.add(new MovingAperture(mask, uploaded));
            }
            // Also cache empty windows. A block or material update invalidates the layout.
            DepthAperture replacement = new DepthAperture(geometryGeneration, fixed, List.copyOf(moving));
            DEPTH_APERTURES.put(key, replacement);
            return replacement;
        } catch (RuntimeException | Error failure) {
            if (fixed != null) fixed.close();
            for (MovingAperture part : moving) part.buffer.close();
            throw failure;
        }
    }

    private static VertexBuffer upload(MeshData mesh) {
        if (mesh == null) return null;
        VertexBuffer vertexBuffer = new VertexBuffer(VertexBuffer.Usage.STATIC);
        vertexBuffer.bind();
        try {
            vertexBuffer.upload(mesh);
        } catch (RuntimeException | Error failure) {
            vertexBuffer.close();
            throw failure;
        } finally {
            VertexBuffer.unbind();
        }
        return vertexBuffer;
    }

    private static void addLocalApertureQuad(BufferBuilder buffer, Vec3 localBase,
                                             BlockPos pos, Vec3[] corners,
                                             boolean doubleSided) {
        for (Vec3 corner : corners) {
            Vec3 point = corner.add(pos.getX(), pos.getY(), pos.getZ())
                    .subtract(localBase);
            buffer.addVertex((float) point.x, (float) point.y, (float) point.z);
        }
        if (!doubleSided) return;
        for (int i = corners.length - 1; i >= 0; i--) {
            Vec3 point = corners[i].add(pos.getX(), pos.getY(), pos.getZ())
                    .subtract(localBase);
            buffer.addVertex((float) point.x, (float) point.y, (float) point.z);
        }
    }

    private static Matrix4f depthModelView(WorldTransform transform) {
        Vec3 translation = transform.worldBase.subtract(cameraPosition);
        Matrix4f object = new Matrix4f();
        object.m00((float) transform.axisX.x);
        object.m01((float) transform.axisX.y);
        object.m02((float) transform.axisX.z);
        object.m10((float) transform.axisY.x);
        object.m11((float) transform.axisY.y);
        object.m12((float) transform.axisY.z);
        object.m20((float) transform.axisZ.x);
        object.m21((float) transform.axisZ.y);
        object.m22((float) transform.axisZ.z);
        object.m30((float) translation.x);
        object.m31((float) translation.y);
        object.m32((float) translation.z);
        return new Matrix4f(modelViewMatrix).mul(object);
    }

    private static List<MaskQuad> maskQuads(SonarGlassBlockEntity endpoint) {
        if (endpoint.getLevel() == null) return List.of();
        MaskLayout layout = maskLayout(endpoint);
        WorldTransform transform = worldTransform(endpoint);
        List<MaskQuad> result = new ArrayList<>(layout.masks.size());
        for (LocalMask mask : layout.masks) {
            Vec3[] corners = mask.corners;
            if (corners == null) {
                corners = connectedFaceQuad(endpoint.getLevel(), mask.pos,
                        nearestFace(mask.pos, transform), .07);
            }
            addMaskQuad(result, transform, mask.pos,
                    corners[0], corners[1], corners[2], corners[3]);
        }
        for (MovingMask moving : layout.moving) {
            Matrix4f matrix = moving.transform(endpoint);
            if (matrix == null) continue;
            for (Vec3[] face : moving.part.faces()) {
                Vec3[] corners = new Vec3[4];
                for (int i = 0; i < corners.length; i++) {
                    var p = matrix.transformPosition(face[i].toVector3f());
                    corners[i] = transform.apply(transform.localBase.add(p.x, p.y, p.z));
                }
                result.add(new MaskQuad(corners));
            }
        }
        return result;
    }

    private static Direction nearestFace(BlockPos pos, WorldTransform transform) {
        Direction best = Direction.NORTH;
        double bestDistance = Double.MAX_VALUE;
        for (Direction direction : Direction.values()) {
            Vec3 normal = Vec3.atLowerCornerOf(direction.getNormal()).scale(.5);
            Vec3 center = transform.apply(Vec3.atCenterOf(pos).add(normal));
            double distance = center.distanceToSqr(cameraPosition);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = direction;
            }
        }
        return best;
    }

    private static Vec3[] connectedFaceQuad(
            net.minecraft.world.level.Level level, BlockPos pos,
            Direction face, double inset) {
        boolean west = SonarGlass.isGlass(level, pos.west());
        boolean east = SonarGlass.isGlass(level, pos.east());
        boolean down = SonarGlass.isGlass(level, pos.below());
        boolean up = SonarGlass.isGlass(level, pos.above());
        boolean north = SonarGlass.isGlass(level, pos.north());
        boolean south = SonarGlass.isGlass(level, pos.south());

        double minX = west ? 0 : inset;
        double maxX = east ? 1 : 1 - inset;
        double minY = down ? 0 : inset;
        double maxY = up ? 1 : 1 - inset;
        double minZ = north ? 0 : inset;
        double maxZ = south ? 1 : 1 - inset;
        return switch (face) {
            case NORTH -> new Vec3[]{
                    new Vec3(minX, minY, 0), new Vec3(minX, maxY, 0),
                    new Vec3(maxX, maxY, 0), new Vec3(maxX, minY, 0)};
            case SOUTH -> new Vec3[]{
                    new Vec3(maxX, minY, 1), new Vec3(maxX, maxY, 1),
                    new Vec3(minX, maxY, 1), new Vec3(minX, minY, 1)};
            case WEST -> new Vec3[]{
                    new Vec3(0, minY, maxZ), new Vec3(0, maxY, maxZ),
                    new Vec3(0, maxY, minZ), new Vec3(0, minY, minZ)};
            case EAST -> new Vec3[]{
                    new Vec3(1, minY, minZ), new Vec3(1, maxY, minZ),
                    new Vec3(1, maxY, maxZ), new Vec3(1, minY, maxZ)};
            case DOWN -> new Vec3[]{
                    new Vec3(minX, 0, maxZ), new Vec3(minX, 0, minZ),
                    new Vec3(maxX, 0, minZ), new Vec3(maxX, 0, maxZ)};
            case UP -> new Vec3[]{
                    new Vec3(minX, 1, minZ), new Vec3(minX, 1, maxZ),
                    new Vec3(maxX, 1, maxZ), new Vec3(maxX, 1, minZ)};
        };
    }

    private static void addMaskQuad(List<MaskQuad> output, WorldTransform transform,
                                    BlockPos pos, Vec3 a, Vec3 b, Vec3 c, Vec3 d) {
        output.add(new MaskQuad(new Vec3[]{
                transform.apply(a.add(pos.getX(), pos.getY(), pos.getZ())),
                transform.apply(b.add(pos.getX(), pos.getY(), pos.getZ())),
                transform.apply(c.add(pos.getX(), pos.getY(), pos.getZ())),
                transform.apply(d.add(pos.getX(), pos.getY(), pos.getZ()))
        }));
    }

    private static WorldTransform worldTransform(SonarGlassBlockEntity endpoint) {
        Vec3 localBase = Vec3.atLowerCornerOf(endpoint.getBlockPos());
        Vec3 worldBase = world(endpoint, localBase);
        Vec3 axisX = world(endpoint, localBase.add(1, 0, 0)).subtract(worldBase);
        Vec3 axisY = world(endpoint, localBase.add(0, 1, 0)).subtract(worldBase);
        Vec3 axisZ = world(endpoint, localBase.add(0, 0, 1)).subtract(worldBase);
        return new WorldTransform(localBase, worldBase, axisX, axisY, axisZ);
    }

    private static Vec3 world(SonarGlassBlockEntity endpoint, Vec3 localPosition) {
        return endpoint.getLevel() == null ? localPosition
                : RadarPhysics.worldPosition(endpoint.getLevel(), localPosition);
    }

    private static void renderPulses(RenderLevelStageEvent event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null) return;
        long now = minecraft.level.getGameTime();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        List<WorldLine> lines = new ArrayList<>();
        appendPulseLines(lines, now + partial);
        if (!lines.isEmpty()) drawWorld(event.getPoseStack(), lines);
        PULSES.entrySet().removeIf(
                entry -> now - entry.getValue() > SonarGlassAnimation.PULSE_TICKS + 5);
    }

    private static void appendPulseLines(List<WorldLine> output, float now) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) return;
        for (Map.Entry<Long, Long> entry : PULSES.entrySet()) {
            float age = now - entry.getValue();
            if (age < 0 || age > SonarGlassAnimation.PULSE_TICKS) continue;
            BlockPos anchor = BlockPos.of(entry.getKey());
            if (!SonarGlass.isGlass(minecraft.level, anchor)) continue;
            float alpha = (float) Math.sin(
                    Math.PI * age / SonarGlassAnimation.PULSE_TICKS) * .85f;
            for (MaskQuad mask : maskQuadsAt(anchor)) {
                Vec3 normal = mask.corners[1].subtract(mask.corners[0])
                        .cross(mask.corners[3].subtract(mask.corners[0])).normalize();
                for (int i = 0; i < mask.corners.length; i++) {
                    output.add(new WorldLine(mask.corners[i],
                            mask.corners[(i + 1) % mask.corners.length],
                            normal, alpha));
                }
            }
        }
    }

    private static List<MaskQuad> maskQuadsAt(BlockPos anchor) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null
                || !SonarGlass.isGlass(minecraft.level, anchor)) return List.of();
        SonarGlassBlockEntity direct = ENDPOINTS.get(anchor.asLong());
        if (direct != null) {
            return isWithinActivationDistance(direct, cameraPosition,
                    ClientConfig.sonarGlassActivationDistance()) ? maskQuads(direct) : List.of();
        }
        if (minecraft.level.getBlockEntity(anchor)
                instanceof SonarGlassBlockEntity blockEntity) {
            return isWithinActivationDistance(blockEntity, cameraPosition,
                    ClientConfig.sonarGlassActivationDistance())
                    ? maskQuads(blockEntity) : List.of();
        }
        for (BlockPos pos : SonarGlassNetwork.find(
                minecraft.level, anchor).blocks()) {
            SonarGlassBlockEntity blockEntity = ENDPOINTS.get(pos.asLong());
            if (blockEntity != null) {
                return isWithinActivationDistance(blockEntity, cameraPosition,
                        ClientConfig.sonarGlassActivationDistance())
                        ? maskQuads(blockEntity) : List.of();
            }
        }
        return List.of();
    }

    private static void drawWorld(PoseStack poseStack, List<WorldLine> lines) {
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        poseStack.pushPose();
        poseStack.translate(-cameraPosition.x, -cameraPosition.y, -cameraPosition.z);
        drawWorldPass(poseStack, lines, 3.4f, .22f, 185, 8, 12);
        drawWorldPass(poseStack, lines, 1.15f, .94f, 255, 92, 78);
        poseStack.popPose();
        RenderSystem.enableCull();
        RenderSystem.depthMask(true);
        RenderSystem.disableBlend();
    }

    private static void drawWorldPass(PoseStack poseStack, List<WorldLine> lines,
                                      float pixelThickness, float alphaFactor,
                                      int red, int green, int blue) {
        BufferBuilder buffer = Tesselator.getInstance().begin(
                VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        Matrix4f matrix = poseStack.last().pose();
        int screenHeight = Math.max(1,
                Minecraft.getInstance().getWindow().getGuiScaledHeight());
        for (WorldLine line : lines) {
            Vec3 direction = line.b.subtract(line.a);
            double length = direction.length();
            if (length < 1.0e-5) continue;
            direction = direction.scale(1 / length);
            Vec3 midpoint = line.a.add(line.b).scale(.5);
            Vec3 normal = line.normal;
            if (normal.dot(cameraPosition.subtract(midpoint)) < 0) {
                normal = normal.scale(-1);
            }
            double thickness = Math.max(.0015,
                    midpoint.distanceTo(cameraPosition)
                            * pixelThickness / screenHeight * .72);
            Vec3 side = normal.cross(direction).normalize().scale(thickness * .5);
            Vec3 offset = normal.scale(.006);
            Vec3 a = line.a.add(offset);
            Vec3 b = line.b.add(offset);
            int alpha = (int) (255 * Mth.clamp(line.alpha * alphaFactor, 0, 1));
            buffer.addVertex(matrix, (float) (a.x + side.x),
                    (float) (a.y + side.y), (float) (a.z + side.z))
                    .setColor(red, green, blue, alpha);
            buffer.addVertex(matrix, (float) (b.x + side.x),
                    (float) (b.y + side.y), (float) (b.z + side.z))
                    .setColor(red, green, blue, alpha);
            buffer.addVertex(matrix, (float) (b.x - side.x),
                    (float) (b.y - side.y), (float) (b.z - side.z))
                    .setColor(red, green, blue, alpha);
            buffer.addVertex(matrix, (float) (a.x - side.x),
                    (float) (a.y - side.y), (float) (a.z - side.z))
                    .setColor(red, green, blue, alpha);
        }
        MeshData mesh = buffer.build();
        if (mesh != null) BufferUploader.drawWithShader(mesh);
    }

    private static void closeDepthAperture(DepthAperture aperture) {
        if (aperture == null) return;
        if (aperture.buffer != null) aperture.buffer.close();
        for (MovingAperture part : aperture.moving) part.buffer.close();
    }

    private record LocalMask(BlockPos pos, Vec3[] corners) {
    }

    private record MaskLayout(long generation, List<LocalMask> masks, Set<BlockPos> blocks,
                              List<MovingMask> moving, GlassChunkCoverage coverage) {
        private MaskLayout(long generation, List<LocalMask> masks) {
            this(generation, masks, Set.of(), List.of(), GlassChunkCoverage.EMPTY);
        }

        boolean touches(BlockPos pos) {
            if (blocks.contains(pos)) return true;
            for (Direction side : Direction.values()) {
                if (blocks.contains(pos.relative(side))) return true;
            }
            return false;
        }
    }

    /** Keep the mesh in block coordinates and animate only its model matrix. */
    private record MovingMask(BlockPos pos, KineticGlassGeometry.Mesh part) {
        Matrix4f transform(SonarGlassBlockEntity endpoint) {
            var level = endpoint.getLevel();
            if (level == null || !level.hasChunkAt(pos)) return null;
            var entity = level.getBlockEntity(pos);
            var base = endpoint.getBlockPos();
            if (part instanceof DoorGlassGeometry.Part door) {
                return door.transform(entity, pos, base, framePartialTick);
            }
            if (!(part instanceof KineticGlassGeometry.Part rotor)
                    || !(entity instanceof KineticBlockEntity kinetic)
                    || !KineticGlassGeometry.supports(kinetic.getBlockState())) return null;
            Direction.Axis axis = kinetic.getBlockState().getValue(BlockStateProperties.AXIS);
            float angle = rotor.angle(kinetic);
            Matrix4f model = new Matrix4f().translation(pos.getX() - base.getX() + .5f,
                    pos.getY() - base.getY() + .5f, pos.getZ() - base.getZ() + .5f);
            switch (axis) {
                case X -> model.rotateX(angle);
                case Y -> model.rotateY(angle);
                case Z -> model.rotateZ(angle);
            }
            return model.translate(-.5f, -.5f, -.5f);
        }
    }

    private record MovingAperture(MovingMask mask, VertexBuffer buffer) {}

    private record DepthAperture(long generation, VertexBuffer buffer, List<MovingAperture> moving) {
        boolean valid() {
            if (buffer != null && buffer.isInvalid()) return false;
            for (MovingAperture part : moving) if (part.buffer.isInvalid()) return false;
            return true;
        }
    }

    private record WorldTransform(Vec3 localBase, Vec3 worldBase,
                                  Vec3 axisX, Vec3 axisY, Vec3 axisZ) {
        private Vec3 apply(Vec3 local) {
            Vec3 delta = local.subtract(localBase);
            return worldBase.add(axisX.scale(delta.x))
                    .add(axisY.scale(delta.y))
                    .add(axisZ.scale(delta.z));
        }

        private Vec3 toLocal(Vec3 world) {
            Vec3 delta = world.subtract(worldBase);
            return localBase.add(project(delta, axisX),
                    project(delta, axisY), project(delta, axisZ));
        }

        private static double project(Vec3 value, Vec3 axis) {
            double lengthSquared = axis.lengthSqr();
            return lengthSquared < 1.0e-9 ? 0
                    : value.dot(axis) / lengthSquared;
        }
    }

    private record MaskQuad(Vec3[] corners) {
    }

    private record WorldLine(Vec3 a, Vec3 b, Vec3 normal, float alpha) {
    }
}

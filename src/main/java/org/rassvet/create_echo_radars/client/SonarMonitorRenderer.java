package org.rassvet.create_echo_radars.client;

import com.happysg.radar.block.monitor.MonitorBlock;
import com.happysg.radar.block.monitor.MonitorBlockEntity;
import com.happysg.radar.block.monitor.MonitorSprite;
import com.happysg.radar.block.controller.id.IDManager;
import com.happysg.radar.block.radar.track.TrackCategory;
import com.happysg.radar.block.radar.track.RadarTrack;
import com.happysg.radar.config.RadarConfig;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.createmod.catnip.theme.Color;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.rassvet.create_echo_radars.content.sonar.EchoSounderDepth;
import org.rassvet.create_echo_radars.content.sonar.MechanicalSweepBuffer;
import org.rassvet.create_echo_radars.content.sonar.SonarDisplayProjection;
import org.rassvet.create_echo_radars.content.sonar.SonarDisplayLayout;
import org.rassvet.create_echo_radars.content.sonar.SonarFrame;
import org.rassvet.create_echo_radars.content.sonar.SonarRefreshSequence;
import org.rassvet.create_echo_radars.content.sonar.SonarRevealAnimation;
import org.rassvet.create_echo_radars.content.sonar.SonarPlot;
import org.rassvet.create_echo_radars.content.sonar.SonarMonitorDimensions;
import org.rassvet.create_echo_radars.content.sonar.SonarMonitorExtension;
import org.rassvet.create_echo_radars.content.sonar.SonarMonitorSnapshot;
import org.rassvet.create_echo_radars.content.sonar.SonarType;
import org.rassvet.create_echo_radars.content.sonar.SonarReturn;
import org.rassvet.create_echo_radars.content.sonar.SonarRotation;
import org.rassvet.create_echo_radars.config.SyncedServerConfig;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class SonarMonitorRenderer {
    private static final float BACKGROUND_DEPTH = 0.940f;
    private static final float SECTOR_DEPTH = 0.943f;
    private static final float GRID_DEPTH = 0.954f;
    private static final float SWEEP_DEPTH = 0.949f;
    private static final float ECHO_DEPTH = 0.952f;
    private static final float TRACK_DEPTH = 0.957f;
    private static final float LABEL_DEPTH = 0.960f;
    private static final float LABEL_SCALE = 1.45f;
    private static final float RANGE_LABEL_BEARING_FRACTION = 0.375f;
    private static final float SIDE_SCAN_LABEL_SCALE = 1.70f;
    private static final float SIDE_SCAN_LABEL_INSET = 0.70f;
    private static final int ARC_STEPS = 48;
    private static final float REVEAL_EDGE_MIN_WIDTH = 0.035f;
    private static final float REVEAL_EDGE_RANGE_CELLS = 8;
    private static final int MAX_CLIENT_HISTORIES = 512;
    private static final int MAX_LOCAL_FRAMES = 512;
    private static final int WATERFALL_HISTORY_TICKS = SonarPlot.WATERFALL_TICKS;
    private static final int ECHO_SOUNDER_MAP_RESOLUTION = 48;
    private static final float MECHANICAL_SAMPLE_DEGREES =
            SonarRotation.MECHANICAL_SCAN_STEP_DEGREES;
    private static final float MECHANICAL_PREFETCH_ARC_DEGREES = 120;
    // Access-ordered caches evict the eldest entry without a full map scan.
    private static final LinkedHashMap<ClientHistoryKey, ClientFrameHistory> CLIENT_HISTORIES =
            new LinkedHashMap<>(16, 0.75f, true);

    private static final LinkedHashMap<SonarGridMesh.Key, List<SonarGridMesh.Span>> GRIDS =
            new LinkedHashMap<>(16, 0.75f, true);

    private SonarMonitorRenderer() {}

    public static void clearCaches() {
        CLIENT_HISTORIES.clear();
        GRIDS.clear();
    }

    public static void render(MonitorBlockEntity monitor, SonarMonitorSnapshot snapshot, PoseStack poseStack,
                              MultiBufferSource buffers, float partialTick) {
        setupTransform(poseStack, monitor.getBlockState().getValue(MonitorBlock.FACING));
        renderContents(monitor, snapshot, poseStack, buffers, partialTick, null, false);
    }

    public static void renderScreen(MonitorBlockEntity monitor, SonarMonitorSnapshot snapshot,
                                    PoseStack poseStack, MultiBufferSource buffers, float partialTick,
                                    String hoveredTrackId) {
        renderContents(monitor, snapshot, poseStack, buffers, partialTick, hoveredTrackId, true);
    }

    /** Radars supplies a pose stack already oriented onto the monitor face. */
    public static void renderOnMonitorFace(MonitorBlockEntity monitor, SonarMonitorSnapshot snapshot,
                                           PoseStack poseStack, MultiBufferSource buffers, float partialTick) {
        // Cover the base grid which Radars draws before invoking addon renderers.
        poseStack.translate(0, 0.02, 0);
        renderContents(monitor, snapshot, poseStack, buffers, partialTick, null, false);
    }

    public static float echoSounderDepthAt(MonitorBlockEntity monitor, SonarMonitorSnapshot snapshot,
                                           double x, double z) {
        if (snapshot.sonarType()
                != SonarType.ECHO_SOUNDER_A) {
            return Float.NaN;
        }
        SonarDisplayLayout.Area display = displayArea(monitor);
        if (snapshot.mirrorDisplay()) x = display.left() + display.right() - x;
        SonarDisplayLayout.Area map = EchoSounderDepth.mapArea(display);
        if (x < map.left() || x > map.right() || z < map.bottom() || z > map.top()) {
            return Float.NaN;
        }
        EchoSounderDepth.Surface surface = clientHistory(monitor, snapshot).depthMap().surface();
        return surface.depthAtPosition(map, x, z);
    }

    /** Reuses the same visible history and auto-range as the waterfall renderer. */
    public static SonarPlot plot(MonitorBlockEntity monitor, SonarMonitorSnapshot snapshot, boolean screen) {
        SonarDisplayLayout.Area display = displayArea(monitor);
        int range = snapshot.effectiveDisplayRange();
        if (snapshot.sonarType() == SonarType.ECHO_SOUNDER_A) {
            var map = screen ? EchoSounderDepth.mapArea(display) : EchoSounderDepth.worldMapArea(display);
            return new SonarPlot(snapshot, map, range, false, false);
        }
        var area = screen ? display : EchoSounderDepth.worldScreenArea(display);
        if (snapshot.sonarType() == SonarType.SIDE_SCAN_D) {
            area = SonarPlot.sideArea(area);
            var position = ClientConfig.sideScanDataPosition();
            boolean alongX = position.alongX();
            int capacity = SonarDisplayLayout.sideScanRowCapacity(area, alongX);
            var window = clientHistory(monitor, snapshot).sideWindow(capacity,
                    monitor.getLevel().getGameTime(), range);
            return new SonarPlot(snapshot, area, window.range(), alongX, position.newestAtMinimum(snapshot.mirrorDisplay()));
        }
        return new SonarPlot(snapshot, area, range, false, false);
    }

    private static void renderContents(MonitorBlockEntity monitor, SonarMonitorSnapshot snapshot,
                                       PoseStack poseStack, MultiBufferSource buffers, float partialTick,
                                       String hoveredTrackId, boolean overrideHover) {
        SonarDisplayLayout.Area display = displayArea(monitor);
        poseStack.pushPose();
        try {
            if (snapshot.mirrorDisplay()) {
                poseStack.translate(display.left() + display.right(), 0, 0);
                poseStack.scale(-1, 1, 1);
            }
            SonarDisplayLayout.Area area = display;
            int displayRange = displayRange(snapshot);
            SonarPalette palette = ClientConfig.palette();

            if (!overrideHover && snapshot.sonarType()
                    != SonarType.ECHO_SOUNDER_A) {
                area = EchoSounderDepth.worldScreenArea(area);
            }
            if (snapshot.sonarType() != SonarType.FORWARD_LOOKING_F) {
                renderSpecialized(monitor, snapshot, poseStack, buffers, palette, area, displayRange,
                        partialTick, overrideHover, hoveredTrackId);
                return;
            }

            RenderType quadLayer = overrideHover ? SonarRenderTypes.screenQuads()
                    : SonarRenderTypes.worldQuads();
            renderBackground(poseStack, buffers, quadLayer, palette, area,
                    snapshot.horizontalSector());
            renderEchoes(monitor, snapshot, poseStack, buffers, palette,
                    area, displayRange, partialTick, quadLayer);
            renderGrid(snapshot, poseStack, buffers, area, quadLayer);
            renderTracks(monitor, snapshot, poseStack, buffers, area, displayRange,
                    hoveredTrackId, overrideHover, true, null);
            renderLabels(snapshot, poseStack, buffers, area, displayRange, overrideHover);
        } finally {
            poseStack.popPose();
        }
    }

    private static void setupTransform(PoseStack poseStack, Direction direction) {
        poseStack.translate(0.5, 0.5, 0.5);
        poseStack.mulPose(Axis.YN.rotationDegrees(direction.toYRot()));
        poseStack.translate(-0.5, -0.5, -0.5);
        poseStack.translate(0.5, 0.5, 0.5);
        poseStack.mulPose(Axis.XP.rotationDegrees(90));
        poseStack.translate(-0.5, -0.5, -0.5);
    }

    private static void renderBackground(PoseStack poseStack, MultiBufferSource buffers,
                                         RenderType quadLayer, SonarPalette palette,
                                         SonarDisplayLayout.Area area, float sectorDegrees) {
        VertexConsumer buffer = buffers.getBuffer(quadLayer);
        colorQuad(buffer, poseStack.last(), area.left(), area.right(), area.bottom(), area.top(), BACKGROUND_DEPTH,
                0.002f, 0.003f, 0.008f, 0.96f);
        SonarPalette.Rgb color = palette.background();
        double halfSector = Math.toRadians(sectorDegrees / 2.0);
        Vec3 apex = displayPoint(SonarDisplayProjection.project(0, 0, sectorDegrees), area);
        Vec3 previous = displayPoint(SonarDisplayProjection.project(1, -halfSector, sectorDegrees),
                area);
        for (int step = 1; step <= ARC_STEPS; step++) {
            double angle = -halfSector + 2 * halfSector * step / ARC_STEPS;
            Vec3 next = displayPoint(SonarDisplayProjection.project(1, angle, sectorDegrees),
                    area);
            colorWedge(buffer, poseStack.last(), (float) apex.x, (float) apex.z, previous, next, SECTOR_DEPTH,
                    color.red(), color.green(), color.blue(), 0.96f);
            previous = next;
        }
    }

    private static void renderGrid(SonarMonitorSnapshot snapshot, PoseStack poseStack, MultiBufferSource buffers,
                                   SonarDisplayLayout.Area area, RenderType quadLayer) {
        SonarType type = snapshot.sonarType();
        var key = new SonarGridMesh.Key(area, type,
                type == SonarType.FORWARD_LOOKING_F ? snapshot.horizontalSector() : 0,
                type == SonarType.SIDE_SCAN_D && ClientConfig.sideScanDataPosition().alongX());
        var spans = GRIDS.get(key);
        if (spans == null) {
            if (GRIDS.size() >= 32) GRIDS.pollFirstEntry();
            spans = SonarGridMesh.build(key);
            GRIDS.put(key, spans);
        }
        // World quads already have the grid's blend, depth and ordering state.
        VertexConsumer buffer = buffers.getBuffer(quadLayer == SonarRenderTypes.worldQuads()
                ? quadLayer : SonarRenderTypes.gridOverlay());
        var pose = poseStack.last();
        for (SonarGridMesh.Span span : spans) {
            colorQuad(buffer, pose, span.left(), span.right(), span.bottom(), span.top(), GRID_DEPTH,
                    span.red(), span.green(), span.blue(), span.alpha());
        }
    }

    private static void renderEchoes(MonitorBlockEntity monitor, SonarMonitorSnapshot snapshot,
                                     PoseStack poseStack, MultiBufferSource buffers, SonarPalette palette,
                                     SonarDisplayLayout.Area area, int displayRange, float partialTick,
                                     RenderType quadLayer) {
        // The Create: Radars background texture is intentionally very dark.
        // Tinting it multiplies sonar colours by that darkness, making even
        // strong echoes look black. This untextured POSITION_COLOR layer
        // preserves the actual sonar palette.
        VertexConsumer points = buffers.getBuffer(quadLayer);
        long gameTime = monitor.getLevel().getGameTime();
        boolean gaps = ClientConfig.pointGaps();
        float gain = ClientConfig.gain();
        float speckle = ClientConfig.speckle() * 0.2f;
        boolean clearRefreshed = ClientConfig.clearOldPixelsWhenRefreshed();
        float rangeWidth = SonarDisplayProjection.echoRangeHalfWidth(displayRange, gaps);
        float revealBand = Math.max(REVEAL_EDGE_MIN_WIDTH, rangeWidth * REVEAL_EDGE_RANGE_CELLS);
        ClientFrameHistory clientHistory = clientHistory(monitor, snapshot);
        List<SonarFrame> frames = clientHistory.frames();
        SonarRefreshSequence sequence = SonarRefreshSequence.select(
                frames, clientHistory.fullyRefreshedEpoch());
        SonarFrame refreshingFrame = sequence.refreshing();
        float revealSpeed = SonarDisplayLayout.revealProgressPerTick(
                SyncedServerConfig.blocksPerTick(), snapshot.range());
        double now = gameTime + partialTick;
        SonarRevealAnimation refreshingState = refreshingFrame == null ? null
                : clientHistory.revealState(refreshingFrame, now, revealSpeed);
        if (refreshingFrame != null && refreshingState.fullyRevealed()) {
            clientHistory.markFullyRefreshed(refreshingFrame.epoch());
        }
        int oldPixelLifetime = ClientConfig.oldPixelLifetimeTicks();
        var transform = poseStack.last().pose();
        for (int frameIndex = 0; frameIndex < frames.size(); frameIndex++) {
            SonarFrame frame = frames.get(frameIndex);
            boolean completed = frame.completedTick() != 0;
            if (sequence.pending(frame)) continue;
            if (completed && SonarDisplayLayout.hideOldFrameAfterFullRefresh(
                    clearRefreshed, frame.epoch(),
                    clientHistory.fullyRefreshedEpoch())) continue;
            SonarRevealAnimation revealState;
            if (frame == refreshingFrame) {
                revealState = refreshingState;
            } else {
                revealState = clientHistory.revealState(frame, now, revealSpeed);
            }
            float revealProgress = revealState.progress();
            double lifetimeAge = revealState.age(now);
            float frameAlpha = completed && frame != refreshingFrame
                    ? SonarDisplayLayout.forwardFrameAlpha(oldPixelLifetime, lifetimeAge,
                    frame.epoch() < clientHistory.fullyRefreshedEpoch()) : 1;
            if (frameAlpha <= 0) continue;
            boolean fullyReplaced = frame.epoch() < clientHistory.fullyRefreshedEpoch();
            boolean replacementActive = fullyReplaced || refreshingFrame != null
                    && frame.epoch() < refreshingFrame.epoch();
            float replacementProgress = fullyReplaced ? 1
                    : refreshingState == null ? 0 : refreshingState.progress();
            // forwardPixelAlpha is zero everywhere after replacement. Keep advancing
            // the reveal state above, without projecting an entirely invisible frame.
            if (fullyReplaced || revealProgress <= 0) continue;
            SonarForwardMesh mesh = echoLayout(clientHistory, snapshot, frame);
            mesh.prepare(frame.returns(), area, displayRange, snapshot.horizontalSector(),
                    gaps, gain, speckle, palette);
            float[] vertices = mesh.vertices();
            for (int i = 0; i < mesh.size(); i++) {
                float distance = mesh.distance(i);
                float revealAlpha = revealAlpha(distance, revealProgress, revealBand);
                if (revealAlpha <= 0) continue;
                float pixelAlpha = SonarDisplayLayout.forwardPixelAlpha(frameAlpha,
                        distance, replacementProgress, replacementActive);
                if (pixelAlpha <= 0) continue;
                int color = mesh.color(i, pixelAlpha * revealAlpha);
                int v = i * 8;
                points.addVertex(transform, vertices[v], ECHO_DEPTH, vertices[v + 1]).setColor(color);
                points.addVertex(transform, vertices[v + 2], ECHO_DEPTH, vertices[v + 3]).setColor(color);
                points.addVertex(transform, vertices[v + 4], ECHO_DEPTH, vertices[v + 5]).setColor(color);
                points.addVertex(transform, vertices[v + 6], ECHO_DEPTH, vertices[v + 7]).setColor(color);
            }
        }
    }

    private static void renderSpecialized(MonitorBlockEntity monitor, SonarMonitorSnapshot snapshot,
                                          PoseStack poseStack, MultiBufferSource buffers,
                                          SonarPalette palette, SonarDisplayLayout.Area area,
                                          int displayRange, float partialTick,
                                          boolean forceLabels, String hoveredTrackId) {
        boolean sideScan = snapshot.sonarType()
                == SonarType.SIDE_SCAN_D;
        SideScanDataLayout sideScanLayout = sideScan
                ? sideScanDataLayout(area, ClientConfig.sideScanDataPosition()) : null;
        SonarDisplayLayout.Area plotArea = sideScan ? sideScanLayout.plotArea() : area;
        RenderType quadLayer = forceLabels ? SonarRenderTypes.screenQuads()
                : SonarRenderTypes.worldQuads();
        if (snapshot.sonarType()
                == SonarType.ECHO_SOUNDER_A) {
            renderEchoSounder(monitor, snapshot, poseStack, buffers, palette, area, displayRange,
                    quadLayer, forceLabels, hoveredTrackId);
            return;
        }
        VertexConsumer backgroundQuads = buffers.getBuffer(quadLayer);
        colorQuad(backgroundQuads, poseStack.last(), area.left(), area.right(), area.bottom(), area.top(),
                BACKGROUND_DEPTH, sideScan ? 0.016f : 0.002f,
                sideScan ? 0.022f : 0.003f, sideScan ? 0.028f : 0.008f, 0.98f);
        if (sideScan) {
            colorQuad(backgroundQuads, poseStack.last(), plotArea.left(), plotArea.right(),
                    plotArea.bottom(), plotArea.top(), SECTOR_DEPTH,
                    0.002f, 0.003f, 0.008f, 0.98f);
        }
        VertexConsumer echoQuads = backgroundQuads;
        float sweepAngle = mechanicalSweepAngle(monitor, snapshot, partialTick);
        double currentTick = monitor.getLevel().getGameTime() + partialTick;
        ClientFrameHistory clientHistory = clientHistory(monitor, snapshot);
        float gain = ClientConfig.gain();
        boolean gaps = ClientConfig.pointGaps();
        if (snapshot.sonarType()
                == SonarType.MECHANICAL_IMAGING_C) {
            clientHistory.advanceMechanicalDisplay(sweepAngle, snapshot.scanAngularSpeed(), currentTick);
            SonarDisplayLayout.CircularGeometry circle = SonarDisplayLayout.circularGeometry(area, displayRange);
            List<MechanicalSweepBuffer.VisibleValue<SonarReturn>> pixels =
                    clientHistory.mechanicalVisiblePixels();
            SonarDisplayLayout.AngularLayout blockLayout = null;
            if (ClientConfig.blockSizedPixels()) {
                blockLayout = clientHistory.mechanicalBlockLayout(pixels);
            }
            int lifetime = ClientConfig.mechanicalPixelLifetimeTicks();
            for (int pixelIndex = 0; pixelIndex < pixels.size(); pixelIndex++) {
                if (blockLayout != null && !blockLayout.visible()[pixelIndex]) continue;
                MechanicalSweepBuffer.VisibleValue<SonarReturn> pixel = pixels.get(pixelIndex);
                SonarReturn sonarReturn = pixel.value();
                float pixelAlpha = SonarRotation.mechanicalPixelAlpha(
                        lifetime, pixel.activatedTick(),
                        currentTick, snapshot.scanAngularSpeed());
                if (pixelAlpha <= 0) continue;
                float strength = (float) Math.pow(Math.max(0, Math.min(1,
                        sonarReturn.intensity() * gain)), 0.55);
                SonarPalette.Rgb color = palette.color(strength);
                float bearing = blockLayout == null ? sonarReturn.bearingDegrees()
                        : blockLayout.bearings()[pixelIndex];
                float resolution = blockLayout == null ? MECHANICAL_SAMPLE_DEGREES
                        : blockLayout.resolutions()[pixelIndex];
                SonarDisplayProjection.Cell cell = SonarDisplayProjection.circularCell(
                        sonarReturn.rangeBin(), displayRange, bearing, resolution,
                        blockLayout != null && gaps);
                Vec3 innerLeft = circularPoint(cell.innerLeft(), area, circle);
                Vec3 innerRight = circularPoint(cell.innerRight(), area, circle);
                Vec3 outerRight = circularPoint(cell.outerRight(), area, circle);
                Vec3 outerLeft = circularPoint(cell.outerLeft(), area, circle);
                colorQuad(echoQuads, poseStack.last(), outerLeft, outerRight,
                        innerRight, innerLeft, ECHO_DEPTH,
                        color.red(), color.green(), color.blue(), pixelAlpha);
            }
            renderGrid(snapshot, poseStack, buffers, plotArea, quadLayer);
            double sweep = Math.toRadians(sweepAngle);
            float radius = circle.radius();
            // The grid uses another render layer and can close the previous BufferBuilder.
            renderMechanicalSweep(buffers.getBuffer(quadLayer), poseStack.last(), area, radius, sweep,
                    snapshot.scanAngularSpeed(), palette.color(0.82f));
            renderTracks(monitor, snapshot, poseStack, buffers, area, displayRange,
                    hoveredTrackId, forceLabels, true, null);
            renderCircularLabels(snapshot, poseStack, buffers, area, displayRange, circle, forceLabels);
            return;
        }

        // The sounder and mechanical modes returned above. The remaining mode is the waterfall.
        boolean alongX = sideScanLayout.position().alongX();
        boolean newestAtMinimum = sideScanLayout.position().newestAtMinimum(snapshot.mirrorDisplay());
        int capacity = SonarDisplayLayout.sideScanRowCapacity(plotArea, alongX);
        SideScanWindow window = clientHistory.sideWindow(capacity, (long) currentTick, displayRange);
        displayRange = window.range();
        List<SideScanFrameCache> rows = window.rows();
        var pose = poseStack.last();
        for (int index = 0; index < rows.size(); index++) {
            SideScanFrameCache row = rows.get(index);
            SonarWaterfallRow pixels = row.pixels();
            pixels.prepare(plotArea, displayRange, gaps, alongX, gain, palette);
            if (pixels.size() == 0) continue;
            int age = SonarDisplayLayout.historyAgeRow(currentTick, row.frame().startedTick(),
                    WATERFALL_HISTORY_TICKS, capacity);
            long nextTick = index + 1 < rows.size() ? rows.get(index + 1).frame().startedTick() : (long) currentTick;
            int nextAge = SonarDisplayLayout.historyAgeRow(currentTick, nextTick, WATERFALL_HISTORY_TICKS, capacity);
            var span = pixels.span(age, nextAge, newestAtMinimum);
            if (alongX) {
                for (int i = 0; i < pixels.size(); i++) {
                    opaqueEchoQuad(echoQuads, pose, span.low(), span.high(),
                            pixels.low(i), pixels.high(i), pixels.color(i));
                }
            } else {
                for (int i = 0; i < pixels.size(); i++) {
                    opaqueEchoQuad(echoQuads, pose, pixels.low(i), pixels.high(i),
                            span.low(), span.high(), pixels.color(i));
                }
            }
        }
        renderGrid(snapshot, poseStack, buffers, plotArea, quadLayer);
        renderTracks(monitor, snapshot, poseStack, buffers, plotArea, displayRange,
                hoveredTrackId, forceLabels, true, null);
        if (forceLabels || ((SonarMonitorExtension) monitor).createEchoRadars$getMonitorDimensions().min() >= 2) {
            renderSideScanData(poseStack, buffers, sideScanLayout, displayRange, snapshot.mirrorDisplay(), forceLabels);
        }
    }

    private static void renderEchoSounder(MonitorBlockEntity monitor, SonarMonitorSnapshot snapshot,
                                          PoseStack poseStack, MultiBufferSource buffers,
                                          SonarPalette palette, SonarDisplayLayout.Area area,
                                          int displayRange, RenderType quadLayer, boolean screen,
                                          String hoveredTrackId) {
        VertexConsumer quads = buffers.getBuffer(quadLayer);
        SonarDisplayLayout.Area visible = screen ? area : EchoSounderDepth.worldScreenArea(area);
        colorQuad(quads, poseStack.last(), visible.left(), visible.right(), visible.bottom(), visible.top(),
                BACKGROUND_DEPTH, 0.002f, 0.003f, 0.008f, 0.98f);

        DepthMap depthMap = clientHistory(monitor, snapshot).depthMap();
        EchoSounderDepth.Surface surface = depthMap.surface();
        float depth = depthMap.centralDepth();
        float unit = area.minSize();
        boolean compact = !screen && area.width() == 1 && area.height() == 1;
        SonarDisplayLayout.Area map = screen
                ? EchoSounderDepth.mapArea(area) : EchoSounderDepth.worldMapArea(area);
        float size = map.width();
        float left = map.left();
        float right = map.right();
        float bottom = map.bottom();
        float top = map.top();
        colorQuad(quads, poseStack.last(), left, right, bottom, top, SECTOR_DEPTH,
                0.012f, 0.023f, 0.031f, 1);
        float pixel = size / surface.side();
        int[] tiles = depthMap.mesh().tiles(palette, displayRange);
        var pose = poseStack.last();
        for (int i = 0; i < tiles.length; i += 2) {
            int bounds = tiles[i];
            opaqueEchoQuad(quads, pose,
                    left + SonarDepthMesh.left(bounds) * pixel, left + SonarDepthMesh.right(bounds) * pixel,
                    bottom + SonarDepthMesh.bottom(bounds) * pixel, bottom + SonarDepthMesh.top(bounds) * pixel,
                    tiles[i + 1]);
        }

        float line = Math.max(unit * 0.0015f, 0.001f);
        for (int division = 1; division < 4; division++) {
            float x = left + size * division / 4f;
            float z = bottom + size * division / 4f;
            colorQuad(quads, poseStack.last(), x - line, x + line, bottom, top,
                    GRID_DEPTH, 0.55f, 0.67f, 0.72f, 0.30f);
            colorQuad(quads, poseStack.last(), left, right, z - line, z + line,
                    GRID_DEPTH, 0.55f, 0.67f, 0.72f, 0.30f);
        }
        colorQuad(quads, poseStack.last(), left, right, bottom, bottom + line,
                GRID_DEPTH, 0.65f, 0.76f, 0.8f, 0.8f);
        colorQuad(quads, poseStack.last(), left, right, top - line, top,
                GRID_DEPTH, 0.65f, 0.76f, 0.8f, 0.8f);
        colorQuad(quads, poseStack.last(), left, left + line, bottom, top,
                GRID_DEPTH, 0.65f, 0.76f, 0.8f, 0.8f);
        colorQuad(quads, poseStack.last(), right - line, right, bottom, top,
                GRID_DEPTH, 0.65f, 0.76f, 0.8f, 0.8f);

        if (compact) {
            renderTracks(monitor, snapshot, poseStack, buffers, map, displayRange,
                    hoveredTrackId, screen, false, surface);
            return;
        }
        float barLeft = right + unit * 0.055f;
        float barWidth = unit * 0.042f;
        for (int step = 0; step < 32; step++) {
            float z0 = bottom + size * step / 32f;
            float z1 = bottom + size * (step + 1) / 32f;
            SonarPalette.Rgb color = palette.color((step + 0.5f) / 32f);
            colorQuad(quads, poseStack.last(), barLeft, barLeft + barWidth, z0, z1,
                    ECHO_DEPTH, color.red(), color.green(), color.blue(), 1);
        }
        for (int division = 0; division <= 4; division++) {
            float z = bottom + size * division / 4f;
            colorQuad(quads, poseStack.last(), barLeft - line, barLeft + barWidth + line,
                    z - line, z + line, GRID_DEPTH, 0.85f, 0.9f, 0.9f, 0.8f);
        }

        float labelSize = unit * 1.5f;
        String distanceUnit = I18n.get("monitor.create_echo_radars.metres");
        drawEchoSounderLabel(I18n.get("monitor.create_echo_radars.echo_sounder.depth",
                        Float.isNaN(depth) ? "--" : Math.round(depth) + distanceUnit),
                left + size * 0.5f, top + unit * 0.085f,
                poseStack, buffers, labelSize, 2.3f, visible, snapshot.mirrorDisplay());
        drawEchoSounderLabel(I18n.get("monitor.create_echo_radars.echo_sounder.range", displayRange + distanceUnit),
                left + size * 0.5f, bottom - unit * 0.085f,
                poseStack, buffers, labelSize, 2.0f, visible, snapshot.mirrorDisplay());
        for (int division = 0; division <= 2; division++) {
            int horizontalAngle = Math.round(snapshot.horizontalSector() * (division - 1) / 2f);
            int verticalAngle = Math.round(snapshot.verticalSector() * (division - 1) / 2f);
            String horizontalText = (horizontalAngle > 0 ? "+" : "") + horizontalAngle + "°";
            String verticalText = (verticalAngle > 0 ? "+" : "") + verticalAngle + "°";
            drawEchoSounderLabel(horizontalText, left + size * division / 2f, top + unit * 0.025f,
                    poseStack, buffers, labelSize, 1.7f, visible, snapshot.mirrorDisplay());
            drawEchoSounderLabel(horizontalText, left + size * division / 2f, bottom - unit * 0.025f,
                    poseStack, buffers, labelSize, 1.7f, visible, snapshot.mirrorDisplay());
            drawEchoSounderLabel(verticalText, left + unit * 0.055f,
                    bottom + size * (division + 0.5f) / 3f,
                    poseStack, buffers, labelSize, 1.5f, visible, snapshot.mirrorDisplay());
        }
        for (int division = 0; division <= 2; division++) {
            int metres = Math.round(displayRange * (2 - division) / 2f);
            drawEchoSounderLabel(metres + distanceUnit, barLeft + barWidth + unit * 0.033f,
                    bottom + size * division / 2f,
                    poseStack, buffers, labelSize, 1.7f, visible, snapshot.mirrorDisplay());
        }
        renderTracks(monitor, snapshot, poseStack, buffers, map, displayRange,
                hoveredTrackId, screen, true, surface);
    }

    private static SonarPalette.Rgb contrastingMarkerColor(SonarPalette.Rgb background, Color original) {
        double backgroundLuminance = luminance(background.red(), background.green(), background.blue());
        double markerLuminance = luminance(original.getRedAsFloat(), original.getGreenAsFloat(),
                original.getBlueAsFloat());
        double lighter = Math.max(backgroundLuminance, markerLuminance);
        double darker = Math.min(backgroundLuminance, markerLuminance);
        if ((lighter + 0.05) / (darker + 0.05) >= 4.5) {
            return new SonarPalette.Rgb(original.getRedAsFloat(), original.getGreenAsFloat(),
                    original.getBlueAsFloat());
        }
        return backgroundLuminance > 0.179
                ? new SonarPalette.Rgb(0, 0, 0)
                : new SonarPalette.Rgb(1, 1, 1);
    }

    private static double luminance(float red, float green, float blue) {
        return 0.2126 * linearColor(red) + 0.7152 * linearColor(green)
                + 0.0722 * linearColor(blue);
    }

    private static double linearColor(float channel) {
        return channel <= 0.04045f ? channel / 12.92 : Math.pow((channel + 0.055) / 1.055, 2.4);
    }

    private static void renderSideScanData(PoseStack poseStack, MultiBufferSource buffers,
                                           SideScanDataLayout layout, int displayRange, boolean mirrored, boolean screen) {
        SonarDisplayLayout.Area plot = layout.plotArea();
        float size = rulerScale(Math.max(1, plot.minSize()), SIDE_SCAN_LABEL_SCALE, screen);
        String distanceUnit = I18n.get("monitor.create_echo_radars.metres");
        String timeUnit = I18n.get("monitor.create_echo_radars.seconds");
        SideScanDataPosition position = layout.position();

        if (position == SideScanDataPosition.BOTTOM || position == SideScanDataPosition.TOP) {
            float bottomZ = sideScanLabelPosition(layout.outerArea().bottom(), plot.bottom());
            float topZ = sideScanLabelPosition(layout.outerArea().top(), plot.top());
            for (int division = -3; division <= 3; division++) {
                float x = plot.centerX() + plot.width() * 0.47f * division / 3f;
                int distance = Math.round(displayRange * Math.abs(division) / 3f);
                drawLabel(distance + distanceUnit, x, bottomZ, poseStack, buffers, size, mirrored);
                drawLabel(distance + distanceUnit, x, topZ, poseStack, buffers, size, mirrored);
            }
        } else {
            float leftX = sideScanLabelPosition(layout.outerArea().left(), plot.left());
            float rightX = sideScanLabelPosition(layout.outerArea().right(), plot.right());
            for (int division = -3; division <= 3; division++) {
                float z = plot.centerZ() + plot.height() * 0.47f * division / 3f;
                int distance = Math.round(displayRange * Math.abs(division) / 3f);
                drawLabel(distance + distanceUnit, leftX, z, poseStack, buffers, size, mirrored);
                drawLabel(distance + distanceUnit, rightX, z, poseStack, buffers, size, mirrored);
            }
        }

        for (int division = 0; division < 6; division++) {
            int age = division * WATERFALL_HISTORY_TICKS / (5 * 20);
            String label = -age + timeUnit;
            if (position == SideScanDataPosition.BOTTOM || position == SideScanDataPosition.TOP) {
                float leftX = sideScanLabelPosition(layout.outerArea().left(), plot.left());
                float rightX = sideScanLabelPosition(layout.outerArea().right(), plot.right());
                float progress = division / 5f;
                float z = position.newestAtMinimum(mirrored)
                        ? plot.bottom() + plot.height() * progress
                        : plot.top() - plot.height() * progress;
                drawLabel(label, leftX, z, poseStack, buffers, size, mirrored);
                drawLabel(label, rightX, z, poseStack, buffers, size, mirrored);
            } else {
                float bottomZ = sideScanLabelPosition(layout.outerArea().bottom(), plot.bottom());
                float topZ = sideScanLabelPosition(layout.outerArea().top(), plot.top());
                float progress = division / 5f;
                float x = position.newestAtMinimum(mirrored)
                        ? plot.left() + plot.width() * progress
                        : plot.right() - plot.width() * progress;
                drawLabel(label, x, bottomZ, poseStack, buffers, size, mirrored);
                drawLabel(label, x, topZ, poseStack, buffers, size, mirrored);
            }
        }
    }

    private static float sideScanLabelPosition(float outerEdge, float plotEdge) {
        return outerEdge + (plotEdge - outerEdge) * SIDE_SCAN_LABEL_INSET;
    }

    private static SideScanDataLayout sideScanDataLayout(
            SonarDisplayLayout.Area area, SideScanDataPosition position) {
        SonarDisplayLayout.Area plot = SonarPlot.sideArea(area);
        return new SideScanDataLayout(area, plot, position);
    }

    private static List<SonarReturn> strongestSideScanReturns(List<SonarReturn> returns) {
        Map<Integer, SonarReturn> strongest = new LinkedHashMap<>();
        for (SonarReturn sonarReturn : returns) {
            int side = sonarReturn.bearingDegrees() < 0 ? 0 : 1;
            int key = sonarReturn.rangeBin() * 2 + side;
            SonarReturn previous = strongest.get(key);
            if (previous == null || sonarReturn.intensity() > previous.intensity()) {
                strongest.put(key, sonarReturn);
            }
        }
        return List.copyOf(strongest.values());
    }

    private record SideScanDataLayout(SonarDisplayLayout.Area outerArea,
                                      SonarDisplayLayout.Area plotArea,
                                      SideScanDataPosition position) {}

    public static float mechanicalSweepAngle(MonitorBlockEntity monitor,
                                             SonarMonitorSnapshot snapshot, float partialTick) {
        if (snapshot.sonarType()
                != SonarType.MECHANICAL_IMAGING_C
                || snapshot.scanAngleTick() <= 0 || monitor.getLevel() == null) {
            return snapshot.scanAngle();
        }
        double elapsedTicks = monitor.getLevel().getGameTime() + partialTick - snapshot.scanAngleTick();
        return SonarRotation.wrap(snapshot.scanAngle()
                + snapshot.scanAngularSpeed() * (float) Math.max(0, elapsedTicks));
    }

    private static void renderCircularLabels(SonarMonitorSnapshot snapshot, PoseStack poseStack,
                                             MultiBufferSource buffers, SonarDisplayLayout.Area area,
                                             int displayRange, SonarDisplayLayout.CircularGeometry circle, boolean screen) {
        float size = area.minSize();
        float ruler = rulerScale(size, LABEL_SCALE, screen);
        String distanceUnit = I18n.get("monitor.create_echo_radars.metres");
        double distanceLabelAngle = Math.toRadians(32);
        for (int ring = 1; ring <= 4; ring++) {
            float radius = circle.radius() * ring / 4f;
            float x = area.centerX() + (float) Math.sin(distanceLabelAngle) * radius;
            float z = area.centerZ() + (float) Math.cos(distanceLabelAngle) * radius;
            int distance = Math.max(1, Math.round(displayRange * ring / 4f));
            drawLabel(distance + distanceUnit, x, z, poseStack, buffers, ruler, snapshot.mirrorDisplay());
        }

        float angleRadius = Math.min(size * 0.465f,
                circle.radius() + size * 0.035f);
        for (int angle = 0; angle < 360; angle += 45) {
            double radians = Math.toRadians(angle);
            float x = area.centerX() + (float) Math.sin(radians) * angleRadius;
            float z = area.centerZ() + (float) Math.cos(radians) * angleRadius;
            drawLabel(angle + "\u00b0", x, z, poseStack, buffers, ruler, snapshot.mirrorDisplay());
        }
    }

    private static SonarForwardMesh echoLayout(ClientFrameHistory history, SonarMonitorSnapshot snapshot,
                                               SonarFrame frame) {
        FrameIdentity key = new FrameIdentity(frame.epoch(), frame.startedTick());
        List<SonarReturn> returns = frame.returns();
        float fallbackResolution = snapshot.horizontalSector()
                / (float) Math.max(1, snapshot.horizontalBeams() - 1);
        boolean pointGaps = ClientConfig.pointGaps();
        boolean blockSizedPixels = ClientConfig.blockSizedPixels();
        CachedFrameEchoLayout cached = history.echoLayouts.get(key);
        if (cached != null && Float.compare(cached.fallbackResolution, fallbackResolution) == 0
                && cached.pointGaps == pointGaps
                && cached.blockSizedPixels == blockSizedPixels
                && (cached.returns == returns || cached.returns.equals(returns))) {
            cached.returns = returns;
            return cached.layout;
        }
        List<SonarDisplayLayout.AngularPoint> framePoints =
                new java.util.ArrayList<>(returns.size());
        for (SonarReturn sonarReturn : returns) {
            framePoints.add(new SonarDisplayLayout.AngularPoint(
                    sonarReturn.rangeBin(), sonarReturn.bearingDegrees(),
                    sonarReturn.angularResolutionDegrees(), sonarReturn.intensity()));
        }
        SonarDisplayLayout.AngularLayout angularLayout = blockSizedPixels
                ? SonarDisplayLayout.polarBlockLayout(framePoints, snapshot.horizontalSector())
                : SonarDisplayLayout.readableAngularLayout(framePoints, fallbackResolution,
                pointGaps, false);
        SonarForwardMesh layout = new SonarForwardMesh(angularLayout);
        // Only the refreshing ping and its predecessor contribute visible forward echoes.
        // An older frame can still be reconstructed from history if needed.
        if (cached == null && history.echoLayouts.size() >= 2) history.echoLayouts.pollFirstEntry();
        history.echoLayouts.put(key, new CachedFrameEchoLayout(returns, fallbackResolution,
                pointGaps, blockSizedPixels, layout));
        return layout;
    }

    private static final class CachedFrameEchoLayout {
        private List<SonarReturn> returns;
        private final float fallbackResolution;
        private final boolean pointGaps;
        private final boolean blockSizedPixels;
        private final SonarForwardMesh layout;

        private CachedFrameEchoLayout(List<SonarReturn> returns, float fallbackResolution,
                                      boolean pointGaps, boolean blockSizedPixels,
                                      SonarForwardMesh layout) {
            this.returns = returns;
            this.fallbackResolution = fallbackResolution;
            this.pointGaps = pointGaps;
            this.blockSizedPixels = blockSizedPixels;
            this.layout = layout;
        }
    }

    private static ClientFrameHistory clientHistory(MonitorBlockEntity monitor,
                                                    SonarMonitorSnapshot snapshot) {
        var extension = (SonarMonitorExtension) monitor;
        BlockPos source = extension.createEchoRadars$isSyntheticSnapshot() ? null
                : extension.createEchoRadars$sources().position();
        ClientHistoryKey key = new ClientHistoryKey(monitor.getLevel(), monitor.getBlockPos().asLong(), source);
        ClientFrameHistory history = CLIENT_HISTORIES.get(key);
        if (history == null) {
            if (CLIENT_HISTORIES.size() >= MAX_CLIENT_HISTORIES) CLIENT_HISTORIES.pollFirstEntry();
            history = new ClientFrameHistory();
            CLIENT_HISTORIES.put(key, history);
        }
        history.update(snapshot);
        return history;
    }

    private record ClientHistoryKey(Object level, long monitorPos, BlockPos source) {}

    private record DepthMap(EchoSounderDepth.Surface surface, float centralDepth, SonarDepthMesh mesh) {
        private DepthMap(EchoSounderDepth.Surface surface, float centralDepth) {
            this(surface, centralDepth, new SonarDepthMesh(surface));
        }
    }

    private static final class ClientFrameHistory {
        private final LinkedHashMap<Long, SonarFrame> completed = new LinkedHashMap<>();
        private final LinkedHashMap<FrameIdentity, CachedFrameEchoLayout> echoLayouts =
                new LinkedHashMap<>(4, 0.75f, true);
        private final Map<FrameIdentity, SonarRevealAnimation> revealStates = new HashMap<>();
        private final MechanicalSweepBuffer<MechanicalPixelKey, SonarReturn> mechanicalDisplay =
                new MechanicalSweepBuffer<>(MECHANICAL_SAMPLE_DEGREES,
                        MECHANICAL_PREFETCH_ARC_DEGREES);
        private final Map<Long, MechanicalFrameRevision> mechanicalFrameRevisions = new HashMap<>();
        private final Map<Long, SideScanFrameCache> sideScanFrames = new HashMap<>();
        private List<MechanicalSweepBuffer.VisibleValue<SonarReturn>> mechanicalLayoutPixels = List.of();
        private SonarDisplayLayout.AngularLayout mechanicalLayout;
        private SonarFrame current;
        private List<SonarFrame> cachedFrames = List.of();
        private ClientSnapshotSignature signature;
        private SonarMonitorSnapshot lastSnapshot;
        private DepthMap depthMap;
        private SideScanWindow sideWindow;
        private long fullyRefreshedEpoch = Long.MIN_VALUE;

        private void update(SonarMonitorSnapshot snapshot) {
            // Snapshots and frames own immutable lists. Animation still advances in render().
            if (lastSnapshot == snapshot) return;
            lastSnapshot = snapshot;
            boolean changed = false;
            ClientSnapshotSignature nextSignature = ClientSnapshotSignature.from(snapshot);
            List<SonarFrame> serverFrames = snapshot.frames();
            if (!nextSignature.equals(signature) || snapshot.dry() || serverSessionRestarted(serverFrames)) {
                completed.clear();
                echoLayouts.clear();
                revealStates.clear();
                clearMechanicalDisplay();
                sideScanFrames.clear();
                current = null;
                signature = nextSignature;
                fullyRefreshedEpoch = Long.MIN_VALUE;
                changed = true;
            }
            SonarFrame nextCurrent = null;
            for (SonarFrame frame : serverFrames) {
                if (snapshot.sonarType()
                        == SonarType.MECHANICAL_IMAGING_C) {
                    queueMechanicalFrameRevision(frame);
                }
                if (frame.completedTick() == 0) {
                    nextCurrent = frame;
                } else if (!completed.containsKey(frame.epoch())) {
                    completed.put(frame.epoch(), frame);
                    changed = true;
                }
            }
            if (current != nextCurrent) {
                if (current != null && !completed.containsKey(current.epoch())
                        && (nextCurrent == null || nextCurrent.epoch() != current.epoch())) {
                    forget(current);
                }
                current = nextCurrent;
                changed = true;
            }
            // The depth surface needs only the last completed frame and the live refinement.
            int historyLimit = switch (snapshot.sonarType()) {
                case ECHO_SOUNDER_A -> 1;
                case SIDE_SCAN_D -> WATERFALL_HISTORY_TICKS;
                // The server retains at most 32 batches. Visible pixels live in mechanicalDisplay.
                case MECHANICAL_IMAGING_C -> 32;
                default -> MAX_LOCAL_FRAMES;
            };
            // A fully replaced forward sweep contributes no visible pixels. Drop its layout
            // and return list together, without discarding the animation of the current sweep.
            while (completed.size() > historyLimit || (!completed.isEmpty()
                    && completed.firstEntry().getKey() < fullyRefreshedEpoch)) {
                forget(completed.pollFirstEntry().getValue());
                changed = true;
            }
            if (changed) {
                List<SonarFrame> frames = new java.util.ArrayList<>(completed.size() + (current == null ? 0 : 1));
                frames.addAll(completed.values());
                if (current != null) frames.add(current);
                cachedFrames = List.copyOf(frames);
                depthMap = null;
                sideWindow = null;
            }
        }

        private void forget(SonarFrame frame) {
            var identity = new FrameIdentity(frame.epoch(), frame.startedTick());
            echoLayouts.remove(identity);
            revealStates.remove(identity);
            mechanicalFrameRevisions.remove(frame.epoch());
            sideScanFrames.remove(frame.epoch());
        }

        private DepthMap depthMap() {
            if (depthMap == null) {
                depthMap = new DepthMap(EchoSounderDepth.surface(cachedFrames, signature.range(),
                        signature.sector(), signature.verticalSector(), ECHO_SOUNDER_MAP_RESOLUTION),
                        EchoSounderDepth.fromFrames(cachedFrames, signature.range()));
            }
            return depthMap;
        }

        private List<SonarFrame> frames() {
            return cachedFrames;
        }

        private SonarRevealAnimation revealState(SonarFrame frame, double now, float speed) {
            FrameIdentity key = new FrameIdentity(frame.epoch(), frame.startedTick());
            SonarRevealAnimation state = revealStates.computeIfAbsent(key,
                    ignored -> new SonarRevealAnimation(now));
            state.advance(frame.revealProgress(), frame.completedTick() != 0, now, speed);
            return state;
        }

        private void markFullyRefreshed(long epoch) {
            fullyRefreshedEpoch = Math.max(fullyRefreshedEpoch, epoch);
        }

        private long fullyRefreshedEpoch() {
            return fullyRefreshedEpoch;
        }

        private void queueMechanicalFrameRevision(SonarFrame frame) {
            boolean completedFrame = frame.completedTick() != 0;
            MechanicalFrameRevision revision = MechanicalFrameRevision.from(frame, completedFrame);
            if (revision.equals(mechanicalFrameRevisions.get(frame.epoch()))) return;
            mechanicalFrameRevisions.put(frame.epoch(), revision);
            queueMechanicalFrame(frame, completedFrame);
        }

        private void queueMechanicalFrame(SonarFrame frame, boolean includeEmptySectors) {
            List<Float> angles = frame.scanAngles();
            Map<Integer, List<SonarReturn>> returnsByAngle = new HashMap<>();
            if (includeEmptySectors) for (float angle : angles) {
                returnsByAngle.computeIfAbsent(sectorKey(mechanicalDisplaySector(angle)),
                        ignored -> new java.util.ArrayList<>());
            }
            for (SonarReturn sonarReturn : frame.returns()) {
                int key = sectorKey(mechanicalDisplaySector(sonarReturn.bearingDegrees()));
                returnsByAngle.computeIfAbsent(key, ignored -> new java.util.ArrayList<>())
                        .add(sonarReturn);
            }
            for (Map.Entry<Integer, List<SonarReturn>> entry : returnsByAngle.entrySet()) {
                queueMechanicalSector(frame.epoch(), entry.getKey() / 10f, entry.getValue());
            }
        }

        private static float mechanicalDisplaySector(float angle) {
            return SonarRotation.nearestScanStep(angle, MECHANICAL_SAMPLE_DEGREES);
        }

        private void queueMechanicalSector(long epoch, float angle, List<SonarReturn> returns) {
            Map<MechanicalPixelKey, SonarReturn> sectorPixels = new HashMap<>();
            for (SonarReturn sonarReturn : returns) {
                MechanicalPixelKey key = MechanicalPixelKey.from(sonarReturn);
                SonarReturn existing = sectorPixels.get(key);
                if (existing == null || sonarReturn.intensity() >= existing.intensity()) {
                    sectorPixels.put(key, sonarReturn);
                }
            }
            mechanicalDisplay.queue(epoch, angle, sectorPixels);
        }

        private void advanceMechanicalDisplay(float sweepAngle, float angularSpeed,
                                               double currentTick) {
            mechanicalDisplay.advanceSweep(sweepAngle, angularSpeed, currentTick);
        }

        private static int sectorKey(float angle) {
            return Math.floorMod(Math.round(SonarRotation.wrap(angle) * 10), 3600);
        }

        private List<MechanicalSweepBuffer.VisibleValue<SonarReturn>>
        mechanicalVisiblePixels() {
            return mechanicalDisplay.visibleValues();
        }

        private SonarDisplayLayout.AngularLayout mechanicalBlockLayout(
                List<MechanicalSweepBuffer.VisibleValue<SonarReturn>> pixels) {
            if (mechanicalLayout != null && mechanicalLayoutPixels == pixels) return mechanicalLayout;
            List<SonarDisplayLayout.AngularPoint> points = new java.util.ArrayList<>(pixels.size());
            for (MechanicalSweepBuffer.VisibleValue<SonarReturn> pixel : pixels) {
                SonarReturn sonarReturn = pixel.value();
                points.add(new SonarDisplayLayout.AngularPoint(sonarReturn.rangeBin(),
                        sonarReturn.bearingDegrees(), MECHANICAL_SAMPLE_DEGREES,
                        sonarReturn.intensity()));
            }
            mechanicalLayoutPixels = pixels;
            mechanicalLayout = SonarDisplayLayout.polarBlockLayout(points, 360);
            return mechanicalLayout;
        }

        private SideScanWindow sideWindow(int capacity, long tick, int fallback) {
            if (sideWindow != null && sideWindow.tick() == tick && sideWindow.capacity() == capacity
                    && sideWindow.fallback() == fallback) return sideWindow;
            var rows = new java.util.ArrayList<SideScanFrameCache>(Math.min(capacity, cachedFrames.size()));
            int farthest = 0;
            for (int i = cachedFrames.size() - 1; i >= 0 && rows.size() < capacity; i--) {
                SonarFrame frame = cachedFrames.get(i);
                if (!SonarDisplayLayout.sideScanFrameOccupiesRow(frame)
                        || tick - frame.startedTick() >= WATERFALL_HISTORY_TICKS) continue;
                SideScanFrameCache row = sideScanFrames.get(frame.epoch());
                if (row == null || row.frame() != frame) {
                    int range = frame.returns().isEmpty() ? 0
                            : SonarDisplayLayout.compositeDisplayRange(frame.returns(), signature.range(), 1);
                    row = new SideScanFrameCache(frame,
                            new SonarWaterfallRow(strongestSideScanReturns(frame.returns())), range);
                    sideScanFrames.put(frame.epoch(), row);
                }
                rows.add(row);
                farthest = Math.max(farthest, row.range());
            }
            java.util.Collections.reverse(rows);
            int range = signature.autoHeight() && farthest > 0 ? farthest : fallback;
            sideWindow = new SideScanWindow(capacity, tick, fallback, range, List.copyOf(rows));
            return sideWindow;
        }

        private void clearMechanicalDisplay() {
            mechanicalDisplay.reset();
            mechanicalFrameRevisions.clear();
            mechanicalLayoutPixels = List.of();
            mechanicalLayout = null;
        }

        private boolean serverSessionRestarted(List<SonarFrame> serverFrames) {
            if (serverFrames.isEmpty()) return false;
            long localMaxEpoch = current == null ? Long.MIN_VALUE : current.epoch();
            for (long epoch : completed.keySet()) localMaxEpoch = Math.max(localMaxEpoch, epoch);
            long incomingMaxEpoch = Long.MIN_VALUE;
            for (SonarFrame frame : serverFrames) {
                incomingMaxEpoch = Math.max(incomingMaxEpoch, frame.epoch());
                SonarFrame existing = completed.get(frame.epoch());
                if (existing != null && existing.startedTick() != frame.startedTick()) return true;
                if (current != null && current.epoch() == frame.epoch()
                        && current.startedTick() != frame.startedTick()) return true;
            }
            return localMaxEpoch != Long.MIN_VALUE && incomingMaxEpoch < localMaxEpoch;
        }
    }

    private record FrameIdentity(long epoch, long startedTick) {}

    private record MechanicalPixelKey(int rangeBin, int bearingDeciDegrees) {
        private static MechanicalPixelKey from(SonarReturn sonarReturn) {
            return new MechanicalPixelKey(sonarReturn.rangeBin(),
                    Math.floorMod(Math.round(SonarRotation.wrap(
                            sonarReturn.bearingDegrees()) * 10), 3600));
        }
    }

    private record MechanicalFrameRevision(List<SonarReturn> returns, List<Float> angles,
                                           boolean completed) {
        private static MechanicalFrameRevision from(SonarFrame frame, boolean completed) {
            return new MechanicalFrameRevision(frame.returns(), frame.scanAngles(), completed);
        }
    }

    private record ClientSnapshotSignature(int range, int sector, int verticalSector,
                                           org.rassvet.create_echo_radars.content.sonar.SonarType sonarType,
                                           int horizontalBeams,
                                           int rotationDirection,
                                           boolean autoHeight, Vec3 origin, Vec3 forward,
                                           Vec3 right, Vec3 up) {
        private static ClientSnapshotSignature from(SonarMonitorSnapshot snapshot) {
            boolean rotating = snapshot.sonarType()
                    == SonarType.MECHANICAL_IMAGING_C;
            boolean waterfall = snapshot.sonarType()
                    == SonarType.SIDE_SCAN_D;
            boolean relativeDisplay = rotating || waterfall || snapshot.sonarType()
                    == SonarType.FORWARD_LOOKING_F;
            return new ClientSnapshotSignature(snapshot.range(), snapshot.horizontalSector(),
                    snapshot.verticalSector(), snapshot.sonarType(), snapshot.horizontalBeams(),
                    rotating ? Float.compare(snapshot.scanAngularSpeed(), 0) : 0,
                    snapshot.autoHeight(), relativeDisplay ? Vec3.ZERO : snapshot.origin(),
                    relativeDisplay ? Vec3.ZERO : snapshot.forward(),
                    relativeDisplay ? Vec3.ZERO : snapshot.right(),
                    relativeDisplay ? Vec3.ZERO : snapshot.up());
        }
    }

    private static void renderTracks(MonitorBlockEntity monitor, SonarMonitorSnapshot snapshot,
                                     PoseStack poseStack, MultiBufferSource buffers,
                                     SonarDisplayLayout.Area area, int displayRange,
                                     String hoveredTrackId, boolean screen, boolean labels,
                                     EchoSounderDepth.Surface surface) {
        if (snapshot.dry()) return;
        var tracks = monitor.getTracks();
        if (tracks.isEmpty()) return;
        var position = ClientConfig.sideScanDataPosition();
        SonarPlot plot = new SonarPlot(snapshot, area, displayRange, position.alongX(),
                position.newestAtMinimum(snapshot.mirrorDisplay()));
        // The visible marker occupies only a small fraction of Radars' sprite.
        float radius = area.minSize() * 0.5f;
        String hovered = screen ? hoveredTrackId : monitor.getHoveredEntity();
        for (RadarTrack track : tracks) {
            var point = plot.marker(track.position());
            if (point == null) continue;
            float x = (float) point.x();
            float z = (float) point.z();
            Color color = trackColor(monitor, track);
            SonarPalette.Rgb marker;
            if (surface != null) {
                float depth = surface.depthAtPosition(area, x, z);
                SonarPalette.Rgb background = Float.isNaN(depth)
                        ? new SonarPalette.Rgb(0.012f, 0.023f, 0.031f)
                        : ClientConfig.palette().color(1 - Math.min(1, depth / displayRange));
                marker = contrastingMarkerColor(background, color);
            } else {
                marker = new SonarPalette.Rgb(color.getRedAsFloat(), color.getGreenAsFloat(), color.getBlueAsFloat());
            }
            renderSprite(track.getSprite(), poseStack, buffers, x, z, radius,
                    marker.red(), marker.green(), marker.blue(), 1);
            if (track.id().equals(hovered)) {
                renderSprite(MonitorSprite.TARGET_HOVERED, poseStack, buffers, x, z, radius, 1, 1, 1, 1);
            }
            if (track.id().equals(monitor.getSelectedEntity())) {
                renderSprite(MonitorSprite.TARGET_SELECTED, poseStack, buffers, x, z, radius, 1, 1, 1, 1);
            }
            if (labels) renderTrackLabel(track, monitor, poseStack, buffers, area, x, z,
                    screen, surface == null ? LABEL_DEPTH + 0.001f : LABEL_DEPTH, snapshot.mirrorDisplay());
        }
    }

    private static void renderTrackLabel(RadarTrack track, MonitorBlockEntity monitor,
                                         PoseStack poseStack, MultiBufferSource buffers,
                                         SonarDisplayLayout.Area area, float x, float z,
                                         boolean screen, float depth, boolean mirrored) {
        String label = trackLabel(track, monitor);
        if (label == null || label.isBlank()) return;
        float configuredScale = screen ? RadarConfig.client().monitorTextScale.getF() : 0.5f;
        if (configuredScale <= 0) return;
        Font font = Minecraft.getInstance().font;
        float scale = rulerScale(area.minSize(), 1.0f, screen) * configuredScale / 0.5f;
        float halfWidth = font.width(label) * scale * 0.5f;
        float xPosition = Math.max(area.left() + halfWidth,
                Math.min(area.right() - halfWidth, x));
        float zPosition = Math.min(area.top() - font.lineHeight * scale,
                z + area.minSize() * 0.027f);
        poseStack.pushPose();
        poseStack.translate(xPosition, depth, zPosition);
        poseStack.mulPose(Axis.XP.rotationDegrees(90));
        poseStack.scale(mirrored ? -scale : scale, scale, scale);
        font.drawInBatch(label, -font.width(label) / 2f, 0, 0xffffffff, false,
                poseStack.last().pose(), buffers, Font.DisplayMode.NORMAL, 0, 0xF000F0);
        poseStack.popPose();
    }

    private static String trackLabel(RadarTrack track, MonitorBlockEntity monitor) {
        if (monitor.getLevel() == null || (track.trackCategory() != TrackCategory.PLAYER
                && !"Sable:ship".equals(track.entityType()))) return null;
        UUID id;
        try {
            id = UUID.fromString(track.id());
        } catch (IllegalArgumentException ignored) {
            return null;
        }
        if ("Sable:ship".equals(track.entityType())) {
            IDManager.IDRecord record = IDManager.getIDRecordByShipId(id);
            return record == null ? null : record.name();
        }
        if (track.trackCategory() == TrackCategory.PLAYER) {
            Player player = monitor.getLevel().getPlayerByUUID(id);
            return player == null ? null : player.getName().getString();
        }
        return null;
    }

    private static Color trackColor(MonitorBlockEntity monitor, RadarTrack track) {
        var filter = ((SonarMonitorExtension) monitor).createEchoRadars$getDetectionConfig();
        return filter == null ? track.getColor() : filter.getColor(track);
    }

    private static void renderLabels(SonarMonitorSnapshot snapshot, PoseStack poseStack,
                                     MultiBufferSource buffers, SonarDisplayLayout.Area area, int displayRange,
                                     boolean screen) {
        float scale = rulerScale(area.minSize(), LABEL_SCALE, screen);
        // Halfway between the two rightmost rays, away from their angle labels.
        double rangeLabelBearing = Math.toRadians(
                snapshot.horizontalSector() * RANGE_LABEL_BEARING_FRACTION);
        for (int ring = 1; ring <= 4; ring++) {
            Vec3 point = displayPoint(SonarDisplayProjection.project(ring / 4f,
                    rangeLabelBearing, snapshot.horizontalSector()),
                    area);
            drawLabel(Integer.toString(Math.max(1, displayRange * ring / 4)),
                    (float) point.x, (float) point.z, poseStack, buffers, scale, snapshot.mirrorDisplay());
        }
        Vec3 apex = displayPoint(SonarDisplayProjection.project(0, 0,
                snapshot.horizontalSector()), area);
        for (int ray = 0; ray <= 4; ray++) {
            int angle = Math.round(-snapshot.horizontalSector() / 2f
                    + snapshot.horizontalSector() * ray / 4f);
            Vec3 point = displayPoint(SonarDisplayProjection.project(0.965f,
                    Math.toRadians(angle), snapshot.horizontalSector()), area);
            String text = (angle > 0 ? "+" : "") + angle + "°";
            Vec3 labelPoint = offsetLabelFromLine(text, point, apex, area, scale);
            drawLabel(text, (float) labelPoint.x, (float) labelPoint.z,
                    poseStack, buffers, scale, snapshot.mirrorDisplay());
        }
    }

    private record SideScanFrameCache(SonarFrame frame, SonarWaterfallRow pixels, int range) {}
    private record SideScanWindow(int capacity, long tick, int fallback, int range, List<SideScanFrameCache> rows) {}

    private static Vec3 offsetLabelFromLine(String text, Vec3 point, Vec3 lineOrigin,
                                            SonarDisplayLayout.Area area, float scale) {
        double dx = point.x - lineOrigin.x;
        double dz = point.z - lineOrigin.z;
        double length = Math.hypot(dx, dz);
        if (length < 1.0e-5) return point;

        Font font = Minecraft.getInstance().font;
        float clearance = scale * (Math.max(font.width(text) * 0.5f,
                font.lineHeight * 0.5f) + 3);
        double normalX = -dz / length;
        double normalZ = dx / length;
        Vec3 first = point.add(normalX * clearance, 0, normalZ * clearance);
        Vec3 second = point.add(-normalX * clearance, 0, -normalZ * clearance);

        // Prefer the side nearer the display centre. This pushes the two outside labels
        // inward and keeps their enlarged glyphs clear of the sector boundary.
        Vec3 chosen = distanceToDisplayCenter(first, area) <= distanceToDisplayCenter(second, area)
                ? first : second;
        float halfWidth = font.width(text) * scale * 0.5f;
        float halfHeight = font.lineHeight * scale * 0.5f;
        return new Vec3(
                Math.max(area.left() + halfWidth,
                        Math.min(area.right() - halfWidth, chosen.x)),
                0,
                Math.max(area.bottom() + halfHeight,
                        Math.min(area.top() - halfHeight, chosen.z)));
    }

    private static double distanceToDisplayCenter(Vec3 point, SonarDisplayLayout.Area area) {
        double dx = point.x - area.centerX();
        double dz = point.z - area.centerZ();
        return dx * dx + dz * dz;
    }

    private static float rulerScale(float size, float multiplier, boolean screen) {
        // The large GUI fits every panel to the same viewport, even for 5x5 and larger walls.
        return screen ? 0.00160f * size * multiplier : labelScale(size, multiplier);
    }

    private static void drawEchoSounderLabel(String text, float x, float z, PoseStack poseStack,
                                             MultiBufferSource buffers, float size,
                                             float scaleMultiplier, SonarDisplayLayout.Area area, boolean mirrored) {
        Font font = Minecraft.getInstance().font;
        float scale = 0.0022f * (size / 2f) * scaleMultiplier;
        float inset = area.minSize() * 0.01f;
        float halfWidth = font.width(text) * scale * 0.5f;
        float halfHeight = font.lineHeight * scale * 0.5f;
        float safeX = Math.max(area.left() + inset + halfWidth,
                Math.min(area.right() - inset - halfWidth, x));
        float safeZ = Math.max(area.bottom() + inset + halfHeight,
                Math.min(area.top() - inset - halfHeight, z));
        poseStack.pushPose();
        poseStack.translate(safeX, LABEL_DEPTH, safeZ);
        poseStack.mulPose(Axis.XP.rotationDegrees(90));
        poseStack.scale(mirrored ? -scale : scale, scale, scale);
        font.drawInBatch(text, -font.width(text) / 2f, -font.lineHeight / 2f,
                0xdde8e8e8, false, poseStack.last().pose(), buffers,
                Font.DisplayMode.NORMAL, 0, 0xF000F0);
        poseStack.popPose();
    }

    private static void drawLabel(String text, float x, float z, PoseStack poseStack,
                                  MultiBufferSource buffers, float scale, boolean mirrored) {
        Font font = Minecraft.getInstance().font;
        poseStack.pushPose();
        poseStack.translate(x, LABEL_DEPTH, z);
        poseStack.mulPose(Axis.XP.rotationDegrees(90));
        poseStack.scale(mirrored ? -scale : scale, scale, scale);
        font.drawInBatch(text, -font.width(text) / 2f, -font.lineHeight / 2f,
                0xffe6f0f3, false,
                poseStack.last().pose(), buffers, Font.DisplayMode.NORMAL, 0x9c050b0e, 0xF000F0);
        poseStack.popPose();
    }

    private static float labelScale(float size, float scaleMultiplier) {
        return 0.0022f * Math.min(1.35f, size / 2f) * scaleMultiplier;
    }

    private static Vec3 displayPoint(SonarDisplayProjection.Point point, SonarDisplayLayout.Area area) {
        return new Vec3(area.centerX() + point.x() * area.width() * 0.5, 0,
                area.centerZ() + point.z() * area.height() * 0.5);
    }

    private static Vec3 circularPoint(SonarDisplayProjection.Point point,
                                      SonarDisplayLayout.Area area,
                                      SonarDisplayLayout.CircularGeometry circle) {
        return new Vec3(area.centerX() + point.x() * circle.radius(), 0,
                area.centerZ() + point.z() * circle.radius());
    }

    private static SonarDisplayLayout.Area displayArea(MonitorBlockEntity monitor) {
        SonarMonitorDimensions dimensions = ((SonarMonitorExtension) monitor)
                .createEchoRadars$getMonitorDimensions();
        return SonarDisplayLayout.area(dimensions);
    }

    private static int displayRange(SonarMonitorSnapshot snapshot) {
        return snapshot.effectiveDisplayRange();
    }

    private static float revealAlpha(float distance, float revealProgress, float revealBand) {
        if (revealProgress >= 1) return 1;
        if (distance >= revealProgress) return 0;
        float fadeStart = Math.max(0, revealProgress - revealBand);
        if (distance <= fadeStart) return 1;
        float t = (revealProgress - distance) / Math.max(1.0e-4f, revealBand);
        return t * t * (3 - 2 * t);
    }

    private static void renderSprite(MonitorSprite sprite, PoseStack poseStack, MultiBufferSource buffers,
                                     float x, float z, float radius, float red, float green, float blue, float alpha) {
        VertexConsumer buffer = buffers.getBuffer(RenderType.entityTranslucent(sprite.getTexture()));
        quad(buffer, poseStack.last(), x - radius, x + radius, z - radius, z + radius,
                TRACK_DEPTH, red, green, blue, alpha);
    }

    private static void wedge(VertexConsumer buffer, PoseStack.Pose pose, float apexX, float apexZ,
                              Vec3 first, Vec3 second, float depth,
                              float red, float green, float blue, float alpha) {
        addVertex(buffer, pose, apexX, depth, apexZ, red, green, blue, alpha, 0.5f, 1);
        addVertex(buffer, pose, (float) second.x, depth, (float) second.z, red, green, blue, alpha, 1, 0);
        addVertex(buffer, pose, (float) first.x, depth, (float) first.z, red, green, blue, alpha, 0, 0);
        addVertex(buffer, pose, apexX, depth, apexZ, red, green, blue, alpha, 0.5f, 1);
    }

    private static void colorWedge(VertexConsumer buffer, PoseStack.Pose pose, float apexX, float apexZ,
                                   Vec3 first, Vec3 second, float depth,
                                   float red, float green, float blue, float alpha) {
        addColorVertex(buffer, pose, apexX, depth, apexZ, red, green, blue, alpha);
        addColorVertex(buffer, pose, (float) second.x, depth, (float) second.z, red, green, blue, alpha);
        addColorVertex(buffer, pose, (float) first.x, depth, (float) first.z, red, green, blue, alpha);
        addColorVertex(buffer, pose, apexX, depth, apexZ, red, green, blue, alpha);
    }

    private static void quad(VertexConsumer buffer, PoseStack.Pose pose, float left, float right,
                             float bottom, float top, float depth,
                             float red, float green, float blue, float alpha) {
        addVertex(buffer, pose, left, depth, bottom, red, green, blue, alpha, 0, 1);
        addVertex(buffer, pose, right, depth, bottom, red, green, blue, alpha, 1, 1);
        addVertex(buffer, pose, right, depth, top, red, green, blue, alpha, 1, 0);
        addVertex(buffer, pose, left, depth, top, red, green, blue, alpha, 0, 0);
    }

    private static void opaqueEchoQuad(VertexConsumer buffer, PoseStack.Pose pose, float left, float right,
                                       float bottom, float top, int color) {
        var transform = pose.pose();
        buffer.addVertex(transform, left, ECHO_DEPTH, bottom).setColor(color);
        buffer.addVertex(transform, right, ECHO_DEPTH, bottom).setColor(color);
        buffer.addVertex(transform, right, ECHO_DEPTH, top).setColor(color);
        buffer.addVertex(transform, left, ECHO_DEPTH, top).setColor(color);
    }

    private static void colorQuad(VertexConsumer buffer, PoseStack.Pose pose, float left, float right,
                                  float bottom, float top, float depth,
                                  float red, float green, float blue, float alpha) {
        addColorVertex(buffer, pose, left, depth, bottom, red, green, blue, alpha);
        addColorVertex(buffer, pose, right, depth, bottom, red, green, blue, alpha);
        addColorVertex(buffer, pose, right, depth, top, red, green, blue, alpha);
        addColorVertex(buffer, pose, left, depth, top, red, green, blue, alpha);
    }

    private static void colorQuad(VertexConsumer buffer, PoseStack.Pose pose,
                                  Vec3 first, Vec3 second, Vec3 third, Vec3 fourth, float depth,
                                  float red, float green, float blue, float alpha) {
        addColorVertex(buffer, pose, (float) first.x, depth, (float) first.z, red, green, blue, alpha);
        addColorVertex(buffer, pose, (float) second.x, depth, (float) second.z, red, green, blue, alpha);
        addColorVertex(buffer, pose, (float) third.x, depth, (float) third.z, red, green, blue, alpha);
        addColorVertex(buffer, pose, (float) fourth.x, depth, (float) fourth.z, red, green, blue, alpha);
    }

    private static void addVertex(VertexConsumer buffer, PoseStack.Pose pose, float x, float y, float z,
                                  float red, float green, float blue, float alpha, float u, float v) {
        buffer.addVertex(pose.pose(), x, y, z)
                .setColor(red, green, blue, alpha)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(0xF000F0)
                .setNormal(pose, 0, 1, 0);
    }

    private static void addColorVertex(VertexConsumer buffer, PoseStack.Pose pose,
                                       float x, float y, float z,
                                       float red, float green, float blue, float alpha) {
        buffer.addVertex(pose.pose(), x, y, z).setColor(red, green, blue, alpha);
    }

    /**
     * Draws the decorative sonar grid through a fixed-resolution raster. A 256 px logical
     * surface keeps the pixel-art character of Create: Radars while giving large sonar displays
     * smoother arcs and diagonals than its original 128 px sprites. Echo pixels are rendered
     * elsewhere and never pass here.
     */
    private static void renderMechanicalSweep(VertexConsumer buffer, PoseStack.Pose pose,
                                              SonarDisplayLayout.Area area, float radius,
                                              double sweepAngle, float speed, SonarPalette.Rgb color) {
        double dx = Math.sin(sweepAngle);
        double dz = Math.cos(sweepAngle);
        double halfWidth = area.minSize() / 1024.0;
        double startX = area.centerX() - dx * halfWidth;
        double startZ = area.centerZ() - dz * halfWidth;
        double endX = area.centerX() + dx * radius;
        double endZ = area.centerZ() + dz * radius;
        double sideX = -dz * halfWidth;
        double sideZ = dx * halfWidth;
        if (Math.abs(speed) > 1e-5f) {
            // A narrow fading trail indicates rotation direction, below the measured returns.
            float cx = area.centerX(), cz = area.centerZ();
            float x = (float) endX, z = (float) endZ;
            double step = Math.copySign(Math.toRadians(1.5), speed);
            for (int i = 1; i <= 8; i++) {
                double angle = sweepAngle - step * i;
                float nx = cx + (float) Math.sin(angle) * radius;
                float nz = cz + (float) Math.cos(angle) * radius;
                float alpha = (9 - i) * 0.014f;
                addColorVertex(buffer, pose, cx, SWEEP_DEPTH, cz, color.red(), color.green(), color.blue(), alpha);
                addColorVertex(buffer, pose, x, SWEEP_DEPTH, z, color.red(), color.green(), color.blue(), alpha);
                addColorVertex(buffer, pose, nx, SWEEP_DEPTH, nz, color.red(), color.green(), color.blue(), alpha - 0.014f);
                addColorVertex(buffer, pose, cx, SWEEP_DEPTH, cz, color.red(), color.green(), color.blue(), alpha - 0.014f);
                x = nx;
                z = nz;
            }
        }
        colorQuad(buffer, pose,
                new Vec3(startX - sideX, 0, startZ - sideZ),
                new Vec3(endX - sideX, 0, endZ - sideZ),
                new Vec3(endX + sideX, 0, endZ + sideZ),
                new Vec3(startX + sideX, 0, startZ + sideZ),
                SWEEP_DEPTH, color.red(), color.green(), color.blue(), 0.92f);
    }
}

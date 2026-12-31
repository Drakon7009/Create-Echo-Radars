package org.rassvet.create_echo_radars.client;

import com.happysg.radar.block.monitor.MonitorBlockEntity;
import com.happysg.radar.block.monitor.MonitorSelectionPacket;
import com.happysg.radar.block.radar.track.RadarTrack;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.lwjgl.glfw.GLFW;
import org.rassvet.create_echo_radars.content.sonar.SonarPlot;
import org.rassvet.create_echo_radars.content.sonar.SonarDisplayLayout;
import org.rassvet.create_echo_radars.content.sonar.SonarMonitorDimensions;
import org.rassvet.create_echo_radars.content.sonar.SonarMonitorExtension;
import org.rassvet.create_echo_radars.content.sonar.SonarMonitorSnapshot;
import org.rassvet.create_echo_radars.content.sonar.SonarType;

public final class SonarMonitorScreen extends Screen {
    private static final ResourceLocation MONITOR_GUI = ResourceLocation.fromNamespaceAndPath(
            "create_radar", "textures/gui/monitor_gui.png");
    private static final int TARGET_TEXTURE_SIZE = 512;
    private static final int TARGET_UI_PIXELS = 900;
    private static final int GRID_MARGIN_PIXELS = 21;
    private static final double TRACK_HIT_RADIUS = 12;

    private static final String TEXT = "monitor.create_echo_radars.";
    private final BlockPos controllerPos;
    private boolean paletteChanged;
    private int uiSize;
    private float uiScale;
    private int left;
    private int top;
    private float displayLeft;
    private float displayTop;
    private float displayWidth;
    private float displayHeight;
    private float displayScale;

    public SonarMonitorScreen(BlockPos controllerPos) {
        super(Component.translatable("block.create_echo_radars.sonar"));
        this.controllerPos = controllerPos.immutable();
    }

    @Override
    protected void init() {
        super.init();
        recalculateUiBounds();
    }

    @Override
    public void resize(Minecraft minecraft, int width, int height) {
        super.resize(minecraft, width, height);
        recalculateUiBounds();
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, width, height, 0x8503080c);
        drawPanelBackground(graphics);
        MonitorBlockEntity monitor = getController();
        SonarMonitorSnapshot snapshot = snapshot(monitor);
        if (monitor == null || snapshot == null || !monitor.isLinked()) {
            graphics.drawCenteredString(font, Component.translatable("create_radar.monitor.offline"),
                    width / 2, height / 2 - 4, 0xffffff);
            super.render(graphics, mouseX, mouseY, partialTick);
            return;
        }

        updateDisplayBounds(monitor);
        SonarDisplayLayout.Area area = displayArea(monitor);
        SonarPlot plot = SonarMonitorRenderer.plot(monitor, snapshot, true);
        String hoveredTrackId = findTrack(monitor, plot, area, mouseX, mouseY);
        var poseStack = graphics.pose();
        poseStack.pushPose();
        poseStack.translate(displayLeft - area.left() * displayScale,
                displayTop - area.bottom() * displayScale, 10);
        poseStack.scale(displayScale, -displayScale, 1);
        poseStack.mulPose(Axis.XP.rotationDegrees(90));
        // Screen.render receives the frame delta in 1.21.1, not the current tick fraction.
        // The sweep angle needs the same interpolation time as the monitor in the world.
        float gamePartialTick = Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(true);
        SonarMonitorRenderer.renderScreen(monitor, snapshot, poseStack, graphics.bufferSource(),
                gamePartialTick, hoveredTrackId);
        poseStack.popPose();
        graphics.flush();
        super.render(graphics, mouseX, mouseY, partialTick);
        drawReadout(graphics, monitor, plot, area, mouseX, mouseY);
    }

    private void drawReadout(GuiGraphics graphics, MonitorBlockEntity monitor, SonarPlot plot, SonarDisplayLayout.Area area,
                             int mouseX, int mouseY) {
        SonarMonitorSnapshot snapshot = plot.snapshot();
        int half = Math.min(width / 2 - 4, Math.max(135, uiSize / 2));
        int x0 = width / 2 - half;
        int x1 = width / 2 + half;
        int accent = snapshot.dry() ? 0xffffb85b : ClientConfig.palette().color(0.86f).argb(255);
        int y = top - 15;
        graphics.fill(x0, y, x1, y + 14, 0xf00c151a);
        graphics.fill(x0, y, x0 + 2, y + 14, accent);
        Component type = Component.translatable("block.create_echo_radars." + snapshot.sonarType().registryName());
        var extension = (SonarMonitorExtension) monitor;
        var sources = extension.createEchoRadars$sources();
        if (!extension.createEchoRadars$isSyntheticSnapshot() && sources.count() > 1) {
            type = Component.translatable(TEXT + "sources", sources.index() + 1, sources.count()).append("  ").append(type);
        }
        Component status = snapshot.dry() ? Component.translatable(TEXT + "dry")
                : Component.translatable(TEXT + "scale", plot.range());
        int statusWidth = font.width(status);
        graphics.drawString(font, font.plainSubstrByWidth(type.getString(), x1 - x0 - statusWidth - 18),
                x0 + 6, y + 3, 0xffe6eef0, false);
        graphics.drawString(font, status, x1 - 5 - statusWidth, y + 3, accent, false);

        int footer = top + uiSize + 1;
        graphics.fill(x0, footer, x1, footer + 14, 0xf00c151a);
        Component palette = Component.translatable("config.create_echo_radars.palette."
                + ClientConfig.palette().name().toLowerCase(java.util.Locale.ROOT));
        Component change = Component.translatable(TEXT + "palette_key", palette);
        double displayedX = area.left() + (mouseX - displayLeft) / displayScale;
        double x = plot.sourceX(area, displayedX);
        double z = area.bottom() + (mouseY - displayTop) / displayScale;
        var reading = plot.measure(x, z);
        Component hint;
        if (snapshot.dry()) {
            hint = Component.translatable("readout.create_echo_radars.dry");
        } else if (snapshot.sonarType() == SonarType.ECHO_SOUNDER_A
                && x >= plot.area().left() && x <= plot.area().right()
                && z >= plot.area().bottom() && z <= plot.area().top()) {
            float depth = SonarMonitorRenderer.echoSounderDepthAt(monitor, snapshot, displayedX, z);
            Component value = Float.isNaN(depth) ? Component.literal("--")
                    : Component.translatable(TEXT + "scale", Math.round(depth * 10) / 10.0);
            hint = Component.translatable(TEXT + "depth_cursor", value);
        } else if (reading == null || !insideDisplay(mouseX, mouseY)) {
            hint = Component.translatable(TEXT + "select_hint");
        } else {
            // Side scan measures distance across a historical row. Bearing would imply a live contact.
            double metres = Math.round(reading.metres() * 10) / 10.0;
            int angle = (int) Math.round(reading.bearingDegrees());
            if (angle == 360) angle = 0;
            hint = snapshot.sonarType() == SonarType.SIDE_SCAN_D
                    ? Component.translatable(TEXT + "waterfall_cursor", metres, plot.ageSeconds(x, z))
                    : Component.translatable(TEXT + "cursor", metres, angle);
        }
        int changeWidth = font.width(change);
        graphics.drawString(font, font.plainSubstrByWidth(hint.getString(), x1 - x0 - changeWidth - 16),
                x0 + 5, footer + 3, 0xffc7dce0, false);
        graphics.drawString(font, change, x1 - 5 - changeWidth, footer + 3, accent, false);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_LEFT && cycleSource(-1)) return true;
        if (keyCode == GLFW.GLFW_KEY_RIGHT && cycleSource(1)) return true;
        if (keyCode != GLFW.GLFW_KEY_P || hasControlDown() || hasAltDown()) {
            return super.keyPressed(keyCode, scanCode, modifiers);
        }
        var values = SonarPalette.values();
        int delta = hasShiftDown() ? -1 : 1;
        ClientConfig.setPalette(values[Math.floorMod(ClientConfig.palette().ordinal() + delta, values.length)]);
        paletteChanged = true;
        return true;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (vertical != 0 && cycleSource(vertical > 0 ? -1 : 1)) return true;
        return super.mouseScrolled(x, y, horizontal, vertical);
    }

    private boolean cycleSource(int step) {
        MonitorBlockEntity monitor = getController();
        if (monitor == null || !monitor.isLinked()) return false;
        var extension = (SonarMonitorExtension) monitor;
        return !extension.createEchoRadars$isSyntheticSnapshot() && extension.createEchoRadars$sources().cycle(step);
    }

    @Override
    public void removed() {
        if (paletteChanged && ClientConfig.SPEC.isLoaded()) ClientConfig.SPEC.save();
        paletteChanged = false;
        super.removed();
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0 || !insideDisplay(mouseX, mouseY)) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        MonitorBlockEntity monitor = getController();
        SonarMonitorSnapshot snapshot = snapshot(monitor);
        if (monitor == null || snapshot == null || snapshot.dry() || !monitor.isLinked()) return false;
        updateDisplayBounds(monitor);
        String selectedId = findTrack(monitor, SonarMonitorRenderer.plot(monitor, snapshot, true),
                displayArea(monitor), mouseX, mouseY);
        monitor.selectedEntity = selectedId;
        MonitorSelectionPacket.send(controllerPos, selectedId);
        return true;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private MonitorBlockEntity getController() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) return null;
        BlockEntity blockEntity = minecraft.level.getBlockEntity(controllerPos);
        if (!(blockEntity instanceof MonitorBlockEntity monitor)) return null;
        return monitor.isController() ? monitor : monitor.getController();
    }

    private static SonarMonitorSnapshot snapshot(MonitorBlockEntity monitor) {
        return monitor == null ? null
                : ((SonarMonitorExtension) monitor).createEchoRadars$getSonarSnapshot();
    }

    private void recalculateUiBounds() {
        double guiScale = Minecraft.getInstance().getWindow().getGuiScale();
        if (guiScale <= 0) guiScale = 1;
        uiSize = (int) Math.round(TARGET_UI_PIXELS / guiScale);
        int maximumSize = Math.max(1, Math.min(width - 8, height - 34));
        uiSize = Mth.clamp(uiSize, Math.min(120, maximumSize), maximumSize);
        uiScale = uiSize / (float) TARGET_TEXTURE_SIZE;
        left = (width - uiSize) / 2;
        top = (height - uiSize) / 2;
    }

    private void drawPanelBackground(GuiGraphics graphics) {
        RenderSystem.enableBlend();
        graphics.blit(MONITOR_GUI, left, top, 0, 0, uiSize, uiSize, uiSize, uiSize);
        RenderSystem.disableBlend();
    }

    private void updateDisplayBounds(MonitorBlockEntity monitor) {
        SonarMonitorDimensions dimensions = ((SonarMonitorExtension) monitor)
                .createEchoRadars$getMonitorDimensions();
        float frameMargin = Math.round(GRID_MARGIN_PIXELS * uiScale);
        float availableWidth = Math.max(1, uiSize - frameMargin * 2);
        float availableHeight = Math.max(1, uiSize - frameMargin * 2);
        displayScale = Math.min(availableWidth / dimensions.width(), availableHeight / dimensions.height());
        displayWidth = dimensions.width() * displayScale;
        displayHeight = dimensions.height() * displayScale;
        displayLeft = left + frameMargin + (availableWidth - displayWidth) * 0.5f;
        displayTop = top + frameMargin + (availableHeight - displayHeight) * 0.5f;
    }

    private boolean insideDisplay(double mouseX, double mouseY) {
        return mouseX >= displayLeft && mouseX <= displayLeft + displayWidth
                && mouseY >= displayTop && mouseY <= displayTop + displayHeight;
    }

    private String findTrack(MonitorBlockEntity monitor, SonarPlot plot, SonarDisplayLayout.Area area,
                             double mouseX, double mouseY) {
        if (plot.snapshot().dry() || displayScale <= 0 || !insideDisplay(mouseX, mouseY)) return null;
        double x = plot.sourceX(area, area.left() + (mouseX - displayLeft) / displayScale);
        double z = area.bottom() + (mouseY - displayTop) / displayScale;
        String bestId = null;
        double radius = TRACK_HIT_RADIUS / displayScale;
        double bestDistance = radius * radius;
        for (RadarTrack track : monitor.getTracks()) {
            var point = plot.marker(track.position());
            if (point == null) continue;
            double dx = point.x() - x;
            double dz = point.z() - z;
            double distance = dx * dx + dz * dz;
            if (distance < bestDistance) {
                bestDistance = distance;
                bestId = track.id();
            }
        }
        return bestId;
    }

    private static SonarDisplayLayout.Area displayArea(MonitorBlockEntity monitor) {
        SonarMonitorDimensions dimensions = ((SonarMonitorExtension) monitor)
                .createEchoRadars$getMonitorDimensions();
        return SonarDisplayLayout.area(dimensions);
    }
}

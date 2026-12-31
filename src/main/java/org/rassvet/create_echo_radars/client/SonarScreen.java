package org.rassvet.create_echo_radars.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.simibubi.create.content.kinetics.base.KineticBlockEntityRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.RenderTypeHelper;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;
import org.rassvet.create_echo_radars.CreateEchoRadars;
import org.rassvet.create_echo_radars.ModNetworking;
import org.rassvet.create_echo_radars.config.SyncedServerConfig;
import org.rassvet.create_echo_radars.content.sonar.SonarBlock;
import org.rassvet.create_echo_radars.content.sonar.SonarBlockEntity;
import org.rassvet.create_echo_radars.content.sonar.SonarMenu;
import org.rassvet.create_echo_radars.content.sonar.SonarOrientation;
import org.rassvet.create_echo_radars.content.sonar.SonarRangeLimit;
import org.rassvet.create_echo_radars.content.sonar.SonarType;

import java.time.Duration;
import java.util.function.BooleanSupplier;

import static org.rassvet.create_echo_radars.client.SonarPreviewView.CONTROLS_WIDTH;

public class SonarScreen extends AbstractContainerScreen<SonarMenu> {
    private static final ResourceLocation TEXTURE = ResourceLocation.fromNamespaceAndPath(
            CreateEchoRadars.MOD_ID, "textures/gui/sonar_settings.png");
    private static final ResourceLocation BLOCKER_TEXTURE = ResourceLocation.fromNamespaceAndPath(
            CreateEchoRadars.MOD_ID, "textures/gui/sonar_settings_blocker.png");
    private static final int TEXTURE_WIDTH = 256;
    private static final int TEXTURE_HEIGHT = 512;
    private static final int THREE_SLIDER_PANEL_V = 256;
    private static final int SCREEN_HEIGHT = 187;
    private static final int THREE_SLIDER_SCREEN_HEIGHT = 154;
    private static final int SLIDER_WIDTH = 199;
    private static final int SLIDER_HEIGHT = 26;
    private static final int BLOCKER_WIDTH = 189;
    private static final int BLOCKER_HEIGHT = 16;
    /** The preview is angular only. Its length must never be derived from sonar range. */
    private static final double PREVIEW_CONE_LENGTH = 1.55;
    private static final int HORIZONTAL = 0xff8cdbff;
    private static final int VERTICAL = 0xff81eac0;
    private static final int BRASS = 0xffffce82;
    private static final int PREVIEW_TOP = 31;
    private static final int PREVIEW_BOTTOM = 15;
    /** Center of the red forward-looking emitter in sonar.obj, relative to the block center. */
    private static final double FORWARD_PREVIEW_EMITTER_FORWARD_OFFSET = 0.4755;
    private static final double FORWARD_PREVIEW_EMITTER_UP_OFFSET = -0.176;

    private IntSlider range;
    private IntSlider sector;
    private IntSlider verticalSector;
    private IntSlider tiltAngle;
    private boolean draftInitialized;
    private int draftRange;
    private int draftSector;
    private int draftVerticalSector;
    private int draftTiltAngle;
    private boolean draftAutoHeight;
    private boolean draftMirrorDisplay;
    private IconToggleButton mirrorDisplayButton;
    private boolean draftAnglePreviewEnabled;
    private IconToggleButton autoHeightButton;
    private IconToggleButton anglePreviewButton;
    private IntSlider draggedSlider;
    private boolean settingsSent;
    private final SonarPreviewView preview = new SonarPreviewView();
    private final SonarPreviewBeam beam = new SonarPreviewBeam();
    private int previewWidth;
    private boolean rotatingPreview;
    private Settings original;
    private Button undoButton;

    public SonarScreen(SonarMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = CONTROLS_WIDTH + SonarPreviewView.FULL_WIDTH;
        imageHeight = usesThreeSliderLayout(sonarType())
                ? THREE_SLIDER_SCREEN_HEIGHT : SCREEN_HEIGHT;
    }

    @Override
    protected void init() {
        previewWidth = SonarPreviewView.widthFor(width);
        imageWidth = CONTROLS_WIDTH + previewWidth;
        draggedSlider = null;
        rotatingPreview = false;
        super.init();
        SonarType type = sonarType();
        if (!draftInitialized) {
            draftRange = menu.getRange();
            draftSector = usesThreeSliderLayout(type)
                    ? type.defaultHorizontalAngle() : menu.getSector();
            draftVerticalSector = menu.getVerticalSector();
            draftTiltAngle = SonarBlockEntity.clampTilt(type, menu.getTiltAngle());
            draftAutoHeight = menu.isAutoHeight();
            draftMirrorDisplay = menu.isMirrorDisplay();
            draftAnglePreviewEnabled = menu.getSonar() != null
                    && SonarDebugRenderer.isAnglePreviewEnabled(menu.getSonar());
            draftInitialized = true;
        }

        int sliderX = leftPos + 8;
        range = addRenderableWidget(new IntSlider(sliderX, topPos + 23, SLIDER_WIDTH,
                "gui.create_echo_radars.range", SonarBlockEntity.MIN_RANGE,
                SyncedServerConfig.maximumSonarRange(), draftRange, "", this::refreshAnglePreview));
        sector = null;
        int verticalSectorY;
        int tiltAngleY;
        if (usesThreeSliderLayout(type)) {
            draftSector = type.defaultHorizontalAngle();
            verticalSectorY = topPos + 58;
            tiltAngleY = topPos + 91;
        } else {
            sector = addRenderableWidget(new IntSlider(sliderX, topPos + 58, SLIDER_WIDTH,
                    "gui.create_echo_radars.horizontal_sector", SonarBlockEntity.MIN_ANGLE,
                    type.maximumHorizontalAngle(), draftSector, "°", this::onAngleChanged));
            verticalSectorY = topPos + 91;
            tiltAngleY = topPos + 124;
        }
        verticalSector = addRenderableWidget(new IntSlider(sliderX, verticalSectorY, SLIDER_WIDTH,
                "gui.create_echo_radars.vertical_sector", SonarBlockEntity.MIN_ANGLE,
                type.maximumVerticalAngle(), draftVerticalSector, "°", this::onAngleChanged));
        tiltAngle = addRenderableWidget(new IntSlider(sliderX, tiltAngleY, SLIDER_WIDTH,
                "gui.create_echo_radars.tilt_angle", SonarBlockEntity.minimumTilt(type),
                SonarBlockEntity.maximumTilt(type), draftTiltAngle, "°", this::refreshAnglePreview));
        clampRangeToAngles();
        captureDraft();
        if (original == null) {
            original = new Settings(draftRange, draftSector, draftVerticalSector, draftTiltAngle,
                    draftAutoHeight, draftMirrorDisplay);
        }

        int footerY = topPos + (usesThreeSliderLayout(type) ? 131 : 164);
        autoHeightButton = addRenderableWidget(new IconToggleButton(leftPos + 6, footerY,
                6, () -> draftAutoHeight, autoHeightMessage(), () -> {
                    draftAutoHeight = !draftAutoHeight;
                    autoHeightButton.setMessage(autoHeightMessage());
                }));
        anglePreviewButton = addRenderableWidget(new IconToggleButton(leftPos + 25, footerY,
                25, () -> draftAnglePreviewEnabled,
                Component.translatable("gui.create_echo_radars.angle_preview"), () -> {
                    captureDraft();
                    if (minecraft != null && menu.getSonar() != null) {
                        draftAnglePreviewEnabled = SonarDebugRenderer.toggleAnglePreview(menu.getSonar(),
                                draftRange, draftSector, draftVerticalSector, draftTiltAngle);
                        if (minecraft.player != null) {
                            minecraft.player.displayClientMessage(Component.translatable(draftAnglePreviewEnabled
                                    ? "message.create_echo_radars.angle_preview_enabled"
                                    : "message.create_echo_radars.angle_preview_disabled"), true);
                        }
                    }
                }));

        mirrorDisplayButton = addRenderableWidget(new IconToggleButton(leftPos + 44, footerY,
                101, 120, 19, () -> draftMirrorDisplay, mirrorDisplayMessage(), () -> {
                    draftMirrorDisplay = !draftMirrorDisplay;
                    mirrorDisplayButton.setMessage(mirrorDisplayMessage());
                }));

        undoButton = addRenderableWidget(new RevertButton(leftPos + 130, footerY, this::restoreSettings));
        undoButton.active = changed();
        Component apply = Component.translatable("gui.create_echo_radars.apply");
        addRenderableWidget(new ApplyButton(leftPos + 192, footerY, 18, 19, apply, this::onClose))
                .setTooltip(Tooltip.create(apply));
    }

    @Override
    public void onClose() {
        if (!settingsSent && draftInitialized && menu.getSonar() != null) {
            settingsSent = true;
            captureDraft();
            if (changed()) {
                ModNetworking.sendSettings(menu.getSonar().getBlockPos(), draftRange,
                        draftSector, draftVerticalSector, draftTiltAngle, draftAutoHeight, draftMirrorDisplay);
            }
        }
        super.onClose();
    }

    private void captureDraft() {
        if (range == null) return;
        draftRange = range.intValue();
        draftSector = sector == null
                ? sonarType().defaultHorizontalAngle() : sector.intValue();
        draftVerticalSector = verticalSector.intValue();
        draftTiltAngle = tiltAngle.intValue();
    }

    private void refreshAnglePreview() {
        captureDraft();
        if (!draftAnglePreviewEnabled || menu.getSonar() == null) return;
        draftAnglePreviewEnabled = SonarDebugRenderer.updateAnglePreview(menu.getSonar(),
                draftRange, draftSector, draftVerticalSector, draftTiltAngle);
    }

    private boolean changed() {
        return draftRange != original.range || draftSector != original.horizontal
                || draftVerticalSector != original.vertical || draftTiltAngle != original.tilt
                || draftAutoHeight != original.autoHeight || draftMirrorDisplay != original.mirror;
    }

    private void restoreSettings() {
        if (sector != null) sector.setIntValue(original.horizontal);
        verticalSector.setIntValue(original.vertical);
        tiltAngle.setIntValue(original.tilt);
        clampRangeToAngles();
        range.setIntValue(original.range);
        draftAutoHeight = original.autoHeight;
        draftMirrorDisplay = original.mirror;
        autoHeightButton.setMessage(autoHeightMessage());
        mirrorDisplayButton.setMessage(mirrorDisplayMessage());
        refreshAnglePreview();
    }

    private record Settings(int range, int horizontal, int vertical, int tilt, boolean autoHeight, boolean mirror) {}

    private void onAngleChanged() {
        clampRangeToAngles();
        refreshAnglePreview();
    }

    private void clampRangeToAngles() {
        if (range == null || verticalSector == null) return;
        int maximumRange = SonarRangeLimit.effectiveMaximumRange(sonarType(),
                currentHorizontalAngle(), currentVerticalAngle(),
                SyncedServerConfig.maximumSonarRange(), SyncedServerConfig.angleRangeReduction());
        range.clampTo(maximumRange);
    }

    private Component mirrorDisplayMessage() {
        return Component.translatable("gui.create_echo_radars.mirror_display",
                Component.translatable(draftMirrorDisplay
                        ? "config.create_echo_radars.value.on"
                        : "config.create_echo_radars.value.off"));
    }

    private Component autoHeightMessage() {
        return Component.translatable("gui.create_echo_radars.auto_height",
                Component.translatable(draftAutoHeight
                        ? "config.create_echo_radars.value.on"
                        : "config.create_echo_radars.value.off"));
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        renderControlPanel(graphics);
        if (previewWidth == 0) return;
        renderPreviewPanel(graphics);
        int previewLeft = leftPos + CONTROLS_WIDTH + 3;
        graphics.enableScissor(previewLeft, topPos + PREVIEW_TOP,
                leftPos + imageWidth - 1, topPos + imageHeight - PREVIEW_BOTTOM);
        // Screen.render receives frame time, not the interpolation fraction of the current tick.
        float tickFraction = minecraft.getTimer().getGameTimeDeltaPartialTick(true);
        if (sonarType() == SonarType.FORWARD_LOOKING_F) {
            renderSonarModel(graphics, tickFraction);
            renderAngleVolume(graphics, tickFraction);
        } else {
            renderAngleVolume(graphics, tickFraction);
            renderSonarModel(graphics, tickFraction);
        }
        graphics.disableScissor();
    }

    private void renderControlPanel(GuiGraphics graphics) {
        int sourceV = usesThreeSliderLayout(sonarType()) ? THREE_SLIDER_PANEL_V : 0;
        graphics.blit(TEXTURE, leftPos, topPos, 0, sourceV,
                CONTROLS_WIDTH, imageHeight, TEXTURE_WIDTH, TEXTURE_HEIGHT);
    }

    private SonarType sonarType() {
        return menu.getSonar() == null
                ? SonarType.FORWARD_LOOKING_F : menu.getSonar().getSonarType();
    }

    private static boolean usesThreeSliderLayout(SonarType type) {
        return type == SonarType.SIDE_SCAN_D || type == SonarType.MECHANICAL_IMAGING_C;
    }

    private void renderPreviewPanel(GuiGraphics graphics) {
        int x = leftPos + CONTROLS_WIDTH + 2;
        int right = leftPos + imageWidth;
        int centerX = (right + x) / 2;
        int bottom = topPos + imageHeight;
        int centerY = (topPos + PREVIEW_TOP + bottom - PREVIEW_BOTTOM) / 2;
        graphics.fillGradient(x, topPos, right, bottom, 0xff1a303d, 0xff0f1b22);
        for (int col = centerX - ((centerX - x - 1) / 16) * 16; col < right - 1; col += 16) {
            graphics.fill(col, topPos + 16, col + 1, bottom - 15, 0xff203541);
        }
        for (int row = centerY - ((centerY - topPos - 17) / 16) * 16; row < bottom - 15; row += 16) {
            graphics.fill(x + 1, row, right - 1, row + 1, 0xff203541);
        }
        graphics.fill(x, bottom - 15, right, bottom - 14, 0xff335263);
        graphics.fill(x, topPos + 16, x + 1, bottom, 0xff526d79);
        graphics.fill(right - 1, topPos + 16, right, bottom, 0xff05080a);
        graphics.fill(x, bottom - 1, right, bottom, 0xff05080a);
        // Reuse both bevels of the main panel instead of stretching its pixel border.
        graphics.blit(TEXTURE, x, topPos, 0, 0, right - x - 3, 16, TEXTURE_WIDTH, TEXTURE_HEIGHT);
        graphics.blit(TEXTURE, right - 3, topPos, 214, 0, 3, 16, TEXTURE_WIDTH, TEXTURE_HEIGHT);
        Component previewTitle = Component.translatable("gui.create_echo_radars.sector_preview");
        if (font.width(previewTitle) > right - x - 10) {
            previewTitle = Component.translatable("gui.create_echo_radars.sector_short");
        }
        graphics.drawString(font, previewTitle, centerX - font.width(previewTitle) / 2, topPos + 4, 0xfff2f5f7, false);
        String horizontal = "H " + currentHorizontalAngle() + "°";
        String vertical = "V " + currentVerticalAngle() + "°";
        int gap = Math.min(14, Math.max(2, right - x - 6 - font.width(horizontal) - font.width(vertical)));
        int textX = centerX - (font.width(horizontal) + gap + font.width(vertical)) / 2;
        graphics.drawString(font, horizontal, textX, topPos + 20, HORIZONTAL);
        graphics.drawString(font, vertical, textX + font.width(horizontal) + gap, topPos + 20, VERTICAL);
        Component hint = Component.translatable(preview.rotated()
                ? "gui.create_echo_radars.reset_view" : "gui.create_echo_radars.rotate_view");
        graphics.drawCenteredString(font, hint, centerX, bottom - 11, rotatingPreview ? BRASS : 0xffb3d5e0);
    }

    private void renderAngleVolume(GuiGraphics graphics, float tickFraction) {
        if (menu.getSonar() == null) return;
        SonarBlockEntity sonar = menu.getSonar();
        int tiltAngle = currentTiltAngle();
        PreviewPose previewPose = previewPose(sonar, tiltAngle, tickFraction);
        PoseStack poseStack = graphics.pose();
        graphics.flush();
        poseStack.pushPose();
        applyPreviewTransform(poseStack, sonar.getSonarType());
        Matrix4f matrix = poseStack.last().pose();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        beam.draw(matrix, previewPose.origin, previewPose.orientation, previewLength(sonar.getSonarType()),
                currentHorizontalAngle(), currentVerticalAngle(), tiltAngle, sonar.getSonarType());
        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
        poseStack.popPose();
    }

    private void renderSonarModel(GuiGraphics graphics, float partialTick) {
        if (minecraft == null || menu.getSonar() == null) return;
        SonarBlockEntity sonar = menu.getSonar();
        BlockState state = previewBlockState(sonar);
        PoseStack poseStack = graphics.pose();
        graphics.flush();
        poseStack.pushPose();
        applyPreviewTransform(poseStack, sonar.getSonarType());

        RenderSystem.enableDepthTest();
        MultiBufferSource.BufferSource buffers = minecraft.renderBuffers().bufferSource();
        minecraft.getBlockRenderer().renderSingleBlock(state, poseStack, buffers,
                LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, ModelData.EMPTY, null);
        if (sonar.getSonarType() == SonarType.MECHANICAL_IMAGING_C) {
            renderMechanicalParts(sonar, state, partialTick, poseStack, buffers);
        }
        buffers.endBatch();
        poseStack.popPose();
    }

    private static double previewLength(SonarType type) {
        // The rotor's emitter can travel 0.6 * sqrt(2) blocks from the shaft.
        return type == SonarType.MECHANICAL_IMAGING_C ? 1.15 : PREVIEW_CONE_LENGTH;
    }

    private void applyPreviewTransform(PoseStack poseStack, SonarType sonarType) {
        // Frame fixed heads around their transducer. Keep rotating heads centred on the
        // shaft, so a change of RPM cannot move or resize the preview camera.
        double radius = previewLength(sonarType) + switch (sonarType) {
            case MECHANICAL_IMAGING_C -> 0.85;
            case SIDE_SCAN_D -> 0.501;
            default -> 0;
        };
        int bodyHeight = imageHeight - PREVIEW_TOP - PREVIEW_BOTTOM;
        float scale = (float) (Math.min(previewWidth - 8, bodyHeight - 4) / (2 * radius));
        poseStack.translate(leftPos + CONTROLS_WIDTH + 1 + previewWidth / 2.0,
                topPos + PREVIEW_TOP + bodyHeight / 2.0, 100.0);
        poseStack.scale(scale, -scale, scale);
        poseStack.mulPose(Axis.XP.rotationDegrees(preview.pitch()));
        poseStack.mulPose(Axis.YP.rotationDegrees(previewYaw(sonarType) + preview.yaw()));
        switch (sonarType) {
            case FORWARD_LOOKING_F -> poseStack.translate(-0.5, -0.5 + FORWARD_PREVIEW_EMITTER_UP_OFFSET,
                    -0.5 - FORWARD_PREVIEW_EMITTER_FORWARD_OFFSET);
            case ECHO_SOUNDER_A -> poseStack.translate(-0.5, 0.001, -0.5);
            case MECHANICAL_IMAGING_C -> poseStack.translate(-0.5, -0.25, -0.5);
            case SIDE_SCAN_D -> poseStack.translate(-0.5, -0.5 + 1.0 / 32.0, -0.5);
        }
    }

    private static BlockState previewBlockState(SonarBlockEntity sonar) {
        SonarType type = sonar.getSonarType();
        boolean upsideDown = type == SonarType.FORWARD_LOOKING_F
                || type == SonarType.MECHANICAL_IMAGING_C;
        return sonar.getBlockState().getBlock().defaultBlockState()
                .setValue(SonarBlock.FACING, Direction.NORTH)
                .setValue(SonarBlock.UPSIDE_DOWN, upsideDown);
    }

    private static float previewYaw(SonarType type) {
        return type == SonarType.FORWARD_LOOKING_F ? 45.0f : -135.0f;
    }

    private static PreviewPose previewPose(SonarBlockEntity sonar, int tiltAngle, float tickFraction) {
        BlockState state = previewBlockState(sonar);
        Direction facing = state.getValue(SonarBlock.FACING);
        SonarOrientation base = new SonarOrientation(
                Vec3.atLowerCornerOf(facing.getNormal()),
                Vec3.atLowerCornerOf(facing.getClockWise().getNormal()),
                new Vec3(0, 1, 0));
        if (state.getValue(SonarBlock.UPSIDE_DOWN)) {
            base = new SonarOrientation(base.forward().scale(-1),
                    base.right(), base.up().scale(-1));
        }

        float mechanicalAngle = sonar.getMechanicalAngle(tickFraction);
        SonarOrientation unTilted = switch (sonar.getSonarType()) {
            case ECHO_SOUNDER_A -> new SonarOrientation(
                    base.up().scale(-1), base.right(), base.forward());
            case MECHANICAL_IMAGING_C -> new SonarOrientation(
                    base.direction(mechanicalAngle, 0),
                    base.direction(mechanicalAngle + 90, 0), base.up());
            case SIDE_SCAN_D, FORWARD_LOOKING_F -> base;
        };
        Vec3 origin = sonar.getSonarType() == SonarType.FORWARD_LOOKING_F
                ? new Vec3(0.5, 0.5, 0.5)
                .add(unTilted.forward().scale(FORWARD_PREVIEW_EMITTER_FORWARD_OFFSET))
                .add(unTilted.up().scale(FORWARD_PREVIEW_EMITTER_UP_OFFSET))
                : SonarBlockEntity.emitterPosition(new Vec3(0.5, 0.5, 0.5),
                sonar.getSonarType(), unTilted, mechanicalAngle);
        SonarOrientation orientation = sonar.getSonarType() == SonarType.SIDE_SCAN_D
                ? unTilted : SonarBlockEntity.applyTilt(unTilted, tiltAngle);
        return new PreviewPose(origin, orientation);
    }

    private void renderMechanicalParts(SonarBlockEntity sonar, BlockState state,
                                       float partialTick, PoseStack poseStack,
                                       MultiBufferSource.BufferSource buffers) {
        boolean upsideDown = state.getValue(SonarBlock.UPSIDE_DOWN);
        float shaftAngle = KineticBlockEntityRenderer.getAngleForBe(
                sonar, sonar.getBlockPos(), Direction.Axis.Y);
        poseStack.pushPose();
        poseStack.translate(0.5, 0.5, 0.5);
        poseStack.mulPose(Axis.YP.rotation(shaftAngle));
        poseStack.mulPose(Axis.XP.rotationDegrees(upsideDown ? -90 : 90));
        poseStack.translate(-0.5, -0.5, -0.5);
        renderPart(state, poseStack, buffers, minecraft.getModelManager()
                .getModel(MechanicalSonarRenderer.SHAFT_MODEL), RenderType.solid());
        poseStack.popPose();

        poseStack.pushPose();
        poseStack.translate(0.5, 0.5, 0.5);
        if (upsideDown) poseStack.mulPose(Axis.XP.rotationDegrees(180.0f));
        poseStack.mulPose(Axis.YP.rotationDegrees(-sonar.getMechanicalAngle(partialTick)));
        poseStack.translate(-0.5, -0.5, -0.5);
        renderPart(state, poseStack, buffers, minecraft.getModelManager()
                .getModel(MechanicalSonarRenderer.ROTATING_MODEL), RenderType.cutout());
        poseStack.popPose();
    }

    private void renderPart(BlockState state, PoseStack poseStack, MultiBufferSource.BufferSource buffers,
                            BakedModel model, RenderType layer) {
        // Match BlockRenderDispatcher.renderSingleBlock: GUI buffers use entity-format vertices.
        minecraft.getBlockRenderer().getModelRenderer().renderModel(
                poseStack.last(), buffers.getBuffer(RenderTypeHelper.getEntityRenderType(layer, false)),
                state, model, 1.0f, 1.0f, 1.0f,
                LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY,
                ModelData.EMPTY, layer);
    }

    private int currentHorizontalAngle() {
        return sector == null ? draftSector : sector.intValue();
    }

    private int currentVerticalAngle() {
        return verticalSector == null ? draftVerticalSector : verticalSector.intValue();
    }

    private int currentTiltAngle() {
        return tiltAngle == null ? draftTiltAngle : tiltAngle.intValue();
    }

    private record PreviewPose(Vec3 origin, SonarOrientation orientation) {}

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.drawString(font, title, (217 - font.width(title)) / 2, 4, 0xfff2f5f7, false);
        Component limit = Component.translatable("gui.create_echo_radars.range_limit", range.availableMaximum);
        int color = range.availableMaximum < range.max ? 0xff78390e : 0xff294456;
        graphics.drawString(font, limit, 96 - font.width(limit) / 2, imageHeight - 17, color, false);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        clampRangeToAngles();
        captureDraft();
        undoButton.active = changed();
        // AbstractContainerScreen already renders the background, including the 3D preview.
        super.render(graphics, mouseX, mouseY, partialTick);
        if (autoHeightButton != null && autoHeightButton.isHovered()) {
            graphics.renderTooltip(font, autoHeightMessage(), mouseX, mouseY);
        } else if (anglePreviewButton != null && anglePreviewButton.isHovered()) {
            graphics.renderTooltip(font,
                    Component.translatable("gui.create_echo_radars.angle_preview"), mouseX, mouseY);
        } else if (mirrorDisplayButton != null && mirrorDisplayButton.isHovered()) {
            graphics.renderTooltip(font, mirrorDisplayMessage(), mouseX, mouseY);
        } else if (mouseX >= leftPos + 65 && mouseX < leftPos + 129
                && mouseY >= undoButton.getY() && mouseY < undoButton.getY() + undoButton.getHeight()) {
            Component hint = Component.translatable(range.availableMaximum < range.max
                    ? "gui.create_echo_radars.range_reduced" : "gui.create_echo_radars.range_full");
            graphics.renderTooltip(font, font.split(hint, Math.min(180, width - 32)), mouseX, mouseY);
        } else {
            renderTooltip(graphics, mouseX, mouseY);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (previewWidth > 0 && mouseX >= leftPos + CONTROLS_WIDTH + 2 && mouseX < leftPos + imageWidth
                && mouseY >= topPos && mouseY < topPos + imageHeight && (button == 0 || button == 1)) {
            rotatingPreview = button == 0;
            if (button == 1) preview.reset();
            return true;
        }
        IntSlider clickedSlider = button == 0 ? sliderAt(mouseX, mouseY) : null;
        boolean handled = super.mouseClicked(mouseX, mouseY, button);
        draggedSlider = handled && clickedSlider != null && clickedSlider.dragging ? clickedSlider : null;
        return handled;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button,
                                double dragX, double dragY) {
        if (button == 0 && rotatingPreview) {
            preview.drag(dragX, dragY);
            return true;
        }
        if (button == 0 && draggedSlider != null) {
            draggedSlider.dragTo(mouseX);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == 0 && rotatingPreview) {
            rotatingPreview = false;
            return true;
        }
        boolean handled = super.mouseReleased(mouseX, mouseY, button);
        if (button == 0) draggedSlider = null;
        return handled;
    }

    private IntSlider sliderAt(double mouseX, double mouseY) {
        if (range != null && range.isMouseOver(mouseX, mouseY)) return range;
        if (sector != null && sector.isMouseOver(mouseX, mouseY)) return sector;
        if (verticalSector != null && verticalSector.isMouseOver(mouseX, mouseY)) return verticalSector;
        if (tiltAngle != null && tiltAngle.isMouseOver(mouseX, mouseY)) return tiltAngle;
        return null;
    }

    private static final class IntSlider extends AbstractSliderButton {
        private static final int ARROW_WIDTH = 12;
        private final String key;
        private final String label;
        private final int fieldWidth;
        private final int accent;
        private Component readout;
        private final int min;
        private final int max;
        private final String suffix;
        private final Runnable onValueChanged;
        private int availableMaximum;
        private boolean dragging;
        private int pressedArrow;

        private IntSlider(int x, int y, int width, String key, int min, int max,
                          int initial, String suffix, Runnable onValueChanged) {
            super(x, y, width, SLIDER_HEIGHT, Component.empty(),
                    (Mth.clamp(initial, min, max) - min) / (double) (max - min));
            this.key = key;
            this.accent = switch (key) {
                case "gui.create_echo_radars.horizontal_sector" -> HORIZONTAL;
                case "gui.create_echo_radars.vertical_sector" -> VERTICAL;
                default -> BRASS;
            };
            // Same column for all four counters, including '512 blocks' in English.
            Font font = Minecraft.getInstance().font;
            this.fieldWidth = Mth.clamp(font.width(
                    Component.translatable("gui.create_echo_radars.range.value", 512)) + 6, 36, 64);
            this.label = font.plainSubstrByWidth(Component.translatable(key + ".label").getString(),
                    BLOCKER_WIDTH - 2 * ARROW_WIDTH - fieldWidth - 6);
            this.min = min;
            this.max = max;
            this.availableMaximum = max;
            this.suffix = suffix;
            this.onValueChanged = onValueChanged;
            setTooltip(Tooltip.create(Component.translatable("gui.create_echo_radars.slider_hint")));
            setTooltipDelay(Duration.ofMillis(800));
            updateMessage();
        }

        private int intValue() {
            return min + (int) Math.round(value * (max - min));
        }

        private void clampTo(int maximumValue) {
            availableMaximum = Mth.clamp(maximumValue, min, max);
            if (intValue() > availableMaximum) setIntValue(availableMaximum);
        }

        private boolean setIntValue(int requested) {
            int next = Mth.clamp(requested, min, availableMaximum);
            if (next == intValue()) return false;
            value = (next - min) / (double) (max - min);
            updateMessage();
            return true;
        }

        private void setValueFromMouse(double mouseX) {
            double fraction = Mth.clamp((mouseX - (getX() + 7.5)) / (width - 15.0), 0.0, 1.0);
            if (setIntValue(min + (int) Math.round(fraction * (max - min)))) applyValue();
        }

        @Override
        public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
            if (vertical == 0 || !isMouseOver(mouseX, mouseY)) return false;
            int step = hasShiftDown() ? 10 : 1;
            if (setIntValue(intValue() + (vertical > 0 ? step : -step))) applyValue();
            return true;
        }

        @Override
        public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
            int step = hasShiftDown() ? 10 : 1;
            int requested;
            switch (keyCode) {
                case GLFW.GLFW_KEY_LEFT -> requested = intValue() - step;
                case GLFW.GLFW_KEY_RIGHT -> requested = intValue() + step;
                case GLFW.GLFW_KEY_HOME -> requested = min;
                case GLFW.GLFW_KEY_END -> requested = availableMaximum;
                default -> { return super.keyPressed(keyCode, scanCode, modifiers); }
            }
            if (setIntValue(requested)) applyValue();
            return true;
        }

        @Override
        public void onClick(double mouseX, double mouseY, int button) {
            pressedArrow = arrowAt(mouseX, mouseY);
            if (pressedArrow != 0) {
                dragging = false;
                if (setIntValue(intValue() + pressedArrow * (hasShiftDown() ? 10 : 1))) applyValue();
                return;
            }
            // Pressing a number to focus the slider must not jump to the end of its rail.
            dragging = mouseY >= getY() + 16 || mouseX < counterX();
            if (dragging) setValueFromMouse(mouseX);
        }

        private int counterX() {
            return getX() + width - 5 - 2 * ARROW_WIDTH - fieldWidth;
        }

        private int arrowAt(double mouseX, double mouseY) {
            if (mouseY < getY() + 4 || mouseY >= getY() + 16) return 0;
            double offset = mouseX - counterX();
            if (offset >= 0 && offset < ARROW_WIDTH) return -1;
            return offset >= ARROW_WIDTH + fieldWidth && offset < 2 * ARROW_WIDTH + fieldWidth ? 1 : 0;
        }

        private void dragTo(double mouseX) {
            dragging = true;
            setValueFromMouse(mouseX);
        }

        @Override
        protected void onDrag(double mouseX, double mouseY, double dragX, double dragY) {
            if (dragging) setValueFromMouse(mouseX);
        }

        @Override
        public boolean mouseDragged(double mouseX, double mouseY, int button,
                                    double dragX, double dragY) {
            if (button != 0 || !dragging) return false;
            setValueFromMouse(mouseX);
            return true;
        }

        @Override
        public void onRelease(double mouseX, double mouseY) {
            if (dragging || pressedArrow != 0) super.onRelease(mouseX, mouseY);
            pressedArrow = 0;
            dragging = false;
        }

        @Override
        public void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            graphics.blit(TEXTURE, getX(), getY(), 8, 23,
                    SLIDER_WIDTH, SLIDER_HEIGHT, TEXTURE_WIDTH, TEXTURE_HEIGHT);
            // Reserve the bottom of the inset for the rail, including its limit hatch.
            // The label stays on a solid background even at the middle of the travel.
            int left = getX() + 5;
            int right = left + BLOCKER_WIDTH;
            int railY = getY() + 16;
            int handleX = left + (int) Math.round(value * (width - 15));
            boolean highlighted = isHoveredOrFocused();
            graphics.fill(left, getY() + 5, right, railY, highlighted ? 0xff3c5667 : 0xff304552);
            graphics.fill(left, railY, right, railY + 5, 0xff13232c);
            int fill = accent == HORIZONTAL ? 0xff65b8da : accent == VERTICAL ? 0xff60c4a0 : 0xffd5a159;
            graphics.fill(left, railY + 1, handleX + 2, railY + 4, highlighted ? accent : fill);
            for (int i = 1; i < 4; i++) {
                int tick = left + 2 + i * (width - 15) / 4;
                graphics.fill(tick, railY + 1, tick + 1, railY + (i == 2 ? 4 : 3), 0x80587886);
            }
            if (availableMaximum < max) {
                int limitHandleX = left + (int) Math.round(
                        (availableMaximum - min) * (width - 15) / (double) (max - min));
                int blockedStart = limitHandleX + 5;
                graphics.blit(BLOCKER_TEXTURE, blockedStart, railY,
                        blockedStart - left, 5, right - blockedStart, 5, BLOCKER_WIDTH, BLOCKER_HEIGHT);
            }
            graphics.fill(handleX, railY, handleX + 5, railY + 6, 0xff241a11);
            graphics.fill(handleX + 1, railY, handleX + 4, railY + 5, highlighted ? 0xffffe4a4 : 0xffdda465);
            graphics.fill(handleX + 1, railY, handleX + 4, railY + 1, 0xffffefc0);
            Font font = Minecraft.getInstance().font;
            int counter = counterX();
            int row = getY() + 5;
            graphics.fill(counter, row, right, railY, 0xff142630);
            graphics.drawString(font, label,
                    left + 3, row + 1, highlighted ? 0xffffffff : 0xffe6eff3, false);
            graphics.drawCenteredString(font, readout, counter + ARROW_WIDTH + fieldWidth / 2,
                    row + 1, accent);
            int hover = arrowAt(mouseX, mouseY);
            renderArrow(graphics, counter, row, -1, intValue() > min, hover);
            renderArrow(graphics, right - ARROW_WIDTH, row, 1, intValue() < availableMaximum, hover);
        }

        private void renderArrow(GuiGraphics graphics, int x, int y, int direction, boolean enabled, int hover) {
            boolean pressed = pressedArrow == direction;
            boolean hot = hover == direction && enabled;
            int dark = 0xff18252d;
            int light = hot ? 0xffffe5a5 : 0xff8096a1;
            graphics.fill(x, y, x + ARROW_WIDTH, y + 11, !enabled ? 0xff2b3c45 : hot ? 0xff836539 : 0xff465e6b);
            graphics.fill(x, y, x + ARROW_WIDTH, y + 1, enabled && !pressed ? light : dark);
            graphics.fill(x, y + 10, x + ARROW_WIDTH, y + 11, pressed ? light : dark);
            int center = x + (direction == 1 ? 5 : 6);
            int mid = y + (pressed ? 6 : 5);
            int ink = pressed || hot ? 0xffffedba : enabled ? 0xffebf6f9 : 0xff71858f;
            for (int i = 0; i < 4; i++) {
                int px = center + direction * (i - 1);
                graphics.fill(px, mid - 3 + i, px + 1, mid + 4 - i, ink);
            }
        }

        @Override
        protected void updateMessage() {
            setMessage(Component.translatable(key, intValue() + suffix));
            readout = suffix.isEmpty() ? Component.translatable(key + ".value", intValue())
                    : Component.literal(intValue() + suffix);
        }

        @Override
        protected void applyValue() {
            onValueChanged.run();
        }
    }

    private static final class RevertButton extends Button {
        private RevertButton(int x, int y, Runnable restore) {
            super(x, y, 53, 19, Component.translatable("gui.create_echo_radars.undo"),
                    button -> restore.run(), DEFAULT_NARRATION);
            setTooltip(Tooltip.create(Component.translatable("gui.create_echo_radars.undo_hint")));
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            int x = getX(), y = getY(), right = x + getWidth(), bottom = y + getHeight() - 1;
            boolean hot = active && isHoveredOrFocused();
            int light = !active ? 0xffe4e3df : hot ? 0xffffecc2 : 0xffb7cad3;
            graphics.fill(x, y, right, bottom, active ? 0xff191e21 : 0xff8a8b8b);
            graphics.fill(x, y, right - 1, bottom - 1, light);
            graphics.fill(x + 1, y + 1, right - 1, bottom - 1,
                    !active ? 0xffb4b5b4 : hot ? 0xff876234 : 0xff486272);
            Font font = Minecraft.getInstance().font;
            graphics.drawString(font, getMessage(), x + (getWidth() - font.width(getMessage())) / 2,
                    y + 5, active ? 0xffffffff : 0xff4b5051, active);
        }
    }

    private static final class IconToggleButton extends AbstractButton {
        private final int iconU;
        private final int selectedIconU;
        private final BooleanSupplier selected;
        private final Runnable onPress;
        private boolean pressed;

        private IconToggleButton(int x, int y, int iconU, BooleanSupplier selected,
                                 Component message, Runnable onPress) {
            this(x, y, iconU, iconU + 57, selected, message, onPress);
        }

        private IconToggleButton(int x, int y, int iconU, int selectedIconU, BooleanSupplier selected,
                                 Component message, Runnable onPress) {
            this(x, y, iconU, selectedIconU, 18, selected, message, onPress);
        }

        private IconToggleButton(int x, int y, int iconU, int selectedIconU, int width,
                                 BooleanSupplier selected, Component message, Runnable onPress) {
            super(x, y, width, 19, message);
            this.iconU = iconU;
            this.selectedIconU = selectedIconU;
            this.selected = selected;
            this.onPress = onPress;
        }

        @Override
        public void onPress() {
            onPress.run();
        }

        @Override
        public void onClick(double mouseX, double mouseY) {
            pressed = true;
        }

        @Override
        public void onRelease(double mouseX, double mouseY) {
            if (pressed && isMouseOver(mouseX, mouseY)) onPress();
            pressed = false;
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput narration) {
            defaultButtonNarrationText(narration);
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            int sourceU = pressed || selected.getAsBoolean() ? selectedIconU : iconU;
            int sourceV = pressed ? 188
                    : selected.getAsBoolean() || isHoveredOrFocused() ? 207 : 188;
            graphics.blit(TEXTURE, getX(), getY(), sourceU, sourceV,
                    getWidth(), getHeight(), TEXTURE_WIDTH, TEXTURE_HEIGHT);
        }
    }

    private static final class ApplyButton extends AbstractButton {
        private final Runnable onPress;

        private ApplyButton(int x, int y, int width, int height, Component message, Runnable onPress) {
            super(x, y, width, height, message);
            this.onPress = onPress;
        }

        @Override
        public void onPress() {
            onPress.run();
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput narration) {
            defaultButtonNarrationText(narration);
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            int sourceY = isHoveredOrFocused() ? 188 : 207;
            graphics.blit(TEXTURE, getX(), getY(), 44, sourceY,
                    18, 19, TEXTURE_WIDTH, TEXTURE_HEIGHT);
        }
    }
}

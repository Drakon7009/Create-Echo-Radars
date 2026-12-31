package org.rassvet.create_echo_radars;

import com.mojang.blaze3d.systems.RenderSystem;
import net.createmod.ponder.foundation.PonderIndex;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.rassvet.create_echo_radars.client.SonarDebugRenderer;
import org.rassvet.create_echo_radars.client.SonarScreen;
import org.rassvet.create_echo_radars.client.MechanicalSonarRenderer;
import org.rassvet.create_echo_radars.client.SonarGlassOverlay;
import org.rassvet.create_echo_radars.client.VirtualGlassClient;
import org.rassvet.create_echo_radars.client.SonarGlassVanillaDepthRenderer;
import org.rassvet.create_echo_radars.client.DeepSeasShaderFogRenderer;
import org.rassvet.create_echo_radars.client.SonarSignalSummatorRenderer;
import org.rassvet.create_echo_radars.client.SonarSignalSummatorOutline;
import org.rassvet.create_echo_radars.client.SonarMonitorRenderer;
import org.rassvet.create_echo_radars.client.SonarGlassConnectedTextures;
import org.rassvet.create_echo_radars.ponder.EchoRadarsPonderPlugin;
import org.rassvet.create_echo_radars.performance.PerformanceClientTelemetry;
import org.rassvet.create_echo_radars.performance.PerformanceTestBuild;

public final class ClientEvents {
    private ClientEvents() {}

    public static void register(IEventBus modBus, ModContainer container) {
        if (FMLEnvironment.dist == Dist.CLIENT) {
            SonarGlassConnectedTextures.register(modBus);
            container.registerExtensionPoint(IConfigScreenFactory.class,
                    (IConfigScreenFactory) (ignored, parent) ->
                            org.rassvet.create_echo_radars.client.SonarConfigScreen.create(parent));
            modBus.addListener(ClientEvents::registerScreens);
            modBus.addListener(ClientEvents::registerRenderers);
            modBus.addListener(ClientEvents::registerAdditionalModels);
            modBus.addListener(ClientEvents::onModelsBaked);
            modBus.addListener(ClientEvents::registerPonder);
            modBus.addListener(SonarGlassVanillaDepthRenderer::registerShader);
            modBus.addListener(DeepSeasShaderFogRenderer::registerShader);
            NeoForge.EVENT_BUS.addListener(SonarDebugRenderer::onRightClickBlock);
            NeoForge.EVENT_BUS.addListener(SonarDebugRenderer::onRenderLevel);
            NeoForge.EVENT_BUS.addListener(SonarGlassOverlay::onRenderLevel);
            NeoForge.EVENT_BUS.addListener(VirtualGlassClient::tick);
            NeoForge.EVENT_BUS.addListener(VirtualGlassClient::onChunkUnload);
            NeoForge.EVENT_BUS.addListener(SonarSignalSummatorOutline::onClientTick);
            NeoForge.EVENT_BUS.addListener(ClientEvents::onClientLogout);
            NeoForge.EVENT_BUS.addListener(ClientEvents::onLevelUnload);
            if (PerformanceTestBuild.enabled()) {
                NeoForge.EVENT_BUS.addListener(PerformanceClientTelemetry::onFrame);
            }
        }
    }

    private static void registerScreens(RegisterMenuScreensEvent event) {
        event.register(CreateEchoRadars.SONAR_MENU.get(), SonarScreen::new);
    }

    private static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(CreateEchoRadars.SONAR_BLOCK_ENTITY.get(),
                MechanicalSonarRenderer::new);
        event.registerBlockEntityRenderer(CreateEchoRadars.SIGNAL_SUMMATOR_BLOCK_ENTITY.get(),
                SonarSignalSummatorRenderer::new);
    }

    private static void registerAdditionalModels(ModelEvent.RegisterAdditional event) {
        event.register(MechanicalSonarRenderer.SHAFT_MODEL);
        event.register(MechanicalSonarRenderer.ROTATING_MODEL);
    }

    private static void onModelsBaked(ModelEvent.BakingCompleted event) {
        // A resource pack can change a Copycat's filter faces without a block update.
        // Rebuild lazily, after all mods have installed the new baked models.
        Minecraft client = Minecraft.getInstance();
        client.execute(() -> {
            if (client.level != null) SonarGlassOverlay.invalidate();
        });
    }

    private static void onLevelUnload(LevelEvent.Unload event) {
        // NeoForge posts this before replacing Minecraft.level. Virtual worlds such as
        // Ponder can also unload while a real monitor is still on screen.
        if (event.getLevel() instanceof ClientLevel level && level == Minecraft.getInstance().level) {
            releaseLevel(level, false);
        }
    }

    private static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        releaseLevel(Minecraft.getInstance().level, true);
    }

    private static void releaseLevel(ClientLevel level, boolean logout) {
        if (!RenderSystem.isOnRenderThread()) {
            RenderSystem.recordRenderCall(() -> releaseLevel(level, logout));
            return;
        }
        ClientLevel current = Minecraft.getInstance().level;
        if (current != null && current != level) return;
        SonarMonitorRenderer.clearCaches();
        SonarDebugRenderer.clearLevel();
        VirtualGlassClient.clear();
        SonarGlassOverlay.clearLevel(logout);
    }

    private static void registerPonder(FMLClientSetupEvent event) {
        event.enqueueWork(org.rassvet.create_echo_radars.client.RadarsClientIntegration::register);
        PonderIndex.addPlugin(new EchoRadarsPonderPlugin());
    }
}

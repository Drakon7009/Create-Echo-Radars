package org.rassvet.create_echo_radars.content.glass;

import com.copycatsplus.copycats.foundation.copycat.ICopycatBlockEntity;
import com.happysg.radar.registry.ModBlocks;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.decoration.copycat.CopycatBlockEntity;
import com.simibubi.create.content.decoration.copycat.CopycatPanelBlock;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestGenerator;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;
import org.rassvet.create_echo_radars.CreateEchoRadars;
import org.rassvet.create_echo_radars.content.sonar.SonarType;
import org.rassvet.create_echo_radars.content.summator.SonarSignalSummatorBlockEntity;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

@GameTestHolder(CreateEchoRadars.MOD_ID)
@PrefixGameTestTemplate(false)
public final class VirtualGlassGameTests {
    private static final String ROOM = "sonar_test_room";
    private static final BlockPos CONTROLLER = new BlockPos(4, 4, 4);
    private static final BlockPos SOURCE = CONTROLLER.west(2);
    private static final BlockPos PANEL = CONTROLLER.east(2);

    @GameTest(template = ROOM, timeoutTicks = 160)
    public static void createPanelWithDataLink(GameTestHelper test) {
        CopycatBlockEntity panel = panel(test);
        directLink(test, panel::setMaterial);
    }

    @GameTestGenerator
    public static List<TestFunction> copycats() {
        if (!ModList.get().isLoaded("copycats")) return List.of();
        return List.of(new TestFunction("defaultBatch", "copycatsblockwithdatalink",
                CreateEchoRadars.MOD_ID + ":" + ROOM, 160, 0, true, WithCopycats::start));
    }

    private static final class WithCopycats {
        private static void start(GameTestHelper test) {
            var block = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("copycats", "copycat_block"));
            test.setBlock(PANEL, block);
            ICopycatBlockEntity copycat = (ICopycatBlockEntity) test.getBlockEntity(PANEL);
            directLink(test, copycat::setMaterial);
        }
    }

    private static void directLink(GameTestHelper test, Consumer<BlockState> material) {
        material.accept(CreateEchoRadars.COPPER_SONAR_GLASS.get().defaultBlockState());
        var host = test.getBlockEntity(PANEL);
        var pos = test.absolutePos(PANEL);
        var manager = SonarGlassNetworkManager.get(test.getLevel());
        test.assertTrue(pos.equals(SonarGlassNetworkManager.canonicalDisplayPosition(test.getLevel(), pos)),
                "A Copycat-only window lost its anchor");
        Player player = network(test);
        useLink(test, player, CONTROLLER);
        useLink(test, player, PANEL);
        test.assertTrue(player.getMainHandItem().isEmpty(), "Link was not placed on the Copycat");
        var original = new AtomicReference<VirtualGlassPayload>();
        test.startSequence()
                .thenWaitUntil(() -> original.set(active(test, manager, pos)))
                .thenIdle(3)
                .thenExecute(() -> {
                    test.assertTrue(original.get() == manager.virtualDisplay(pos),
                            "An unchanged display was rebuilt before the end of its cycle");
                    test.assertTrue(test.getBlockEntity(PANEL) == host, "A foreign block entity was replaced");
                    material.accept(Blocks.STONE.defaultBlockState());
                })
                .thenWaitUntil(() -> test.assertTrue(manager.virtualDisplay(pos) == null,
                        "A non-glass material retained its virtual endpoint"))
                .thenExecute(() -> material.accept(CreateEchoRadars.IRON_SONAR_GLASS.get().defaultBlockState()))
                .thenWaitUntil(() -> active(test, manager, pos))
                .thenExecute(() -> test.setBlock(SOURCE.north(), Blocks.STONE))
                .thenWaitUntil(() -> {
                    var fading = manager.virtualDisplay(pos);
                    test.assertTrue(fading != null && fading.disconnectStart() >= 0, "Missing disconnect fade");
                })
                .thenWaitUntil(() -> test.assertTrue(manager.virtualDisplay(pos) == null, "Fade never ended"))
                .thenExecute(() -> test.setBlock(SOURCE.north(), Blocks.WATER))
                .thenWaitUntil(() -> active(test, manager, pos))
                .thenExecute(() -> test.setBlock(SOURCE, Blocks.AIR))
                .thenWaitUntil(() -> test.assertTrue(manager.virtualDisplay(pos) == null,
                        "A removed sonar left a virtual display behind"))
                .thenSucceed();
    }

    @GameTest(template = ROOM, timeoutTicks = 160)
    public static void summatorSwitchesGlassHost(GameTestHelper test) {
        panel(test);
        network(test);
        var pos = test.absolutePos(PANEL);
        var manager = SonarGlassNetworkManager.get(test.getLevel());
        BlockPos device = PANEL.south(2);
        test.setBlock(device, CreateEchoRadars.SIGNAL_SUMMATOR.get());
        SonarSignalSummatorBlockEntity summator = test.getBlockEntity(device);
        summator.setGlassTarget(pos);
        test.assertTrue(summator.installAntenna(0, test.absolutePos(CONTROLLER)), "Summator rejected the controller");
        test.startSequence()
                .thenWaitUntil(() -> active(test, manager, pos))
                .thenExecute(() -> test.setBlock(PANEL, CreateEchoRadars.IRON_SONAR_GLASS.get()))
                .thenWaitUntil(() -> {
                    SonarGlassBlockEntity glass = test.getBlockEntity(PANEL);
                    test.assertTrue(manager.virtualDisplay(pos) == null && glass.currentStates().size() == 1,
                            "Native glass did not replace the detached endpoint");
                })
                .thenExecute(() -> panel(test))
                .thenWaitUntil(() -> active(test, manager, pos))
                .thenExecute(() -> test.setBlock(PANEL, Blocks.AIR))
                .thenWaitUntil(() -> test.assertTrue(manager.virtualDisplay(pos) == null,
                        "Breaking the target left the summator display active"))
                .thenSucceed();
    }

    @GameTest(template = ROOM)
    public static void virtualGlassCodecBounds(GameTestHelper test) {
        var state = new SonarGlassState(new Vec3(136.125, -17.5, 4000000.25), new Vec3(0, 0, -1),
                new Vec3(1, 0, 0), new Vec3(0, 1, 0), 1024, 120, 60, SonarType.SIDE_SCAN_D);
        var states = Collections.nCopies(VirtualGlassPayload.MAX_STATES, state);
        var payload = new VirtualGlassPayload(test.getLevel().dimension().location(), test.absolutePos(PANEL),
                70, 155, states, states);
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), test.getLevel().registryAccess(), ConnectionType.NEOFORGE);
        try {
            VirtualGlassPayload.STREAM_CODEC.encode(buffer, payload);
            test.assertTrue(buffer.readableBytes() < 60 * 1024, "Glass update exceeded its packet budget");
            test.assertTrue(payload.equals(VirtualGlassPayload.STREAM_CODEC.decode(buffer)) && !buffer.isReadable(),
                    "Glass payload round trip lost a field");
            buffer.clear();
            buffer.writeResourceLocation(payload.dimension());
            buffer.writeBlockPos(payload.anchor());
            buffer.writeLong(0);
            buffer.writeLong(-1);
            buffer.writeVarInt(VirtualGlassPayload.MAX_STATES + 1);
            try {
                VirtualGlassPayload.STREAM_CODEC.decode(buffer);
                test.fail("Oversized source list accepted");
            } catch (DecoderException expected) {
                test.assertTrue(expected.getMessage().contains("count"), "Size rejected too late");
            }
        } finally {
            buffer.release();
        }
        test.succeed();
    }

    private static VirtualGlassPayload active(GameTestHelper test, SonarGlassNetworkManager manager, BlockPos pos) {
        var reading = manager.virtualDisplay(pos);
        test.assertTrue(reading != null && reading.current().size() == 1 && reading.disconnectStart() < 0
                        && reading.current().getFirst().sonarType() == SonarType.FORWARD_LOOKING_F,
                "Expected one active source on the Copycat-only window");
        return reading;
    }

    private static CopycatBlockEntity panel(GameTestHelper test) {
        test.setBlock(PANEL, AllBlocks.COPYCAT_PANEL.get().defaultBlockState()
                .setValue(CopycatPanelBlock.FACING, Direction.UP));
        CopycatBlockEntity panel = test.getBlockEntity(PANEL);
        panel.setMaterial(CreateEchoRadars.COPPER_SONAR_GLASS.get().defaultBlockState());
        return panel;
    }

    private static Player network(GameTestHelper test) {
        test.setBlock(CONTROLLER, ModBlocks.NETWORK_FILTERER_BLOCK.get());
        test.setBlock(SOURCE.north(), Blocks.WATER);
        test.setBlock(SOURCE, CreateEchoRadars.SONAR.get());
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        player.setPos(test.absolutePos(CONTROLLER.south(2)).getCenter());
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ModBlocks.RADAR_LINK.asItem(), 2));
        useLink(test, player, CONTROLLER);
        useLink(test, player, SOURCE);
        return player;
    }

    private static void useLink(GameTestHelper test, Player player, BlockPos relative) {
        BlockPos pos = test.absolutePos(relative);
        var hit = new BlockHitResult(pos.getCenter().add(0, 0.5, 0), Direction.UP, pos, false);
        var event = CommonHooks.onRightClickBlock(player, InteractionHand.MAIN_HAND, pos, hit);
        var result = event.isCanceled() ? event.getCancellationResult()
                : player.getMainHandItem().getItem().useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, hit));
        test.assertTrue(result.consumesAction(), "Data Link interaction failed at " + relative + ": " + result);
    }
}

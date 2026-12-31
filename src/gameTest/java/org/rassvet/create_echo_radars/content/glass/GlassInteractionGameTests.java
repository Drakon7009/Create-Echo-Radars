package org.rassvet.create_echo_radars.content.glass;

import com.copycatsplus.copycats.foundation.copycat.ICopycatBlockEntity;
import com.happysg.radar.block.behavior.networks.NetworkData;
import com.happysg.radar.block.datalink.DataLinkBlock;
import com.happysg.radar.block.datalink.DataLinkBlockEntity;
import com.happysg.radar.registry.ModBlocks;
import com.mojang.authlib.GameProfile;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.decoration.copycat.CopycatBlockEntity;
import com.simibubi.create.content.decoration.copycat.CopycatPanelBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestGenerator;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.rassvet.create_echo_radars.CreateEchoRadars;
import org.rassvet.create_echo_radars.content.sonar.SonarBlockEntity;
import org.rassvet.create_echo_radars.content.summator.SonarSignalSummatorItem;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** Drive the normal server interaction path, including the host's default action before Item.useOn. */
@GameTestHolder(CreateEchoRadars.MOD_ID)
@PrefixGameTestTemplate(false)
public final class GlassInteractionGameTests {
    private static final String ROOM = "sonar_test_room";
    private static final BlockPos CONTROLLER = new BlockPos(2, 3, 4);
    private static final BlockPos HOST = new BlockPos(5, 3, 4);

    @GameTest(template = ROOM)
    public static void clickCreatePanel(GameTestHelper test) {
        createWindow(test, AllBlocks.COPYCAT_PANEL.get().defaultBlockState()
                .setValue(CopycatPanelBlock.FACING, Direction.UP));
    }

    @GameTest(template = ROOM)
    public static void clickCreateStep(GameTestHelper test) {
        createWindow(test, AllBlocks.COPYCAT_STEP.get().defaultBlockState());
    }

    private static void createWindow(GameTestHelper test, BlockState state) {
        test.setBlock(HOST, state);
        CopycatBlockEntity entity = test.getBlockEntity(HOST);
        entity.setMaterial(CreateEchoRadars.COPPER_SONAR_GLASS.get().defaultBlockState());
        checkWindow(test, Direction.UP, false);
    }

    @GameTestGenerator
    public static List<TestFunction> interactiveCopycats() {
        if (!ModList.get().isLoaded("copycats")) return List.of();
        return List.of("door", "iron_door", "sliding_door", "folding_door", "trapdoor",
                        "iron_trapdoor", "fence_gate", "wooden_button", "stone_button").stream()
                .map(name -> new TestFunction("defaultBatch", "click_copycat_" + name,
                        CreateEchoRadars.MOD_ID + ":" + ROOM, 100, 0, true,
                        test -> WithCopycats.check(test, name)))
                .toList();
    }

    private static final class WithCopycats {
        static void check(GameTestHelper test, String name) {
            var id = ResourceLocation.fromNamespaceAndPath("copycats", "copycat_" + name);
            var state = BuiltInRegistries.BLOCK.getOptional(id).orElseThrow().defaultBlockState();
            test.setBlock(HOST.below(), Blocks.STONE);
            if (state.hasProperty(BlockStateProperties.ATTACH_FACE))
                state = state.setValue(BlockStateProperties.ATTACH_FACE, AttachFace.FLOOR);
            boolean door = state.getBlock() instanceof DoorBlock;
            test.setBlock(HOST, state);
            if (door) {
                test.setBlock(HOST.above(), state.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
                applyGlass(test, HOST.above());
            }
            applyGlass(test, HOST);
            checkWindow(test, door || name.equals("fence_gate") ? Direction.NORTH : Direction.UP,
                    !name.startsWith("iron_"));
        }

        private static void applyGlass(GameTestHelper test, BlockPos pos) {
            ICopycatBlockEntity entity = (ICopycatBlockEntity) test.getBlockEntity(pos);
            entity.setMaterial(CreateEchoRadars.COPPER_SONAR_GLASS.get().defaultBlockState());
        }
    }

    private static void checkWindow(GameTestHelper test, Direction face, boolean handOperated) {
        var level = test.getLevel();
        var host = test.absolutePos(HOST);
        var link = host.relative(face);
        var before = level.getBlockState(host);
        var entity = level.getBlockEntity(host);
        test.assertTrue(SonarGlass.isGlass(level, host) && level.isEmptyBlock(link), "Invalid glass fixture");
        var player = player(test);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(CreateEchoRadars.SIGNAL_SUMMATOR_ITEM.get()));
        var selection = click(test, player, HOST, face);
        test.assertTrue(level.getBlockState(host) == before, "Summator activated the host " + before);
        test.assertTrue(selection.consumesAction() && player.getMainHandItem().getCount() == 1
                        && host.equals(SonarSignalSummatorItem.target(player.getMainHandItem(), level))
                        && level.isEmptyBlock(link), "Summator did not select the clicked glass " + before);

        selectController(test, player);
        var result = click(test, player, HOST, face);
        test.assertTrue(result.consumesAction() && player.getMainHandItem().getCount() == 1,
                "Data Link did not spend exactly one item: " + result);
        var tag = player.getMainHandItem().getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        test.assertTrue(!tag.contains("SelectedFiltererPos") && !tag.contains("SelectedDimension"),
                "Data Link retained the old controller selection");
        test.assertTrue(level.getBlockState(host) == before && level.getBlockEntity(host) == entity
                        && SonarGlass.isGlass(level, host), "Data Link activated or replaced the host");
        var placed = level.getBlockState(link);
        test.assertTrue(placed.is(ModBlocks.RADAR_LINK.get()) && placed.getValue(DataLinkBlock.FACING) == face
                        && placed.getValue(DataLinkBlock.LINK_STYLE) == DataLinkBlock.LinkStyle.RADAR
                        && level.getBlockEntity(link) instanceof DataLinkBlockEntity be
                        && host.equals(be.getSourcePosition()), "Wrong Data Link block, orientation or source " + placed);
        var data = NetworkData.get(level);
        var controller = test.absolutePos(CONTROLLER);
        var dim = level.dimension();
        var group = data.getGroup(dim, controller);
        test.assertTrue(group != null && group.monitorEndpoints.contains(host) && group.dataLinks.contains(link)
                        && controller.equals(data.getFiltererForEndpoint(dim, host))
                        && controller.equals(data.getFiltererForDataLink(dim, link))
                        && host.equals(data.peekEndpointForDataLink(dim, link)), "Incomplete controller/endpoint mapping");

        // Clear the line of sight before using the same face with an empty hand.
        level.removeBlock(link, false);
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        var hand = click(test, player, HOST, face);
        var after = level.getBlockState(host);
        if (handOperated) {
            var property = before.hasProperty(BlockStateProperties.OPEN)
                    ? BlockStateProperties.OPEN : BlockStateProperties.POWERED;
            test.assertTrue(hand.consumesAction() && !before.getValue(property) && after.getValue(property),
                    "Empty hand no longer operates " + before);
        } else {
            test.assertTrue(after == before, "Empty hand unexpectedly changed " + before);
        }
        test.assertTrue(SonarGlass.isGlass(level, host), "Interaction stripped the glass material");
        test.succeed();
    }

    @GameTest(template = ROOM)
    public static void summatorDoesNotInterceptLever(GameTestHelper test) {
        test.setBlock(HOST.below(), Blocks.STONE);
        test.setBlock(HOST, Blocks.LEVER.defaultBlockState().setValue(BlockStateProperties.ATTACH_FACE, AttachFace.FLOOR));
        var player = player(test);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(CreateEchoRadars.SIGNAL_SUMMATOR_ITEM.get()));
        test.assertTrue(click(test, player, HOST, Direction.UP).consumesAction()
                        && test.getBlockState(HOST).getValue(BlockStateProperties.POWERED)
                        && SonarSignalSummatorItem.target(player.getMainHandItem(), test.getLevel()) == null,
                "Summator intercepted a non-glass lever");
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        test.assertTrue(click(test, player, HOST, Direction.UP).consumesAction()
                        && !test.getBlockState(HOST).getValue(BlockStateProperties.POWERED),
                "Empty hand did not toggle the lever back");
        test.succeed();
    }

    @GameTest(template = ROOM)
    public static void unloadedControllerGlass(GameTestHelper test) {
        test.setBlock(HOST, CreateEchoRadars.COPPER_SONAR_GLASS.get());
        staleController(test, test.absolutePos(CONTROLLER).east(16384));
    }

    @GameTest(template = ROOM)
    public static void unloadedControllerSonar(GameTestHelper test) {
        test.setBlock(HOST.north(), Blocks.WATER);
        test.setBlock(HOST, CreateEchoRadars.SONAR.get());
        staleController(test, test.absolutePos(CONTROLLER).west(16384));
    }

    private static void staleController(GameTestHelper test, BlockPos remote) {
        var level = test.getLevel();
        var host = test.absolutePos(HOST);
        var player = player(test);
        selectController(test, player);
        var stack = player.getMainHandItem();
        var tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        tag.put("SelectedFiltererPos", NbtUtils.writeBlockPos(remote));
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        assertUnloaded(test, remote);
        var result = click(test, player, HOST, Direction.UP);
        assertUnloaded(test, remote);
        var data = NetworkData.get(level);
        test.assertTrue(!result.consumesAction() && player.getMainHandItem().getCount() == 2
                        && level.isEmptyBlock(host.above()) && data.getGroup(level.dimension(), remote) == null
                        && data.getFiltererForEndpoint(level.dimension(), host) == null
                        && (!(level.getBlockEntity(host) instanceof SonarBlockEntity sonar) || !sonar.hasDataLink()),
                "A stale controller selection mutated the item count, host or network");
        test.startSequence().thenIdle(2).thenExecute(() -> assertUnloaded(test, remote)).thenSucceed();
    }

    private static void assertUnloaded(GameTestHelper test, BlockPos pos) {
        var level = test.getLevel();
        test.assertTrue(!level.isLoaded(pos)
                        && level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null,
                "Unexpected chunk load at stale controller " + pos);
    }

    private static void selectController(GameTestHelper test, ServerPlayer player) {
        test.setBlock(CONTROLLER, ModBlocks.NETWORK_FILTERER_BLOCK.get());
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ModBlocks.RADAR_LINK.asItem(), 2));
        var result = click(test, player, CONTROLLER, Direction.UP);
        var tag = player.getMainHandItem().getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        test.assertTrue(result.consumesAction() && player.getMainHandItem().getCount() == 2
                        && test.absolutePos(CONTROLLER).equals(NbtUtils.readBlockPos(tag, "SelectedFiltererPos").orElse(null))
                        && test.getLevel().dimension().location().toString().equals(tag.getString("SelectedDimension")),
                "Click did not select the controller " + result);
    }

    private static ServerPlayer player(GameTestHelper test) {
        var player = new FakePlayer(test.getLevel(), new GameProfile(UUID.randomUUID(), "EchoClick"));
        test.assertTrue(player.gameMode.isSurvival() && !player.isSecondaryUseActive()
                        && player.getOffhandItem().isEmpty(), "Expected an ordinary survival click");
        return player;
    }

    private static InteractionResult click(GameTestHelper test, ServerPlayer player, BlockPos relative, Direction face) {
        var level = test.getLevel();
        var pos = test.absolutePos(relative);
        // Aim inside an actual shape component, including thin buttons, doors and steps.
        var shape = level.getBlockState(pos).getShape(level, pos);
        var aim = shape.toAabbs().stream().max(Comparator.comparingDouble(AABB::getSize)).orElseThrow()
                .getCenter().add(Vec3.atLowerCornerOf(pos));
        var eye = aim.add(Vec3.atLowerCornerOf(face.getNormal()).scale(3.8));
        player.setPos(eye.x, eye.y - player.getEyeHeight(), eye.z);
        var hit = level.clip(new ClipContext(player.getEyePosition(), aim, ClipContext.Block.OUTLINE,
                ClipContext.Fluid.NONE, player));
        test.assertTrue(hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(pos)
                        && hit.getDirection() == face, "Could not target " + pos + " from " + face + ": " + hit);
        return player.gameMode.useItemOn(player, level, player.getMainHandItem(), InteractionHand.MAIN_HAND, hit);
    }
}

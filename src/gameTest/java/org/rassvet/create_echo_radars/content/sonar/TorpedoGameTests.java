package org.rassvet.create_echo_radars.content.sonar;

import com.happysg.radar.api.radar.RadarDetectionSettings;
import com.happysg.radar.block.controller.networkcontroller.NetworkFiltererBlockEntity;
import com.happysg.radar.block.radar.track.RadarTrack;
import com.happysg.radar.block.radar.track.TrackCategory;
import com.happysg.radar.registry.ModBlocks;
import com.happysg.radar.registry.ModItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestGenerator;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.items.ItemStackHandler;
import org.rassvet.create_echo_radars.CreateEchoRadars;
import org.rassvet.create_echo_radars.compat.cbcmoreshells.CbcmsTorpedoGuidance;
import org.rassvet.create_echo_radars.compat.cbcmoreshells.WarnauticsLaunch;
import org.rassvet.create_echo_radars.mixin.CannonFuzeAccessor;
import rbasamoyai.createbigcannons.index.CBCDataComponents;
import rbasamoyai.createbigcannons.index.CBCItems;
import rbasamoyai.createbigcannons.munitions.AbstractCannonProjectile;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Actual optional projectiles in an isolated NeoForge world. No foreign JAR on the compile path. */
@GameTestHolder(CreateEchoRadars.MOD_ID)
public final class TorpedoGameTests {
    private static final BlockPos CENTER = new BlockPos(4, 4, 4);
    private static final BlockPos CONTROLLER = new BlockPos(1, 6, 1);
    private static final String CTT = "createtorpedotroubles:";
    private static final String WAR = "cbc_more_content:";

    @GameTestGenerator
    public static List<TestFunction> generate() {
        var tests = new ArrayList<TestFunction>();
        if (ModList.get().isLoaded("cbcmoreshells")) {
            tests.add(scenario("cbcms_guidance", TorpedoGameTests::military));
            tests.add(scenario("cbcms_drops", TorpedoGameTests::torpedoDrops));
        }
        if (ModList.get().isLoaded("createtorpedotroubles")) {
            tests.add(scenario("ctt_holder", TorpedoGameTests::troubles));
        }
        if (ModList.get().isLoaded("cbc_more_content")) {
            tests.add(scenario("sea_bomb", t -> rack(t, "sea_bomb", true, false)));
            if (BuiltInRegistries.BLOCK.containsKey(ResourceLocation.parse(WAR + "large_sea_bomb")))
                tests.add(scenario("large_sea_bomb", t -> rack(t, "large_sea_bomb", true, false)));
            tests.add(scenario("plain_sea_bomb", t -> rack(t, "sea_bomb", false, false)));
            if (BuiltInRegistries.BLOCK.containsKey(ResourceLocation.parse(WAR + "hardpoint")))
                tests.add(scenario("hardpoint", t -> rack(t, "sea_bomb", true, true)));
        }
        return tests;
    }

    private static TestFunction scenario(String name, Consumer<GameTestHelper> run) {
        return new TestFunction("echo_torpedoes", "sonar_" + name,
                CreateEchoRadars.MOD_ID + ":sonar_test_room", 100, 0, true, run);
    }

    private static ItemStack prepare(GameTestHelper test) {
        for (int x = 2; x <= 6; x++) for (int y = 3; y <= 5; y++) for (int z = 1; z <= 7; z++)
            test.setBlock(new BlockPos(x, y, z), Blocks.WATER);
        test.setBlock(CONTROLLER, ModBlocks.NETWORK_FILTERER_BLOCK.get());
        NetworkFiltererBlockEntity controller = test.getBlockEntity(CONTROLLER);
        Vec3 target = test.absolutePos(CENTER).getCenter().add(8, -4, 20);
        controller.activeTrackCache = new RadarTrack("echo-target", target, Vec3.ZERO,
                test.getLevel().getGameTime(), TrackCategory.SABLE, "test", 1);
        ItemStack fuze = ModItems.GUIDED_FUZE.asStack();
        var tag = new CompoundTag();
        tag.put("monitorPos", NbtUtils.writeBlockPos(controller.getBlockPos()));
        fuze.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return fuze;
    }

    private static void torpedoDrops(GameTestHelper test) {
        ItemStack bound = prepare(test);
        BlockPos pos = new BlockPos(4, 6, 3);
        int checked = 0;
        for (Block block : BuiltInRegistries.BLOCK) {
            var id = BuiltInRegistries.BLOCK.getKey(block);
            if (!id.getNamespace().equals("cbcmoreshells") || !BuiltInRegistries.ENTITY_TYPE.getOptional(id)
                    .map(type -> type.is(CbcmsTorpedoGuidance.GUIDED_TORPEDOES)).orElse(false)) continue;
            ItemStack armed = craft(test, new ItemStack(block), bound.copy());
            test.setBlock(pos, block);
            var entity = test.getLevel().getBlockEntity(test.absolutePos(pos));
            test.assertTrue(entity != null, "Missing torpedo block entity " + id);
            entity.applyComponentsFromItemStack(armed);
            var drops = Block.getDrops(test.getBlockState(pos), test.getLevel(), test.absolutePos(pos), entity);
            test.assertTrue(drops.size() == 1 && drops.getFirst().is(armed.getItem())
                    && drops.getFirst().getCount() == 1, "Wrong torpedo drop " + id + " " + drops);
            var fuze = drops.getFirst().get(CBCDataComponents.FUZE);
            test.assertTrue(fuze != null && ItemStack.isSameItemSameComponents(fuze.copyOne(), bound),
                    "Torpedo drop lost its fuze or controller " + id);
            checked++;
        }
        test.assertTrue(checked >= 29, "Missing torpedo block checks " + checked);
        CreateEchoRadars.LOGGER.info("Echo torpedoes verified {} CBCMS block drops with bound fuzes", checked);
        test.succeed();
    }

    private static void military(GameTestHelper test) {
        ItemStack bound = prepare(test);
        long molds = test.getLevel().getRecipeManager().getRecipes().stream().map(r -> r.id())
                .filter(id -> id.getNamespace().equals("cbcmoreshells")
                        && id.getPath().startsWith("torpedo_components/") && id.getPath().endsWith("_torpedo_mold"))
                .count();
        test.assertTrue(molds >= 20, "Missing CBCMS compacting recipes, found " + molds);
        var primary = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("cbcmoreshells:primary_torpedo")));
        ItemStack armed = craft(test, primary, bound.copy());
        var recipe = test.getLevel().getRecipeManager().byKey(ResourceLocation.parse("create_echo_radars:guided_torpedo"))
                .orElseThrow().value();
        var ownRecipe = (org.rassvet.create_echo_radars.compat.cbcmoreshells.GuidedTorpedoRecipe) recipe;
        test.assertFalse(ownRecipe.matches(CraftingInput.of(2, 1, List.of(armed, bound)), test.getLevel()),
                "Existing fuze may not be overwritten");
        test.assertFalse(ownRecipe.matches(CraftingInput.of(2, 1, List.of(primary, ModItems.GUIDED_FUZE.asStack())),
                test.getLevel()), "Unbound fuze accepted");
        test.assertFalse(ownRecipe.matches(CraftingInput.of(2, 1, List.of(new ItemStack(Blocks.STONE), bound)),
                test.getLevel()), "Ordinary block accepted");
        test.assertTrue(CbcmsTorpedoGuidance.isBoundFuze(armed.get(CBCDataComponents.FUZE).copyOne()),
                "Primary torpedo lost controller binding");
        int checked = 0;
        for (var type : BuiltInRegistries.ENTITY_TYPE) {
            var id = BuiltInRegistries.ENTITY_TYPE.getKey(type);
            if (!id.getNamespace().equals("cbcmoreshells") || !id.getPath().contains("torpedo")) continue;
            if (id.getPath().equals("torpedo_burst")) {
                test.assertFalse(type.is(CbcmsTorpedoGuidance.GUIDED_TORPEDOES), "Tagged shrapnel");
                continue;
            }
            var p = (AbstractCannonProjectile) type.create(test.getLevel());
            test.assertTrue(p != null && CbcmsTorpedoGuidance.isSupportedTorpedo(p)
                    && type.is(CbcmsTorpedoGuidance.GUIDED_TORPEDOES), "Not registered " + id);
            var fuze = bound.copy();
            try {
                p.setChargePower(1F);
                p.getClass().getMethod("setFuze", ItemStack.class).invoke(p, fuze);
                checkCourse(test, p, fuze, false);
                checked++;
            } catch (ReflectiveOperationException ex) {
                throw new AssertionError(id.toString(), ex);
            } finally {
                p.discard();
            }
        }
        test.assertTrue(checked >= 29, "CBCMS projectile count " + checked);
        CreateEchoRadars.LOGGER.info("Echo torpedoes verified {} CBCMS projectile types and {} mold recipes", checked, molds);
        test.succeed();
    }

    private static void troubles(GameTestHelper test) {
        ItemStack fuze = prepare(test);
        BlockPos mount = new BlockPos(4, 6, 2);
        test.setBlock(mount, BuiltInRegistries.BLOCK.get(ResourceLocation.parse(CTT + "small_munitions_holder")));
        var holder = test.getLevel().getBlockEntity(test.absolutePos(mount));
        var plain = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(CTT + "small_he_torpedo")));
        var torpedo = craft(test, plain, fuze);
        launchTroubles(test, holder, torpedo);
    }

    private static ItemStack craft(GameTestHelper test, ItemStack plain, ItemStack fuze) {
        var grid = CraftingInput.of(2, 1, List.of(plain, fuze));
        var found = test.getLevel().getRecipeManager().getRecipeFor(RecipeType.CRAFTING, grid, test.getLevel());
        test.assertTrue(found.isPresent(), "Missing fuzing recipe for " + plain + " components " + plain.getComponents());
        var recipe = found.orElseThrow();
        var torpedo = recipe.value().assemble(grid, test.getLevel().registryAccess());
        test.assertTrue(torpedo.is(plain.getItem()) && torpedo.has(CBCDataComponents.FUZE), "Crafting lost fuze " + plain);
        return torpedo;
    }

    private static void launchTroubles(GameTestHelper test, Object holder, ItemStack torpedo) {
        try {
            var inventory = (ItemStackHandler) holder.getClass().getField("inventory").get(holder);
            inventory.setStackInSlot(0, new ItemStack(BuiltInRegistries.ITEM.get(
                    ResourceLocation.parse(CTT + "small_munitions_connector"))));
            inventory.setStackInSlot(1, torpedo);
            holder.getClass().getMethod("launchMunition").invoke(holder);
        } catch (ReflectiveOperationException ex) {
            throw new AssertionError("Cannot load CTT holder", ex);
        }
        var p = launched(test, CTT + "small_he_torpedo_projectile");
        try {
            ItemStack fitted = ((CannonFuzeAccessor) p).createEchoRadars$getFuze();
            test.assertTrue(CbcmsTorpedoGuidance.isBoundFuze(fitted), "CTT lost its bound fuze");
            checkCourse(test, p, fitted, false);
            checkContact(test, p);
        } finally {
            p.discard();
        }
        test.succeed();
    }

    private static void rack(GameTestHelper test, String id, boolean aimed, boolean hardpoint) {
        ItemStack bound = prepare(test);
        BlockPos mount = new BlockPos(4, 6, 3);
        test.setBlock(mount.above(), Blocks.HOPPER.defaultBlockState()
                .setValue(HopperBlock.FACING, aimed ? Direction.DOWN : Direction.NORTH));
        HopperBlockEntity hopper = test.getBlockEntity(mount.above());
        hopper.setItem(0, ModItems.GUIDED_FUZE.asStack());
        hopper.setItem(1, bound);
        hopper.setItem(2, bound.copy());
        var bomb = BuiltInRegistries.BLOCK.get(ResourceLocation.parse(WAR + id));
        if (hardpoint) {
            test.setBlock(mount, BuiltInRegistries.BLOCK.get(ResourceLocation.parse(WAR + "hardpoint")));
            var be = test.getLevel().getBlockEntity(test.absolutePos(mount));
            try {
                be.getClass().getMethod("setPayload", ItemStack.class).invoke(be, new ItemStack(bomb));
            } catch (ReflectiveOperationException ex) {
                throw new AssertionError("Cannot load Warnautics hardpoint", ex);
            }
        } else {
            test.setBlock(mount, bomb.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.SOUTH));
        }
        test.setBlock(mount.west(), Blocks.REDSTONE_BLOCK);
        var state = test.getBlockState(mount);
        state.tick(test.getLevel(), test.absolutePos(mount), test.getLevel().random);
        var p = launched(test, WAR + id);
        try {
            ItemStack fitted = ((CannonFuzeAccessor) p).createEchoRadars$getFuze();
            test.assertTrue(hopper.getItem(1).isEmpty() == aimed && !hopper.getItem(0).isEmpty()
                    && !hopper.getItem(2).isEmpty(), "Incorrect hopper consumption " + id);
            test.assertTrue(aimed ? CbcmsTorpedoGuidance.isBoundFuze(fitted)
                    : fitted.is(CBCItems.IMPACT_FUZE.get()), "Wrong Warnautics fuze " + id);
            checkCourse(test, p, fitted, !aimed);
            if (aimed) {
                checkContact(test, p);
                CompoundTag saved = p.saveWithoutId(new CompoundTag());
                double dive = saved.getDouble("createEchoRadarsSwimY");
                test.assertTrue(dive < 0, "Sea bomb did not dive");
                var restored = p.getType().create(test.getLevel());
                restored.load(saved);
                var roundTrip = restored.saveWithoutId(new CompoundTag());
                test.assertTrue(roundTrip.getDouble("createEchoRadarsSwimY") == dive
                        && CbcmsTorpedoGuidance.isBoundFuze(((CannonFuzeAccessor) restored).createEchoRadars$getFuze()),
                        "Sea bomb lost pitch or fuze on save");
                restored.discard();
            }
        } finally {
            p.discard();
        }
        test.succeed();
    }

    private static AbstractCannonProjectile launched(GameTestHelper test, String id) {
        var type = BuiltInRegistries.ENTITY_TYPE.get(ResourceLocation.parse(id));
        var entities = test.getLevel().getEntitiesOfClass(AbstractCannonProjectile.class,
                new AABB(test.absolutePos(CENTER)).inflate(7), e -> e.getType() == type);
        test.assertTrue(entities.size() == 1, "Expected one launched " + id + ", got " + entities.size());
        return entities.getFirst();
    }

    private static void checkCourse(GameTestHelper test, AbstractCannonProjectile p, ItemStack fuze, boolean plain) {
        p.setPos(test.absolutePos(CENTER.north()).getCenter());
        p.setDeltaMovement(new Vec3(0, 0, 0.45));
        p.setOrientation(new Vec3(0, 0, 1));
        if (!p.isAddedToLevel()) test.assertTrue(test.getLevel().addFreshEntity(p), "Failed to add " + p);
        test.assertTrue(TrackCategory.get(p) == TrackCategory.PROJECTILE, "Wrong radar category " + p);
        if (WarnauticsLaunch.isSeaBomb(p)) p.tick(); // native air -> swimming transition
        p.tick();
        test.assertTrue(p.isAlive(), "Projectile was discarded " + p);
        double turn = p.getDeltaMovement().x;
        test.assertTrue(plain ? Math.abs(turn) < 1e-8 : turn > 1e-5, "Unexpected turn " + turn + " for " + p);
        if (!plain) {
            test.assertTrue(fuze.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag()
                    .contains("createEchoRadarsTorpedoInitialYaw"), "Missing guidance state " + p);
            var remote = test.absolutePos(CONTROLLER).east(8192);
            var tag = new CompoundTag();
            tag.put("monitorPos", NbtUtils.writeBlockPos(remote));
            var other = ModItems.GUIDED_FUZE.asStack();
            other.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
            Vec3 before = p.getDeltaMovement();
            CbcmsTorpedoGuidance.guideInWater(other, p);
            test.assertTrue(p.getDeltaMovement().equals(before) && SonarScanManager.loadedChunk(test.getLevel(), remote) == null,
                    "Unloaded controller changed course or loaded a chunk");
        }
    }

    private static void checkContact(GameTestHelper test, AbstractCannonProjectile p) {
        BlockPos pos = new BlockPos(4, 4, 7);
        test.setBlock(pos, CreateEchoRadars.SONAR.get().defaultBlockState().setValue(SonarBlock.FACING, Direction.NORTH));
        SonarBlockEntity sonar = test.getBlockEntity(pos);
        sonar.scanEntitiesAtScanStart(sonar.emitterPosition(), sonar.orientation(), 16, 110, 90, SideScanGeometry.Emitters.BOTH);
        test.assertTrue(sonar.getTracks().stream().anyMatch(t -> t.id().equals(p.getUUID().toString())),
                "Missing sonar contact " + p);
        sonar.applyRadarDetectionSettings(new RadarDetectionSettings(true, true, true, true, false, true, true));
        test.assertFalse(sonar.getTracks().stream().anyMatch(t -> t.id().equals(p.getUUID().toString())),
                "Projectile filter failed " + p);
    }
}

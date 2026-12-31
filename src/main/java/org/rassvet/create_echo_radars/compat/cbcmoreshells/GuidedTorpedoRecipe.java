package org.rassvet.create_echo_radars.compat.cbcmoreshells;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CustomRecipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.SimpleCraftingRecipeSerializer;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.rassvet.create_echo_radars.CreateEchoRadars;
import rbasamoyai.createbigcannons.index.CBCDataComponents;

import java.util.List;
import java.util.function.Supplier;

/** Some CBCMS versions expose block torpedoes without a working item fuzing recipe. */
public final class GuidedTorpedoRecipe extends CustomRecipe {
    private static final DeferredRegister<RecipeSerializer<?>> SERIALIZERS =
            DeferredRegister.create(Registries.RECIPE_SERIALIZER, CreateEchoRadars.MOD_ID);
    private static final Supplier<SimpleCraftingRecipeSerializer<GuidedTorpedoRecipe>> SERIALIZER =
            SERIALIZERS.register("guided_torpedo", () -> new SimpleCraftingRecipeSerializer<>(GuidedTorpedoRecipe::new));

    public static void register(IEventBus bus) {
        SERIALIZERS.register(bus);
    }

    private GuidedTorpedoRecipe(CraftingBookCategory category) {
        super(category);
    }

    @Override
    public boolean canCraftInDimensions(int width, int height) {
        return width * height >= 2;
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return SERIALIZER.get();
    }

    @Override
    public boolean matches(CraftingInput input, Level level) {
        return ingredients(input) != null;
    }

    @Override
    public ItemStack assemble(CraftingInput input, HolderLookup.Provider registries) {
        var pair = ingredients(input);
        if (pair == null) return ItemStack.EMPTY;
        ItemStack result = pair.torpedo.copyWithCount(1);
        result.set(CBCDataComponents.FUZE, ItemContainerContents.fromItems(List.of(pair.fuze.copyWithCount(1))));
        return result;
    }

    private static Pair ingredients(CraftingInput input) {
        if (input.ingredientCount() != 2) return null;
        ItemStack torpedo = ItemStack.EMPTY, fuze = ItemStack.EMPTY;
        for (int i = 0; i < input.size(); i++) {
            ItemStack stack = input.getItem(i);
            if (stack.isEmpty()) continue;
            if (CbcmsTorpedoGuidance.isBoundFuze(stack)) fuze = stack;
            else if (stack.getItem() instanceof BlockItem && stack.getOrDefault(
                    CBCDataComponents.FUZE, ItemContainerContents.EMPTY).equals(ItemContainerContents.EMPTY)) {
                // CBCMS sets an empty FUZE component even on an unfuzed block item.
                var id = BuiltInRegistries.ITEM.getKey(stack.getItem());
                if (id == null || !id.getNamespace().equals("cbcmoreshells")
                        || !BuiltInRegistries.ENTITY_TYPE.getOptional(id)
                        .map(type -> type.is(CbcmsTorpedoGuidance.GUIDED_TORPEDOES)).orElse(false)) return null;
                torpedo = stack;
            } else return null;
        }
        return torpedo.isEmpty() || fuze.isEmpty() ? null : new Pair(torpedo, fuze);
    }

    private record Pair(ItemStack torpedo, ItemStack fuze) {}
}

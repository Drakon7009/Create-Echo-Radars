package org.rassvet.create_echo_radars.mixin;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.item.crafting.RecipeManager;
import net.neoforged.fml.ModList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;

/** Older CBCMS releases use the legacy output key for the Create compacting recipe. */
@Mixin(RecipeManager.class)
public abstract class TorpedoMoldRecipeMixin {
    @Inject(method = "apply(Ljava/util/Map;Lnet/minecraft/server/packs/resources/ResourceManager;Lnet/minecraft/util/profiling/ProfilerFiller;)V",
            at = @At("HEAD"))
    private void createEchoRadars$readLegacyMolds(Map<ResourceLocation, JsonElement> recipes,
                                                  ResourceManager resources, ProfilerFiller profiler,
                                                  CallbackInfo ci) {
        if (!ModList.get().isLoaded("cbcmoreshells")) return;
        for (var entry : recipes.entrySet()) {
            var id = entry.getKey();
            String path = id.getPath();
            if (!id.getNamespace().equals("cbcmoreshells") || !path.startsWith("torpedo_components/")
                    || !path.endsWith("_torpedo_mold") || !entry.getValue().isJsonObject()) continue;
            var recipe = entry.getValue().getAsJsonObject();
            if (!new JsonPrimitive("create:compacting").equals(recipe.get("type"))
                    || !recipe.has("results") || !recipe.get("results").isJsonArray()) continue;
            // Accept only this mold and its matching component. Leave modern outputs,
            // inputs, conditions and any third-party changes to quantities untouched.
            String base = "cbcmoreshells:" + path.substring("torpedo_components/".length(),
                    path.length() - "_mold".length());
            for (var output : recipe.getAsJsonArray("results")) {
                if (!output.isJsonObject()) continue;
                var stack = output.getAsJsonObject();
                if (stack.has("id") || !(stack.get("item") instanceof JsonPrimitive item) || !item.isString())
                    continue;
                String value = item.getAsString();
                if (value.equals(base + "_mold") || value.equals(base + "_component")) {
                    stack.add("id", stack.remove("item"));
                }
            }
        }
    }
}

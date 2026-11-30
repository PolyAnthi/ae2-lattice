package dev.ae2lattice.client.compat;

import org.jetbrains.annotations.Nullable;

import dev.emi.emi.api.EmiApi;
import dev.emi.emi.api.recipe.EmiRecipe;
import dev.emi.emi.api.stack.EmiStack;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEFluidKey;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.resources.ResourceLocation;

/** Only loaded when EMI is installed (see {@link EmiRecipeView}). */
final class EmiBridge {
    static boolean browse(AEKey key, boolean uses) {
        EmiStack stack;
        if (key instanceof AEItemKey item) stack = EmiStack.of(item.toStack());
        else if (key instanceof AEFluidKey fluid) stack = EmiStack.of(fluid.getFluid(), fluid.copyTag());
        else return false;
        if (uses) EmiApi.displayUses(stack);
        else EmiApi.displayRecipes(stack);
        return true;
    }

    @Nullable
    static ClientTooltipComponent recipeBox(ResourceLocation id) throws Exception {
        EmiRecipe recipe = EmiApi.getRecipeManager().getRecipe(id);
        if (recipe == null) return null;
        // EMI's own hover box. Not part of EMI's public API, so constructed reflectively.
        Object c = Class.forName("dev.emi.emi.screen.tooltip.RecipeTooltipComponent")
                .getConstructor(EmiRecipe.class).newInstance(recipe);
        return c instanceof ClientTooltipComponent ctc ? ctc : null;
    }

    private EmiBridge() {}
}

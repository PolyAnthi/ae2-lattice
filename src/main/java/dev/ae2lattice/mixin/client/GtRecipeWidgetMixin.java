package dev.ae2lattice.mixin.client;

import dev.ae2lattice.client.compat.RecipeMachine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Optional GT hook, scoped to newly created widgets in Lattice's EMI machine hover. */
@Pseudo
@Mixin(targets = "com.gregtechceu.gtceu.integration.xei.widgets.GTRecipeWidget", remap = false)
public abstract class GtRecipeWidgetMixin {
    @Inject(method = "<init>(Lcom/gregtechceu/gtceu/api/recipe/GTRecipe;)V", at = @At("RETURN"), require = 0, remap = false)
    private void ae2lattice$selectMachineTier(CallbackInfo ci) {
        RecipeMachine.configureWidget(this);
    }
}

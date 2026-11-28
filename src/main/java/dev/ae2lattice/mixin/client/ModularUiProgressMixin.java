package dev.ae2lattice.mixin.client;

import dev.ae2lattice.client.compat.RecipeProgress;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Newer GregTech builds use ModularUI rather than LDLib for their recipe preview. */
@Pseudo
@Mixin(targets = "brachy.modularui.drawable.progress.BaseProgressDrawable", remap = false)
public abstract class ModularUiProgressMixin {
    @Inject(method = "getCurrentProgress(II)F", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void ae2lattice$machineProgress(int width, int height, CallbackInfoReturnable<Float> cir) {
        if (RecipeProgress.active()) cir.setReturnValue((float) RecipeProgress.displayed(0));
    }
}

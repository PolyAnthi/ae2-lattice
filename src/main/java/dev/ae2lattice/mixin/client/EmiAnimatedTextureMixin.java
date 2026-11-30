package dev.ae2lattice.mixin.client;

import dev.ae2lattice.client.compat.RecipeProgress;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Optional EMI hook; applies only inside Lattice's scoped recipe-hover render. */
@Pseudo
@Mixin(targets = "dev.emi.emi.api.widget.AnimatedTextureWidget", remap = false)
public abstract class EmiAnimatedTextureMixin {
    @Shadow @Final protected int time;

    // The first stored int local after mouseX/mouseY is subTime. Override before EMI applies its
    // direction/reverse-fill flags. Both names cover the development and Forge runtime methods.
    @ModifyVariable(method = {"render", "m_88315_"}, at = @At(value = "STORE", ordinal = 0),
            ordinal = 2, require = 0, remap = false)
    private int ae2lattice$machineProgress(int demoPhase) {
        return RecipeProgress.animationPhase(demoPhase, time);
    }
}

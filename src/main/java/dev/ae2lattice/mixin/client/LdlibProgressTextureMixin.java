package dev.ae2lattice.mixin.client;

import dev.ae2lattice.client.compat.RecipeProgress;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Redirect;

/** GregTech's LDLib recipe arrows, including automatic progress textures. Do not mutate shared textures. */
@Pseudo
@Mixin(targets = "com.lowdragmc.lowdraglib.gui.texture.ProgressTexture", remap = false)
public abstract class LdlibProgressTextureMixin {
    @Shadow protected double progress;

    // LDLib 1.0.40.b reads this field four times, with no double local to modify. Newer versions
    // read it into a local first. Redirecting the reads supports both without changing shared textures.
    @Redirect(method = "drawInternal", at = @At(value = "FIELD",
            target = "Lcom/lowdragmc/lowdraglib/gui/texture/ProgressTexture;progress:D",
            opcode = org.objectweb.asm.Opcodes.GETFIELD), require = 0, remap = false)
    private double ae2lattice$machineProgress(@Coerce Object texture) {
        return RecipeProgress.displayed(progress);
    }
}

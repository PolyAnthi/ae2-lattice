package dev.ae2lattice.mixin;

import appeng.helpers.patternprovider.PatternProviderLogic;
import dev.ae2lattice.server.MachineResolver;
import net.minecraft.core.Direction;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Observe AE2's chosen inventory face without changing insertion or round-robin order. */
@Mixin(value = PatternProviderLogic.class, remap = false)
public abstract class PatternProviderLogicMixin implements MachineResolver.DispatchSource {
    @Shadow private Direction sendDirection;
    @Unique private Direction ae2lattice$dispatchSide;

    @Inject(method = "pushPattern", at = @At("HEAD"))
    private void ae2lattice$clearDispatch(CallbackInfoReturnable<Boolean> cir) {
        // Failed pushes and crafting machines accepting a plan bypass the inventory path.
        ae2lattice$dispatchSide = null;
    }

    // sendStacksOut can clear sendDirection before pushPattern returns to the CPU.
    @Inject(method = "pushPattern", at = @At(value = "INVOKE",
            target = "Lappeng/helpers/patternprovider/PatternProviderLogic;sendStacksOut()Z"), require = 0)
    private void ae2lattice$recordDispatch(CallbackInfoReturnable<Boolean> cir) {
        ae2lattice$dispatchSide = sendDirection;
    }

    @Override
    public @Nullable Direction ae2lattice$takeDispatchSide() {
        var side = ae2lattice$dispatchSide;
        ae2lattice$dispatchSide = null;
        return side;
    }
}

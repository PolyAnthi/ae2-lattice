package dev.ae2lattice.mixin;

import appeng.api.config.Actionable;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.me.storage.NetworkStorage;
import dev.ae2lattice.server.StockingPulls;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = NetworkStorage.class, remap = false)
public abstract class NetworkStorageMixin implements StockingPulls.Source {
    @Unique private StockingPulls ae2lattice$pulls;

    @Override
    public StockingPulls ae2lattice$stockingPulls() {
        if (ae2lattice$pulls == null) ae2lattice$pulls = new StockingPulls();
        return ae2lattice$pulls;
    }

    @Inject(method = "extract", at = @At("TAIL"), require = 0)
    private void ae2lattice$observePull(AEKey key, long amount, Actionable mode, IActionSource source,
            CallbackInfoReturnable<Long> cir) {
        if (ae2lattice$pulls == null) return;
        try {
            ae2lattice$pulls.observe(source, mode, cir.getReturnValueJ());
        } catch (RuntimeException ignored) {
            // An optional machine integration must never interrupt an AE2 extraction.
        }
    }
}

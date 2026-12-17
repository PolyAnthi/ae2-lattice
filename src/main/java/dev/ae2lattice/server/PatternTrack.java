package dev.ae2lattice.server;

import java.lang.ref.WeakReference;
import java.util.LinkedHashMap;
import java.util.Map;

import org.jetbrains.annotations.Nullable;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import dev.ae2lattice.net.SnapshotData.Target;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * What Lattice has observed about one pattern in one job: which machines it went to, and when output last came
 * back. Outstanding outputs are attributed by JobTrack; scheduled/stored counts come from AE2 and machine
 * state from the machine itself.
 */
public final class PatternTrack {
    public final int id;
    public final IPatternDetails details;
    final Map<String, MachineSlot> machines = new LinkedHashMap<>();
    long lastScanTick = Long.MIN_VALUE / 2;
    boolean stockingRoute;
    /** Last time output came back (or when the current wait started). Measured, not estimated. */
    long lastOutputTick;

    static final class MachineSlot {
        final BlockPos pos;
        final ResourceKey<Level> dim;
        final ItemStack icon;
        final Component name;
        WeakReference<ICraftingProvider> provider;
        boolean requiresRecipeMatch;
        /** A possible destination before dispatch, never evidence for usage or another CPU. */
        boolean directPreview;
        boolean confirmed;
        /** A dispatch with multiple possible destinations does not mark every one as used. */
        boolean used;

        MachineSlot(BlockPos pos, ResourceKey<Level> dim, ItemStack icon, Component name, ICraftingProvider provider,
                boolean requiresRecipeMatch) {
            this.pos = pos;
            this.dim = dim;
            this.icon = icon;
            this.name = name;
            this.provider = new WeakReference<>(provider);
            this.requiresRecipeMatch = requiresRecipeMatch;
        }

        boolean include(Target target, boolean exactRecipe) {
            if (target == Target.THIS_STEP && exactRecipe) confirmed = true;
            // Once this route is confirmed for the pattern, keep its busy/queued preview too.
            // The caller still attributes current progress to THIS_STEP or OTHER independently.
            return !requiresRecipeMatch || confirmed || used;
        }
    }

    PatternTrack(int id, IPatternDetails details, long now) {
        this.id = id;
        this.details = details;
        this.lastOutputTick = now;
    }

    void returned(long now) {
        lastOutputTick = now;
    }

    boolean needsScan(long now, long inMachines) {
        long elapsed = now - lastScanTick;
        // Toggle buses can connect a new input after dispatch. Only poll active work on these routes.
        return (stockingRoute && inMachines != 0 && elapsed >= 20)
                || (machines.isEmpty() && elapsed > 100) || elapsed > 1200;
    }

    void observeProvider(ICraftingProvider provider, boolean dispatched) {
        observeRoutes(provider, dispatched, MachineResolver.discover(provider, dispatched));
    }

    void observeRoutes(ICraftingProvider provider, boolean dispatched, MachineResolver.Discovery routes) {
        stockingRoute |= routes.stockingRoute();
        for (var route : routes.targets()) {
            var slot = addMachine(route, provider, dispatched);
            // A known push confirms the destination for this job, independent of its current recipe.
            if (slot != null && dispatched && routes.push() != null && routes.push().matches(route)) slot.used = true;
        }
    }

    @Nullable
    MachineSlot addMachine(MachineResolver.Target t, ICraftingProvider provider, boolean used) {
        if (dev.ae2lattice.ProviderFilter.isProviderIcon(t.icon())) return null;
        String k = t.dim().location() + "@" + t.pos().asLong();
        var slot = machines.get(k);
        if (slot == null) {
            slot = new MachineSlot(t.pos(), t.dim(), t.icon(), t.name(), provider, t.requiresRecipeMatch());
            machines.put(k, slot);
        } else {
            slot.provider = new WeakReference<>(provider);
            slot.requiresRecipeMatch &= t.requiresRecipeMatch();
        }
        slot.directPreview |= t.directType() != null;
        slot.used |= used && !t.requiresRecipeMatch();
        return slot;
    }
}

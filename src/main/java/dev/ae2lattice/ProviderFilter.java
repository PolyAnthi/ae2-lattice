package dev.ae2lattice;

import java.util.Set;
import appeng.api.parts.IPartItem;
import appeng.block.crafting.PatternProviderBlock;
import appeng.helpers.patternprovider.PatternProviderLogicHost;
import dev.ae2lattice.net.SnapshotData.PatternState;
import dev.ae2lattice.net.SnapshotData.Finished;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;

/** Pattern storage/dispatch endpoints must not be presented as processing machines. */
public final class ProviderFilter {
    // ExtendedAE's block does not subclass AE2's provider block. These are stable registry IDs,
    // not translated/custom names; parts and AE2 block subclasses are also identified by type.
    private static final Set<String> PROVIDER_ITEMS = Set.of("ae2:pattern_provider", "ae2:cable_pattern_provider",
            "expatternprovider:ex_pattern_provider", "expatternprovider:ex_pattern_provider_part");

    public static boolean isProviderHost(Object host) { return host instanceof PatternProviderLogicHost; }

    public static boolean isProviderItemId(ResourceLocation id) { return PROVIDER_ITEMS.contains(id.toString()); }

    public static boolean isProviderIcon(ItemStack icon) {
        if (icon == null || icon.isEmpty()) return false;
        var item = icon.getItem();
        return item instanceof BlockItem block && block.getBlock() instanceof PatternProviderBlock
                || item instanceof IPartItem<?> part && PatternProviderLogicHost.class.isAssignableFrom(part.getPartClass())
                || isProviderItemId(BuiltInRegistries.ITEM.getKey(item));
    }

    /** Protect a new client connected to a server which still reports providers as machines. */
    public static PatternState withoutProviders(PatternState step) {
        var machines = step.machines().stream().filter(machine -> !isProviderIcon(machine.icon())).toList();
        return machines.size() == step.machines().size() ? step : new PatternState(step.id(), step.remainingRuns(),
                step.inMachines(), step.sinceOutputTicks(), machines, step.servedBy());
    }

    public static Finished withoutProviders(Finished job) {
        if (job == null) return null;
        var machines = job.machines().stream().filter(machine -> !isProviderIcon(machine.icon())).toList();
        return machines.size() == job.machines().size() ? job : new Finished(job.id(), job.success(), job.output(),
                job.remaining(), job.elapsedNanos(), job.ageTicks(), job.steps(), machines);
    }
    private ProviderFilter() {}
}

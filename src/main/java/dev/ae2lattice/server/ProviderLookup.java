package dev.ae2lattice.server;

import java.util.Collection;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.function.Function;

import org.jetbrains.annotations.Nullable;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.helpers.patternprovider.PatternProviderLogicHost;
import appeng.parts.AEBasePart;
import dev.ae2lattice.mixin.PatternProviderLogicAccessor;
import dev.ae2lattice.net.ProviderNetwork;
import dev.ae2lattice.net.ProviderNetwork.Entry;
import dev.ae2lattice.net.ProviderNetwork.Location;
import dev.ae2lattice.net.ProviderNetwork.Request;
import dev.ae2lattice.net.ProviderNetwork.Result;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

/** Query the exact patterns in the viewed job, independently of dispatch and machine resolution. */
final class ProviderLookup {
    record Host(Location location, String name) {}

    static Result find(Request request, Collection<PatternTrack> patterns,
            Function<IPatternDetails, Iterable<ICraftingProvider>> providers,
            Function<ICraftingProvider, Host> locate) {
        var found = new LinkedHashMap<Location, Entry>();
        var cache = new IdentityHashMap<ICraftingProvider, Host>();
        boolean matched = false, partial = false;
        int visited = 0;
        for (var pattern : patterns) {
            if (request.pattern() != ProviderNetwork.WHOLE_JOB && request.pattern() != pattern.id) continue;
            matched = true;
            if (++visited > 8192) {
                partial = true;
                break;
            }
            var seen = new HashSet<Location>();
            try {
                // AE2 shares its round-robin iterator with crafting. Finish the cycle even at the display limit.
                for (var provider : providers.apply(pattern.details)) {
                    if (!cache.containsKey(provider)) {
                        if (cache.size() >= 4096) {
                            partial = true;
                            continue;
                        }
                        try {
                            cache.put(provider, locate.apply(provider));
                        } catch (RuntimeException | LinkageError unavailable) {
                            cache.put(provider, null);
                        }
                    }
                    var host = cache.get(provider);
                    if (host == null || host.location().dimension().toString().length() > ProviderNetwork.MAX_DIMENSION) {
                        partial = true;
                        continue;
                    }
                    var key = host.location();
                    if (!seen.add(key)) continue;
                    var old = found.get(key);
                    if (old != null) {
                        found.put(key, new Entry(key, old.name(), old.firstPattern(), old.patterns() + 1));
                    } else if (found.size() < ProviderNetwork.MAX_PROVIDERS) {
                        found.put(key, new Entry(key, host.name(), pattern.id, 1));
                    } else partial = true;
                }
            } catch (RuntimeException | LinkageError unavailable) {
                partial = true;
            }
            if (seen.isEmpty()) partial = true;
        }
        if (!matched) return Result.error(request, "This recipe is no longer in the selected job.");
        if (found.isEmpty()) return Result.error(request, "No provider location is available for these patterns.");
        return new Result(request, List.copyOf(found.values()), partial ? "Some providers could not be listed." : "");
    }

    @Nullable
    static Host locate(ICraftingProvider provider) {
        Object host = provider instanceof PatternProviderLogicAccessor access ? access.ae2lattice$getHost() : provider;
        Level level;
        BlockPos pos;
        if (host instanceof PatternProviderLogicHost standard) {
            var block = standard.getBlockEntity();
            if (block == null || block.isRemoved()) return null;
            level = block.getLevel();
            pos = block.getBlockPos();
        } else if (host instanceof BlockEntity block && !block.isRemoved()) {
            level = block.getLevel();
            pos = block.getBlockPos();
        } else if (Reflect.invoke(host, "getLevel") instanceof Level world
                && Reflect.invoke(host, "getPos") instanceof BlockPos position) {
            // GregTech ME Pattern Buffer: highlight the input part itself, even on a shared multiblock.
            level = world;
            pos = position;
        } else return null;
        if (level == null || !level.isLoaded(pos)) return null;
        var side = host instanceof AEBasePart part ? part.getSide() : null;
        var location = new Location(level.dimension().location(), pos.immutable(), side);
        var name = MachineResolver.customName(host);
        if (name == null && host instanceof PatternProviderLogicHost standard) {
            var icon = standard.getTerminalIcon();
            if (icon != null) name = icon.getDisplayName();
        }
        if (name == null) name = level.getBlockState(pos).getBlock().getName();
        return new Host(location, name.getString(ProviderNetwork.MAX_NAME));
    }

    private ProviderLookup() {}
}

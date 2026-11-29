package dev.ae2lattice.server;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import appeng.api.crafting.IPatternDetails;

/** Recipe/destination evidence only. Job counts, ownership and machine progress are never shared. */
final class MachineAssociations {
    private final Map<IPatternDetails, List<PatternTrack>> patterns = new HashMap<>();

    /** Caller restricts this index to active CPUs on the viewed CPU's grid. */
    void add(JobTrack job) {
        for (var pattern : job.patterns.values()) {
            patterns.computeIfAbsent(pattern.details, key -> new ArrayList<>()).add(pattern);
        }
    }

    void inherit(PatternTrack viewed) {
        for (var peer : patterns.getOrDefault(viewed.details, List.of())) {
            if (peer == viewed) continue;
            for (var entry : peer.machines.entrySet()) {
                var known = entry.getValue();
                // Restrict evidence to a destination the viewed pattern can currently route to.
                // A matching output, machine type, or coordinate in a different dimension is not enough.
                var destination = viewed.machines.get(entry.getKey());
                if (destination == null || dev.ae2lattice.ProviderFilter.isProviderIcon(known.icon)) continue;
                if (known.confirmed || (known.used && !known.requiresRecipeMatch)) destination.confirmed = true;
            }
        }
    }
}

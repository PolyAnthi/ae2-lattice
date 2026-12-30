package dev.ae2lattice.server;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.me.service.CraftingService;
import dev.ae2lattice.mixin.ExecutingCraftingJobAccessor;
import dev.ae2lattice.net.CraftingControlNetwork;
import dev.ae2lattice.net.ProviderNetwork;
import dev.ae2lattice.net.RawResourceData;
import dev.ae2lattice.net.RawResourceNetwork;
import net.minecraft.server.level.ServerPlayer;

/** On-demand features are bound to the CPU/job the player is currently permitted to view. */
public final class ServerFeatures {
    public static void providers(ServerPlayer player, ProviderNetwork.Request request) {
        var view = ServerHooks.viewedJob(player, request.job());
        if (view == null || view.cpu().getGrid() == null
                || !(view.cpu().getGrid().getCraftingService() instanceof CraftingService service)) {
            ProviderNetwork.send(player, ProviderNetwork.Result.error(request, "This job is no longer available."));
            return;
        }
        var sub = view.subscription();
        if (ServerHooks.tick() - sub.lastProviderRequest < 5) {
            ProviderNetwork.send(player, ProviderNetwork.Result.error(request, "Please wait a moment and try again."));
            return;
        }
        sub.lastProviderRequest = ServerHooks.tick();
        ProviderNetwork.send(player, ProviderLookup.find(request, view.track().patterns.values(),
                service::getProviders, ProviderLookup::locate));
    }

    public static void rawResources(ServerPlayer player, RawResourceNetwork.Request request) {
        var view = ServerHooks.viewedJob(player, request.job());
        if (view == null || request.pattern() < -1) {
            RawResourceNetwork.send(player, RawResourceData.error(request.request(), request.job(), request.pattern(), "This job is no longer selected"));
            return;
        }
        var sub = view.subscription();
        if (ServerHooks.tick() - sub.lastRawRequest < 20) {
            RawResourceNetwork.send(player, RawResourceData.error(request.request(), request.job(), request.pattern(), "Please wait a moment before refreshing"));
            return;
        }
        sub.lastRawRequest = ServerHooks.tick();
        try {
            var cpu = view.cpu();
            var track = view.track();
            var grid = cpu.getGrid();
            var job = track.job.get();
            if (grid == null || job == null) throw new IllegalStateException("Job unavailable");
            var target = ((ExecutingCraftingJobAccessor) (Object) job).ae2lattice$getFinalOutput();
            IPatternDetails fixed = null;
            int rootRoutes = 0;
            if (request.pattern() >= 0) {
                fixed = track.patterns.values().stream().filter(p -> p.id == request.pattern()).map(p -> p.details).findFirst().orElseThrow();
                target = fixed.getPrimaryOutput(); // One complete run of this exact pattern.
            } else if (target != null) {
                for (var pattern : track.patterns.values()) {
                    var primary = pattern.details.getPrimaryOutput();
                    if (primary != null && target.what().equals(primary.what())) {
                        if (fixed == null) fixed = pattern.details;
                        rootRoutes++;
                    }
                }
            }
            if (target == null) throw new IllegalStateException("No requested output");
            var converted = new HashMap<IPatternDetails, RawResourceCalculator.Recipe>();
            long deadline = System.nanoTime() + 150_000_000L;
            var calculator = new RawResourceCalculator(key -> {
                if (System.nanoTime() > deadline) throw new IllegalStateException("Pattern lookup time limit");
                // Use this job's known route first. Stored intermediates still query the whole grid.
                var patterns = new LinkedHashSet<IPatternDetails>();
                for (var pattern : track.patterns.values()) {
                    for (var output : pattern.details.getOutputs()) {
                        if (output != null && key.equals(output.what())) { patterns.add(pattern.details); break; }
                    }
                }
                patterns.addAll(grid.getCraftingService().getCraftingFor(key));
                if (patterns.size() > 128) throw new IllegalStateException("Too many alternative patterns");
                var result = new ArrayList<RawResourceCalculator.Recipe>();
                for (var pattern : patterns) result.add(converted.computeIfAbsent(pattern, ServerFeatures::describe));
                return result;
            });
            var result = calculator.calculate(target.what(), target.amount(), fixed == null ? null : converted.computeIfAbsent(fixed, ServerFeatures::describe));
            RawResourceNetwork.send(player, new RawResourceData(request.request(), request.job(), request.pattern(), target,
                    result.raw(), result.surplus(), result.choices() || rootRoutes > 1, result.error()));
        } catch (RuntimeException error) {
            dev.ae2lattice.Lattice.LOG.debug("Could not fully expand raw resources", error);
            RawResourceNetwork.send(player, RawResourceData.error(request.request(), request.job(), request.pattern(),
                    "Could not fully resolve the network patterns within the calculation limits"));
        }
    }

    static RawResourceCalculator.Recipe describe(IPatternDetails pattern) {
        var inputs = new ArrayList<GenericStack>();
        var outputs = new ArrayList<GenericStack>();
        boolean substitutions = false;
        for (var output : pattern.getOutputs()) if (output != null) outputs.add(output);
        for (var input : pattern.getInputs()) {
            var possible = input.getPossibleInputs();
            if (possible.length == 0) throw new IllegalArgumentException("Empty encoded ingredient");
            substitutions |= possible.length > 1;
            var encoded = possible[0];
            long amount = Math.multiplyExact(encoded.amount(), input.getMultiplier());
            inputs.add(new GenericStack(encoded.what(), amount));
            AEKey remainder = input.getRemainingKey(encoded.what());
            if (remainder != null) outputs.add(new GenericStack(remainder, input.getMultiplier()));
        }
        return new RawResourceCalculator.Recipe(pattern.getDefinition(), List.copyOf(inputs), List.copyOf(outputs), substitutions);
    }

    public static void suspend(ServerPlayer player, CraftingControlNetwork.Request request) {
        var view = ServerHooks.viewedJob(player, request.job());
        if (view == null) return;
        view.track().suspended = request.suspended();
        view.cpu().markDirty();
        CraftingControlNetwork.send(player, request.job(), request.suspended());
    }
    private ServerFeatures() {}
}

package dev.ae2lattice.server;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;

/** From-scratch cost of an encoded route. The only stock is surplus produced by this calculation. */
public final class RawResourceCalculator {
    public record Recipe(Object identity, List<GenericStack> inputs, List<GenericStack> outputs, boolean substitutions) {}
    public record Result(List<GenericStack> raw, List<GenericStack> surplus, boolean choices, String error) {}
    private static final int MAX_WORK = 4096, MAX_KEYS = 512, MAX_DEPTH = 64;
    private final Function<AEKey, List<Recipe>> source;
    private final Map<AEKey, List<Recipe>> cache = new HashMap<>();
    private int work;

    public RawResourceCalculator(Function<AEKey, List<Recipe>> source) { this.source = source; }

    public Result calculate(AEKey key, long amount, Recipe fixedRoot) {
        var ledger = new Ledger();
        work = 0;
        cache.clear();
        try {
            if (amount <= 0) throw new Failure("Invalid requested amount");
            require(key, amount, ledger, new HashSet<>(), fixedRoot);
            return new Result(stacks(ledger.raw), stacks(ledger.stock), ledger.choices, "");
        } catch (Failure failure) {
            return new Result(List.of(), List.of(), false, failure.getMessage());
        } catch (ArithmeticException overflow) {
            return new Result(List.of(), List.of(), false, "The pattern quantities exceed the supported range");
        }
    }

    private void require(AEKey key, long amount, Ledger ledger, Set<Object> path, Recipe fixed) {
        if (++work > MAX_WORK || path.size() >= MAX_DEPTH) throw new Failure("Pattern expansion limit reached; no complete total is available");
        amount -= take(ledger.stock, key, amount);
        if (amount == 0) return;
        var candidates = fixed != null ? List.of(fixed) : cache.computeIfAbsent(key, k -> source.apply(k).stream()
                .filter(recipe -> totals(recipe.outputs).getOrDefault(k, 0L) > totals(recipe.inputs).getOrDefault(k, 0L)).toList());
        if (candidates.isEmpty()) {
            add(ledger.raw, key, amount); // Only a network pattern lookup can establish a raw terminal.
            return;
        }
        Failure last = new Failure("A pattern loop could not be resolved from raw inputs");
        int tried = 0;
        for (var recipe : candidates) {
            if (++tried > 32) throw new Failure("Too many alternative patterns to resolve a complete route");
            if (path.contains(recipe.identity)) continue;
            var next = ledger.copy();
            next.choices |= candidates.size() > 1 || recipe.substitutions;
            path.add(recipe.identity);
            try {
                var inputs = totals(recipe.inputs);
                var outputs = totals(recipe.outputs);
                long out = outputs.getOrDefault(key, 0L), self = inputs.getOrDefault(key, 0L);
                if (out <= self) throw new Failure("A pattern only returns its input and cannot produce the requested resource");
                long runs = ceil(Math.max(1, amount - self), out - self);
                // An explicitly returned tool/catalyst is needed once per batch, then reused between runs.
                for (var input : inputs.entrySet()) {
                    long reused = Math.min(input.getValue(), outputs.getOrDefault(input.getKey(), 0L));
                    long needed = Math.addExact(Math.multiplyExact(input.getValue() - reused, runs), reused);
                    require(input.getKey(), needed, next, path, null);
                }
                for (var output : outputs.entrySet()) {
                    long reused = Math.min(output.getValue(), inputs.getOrDefault(output.getKey(), 0L));
                    add(next.stock, output.getKey(), Math.addExact(Math.multiplyExact(output.getValue() - reused, runs), reused));
                }
                if (take(next.stock, key, amount) != amount) throw new Failure("The encoded pattern cannot supply its stated output");
                ledger.replace(next);
                return;
            } catch (Failure failure) {
                last = failure;
                if (work > MAX_WORK) throw failure;
            } finally {
                path.remove(recipe.identity);
            }
        }
        throw last;
    }

    private static long ceil(long amount, long batch) { return 1 + (amount - 1) / batch; }
    private static LinkedHashMap<AEKey, Long> totals(List<GenericStack> stacks) {
        var result = new LinkedHashMap<AEKey, Long>();
        for (var stack : stacks) {
            if (stack == null || stack.amount() <= 0) throw new Failure("An encoded pattern has an invalid quantity");
            add(result, stack.what(), stack.amount());
        }
        return result;
    }
    private static void add(Map<AEKey, Long> map, AEKey key, long amount) {
        map.merge(key, amount, Math::addExact);
        if (map.size() > MAX_KEYS) throw new Failure("Too many distinct resources to show a complete total");
    }
    private static long take(Map<AEKey, Long> stock, AEKey key, long amount) {
        long stored = stock.getOrDefault(key, 0L), taken = Math.min(stored, amount);
        if (stored == taken) stock.remove(key);
        else stock.put(key, stored - taken);
        return taken;
    }
    private static List<GenericStack> stacks(Map<AEKey, Long> map) {
        var result = new ArrayList<GenericStack>();
        map.forEach((key, amount) -> { if (amount > 0) result.add(new GenericStack(key, amount)); });
        return List.copyOf(result);
    }
    private static final class Ledger {
        final Map<AEKey, Long> raw = new LinkedHashMap<>(), stock = new LinkedHashMap<>();
        boolean choices;
        Ledger copy() { var copy = new Ledger(); copy.replace(this); return copy; }
        void replace(Ledger from) {
            raw.clear(); raw.putAll(from.raw);
            stock.clear(); stock.putAll(from.stock);
            choices = from.choices;
        }
    }
    private static final class Failure extends RuntimeException {
        Failure(String message) { super(message, null, false, false); }
    }
}

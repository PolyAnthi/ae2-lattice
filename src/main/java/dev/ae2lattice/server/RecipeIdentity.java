package dev.ae2lattice.server;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jetbrains.annotations.Nullable;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import net.minecraft.core.RegistryAccess;
import net.minecraft.world.item.crafting.AbstractCookingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraftforge.fluids.FluidStack;

/** Full recipe evidence for server-side attribution, independent of the truncated tooltip contents. */
record RecipeIdentity(List<Content> inputs, List<Content> outputs) {
    RecipeIdentity {
        inputs = combine(inputs);
        outputs = combine(outputs);
    }

    record Content(List<GenericStack> alternatives, boolean chanced) {
        Content(List<GenericStack> alternatives) {
            this(alternatives, false);
        }

        @Nullable GenericStack forKey(AEKey key) {
            return alternatives.stream().filter(s -> s.what().equals(key)).findFirst().orElse(null);
        }
    }

    private static List<Content> combine(List<Content> contents) {
        if (contents.size() <= 1) return List.copyOf(contents);
        record Group(Map<AEKey, Long> amounts, boolean chanced) {}
        var groups = new LinkedHashMap<Set<AEKey>, Group>();
        for (var content : contents) {
            var amounts = new LinkedHashMap<AEKey, Long>();
            for (var stack : content.alternatives) amounts.put(stack.what(), stack.amount());
            groups.merge(amounts.keySet(), new Group(amounts, content.chanced), (a, b) -> {
                b.amounts.forEach((key, amount) -> a.amounts.merge(key, amount, Math::addExact));
                // A guaranteed stack of the same output keeps strict matching.
                return new Group(a.amounts, a.chanced && b.chanced);
            });
        }
        return groups.values().stream().map(g -> new Content(g.amounts.entrySet().stream()
                .map(e -> new GenericStack(e.getKey(), e.getValue())).toList(), g.chanced)).toList();
    }

    /** Only the output requested by the pattern can change how we compare batch sizes. */
    boolean matches(IPatternDetails pattern) {
        var primary = pattern.getPrimaryOutput();
        if (primary == null || primary.amount() <= 0 || inputs.isEmpty()) return false;
        RecipeIdentity expected = null;
        for (var output : outputs) {
            var actual = output.forKey(primary.what());
            if (actual == null || actual.amount() <= 0) continue;
            // Most subnet destinations make a different product; avoid expanding pattern alternatives for them.
            if (expected == null) expected = fromPattern(pattern);
            if (expected == null) return false;
            if (matchesInputs(expected.inputs, primary.amount(), actual.amount(), output.chanced)) return true;
        }
        return false;
    }

    private boolean matchesInputs(List<Content> expected, long patternOutput, long machineOutput, boolean chanced) {
        // Assign each pattern input to one machine ingredient. Overlapping alternatives are ambiguous;
        // do not claim a match in that case. Multiple pattern slots of the same item are combined.
        var supplied = new BigInteger[inputs.size()];
        var required = new Long[inputs.size()];
        java.util.Arrays.fill(supplied, BigInteger.ZERO);
        for (var entry : expected) {
            int index = -1;
            GenericStack selected = null, ingredient = null;
            for (var possible : entry.alternatives) {
                for (int i = 0; i < inputs.size(); i++) {
                    var candidate = inputs.get(i).forKey(possible.what());
                    if (candidate == null) continue;
                    if (index != -1 && (index != i || selected.amount() != possible.amount()
                            || ingredient.amount() != candidate.amount())) return false;
                    index = i;
                    selected = possible;
                    ingredient = candidate;
                }
            }
            if (index == -1 || selected.amount() <= 0 || ingredient.amount() <= 0) return false;
            if (required[index] != null && required[index] != ingredient.amount()) return false;
            required[index] = ingredient.amount();
            supplied[index] = supplied[index].add(BigInteger.valueOf(selected.amount()));
        }
        // GT reports the stack on a successful roll. AE2 can encode a conservative estimate
        // (e.g. 100 roses per powder). Compare every input against the first input instead.
        if (required[0] == null) return false;
        var patternScale = chanced ? supplied[0] : BigInteger.valueOf(patternOutput);
        var machineScale = BigInteger.valueOf(chanced ? required[0] : machineOutput);
        for (int i = 0; i < inputs.size(); i++) {
            if (required[i] == null || !supplied[i].multiply(machineScale)
                    .equals(BigInteger.valueOf(required[i]).multiply(patternScale))) return false;
        }
        return true;
    }

    @Nullable static RecipeIdentity fromPattern(IPatternDetails pattern) {
        var inputs = new ArrayList<Content>();
        var outputs = new ArrayList<Content>();
        try {
            for (var input : pattern.getInputs()) {
                var alternatives = new ArrayList<GenericStack>();
                for (var stack : input.getPossibleInputs()) {
                    alternatives.add(new GenericStack(stack.what(), Math.multiplyExact(stack.amount(), input.getMultiplier())));
                }
                if (alternatives.isEmpty()) return null;
                inputs.add(new Content(List.copyOf(alternatives)));
            }
            for (var output : pattern.getOutputs()) if (output != null) outputs.add(new Content(List.of(output)));
            return usable(inputs, outputs);
        } catch (ArithmeticException e) {
            return null;
        }
    }

    @Nullable static RecipeIdentity cooking(AbstractCookingRecipe recipe, RegistryAccess registries) {
        var inputs = new ArrayList<Content>();
        for (var ingredient : recipe.getIngredients()) inputs.add(items(ingredient, false));
        var result = recipe.getResultItem(registries);
        var key = AEItemKey.of(result);
        return usable(inputs, key == null ? List.of()
                : List.of(new Content(List.of(new GenericStack(key, result.getCount())))));
    }

    @Nullable static RecipeIdentity gregtech(@Nullable Object recipe) {
        if (recipe == null || !(Reflect.field(recipe, "inputs") instanceof Map<?, ?> in)
                || !(Reflect.field(recipe, "outputs") instanceof Map<?, ?> out)) return null;
        return usable(contents(in, true), contents(out, false));
    }

    @Nullable private static RecipeIdentity usable(List<Content> inputs, List<Content> outputs) {
        if (inputs.isEmpty() || outputs.isEmpty()
                || inputs.stream().anyMatch(c -> c.alternatives.isEmpty())
                || outputs.stream().anyMatch(c -> c.alternatives.isEmpty())) return null;
        return new RecipeIdentity(inputs, outputs);
    }

    private static List<Content> contents(Map<?, ?> map, boolean input) {
        var result = new ArrayList<Content>();
        for (var value : map.values()) {
            if (!(value instanceof Collection<?> contents)) continue;
            for (var content : contents) {
                // Non-consumed GT catalysts/circuits are not supplied by the processing pattern.
                if (input && Reflect.field(content, "chance") instanceof Integer chance && chance == 0) continue;
                Object ingredient = Reflect.field(content, "content");
                boolean chanced = !input && Boolean.TRUE.equals(Reflect.invoke(content, "isChanced"));
                if (ingredient instanceof Ingredient item) {
                    result.add(items(item, chanced));
                } else if (Reflect.invoke(ingredient, "getStacks") instanceof FluidStack[] fluids) {
                    var alternatives = new ArrayList<GenericStack>();
                    Object amount = Reflect.invoke(ingredient, "getAmount");
                    for (var fluid : fluids) if (!fluid.isEmpty()) {
                        alternatives.add(new GenericStack(AEFluidKey.of(fluid),
                                amount instanceof Number n ? n.longValue() : fluid.getAmount()));
                    }
                    result.add(new Content(List.copyOf(alternatives), chanced));
                }
                // Other GT capabilities (energy, computation, etc.) are not AE2 pattern ingredients.
            }
        }
        return List.copyOf(result);
    }

    private static Content items(Ingredient ingredient, boolean chanced) {
        var alternatives = new ArrayList<GenericStack>();
        Object amount = Reflect.invoke(ingredient, "getAmount");
        for (var stack : ingredient.getItems()) {
            var key = AEItemKey.of(stack);
            if (key != null) alternatives.add(new GenericStack(key,
                    amount instanceof Number n ? n.longValue() : stack.getCount()));
        }
        return new Content(List.copyOf(alternatives), chanced);
    }
}

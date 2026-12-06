package dev.ae2lattice.client.compat;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Optional;

import dev.ae2lattice.net.SnapshotData.MachineInfo;

/** Machine tier for one Lattice hover. Never changes EMI's registered recipe or ordinary browsing. */
public final class RecipeMachine implements AutoCloseable {
    private static final ThreadLocal<Integer> ACTIVE = new ThreadLocal<>();
    private static final ClassValue<Optional<WidgetAccess>> WIDGETS = new ClassValue<>() {
        @Override protected Optional<WidgetAccess> computeValue(Class<?> type) {
            try {
                var minimum = type.getDeclaredField("minTier");
                var setTier = type.getDeclaredMethod("setTier", int.class);
                var refresh = type.getMethod("setRecipeOC", int.class, boolean.class);
                var recipe = type.getDeclaredField("recipe");
                var inputEnergy = recipe.getType().getMethod("getInputEUt");
                var emptyEnergy = inputEnergy.getReturnType().getMethod("isEmpty");
                minimum.setAccessible(true);
                setTier.setAccessible(true);
                recipe.setAccessible(true);
                return Optional.of(new WidgetAccess(minimum, setTier, refresh, recipe, inputEnergy, emptyEnergy));
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unsupported) {
                return Optional.empty();
            }
        }
    };

    private final Integer previous;
    private boolean closed;

    private RecipeMachine(int tier) {
        previous = ACTIVE.get();
        ACTIVE.set(tier);
    }

    public static RecipeMachine forMachine(MachineInfo machine) {
        return forTier(machine.icon() == null || machine.icon().isEmpty() ? -1 : machineTier(machine.icon().getItem()));
    }

    static RecipeMachine forTier(int tier) { return new RecipeMachine(validTier(tier) ? tier : -1); }

    static int machineTier(Object item) {
        if (item == null) return -1;
        try {
            // GT's MetaMachineItem exposes its definition locally, including for unloaded/distant machines.
            // Use the registry item's definition, never a translated name or the recipe's minimum EU/t.
            Object definition = item.getClass().getMethod("getDefinition").invoke(item);
            if (definition == null) return -1;
            Object tier = definition.getClass().getMethod("getTier").invoke(definition);
            return tier instanceof Integer value && validTier(value) ? value : -1;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unsupported) {
            return -1;
        }
    }

    private static boolean validTier(int tier) {
        // Untiered multiblocks/steam definitions can report zero. Their energy hatch tier is not in the icon.
        return tier >= 1 && tier <= 14;
    }

    /** Called only for a freshly constructed GT recipe widget, after its text and buttons exist. */
    public static void configureWidget(Object widget) {
        Integer tier = ACTIVE.get();
        if (tier == null || !validTier(tier)) return;
        var access = WIDGETS.get(widget.getClass()).orElse(null);
        if (access == null) return;
        try {
            int minimum = access.minimum().getInt(widget);
            if (tier <= minimum) return;
            Object inputEnergy = access.inputEnergy().invoke(access.recipe().get(widget));
            // GT's OC selector is for energy-consuming recipes. Preserve generator/no-energy recipe text.
            if (!Boolean.FALSE.equals(access.emptyEnergy().invoke(inputEnergy))) return;
            access.setTier().invoke(widget, tier);
            // GT actions 0/1/2 increment/decrement/reset; other values refresh the selected tier.
            // Reuse its own overclock preview, including its EU/t, duration and chance labels.
            access.refresh().invoke(widget, -1, false);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unsupported) {
            dev.ae2lattice.Lattice.LOG.debug("Could not select the machine tier in a Lattice recipe hover", unsupported);
        }
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        if (previous == null) ACTIVE.remove();
        else ACTIVE.set(previous);
    }

    private record WidgetAccess(Field minimum, Method setTier, Method refresh, Field recipe, Method inputEnergy, Method emptyEnergy) {}
}

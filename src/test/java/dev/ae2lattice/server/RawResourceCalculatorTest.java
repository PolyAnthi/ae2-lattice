package dev.ae2lattice.server;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import dev.ae2lattice.TestKey;
import org.junit.Test;
import static org.junit.Assert.*;

public class RawResourceCalculatorTest {
    @Test
    public void storedIntermediatesStillExpandThroughNetworkPatterns() {
        var product = new TestKey(); var intermediate = new TestKey(); var raw = new TestKey();
        var root = recipe("root", List.of(stack(intermediate, 2)), stack(product, 1));
        var hidden = recipe("stored intermediate", List.of(stack(raw, 3)), stack(intermediate, 1));
        var lookedUp = new ArrayList<AEKey>();
        var calculator = new RawResourceCalculator(key -> {
            lookedUp.add(key);
            return key == intermediate ? List.of(hidden) : List.of();
        });
        var result = calculator.calculate(product, 200, root);
        assertEquals("", result.error());
        assertEquals(List.of(stack(raw, 1200)), result.raw());
        assertTrue(lookedUp.contains(intermediate));
        assertTrue(lookedUp.contains(raw));
    }

    @Test
    public void batchesRoundUpAndShareIntermediateSurplus() {
        var product = new TestKey(); var a = new TestKey(); var b = new TestKey(); var raw = new TestKey();
        var root = recipe("root", List.of(stack(a, 2), stack(b, 1)), stack(product, 1));
        var first = recipe("first", List.of(stack(raw, 3)), stack(a, 4), stack(b, 1));
        var second = recipe("second", List.of(stack(raw, 20)), stack(b, 1));
        var result = calculate(product, 1, root, Map.of(a, List.of(first), b, List.of(second)));
        assertEquals("", result.error());
        assertEquals(List.of(stack(raw, 3)), result.raw());
        assertEquals(List.of(stack(a, 2)), result.surplus());
    }

    @Test
    public void explicitReturnedToolsAreRequiredOnceAndArePatternChecked() {
        var product = new TestKey(); var tool = new TestKey(); var metal = new TestKey(); var feed = new TestKey();
        var root = recipe("use mold", List.of(stack(tool, 1), stack(feed, 2)), stack(product, 1), stack(tool, 1));
        var mold = recipe("make mold", List.of(stack(metal, 4)), stack(tool, 1));
        var result = calculate(product, 200, root, Map.of(tool, List.of(root, mold)));
        assertEquals("", result.error());
        assertEquals(4, amount(result.raw(), metal));
        assertEquals(400, amount(result.raw(), feed));
        assertEquals(1, amount(result.surplus(), tool));
    }

    @Test
    public void ReturningAToolIsNotMistakenForARecipeThatCanManufactureIt() {
        var product = new TestKey(); var tool = new TestKey();
        var root = recipe("return tool", List.of(stack(tool, 1)), stack(product, 1), stack(tool, 1));
        var result = calculate(product, 30, root, Map.of(tool, List.of(root)));
        assertEquals("", result.error());
        assertEquals(List.of(stack(tool, 1)), result.raw());
    }

    @Test
    public void cyclesNeverBecomeRawTerminalsAndDoNotProducePartialTotals() {
        var a = new TestKey(); var b = new TestKey(); var raw = new TestKey();
        var first = recipe("first", List.of(stack(raw, 2), stack(b, 1)), stack(a, 1));
        var second = recipe("second", List.of(stack(a, 1)), stack(b, 1));
        var result = calculate(a, 10, first, Map.of(a, List.of(first), b, List.of(second)));
        assertFalse(result.error().isEmpty());
        assertTrue(result.raw().isEmpty());
        assertTrue(result.surplus().isEmpty());
    }

    @Test
    public void alternateAcyclicRouteCanResolveLoopWithoutKeepingFailedBranchCosts() {
        var a = new TestKey(); var b = new TestKey(); var c = new TestKey(); var ore = new TestKey(); var wasted = new TestKey();
        var first = recipe("cycle A", List.of(stack(wasted, 100), stack(b, 1)), stack(a, 1));
        var second = recipe("cycle B", List.of(stack(c, 1)), stack(b, 1));
        var third = recipe("cycle C", List.of(stack(b, 1)), stack(c, 1));
        var direct = recipe("ore", List.of(stack(ore, 2)), stack(a, 1));
        var result = calculate(a, 1, null, Map.of(a, List.of(first, direct), b, List.of(second), c, List.of(third)));
        assertEquals("", result.error());
        assertEquals(2, amount(result.raw(), ore));
        assertTrue(result.choices());
        assertEquals(0, amount(result.raw(), wasted));
    }

    @Test
    public void quantitiesStayLongAndOverflowProducesAnExplanation() {
        var product = new TestKey(); var raw = new TestKey();
        var root = recipe("root", List.of(stack(raw, 4)), stack(product, 1));
        var result = calculate(product, 3_000_000_000L, root, Map.of());
        assertEquals(12_000_000_000L, amount(result.raw(), raw));
        result = calculate(product, Long.MAX_VALUE, root, Map.of());
        assertFalse(result.error().isEmpty());
        assertTrue(result.raw().isEmpty());
    }

    @Test
    public void deepNetworksStopWithAnExplanationInsteadOfAStackOverflow() {
        var count = new AtomicInteger();
        var calculator = new RawResourceCalculator(key -> {
            int id = count.incrementAndGet();
            return List.of(recipe(id, List.of(stack(new TestKey(), 1)), stack(key, 1)));
        });
        var result = calculator.calculate(new TestKey(), 1, null);
        assertFalse(result.error().isEmpty());
        assertTrue(count.get() <= 65);
        assertTrue(result.raw().isEmpty());
    }

    @Test
    public void missingPatternIsRawButASubstitutableIngredientIsDisclosed() {
        var product = new TestKey(); var raw = new TestKey();
        var root = new RawResourceCalculator.Recipe("substitution", List.of(stack(raw, 2)), List.of(stack(product, 1)), true);
        var result = calculate(product, 5, root, Map.of());
        assertEquals(List.of(stack(raw, 10)), result.raw());
        assertTrue(result.choices());
    }

    private static RawResourceCalculator.Result calculate(AEKey key, long amount, RawResourceCalculator.Recipe root,
            Map<AEKey, List<RawResourceCalculator.Recipe>> recipes) {
        return new RawResourceCalculator(k -> recipes.getOrDefault(k, List.of())).calculate(key, amount, root);
    }
    private static RawResourceCalculator.Recipe recipe(Object id, List<GenericStack> inputs, GenericStack... outputs) {
        return new RawResourceCalculator.Recipe(id, inputs, List.of(outputs), false);
    }
    private static GenericStack stack(AEKey key, long amount) { return new GenericStack(key, amount); }
    private static long amount(List<GenericStack> stacks, AEKey key) {
        return stacks.stream().filter(stack -> stack.what() == key).mapToLong(GenericStack::amount).sum();
    }
}

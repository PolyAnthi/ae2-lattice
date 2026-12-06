package dev.ae2lattice.client.compat;

import java.util.concurrent.CompletableFuture;

import org.junit.After;
import org.junit.Test;

import static org.junit.Assert.*;

public class RecipeMachineTest {
    @After public void normalBrowsingKeepsItsRecipeTier() {
        var normal = new Widget(1);
        RecipeMachine.configureWidget(normal);
        assertEquals(1, normal.tier);
        assertEquals(0, normal.refreshes);
    }

    @Test public void lvRecipeInHvMachineSelectsHvAndRefreshesItsPreview() {
        try (var ignored = RecipeMachine.forTier(3)) {
            var widget = new Widget(1);
            RecipeMachine.configureWidget(widget);
            assertEquals(3, widget.tier);
            assertEquals(1, widget.refreshes);
            assertEquals(-1, widget.action);
            assertFalse(widget.perfect);
        }
    }

    @Test public void sameRecipeOnDifferentMachinesKeepsSeparateTierSelection() {
        var outerWidget = new Widget(1);
        try (var outer = RecipeMachine.forTier(3)) {
            RecipeMachine.configureWidget(outerWidget);
            try (var inner = RecipeMachine.forTier(2)) {
                var innerWidget = new Widget(1);
                RecipeMachine.configureWidget(innerWidget);
                assertEquals(2, innerWidget.tier);
                assertEquals(3, outerWidget.tier);
            }
            var next = new Widget(1);
            RecipeMachine.configureWidget(next);
            assertEquals(3, next.tier);
        }
    }

    @Test public void unknownTierDoesNotInheritAnotherMachinesHover() {
        try (var outer = RecipeMachine.forTier(3)) {
            for (int tier : new int[] {-1, 0, 15, Integer.MAX_VALUE}) {
                try (var inner = RecipeMachine.forTier(tier)) {
                    var widget = new Widget(1);
                    RecipeMachine.configureWidget(widget);
                    assertEquals(1, widget.tier);
                    assertEquals(0, widget.refreshes);
                }
            }
            var widget = new Widget(1);
            RecipeMachine.configureWidget(widget);
            assertEquals(3, widget.tier);
        }
    }

    @Test public void preserveMinimumTierAndNonConsumingRecipeDetails() {
        try (var ignored = RecipeMachine.forTier(3)) {
            for (var widget : new Widget[] {new Widget(3), new Widget(4), new Widget(1, true)}) {
                RecipeMachine.configureWidget(widget);
                assertEquals(widget.minTier, widget.tier);
                assertEquals(0, widget.refreshes);
            }
        }
    }

    @Test public void tierComesFromTheMachineDefinitionAndUnsupportedItemsStayUnknown() {
        assertEquals(3, RecipeMachine.machineTier(new MachineItem(3)));
        for (Object item : new Object[] {null, new Object(), new MachineItem(0), new MachineItem(15),
                new NoDefinition(), new BrokenDefinition()}) {
            assertEquals(-1, RecipeMachine.machineTier(item));
        }
        try (var ignored = RecipeMachine.forTier(3)) {
            // Optional integrations with a different widget API must fall back without throwing.
            RecipeMachine.configureWidget(new Object());
        }
    }

    @Test public void tierScopeRestoresAfterFailureAndDoesNotLeakAcrossThreads() {
        var failure = new IllegalStateException("render failed");
        try {
            try (var ignored = RecipeMachine.forTier(3)) {
                assertEquals(1, (int) CompletableFuture.supplyAsync(() -> {
                    var otherThread = new Widget(1);
                    RecipeMachine.configureWidget(otherThread);
                    return otherThread.tier;
                }).join());
                throw failure;
            }
        } catch (IllegalStateException caught) { assertSame(failure, caught); }
        normalBrowsingKeepsItsRecipeTier();
    }

    public record MachineItem(int tier) { public Definition getDefinition() { return new Definition(tier); } }
    public record Definition(int value) { public int getTier() { return value; } }
    public static class NoDefinition { public Definition getDefinition() { return null; } }
    public static class BrokenDefinition { public Definition getDefinition() { throw new IllegalStateException("unavailable"); } }
    public record Recipe(boolean empty) { public Energy getInputEUt() { return new Energy(empty); } }
    public record Energy(boolean empty) { public boolean isEmpty() { return empty; } }

    /** Getter/widget API shapes only; actual GT bytecode and injection are checked separately. */
    public static class Widget {
        private final int minTier;
        private final Recipe recipe;
        private int tier;
        int refreshes;
        int action;
        boolean perfect;
        Widget(int minimum) { this(minimum, false); }
        Widget(int minimum, boolean empty) { minTier = minimum; tier = minimum; recipe = new Recipe(empty); }
        private void setTier(int selected) { tier = selected; }
        public void setRecipeOC(int action, boolean perfect) {
            this.action = action;
            this.perfect = perfect;
            refreshes++;
        }
    }
}

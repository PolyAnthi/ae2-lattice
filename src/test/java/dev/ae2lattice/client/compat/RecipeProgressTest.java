package dev.ae2lattice.client.compat;

import java.util.List;
import java.util.concurrent.CompletableFuture;

import dev.ae2lattice.net.SnapshotData.MachineInfo;
import dev.ae2lattice.net.SnapshotData.MachineState;
import dev.ae2lattice.net.SnapshotData.Target;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.resources.ResourceLocation;
import org.junit.After;
import org.junit.Test;

import static org.junit.Assert.*;

public class RecipeProgressTest {
    @After
    public void noRenderOverrideLeaksIntoOtherScreens() { assertFalse(RecipeProgress.active()); }

    @Test
    public void arrowUsesMachineDurationInsteadOfTwoSecondDemoDuration() {
        try (var ignored = RecipeProgress.forMachine(machine(MachineState.WORKING, 200, 800))) {
            assertEquals(0.25, RecipeProgress.displayed(0.9), 0);
            assertEquals(500, RecipeProgress.animationPhase(1900, 2000));
        }
    }

    @Test
    public void stalledOrSuspendedMachineDoesNotAdvanceWithTheDemoClock() {
        for (var state : new MachineState[] { MachineState.WORKING, MachineState.WAITING,
                MachineState.SUSPENDED, MachineState.NO_FUEL, MachineState.OUTPUT_FULL }) {
            try (var ignored = RecipeProgress.forMachine(machine(state, 120, 400))) {
                for (int clock = 0; clock < 2000; clock += 100) {
                    assertEquals(600, RecipeProgress.animationPhase(clock, 2000));
                    assertEquals(0.3, RecipeProgress.displayed(clock / 2000.0), 0);
                }
            }
        }
    }

    @Test
    public void newSnapshotCanAdvanceOrResetProgressWithoutAClientTimer() {
        for (int ticks : new int[] { 150, 151, 300, 0, 5 }) {
            try (var ignored = RecipeProgress.forMachine(machine(MachineState.WORKING, ticks, 400))) {
                assertEquals(ticks / 400.0, RecipeProgress.displayed(0.7), 0);
            }
        }
    }

    @Test
    public void percentageEncodingAndCompletedRecipeDoNotWrapToEmpty() {
        try (var ignored = RecipeProgress.forMachine(machine(MachineState.WORKING, 75, -100))) {
            assertEquals(0.75, RecipeProgress.displayed(0), 0);
        }
        try (var ignored = RecipeProgress.forMachine(machine(MachineState.OUTPUT_FULL, 400, 400))) {
            assertEquals(1, RecipeProgress.displayed(0), 0);
            assertEquals(2000, RecipeProgress.animationPhase(0, 2000));
        }
    }

    @Test
    public void missingOrInvalidProgressCannotPretendToBeCrafting() {
        for (var m : List.of(machine(MachineState.WORKING, 50, 0), machine(MachineState.WORKING, -5, 100),
                machine(MachineState.IDLE, 50, 100), machine(MachineState.UNLOADED, 50, 100))) {
            try (var ignored = RecipeProgress.forMachine(m)) { assertEquals(0, RecipeProgress.displayed(0.9), 0); }
        }
        try (var ignored = RecipeProgress.forMachine(machine(MachineState.WORKING, 101, 100))) {
            assertEquals(1, RecipeProgress.displayed(0), 0);
        }
        try (var ignored = RecipeProgress.forMachine(machine(MachineState.WORKING, 1, Integer.MIN_VALUE))) {
            assertTrue(RecipeProgress.displayed(0) > 0);
            assertTrue(RecipeProgress.displayed(0) < 1);
        }
    }

    @Test
    public void sameRecipeOnDifferentMachinesKeepsSeparateProgressAndRestoresOuterRender() {
        var first = machine(MachineState.WORKING, 10, 100);
        var second = machine(MachineState.WORKING, 80, 100);
        assertEquals(first.recipeId(), second.recipeId());
        try (var a = RecipeProgress.forMachine(first)) {
            assertEquals(0.1, RecipeProgress.displayed(0), 0);
            try (var b = RecipeProgress.forMachine(second)) { assertEquals(0.8, RecipeProgress.displayed(0), 0); }
            assertEquals(0.1, RecipeProgress.displayed(0), 0);
        }
        assertEquals(0.65, RecipeProgress.displayed(0.65), 0);
        assertEquals(127, RecipeProgress.animationPhase(127, 2000));
    }

    @Test
    public void recipeRendererRestoresNormalBrowsingEvenIfAnIntegrationThrows() {
        var failure = new IllegalStateException("Recipe render failed");
        var box = new ClientTooltipComponent() {
            @Override public int getHeight() { return 1; }
            @Override public int getWidth(Font font) { return 1; }
            @Override public void renderImage(Font font, int x, int y, GuiGraphics graphics) {
                assertEquals(0.5, RecipeProgress.displayed(0), 0);
                throw failure;
            }
        };
        try {
            EmiRecipeView.render(box, machine(MachineState.WAITING, 50, 100), null, 0, 0, null);
            fail("Expected render failure");
        } catch (IllegalStateException e) {
            assertSame(failure, e);
        }
        assertEquals(0.7, RecipeProgress.displayed(0.7), 0);
    }

    @Test
    public void renderOverrideIsLocalToTheCallingThread() {
        try (var ignored = RecipeProgress.forMachine(machine(MachineState.WORKING, 50, 100))) {
            assertEquals(0.9, CompletableFuture.supplyAsync(() -> RecipeProgress.displayed(0.9)).join(), 0);
            assertEquals(0.5, RecipeProgress.displayed(0), 0);
        }
    }

    private static MachineInfo machine(MachineState state, int progress, int duration) {
        // No registry/item bootstrap is needed for these existing wire fields.
        return new MachineInfo(null, null, null, null, state, progress, duration, null, Target.THIS_STEP,
                null, List.of(), List.of(), new ResourceLocation("test", "shared_recipe"));
    }
}

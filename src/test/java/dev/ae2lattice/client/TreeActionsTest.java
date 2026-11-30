package dev.ae2lattice.client;

import java.util.List;
import dev.ae2lattice.net.SnapshotData;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import org.junit.Test;
import static org.junit.Assert.*;

public class TreeActionsTest {
    @Test
    public void clipboardRemovesEmbeddedFormattingWithoutChangingQuantitiesOrLines() {
        String copied = "Lattice pattern (per craft)\nInputs:\n  3 Steel Dust\n  2 Black Bronze Dust\n"
                + "  2 \u00a78Void Crystal\n  2 Coke\nOutputs:\n  9 Black Steel Dust\n";
        assertEquals(copied.replace("\u00a78", ""), TreeActions.plainText(copied));
        assertEquals("Void Crystal", TreeActions.plainText("\u00a78\u00a7LVoid\u00a7r Crystal\u00a7R"));
        assertEquals("Dust", TreeActions.plainText("\u00a7x\u00a71\u00a72\u00a7a\u00a7B\u00a7c\u00a7DDust"));
        assertEquals("Dust", TreeActions.plainText("\u00a7#A12b34Dust"));
        assertEquals("  Steel & Coke &6\n", TreeActions.plainText("  Steel & Coke &6\n"));
    }

    @Test
    public void edgePickingIncludesElbowsAndDoesNotSelectAnExtendedLine() {
        int[][] path = {{10, 10}, {30, 10}, {30, 50}, {60, 50}};
        assertEquals(2, TreeActions.distanceToPath(path, 20, 12), 0.0001);
        assertEquals(2, TreeActions.distanceToPath(path, 28, 30), 0.0001);
        assertEquals(Math.sqrt(8), TreeActions.distanceToPath(path, 62, 52), 0.0001);
        assertEquals(15, TreeActions.distanceToPath(path, 75, 50), 0.0001);
        assertEquals(0, TreeActions.distanceToPath(path, 30, 10), 0.0001);
    }
    @Test
    public void distanceNeverComparesCoordinatesAcrossDimensions() {
        var world = new ResourceLocation("minecraft", "overworld");
        var nether = new ResourceLocation("minecraft", "the_nether");
        var machine = new SnapshotData.MachineInfo(new BlockPos(3, 0, 4), world, null, null,
                SnapshotData.MachineState.UNKNOWN, 0, 0, null, SnapshotData.Target.UNKNOWN, null, List.of(), List.of(), null);
        assertTrue(TreeActions.location(machine, world, BlockPos.ZERO).startsWith("5 blocks away"));
        assertFalse(TreeActions.location(machine, nether, BlockPos.ZERO).contains("blocks away"));
        assertTrue(TreeActions.location(machine, nether, BlockPos.ZERO).contains("minecraft:overworld"));
    }
}

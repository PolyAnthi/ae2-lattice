package dev.ae2lattice.client;

import java.util.List;

import appeng.api.stacks.GenericStack;
import dev.ae2lattice.TestKey;
import dev.ae2lattice.net.SnapshotData;
import dev.ae2lattice.net.SnapshotData.PatternInfo;
import dev.ae2lattice.net.SnapshotData.PatternState;
import org.junit.Test;

import static dev.ae2lattice.client.TreeModelLayoutTest.model;
import static dev.ae2lattice.client.TreeModelLayoutTest.recipe;
import static org.junit.Assert.*;

public class TreeOutputsTest {
    @Test
    public void showConsumedByproductOnTheSameCardAndKeepUnusedOutputInThePattern() {
        var chlorine = new TestKey();
        var hydrogen = new TestKey();
        var hydroxide = new TestKey();
        var acid = new TestKey();
        var electrolysis = new PatternInfo(2, List.of(new GenericStack(chlorine, 1000),
                new GenericStack(hydrogen, 1000), new GenericStack(hydroxide, 3)), List.of());
        var model = model(acid, List.of(recipe(1, acid, chlorine, hydrogen), electrolysis));
        var supplier = model.byPattern.get(2);

        assertEquals(2, model.nodes.size());
        assertEquals(List.of(new GenericStack(hydrogen, 1000)), supplier.secondaryOutputs);
        assertSame(electrolysis, model.patterns.get(2));
        assertEquals(3, model.patterns.get(2).outputs().size());
        assertEquals(2, supplier.out.size());
        assertEquals(TreeModel.NODE_H + TreeModel.OUTPUT_ROW_H, supplier.height());
        assertSame(chlorine, supplier.key);
    }

    @Test
    public void twoOutputsToTheSameConsumerHaveSeparatePortsAndLanes() {
        var first = new TestKey();
        var second = new TestKey();
        var finalKey = new TestKey();
        var model = model(finalKey, List.of(recipe(1, finalKey, first, second),
                new PatternInfo(2, List.of(new GenericStack(first, 1), new GenericStack(second, 1)), List.of())));
        var supplier = model.byPattern.get(2);
        int[][] firstPath = TreeActions.edgePath(supplier.out.get(0));
        int[][] secondPath = TreeActions.edgePath(supplier.out.get(1));

        assertNotEquals(firstPath[0][1], secondPath[0][1]);
        assertNotEquals(firstPath[3][1], secondPath[3][1]);
        assertNotEquals(firstPath[1][0], secondPath[1][0]);
        assertTrue(firstPath[0][1] < supplier.y + TreeModel.NODE_H);
        assertTrue(secondPath[0][1] > supplier.y + TreeModel.NODE_H);
        assertTrue(secondPath[0][1] < supplier.y + supplier.height());
    }

    @Test
    public void interleavedDuplicateInputsMergeByIngredientNotJustByProducer() {
        var first = new TestKey();
        var second = new TestKey();
        var output = new TestKey();
        var model = model(output, List.of(
                new PatternInfo(1, List.of(new GenericStack(output, 1)), List.of(
                        new GenericStack(first, 2), new GenericStack(second, 7), new GenericStack(first, 3))),
                new PatternInfo(2, List.of(new GenericStack(first, 1), new GenericStack(second, 1)), List.of())));
        assertEquals(2, model.edges.size());
        assertEquals(5, model.root.in.stream().filter(e -> e.key.equals(first)).findFirst().orElseThrow().perRun);
        assertEquals(7, model.root.in.stream().filter(e -> e.key.equals(second)).findFirst().orElseThrow().perRun);
    }

    @Test
    public void unrelatedOutputsDoNotGrowCardsAndRequestedByproductIsAlwaysVisible() {
        var main = new TestKey();
        var extra = new TestKey();
        var pattern = new PatternInfo(1, List.of(new GenericStack(main, 1), new GenericStack(extra, 2)), List.of());
        var mainJob = model(main, List.of(pattern));
        assertTrue(mainJob.root.secondaryOutputs.isEmpty());
        assertEquals(TreeModel.NODE_H, mainJob.root.height());
        var extraJob = model(extra, List.of(pattern));
        assertEquals(List.of(new GenericStack(extra, 2)), extraJob.root.secondaryOutputs);
    }

    @Test
    public void primaryProducerTakesPrecedenceOverAnotherPatternsByproduct() {
        var output = new TestKey();
        var main = new TestKey();
        var extra = new TestKey();
        var model = model(output, List.of(recipe(1, output, extra),
                new PatternInfo(2, List.of(new GenericStack(main, 1), new GenericStack(extra, 1)), List.of()),
                recipe(3, extra)));
        assertTrue(model.byPattern.get(2).secondaryOutputs.isEmpty());
        assertSame(model.byPattern.get(3), model.root.in.get(0).from);
    }

    @Test
    public void tallerCardsHaveRoomForMachineChipsAndFitAndHitTestingIncludeEveryOutput() {
        var output = new TestKey();
        var main = new TestKey();
        var extra = new TestKey();
        var neighbour = new TestKey();
        var model = model(output, List.of(recipe(1, output, main, extra, neighbour),
                new PatternInfo(2, List.of(new GenericStack(main, 1), new GenericStack(extra, 1)), List.of()),
                recipe(3, neighbour)));
        var tall = model.byPattern.get(2);
        var next = model.byPattern.get(3);
        assertTrue(tall.y + tall.height() + TreeModel.CHIP_H < next.y);
        assertSame(tall, model.nodeAt(tall.x + 10, tall.y + tall.height() - 1));
        assertNull(model.nodeAt(tall.x + 10, tall.y + tall.height() + 1));
        assertSame(main, tall.outputAt(10));
        assertSame(extra, tall.outputAt(TreeModel.NODE_H + 5));
        model.focus(tall);
        var camera = new TreeCamera();
        assertTrue(camera.fit(model, 200, 80));
        assertTrue((tall.y - camera.y) * camera.zoom >= 0);
        assertTrue((tall.y + tall.height() + TreeModel.CHIP_H - camera.y) * camera.zoom <= 80);
    }

    @Test
    public void outputRowsKeepRecipeCountsAndSurviveSnapshotRefreshes() {
        var main = new TestKey();
        var extra = new TestKey();
        var output = new TestKey();
        var patterns = List.of(recipe(1, output, main, extra),
                new PatternInfo(2, List.of(new GenericStack(main, 2), new GenericStack(extra, 9)), List.of()));
        var model = model(output, patterns);
        var supplier = model.byPattern.get(2);
        model.focus(supplier);
        var data = new SnapshotData();
        data.hasJob = true;
        data.jobUid = model.jobUid;
        data.finalOutput = model.last.finalOutput;
        data.states.add(new PatternState(2, 3, 4, 0, List.of(), null));
        model.apply(data, 1);
        assertSame(supplier, model.focusedNode());
        assertEquals(6, model.pendingOutput(supplier));
        assertEquals(4, model.inMachines(supplier));
        assertEquals(List.of(new GenericStack(extra, 9)), supplier.secondaryOutputs);
        data.structure = patterns;
        model.apply(data, 2);
        assertEquals(2, model.focusedNode().patternId);
        assertEquals(supplier.secondaryOutputs, model.focusedNode().secondaryOutputs);
        assertEquals(4, model.inMachines(model.focusedNode()));
    }
}

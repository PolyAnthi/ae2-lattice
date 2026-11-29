package dev.ae2lattice.client;

import java.util.ArrayList;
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

public class TreeFocusTest {
    @Test
    public void focusShowsTheSelectedStepAndAllAncestorsButNoOtherConsumers() {
        var model = branchingModel();
        var selected = model.byPattern.get(2);
        var originalNodes = List.copyOf(model.nodes);
        var originalEdges = List.copyOf(model.edges);
        assertTrue(model.focus(selected));

        assertSame(selected, model.focusedNode());
        assertEquals(4, model.nodes.stream().filter(model::visible).count());
        assertEquals(3, model.edges.stream().filter(model::visible).count());
        assertTrue(model.visible(model.byPattern.get(3)));
        assertFalse(model.visible(model.root));
        assertFalse(model.visible(model.byPattern.get(4)));
        for (var node : model.nodes) {
            assertSame(model.visible(node) ? node : null, model.nodeAt(node.x + 10, node.y + 10));
        }

        assertTrue(model.focus(null));
        assertNull(model.focusedNode());
        assertEquals(originalNodes, model.nodes);
        assertEquals(originalEdges, model.edges);
        assertTrue(model.nodes.stream().allMatch(model::visible));
        assertTrue(model.edges.stream().allMatch(model::visible));
    }

    @Test
    public void selectingAnotherStepReplacesTheBranchAndRawMaterialsCanBeSelected() {
        var model = branchingModel();
        model.focus(model.byPattern.get(2));
        var upstream = model.byPattern.get(3);
        model.focus(upstream);
        assertEquals(2, model.nodes.stream().filter(model::visible).count());
        assertFalse(model.visible(model.byPattern.get(2)));
        var leaf = upstream.in.get(0).from;
        model.focus(leaf);
        assertSame(leaf, model.focusedNode());
        assertEquals(1, model.nodes.stream().filter(model::visible).count());
        assertEquals(0, model.edges.stream().filter(model::visible).count());
    }

    @Test
    public void progressSnapshotsAndStructureRefreshesPreserveFocusAndCounts() {
        var model = branchingModel();
        model.focus(model.byPattern.get(2));
        var delta = snapshot(model);
        delta.states.add(new PatternState(2, 7, 3, 0, List.of(), null));
        model.apply(delta, 1);
        assertEquals(2, model.focusedNode().patternId);
        assertEquals(7, model.pendingOutput(model.focusedNode()));
        assertEquals(3, model.inMachines(model.focusedNode()));

        var oldNode = model.focusedNode();
        var addedInput = new TestKey();
        var refreshed = snapshot(model);
        refreshed.structure = new ArrayList<>(model.patterns.values());
        var pattern = model.patterns.get(2);
        var inputs = new ArrayList<>(pattern.inputs());
        inputs.add(new GenericStack(addedInput, 1));
        refreshed.structure.set(1, new PatternInfo(2, pattern.outputs(), inputs));
        refreshed.states.addAll(delta.states);
        model.apply(refreshed, 2);

        assertNotSame(oldNode, model.focusedNode());
        assertSame(model.byPattern.get(2), model.focusedNode());
        assertEquals(5, model.nodes.stream().filter(model::visible).count());
        assertTrue(model.visible(model.nodes.stream().filter(n -> n.key == addedInput).findFirst().orElseThrow()));
        assertEquals(7, model.pendingOutput(model.focusedNode()));
    }

    @Test
    public void missingStepNewJobAndClearedCpuRestoreTheFullGraph() {
        var model = branchingModel();
        model.focus(model.byPattern.get(2));
        var removed = snapshot(model);
        removed.structure = model.patterns.values().stream().filter(p -> p.id() != 2).toList();
        model.apply(removed, 1);
        assertNull(model.focusedNode());
        assertTrue(model.nodes.stream().allMatch(model::visible));

        model.focus(model.byPattern.get(3));
        var newJob = snapshot(model);
        newJob.jobUid++;
        newJob.structure = List.copyOf(model.patterns.values());
        model.apply(newJob, 2);
        assertNull(model.focusedNode());
        assertTrue(model.nodes.stream().allMatch(model::visible));

        model.focus(model.byPattern.get(3));
        model.clear();
        assertNull(model.focusedNode());
        assertTrue(model.nodes.isEmpty());
    }

    @Test
    public void rawMaterialFocusSurvivesStructureRefresh() {
        var model = branchingModel();
        var leaf = model.byPattern.get(3).in.get(0).from;
        model.focus(leaf);
        var refreshed = snapshot(model);
        refreshed.structure = List.copyOf(model.patterns.values());
        model.apply(refreshed, 1);
        assertTrue(model.focusedNode().isLeaf());
        assertSame(leaf.key, model.focusedNode().key);
        assertNotSame(leaf, model.focusedNode());
        assertEquals(1, model.nodes.stream().filter(model::visible).count());
    }

    @Test
    public void cyclesTerminateAndIncludeEveryUpstreamIngredient() {
        var output = new TestKey();
        var first = new TestKey();
        var second = new TestKey();
        var input = new TestKey();
        var model = model(output, List.of(recipe(1, output, first), recipe(2, first, second), recipe(3, second, first, input)));
        model.focus(model.byPattern.get(2));
        assertEquals(3, model.nodes.stream().filter(model::visible).count());
        assertEquals(3, model.edges.stream().filter(model::visible).count());
        assertFalse(model.visible(model.root));
    }

    @Test
    public void recipesWithTheSameOutputHaveSeparateFocus() {
        var output = new TestKey();
        var shared = new TestKey();
        var firstInput = new TestKey();
        var secondInput = new TestKey();
        var model = model(output, List.of(recipe(1, output, shared), recipe(2, shared, firstInput), recipe(3, shared, secondInput)));
        model.focus(model.byPattern.get(3));
        assertEquals(2, model.nodes.stream().filter(model::visible).count());
        assertFalse(model.visible(model.byPattern.get(2)));
        assertTrue(model.visible(model.nodes.stream().filter(n -> n.key == secondInput).findFirst().orElseThrow()));
    }

    static TreeModel branchingModel() {
        var output = new TestKey();
        var left = new TestKey();
        var right = new TestKey();
        var middle = new TestKey();
        var common = new TestKey();
        return model(output, List.of(recipe(1, output, left, right), recipe(2, left, middle, common),
                recipe(3, middle, new TestKey()), recipe(4, right, common, new TestKey())));
    }

    private static SnapshotData snapshot(TreeModel model) {
        var data = new SnapshotData();
        data.hasJob = true;
        data.jobUid = model.jobUid;
        data.finalOutput = model.last.finalOutput;
        return data;
    }
}

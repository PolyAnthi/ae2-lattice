package dev.ae2lattice.client;

import java.util.ArrayList;
import java.util.List;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import dev.ae2lattice.TestKey;
import dev.ae2lattice.net.SnapshotData;
import dev.ae2lattice.net.SnapshotData.PatternInfo;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class TreeModelLayoutTest {
    @Test
    public void recycledInputsDoNotLeaveAnEmptyGapBetweenTheIngredientsAndOutput() {
        var output = new TestKey();
        var reagent = new TestKey();
        var recycled = new TestKey();
        var ingredients = new ArrayList<GenericStack>();
        ingredients.add(new GenericStack(reagent, 1));
        for (int i = 0; i < 36; i++) ingredients.add(new GenericStack(new TestKey(), 1));
        var model = model(output, List.of(
                new PatternInfo(1, List.of(new GenericStack(output, 1)), ingredients),
                recipe(2, reagent, recycled), recipe(3, recycled, reagent)));

        assertEquals(39, model.nodes.size());
        assertEquals(39, model.edges.size());
        assertEquals(0, model.root.rank);
        assertEquals(1, model.byPattern.get(2).rank);
        assertEquals(1, model.byPattern.get(3).rank);
        assertEquals(TreeModel.COL_W + TreeModel.NODE_W, model.maxX - model.minX, 0.01f);
    }

    @Test
    public void sharedIngredientsRemainBeforeAllTheirConsumers() {
        var output = new TestKey();
        var intermediate = new TestKey();
        var ingredient = new TestKey();
        var model = model(output, List.of(
                recipe(1, output, intermediate, ingredient), recipe(2, intermediate, ingredient)));

        assertEquals(0, model.root.rank);
        assertEquals(1, model.byPattern.get(2).rank);
        assertEquals(2, model.nodes.stream().filter(TreeModel.Node::isLeaf).findFirst().orElseThrow().rank);
        for (var edge : model.edges) assertTrue(edge.from.x < edge.to.x);
    }

    @Test
    public void disconnectedCyclesAndLegacyOutputsStayVisible() {
        var output = new TestKey();
        var first = new TestKey();
        var second = new TestKey();
        var ingredient = new TestKey();
        var model = model(output, List.of(recipe(1, first, second, ingredient), recipe(2, second, first)));

        assertEquals(4, model.nodes.size());
        assertTrue(model.root.isLeaf());
        assertEquals(0, model.root.rank);
        assertEquals(1, model.byPattern.get(1).rank);
        assertEquals(1, model.byPattern.get(2).rank);
        assertEquals(2, model.nodes.stream().filter(n -> n.key == ingredient).findFirst().orElseThrow().rank);
    }

    @Test
    public void largeCycleDoesNotInflateRanksOrRequireRecursiveTraversal() {
        var keys = new TestKey[5_000];
        for (int i = 0; i < keys.length; i++) keys[i] = new TestKey();
        var recipes = new ArrayList<PatternInfo>();
        for (int i = 0; i < keys.length; i++) recipes.add(recipe(i, keys[i], keys[(i + 1) % keys.length]));
        var model = model(keys[0], recipes);

        assertEquals(keys.length, model.nodes.size());
        assertEquals(keys.length, model.edges.size());
        for (var node : model.nodes) assertEquals(0, node.rank);
        assertEquals(TreeModel.NODE_W, model.maxX - model.minX, 0.01f);
    }

    @Test
    public void multipleInputsFromOneProducerDoNotBlockRanking() {
        var output = new TestKey();
        var ingredient = new TestKey();
        var byproduct = new TestKey();
        var model = model(output, List.of(recipe(1, output, ingredient, byproduct),
                new PatternInfo(2, List.of(new GenericStack(ingredient, 1), new GenericStack(byproduct, 1)), List.of())));

        assertEquals(2, model.edges.size());
        assertEquals(0, model.root.rank);
        assertEquals(1, model.byPattern.get(2).rank);
    }

    static PatternInfo recipe(int id, AEKey output, AEKey... inputs) {
        var stacks = new ArrayList<GenericStack>();
        for (var input : inputs) stacks.add(new GenericStack(input, 1));
        return new PatternInfo(id, List.of(new GenericStack(output, 1)), stacks);
    }

    static TreeModel model(AEKey output, List<PatternInfo> recipes) {
        var data = new SnapshotData();
        data.hasJob = true;
        data.jobUid = 1;
        data.finalOutput = new GenericStack(output, 200);
        data.structure = recipes;
        var model = new TreeModel();
        model.apply(data, 0);
        return model;
    }
}

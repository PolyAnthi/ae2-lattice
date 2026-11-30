package dev.ae2lattice.client;

import java.util.List;

import appeng.api.stacks.GenericStack;
import dev.ae2lattice.TestKey;
import dev.ae2lattice.net.SnapshotData.PatternInfo;
import org.junit.Test;

import static dev.ae2lattice.client.TreeModelLayoutTest.model;
import static dev.ae2lattice.client.TreeModelLayoutTest.recipe;
import static org.junit.Assert.*;

public class TreeRenderViewTest {
    @Test
    public void tallByproductCardAndItsMachineChipRemainVisibleBelowThePrimaryRow() {
        var model = byproductModel();
        var supplier = model.byPattern.get(2);
        supplier.x = supplier.y = 0;
        var camera = new TreeCamera();
        camera.y = 85;
        assertTrue(TreeRenderView.of(camera, 200, 10, 1, true).nodeVisible(model, supplier));
        camera.y = supplier.height() + 10;
        assertTrue("The machine chip can be visible with all output rows off-screen",
                TreeRenderView.of(camera, 200, 10, 1, true).nodeVisible(model, supplier));
        camera.y = supplier.height() + TreeModel.CHIP_H + 20;
        assertFalse(TreeRenderView.of(camera, 200, 10, 1, true).nodeVisible(model, supplier));
    }

    @Test
    public void byproductConnectionRemainsVisibleBelowBothPrimaryRows() {
        var model = byproductModel();
        var supplier = model.byPattern.get(2);
        supplier.x = supplier.y = 0;
        model.root.x = 300;
        model.root.y = 0;
        var edge = supplier.out.stream().filter(e -> supplier.outputTop(e.key) == 78).findFirst().orElseThrow();
        var camera = new TreeCamera();
        camera.x = 150;
        camera.y = 85;
        var view = TreeRenderView.of(camera, 60, 10, 1, true);
        assertFalse(view.nodeVisible(model, supplier));
        assertFalse(view.nodeVisible(model, model.root));
        assertTrue(view.pathVisible(TreeActions.edgePath(edge)));
    }

    @Test
    public void connectionCrossingViewportSurvivesEvenWhenItsEndpointsAreOffScreen() {
        var view = TreeRenderView.of(new TreeCamera(), 100, 100, 1, true);
        int[][] path = {{-200, -100}, {50, -100}, {50, 200}, {300, 200}};
        assertTrue(view.pathVisible(path));
        assertEquals(0, TreeActions.distanceToPath(path, 50, 50), 0);
        assertFalse(view.pathVisible(new int[][] {{-200, -100}, {-50, -100}, {-50, 200}, {-20, 200}}));
    }

    @Test
    public void routedDetourCanBeVisibleWithBothEndpointsAboveViewport() {
        var view = TreeRenderView.of(new TreeCamera(), 100, 100, 1, true);
        assertTrue(view.pathVisible(new int[][] {{-100, -100}, {-100, 50}, {200, 50}, {200, -100}}));
    }

    @Test
    public void focusStillHidesUnrelatedCardsInsideTheViewport() {
        var output = new TestKey();
        var first = new TestKey();
        var second = new TestKey();
        var model = model(output, List.of(recipe(1, output, first, second), recipe(2, first), recipe(3, second)));
        for (var node : model.nodes) node.x = node.y = 0;
        var view = TreeRenderView.of(new TreeCamera(), 500, 300, 1, true);
        model.focus(model.byPattern.get(2));
        assertTrue(view.nodeVisible(model, model.byPattern.get(2)));
        assertFalse(view.nodeVisible(model, model.byPattern.get(3)));
        model.focus(null);
        assertTrue(view.nodeVisible(model, model.byPattern.get(3)));
    }

    @Test
    public void fitIncludesTallCardsAndBordersAtSmallZoom() {
        var model = byproductModel();
        var camera = new TreeCamera();
        assertTrue(camera.fit(model, 90, 40));
        var view = TreeRenderView.of(camera, 90, 40, 2, true);
        for (var node : model.nodes) assertTrue(view.nodeVisible(model, node));
        for (var edge : model.edges) assertTrue(view.pathVisible(TreeActions.edgePath(edge)));
    }

    @Test
    public void textCutoffUsesPhysicalPixelsAndRestoresDetailsAsYouZoomIn() {
        var camera = new TreeCamera();
        camera.zoom = 0.25f;
        assertFalse(TreeRenderView.of(camera, 100, 100, 1, true).readable(1));
        assertTrue(TreeRenderView.of(camera, 100, 100, 2, true).readable(1));
        assertFalse(TreeRenderView.of(camera, 100, 100, 2, true).readable(0.62f));
        assertTrue(TreeRenderView.of(camera, 100, 100, 4, true).readable(0.62f));
        camera.zoom = 1;
        assertTrue(TreeRenderView.of(camera, 100, 100, 1, true).readable(0.55f));
    }

    @Test
    public void disablingSimplificationRestoresTinyLabelsAndDotsWithoutDisablingCulling() {
        var camera = new TreeCamera();
        camera.zoom = 0.1f;
        var simplified = TreeRenderView.of(camera, 100, 100, 1, true);
        var full = TreeRenderView.of(camera, 100, 100, 1, false);
        assertFalse(simplified.readable(0.55f));
        assertEquals(0, simplified.dotStep());
        assertTrue(full.readable(0.55f));
        assertEquals(6, full.dotStep());
        assertFalse(full.intersects(-200, -200, -100, -100));
    }

    private static TreeModel byproductModel() {
        var main = new TestKey();
        var first = new TestKey();
        var second = new TestKey();
        var third = new TestKey();
        var output = new TestKey();
        return model(output, List.of(recipe(1, output, main, first, second, third),
                new PatternInfo(2, List.of(new GenericStack(main, 1), new GenericStack(first, 1),
                        new GenericStack(second, 1), new GenericStack(third, 1)), List.of())));
    }
}

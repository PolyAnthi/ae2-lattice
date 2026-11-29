package dev.ae2lattice.client;

import java.util.ArrayList;
import java.util.List;

import appeng.api.stacks.GenericStack;
import dev.ae2lattice.TestKey;
import dev.ae2lattice.net.SnapshotData.PatternInfo;
import org.junit.Test;

import static dev.ae2lattice.client.TreeModelLayoutTest.model;
import static dev.ae2lattice.client.TreeModelLayoutTest.recipe;
import static org.junit.Assert.*;

public class TreeCameraTest {
    @Test
    public void fitIncludesEveryCardInAWideTreeBelowTheOldZoomLimit() {
        var model = longChain();
        var camera = new TreeCamera();

        assertTrue(camera.fit(model, 830, 440));
        assertTrue(camera.zoom < 0.3f);
        assertEveryCardVisible(model, camera, 830, 440);
    }

    @Test
    public void fitIncludesEveryCardInATallTreeIncludingMachineChips() {
        var output = new TestKey();
        var inputs = new ArrayList<GenericStack>();
        for (int i = 0; i < 150; i++) inputs.add(new GenericStack(new TestKey(), 1));
        var model = model(output, List.of(new PatternInfo(1, List.of(new GenericStack(output, 1)), inputs)));
        var camera = new TreeCamera();

        assertTrue(camera.fit(model, 830, 440));
        assertTrue(camera.zoom < 0.3f);
        assertEveryCardVisible(model, camera, 830, 440);
    }

    @Test
    public void scrollAfterFitIsGradualAndKeepsTheCursorOnTheSameWorldPosition() {
        var camera = new TreeCamera();
        camera.fit(longChain(), 830, 440);
        float fitZoom = camera.zoom;
        double cursorX = 300, cursorY = 100;
        double worldX = cursorX / camera.zoom + camera.x, worldY = cursorY / camera.zoom + camera.y;

        camera.zoomAt(cursorX, cursorY, 1.12);
        assertEquals(fitZoom * 1.12, camera.zoom, 0.00001);
        assertEquals(worldX, cursorX / camera.zoom + camera.x, 0.001);
        assertEquals(worldY, cursorY / camera.zoom + camera.y, 0.001);

        camera.zoomAt(cursorX, cursorY, 1 / 1.12);
        camera.zoomAt(cursorX, cursorY, 1 / 1.12);
        assertEquals(fitZoom, camera.zoom, 0.00001);
    }

    @Test
    public void fittingASmallJobRestoresNormalZoomLimits() {
        var camera = new TreeCamera();
        camera.fit(longChain(), 830, 440);
        var output = new TestKey();
        var small = model(output, List.of(recipe(1, output)));

        camera.fit(small, 830, 440);
        assertEquals(1.5f, camera.zoom, 0.00001);
        assertEveryCardVisible(small, camera, 830, 440);
        camera.zoomAt(300, 200, 0.0001);
        assertEquals(0.3f, camera.zoom, 0.00001);
        camera.zoomAt(300, 200, 100);
        assertEquals(3f, camera.zoom, 0.00001);
    }

    @Test
    public void fitFramesOnlyTheFocusedBranchAndCanRestoreTheWholeTree() {
        var model = longChain();
        var camera = new TreeCamera();
        camera.fit(model, 830, 440);
        float fullZoom = camera.zoom;
        model.focus(model.byPattern.get(61));
        assertTrue(camera.fit(model, 830, 440));
        assertTrue(camera.zoom > fullZoom);
        assertEveryCardVisible(model, camera, 830, 440);
        model.focus(null);
        camera.fit(model, 830, 440);
        assertEquals(fullZoom, camera.zoom, 0.00001);
        assertEveryCardVisible(model, camera, 830, 440);
    }

    @Test
    public void unavailableViewportOrGraphDoesNotCorruptCamera() {
        var camera = new TreeCamera();
        assertFalse(camera.fit(longChain(), 0, 440));
        assertFalse(camera.fit(longChain(), 830, -1));
        assertFalse(camera.fit(new TreeModel(), 830, 440));
        assertEquals(1f, camera.zoom, 0);
        assertEquals(0f, camera.x, 0);
        assertEquals(0f, camera.y, 0);
    }

    private static TreeModel longChain() {
        var keys = new TestKey[64];
        for (int i = 0; i < keys.length; i++) keys[i] = new TestKey();
        var recipes = new ArrayList<PatternInfo>();
        for (int i = 0; i < keys.length - 1; i++) recipes.add(recipe(i, keys[i], keys[i + 1]));
        return model(keys[0], recipes);
    }

    private static void assertEveryCardVisible(TreeModel model, TreeCamera camera, float width, float height) {
        for (var node : model.nodes) {
            if (!model.visible(node)) continue;
            assertTrue((node.x - 2 - camera.x) * camera.zoom >= -0.001);
            assertTrue((node.y - 2 - camera.y) * camera.zoom >= -0.001);
            assertTrue((node.x + TreeModel.NODE_W + 2 - camera.x) * camera.zoom <= width + 0.001);
            assertTrue((node.y + TreeModel.NODE_H + TreeModel.CHIP_H + 2 - camera.y) * camera.zoom <= height + 0.001);
        }
    }
}

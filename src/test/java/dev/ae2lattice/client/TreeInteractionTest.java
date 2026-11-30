package dev.ae2lattice.client;

import org.junit.Test;

import static org.junit.Assert.*;

public class TreeInteractionTest {
    @Test
    public void clickingCardsChangesFocusAndClickingBackgroundRestoresAll() {
        var model = TreeFocusTest.branchingModel();
        var camera = new TreeCamera();
        var input = new TreeInteraction();
        camera.fit(model, 830, 440);
        for (int id : new int[] { 2, 3 }) {
            var node = model.byPattern.get(id);
            double x = (node.x + 10 - camera.x) * camera.zoom;
            double y = (node.y + 10 - camera.y) * camera.zoom;
            input.press(model, camera, 0, x, y);
            assertTrue(input.release(model, camera, 0, x, y, true));
            assertSame(node, model.focusedNode());
        }
        // This location still exists in the complete graph, but its card is hidden now.
        var hidden = model.root;
        double x = (hidden.x + 10 - camera.x) * camera.zoom;
        double y = (hidden.y + 10 - camera.y) * camera.zoom;
        input.press(model, camera, 0, x, y);
        assertTrue(input.release(model, camera, 0, x, y, true));
        assertNull(model.focusedNode());
    }

    @Test
    public void draggingPansWithoutChangingFocusEvenWhenReturningToTheStart() {
        var model = TreeFocusTest.branchingModel();
        var camera = new TreeCamera();
        var input = new TreeInteraction();
        var selected = model.byPattern.get(2);
        model.focus(selected);
        camera.zoom = 2;
        input.press(model, camera, 0, 10, 10);
        input.drag(camera, 30, 20);
        assertEquals(-10, camera.x, 0.001);
        assertEquals(-5, camera.y, 0.001);
        input.drag(camera, 10, 10);
        assertFalse(input.release(model, camera, 0, 10, 10, true));
        assertSame(selected, model.focusedNode());
    }

    @Test
    public void tinyPointerMovementDoesNotTurnAClickIntoADrag() {
        var model = TreeFocusTest.branchingModel();
        var camera = new TreeCamera();
        var input = new TreeInteraction();
        var node = model.byPattern.get(2);
        double x = node.x + 10, y = node.y + 10;
        input.press(model, camera, 0, x, y);
        input.drag(camera, x + 1, y + 1);
        assertTrue(input.release(model, camera, 0, x + 1, y + 1, true));
        assertSame(node, model.focusedNode());
        assertEquals(0, camera.x, 0);
        assertEquals(0, camera.y, 0);
    }

    @Test
    public void rightClickOutsideReleaseAndCancelledActionsDoNotClearFocus() {
        var model = TreeFocusTest.branchingModel();
        var camera = new TreeCamera();
        var input = new TreeInteraction();
        var node = model.byPattern.get(2);
        model.focus(node);
        input.press(model, camera, 1, -20, -20);
        assertFalse(input.release(model, camera, 1, -20, -20, true));
        input.press(model, camera, 0, -20, -20);
        assertFalse(input.release(model, camera, 0, -20, -20, false));
        input.press(model, camera, 0, -20, -20);
        input.cancel();
        assertFalse(input.release(model, camera, 0, -20, -20, true));
        assertSame(node, model.focusedNode());
    }
}

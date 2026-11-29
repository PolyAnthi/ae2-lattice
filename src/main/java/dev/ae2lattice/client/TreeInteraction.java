package dev.ae2lattice.client;

/** Separates a card/background click from a drag without depending on Minecraft's screen lifecycle. */
final class TreeInteraction {
    private int button = -1;
    private boolean moved;
    private long jobUid;
    private TreeModel.Node pressedNode;
    private double startX, startY, lastX, lastY;

    void press(TreeModel model, TreeCamera camera, int button, double x, double y) {
        this.button = button;
        moved = false;
        jobUid = model.jobUid;
        pressedNode = model.nodeAt(x / camera.zoom + camera.x, y / camera.zoom + camera.y);
        startX = lastX = x;
        startY = lastY = y;
    }

    void drag(TreeCamera camera, double x, double y) {
        if (button < 0 || (!moved && nearStart(x, y))) return;
        moved = true;
        camera.x -= (float) ((x - lastX) / camera.zoom);
        camera.y -= (float) ((y - lastY) / camera.zoom);
        lastX = x;
        lastY = y;
    }

    boolean release(TreeModel model, TreeCamera camera, int button, double x, double y, boolean inside) {
        if (this.button != button) return false;
        boolean click = button == 0 && !moved && nearStart(x, y) && inside && jobUid == model.jobUid;
        var pressed = pressedNode;
        cancel();
        if (!click) return false;
        var released = model.nodeAt(x / camera.zoom + camera.x, y / camera.zoom + camera.y);
        return released == pressed && model.focus(released);
    }

    void cancel() {
        button = -1;
        pressedNode = null;
    }

    private boolean nearStart(double x, double y) {
        return (x - startX) * (x - startX) + (y - startY) * (y - startY) <= 9;
    }
}

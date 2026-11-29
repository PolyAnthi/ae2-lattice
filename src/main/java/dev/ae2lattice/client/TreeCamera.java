package dev.ae2lattice.client;

/** Camera math kept independent of rendering so Fit can be checked against the visible graph bounds. */
final class TreeCamera {
    float x, y, zoom = 1f;
    private float minZoom = 0.3f;

    boolean fit(TreeModel model, float width, float height) {
        if (width <= 0 || height <= 0 || model.nodes.isEmpty()) return false;
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        for (var node : model.nodes) {
            if (!model.visible(node)) continue;
            minX = Math.min(minX, node.x);
            minY = Math.min(minY, node.y);
            maxX = Math.max(maxX, node.x + TreeModel.NODE_W);
            maxY = Math.max(maxY, node.y + TreeModel.NODE_H + TreeModel.CHIP_H);
        }
        float graphWidth = maxX - minX + 40;
        float graphHeight = maxY - minY + 40;
        // A fixed lower zoom bound can crop every card out of a large graph, leaving just its edges.
        zoom = Math.min(1.5f, Math.min(width / graphWidth, height / graphHeight));
        minZoom = Math.min(0.3f, zoom);
        x = minX - 20 - (width / zoom - graphWidth) / 2;
        y = minY - 20 - (height / zoom - graphHeight) / 2;
        return true;
    }

    void zoomAt(double cursorX, double cursorY, double factor) {
        float next = (float) Math.max(minZoom, Math.min(3f, zoom * factor));
        double worldX = cursorX / zoom + x, worldY = cursorY / zoom + y;
        zoom = next;
        x = (float) (worldX - cursorX / zoom);
        y = (float) (worldY - cursorY / zoom);
    }
}

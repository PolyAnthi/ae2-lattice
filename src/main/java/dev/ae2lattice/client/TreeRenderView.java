package dev.ae2lattice.client;

/** Per-frame viewport and detail policy; bounds are in graph units, text thresholds in screen pixels. */
record TreeRenderView(double minX, double minY, double maxX, double maxY,
        double pixelsPerUnit, float zoom, boolean simplify) {
    static TreeRenderView of(TreeCamera camera, int width, int height, double guiScale, boolean simplify) {
        // Include focus borders, the small stalled-card shake and labels just above connection lines.
        return new TreeRenderView(camera.x - 8, camera.y - 8,
                camera.x + width / (double) camera.zoom + 8,
                camera.y + height / (double) camera.zoom + 8,
                camera.zoom * guiScale, camera.zoom, simplify);
    }

    boolean nodeVisible(TreeModel model, TreeModel.Node node) {
        return model.visible(node) && intersects(node.x, node.y, node.x + TreeModel.NODE_W,
                node.y + node.height() + 1 + TreeModel.CHIP_H);
    }

    boolean pathVisible(int[][] path) {
        int left = Integer.MAX_VALUE, top = Integer.MAX_VALUE;
        int right = Integer.MIN_VALUE, bottom = Integer.MIN_VALUE;
        for (var point : path) {
            left = Math.min(left, point[0]);
            top = Math.min(top, point[1]);
            right = Math.max(right, point[0]);
            bottom = Math.max(bottom, point[1]);
        }
        return intersects(left, top, right, bottom);
    }

    boolean intersects(double left, double top, double right, double bottom) {
        return right >= minX && left <= maxX && bottom >= minY && top <= maxY;
    }

    boolean readable(float textScale) {
        return !simplify || pixelsPerUnit * textScale * 8 >= 3;
    }

    int dotStep() {
        int step = Math.max(6, Math.round(20 * zoom));
        return simplify && step < 9 ? 0 : step;
    }
}

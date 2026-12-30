package dev.ae2lattice.client;

import org.joml.Matrix4f;
import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/** A vertical beam and a pinpoint at the actual highlight's position on screen. */
final class HighlightBeacon {
    static boolean shouldShow(BlockPos player, BlockPos target, int threshold) {
        return threshold > 0 && player.distSqr(target) > (double) threshold * threshold;
    }

    static void draw(VertexConsumer vertices, Matrix4f view, Vec3 offset, int rgb, float pulse) {
        // Project along the exact sight line onto a 16-block radius. This keeps the marker inside
        // the far clip plane and the same apparent size even thousands of blocks from the target.
        double distance = offset.length();
        if (distance < 1.0e-6) return;
        double scale = 16.0 / distance;
        var base = view.transformPosition((float) (offset.x * scale), (float) (offset.y * scale),
                (float) (offset.z * scale), new Vector3f());
        var top = view.transformDirection(0, 12, 0, new Vector3f()).add(base);
        if (base.z >= 0 && top.z >= 0) return;

        // The shaft follows world up. Its width and the diamond face the camera, so a target
        // directly above or below the player still has a visible marker.
        float glow = 0.20f + 0.05f * pulse;
        float halfWidth = 0.045f;
        int edge = rgb | ((int) (95 + 45 * pulse) << 24);
        int core = rgb | ((int) (200 + 55 * pulse) << 24);
        band(vertices, base, top, -glow, -halfWidth, rgb, edge);
        band(vertices, base, top, -halfWidth, halfWidth, core, core);
        band(vertices, base, top, halfWidth, glow, edge, rgb);
        diamond(vertices, base, 0.21f, 0xE0181522);
        diamond(vertices, base, 0.16f, 0xFF000000 | rgb);
        diamond(vertices, base, 0.07f, 0xFFFFFFFF);
    }

    private static void band(VertexConsumer out, Vector3f base, Vector3f top, float left, float right,
            int leftColor, int rightColor) {
        out.vertex(base.x + left, base.y, base.z).color(leftColor).endVertex();
        out.vertex(base.x + right, base.y, base.z).color(rightColor).endVertex();
        out.vertex(top.x + right, top.y, top.z).color(rightColor & 0xFFFFFF).endVertex();
        out.vertex(top.x + left, top.y, top.z).color(leftColor & 0xFFFFFF).endVertex();
    }

    private static void diamond(VertexConsumer out, Vector3f center, float radius, int color) {
        out.vertex(center.x, center.y + radius, center.z).color(color).endVertex();
        out.vertex(center.x + radius, center.y, center.z).color(color).endVertex();
        out.vertex(center.x, center.y - radius, center.z).color(color).endVertex();
        out.vertex(center.x - radius, center.y, center.z).color(color).endVertex();
    }

    private HighlightBeacon() {}
}

package dev.ae2lattice.client;

import java.util.HashMap;
import java.util.Map;

import org.lwjgl.opengl.GL11;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.ae2lattice.LatticeConfig;
import dev.ae2lattice.net.ProviderNetwork.Location;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FastColor;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/** Purely visual: draw machine and pattern provider outlines through walls. */
public final class Highlighter {
    private record Highlight(Location location, boolean provider) {
        int rgb() { return provider ? 0xFF61FF : 0xFFE64D; }
    }

    private static final Map<Highlight, Long> ACTIVE = new HashMap<>();

    public static void highlight(BlockPos pos, ResourceLocation dim, int seconds) {
        ACTIVE.put(new Highlight(new Location(dim, pos.immutable(), null), false), Util.getMillis() + seconds * 1000L);
    }

    static void highlightProvider(Location location, int seconds) {
        ACTIVE.put(new Highlight(location, true), Util.getMillis() + seconds * 1000L);
    }

    static void clear() {
        ACTIVE.clear();
    }

    static AABB bounds(Location location) {
        var box = new AABB(location.pos());
        Direction side = location.side();
        if (side == null) return box;
        // Keep different providers on the same cable distinguishable.
        return box.deflate(0.125).contract(-side.getStepX() * 0.5, -side.getStepY() * 0.5, -side.getStepZ() * 0.5)
                .move(side.getStepX() * 0.125, side.getStepY() * 0.125, side.getStepZ() * 0.125);
    }

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent e) {
        if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        if (ACTIVE.isEmpty()) return;
        var mc = Minecraft.getInstance();
        if (mc.level == null) return;
        long now = Util.getMillis();
        ACTIVE.values().removeIf(until -> now > until);
        if (ACTIVE.isEmpty()) return;
        var dim = mc.level.dimension().location();

        var cam = e.getCamera().getPosition();
        var pose = e.getPoseStack();
        var buffers = mc.renderBuffers().bufferSource();
        var lines = buffers.getBuffer(LatticeRenderTypes.HIGHLIGHT_LINES);
        float pulse = 0.55f + 0.45f * (float) Math.sin(now / 160.0);
        double grow = 0.06 + 0.05 * Math.sin(now / 220.0);
        for (var h : ACTIVE.keySet()) {
            if (!h.location.dimension().equals(dim)) continue;
            var box = bounds(h.location).move(-cam.x, -cam.y, -cam.z).inflate(0.01);
            int rgb = h.rgb();
            LevelRenderer.renderLineBox(pose, lines, box, FastColor.ARGB32.red(rgb) / 255f,
                    FastColor.ARGB32.green(rgb) / 255f, FastColor.ARGB32.blue(rgb) / 255f, pulse);
            LevelRenderer.renderLineBox(pose, lines, box.inflate(grow), 0f, 0.71f, 0.85f, pulse * 0.8f);
        }

        // NO_DEPTH_TEST leaves the previous pass's depth state untouched in 1.20.1.
        boolean depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        if (depth) RenderSystem.disableDepthTest();
        try {
            buffers.endBatch(LatticeRenderTypes.HIGHLIGHT_LINES);
            int threshold = LatticeConfig.BEACON_DISTANCE.get();
            if (threshold == 0 || mc.player == null) return;
            var player = mc.player.blockPosition();
            VertexConsumer beacons = null;
            for (var h : ACTIVE.keySet()) {
                if (!h.location.dimension().equals(dim)
                        || !HighlightBeacon.shouldShow(player, h.location.pos(), threshold)) continue;
                if (beacons == null) beacons = buffers.getBuffer(LatticeRenderTypes.HIGHLIGHT_BEACONS);
                var offset = bounds(h.location).getCenter().subtract(cam);
                HighlightBeacon.draw(beacons, pose.last().pose(), offset, h.rgb(), pulse);
            }
            if (beacons != null) buffers.endBatch(LatticeRenderTypes.HIGHLIGHT_BEACONS);
        } finally {
            if (depth) RenderSystem.enableDepthTest();
        }
    }

    private Highlighter() {}
}

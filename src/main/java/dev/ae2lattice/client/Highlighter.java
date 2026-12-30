package dev.ae2lattice.client;

import java.util.HashMap;
import java.util.Map;

import dev.ae2lattice.net.ProviderNetwork.Location;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/** Purely visual: draw machine and pattern provider outlines through walls. */
public final class Highlighter {
    private record Highlight(Location location, boolean provider) {}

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
        var dim = mc.level.dimension().location();

        var cam = e.getCamera().getPosition();
        var pose = e.getPoseStack();
        var buffers = mc.renderBuffers().bufferSource();
        var lines = buffers.getBuffer(LatticeRenderTypes.HIGHLIGHT_LINES);
        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);
        float pulse = 0.55f + 0.45f * (float) Math.sin(now / 160.0);
        double grow = 0.06 + 0.05 * Math.sin(now / 220.0);
        for (var h : ACTIVE.keySet()) {
            if (!h.location.dimension().equals(dim)) continue;
            var box = bounds(h.location).inflate(0.01);
            if (h.provider) LevelRenderer.renderLineBox(pose, lines, box, 1f, 0.38f, 1f, pulse);
            else LevelRenderer.renderLineBox(pose, lines, box, 1f, 0.9f, 0.3f, pulse);
            LevelRenderer.renderLineBox(pose, lines, box.inflate(grow), 0f, 0.71f, 0.85f, pulse * 0.8f);
        }
        pose.popPose();
        buffers.endBatch(LatticeRenderTypes.HIGHLIGHT_LINES);
    }

    private Highlighter() {}
}

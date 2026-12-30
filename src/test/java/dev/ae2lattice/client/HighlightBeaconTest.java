package dev.ae2lattice.client;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import org.joml.Matrix4f;
import org.junit.Test;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import static org.junit.Assert.*;

public class HighlightBeaconTest {
    @Test
    public void thresholdUsesThreeDimensionalBlockDistanceAndZeroDisablesBeacons() {
        var player = new BlockPos(-200, 60, 300);
        assertFalse(HighlightBeacon.shouldShow(player, player.east(48), 48));
        assertTrue(HighlightBeacon.shouldShow(player, player.east(48).above(), 48));
        assertTrue(HighlightBeacon.shouldShow(player, player.below(49), 48));
        assertFalse(HighlightBeacon.shouldShow(player, player.west(64), 96));
        assertFalse(HighlightBeacon.shouldShow(player, player.south(500_000), 0));
        assertFalse(HighlightBeacon.shouldShow(player, player.south(500_000), 500_000));
    }

    @Test
    public void farTargetsKeepTheirBearingAndApparentSizeBeyondTheTerrain() {
        var view = new Matrix4f().rotateY((float) Math.PI / 2);
        var offset = new Vec3(128, 16, -32);
        var close = render(view, offset);
        var far = render(view, offset.scale(100_000));
        assertTrue(close.remaining() > 0);
        assertEquals(close, far);
        // The camera faces east. Check the projected midpoint of the core against the target.
        int stride = DefaultVertexFormat.POSITION_COLOR.getVertexSize();
        int left = 4 * stride, right = 5 * stride;
        float depth = -far.getFloat(left + 8);
        assertTrue(depth > 0 && depth <= 16);
        assertEquals(offset.y / offset.x, far.getFloat(left + 4) / depth, 1e-6);
        assertEquals(offset.z / offset.x, (far.getFloat(left) + far.getFloat(right)) / (2 * depth), 1e-6);
        assertTrue(far.getFloat(right + stride + 4) > far.getFloat(right + 4));
    }

    @Test
    public void markerStillHasWidthAndHeightWhenLookingStraightDown() {
        var data = render(new Matrix4f().rotateX((float) Math.PI / 2), new Vec3(0, -256, 0));
        boolean width = false, height = false;
        for (int i = 0; i < data.limit(); i += DefaultVertexFormat.POSITION_COLOR.getVertexSize()) {
            width |= Math.abs(data.getFloat(i)) > 0.01f;
            height |= Math.abs(data.getFloat(i + 4)) > 0.01f;
            assertTrue(data.getFloat(i + 8) < 0);
        }
        assertTrue(width && height);
    }

    private static ByteBuffer render(Matrix4f view, Vec3 offset) {
        var builder = new BufferBuilder(1024);
        builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        HighlightBeacon.draw(builder, view, offset, 0xFF61FF, 1f);
        var batch = builder.end();
        try {
            var bytes = batch.vertexBuffer();
            return ByteBuffer.allocate(bytes.remaining()).order(ByteOrder.nativeOrder()).put(bytes).flip();
        } finally {
            batch.release();
        }
    }
}

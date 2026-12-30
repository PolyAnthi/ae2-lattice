package dev.ae2lattice.net;

import java.util.List;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkRegistry;
import org.junit.Test;
import static org.junit.Assert.*;

public class OptionalFeaturesTest {
    @Test
    public void oldClientNewServerAndNewClientOldServerAcceptAbsentExtensions() {
        for (var predicate : List.of(NetworkCompatibility.ACCEPT_RAW_RESOURCES, NetworkCompatibility.ACCEPT_CRAFTING_CONTROL,
                NetworkCompatibility.ACCEPT_WEB_MONITOR, NetworkCompatibility.ACCEPT_PATTERN_PROVIDERS)) {
            assertTrue(predicate.test(NetworkRegistry.ABSENT.version()));
            assertTrue(predicate.test(NetworkRegistry.ACCEPTVANILLA));
            assertTrue(predicate.test("1"));
            assertFalse(predicate.test("2"));
        }
        assertEquals("9", NetworkCompatibility.BASE_VERSION);
        assertFalse(NetworkCompatibility.ACCEPT_BASE.test("10"));
    }
    @Test
    public void requestsRetainJobIdentityAndExplicitDesiredState() {
        var b = new FriendlyByteBuf(Unpooled.buffer());
        try {
            var raw = new RawResourceNetwork.Request(17, Long.MIN_VALUE + 2, -1);
            raw.write(b);
            assertEquals(raw, RawResourceNetwork.Request.read(b));
            var control = new CraftingControlNetwork.Request(125, true);
            control.write(b);
            assertEquals(control, CraftingControlNetwork.Request.read(b));
            assertEquals(0, b.readableBytes());
        } finally { b.release(); }
    }
    @Test
    public void repliesRoundTripErrorsAndSuspensionWithoutTouchingBaseSnapshot() {
        var b = new FriendlyByteBuf(Unpooled.buffer());
        try {
            var raw = RawResourceData.error(3, 19, 8, "Pattern loop");
            raw.write(b);
            assertEquals(raw, RawResourceData.read(b));
            var control = new CraftingControlNetwork.Status(19, false);
            control.write(b);
            assertEquals(control, CraftingControlNetwork.Status.read(b));
            assertEquals(0, b.readableBytes());
        } finally { b.release(); }
    }
    @Test(expected = IllegalArgumentException.class)
    public void oversizedResourceListIsRejectedBeforeAllocation() {
        var b = new FriendlyByteBuf(Unpooled.buffer());
        try {
            b.writeVarInt(1); b.writeLong(2); b.writeVarInt(-1);
            appeng.api.stacks.GenericStack.writeBuffer(null, b);
            b.writeVarInt(Integer.MAX_VALUE);
            RawResourceData.read(b);
        } finally { b.release(); }
    }
}

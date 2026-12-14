package dev.ae2lattice.net;

import java.util.List;

import appeng.api.config.CpuSelectionMode;
import appeng.menu.me.crafting.CraftingStatusMenu.CraftingCpuListEntry;
import dev.ae2lattice.net.WebMonitorNetwork.Action;
import dev.ae2lattice.net.WebMonitorNetwork.Request;
import dev.ae2lattice.net.WebMonitorNetwork.Update;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.Test;

import static org.junit.Assert.*;

public class WebMonitorNetworkTest {
    @Test
    public void negotiatedChannelCarriesBrowserOnlySelectionAndIndependentSnapshot() {
        var b = new FriendlyByteBuf(Unpooled.buffer());
        try {
            for (var action : Action.values()) {
                var request = new Request(18, action, 3);
                request.write(b);
                assertEquals(request, Request.read(b));
            }
            var snapshot = new SnapshotData();
            snapshot.hasJob = true;
            snapshot.jobUid = 77;
            snapshot.suspended = true;
            snapshot.structure = List.of(new SnapshotData.PatternInfo(2, List.of(), List.of()));
            var cpu = new CraftingCpuListEntry(7, 8192, 4, null, CpuSelectionMode.ANY, null, 0, 0);
            new Update(18, 7, List.of(cpu), true, snapshot).write(b);
            Update.closed(19).write(b);
            var read = Update.read(b);
            assertEquals(18, read.session());
            assertEquals(7, read.selected());
            assertEquals(List.of(cpu), read.cpus());
            assertTrue(read.blocked());
            assertTrue(read.snapshot().suspended);
            assertEquals(77, read.snapshot().jobUid);
            assertEquals(snapshot.structure, read.snapshot().structure);
            assertEquals(Update.closed(19), Update.read(b));
            assertEquals(0, b.readableBytes());
        } finally { b.release(); }
    }

    @Test
    public void rejectOversizedCpuListsBeforeAllocation() {
        var b = new FriendlyByteBuf(Unpooled.buffer());
        try {
            b.writeVarInt(1);
            b.writeBoolean(true);
            b.writeVarInt(1);
            b.writeVarInt(Integer.MAX_VALUE);
            assertThrows(IllegalArgumentException.class, () -> Update.read(b));
        } finally { b.release(); }
    }
}

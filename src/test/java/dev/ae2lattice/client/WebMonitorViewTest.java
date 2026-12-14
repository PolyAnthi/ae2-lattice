package dev.ae2lattice.client;

import java.util.List;

import appeng.api.stacks.AmountFormat;
import appeng.api.stacks.GenericStack;
import appeng.menu.me.crafting.CraftingStatusMenu.CraftingCpuListEntry;
import dev.ae2lattice.TestKey;
import dev.ae2lattice.net.SnapshotData;
import dev.ae2lattice.net.WebMonitorNetwork.Action;
import dev.ae2lattice.net.WebMonitorNetwork.Request;
import dev.ae2lattice.net.WebMonitorNetwork.Update;
import net.minecraft.network.chat.Component;
import org.junit.Test;

import static org.junit.Assert.*;

public class WebMonitorViewTest {
    private static CraftingCpuListEntry cpu(int serial) {
        return new CraftingCpuListEntry(serial, 4096, 1, null, null, null, 0, 0);
    }

    private static final List<CraftingCpuListEntry> CPUS = List.of(cpu(8), cpu(3));

    @Test
    public void onlyClicksOnListedCpusInThisSessionCanChangeTheMonitor() {
        var view = new WebMonitorView(10);
        assertEquals(new Request(10, Action.POLL, 0), view.poll(1, null));
        assertNull(view.poll(50, new LocalWebServer.Selection(10, 3)));
        assertTrue(view.accept(new Update(10, 8, CPUS, false, new SnapshotData()), 100));
        assertNull(view.poll(200, new LocalWebServer.Selection(9, 3)));
        assertNull(view.poll(300, new LocalWebServer.Selection(10, 11)));
        assertEquals(new Request(10, Action.POLL, 3), view.poll(400, new LocalWebServer.Selection(10, 3)));
        assertNull(view.poll(500, null));
        assertEquals(new Request(10, Action.POLL, 0), view.poll(1400, null));
        assertTrue(view.accept(Update.closed(9), 1500));
        assertFalse(view.accept(Update.closed(10), 1600));
    }

    @Test
    public void idleBlockedAndStaleViewsNeverDisplayTheLastCpusTree() {
        var view = new WebMonitorView(10);
        var data = new WebSnapshot();
        var snapshot = new SnapshotData();
        snapshot.hasJob = true;
        snapshot.jobUid = 71;
        snapshot.suspended = true;
        snapshot.finalOutput = new GenericStack(new TestKey() {
            @Override protected Component computeDisplayName() { return Component.literal("Circuit"); }
            @Override public String formatAmount(long amount, AmountFormat format) { return Long.toString(amount); }
        }, 1);
        snapshot.structure = List.of(new SnapshotData.PatternInfo(1, List.of(snapshot.finalOutput), List.of()));
        var foreground = new TreeModel();
        foreground.apply(snapshot, 10);
        view.accept(new Update(10, 8, CPUS, false, snapshot), 10);
        foreground.clear();
        snapshot.structure = null;
        view.accept(new Update(10, 8, CPUS, false, snapshot), 1000);
        var background = view.capture(data, 1100);
        assertEquals("tree", background.get("state").getAsString());
        assertTrue(background.get("suspended").getAsBoolean());
        assertEquals("Circuit", background.getAsJsonObject("output").get("name").getAsString());
        var empty = new SnapshotData();
        empty.emptyReason = SnapshotData.EMPTY_NO_JOB;
        view.accept(new Update(10, 3, CPUS, false, empty), 2000);
        view.accept(new Update(9, 8, CPUS, false, snapshot), 2100);
        var idle = view.capture(data, 2200);
        assertEquals("idle", idle.get("state").getAsString());
        assertEquals(3, idle.get("cpu").getAsInt());
        assertEquals(10, idle.get("session").getAsInt());
        assertTrue(idle.getAsJsonArray("cpus").get(1).getAsJsonObject().get("selected").getAsBoolean());
        assertFalse(idle.has("nodes"));
        view.accept(new Update(10, 3, CPUS, true, empty), 3000);
        assertEquals("blocked", view.capture(data, 3100).get("state").getAsString());
        assertEquals("waiting", view.capture(data, 14000).get("state").getAsString());
    }
}

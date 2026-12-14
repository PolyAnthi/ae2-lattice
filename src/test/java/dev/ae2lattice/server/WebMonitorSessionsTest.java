package dev.ae2lattice.server;

import java.lang.ref.WeakReference;

import appeng.menu.me.crafting.CraftingStatusMenu;
import dev.ae2lattice.net.WebMonitorNetwork.Action;
import dev.ae2lattice.net.WebMonitorNetwork.Request;
import org.junit.Test;

import static org.junit.Assert.*;

public class WebMonitorSessionsTest {
    @Test
    public void pollingCanOnlySelectOriginalMenuSerialsAndCannotReviveExpiredSessions() {
        var sub = new ServerHooks.Subscription("browser", true);
        var session = new WebMonitorSessions.Session(11, null, 7, sub, 100);
        session.cpus.put(7, new WeakReference<>(null));
        session.cpus.put(2, new WeakReference<>(null));
        session.pending = false;
        session.poll(new Request(11, Action.POLL, 9), 105);
        session.poll(new Request(10, Action.POLL, 2), 110);
        assertEquals(7, session.selected);
        assertFalse(session.pending);
        assertEquals(100, session.lastPoll);
        session.poll(new Request(11, Action.POLL, 2), 120);
        assertEquals(2, session.selected);
        assertTrue(session.pending);
        session.poll(new Request(11, Action.POLL, 0), 150);
        assertEquals(2, session.selected);
        assertEquals(150, session.lastPoll);
        session.poll(new Request(11, Action.POLL, 7), 150 + WebMonitorSessions.TIMEOUT);
        assertEquals(2, session.selected);
        assertEquals(150, session.lastPoll);
    }

    @Test
    public void terminalExposesItsMenuLocalCpuSerials() throws Exception {
        var serials = CraftingStatusMenu.class.getDeclaredField("cpuSerialMap");
        assertTrue(java.util.Map.class.isAssignableFrom(serials.getType()));
        assertTrue(serials.trySetAccessible());
    }
}

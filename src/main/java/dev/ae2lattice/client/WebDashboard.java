package dev.ae2lattice.client;

import java.io.IOException;
import java.lang.reflect.Field;
import java.net.BindException;

import com.google.gson.JsonObject;

import appeng.client.gui.me.crafting.CraftingCPUScreen;
import appeng.menu.me.crafting.CraftingStatus;
import appeng.menu.me.crafting.CraftingStatusMenu;
import dev.ae2lattice.Lattice;
import dev.ae2lattice.LatticeConfig;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraftforge.event.TickEvent;

/** Client-thread lifecycle. Older servers can only mirror a currently open AE2 menu. */
final class WebDashboard {
    private static final WebSnapshot DATA = new WebSnapshot();
    private static LocalWebServer server;
    private static int nextSession, mirrorSession;
    private static long nextUpdate;
    private static boolean reportedError;

    static boolean running() {
        return server != null;
    }

    private static int newSession() {
        if (++nextSession <= 0) nextSession = 1;
        return nextSession;
    }

    static String click() {
        if (Screen.hasShiftDown()) {
            stop();
            return "Web monitor stopped";
        }
        int port = LatticeConfig.WEB_PORT.get();
        try {
            if (server == null) {
                server = new LocalWebServer(port);
                nextUpdate = 0;
            }
        } catch (BindException busy) {
            return "Web port " + port + " busy. Change web.port in client config.";
        } catch (IOException | RuntimeException | LinkageError error) {
            Lattice.LOG.warn("Lattice: cannot start local web monitor", error);
            return "Web monitor could not start. Check latest.log.";
        }
        if (Screen.hasControlDown()) {
            Minecraft.getInstance().keyboardHandler.setClipboard(server.link().toString());
            return "Private web link copied";
        }
        Util.getPlatform().openUri(server.link());
        return "Opening web monitor. Ctrl-click Web to copy link.";
    }

    static void stop() {
        mirrorSession = 0;
        if (server != null) {
            server.close();
            server = null;
        }
        DATA.icons.clear();
        reportedError = false;
    }

    static void clear() {
        mirrorSession = 0;
        if (server != null) {
            DATA.icons.clear();
            server.publish(WebSnapshot.state("closed").toString());
        }
    }

    static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || server == null || !server.hasViewer()) return;
        long now = Util.getMillis();
        var selection = server.takeSelection();
        if (selection != null && selection.session() == mirrorSession) {
            // A late click must never select a CPU in a different menu, even if serials repeat.
            var client = Minecraft.getInstance();
            if (client.screen instanceof CraftingCPUScreen<?> screen && client.player != null
                    && client.player.containerMenu == screen.getMenu() && screen.getMenu() instanceof CraftingStatusMenu menu
                    && menu.cpuList.cpus().stream().anyMatch(cpu -> cpu.serial() == selection.serial())) {
                TreeOverlay.selectCpu(menu, selection.serial());
                nextUpdate = now + 250;
            }
        }
        if (now < nextUpdate) return;
        nextUpdate = now + 500;
        var mc = Minecraft.getInstance();
        if (!(mc.screen instanceof CraftingCPUScreen<?> screen) || mc.player == null
                || mc.player.containerMenu != screen.getMenu()) {
            clear();
            return;
        }
        try {
            DATA.icons.begin();
            var page = capture(screen, now);
            if (screen.getMenu() instanceof CraftingStatusMenu menu) {
                if (mirrorSession == 0) mirrorSession = newSession();
                page.addProperty("session", mirrorSession);
                page.addProperty("mirror", true);
                DATA.addCpus(page, menu.cpuList.cpus(), menu.getSelectedCpuSerial());
            }
            DATA.icons.finish(page);
            page.addProperty("theme", LatticeConfig.THEME.get().name());
            server.publish(page.toString());
            reportedError = false;
        } catch (RuntimeException | LinkageError error) {
            if (!reportedError) Lattice.LOG.warn("Lattice: cannot read crafting screen for web monitor", error);
            reportedError = true;
            server.publish(WebSnapshot.state("error").toString());
        }
    }

    private static JsonObject capture(CraftingCPUScreen<?> screen, long now) {
        if (screen.getMenu().isCantStoreItems()) return WebSnapshot.state("blocked");
        if (!TreeOverlay.isCovering(screen) || !ClientState.serverHasLattice()) {
            if (GridStatus.FIELD == null) return WebSnapshot.state("unsupported");
            try {
                return DATA.grid((CraftingStatus) GridStatus.FIELD.get(screen));
            } catch (IllegalAccessException inaccessible) {
                return WebSnapshot.state("unsupported");
            }
        }
        if (!ClientState.receivedSinceSubscribe) return WebSnapshot.state("waiting");
        var model = ClientState.MODEL;
        if (!model.hasJob) return DATA.empty(ClientState.lastEmptyReason, ClientState.lastFinished);
        if (now - model.lastUpdateMs > 10_000) return WebSnapshot.state("waiting");
        return DATA.tree(model, Boolean.TRUE.equals(ClientFeatures.suspended));
    }

    // AE2 merges incremental entries in this private field. Keep this optional for patched AE2 builds.
    private static final class GridStatus {
        static final Field FIELD = find();

        private static Field find() {
            try {
                var field = CraftingCPUScreen.class.getDeclaredField("status");
                if (field.getType() == CraftingStatus.class && field.trySetAccessible()) return field;
            } catch (NoSuchFieldException | SecurityException ignored) {
                // The CPU list and normal Lattice tree remain usable.
            }
            return null;
        }
    }

    private WebDashboard() {}
}

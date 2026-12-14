package dev.ae2lattice.server;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import appeng.api.networking.IGrid;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import appeng.menu.me.crafting.CraftingCPUMenu;
import appeng.menu.me.crafting.CraftingStatusMenu;
import appeng.menu.me.crafting.CraftingStatusMenu.CraftingCpuListEntry;
import dev.ae2lattice.Lattice;
import dev.ae2lattice.mixin.CraftingCPUMenuAccessor;
import dev.ae2lattice.net.LatticeNetwork;
import dev.ae2lattice.net.WebMonitorNetwork;
import dev.ae2lattice.net.WebMonitorNetwork.Action;
import dev.ae2lattice.net.WebMonitorNetwork.Request;
import dev.ae2lattice.net.WebMonitorNetwork.Update;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/** Server thread only. A monitor can read the CPUs shown by an authorized menu at the time of OPEN.
 * Never retain the menu or put this subscription in the map used by crafting controls. */
public final class WebMonitorSessions {
    private static final Map<UUID, Session> SESSIONS = new HashMap<>();
    static final int TIMEOUT = 20 * 120;

    static final class Session {
        final int id;
        final WeakReference<IGrid> grid;
        final Map<Integer, WeakReference<CraftingCPUCluster>> cpus = new LinkedHashMap<>();
        final ServerHooks.Subscription sub;
        int selected;
        long lastPoll, nextUpdate;
        boolean pending = true;

        Session(int id, IGrid grid, int selected, ServerHooks.Subscription sub, long tick) {
            this.id = id;
            this.grid = new WeakReference<>(grid);
            this.selected = selected;
            this.sub = sub;
            lastPoll = tick;
        }

        void poll(Request request, long tick) {
            if (request.session() != id || tick - lastPoll >= TIMEOUT) return;
            int serial = request.value();
            if (serial != 0 && !cpus.containsKey(serial)) return;
            if (serial != 0 && selected != serial) {
                selected = serial;
                sub.lastEmptySentTick = Long.MIN_VALUE / 2;
            }
            lastPoll = tick;
            pending = true;
        }

        boolean publish(ServerPlayer player, long tick, int interval) {
            var network = grid.get();
            if (network == null || !player.isAlive() || tick - lastPoll >= TIMEOUT) return false;
            if (!pending || tick < nextUpdate) return true;
            pending = false;
            nextUpdate = tick + Math.max(10, interval);
            var current = network.getCraftingService().getCpus();
            var rows = new ArrayList<CraftingCpuListEntry>();
            CraftingCPUCluster cpu = null;
            var it = cpus.entrySet().iterator();
            while (it.hasNext()) {
                var entry = it.next();
                var candidate = entry.getValue().get();
                if (candidate == null || candidate.isDestroyed() || candidate.getGrid() != network
                        || !current.contains(candidate)) {
                    it.remove();
                    continue;
                }
                if (!candidate.isActive()) continue;
                if (entry.getKey() == selected) cpu = candidate;
                rows.add(summary(entry.getKey(), candidate));
            }
            if (rows.isEmpty()) return false;
            var snapshot = SnapshotBuilder.build(cpu, sub);
            if (snapshot != null) {
                snapshot.suspended = cpu != null && LatticeTracker.isSuspended(cpu);
                WebMonitorNetwork.send(player, new Update(id, cpu == null ? 0 : selected, rows,
                        cpu != null && cpu.craftingLogic.isCantStoreItems(), snapshot));
            }
            return true;
        }
    }

    private static CraftingCpuListEntry summary(int serial, CraftingCPUCluster cpu) {
        var job = cpu.getJobStatus();
        float progress = job != null && job.totalItems() > 0 ? (float) ((double) job.progress() / job.totalItems()) : 0;
        return new CraftingCpuListEntry(serial, cpu.getAvailableStorage(), cpu.getCoProcessors(),
                cpu.getName(), cpu.getSelectionMode(), job == null ? null : job.crafting(), progress,
                job == null ? 0 : job.elapsedTimeNanos());
    }

    public static void handle(ServerPlayer player, Request request) {
        if (request.session() <= 0) return;
        var uuid = player.getUUID();
        var session = SESSIONS.get(uuid);
        if (request.action() == Action.OPEN) {
            SESSIONS.remove(uuid);
            if (player.containerMenu instanceof CraftingCPUMenu menu && menu.containerId == request.value()
                    && menu.isValidMenu() && menu.stillValid(player)) {
                var cpu = ((CraftingCPUMenuAccessor) (Object) menu).ae2lattice$getCpu();
                if (cpu != null && !cpu.isDestroyed() && cpu.getGrid() != null && cpu.isActive()) {
                    int serial = menu instanceof CraftingStatusMenu terminal ? terminal.getSelectedCpuSerial() : 1;
                    var sub = new ServerHooks.Subscription(player.getGameProfile().getName(),
                            LatticeNetwork.clientSupportsUnknownCounts(player));
                    var opened = new Session(request.session(), cpu.getGrid(), serial, sub, ServerHooks.tick());
                    if (menu instanceof CraftingStatusMenu terminal) captureList(opened, terminal);
                    opened.cpus.put(serial, new WeakReference<>(cpu));
                    SESSIONS.put(uuid, opened);
                    return;
                }
            }
            WebMonitorNetwork.send(player, Update.closed(request.session()));
        } else if (session != null && session.id == request.session()) {
            if (request.action() == Action.CLOSE) SESSIONS.remove(uuid);
            else session.poll(request, ServerHooks.tick());
        } else if (request.action() == Action.POLL) {
            WebMonitorNetwork.send(player, Update.closed(request.session()));
        }
    }

    /** AE2 sorts the visible rows separately from its grid. Preserve its exact serials, including
     * identically named CPUs. A patched menu without the map can still monitor its selected CPU. */
    private static void captureList(Session session, CraftingStatusMenu menu) {
        try {
            var field = CraftingStatusMenu.class.getDeclaredField("cpuSerialMap");
            if (!field.trySetAccessible() || !(field.get(menu) instanceof Map<?, ?> serials)) return;
            var bySerial = new HashMap<Integer, CraftingCPUCluster>();
            serials.forEach((key, value) -> {
                if (key instanceof CraftingCPUCluster cpu && value instanceof Integer serial) bySerial.put(serial, cpu);
            });
            for (var row : menu.cpuList.cpus()) {
                if (session.cpus.size() >= WebMonitorNetwork.MAX_CPUS - 1) break;
                var cpu = bySerial.get(row.serial());
                if (cpu != null && cpu.getGrid() == session.grid.get()) {
                    session.cpus.put(row.serial(), new WeakReference<>(cpu));
                }
            }
        } catch (ReflectiveOperationException | SecurityException error) {
            Lattice.LOG.debug("Lattice: only the selected CPU is available for browser monitoring", error);
        }
    }

    static boolean isEmpty() { return SESSIONS.isEmpty(); }
    static void remove(UUID player) { SESSIONS.remove(player); }
    static void clear() { SESSIONS.clear(); }

    static void tick(MinecraftServer server, long tick, int interval) {
        var it = SESSIONS.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            var player = server.getPlayerList().getPlayer(entry.getKey());
            var session = entry.getValue();
            try {
                if (player != null && session.publish(player, tick, interval)) continue;
            } catch (RuntimeException | LinkageError error) {
                Lattice.LOG.warn("Lattice: ending unavailable web monitor session", error);
            }
            it.remove();
            if (player != null) WebMonitorNetwork.send(player, Update.closed(session.id));
        }
    }

    private WebMonitorSessions() {}
}

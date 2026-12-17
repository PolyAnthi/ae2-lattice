package dev.ae2lattice.server;

import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import appeng.api.config.Actionable;
import appeng.api.networking.IGridNode;
import appeng.api.networking.security.IActionHost;
import appeng.api.networking.security.IActionSource;

/** Short-lived evidence of GT stocking inputs pulling through a watched interface subnet.
 * A toggle may disconnect the input again before the next provider scan. */
public final class StockingPulls {
    public interface Source {
        StockingPulls ae2lattice$stockingPulls();
    }

    private static final int RETAIN_TICKS = 100;
    private static final int WATCH_TICKS = 1200;
    private final Map<IGridNode, Reader> readers = new WeakHashMap<>();
    private long lastWatch;

    private static final class Reader {
        long seen;
        final Map<IGridNode, Long> inputs = new WeakHashMap<>();
    }

    List<IGridNode> watch(IGridNode reader, long now) {
        lastWatch = now;
        var state = readers.computeIfAbsent(reader, ignored -> new Reader());
        state.seen = now;
        state.inputs.values().removeIf(tick -> now - tick > RETAIN_TICKS);
        return List.copyOf(state.inputs.keySet());
    }

    public void observe(IActionSource source, Actionable mode, long extracted) {
        if (mode != Actionable.MODULATE || extracted <= 0) return;
        long now = ServerHooks.tick();
        if (now - lastWatch > WATCH_TICKS) return;
        var input = source.machine().map(IActionHost::getActionableNode).orElse(null);
        if (input == null || !StockingLinks.isStockingInput(input.getOwner().getClass())) return;
        record(input, now);
    }

    void record(IGridNode input, long now) {
        if (!input.isOnline()) return;
        var grid = input.getGrid();
        for (var entry : readers.entrySet()) {
            var reader = entry.getKey();
            var state = entry.getValue();
            if (now - state.seen <= WATCH_TICKS && reader.isOnline() && reader.getGrid() == grid) {
                state.inputs.put(input, now);
            }
        }
    }
}

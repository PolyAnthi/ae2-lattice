package dev.ae2lattice.client.compat;

import dev.ae2lattice.net.SnapshotData.MachineInfo;
import dev.ae2lattice.net.SnapshotData.MachineState;

/**
 * A render-only override for recipe-viewer demo animations. The latest machine snapshot is authoritative:
 * no wall-clock extrapolation, so stalls, server lag and overclocked durations cannot make it run ahead.
 * Never store this value on EMI's cached recipe or on a shared UI texture.
 */
public final class RecipeProgress implements AutoCloseable {
    private static final ThreadLocal<Double> ACTIVE = new ThreadLocal<>();

    private final Double previous;
    private boolean closed;

    private RecipeProgress(double fraction) {
        previous = ACTIVE.get();
        ACTIVE.set(fraction);
    }

    public static RecipeProgress forMachine(MachineInfo machine) {
        double fraction = 0;
        if (machine.maxProgress() != 0 && machine.state() != MachineState.IDLE
                && machine.state() != MachineState.UNLOADED) {
            // Negative durations are the existing percentage encoding (e.g. -100 for assemblers).
            fraction = machine.progress() / (double) Math.abs((long) machine.maxProgress());
        }
        return new RecipeProgress(Math.max(0, Math.min(1, fraction)));
    }

    public static boolean active() { return ACTIVE.get() != null; }

    public static double displayed(double original) {
        Double fraction = ACTIVE.get();
        return fraction == null ? original : fraction;
    }

    /** Substitute EMI's animation phase after its modulo, allowing 100% without wrapping back to empty. */
    public static int animationPhase(int original, int cycleLength) {
        Double fraction = ACTIVE.get();
        return fraction == null || cycleLength <= 0 ? original : (int) (fraction * cycleLength);
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        if (previous == null) ACTIVE.remove();
        else ACTIVE.set(previous);
    }
}

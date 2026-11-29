package dev.ae2lattice.client;

import java.util.List;

import appeng.api.stacks.AmountFormat;
import appeng.api.stacks.GenericStack;
import dev.ae2lattice.net.SnapshotData.MachineInfo;
import dev.ae2lattice.net.SnapshotData.PatternInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

/** Small view actions which do not change the job or its counts. */
final class TreeActions {
    private static final java.util.regex.Pattern FORMATTING = java.util.regex.Pattern.compile("(?i)\u00a7(?:#[0-9a-f]{6}|[0-9a-fk-orx])");

    static String plainText(String text) {
        return FORMATTING.matcher(text).replaceAll("");
    }

    static String patternText(PatternInfo pattern) {
        var text = new StringBuilder("Lattice pattern (per craft)\n");
        appendStacks(text, "Inputs", pattern.inputs());
        appendStacks(text, "Outputs", pattern.outputs());
        return plainText(text.toString());
    }
    private static void appendStacks(StringBuilder text, String heading, List<GenericStack> stacks) {
        text.append(heading).append(":\n");
        if (stacks.isEmpty()) text.append("  None\n");
        for (var stack : stacks) text.append("  ").append(stack.what().formatAmount(stack.amount(), AmountFormat.FULL))
                .append(" ").append(stack.what().getDisplayName().getString()).append('\n');
    }
    static double distanceToPath(int[][] path, double x, double y) {
        double best = Double.POSITIVE_INFINITY;
        for (int i = 1; i < path.length; i++) {
            double ax = path[i - 1][0], ay = path[i - 1][1], dx = path[i][0] - ax, dy = path[i][1] - ay;
            double length = dx * dx + dy * dy;
            double t = length == 0 ? 0 : Math.max(0, Math.min(1, ((x - ax) * dx + (y - ay) * dy) / length));
            best = Math.min(best, Math.hypot(x - ax - dx * t, y - ay - dy * t));
        }
        return best;
    }
    static String location(MachineInfo machine, ResourceLocation dimension, BlockPos player) {
        String world = machine.dimension().toString();
        if (player == null || !machine.dimension().equals(dimension)) return world + " · another dimension";
        return Math.round(Math.sqrt(player.distSqr(machine.pos()))) + " blocks away · " + world;
    }
    private TreeActions() {}
}

package dev.ae2lattice.client;

import java.util.List;

import org.jetbrains.annotations.Nullable;

import appeng.api.stacks.AmountFormat;
import appeng.api.stacks.GenericStack;
import dev.ae2lattice.net.SnapshotData.MachineInfo;
import dev.ae2lattice.net.SnapshotData.MachineState;
import dev.ae2lattice.net.SnapshotData.PatternInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

/** Small view actions which do not change the job or its counts. */
final class TreeActions {
    private static final java.util.regex.Pattern FORMATTING = java.util.regex.Pattern.compile("(?i)\u00a7(?:#[0-9a-f]{6}|[0-9a-fk-orx])");

    static String plainText(String text) {
        return FORMATTING.matcher(text).replaceAll("");
    }

    static String formatStorage(long bytes) {
        if (bytes >= 1_000_000) return String.format("%.2fM", bytes / 1_000_000.0);
        if (bytes >= 1_000) return String.format("%.2fK", bytes / 1_000.0);
        return String.valueOf(bytes);
    }

    /** A preview can have target OTHER even while idle. Only override the label for a running machine. */
    @Nullable
    static String otherWorkStatus(MachineInfo machine, long inMachines) {
        if (machine.state() != MachineState.WORKING || machine.workingOnThisStep(inMachines)) return null;
        if (inMachines > 0) return "queued";
        // This timer belongs to the machine's current run. The viewed CPU has no attributable run here.
        return machine.hasProgress() ? "busy " + (int) (100 * Math.max(0, machine.fraction())) + "%" : "busy";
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

    /** Separate ports and lanes even when two ingredients come from the very same recipe card. */
    static int[][] edgePath(TreeModel.Edge edge) {
        var outputs = edge.from.out.stream().filter(e -> e.key.equals(edge.key))
                .sorted(java.util.Comparator.comparingDouble((TreeModel.Edge e) -> e.to.y)
                        .thenComparingDouble(e -> e.to.x)).toList();
        var inputs = edge.to.in.stream()
                .sorted(java.util.Comparator.comparingDouble(TreeActions::sourceY)
                        .thenComparingDouble(e -> e.from.x)).toList();
        int rowTop = edge.from.outputTop(edge.key);
        int rowHeight = rowTop == 0 ? TreeModel.NODE_H : TreeModel.OUTPUT_ROW_H;
        int x1 = Math.round(edge.from.x) + TreeModel.NODE_W;
        int y1 = Math.round(edge.from.y) + rowTop + rowHeight * (outputs.indexOf(edge) + 1) / (outputs.size() + 1);
        int x2 = Math.round(edge.to.x);
        int y2 = Math.round(edge.to.y) + edge.to.height() * (inputs.indexOf(edge) + 1) / (inputs.size() + 1);
        double targetY = edge.to.y + edge.to.height() / 2.0;
        double sourceY = sourceY(edge);
        boolean above = sourceY < targetY;
        int lane = 0;
        for (var other : inputs) {
            if (other == edge || (sourceY(other) < targetY) != above) continue;
            double otherY = sourceY(other);
            if ((above ? otherY < sourceY : otherY > sourceY)
                    || (otherY == sourceY && inputs.indexOf(other) < inputs.indexOf(edge))) lane++;
        }
        int middleX = x2 - 8 - lane * 4;
        return new int[][] {{x1, y1}, {middleX, y1}, {middleX, y2}, {x2, y2}};
    }

    private static double sourceY(TreeModel.Edge edge) {
        int top = edge.from.outputTop(edge.key);
        return edge.from.y + top + (top == 0 ? TreeModel.NODE_H : TreeModel.OUTPUT_ROW_H) / 2.0;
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
        return location(machine.pos(), machine.dimension(), dimension, player);
    }
    static String location(BlockPos pos, ResourceLocation world, ResourceLocation dimension, BlockPos player) {
        if (player == null || !world.equals(dimension)) return world + " · another dimension";
        return Math.round(Math.sqrt(player.distSqr(pos))) + " blocks away · " + world;
    }
    private TreeActions() {}
}

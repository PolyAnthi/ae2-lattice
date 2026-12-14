package dev.ae2lattice.client;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.concurrent.TimeUnit;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AmountFormat;
import appeng.api.stacks.GenericStack;
import appeng.menu.me.crafting.CraftingStatus;
import appeng.menu.me.crafting.CraftingStatusMenu;
import dev.ae2lattice.net.SnapshotData;
import net.minecraft.network.chat.Component;

/** Project only the display data needed by the browser, on the client thread. Never export NBT. */
final class WebSnapshot {
    final WebIcons icons = new WebIcons();

    static JsonObject state(String state) {
        var page = new JsonObject();
        page.addProperty("state", state);
        return page;
    }

    JsonObject tree(TreeModel model, boolean suspended) {
        var data = model.last;
        if (data == null || model.nodes.isEmpty()) return state("waiting");
        var page = state("tree");
        page.addProperty("job", Long.toString(data.jobUid));
        page.addProperty("structure", data.structureVersion);
        page.addProperty("suspended", suspended);
        if (data.finalOutput != null) {
            page.add("output", stack(data.finalOutput));
            page.addProperty("remaining", amount(data.finalOutput.what(), data.remainingAmount));
            page.addProperty("completed", amount(data.finalOutput.what(),
                    data.finalOutput.amount() - data.remainingAmount));
        }
        progress(page, data.elapsedNanos, data.startItems, data.remainingItems);

        var nodes = new JsonArray();
        var ids = new IdentityHashMap<TreeModel.Node, String>();
        for (var node : model.nodes) {
            String id = node.isLeaf() ? "i" + nodes.size() : "p" + node.patternId;
            ids.put(node, id);
            var stock = model.keys.get(node.key);
            var item = item(id, node.key, model.status(node), stock == null ? 0 : stock.stored(),
                    model.inMachines(node), model.pendingOutput(node));
            // Reuse the client's cycle-safe layout, in column and row units.
            item.addProperty("x", node.x / TreeModel.COL_W);
            item.addProperty("y", node.y / TreeModel.ROW_H);
            if (!node.secondaryOutputs.isEmpty()) item.add("byproducts", stacks(node.secondaryOutputs));
            if (node == model.root) {
                item.addProperty("root", true);
                if (data.finalOutput != null) item.addProperty("outputRow", outputRow(node, data.finalOutput.what()));
            }
            var pattern = model.patterns.get(node.patternId);
            if (pattern != null) {
                item.add("inputs", stacks(pattern.inputs()));
                item.add("outputs", stacks(pattern.outputs()));
                var missing = model.missingInputs(node);
                if (missing != null) item.add("missing", stacks(missing));
            }
            var step = model.state(node);
            if (step != null) {
                var machines = new JsonArray();
                for (var machine : step.machines()) machines.add(machine(machine, step.inMachines()));
                item.add("machines", machines);
                if (step.servedBy() != null) item.addProperty("servedBy", text(step.servedBy()));
            }
            nodes.add(item);
        }
        var edges = new JsonArray();
        for (var edge : model.edges) {
            var link = new JsonObject();
            link.addProperty("from", ids.get(edge.from));
            link.addProperty("to", ids.get(edge.to));
            link.addProperty("row", outputRow(edge.from, edge.key));
            link.addProperty("name", text(edge.key.getDisplayName()));
            link.addProperty("amount", amount(edge.key, edge.perRun));
            long needed = model.remainingNeed(edge);
            link.addProperty("needed", amount(edge.key, needed));
            if (needed > 0) link.addProperty("label", edge.key.formatAmount(needed, AmountFormat.SLOT));
            edges.add(link);
        }
        page.add("nodes", nodes);
        page.add("edges", edges);
        return page;
    }

    /** AE2's own merged status is available without a Lattice server or a tree subscription. */
    private static int outputRow(TreeModel.Node node, AEKey key) {
        int offset = node.outputTop(key);
        return offset == 0 ? 0 : 1 + (offset - TreeModel.NODE_H) / TreeModel.OUTPUT_ROW_H;
    }

    JsonObject grid(CraftingStatus status) {
        if (status == null || status.getEntries().isEmpty()) return state("idle");
        var page = state("grid");
        progress(page, status.getElapsedTime(), status.getStartItemCount(), status.getRemainingItemCount());
        var nodes = new JsonArray();
        for (var entry : status.getEntries()) {
            if (entry.getWhat() == null || entry.isDeleted()) continue;
            var phase = entry.getActiveAmount() > 0 ? TreeModel.Status.CRAFTING
                    : entry.getStoredAmount() > 0 ? TreeModel.Status.AVAILABLE : TreeModel.Status.SCHEDULED;
            nodes.add(item("i" + entry.getSerial(), entry.getWhat(), phase,
                    entry.getStoredAmount(), entry.getActiveAmount(), entry.getPendingAmount()));
        }
        page.add("nodes", nodes);
        return page;
    }

    JsonObject empty(byte reason, SnapshotData.Finished finished) {
        if (reason == SnapshotData.EMPTY_NO_CPU) return state("unselected");
        if (finished == null || finished.output() == null) return state("idle");
        var page = state(finished.success() ? "complete" : "cancelled");
        page.add("output", stack(finished.output()));
        page.addProperty("remaining", amount(finished.output().what(), finished.remaining()));
        page.addProperty("elapsed", TimeUnit.NANOSECONDS.toSeconds(finished.elapsedNanos()));
        page.addProperty("steps", finished.steps());
        page.addProperty("machines", finished.machines().size());
        return page;
    }

    void addCpus(JsonObject page, List<CraftingStatusMenu.CraftingCpuListEntry> cpus, int selected) {
        var list = new JsonArray();
        for (var cpu : cpus) {
            var row = new JsonObject();
            String name = cpu.name() == null ? "CPU #" + cpu.serial() : text(cpu.name());
            row.addProperty("serial", cpu.serial());
            row.addProperty("name", name);
            row.addProperty("selected", cpu.serial() == selected);
            row.addProperty("storage", TreeActions.formatStorage(cpu.storage()));
            row.addProperty("coProcessors", cpu.coProcessors());
            if (cpu.currentJob() != null) {
                row.add("output", stack(cpu.currentJob()));
                if (Float.isFinite(cpu.progress())) row.addProperty("progress", cpu.progress());
                if (cpu.serial() == selected && "grid".equals(page.get("state").getAsString())) {
                    page.add("output", row.get("output"));
                    page.addProperty("elapsed", TimeUnit.NANOSECONDS.toSeconds(cpu.elapsedTimeNanos()));
                    if (row.has("progress")) page.add("progress", row.get("progress"));
                }
            }
            list.add(row);
        }
        page.addProperty("cpu", selected);
        page.add("cpus", list);
    }

    private static void progress(JsonObject page, long nanos, long start, long remaining) {
        page.addProperty("elapsed", TimeUnit.NANOSECONDS.toSeconds(nanos));
        if (start > 0) page.addProperty("progress", Math.max(0, Math.min(1, 1 - (double) remaining / start)));
    }

    private JsonObject item(String id, AEKey key, TreeModel.Status status, long stored, long active, long pending) {
        var item = new JsonObject();
        icons.attach(item, key);
        item.addProperty("id", id);
        item.addProperty("name", text(key.getDisplayName()));
        item.addProperty("status", status.name());
        if (stored > 0) item.addProperty("stored", amount(key, stored));
        if (active != 0) item.addProperty("active", active < 0 ? "Unknown" : amount(key, active));
        if (pending > 0) item.addProperty("pending", amount(key, pending));
        return item;
    }

    private JsonObject machine(SnapshotData.MachineInfo machine, long active) {
        var result = new JsonObject();
        if (machine.icon() != null && !machine.icon().isEmpty()) icons.attach(result, AEItemKey.of(machine.icon()));
        result.addProperty("name", text(machine.name()));
        result.addProperty("state", machine.state().name());
        result.addProperty("target", machine.target().name());
        if (machine.reason() != null) result.addProperty("reason", text(machine.reason()));
        result.addProperty("location", machine.pos().toShortString() + " · " + machine.dimension());
        String otherWork = TreeActions.otherWorkStatus(machine, active);
        if (otherWork != null) {
            result.addProperty("chipStatus", otherWork);
            if (machine.target() == SnapshotData.Target.OTHER) {
                result.addProperty("busy", machine.busyWith() == null || machine.busyWith().isEmpty()
                        ? "Another recipe" : text(machine.busyWith().getHoverName()));
            }
        } else if (machine.state() == SnapshotData.MachineState.WORKING && machine.hasProgress()) {
            result.addProperty("progress", Math.max(0, machine.fraction()));
        }
        return result;
    }

    private JsonArray stacks(List<GenericStack> stacks) {
        var array = new JsonArray();
        for (var stack : stacks) array.add(stack(stack));
        return array;
    }

    private JsonObject stack(GenericStack stack) {
        var result = new JsonObject();
        icons.attach(result, stack.what());
        result.addProperty("name", text(stack.what().getDisplayName()));
        result.addProperty("amount", amount(stack.what(), stack.amount()));
        return result;
    }

    private static String text(Component component) {
        return TreeActions.plainText(component.getString());
    }

    private static String amount(AEKey key, long amount) {
        // Keep full quantities as text for fluids, custom units and counts beyond JS integer precision.
        return TreeActions.plainText(key.formatAmount(amount, AmountFormat.FULL));
    }
}

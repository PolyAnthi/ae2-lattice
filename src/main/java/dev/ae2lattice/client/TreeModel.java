package dev.ae2lattice.client;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jetbrains.annotations.Nullable;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import dev.ae2lattice.net.SnapshotData;
import dev.ae2lattice.net.SnapshotData.KeyState;
import dev.ae2lattice.net.SnapshotData.MachineState;
import dev.ae2lattice.net.SnapshotData.PatternInfo;
import dev.ae2lattice.net.SnapshotData.PatternState;
import dev.ae2lattice.net.SnapshotData.Target;

/** Client-side graph of the running job: one node per pattern (step), plus leaf nodes for raw materials. */
public final class TreeModel {
    public static final int NODE_W = 120, NODE_H = 30, CHIP_H = 12, COL_W = 185, ROW_H = 56;
    public static final int OUTPUT_ROW_H = 24;

    public enum Status { DONE, AVAILABLE, SCHEDULED, QUEUED, CRAFTING, STALLED }

    public static final class Node {
        public final AEKey key;
        public final int patternId; // -1 = raw material
        public float x, y;
        int rank = -1;
        public final List<Edge> in = new ArrayList<>();
        public final List<Edge> out = new ArrayList<>();
        /** Secondary outputs actually connected to consumers (or requested as the job output). */
        public final List<GenericStack> secondaryOutputs = new ArrayList<>();
        public long pulseUntil;
        public boolean critical;

        Node(AEKey key, int patternId) {
            this.key = key;
            this.patternId = patternId;
        }

        public boolean isLeaf() {
            return patternId < 0;
        }

        public int height() {
            return NODE_H + secondaryOutputs.size() * OUTPUT_ROW_H;
        }

        int outputTop(AEKey output) {
            for (int i = 0; i < secondaryOutputs.size(); i++) {
                if (secondaryOutputs.get(i).what().equals(output)) return NODE_H + i * OUTPUT_ROW_H;
            }
            return 0;
        }

        AEKey outputAt(double localY) {
            int row = (int) Math.floor((localY - NODE_H) / OUTPUT_ROW_H);
            return row >= 0 && row < secondaryOutputs.size() ? secondaryOutputs.get(row).what() : key;
        }
    }

    public static final class Edge {
        public final Node from, to;
        public final AEKey key;
        public long perRun;
        public boolean critical;

        Edge(Node from, Node to, AEKey key, long perRun) {
            this.from = from;
            this.to = to;
            this.key = key;
            this.perRun = perRun;
        }
    }

    public boolean hasJob;
    public long jobUid;
    @Nullable
    public SnapshotData last;
    public long lastUpdateMs;
    public boolean layoutChanged;

    public final Map<Integer, PatternInfo> patterns = new LinkedHashMap<>();
    public final Map<Integer, PatternState> states = new HashMap<>();
    public final Map<AEKey, KeyState> keys = new HashMap<>();

    public final List<Node> nodes = new ArrayList<>();
    public final Map<Integer, Node> byPattern = new HashMap<>();
    public final List<Edge> edges = new ArrayList<>();
    @Nullable
    public Node root;
    public float minX, minY, maxX, maxY;
    @Nullable
    private Node focusedNode;
    private final Set<Node> focusedBranch = Collections.newSetFromMap(new IdentityHashMap<>());

    void clear() {
        hasJob = false;
        jobUid = 0;
        last = null;
        patterns.clear();
        states.clear();
        keys.clear();
        nodes.clear();
        byPattern.clear();
        edges.clear();
        root = null;
        focusedNode = null;
        focusedBranch.clear();
    }

    /** @return true if this is a new job (camera should re-fit) */
    boolean apply(SnapshotData d, long nowMs) {
        if (!d.hasJob) {
            boolean had = hasJob;
            clear();
            return had;
        }
        boolean newJob = d.jobUid != jobUid;
        if (newJob) {
            clear();
            jobUid = d.jobUid;
        }
        hasJob = true;
        last = d;
        lastUpdateMs = nowMs;
        if (d.structure != null) {
            patterns.clear();
            for (var p : d.structure) patterns.put(p.id(), p);
            rebuild();
            layoutChanged = true;
        }
        states.clear();
        for (var s : d.states) states.put(s.id(), primaryFirst(dev.ae2lattice.ProviderFilter.withoutProviders(s)));
        keys.clear();
        for (var k : d.keys) keys.put(k.key(), k);
        return newJob;
    }

    /** Pick once per snapshot so the chip, its hover and the chooser agree even on older servers.
     * Keep the received snapshot and the relative order of the other machines intact. */
    private static PatternState primaryFirst(PatternState step) {
        var machines = step.machines();
        if (machines.size() < 2 || (step.inMachines() == 0 && step.remainingRuns() == 0)) return step;

        var primary = step.problem();
        if (step.servedBy() == null && step.inMachines() != 0) {
            // A confirmed running recipe wins even if the machine exposes no progress timer.
            for (var m : machines) {
                if (m.state() == MachineState.WORKING && m.target() == Target.THIS_STEP) {
                    primary = m;
                    break;
                }
            }
            if (primary == null) primary = step.progressing();
        }
        if (primary == null || primary == machines.get(0)) return step;
        var ordered = new ArrayList<>(machines);
        ordered.remove(primary);
        ordered.add(0, primary);
        return new PatternState(step.id(), step.remainingRuns(), step.inMachines(), step.sinceOutputTicks(),
                List.copyOf(ordered), step.servedBy());
    }

    // ---------------------------------------------------------------------------------------------
    // graph

    private void rebuild() {
        nodes.clear();
        byPattern.clear();
        edges.clear();
        Map<AEKey, Node> producer = new HashMap<>();
        Map<AEKey, Node> leaves = new HashMap<>();

        for (var p : patterns.values()) {
            var po = p.primaryOutput();
            if (po == null) continue;
            var n = new Node(po.what(), p.id());
            nodes.add(n);
            byPattern.put(p.id(), n);
            producer.putIfAbsent(po.what(), n);
        }
        for (var p : patterns.values()) {
            var n = byPattern.get(p.id());
            if (n == null) continue;
            for (var o : p.outputs()) producer.putIfAbsent(o.what(), n);
        }
        for (var p : patterns.values()) {
            var to = byPattern.get(p.id());
            if (to == null) continue;
            Map<AEKey, Edge> merged = new LinkedHashMap<>();
            for (GenericStack in : p.inputs()) {
                Node from = producer.get(in.what());
                if (from == null || from == to) {
                    from = leaves.computeIfAbsent(in.what(), k -> {
                        var leaf = new Node(k, -1);
                        nodes.add(leaf);
                        return leaf;
                    });
                }
                var existing = merged.get(in.what());
                if (existing != null) {
                    existing.perRun += in.amount();
                    continue;
                }
                var e = new Edge(from, to, in.what(), in.amount());
                merged.put(in.what(), e);
                edges.add(e);
                from.out.add(e);
                to.in.add(e);
            }
        }

        // A job started before tracking was installed may have outputs with no recoverable recipe.
        // Keep those visible as item totals instead of inventing a producing pattern.
        if (last != null) for (var key : last.keys) {
            if (key.active() > 0 && !producer.containsKey(key.key())) {
                leaves.computeIfAbsent(key.key(), k -> {
                    var leaf = new Node(k, -1);
                    nodes.add(leaf);
                    return leaf;
                });
            }
        }

        root = null;
        if (last != null && last.finalOutput != null) {
            root = producer.get(last.finalOutput.what());
            if (root == null) {
                root = leaves.computeIfAbsent(last.finalOutput.what(), k -> {
                    var leaf = new Node(k, -1);
                    nodes.add(leaf);
                    return leaf;
                });
            }
        }
        for (var n : byPattern.values()) {
            Set<AEKey> used = new LinkedHashSet<>();
            for (var edge : n.out) used.add(edge.key);
            if (n == root && last != null && last.finalOutput != null) used.add(last.finalOutput.what());
            var outputs = new LinkedHashMap<AEKey, Long>();
            for (var output : patterns.get(n.patternId).outputs()) {
                if (!output.what().equals(n.key) && used.contains(output.what())) {
                    outputs.merge(output.what(), output.amount(), Long::sum);
                }
            }
            outputs.forEach((key, amount) -> n.secondaryOutputs.add(new GenericStack(key, amount)));
        }
        layout();
        // Snapshots replace node objects, but pattern IDs (and raw-material keys) identify the same step.
        if (focusedNode != null) {
            focusedNode = focusedNode.isLeaf() ? leaves.get(focusedNode.key) : byPattern.get(focusedNode.patternId);
        }
        rebuildFocus();
    }

    @Nullable
    public Node focusedNode() {
        return focusedNode;
    }

    /** Select a step and its complete upstream branch; null restores the full graph. */
    boolean focus(@Nullable Node node) {
        if (node == focusedNode || (node != null && !nodes.contains(node))) return false;
        focusedNode = node;
        rebuildFocus();
        return true;
    }

    private void rebuildFocus() {
        focusedBranch.clear();
        if (focusedNode == null) return;
        var pending = new ArrayDeque<Node>();
        focusedBranch.add(focusedNode);
        pending.add(focusedNode);
        while (!pending.isEmpty()) {
            for (var edge : pending.remove().in) {
                if (focusedBranch.add(edge.from)) pending.add(edge.from);
            }
        }
    }

    boolean visible(Node node) {
        return focusedNode == null || focusedBranch.contains(node);
    }

    boolean visible(Edge edge) {
        return visible(edge.from) && visible(edge.to);
    }

    /** Hit testing uses exactly the cards that are drawn, excluding their separate machine chips. */
    @Nullable
    Node nodeAt(double x, double y) {
        for (var node : nodes) {
            if (!visible(node)) continue;
            int nx = Math.round(node.x), ny = Math.round(node.y);
            if (x >= nx && x < nx + NODE_W && y >= ny && y < ny + node.height()) return node;
        }
        return null;
    }

    private void layout() {
        if (nodes.isEmpty()) return;
        assignRanks();

        int maxRank = nodes.stream().mapToInt(n -> n.rank).max().orElse(0);
        Map<Integer, List<Node>> byRank = new HashMap<>();
        for (var n : nodes) byRank.computeIfAbsent(n.rank, k -> new ArrayList<>()).add(n);

        Map<Node, Float> placedY = new IdentityHashMap<>();
        for (int r = 0; r <= maxRank; r++) {
            var list = byRank.getOrDefault(r, List.of());
            record Desired(Node n, float d) {}
            var ds = new ArrayList<Desired>();
            for (var n : list) {
                float sum = 0;
                int cnt = 0;
                for (var e : n.out) {
                    var y = placedY.get(e.to);
                    if (y != null) {
                        sum += y;
                        cnt++;
                    }
                }
                ds.add(new Desired(n, cnt > 0 ? sum / cnt : 0));
            }
            ds.sort(Comparator.comparingDouble(Desired::d));
            float prev = Float.NEGATIVE_INFINITY;
            float[] ys = new float[ds.size()];
            float shift = 0;
            for (int i = 0; i < ds.size(); i++) {
                ys[i] = Math.max(ds.get(i).d, prev + ROW_H);
                prev = ys[i] + ds.get(i).n.height() - NODE_H;
                shift += ds.get(i).d - ys[i];
            }
            if (!ds.isEmpty()) shift /= ds.size();
            for (int i = 0; i < ds.size(); i++) {
                var n = ds.get(i).n;
                n.y = ys[i] + shift;
                n.x = (maxRank - n.rank) * COL_W;
                placedY.put(n, n.y);
            }
        }
        minX = minY = Float.MAX_VALUE;
        maxX = maxY = -Float.MAX_VALUE;
        for (var n : nodes) {
            minX = Math.min(minX, n.x);
            minY = Math.min(minY, n.y);
            maxX = Math.max(maxX, n.x + NODE_W);
            maxY = Math.max(maxY, n.y + n.height() + CHIP_H);
        }
    }

    /**
     * Recycled ingredients/byproducts can make the inferred recipe graph cyclic. Rank its strongly connected
     * components instead of repeatedly increasing the ranks around each loop: that used to leave enormous
     * empty gaps between cards. Cards in a loop share a column; every recipe and edge remains visible.
     */
    private void assignRanks() {
        // Iterative postorder and reverse traversal (Kosaraju) also handle very deep crafting graphs.
        Set<Node> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        var finished = new ArrayList<Node>();
        record Visit(Node node, boolean exiting) {}
        var visits = new ArrayDeque<Visit>();
        for (var start : nodes) {
            if (visited.contains(start)) continue;
            visits.push(new Visit(start, false));
            while (!visits.isEmpty()) {
                var visit = visits.pop();
                var node = visit.node();
                if (visit.exiting()) {
                    finished.add(node);
                } else if (visited.add(node)) {
                    visits.push(new Visit(node, true));
                    for (var edge : node.out) {
                        if (!visited.contains(edge.to)) visits.push(new Visit(edge.to, false));
                    }
                }
            }
        }

        var groups = new ArrayList<RankGroup>();
        Map<Node, RankGroup> membership = new IdentityHashMap<>();
        var pending = new ArrayDeque<Node>();
        for (int i = finished.size() - 1; i >= 0; i--) {
            var start = finished.get(i);
            if (membership.containsKey(start)) continue;
            var group = new RankGroup();
            groups.add(group);
            membership.put(start, group);
            pending.push(start);
            while (!pending.isEmpty()) {
                var node = pending.pop();
                group.nodes.add(node);
                for (var edge : node.in) {
                    if (membership.putIfAbsent(edge.from, group) == null) pending.push(edge.from);
                }
            }
        }

        // The component graph is acyclic. Work from consumers towards their suppliers, once per edge.
        for (var edge : edges) {
            var supplier = membership.get(edge.from);
            var consumer = membership.get(edge.to);
            if (supplier != consumer && supplier.consumers.add(consumer)) consumer.suppliers.add(supplier);
        }
        var ready = new ArrayDeque<RankGroup>();
        for (var group : groups) {
            group.remainingConsumers = group.consumers.size();
            if (group.remainingConsumers == 0) {
                group.rank = group == membership.get(root) ? 0 : 1;
                ready.add(group);
            }
        }
        while (!ready.isEmpty()) {
            var consumer = ready.remove();
            for (var node : consumer.nodes) node.rank = consumer.rank;
            for (var supplier : consumer.suppliers) {
                supplier.rank = Math.max(supplier.rank, consumer.rank + 1);
                if (--supplier.remainingConsumers == 0) ready.add(supplier);
            }
        }
    }

    private static final class RankGroup {
        final List<Node> nodes = new ArrayList<>();
        final Set<RankGroup> consumers = new LinkedHashSet<>();
        final List<RankGroup> suppliers = new ArrayList<>();
        int remainingConsumers, rank;
    }

    // ---------------------------------------------------------------------------------------------
    // status helpers

    public Status status(Node n) {
        var ks = keys.get(n.key);
        if (n.isLeaf()) {
            if (n == root && last != null && last.remainingAmount > 0) return Status.SCHEDULED;
            if (ks != null && ks.active() > 0) return Status.CRAFTING;
            if (ks != null && ks.stored() > 0) return Status.AVAILABLE;
            if ((ks != null && ks.pending() > 0) || consumersHaveRunsLeft(n)) return Status.SCHEDULED;
            return Status.DONE;
        }
        var s = states.get(n.patternId);
        // A secondary fault remains visible in the tooltip and chooser while another machine works.
        if (hasProblem(s) && s.machines().get(0).state().problem) return Status.STALLED;
        if (s != null && s.inMachines() > 0 && isQueued(s)) return Status.QUEUED;
        if (s != null && s.inMachines() != 0) return Status.CRAFTING;
        if (s != null && s.remainingRuns() > 0) return Status.SCHEDULED;
        if (ks != null && ks.stored() > 0) return Status.AVAILABLE;
        return Status.DONE;
    }

    @Nullable
    public PatternState state(Node n) {
        return n.isLeaf() ? null : states.get(n.patternId);
    }

    /** Recipe-specific count from the server, or -1 if its pre-tracking history is unavailable. */
    public long inMachines(Node n) {
        if (n.isLeaf()) {
            var ks = keys.get(n.key);
            return ks == null ? 0 : ks.active();
        }
        var s = state(n);
        return s == null ? 0 : s.inMachines();
    }

    /** Output units still to dispatch for this recipe; leaves use the CPU's item totals. */
    public long pendingOutput(Node n) {
        if (n.isLeaf()) {
            var ks = keys.get(n.key);
            return ks == null ? 0 : ks.pending();
        }
        var pattern = patterns.get(n.patternId);
        var s = state(n);
        if (pattern == null || s == null) return 0;
        // Multiple recipes can produce the same item, so its CPU-wide pending count is not this step's.
        long perRun = 0;
        for (var output : pattern.outputs()) {
            if (n.key.equals(output.what())) perRun += output.amount();
        }
        return perRun * s.remainingRuns();
    }

    public long remainingNeed(Edge e) {
        var s = state(e.to);
        return s == null ? 0 : e.perRun * s.remainingRuns();
    }

    /** Missing encoded inputs for ONE dispatch, compared with this CPU's ready inventory.
     * null means the snapshot lacks the input/count information; in-flight stock is not ready stock. */
    @Nullable
    public List<GenericStack> missingInputs(Node n) {
        var pattern = patterns.get(n.patternId);
        var step = state(n);
        if (pattern == null || step == null || step.remainingRuns() <= 0) return null;
        var required = new LinkedHashMap<AEKey, Long>();
        try {
            for (var input : pattern.inputs()) {
                if (input.amount() <= 0) return null;
                required.merge(input.what(), input.amount(), Math::addExact);
            }
        } catch (ArithmeticException overflow) {
            return null;
        }
        var missing = new ArrayList<GenericStack>();
        for (var input : required.entrySet()) {
            var stock = keys.get(input.getKey());
            if (stock == null) return null;
            long shortfall = input.getValue() - Math.max(0, stock.stored());
            if (shortfall > 0) missing.add(new GenericStack(input.getKey(), shortfall));
        }
        return missing;
    }

    /** The display can omit provider entries, but retain the raw snapshot to explain an empty chip. */
    public boolean onlyProvidersReported(Node n) {
        var shown = state(n);
        if (last == null || shown == null || !shown.machines().isEmpty()) return false;
        for (var received : last.states) {
            if (received.id() == n.patternId) return !received.machines().isEmpty();
        }
        return false;
    }

    /** An edge is "live" while the consuming step still has work scheduled or out in machines. */
    public boolean edgeLive(Edge e) {
        var s = state(e.to);
        return s != null && (s.remainingRuns() > 0 || s.inMachines() != 0);
    }

    /** For raw materials: does a step that uses it still have runs AE2 hasn't handed out yet? */
    public boolean consumersHaveRunsLeft(Node leaf) {
        for (var e : leaf.out) {
            var s = state(e.to);
            if (s != null && s.remainingRuns() > 0) return true;
        }
        return false;
    }

    /** For raw materials: is a step that uses it still working on what it was given? */
    public boolean consumersStillWorking(Node leaf) {
        for (var e : leaf.out) {
            var s = state(e.to);
            if (s != null && s.inMachines() != 0) return true;
        }
        return false;
    }

    /**
     * The step's items are in its machine(s), but every machine that tells us what it's running is running a
     * different step's recipe - so this step is waiting its turn, not being processed.
     */
    public boolean isQueued(PatternState s) {
        boolean anyKnown = false;
        for (var m : s.machines()) {
            if (m.target() == SnapshotData.Target.THIS_STEP) return false;
            if (m.target() == SnapshotData.Target.UNKNOWN) return false;
            anyKnown = true; // OTHER
        }
        return anyKnown;
    }

    /** A step has a problem only if one of its machines says so AND the step still has work. */
    public boolean hasProblem(@Nullable PatternState s) {
        return s != null && (s.inMachines() != 0 || s.remainingRuns() > 0) && s.problem() != null;
    }

    public boolean anyProblem() {
        for (var s : states.values()) if (hasProblem(s)) return true;
        return false;
    }
}

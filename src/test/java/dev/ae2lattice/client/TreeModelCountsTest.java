package dev.ae2lattice.client;

import java.util.List;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import dev.ae2lattice.TestKey;
import dev.ae2lattice.net.SnapshotData;
import dev.ae2lattice.net.SnapshotData.KeyState;
import dev.ae2lattice.net.SnapshotData.MachineInfo;
import dev.ae2lattice.net.SnapshotData.MachineState;
import dev.ae2lattice.net.SnapshotData.PatternInfo;
import dev.ae2lattice.net.SnapshotData.PatternState;
import dev.ae2lattice.net.SnapshotData.Target;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class TreeModelCountsTest {
    @Test
    public void freezerTimerDoesNotAdvanceTheViewedCpusUndispatchedTitanium() {
        var model = new TreeModel();
        var key = new TestKey();
        var data = snapshot(key, 54, 0, 0, 0);
        data.structure = List.of(new PatternInfo(1, List.of(new GenericStack(key, 1)), List.of()));
        var freezer = machine(1, MachineState.WORKING, Target.OTHER, 72);
        data.states.set(0, new PatternState(1, 54, 0, 0, List.of(freezer), null));
        model.apply(data, 0);
        var step = model.byPattern.get(1);
        assertEquals("busy 50%", TreeActions.otherWorkStatus(freezer, model.inMachines(step)));
        assertEquals(TreeModel.Status.SCHEDULED, model.status(step));
        assertEquals(54, model.pendingOutput(step));
        assertNull(model.state(step).progressing());
        assertEquals("busy", TreeActions.otherWorkStatus(machine(2, MachineState.WORKING, Target.OTHER, 0), 0));
        assertEquals("queued", TreeActions.otherWorkStatus(freezer, 1));
    }

    @Test
    public void primaryFollowsTheRunningRecipeAcrossSnapshotsWithoutChangingTheReceivedOrder() {
        var model = new TreeModel();
        var key = new TestKey();
        var data = snapshot(key, 5, 0, 4, 0);
        data.structure = List.of(new PatternInfo(1, List.of(new GenericStack(key, 1)), List.of()));
        var idle = machine(1, MachineState.IDLE, Target.UNKNOWN, 0);
        var busy = machine(2, MachineState.WORKING, Target.OTHER, 100);
        var active = machine(3, MachineState.WORKING, Target.THIS_STEP, 200);
        var received = List.of(idle, busy, active);
        data.states.set(0, new PatternState(1, 5, 4, 10, received, null));
        model.apply(data, 0);
        var node = model.byPattern.get(1);
        var shown = model.state(node);
        assertEquals(List.of(active, idle, busy), shown.machines());
        assertSame(active, shown.progressing());
        assertSame(received, model.last.states.get(0).machines());
        assertEquals(4, model.inMachines(node));
        assertEquals(5, model.pendingOutput(node));

        var next = snapshot(key, 4, 0, 4, 0);
        var switched = machine(2, MachineState.WORKING, Target.THIS_STEP, 80);
        next.states.set(0, new PatternState(1, 4, 4, 0,
                List.of(idle, switched, machine(3, MachineState.WORKING, Target.OTHER, 200)), null));
        model.apply(next, 1);
        assertSame(switched, model.state(node).machines().get(0));
        assertSame(switched, model.state(node).progressing());
    }

    @Test
    public void confirmedMachineWithoutATimerWinsOverUncertainProgressAndSecondaryFaults() {
        var model = new TreeModel();
        var key = new TestKey();
        var data = snapshot(key, 0, 0, 1, 0);
        data.structure = List.of(new PatternInfo(1, List.of(new GenericStack(key, 1)), List.of()));
        var unknown = machine(1, MachineState.WORKING, Target.UNKNOWN, 100);
        var stopped = machine(2, MachineState.SUSPENDED, Target.OTHER, 0);
        var active = machine(3, MachineState.WORKING, Target.THIS_STEP, 0);
        data.states.set(0, new PatternState(1, 0, 1, 0, List.of(unknown, stopped, active), null));
        model.apply(data, 0);
        var node = model.byPattern.get(1);
        assertSame(active, model.state(node).machines().get(0));
        assertEquals(TreeModel.Status.CRAFTING, model.status(node));
        assertTrue(model.anyProblem());
        assertSame(stopped, model.state(node).problem());

        data.states.set(0, new PatternState(1, 0, 1, 0, List.of(unknown, stopped), null));
        model.apply(data, 1);
        assertSame(stopped, model.state(node).machines().get(0));
        assertEquals(TreeModel.Status.STALLED, model.status(node));
    }

    @Test
    public void primaryRespectsDispatchAndCpuOwnershipAndKeepsTheFirstOfTwoMatches() {
        var model = new TreeModel();
        var data = snapshot(new TestKey(), 1, 0, 0, 0);
        var idle = machine(1, MachineState.IDLE, Target.UNKNOWN, 0);
        var first = machine(2, MachineState.WORKING, Target.THIS_STEP, 100);
        var second = machine(3, MachineState.WORKING, Target.THIS_STEP, 200);
        var machines = List.of(idle, first, second);
        data.states.set(0, new PatternState(1, 1, 0, 0, machines, null));
        model.apply(data, 0);
        assertSame(idle, model.states.get(1).machines().get(0));
        data.states.set(0, new PatternState(1, 1, 2, 0, machines, Component.literal("CPU 2")));
        model.apply(data, 1);
        assertSame(idle, model.states.get(1).machines().get(0));
        data.states.set(0, new PatternState(1, 1, -1, 0, machines, null));
        model.apply(data, 2);
        assertEquals(List.of(first, idle, second), model.states.get(1).machines());
    }

    private static MachineInfo machine(int x, MachineState state, Target target, int duration) {
        return new MachineInfo(new BlockPos(x, 64, 0), ResourceLocation.fromNamespaceAndPath("minecraft", "overworld"),
                null, Component.literal("Machine " + x), state, duration / 2, duration, null,
                target, null, List.of(), List.of(), null);
    }

    @Test
    public void toDoCardRetainsBusyMachineAndItsActualRecipeWithoutClaimingItsProgress() {
        var key = new TestKey();
        var input = new TestKey();
        var data = snapshot(key, 5, 0, 0, 0);
        data.structure = List.of(new PatternInfo(1, List.of(new GenericStack(key, 2)), List.of(new GenericStack(input, 3))));
        data.keys.add(new KeyState(input, 0, 0, 15));
        var recipeId = new ResourceLocation("gtceu", "another_recipe");
        var machine = new SnapshotData.MachineInfo(BlockPos.ZERO, new ResourceLocation("minecraft", "overworld"),
                null, Component.literal("Advanced Mixer"), SnapshotData.MachineState.WORKING, 50, 100, null,
                SnapshotData.Target.OTHER, null, List.of(), List.of(), recipeId);
        var step = new PatternState(1, 5, 0, 0, List.of(machine), null);
        data.states.set(0, step);
        var model = new TreeModel();
        model.apply(data, 0);
        var node = model.byPattern.get(1);
        assertEquals(TreeModel.Status.SCHEDULED, model.status(node));
        assertEquals(10, model.pendingOutput(node));
        assertEquals(List.of(new GenericStack(input, 3)), model.missingInputs(node));
        assertSame(machine, model.state(node).machines().get(0));
        assertEquals(recipeId, model.state(node).machines().get(0).recipeId());
        assertFalse(machine.workingOnThisStep(0));
        assertNull(model.state(node).progressing());
    }

    @Test
    public void recipesSharingAnOutputHaveSeparatePendingAndInMachineCounts() {
        var key = new TestKey();
        var model = new TreeModel();
        var data = snapshot(key, 5, 20, 4, 7);
        data.structure = List.of(
                new PatternInfo(1, List.of(new GenericStack(key, 2)), List.of()),
                new PatternInfo(2, List.of(new GenericStack(key, 1)), List.of()));
        model.apply(data, 0);
        var first = model.byPattern.get(1);
        var second = model.byPattern.get(2);
        assertEquals(10, model.pendingOutput(first));
        assertEquals(20, model.pendingOutput(second));
        assertEquals(4, model.inMachines(first));
        assertEquals(7, model.inMachines(second));

        model.apply(snapshot(key, 0, 20, 0, 7), 1);
        assertEquals(0, model.pendingOutput(first));
        assertEquals(0, model.inMachines(first));
        assertEquals(TreeModel.Status.DONE, model.status(first));
        assertEquals(20, model.pendingOutput(second));
        assertEquals(7, model.inMachines(second));
        assertEquals(TreeModel.Status.CRAFTING, model.status(second));
        assertEquals(7, model.inMachines(new TreeModel.Node(key, -1)));
    }

    @Test
    public void missingHistoryRemainsUnknownInsteadOfShowingDoneOrBorrowingTheItemTotal() {
        var key = new TestKey();
        var model = new TreeModel();
        var data = snapshot(key, 0, 0, -1, 7);
        data.structure = List.of(new PatternInfo(1, List.of(new GenericStack(key, 1)), List.of()));
        model.apply(data, 0);
        var node = model.byPattern.get(1);
        assertEquals(-1, model.inMachines(node));
        assertEquals(TreeModel.Status.CRAFTING, model.status(node));
    }

    @Test
    public void fullyDispatchedLegacyJobShowsAnItemNodeWithoutInventingARecipe() {
        var key = new TestKey();
        var model = new TreeModel();
        var data = new SnapshotData();
        data.hasJob = true;
        data.jobUid = 1;
        data.structure = List.of();
        data.finalOutput = new GenericStack(key, 10);
        data.keys.add(new KeyState(key, 0, 10, 0));
        model.apply(data, 0);
        assertEquals(1, model.nodes.size());
        assertEquals(-1, model.root.patternId);
        assertEquals(10, model.inMachines(model.root));
    }

    @Test
    public void pendingOutputUsesBatchAmountsAndExcludesUnrelatedByproducts() {
        var key = new TestKey();
        var other = new TestKey();
        var model = new TreeModel();
        var data = snapshot(key, 3_000_000_000L, 0, 0, 0);
        data.structure = List.of(new PatternInfo(1,
                List.of(new GenericStack(key, 2), new GenericStack(other, 9)), List.of()));
        model.apply(data, 0);
        assertEquals(6_000_000_000L, model.pendingOutput(model.byPattern.get(1)));
    }

    private static SnapshotData snapshot(AEKey key, long firstRuns, long secondRuns, long firstActive, long secondActive) {
        var data = new SnapshotData();
        data.hasJob = true;
        data.jobUid = 1;
        data.finalOutput = new GenericStack(key, 30);
        data.states.add(new PatternState(1, firstRuns, firstActive, 0, List.of(), null));
        data.states.add(new PatternState(2, secondRuns, secondActive, 0, List.of(), null));
        data.keys.add(new KeyState(key, 0, Math.max(0, firstActive) + secondActive, firstRuns * 2 + secondRuns));
        return data;
    }
}

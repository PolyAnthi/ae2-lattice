package dev.ae2lattice.client;

import java.util.List;
import appeng.api.stacks.GenericStack;
import dev.ae2lattice.TestKey;
import dev.ae2lattice.net.SnapshotData;
import dev.ae2lattice.net.SnapshotData.KeyState;
import dev.ae2lattice.net.SnapshotData.PatternInfo;
import dev.ae2lattice.net.SnapshotData.PatternState;
import org.junit.Test;
import static org.junit.Assert.*;

public class InputReadinessTest {
    @Test
    public void nextCraftCountsDistinctShortInputsAndDoesNotTreatInFlightStockAsReady() {
        var steel = new TestKey();
        var bronze = new TestKey();
        var crystal = new TestKey();
        var coke = new TestKey();
        var model = model(200, List.of(new GenericStack(steel, 3), new GenericStack(bronze, 2),
                new GenericStack(crystal, 2), new GenericStack(coke, 2)),
                new KeyState(steel, 3, 0, 597), new KeyState(bronze, 1, 100, 300),
                new KeyState(crystal, 0, 400, 0), new KeyState(coke, 2, 0, 398));
        assertEquals(List.of(new GenericStack(bronze, 1), new GenericStack(crystal, 2)), model.missingInputs(model.root));
        assertEquals(TreeModel.Status.SCHEDULED, model.status(model.root));
    }

    @Test
    public void repeatedInputSlotsShareOneStockBalanceAndOneIngredientCount() {
        var item = new TestKey();
        var fluid = new TestKey();
        var model = model(8, List.of(new GenericStack(item, 3), new GenericStack(item, 4), new GenericStack(fluid, 1000)),
                new KeyState(item, 5, 0, 0), new KeyState(fluid, 750, 0, 0));
        assertEquals(List.of(new GenericStack(item, 2), new GenericStack(fluid, 250)), model.missingInputs(model.root));
    }

    @Test
    public void readyInputsDoNotInventAWaitForAMachineThatWasNotReported() {
        var item = new TestKey();
        var model = model(20, List.of(new GenericStack(item, 3)), new KeyState(item, 3, 0, 57));
        assertTrue(model.missingInputs(model.root).isEmpty());
        assertTrue(model.state(model.root).machines().isEmpty());
        assertFalse(model.onlyProvidersReported(model.root));
        var noInputs = model(1, List.of());
        assertTrue(noInputs.missingInputs(noInputs.root).isEmpty());
    }

    @Test
    public void absentCountsAreUnknownAndCompletedStepsDoNotClaimToBeWaiting() {
        var item = new TestKey();
        var incomplete = model(5, List.of(new GenericStack(item, 3)));
        assertNull(incomplete.missingInputs(incomplete.root));
        var complete = model(0, List.of(new GenericStack(item, 3)), new KeyState(item, 0, 0, 0));
        assertNull(complete.missingInputs(complete.root));
        assertNull(incomplete.missingInputs(new TreeModel.Node(item, -1)));
    }

    @Test
    public void largeAmountsRemainExactAndAnOverflowCannotCreateAFalseReadiness() {
        var item = new TestKey();
        var large = model(2, List.of(new GenericStack(item, Long.MAX_VALUE)), new KeyState(item, Long.MAX_VALUE - 2, 0, 0));
        assertEquals(List.of(new GenericStack(item, 2)), large.missingInputs(large.root));
        var overflow = model(1, List.of(new GenericStack(item, Long.MAX_VALUE), new GenericStack(item, 1)),
                new KeyState(item, 0, 0, 0));
        assertNull(overflow.missingInputs(overflow.root));
    }

    private static TreeModel model(long runs, List<GenericStack> inputs, KeyState... stock) {
        var output = new TestKey();
        var data = new SnapshotData();
        data.hasJob = true;
        data.jobUid = 1;
        data.finalOutput = new GenericStack(output, 200);
        data.structure = List.of(new PatternInfo(1, List.of(new GenericStack(output, 1)), inputs));
        data.states = List.of(new PatternState(1, runs, 0, 0, List.of(), null));
        data.keys = List.of(stock);
        var model = new TreeModel();
        model.apply(data, 0);
        return model;
    }
}

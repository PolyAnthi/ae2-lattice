package dev.ae2lattice.client;

import java.util.List;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.AmountFormat;
import appeng.api.stacks.GenericStack;
import appeng.client.gui.me.crafting.CraftingCPUScreen;
import appeng.menu.me.crafting.CraftingStatus;
import appeng.menu.me.crafting.CraftingStatusEntry;
import appeng.menu.me.crafting.CraftingStatusMenu;
import dev.ae2lattice.TestKey;
import dev.ae2lattice.net.SnapshotData;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.junit.Test;

import static org.junit.Assert.*;

public class WebSnapshotTest {
    private final WebSnapshot snapshot = new WebSnapshot();

    private static AEKey named(String name) {
        return new TestKey() {
            @Override protected Component computeDisplayName() { return Component.literal(name); }
            @Override public String formatAmount(long amount, AmountFormat format) {
                if (format == AmountFormat.SLOT) return amount + "u";
                assertEquals(AmountFormat.FULL, format);
                return Long.toString(amount);
            }
        };
    }

    @Test
    public void browserUsesClientLayoutAndRetainsPatternsAcrossProtocolNineDeltas() {
        var input = named("Dust");
        var key = named("\u00a7bCircuit");
        var job = new SnapshotData();
        job.hasJob = true;
        job.jobUid = Long.MAX_VALUE;
        job.finalOutput = new GenericStack(key, 64);
        job.remainingAmount = 32;
        job.startItems = 100;
        job.remainingItems = 45;
        job.structure = List.of(new SnapshotData.PatternInfo(3, List.of(new GenericStack(key, 2)),
                List.of(new GenericStack(input, 4), new GenericStack(input, 3))));
        job.keys.add(new SnapshotData.KeyState(input, 2, 10, 0));
        var other = machine(SnapshotData.Target.OTHER);
        job.states.add(new SnapshotData.PatternState(3, 10, 8, 5, List.of(other), null));
        var model = new TreeModel();
        model.apply(job, 10);
        var first = snapshot.tree(model, false);
        assertEquals("32", first.get("completed").getAsString());
        assertEquals("tree", first.get("state").getAsString());
        assertEquals(Long.toString(Long.MAX_VALUE), first.get("job").getAsString());
        assertEquals(0.55, first.get("progress").getAsDouble(), 1e-6);
        var step = first.getAsJsonArray("nodes").get(0).getAsJsonObject();
        assertEquals("Circuit", step.get("name").getAsString());
        assertEquals("20", step.get("pending").getAsString());
        assertEquals("8", step.get("active").getAsString());
        assertEquals("QUEUED", step.get("status").getAsString());
        assertEquals("5", step.getAsJsonArray("missing").get(0).getAsJsonObject().get("amount").getAsString());
        assertFalse(step.getAsJsonArray("machines").get(0).getAsJsonObject().has("progress"));
        assertEquals(1, first.getAsJsonArray("edges").size());
        var edge = first.getAsJsonArray("edges").get(0).getAsJsonObject();
        assertEquals("7", edge.get("amount").getAsString());
        assertEquals("70", edge.get("needed").getAsString());
        assertEquals("70u", edge.get("label").getAsString());
        assertEquals(step.get("id"), edge.get("to"));

        job.structure = null;
        job.states.set(0, new SnapshotData.PatternState(3, 0, -1, 0, List.of(machine(SnapshotData.Target.THIS_STEP)), null));
        model.apply(job, 20);
        var second = snapshot.tree(model, true);
        assertTrue(second.get("suspended").getAsBoolean());
        var updated = second.getAsJsonArray("nodes").get(0).getAsJsonObject();
        assertEquals(step.get("inputs"), updated.get("inputs"));
        assertEquals("Unknown", updated.get("active").getAsString());
        assertEquals(0.25, updated.getAsJsonArray("machines").get(0).getAsJsonObject().get("progress").getAsDouble(), 0);
        assertEquals("8", step.get("active").getAsString());
    }

    private static SnapshotData.MachineInfo machine(SnapshotData.Target target) {
        return new SnapshotData.MachineInfo(BlockPos.ZERO, new ResourceLocation("minecraft:overworld"),
                null, Component.literal("Inscriber"), SnapshotData.MachineState.WORKING, 25, 100,
                null, target, null, List.of(), List.of(), null);
    }

    @Test
    public void clientWithoutServerLatticeCanUseAe2MergedCountsAndCpuSummaries() throws Exception {
        assertEquals(CraftingStatus.class, CraftingCPUScreen.class.getDeclaredField("status").getType());
        var key = named("Crystal");
        var status = new CraftingStatus(true, 123_000_000_000L, 8, 32, List.of(
                new CraftingStatusEntry(7, key, Long.MAX_VALUE, 42, 17),
                new CraftingStatusEntry(8, key, 0, 0, 0)));
        var page = snapshot.grid(status);
        assertEquals("grid", page.get("state").getAsString());
        assertFalse(page.has("edges"));
        assertEquals(1, page.getAsJsonArray("nodes").size());
        var item = page.getAsJsonArray("nodes").get(0).getAsJsonObject();
        assertEquals("Crystal", item.get("name").getAsString());
        assertEquals(Long.toString(Long.MAX_VALUE), item.get("stored").getAsString());
        assertEquals("42", item.get("active").getAsString());
        assertEquals("17", item.get("pending").getAsString());
        assertFalse(item.has("machines"));
        assertFalse(item.has("inputs"));
        snapshot.addCpus(page, List.of(new CraftingStatusMenu.CraftingCpuListEntry(
                3, 1024, 2, null, null, new GenericStack(key, 3), .5f, 23_000_000_000L)), 3);
        assertEquals("CPU #3", page.getAsJsonArray("cpus").get(0).getAsJsonObject().get("name").getAsString());
        assertEquals("Crystal", page.getAsJsonObject("output").get("name").getAsString());
        assertEquals(.5, page.get("progress").getAsDouble(), 0);
        assertEquals(2, page.getAsJsonArray("cpus").get(0).getAsJsonObject().get("coProcessors").getAsInt());
        assertEquals("idle", snapshot.grid(CraftingStatus.EMPTY).get("state").getAsString());
    }

    @Test
    public void losingTheJobNeverExportsTheOldGraph() {
        var finished = new SnapshotData.Finished(12, false, new GenericStack(named("Quartz"), 8), 3,
                30_000_000_000L, 2, 3, List.of());
        var page = snapshot.empty(SnapshotData.EMPTY_NO_JOB, finished);
        assertEquals("cancelled", page.get("state").getAsString());
        assertEquals("3", page.get("remaining").getAsString());
        assertFalse(page.has("nodes"));
        assertEquals("unselected", snapshot.empty(SnapshotData.EMPTY_NO_CPU, null).get("state").getAsString());
        assertEquals("idle", snapshot.empty(SnapshotData.EMPTY_NO_JOB, null).get("state").getAsString());
    }

    @Test
    public void spriteTintUsesForgeRgbAndPreservesNativeImageAlpha() {
        assertEquals(0x80706050, WebIcons.tinted(0x80ffffff, 0x506070));
        assertEquals(0x40128943, WebIcons.tinted(0x40128943, -1));
        assertEquals(0x40000043, WebIcons.tinted(0x40128943, 0xff0000));
    }

    @Test
    public void byproductLinksLeaveTheCorrectRowOnTheSharedRecipe() {
        var primary = named("Iron");
        var extra = named("Dust");
        var result = named("Plate");
        var data = new SnapshotData();
        data.hasJob = true;
        data.jobUid = 15;
        data.finalOutput = new GenericStack(result, 2);
        data.structure = List.of(new SnapshotData.PatternInfo(1,
                List.of(new GenericStack(primary, 4), new GenericStack(extra, 2)), List.of()),
                new SnapshotData.PatternInfo(2, List.of(data.finalOutput), List.of(new GenericStack(extra, 1))));
        var model = new TreeModel();
        model.apply(data, 0);
        var page = snapshot.tree(model, false);
        var node = page.getAsJsonArray("nodes").get(0).getAsJsonObject();
        var product = node.getAsJsonArray("byproducts").get(0).getAsJsonObject();
        assertEquals("Dust", product.get("name").getAsString());
        assertEquals("2", product.get("amount").getAsString());
        assertEquals(1, page.getAsJsonArray("edges").get(0).getAsJsonObject().get("row").getAsInt());
    }
}

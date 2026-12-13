package dev.ae2lattice.net;

import java.util.List;

import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class ProtocolCompatibilityTest {
    @Test
    public void waitingStepCanPreviewBusyAssemblersWithoutTakingTheirProgressOnEitherClient() {
        var data = currentSnapshot(0);
        var cables = new ResourceLocation("gtceu", "cables");
        var machines = List.of(1, 2).stream().map(x -> new SnapshotData.MachineInfo(
                new BlockPos(x, 64, 0), new ResourceLocation("minecraft", "overworld"),
                null, Component.literal("Assembler"), SnapshotData.MachineState.WORKING, x * 20, 100, null,
                SnapshotData.Target.OTHER, null, List.of(), List.of(), cables)).toList();
        data.states = List.of(new SnapshotData.PatternState(3, 1, 0, 0, machines, null));
        var buffer = emptyItemsBuffer();
        try {
            data.write(buffer);
            var old = dev.ae2lattice.net.legacy.SnapshotData.read(buffer);
            var step = old.states.get(0);
            assertEquals(1, step.remainingRuns());
            assertEquals(0, step.inMachines());
            assertEquals(2, step.machines().size());
            assertTrue(step.machines().stream().allMatch(m -> cables.equals(m.recipeId())));
            assertNull(step.progressing());
            assertEquals(0, buffer.readableBytes());
            buffer.clear();
            old.write(buffer);
            var current = SnapshotData.read(buffer);
            assertEquals(data.states, current.states);
            assertNull(current.states.get(0).progressing());
            assertEquals(0, buffer.readableBytes());
        } finally { buffer.release(); }
    }

    @Test
    public void sharedControllersKeepIndependentProgressAndOneCountAcrossOldAndNewClients() {
        var data = currentSnapshot(4);
        var machines = List.of(
                new SnapshotData.MachineInfo(new BlockPos(1, 64, 0), new ResourceLocation("minecraft", "overworld"),
                        null, Component.literal("EBF 1"), SnapshotData.MachineState.WORKING, 20, 200, null,
                        SnapshotData.Target.THIS_STEP, null, List.of(), List.of(), new ResourceLocation("gtceu", "alloy")),
                new SnapshotData.MachineInfo(new BlockPos(2, 64, 0), new ResourceLocation("minecraft", "overworld"),
                        null, Component.literal("EBF 2"), SnapshotData.MachineState.WORKING, 80, 300, null,
                        SnapshotData.Target.THIS_STEP, null, List.of(), List.of(), new ResourceLocation("gtceu", "alloy")));
        data.states = List.of(new SnapshotData.PatternState(3, 0, 4, 5, machines, null));
        var buffer = emptyItemsBuffer();
        try {
            data.write(buffer);
            var old = dev.ae2lattice.net.legacy.SnapshotData.read(buffer);
            var step = old.states.get(0);
            assertEquals(4, step.inMachines());
            assertEquals(2, step.machines().size());
            assertEquals(20, step.machines().get(0).progress());
            assertEquals(80, step.machines().get(1).progress());
            assertTrue(step.machines().stream().allMatch(machine -> machine.workingOnThisStep(step.inMachines())));
            assertEquals(0, buffer.readableBytes());
            buffer.clear();
            old.write(buffer);
            var current = SnapshotData.read(buffer);
            assertEquals(data.states, current.states);
            assertEquals(0, buffer.readableBytes());
        } finally { buffer.release(); }
    }

    @Test
    public void oldClientKeepsConfirmedBusyDestinationWithoutClaimingAnotherCpusProgress() {
        var data = currentSnapshot(3);
        var machine = new SnapshotData.MachineInfo(new BlockPos(1, 64, 2), new ResourceLocation("minecraft", "overworld"),
                null, Component.literal("Mixer"), SnapshotData.MachineState.WORKING, 50, 100, null,
                SnapshotData.Target.OTHER, null, List.of(), List.of(), new ResourceLocation("gtceu", "other_recipe"));
        data.states = List.of(new SnapshotData.PatternState(3, 5, 3, 21, List.of(machine), Component.literal("CPU 2")));
        var buffer = emptyItemsBuffer();
        try {
            data.write(buffer);
            var old = dev.ae2lattice.net.legacy.SnapshotData.read(buffer);
            var step = old.states.get(0);
            assertEquals(3, step.inMachines());
            assertEquals(1, step.machines().size());
            var decoded = step.machines().get(0);
            assertEquals(machine.pos(), decoded.pos());
            assertEquals(machine.recipeId(), decoded.recipeId());
            assertEquals(50, decoded.progress());
            assertFalse(decoded.workingOnThisStep(step.inMachines()));
            assertEquals(0, buffer.readableBytes());
            // Old-server encoding is still understood by this client, including the busy association.
            buffer.clear();
            old.write(buffer);
            var current = SnapshotData.read(buffer);
            assertEquals(machine, current.states.get(0).machines().get(0));
            assertFalse(current.states.get(0).machines().get(0).workingOnThisStep(3));
            assertEquals(0, buffer.readableBytes());
        } finally {
            buffer.release();
        }
    }

    /** Empty-item wire bytes without booting Forge's transformed item registries in this unit test. */
    private static FriendlyByteBuf emptyItemsBuffer() {
        return new FriendlyByteBuf(Unpooled.buffer()) {
            @Override public FriendlyByteBuf writeItem(ItemStack stack) {
                org.junit.Assert.assertNull(stack);
                writeBoolean(false);
                return this;
            }
            @Override public ItemStack readItem() {
                assertFalse(readBoolean());
                return null;
            }
        };
    }

    @Test
    public void oldClientDecodesNewServerSnapshotWithKnownRecipeCounts() {
        var data = currentSnapshot(12);
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            data.write(buffer);
            var old = dev.ae2lattice.net.legacy.SnapshotData.read(buffer);
            assertEquals(data.jobUid, old.jobUid);
            assertEquals(1, old.structure.size());
            assertEquals(12, old.states.get(0).inMachines());
            assertEquals(5, old.states.get(0).remainingRuns());
            assertEquals(7, old.events.get(0).amount());
            assertEquals(0, buffer.readableBytes());
        } finally {
            buffer.release();
        }
    }

    @Test
    public void oldClientGetsItsLegacyTotalInsteadOfAnUnknownCountSentinel() {
        var data = currentSnapshot(-1);
        data.states = List.of(data.states.get(0).forClient(false, 27));
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            data.write(buffer);
            var old = dev.ae2lattice.net.legacy.SnapshotData.read(buffer);
            assertEquals(27, old.states.get(0).inMachines());
            assertEquals(0, buffer.readableBytes());
        } finally {
            buffer.release();
        }
    }

    @Test
    public void capableClientsRetainUnknownCountsAndKnownCountsNeverNeedAFallback() {
        var unknown = currentSnapshot(-1).states.get(0);
        assertSame(unknown, unknown.forClient(true, 27));
        var known = currentSnapshot(12).states.get(0);
        assertSame(known, known.forClient(false, 27));
        assertEquals(0, unknown.forClient(false, 0).inMachines());
    }

    @Test
    public void newClientDecodesOldServerSnapshot() {
        var old = new dev.ae2lattice.net.legacy.SnapshotData();
        old.hasJob = true;
        old.jobUid = 123;
        old.structureVersion = 2;
        old.remainingAmount = 30;
        old.elapsedNanos = 8_000_000_000L;
        old.structure = List.of(new dev.ae2lattice.net.legacy.SnapshotData.PatternInfo(3, List.of(), List.of()));
        old.states.add(new dev.ae2lattice.net.legacy.SnapshotData.PatternState(3, 5, 40, 21, List.of(), null));
        old.events.add(new dev.ae2lattice.net.legacy.SnapshotData.Event(3, true, null, 7));
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            old.write(buffer);
            var current = SnapshotData.read(buffer);
            assertEquals(old.jobUid, current.jobUid);
            assertEquals(old.elapsedNanos, current.elapsedNanos);
            assertEquals(3, current.structure.get(0).id());
            assertEquals(40, current.states.get(0).inMachines());
            assertEquals(5, current.states.get(0).remainingRuns());
            assertEquals(7, current.events.get(0).amount());
            assertEquals(0, buffer.readableBytes());
        } finally {
            buffer.release();
        }
    }

    @Test
    public void noJobSnapshotRemainsCompatibleInBothDirections() {
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            var current = new SnapshotData();
            current.emptyReason = SnapshotData.EMPTY_NO_CPU;
            current.write(buffer);
            var old = dev.ae2lattice.net.legacy.SnapshotData.read(buffer);
            assertFalse(old.hasJob);
            assertEquals(SnapshotData.EMPTY_NO_CPU, old.emptyReason);
            assertEquals(0, buffer.readableBytes());
            buffer.clear();
            old.write(buffer);
            var decoded = SnapshotData.read(buffer);
            assertFalse(decoded.hasJob);
            assertEquals(old.emptyReason, decoded.emptyReason);
            assertEquals(0, buffer.readableBytes());
        } finally {
            buffer.release();
        }
    }

    private static SnapshotData currentSnapshot(long inMachines) {
        var data = new SnapshotData();
        data.hasJob = true;
        data.jobUid = 123;
        data.structureVersion = 2;
        data.remainingAmount = 30;
        data.elapsedNanos = 8_000_000_000L;
        data.structure = List.of(new SnapshotData.PatternInfo(3, List.of(), List.of()));
        data.states.add(new SnapshotData.PatternState(3, 5, inMachines, 21, List.of(), null));
        data.events.add(new SnapshotData.Event(3, true, null, 7));
        return data;
    }
}

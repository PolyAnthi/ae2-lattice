package dev.ae2lattice.server;

import java.util.HashMap;
import java.util.List;
import java.util.Set;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import dev.ae2lattice.TestKey;
import dev.ae2lattice.net.SnapshotData.Target;
import dev.ae2lattice.net.SnapshotData.MachineState;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;
import org.junit.Test;

import static org.junit.Assert.*;

public class MachineAssociationTest {
    private final AEKey alloy = new TestKey(), input = new TestKey(), otherInput = new TestKey(), fluid = new TestKey();

    @Test
    public void threeMixersOnSharedSubnetOnlyCountTheOneRunningThisRecipe() {
        var pattern = pattern(alloy, 1, stack(input, 2));
        var track = new PatternTrack(0, pattern, 0);
        for (int i = 0; i < 3; i++) track.addMachine(destination(i, true), null, true);
        // Merely sending ingredients into a subnet must not mark all its destinations as used.
        assertTrue(track.machines.values().stream().noneMatch(m -> m.used));
        var readings = List.of(identity(alloy, 1, stack(input, 2)),
                identity(alloy, 1, stack(otherInput, 2)), identity(new TestKey(), 1, stack(input, 2)));
        int count = 0, index = 0;
        for (var slot : track.machines.values()) {
            var reading = new MachineProbe.Reading(MachineState.WORKING, 50, 100, null, Set.of(), null,
                    List.of(), null, readings.get(index++));
            var target = SnapshotBuilder.targetOf(track, reading);
            if (slot.include(target, reading.identity() != null)) count++;
        }
        assertEquals("No +2 for unrelated destinations", 1, count);
    }

    @Test
    public void idleAndUnreadableSubnetCandidatesAreNotAssumedToMatch() {
        var slot = slot(true);
        assertFalse(slot.include(Target.UNKNOWN, false));
        assertFalse("Matching only the output item is insufficient", slot.include(Target.THIS_STEP, false));
        assertFalse(slot.include(Target.OTHER, true));
    }

    @Test
    public void confirmedAssociationKeepsIdleAndBusyPreviewsWithoutChangingCurrentRecipeTarget() {
        var slot = slot(true);
        assertTrue(slot.include(Target.THIS_STEP, true));
        assertTrue(slot.include(Target.UNKNOWN, false));
        assertTrue(slot.include(Target.OTHER, true));
        assertTrue(slot.include(Target.THIS_STEP, true));
    }

    @Test
    public void anotherCpuCanConfirmTheSamePatternAndDestinationWithoutSharingCountsOrUsage() {
        var encoded = pattern(alloy, 1, stack(input, 2));
        var peer = new JobTrack(null);
        var observed = peer.track(encoded);
        observed.addMachine(destination(1, true), null, false);
        assertTrue(observed.machines.values().iterator().next().include(Target.THIS_STEP, true));
        peer.inflight.add(observed.id, alloy, 80);
        var viewed = new JobTrack(null);
        var pending = viewed.track(encoded);
        pending.addMachine(destination(1, true), null, false);
        viewed.inflight.add(pending.id, alloy, 3);
        var index = new MachineAssociations();
        index.add(peer);
        index.inherit(pending);
        var slot = pending.machines.values().iterator().next();
        var busy = new MachineProbe.Reading(MachineState.WORKING, 50, 100, null, Set.of(), null,
                List.of(), null, identity(alloy, 1, stack(otherInput, 2)));
        assertEquals(Target.OTHER, SnapshotBuilder.targetOf(pending, busy));
        assertTrue(slot.include(Target.OTHER, true));
        assertFalse(slot.used);
        assertEquals(3, viewed.inMachines(pending));
        assertEquals(80, peer.inMachines(observed));
    }

    @Test
    public void anotherCpusUnconfirmedSubnetCandidatesDoNotBecomeExtraMachines() {
        var encoded = pattern(alloy, 1, stack(input, 2));
        var peer = new JobTrack(null);
        var observed = peer.track(encoded);
        var viewed = new PatternTrack(8, encoded, 0);
        for (int i = 0; i < 3; i++) {
            observed.addMachine(destination(i, true), null, true);
            viewed.addMachine(destination(i, true), null, false);
        }
        var first = observed.machines.values().iterator().next();
        first.include(Target.THIS_STEP, true);
        var index = new MachineAssociations();
        index.add(peer);
        index.inherit(viewed);
        assertEquals(1, viewed.machines.values().stream().filter(m -> m.include(Target.OTHER, true)).count());
    }

    @Test
    public void sharedOutputAloneDoesNotAssociateAnotherCpusMachine() {
        var peer = new JobTrack(null);
        var observed = peer.track(pattern(alloy, 1, stack(otherInput, 2)));
        observed.addMachine(destination(1, false), null, true);
        var viewed = new PatternTrack(0, pattern(alloy, 1, stack(input, 2)), 0);
        viewed.addMachine(destination(1, true), null, false);
        var index = new MachineAssociations();
        index.add(peer);
        index.inherit(viewed);
        assertFalse(viewed.machines.values().iterator().next().confirmed);
    }

    @Test
    public void inheritedEvidenceRequiresTheSameDimensionAndAnExistingRoute() {
        var encoded = pattern(alloy, 1, stack(input, 2));
        var peer = new JobTrack(null);
        var observed = peer.track(encoded);
        observed.addMachine(destination(1, false), null, true);
        observed.addMachine(destination(2, false), null, true);
        var viewed = new PatternTrack(0, encoded, 0);
        viewed.addMachine(new MachineResolver.Target(new BlockPos(1, 64, 0), dimension("the_nether"),
                null, Component.literal("Mixer"), true), null, false);
        var index = new MachineAssociations();
        index.add(peer);
        index.inherit(viewed);
        assertEquals(1, viewed.machines.size());
        assertFalse(viewed.machines.values().iterator().next().confirmed);
    }

    @Test
    public void dedicatedDispatchIsEvidenceButAnUnvisitedDedicatedPreviewIsNot() {
        var encoded = pattern(alloy, 1, stack(input, 2));
        var peer = new JobTrack(null);
        var observed = peer.track(encoded);
        observed.addMachine(destination(1, false), null, false);
        observed.addMachine(destination(2, false), null, true);
        var viewed = new PatternTrack(0, encoded, 0);
        viewed.addMachine(destination(1, true), null, false);
        viewed.addMachine(destination(2, true), null, false);
        var index = new MachineAssociations();
        index.add(peer);
        index.inherit(viewed);
        var slots = List.copyOf(viewed.machines.values());
        assertFalse(slots.get(0).confirmed);
        assertTrue(slots.get(1).confirmed);
        assertFalse(slots.get(1).used);
    }

    @Test
    public void directDedicatedMachineKeepsIdleAndBusyStatusWithoutRecipeEvidence() {
        var slot = slot(false);
        assertTrue(slot.include(Target.UNKNOWN, false));
        assertTrue(slot.include(Target.OTHER, true));
    }

    @Test
    public void unsentPatternKeepsItsDirectDestinationWhenThatMachineRunsAnotherRecipe() {
        var track = new PatternTrack(0, pattern(alloy, 1, stack(input, 2)), 0);
        // scanProviders has removed provider blocks before counting real destinations.
        for (var destination : MachineResolver.uniqueTargets(List.of(destination(1, false)))) {
            track.addMachine(destination, null, false);
        }
        var slot = track.machines.values().iterator().next();
        var reading = new MachineProbe.Reading(MachineState.WORKING, 50, 100, null, Set.of(), null,
                List.of(), new ResourceLocation("gtceu", "another_recipe"), identity(alloy, 1, stack(otherInput, 2)));
        var target = SnapshotBuilder.targetOf(track, reading);
        assertEquals(Target.OTHER, target);
        assertTrue("To-do preview must not require a dispatch or current recipe match", slot.include(target, true));
        assertFalse("Previewing a busy destination is not evidence this job used it", slot.used);
        assertFalse(slot.confirmed);
    }

    @Test
    public void waitingHullPreviewsBothBusyAssemblersButOnlyTheMatchingOneGetsCreditAfterDispatch() {
        var job = new JobTrack(null);
        var hull = job.track(pattern(alloy, 1, stack(input, 2), stack(fluid, 288)));
        RecipeType<?> assembler = new RecipeType<>() {};
        var routes = MachineResolver.resolvedTargets(List.of(direct(1, assembler), direct(2, assembler)), true);
        for (var route : MachineResolver.uniqueTargets(routes)) hull.addMachine(route, null, false);
        var slots = List.copyOf(hull.machines.values());
        assertEquals(2, slots.size());
        var cables = new MachineProbe.Reading(MachineState.WORKING, 50, 100, null, Set.of(), null,
                List.of(), new ResourceLocation("gtceu", "cables"), identity(new TestKey(), 1, stack(otherInput, 2)));
        for (var slot : slots) {
            assertEquals(Target.OTHER, SnapshotBuilder.visibleTarget(hull, slot, cables, 1, job.inMachines(hull), false));
            assertFalse(slot.confirmed);
            assertFalse(slot.used);
        }
        var peer = new PatternTrack(8, hull.details, 0);
        peer.addMachine(destination(1, true), null, false);
        var index = new MachineAssociations();
        index.add(job);
        index.inherit(peer);
        assertFalse(peer.machines.values().iterator().next().confirmed);

        for (var route : routes) hull.addMachine(route, null, true);
        job.inflight.add(hull.id, alloy, 1);
        assertTrue(slots.stream().noneMatch(slot -> slot.used));
        var makingHull = new MachineProbe.Reading(MachineState.WORKING, 2, 40, null, Set.of(), null,
                List.of(), new ResourceLocation("gtceu", "hull"), identity(alloy, 1, stack(input, 2), stack(fluid, 288)));
        assertEquals(Target.THIS_STEP, SnapshotBuilder.visibleTarget(hull, slots.get(0), makingHull, 0, 1, false));
        assertNull(SnapshotBuilder.visibleTarget(hull, slots.get(1), cables, 1, 1, false));
        assertTrue(slots.get(0).used);
        assertFalse(slots.get(1).used);
        assertEquals(1, job.inMachines(hull));
    }

    @Test
    public void dispatchedAlloyWaitsBehindAnotherRecipeOnlyOnTheMixerThatReceivedIt() {
        var glowstone = new TestKey();
        var job = new JobTrack(null);
        var recipe = pattern(alloy, 4, stack(input, 2), stack(otherInput, 1), stack(glowstone, 1));
        var track = job.track(recipe);
        RecipeType<?> mixer = new RecipeType<>() {};
        var routes = MachineResolver.resolvedTargets(List.of(direct(1, mixer), direct(2, mixer), direct(3, mixer)), true);
        var selected = routes.get(1);
        var push = new MachineResolver.DirectPush(selected.dim(), selected.pos());
        var discovery = new MachineResolver.Discovery(routes, false, push);
        track.observeRoutes(null, false, discovery);
        assertTrue(track.machines.values().stream().noneMatch(m -> m.used));
        track.observeRoutes(null, true, discovery);
        job.inflight.add(track.id, alloy, 256);
        // Re-scanning the provider must neither forget the chosen face nor claim the other two.
        track.observeRoutes(null, false, new MachineResolver.Discovery(routes, false, null));
        var readings = new HashMap<String, MachineProbe.Reading>();
        var busy = new MachineProbe.Reading(MachineState.WORKING, 15, 100, null, Set.of(), null,
                List.of(), ResourceLocation.fromNamespaceAndPath("gtceu", "another_alloy"), identity(new TestKey(), 2, stack(input, 1)));
        for (var key : track.machines.keySet()) readings.put(key, busy);
        var queued = SnapshotBuilder.visibleMachines(track, 0, job.inMachines(track), false, readings, null);
        assertEquals(1, queued.size());
        assertEquals(selected.pos(), queued.get(0).slot().pos);
        assertEquals(Target.OTHER, queued.get(0).target());
        assertSame(busy, queued.get(0).reading());
        assertFalse(queued.get(0).slot().confirmed);
        assertTrue(queued.get(0).slot().used);
        assertEquals(256, job.inMachines(track));

        var active = new MachineProbe.Reading(MachineState.WORKING, 1, 140, null, Set.of(), null,
                List.of(), null, RecipeIdentity.fromPattern(recipe));
        assertEquals(Target.THIS_STEP, SnapshotBuilder.visibleTarget(track, queued.get(0).slot(), active, 0, 256, false));
        assertTrue(queued.get(0).slot().confirmed);
        job.onReturn(alloy, 4);
        assertEquals(252, job.inMachines(track));
    }

    @Test
    public void aDispatchFaceCannotConfirmASubnetAnotherDimensionOrAnotherCpusQueue() {
        RecipeType<?> mixer = new RecipeType<>() {};
        var routes = MachineResolver.resolvedTargets(List.of(direct(1, mixer), direct(2, mixer)), true);
        var first = routes.get(0);
        var push = new MachineResolver.DirectPush(first.dim(), first.pos());
        assertFalse(push.matches(destination(1, true)));
        assertFalse(new MachineResolver.DirectPush(dimension("the_nether"), first.pos()).matches(first));
        assertFalse(push.matches(routes.get(1)));

        var recipe = pattern(alloy, 1, stack(input, 1));
        var job = new JobTrack(null);
        var track = job.track(recipe);
        track.observeRoutes(null, true, new MachineResolver.Discovery(routes, false, push));
        var peer = new PatternTrack(1, recipe, 0);
        peer.observeRoutes(null, true, new MachineResolver.Discovery(routes, false, null));
        var index = new MachineAssociations();
        index.add(job);
        index.inherit(peer);
        assertTrue(peer.machines.values().stream().noneMatch(m -> m.include(Target.OTHER, true)));
    }

    @Test
    public void directPreviewsRequireReadableMachinesAndPendingWorkWithNoOutstandingDispatch() {
        RecipeType<?> assembler = new RecipeType<>() {};
        var routes = MachineResolver.resolvedTargets(List.of(direct(1, assembler), direct(2, assembler),
                destination(3, true), destination(4, false)), true);
        var track = new PatternTrack(0, pattern(alloy, 1, stack(input, 1)), 0);
        for (var route : routes) track.addMachine(route, null, false);
        var slots = List.copyOf(track.machines.values());
        var idle = MachineProbe.Reading.of(MachineState.IDLE, 0, 0, null);
        assertEquals(Target.OTHER, SnapshotBuilder.visibleTarget(track, slots.get(0), idle, 1, 0, false));
        assertNull(SnapshotBuilder.visibleTarget(track, slots.get(0), idle, 0, 0, false));
        assertNull(SnapshotBuilder.visibleTarget(track, slots.get(0), idle, 1, -1, false));
        assertNull(SnapshotBuilder.visibleTarget(track, slots.get(0), MachineProbe.Reading.UNLOADED, 1, 0, false));
        assertNull(SnapshotBuilder.visibleTarget(track, slots.get(0), MachineProbe.Reading.UNKNOWN, 1, 0, false));
        assertNull("Shared route", SnapshotBuilder.visibleTarget(track, slots.get(2), idle, 1, 0, false));
        assertNull("Ordinary inventory", SnapshotBuilder.visibleTarget(track, slots.get(3), idle, 1, 0, false));
    }

    @Test
    public void mixedProcessorsAndIncompleteRoutesDoNotBecomeDirectPreviews() {
        RecipeType<?> assembler = new RecipeType<>() {};
        RecipeType<?> mixer = new RecipeType<>() {};
        var mixed = MachineResolver.resolvedTargets(List.of(direct(1, assembler), direct(2, mixer)), true);
        var partial = MachineResolver.resolvedTargets(List.of(direct(1, assembler), direct(2, assembler)), false);
        for (var routes : List.of(mixed, partial)) {
            assertEquals(2, routes.size());
            assertTrue(routes.stream().allMatch(t -> t.requiresRecipeMatch() && t.directType() == null));
        }
    }

    /** Stand-in for the optional GTCEu machine API. */
    public record Processor(RecipeType<?> type) {
        public RecipeType<?> getRecipeType() { return type; }
        public Object getRecipeLogic() { return this; }
    }

    @Test
    public void processorTypeComesFromTheDirectMachineAndNeverFromTransportOrHatches() {
        RecipeType<?> type = new RecipeType<>() {};
        var machine = new Processor(type);
        assertSame(type, MachineResolver.directRecipeType(false, null, machine));
        assertNull(MachineResolver.directRecipeType(true, null, machine));
        assertNull(MachineResolver.directRecipeType(false, null, new Object()));
        var hatch = new Object() {
            public RecipeType<?> getRecipeType() { return type; }
            public Object getRecipeLogic() { return this; }
            public List<?> getControllers() { return List.of(machine); }
        };
        assertNull(MachineResolver.directRecipeType(false, null, hatch));
    }

    private static MachineResolver.Target direct(int x, RecipeType<?> type) {
        return new MachineResolver.Target(new BlockPos(x, 64, 0), dimension("overworld"),
                null, Component.literal("Advanced Assembler II"), false,
                MachineResolver.directRecipeType(false, null, new Processor(type)));
    }

    @Test
    public void sharedHatchesDeduplicateByControllerAndDimensionBeforeCounting() {
        var track = new PatternTrack(0, pattern(alloy, 1, stack(input, 1)), 0);
        track.addMachine(destination(1, true), null, false);
        track.addMachine(destination(1, true), null, true);
        assertEquals(1, track.machines.size());
        var sameCoordsOtherDimension = new MachineResolver.Target(new BlockPos(1, 64, 0), dimension("the_nether"),
                null, Component.literal("Mixer"), true);
        track.addMachine(sameCoordsOtherDimension, null, false);
        assertEquals(2, track.machines.size());
    }

    @Test
    public void sharedHatchFindsSecondControllerAndMatchesItsOwnActiveRecipe() {
        var resolved = resolveHatch(new SharedHatch(List.of(new Controller(1), new Controller(2))));
        assertTrue(resolved.complete());
        var routes = MachineResolver.resolvedTargets(resolved.targets(), resolved.complete());
        assertEquals(List.of(new BlockPos(1, 64, 0), new BlockPos(2, 64, 0)),
                routes.stream().map(MachineResolver.Target::pos).toList());
        assertTrue(routes.stream().allMatch(MachineResolver.Target::requiresRecipeMatch));
        var track = new PatternTrack(0, pattern(alloy, 1, stack(input, 2), stack(fluid, 1000)), 0);
        for (var route : routes) track.addMachine(route, null, true);
        assertTrue(track.machines.values().stream().noneMatch(slot -> slot.used));

        // Both controllers produce the same item. The first uses a different dust; only the second matches.
        var firstRecipe = identity(alloy, 1, stack(otherInput, 2), stack(fluid, 1000));
        var secondRecipe = identity(alloy, 1, stack(input, 2), stack(fluid, 1000));
        var first = new MachineProbe.Reading(MachineState.WORKING, 20, 200, null, Set.of(), null,
                List.of(), null, firstRecipe);
        var second = new MachineProbe.Reading(MachineState.WORKING, 40, 300, null, Set.of(), null,
                List.of(), null, secondRecipe);
        var slots = List.copyOf(track.machines.values());
        assertEquals(Target.OTHER, SnapshotBuilder.targetOf(track, first));
        assertFalse(slots.get(0).include(SnapshotBuilder.targetOf(track, first), first.identity() != null));
        assertEquals(Target.THIS_STEP, SnapshotBuilder.targetOf(track, second));
        assertTrue(slots.get(1).include(SnapshotBuilder.targetOf(track, second), second.identity() != null));
        assertFalse(slots.get(0).confirmed);
        assertTrue(slots.get(1).confirmed);
        // The confirmed EBF remains a destination if it later starts another recipe.
        assertTrue(slots.get(1).include(SnapshotBuilder.targetOf(track, first), true));
    }

    @Test
    public void roundRobinStockingBusAndHatchOnlyShowControllersRunningTheEncodedRecipe() {
        var links = new StockingLinks();
        var first = new Controller(1);
        var second = new Controller(2);
        var bus = new SharedHatch(List.of(first, second));
        var hatch = new SharedHatch(List.of(second));
        for (var inputPart : List.of(bus, hatch)) {
            links.addControllers(inputPart, pos -> true, pos -> destination(pos.getX(), false));
        }
        var routes = MachineResolver.uniqueTargets(links.targets());
        assertEquals(2, routes.size());
        var job = new JobTrack(null);
        var aluminium = job.track(pattern(alloy, 1, stack(input, 1), stack(fluid, 1000)));
        for (var route : routes) aluminium.addMachine(route, null, true);
        job.inflight.add(aluminium.id, alloy, 18);
        var slots = List.copyOf(aluminium.machines.values());
        assertTrue(slots.stream().noneMatch(slot -> slot.used || slot.confirmed));
        var differentGas = new MachineProbe.Reading(MachineState.WORKING, 30, 80, null, Set.of(), null,
                List.of(), null, identity(alloy, 1, stack(input, 1), stack(otherInput, 1000)));
        var nitrogen = new MachineProbe.Reading(MachineState.WORKING, 50, 100, null, Set.of(), null,
                List.of(), null, identity(alloy, 3, stack(input, 3), stack(fluid, 3000)));
        assertNull(SnapshotBuilder.visibleTarget(aluminium, slots.get(0), differentGas, 2811, 18, false));
        assertEquals(Target.THIS_STEP, SnapshotBuilder.visibleTarget(aluminium, slots.get(1), nitrogen, 2811, 18, false));
        assertFalse(slots.get(0).used);
        assertTrue(slots.get(1).used);
        assertEquals(18, job.inMachines(aluminium));
    }

    @Test
    public void newlyConnectedRunningEbfLeadsTheListEvenAfterEightEarlierTurns() {
        var track = new PatternTrack(0, pattern(alloy, 1, stack(input, 1), stack(fluid, 1000)), 0);
        for (int i = 0; i < 9; i++) track.addMachine(destination(i, true), null, false);
        var readings = new HashMap<String, MachineProbe.Reading>();
        for (var entry : track.machines.entrySet()) {
            if (entry.getValue().pos.getX() < 8) {
                entry.getValue().confirmed = true;
                readings.put(entry.getKey(), MachineProbe.Reading.of(MachineState.IDLE, 0, 0, null));
            } else {
                readings.put(entry.getKey(), new MachineProbe.Reading(MachineState.WORKING, 50, 100, null,
                        Set.of(), null, List.of(), null, identity(alloy, 1, stack(input, 1), stack(fluid, 1000))));
            }
        }
        var shown = SnapshotBuilder.visibleMachines(track, 2811, 18, false, readings, null);
        assertEquals(8, shown.size());
        assertEquals(8, shown.get(0).slot().pos.getX());
        assertEquals(Target.THIS_STEP, shown.get(0).target());
        assertEquals(1, shown.stream().filter(m -> m.slot().used).count());
    }

    @Test
    public void oneConnectedStockingControllerStillNeedsEvidenceWhileTheNextBranchIsOff() {
        var links = new StockingLinks();
        for (Object part : List.of(new SharedHatch(List.of()), new BrokenHatch(), new Object(),
                new SharedHatch(List.of(new Controller(1), new Controller(2))))) {
            links.addControllers(part, pos -> pos.getX() == 1, pos -> destination(pos.getX(), false));
        }
        var routes = MachineResolver.uniqueTargets(links.targets());
        assertEquals(1, routes.size());
        assertTrue(routes.get(0).requiresRecipeMatch());
        var pattern = new PatternTrack(0, pattern(alloy, 1, stack(input, 1)), 0);
        pattern.addMachine(routes.get(0), null, true);
        var slot = pattern.machines.values().iterator().next();
        assertFalse(slot.used);
        assertNull(SnapshotBuilder.visibleTarget(pattern, slot, MachineProbe.Reading.UNKNOWN, 1, 0, false));
        assertNull(SnapshotBuilder.visibleTarget(pattern, slot, MachineProbe.Reading.UNKNOWN, 1, 18, false));
        pattern.lastScanTick = 100;
        assertFalse(pattern.needsScan(120, 18));
        pattern.stockingRoute = true;
        assertFalse(pattern.needsScan(119, 18));
        assertTrue(pattern.needsScan(120, 18));
        assertFalse(pattern.needsScan(120, 0));
    }

    @Test
    public void twoMatchingControllersAndRepeatedHatchesDoNotMultiplyOutstandingOutputs() {
        var resolved = resolveHatch(new SharedHatch(List.of(new Controller(1), new Controller(2))));
        var routes = MachineResolver.resolvedTargets(resolved.targets(), resolved.complete());
        var job = new JobTrack(null);
        var track = job.track(pattern(alloy, 1, stack(input, 2)));
        for (int hatch = 0; hatch < 2; hatch++) for (var route : routes) track.addMachine(route, null, true);
        job.inflight.add(track.id, alloy, 4);
        assertEquals(2, track.machines.size());
        var active = new MachineProbe.Reading(MachineState.WORKING, 20, 100, null, Set.of(), null,
                List.of(), null, identity(alloy, 1, stack(input, 2)));
        for (var slot : track.machines.values())
            assertTrue(slot.include(SnapshotBuilder.targetOf(track, active), active.identity() != null));
        assertEquals(4, job.inMachines(track));
        job.onReturn(alloy, 1);
        assertEquals(3, job.inMachines(track));
    }

    @Test
    public void duplicateControllerReferencesStillAllowDedicatedIdlePreview() {
        var resolved = resolveHatch(new SharedHatch(List.of(new Controller(1), new Controller(1))));
        assertTrue(resolved.complete());
        assertEquals(1, resolved.targets().size());
        var routes = MachineResolver.resolvedTargets(resolved.targets(), resolved.complete());
        assertFalse(routes.get(0).requiresRecipeMatch());
    }

    @Test
    public void unloadedOrUnreadableSiblingNeverCreatesDedicatedPreview() {
        var hatch = new SharedHatch(List.of(new Controller(1), new Controller(2)));
        var unloaded = MachineResolver.resolveMachine(hatch, BlockPos.ZERO, pos -> pos.getX() == 1,
                pos -> destination(pos.getX(), false));
        var unreadable = resolveHatch(new SharedHatch(List.of(new Controller(1), new Object())));
        var brokenBlock = MachineResolver.resolveMachine(hatch, BlockPos.ZERO, pos -> true, pos -> {
            if (pos.getX() == 2) throw new IllegalStateException("unreadable controller");
            return destination(pos.getX(), false);
        });
        for (var resolved : List.of(unloaded, unreadable, brokenBlock)) {
            assertFalse(resolved.complete());
            assertEquals(1, resolved.targets().size());
            var route = MachineResolver.resolvedTargets(resolved.targets(), resolved.complete()).get(0);
            assertTrue(route.requiresRecipeMatch());
            var track = new PatternTrack(0, pattern(alloy, 1, stack(input, 1)), 0);
            track.addMachine(route, null, true);
            assertFalse(track.machines.values().iterator().next().include(Target.UNKNOWN, false));
        }
    }

    @Test
    public void missingControllerEntryDoesNotHideLaterReadableController() {
        var resolved = resolveHatch(new SharedHatch(java.util.Arrays.asList(null, new Object(), new Controller(2))));
        assertFalse(resolved.complete());
        assertEquals(List.of(new BlockPos(2, 64, 0)), resolved.targets().stream().map(MachineResolver.Target::pos).toList());
    }

    @Test
    public void ordinaryMachinesAndUnattachedPartsRetainTheirOwnPosition() {
        for (Object machine : java.util.Arrays.asList(null, new Object(), new SharedHatch(List.of()))) {
            var resolved = resolveHatch(machine);
            assertTrue(resolved.complete());
            assertEquals(List.of(new BlockPos(9, 64, 0)), resolved.targets().stream().map(MachineResolver.Target::pos).toList());
        }
    }

    @Test
    public void brokenControllerApiDoesNotInventAHatchDestination() {
        var resolved = resolveHatch(new BrokenHatch());
        assertFalse(resolved.complete());
        assertTrue(resolved.targets().isEmpty());
    }

    private static MachineResolver.MachineTargets resolveHatch(Object machine) {
        return MachineResolver.resolveMachine(machine, new BlockPos(9, 64, 0), pos -> true,
                pos -> destination(pos.getX(), false));
    }

    /** The optional GTCEu IMultiPart/IMultiController getter shapes, without constructing a Forge world. */
    public record SharedHatch(List<?> controllers) {
        public java.util.Collection<?> getControllers() { return controllers; }
    }
    public record Controller(int x) {
        public Controller self() { return this; }
        public BlockPos getPos() { return new BlockPos(x, 64, 0); }
    }
    public static final class BrokenHatch {
        public java.util.Collection<?> getControllers() { throw new IllegalStateException("optional API unavailable"); }
    }

    @Test
    public void unrelatedFirstEightCandidatesCannotHideARecipeMatch() {
        var track = new PatternTrack(0, pattern(alloy, 1, stack(input, 1)), 0);
        for (int i = 0; i < 12; i++) track.addMachine(destination(i, true), null, false);
        assertEquals(12, track.machines.size());
        int index = 0, count = 0;
        for (var slot : track.machines.values()) {
            if (slot.include(index++ == 11 ? Target.THIS_STEP : Target.OTHER, true)) count++;
        }
        assertEquals(1, count);
    }

    @Test
    public void installedGregTechApiProvidesThePerOutputChanceFlag() throws Exception {
        // Constructing GT content also initializes the game registries, which need a running game.
        var type = Class.forName("com.gregtechceu.gtceu.api.recipe.content.Content", false, getClass().getClassLoader());
        assertEquals(boolean.class, type.getMethod("isChanced").getReturnType());
    }

    @Test
    public void estimatedRosePatternConfirmsOnlyTheMaceratorRunningTheChanceRecipe() {
        var rose = new TestKey();
        var powder = new TestKey();
        var chaff = new TestKey();
        var job = new JobTrack(null);
        var track = job.track(pattern(powder, 1, stack(rose, 100)));
        RecipeType<?> macerator = new RecipeType<>() {};
        var targets = MachineResolver.resolvedTargets(List.of(direct(1, macerator), direct(2, macerator)), true);
        for (var target : MachineResolver.uniqueTargets(targets)) track.addMachine(target, null, true);
        var slots = List.copyOf(track.machines.values());
        job.inflight.add(track.id, powder, 1);

        // Monifactory rolls for chaff first and Withering Powder second (2% per rose).
        var recipe = new RecipeIdentity(List.of(new RecipeIdentity.Content(List.of(stack(rose, 1)))),
                List.of(new RecipeIdentity.Content(List.of(stack(chaff, 1)), true),
                        new RecipeIdentity.Content(List.of(stack(powder, 1)), true)));
        var running = new MachineProbe.Reading(MachineState.WORKING, 4, 40, null, Set.of(), null,
                List.of(), null, recipe);
        var witherBone = new MachineProbe.Reading(MachineState.WORKING, 2, 100, null, Set.of(), null,
                List.of(), null, identity(powder, 2, stack(otherInput, 1)));
        assertNull(SnapshotBuilder.visibleTarget(track, slots.get(0), witherBone, 997, 1, false));
        assertEquals(Target.THIS_STEP, SnapshotBuilder.visibleTarget(track, slots.get(1), running, 997, 1, false));
        assertTrue(slots.get(1).confirmed);
        assertFalse(slots.get(0).confirmed);
        assertEquals(Target.OTHER, SnapshotBuilder.visibleTarget(track, slots.get(1), running, 997, 1, true));
        assertEquals(1, job.inMachines(track));
        job.onReturn(powder, 1);
        assertEquals(0, job.inMachines(track));
    }

    @Test
    public void chanceMatchingRequiresTheRequestedOutputAndAllInputsInProportion() {
        var recipe = new RecipeIdentity(List.of(new RecipeIdentity.Content(List.of(stack(input, 2))),
                new RecipeIdentity.Content(List.of(stack(fluid, 1000)))),
                List.of(new RecipeIdentity.Content(List.of(stack(alloy, 1)), true),
                        new RecipeIdentity.Content(List.of(stack(otherInput, 1)))));
        assertTrue(recipe.matches(pattern(alloy, 1, stack(input, 128), stack(input, 72), stack(fluid, 100000))));
        assertFalse(recipe.matches(pattern(alloy, 1, stack(input, 200), stack(fluid, 50000))));
        assertFalse(recipe.matches(pattern(alloy, 1, stack(input, 200))));
        assertFalse(recipe.matches(pattern(alloy, 1, stack(otherInput, 200), stack(fluid, 100000))));
        assertFalse(recipe.matches(pattern(new TestKey(), 1, stack(input, 200), stack(fluid, 100000))));
        assertFalse(recipe.matches(pattern(otherInput, 1, stack(input, 200), stack(fluid, 100000))));
        assertTrue(recipe.matches(pattern(otherInput, 1, stack(input, 2), stack(fluid, 1000))));
    }

    @Test
    public void guaranteedAndBonusStacksOfTheSameProductKeepStrictRatios() {
        var recipe = new RecipeIdentity(List.of(new RecipeIdentity.Content(List.of(stack(input, 1)))),
                List.of(new RecipeIdentity.Content(List.of(stack(alloy, 1)), true),
                        new RecipeIdentity.Content(List.of(stack(alloy, 1)))));
        assertFalse(recipe.matches(pattern(alloy, 1, stack(input, 100))));
        assertTrue(recipe.matches(pattern(alloy, 2, stack(input, 1))));
    }

    @Test
    public void sameOutputRequiresMatchingInputsFluidsAndRatios() {
        var recipe = identity(alloy, 2, stack(input, 3), stack(fluid, 1000));
        assertTrue(recipe.matches(pattern(alloy, 2, stack(input, 3), stack(fluid, 1000))));
        assertFalse(recipe.matches(pattern(alloy, 2, stack(otherInput, 3), stack(fluid, 1000))));
        assertFalse(recipe.matches(pattern(alloy, 2, stack(input, 3))));
        assertFalse(recipe.matches(pattern(alloy, 2, stack(input, 4), stack(fluid, 1000))));
        assertFalse(recipe.matches(pattern(new TestKey(), 2, stack(input, 3), stack(fluid, 1000))));
        assertFalse(recipe.matches(pattern(alloy, 2, stack(input, 3), stack(new TestKey(), 1000))));
    }

    @Test
    public void parallelBatchesAndSplitInputSlotsKeepTheSameIdentity() {
        var recipe = identity(alloy, 64, stack(input, 192), stack(fluid, 64000));
        assertTrue(recipe.matches(pattern(alloy, 1, stack(input, 1), stack(input, 2), stack(fluid, 1000))));
        var repeated = identity(alloy, 1, stack(input, 1), stack(input, 2));
        assertTrue(repeated.matches(pattern(alloy, 1, stack(input, 3))));
    }

    @Test
    public void alternativesAndLargeAmountsMatchWithoutOverflow() {
        var recipe = new RecipeIdentity(List.of(new RecipeIdentity.Content(List.of(stack(input, 2), stack(otherInput, 2)))),
                List.of(new RecipeIdentity.Content(List.of(stack(alloy, 1)))));
        assertTrue(recipe.matches(pattern(alloy, 1, stack(otherInput, 2))));
        long batch = Long.MAX_VALUE / 2;
        assertTrue(identity(alloy, 2, stack(input, 4)).matches(pattern(alloy, batch, stack(input, batch * 2))));
    }

    @Test
    public void dedicatedSubnetShowsEbfBeforeAnyRecipeHasRunAndWhileItIsBusy() {
        var routes = MachineResolver.resolvedTargets(List.of(destination(1, true), destination(1, true)), true);
        assertEquals(1, routes.size());
        var track = new PatternTrack(0, pattern(alloy, 1, stack(input, 1)), 0);
        track.addMachine(routes.get(0), null, false);
        var slot = track.machines.values().iterator().next();
        assertTrue(slot.include(Target.UNKNOWN, false));
        assertTrue(slot.include(Target.OTHER, true));
        assertFalse("Preview does not claim that the job used the EBF", slot.used);
    }

    @Test
    public void multipleControllersAndIncompleteRoutesStillRequireRecipeEvidence() {
        assertTrue(MachineResolver.resolvedTargets(List.of(destination(1, true), destination(2, true)), true)
                .stream().allMatch(MachineResolver.Target::requiresRecipeMatch));
        assertTrue(MachineResolver.resolvedTargets(List.of(destination(1, true)), false).get(0).requiresRecipeMatch());
        assertTrue(MachineResolver.resolvedTargets(List.of(), true).isEmpty());
    }

    @Test
    public void tunnelOutputsFacingTheSameControllerAreDeduplicatedAndStayShared() {
        var first = destination(1, true);
        var targets = MachineResolver.uniqueTargets(List.of(first, destination(1, true)));
        assertEquals(List.of(first), targets);
        assertTrue(targets.get(0).requiresRecipeMatch());
        var track = new PatternTrack(0, pattern(alloy, 1, stack(input, 1)), 0);
        track.addMachine(targets.get(0), null, true);
        var slot = track.machines.values().iterator().next();
        assertFalse(slot.used);
        assertFalse(slot.include(Target.UNKNOWN, false));
        assertTrue(slot.include(Target.THIS_STEP, true));
    }

    @Test
    public void tunnelAndDirectRoutesPreserveDimensionAndCandidateAttribution() {
        var direct = destination(1, false);
        assertEquals(List.of(direct), MachineResolver.uniqueTargets(List.of(destination(1, true), direct)));
        var otherDimension = new MachineResolver.Target(direct.pos(), dimension("the_nether"), null,
                Component.literal("Mixer"), false);
        var targets = MachineResolver.uniqueTargets(List.of(direct, otherDimension));
        assertEquals(2, targets.size());
        assertTrue(targets.stream().allMatch(MachineResolver.Target::requiresRecipeMatch));
    }

    @Test
    public void missingRecipeEvidenceKeepsTheExistingUnknownMeaning() {
        var track = new PatternTrack(0, pattern(alloy, 1, stack(input, 1)), 0);
        assertEquals(Target.UNKNOWN, SnapshotBuilder.targetOf(track, MachineProbe.Reading.UNKNOWN));
        assertEquals(Target.UNKNOWN, SnapshotBuilder.targetOf(track, MachineProbe.Reading.UNLOADED));
        assertNull(RecipeIdentity.gregtech(null));
        assertNull(RecipeIdentity.gregtech(new Object()));
    }

    private static PatternTrack.MachineSlot slot(boolean ambiguous) {
        var target = destination(0, ambiguous);
        return new PatternTrack.MachineSlot(target.pos(), target.dim(), target.icon(), target.name(), null, ambiguous);
    }

    private static MachineResolver.Target destination(int x, boolean ambiguous) {
        return new MachineResolver.Target(new BlockPos(x, 64, 0), dimension("overworld"),
                null, Component.literal("Advanced Mixer"), ambiguous);
    }

    @SuppressWarnings("unchecked")
    private static ResourceKey<Level> dimension(String name) {
        // A dimension value without booting Forge's transformed event bus and world registries.
        try {
            var constructor = ResourceKey.class.getDeclaredConstructor(ResourceLocation.class, ResourceLocation.class);
            constructor.setAccessible(true);
            return (ResourceKey<Level>) constructor.newInstance(new ResourceLocation("minecraft", "dimension"),
                    new ResourceLocation("minecraft", name));
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static GenericStack stack(AEKey key, long amount) { return new GenericStack(key, amount); }

    private static RecipeIdentity identity(AEKey output, long amount, GenericStack... inputs) {
        return new RecipeIdentity(java.util.Arrays.stream(inputs).map(s -> new RecipeIdentity.Content(List.of(s))).toList(),
                List.of(new RecipeIdentity.Content(List.of(stack(output, amount)))));
    }

    private static IPatternDetails pattern(AEKey output, long amount, GenericStack... inputs) {
        return new IPatternDetails() {
            public AEItemKey getDefinition() { throw new UnsupportedOperationException(); }
            public GenericStack[] getOutputs() { return new GenericStack[] { stack(output, amount) }; }
            public IInput[] getInputs() {
                return java.util.Arrays.stream(inputs).map(s -> new IInput() {
                    public GenericStack[] getPossibleInputs() { return new GenericStack[] { s }; }
                    public long getMultiplier() { return 1; }
                    public boolean isValid(AEKey key, Level level) { return s.what().equals(key); }
                    public AEKey getRemainingKey(AEKey key) { return null; }
                }).toArray(IInput[]::new);
            }
        };
    }
}

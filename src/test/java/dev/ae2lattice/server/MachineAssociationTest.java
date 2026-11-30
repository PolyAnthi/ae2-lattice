package dev.ae2lattice.server;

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

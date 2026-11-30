package dev.ae2lattice.server;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

import static org.junit.Assert.*;

public class P2PLinksTest {
    @Test
    public void multiInputTunnelOnlyFollowsActiveOutputsOfItsTypeAndFrequency() {
        var input = part(42, false, true, Pattern.class);
        var otherInput = part(42, false, true, Pattern.class);
        var first = part(42, true, true, Pattern.class);
        var second = part(42, true, true, Pattern.class);
        var wrongFrequency = part(43, true, true, Pattern.class);
        var wrongType = part(42, true, true, Fluid.class);
        var inactive = part(42, true, false, Pattern.class);
        var grid = List.of(input, otherInput, first, wrongFrequency, wrongType, inactive, second);

        assertEquals(List.of(first, second), P2PLinks.matchingOutputs(input, grid));
        assertEquals(List.of(first, second), P2PLinks.matchingOutputs(otherInput, grid));
        assertTrue("Do not traverse backwards from an output", P2PLinks.matchingOutputs(first, grid).isEmpty());
        assertTrue("Reading must not create tunnel service entries", grid.stream().allMatch(p -> p.tunnelLookups == 0));
    }

    @Test
    public void unconfiguredOrOfflineInputDoesNotClaimAnyOutputs() {
        var grid = List.of(part(0, true, true, Pattern.class), part(42, true, true, Pattern.class));
        assertTrue(P2PLinks.matchingOutputs(part(0, false, true, Pattern.class), grid).isEmpty());
        assertTrue(P2PLinks.matchingOutputs(part(42, false, false, Pattern.class), grid).isEmpty());
    }

    @Test
    public void fullSignedFrequencyRangeAndItemFluidTypesAreSupported() {
        for (var type : List.of(Item.class, Fluid.class, Pattern.class)) {
            var input = part(Short.MIN_VALUE, false, true, type);
            var output = part(Short.MIN_VALUE, true, true, type);
            assertEquals(List.of(output), P2PLinks.matchingOutputs(input, List.of(input, output)));
        }
    }

    @Test
    public void missingOrChangedOptionalApiFailsClosed() {
        var input = part(42, false, true, Pattern.class);
        var output = part(42, true, true, Pattern.class);
        assertTrue(P2PLinks.matchingOutputs(new Object(), List.of(output)).isEmpty());
        assertTrue(P2PLinks.matchingOutputs(part(42, false, true, null), List.of(output)).isEmpty());
        assertEquals(List.of(output), P2PLinks.matchingOutputs(input, List.of(new Object(), new BrokenPart(), output)));
    }

    @Test
    public void allOutputsReachRecipeAttributionBeforeTheEightMachineDisplayLimit() {
        var input = part(42, false, true, Pattern.class);
        var grid = new ArrayList<Part>();
        for (int i = 0; i < 12; i++) grid.add(part(42, true, true, Pattern.class));
        assertEquals(new ArrayList<>(grid), P2PLinks.matchingOutputs(input, grid));
    }

    private static Part part(int frequency, boolean output, boolean active, Class<?> type) {
        return new Part((short) frequency, output, active, type);
    }

    private static final class Pattern {}
    private static final class Item {}
    private static final class Fluid {}

    /** Public getter signatures from MAE2 2.1.0's MultiP2PTunnel.Part; no Forge world needed. */
    public static final class Part {
        private final short frequency;
        private final boolean output, active;
        private final Class<?> type;
        int tunnelLookups;

        Part(short frequency, boolean output, boolean active, Class<?> type) {
            this.frequency = frequency;
            this.output = output;
            this.active = active;
            this.type = type;
        }

        public short getFrequency() { return frequency; }
        public boolean isOutput() { return output; }
        public boolean isActive() { return active; }
        public Class<?> getTunnelClass() { return type; }
        public Object getTunnel() { tunnelLookups++; return null; }
    }

    public static final class BrokenPart {
        public short getFrequency() { throw new IllegalStateException("optional integration changed"); }
    }
}

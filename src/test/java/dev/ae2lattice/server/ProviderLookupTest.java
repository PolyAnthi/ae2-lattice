package dev.ae2lattice.server;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import dev.ae2lattice.TestKey;
import dev.ae2lattice.net.ProviderNetwork;
import dev.ae2lattice.net.ProviderNetwork.Location;
import dev.ae2lattice.net.ProviderNetwork.Request;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import org.junit.Test;

import static org.junit.Assert.*;

public class ProviderLookupTest {
    private static final ResourceLocation DIM = ResourceLocation.parse("javd:void");
    private final JobTrack job = new JobTrack(null);
    private final GenericStack product = new GenericStack(new TestKey(), 1);
    private final PatternTrack first = job.track(new Pattern(product));
    private final PatternTrack second = job.track(new Pattern(product));

    @Test
    public void exactPatternIncludesEveryProviderBeforeDispatchWithoutTouchingMachineCounts() {
        var providers = IntStream.range(0, 12).mapToObj(i -> (ICraftingProvider) new Provider(i)).toList();
        var selected = new Request(1, job.uid, second.id);
        var result = ProviderLookup.find(selected, job.patterns.values(), details -> {
            assertSame(second.details, details);
            return providers;
        }, ProviderLookupTest::locate);
        assertEquals(12, result.entries().size());
        assertTrue(result.message().isEmpty());
        assertTrue(result.entries().stream().allMatch(e -> e.firstPattern() == second.id && e.patterns() == 1));
        assertTrue(second.machines.isEmpty());
        assertEquals(0, job.inMachines(second));
    }

    @Test
    public void wholeJobDeduplicatesByDimensionPositionAndCableFace() {
        job.inflight.add(first.id, product.what(), 256);
        var shared = new Provider(1);
        var result = ProviderLookup.find(new Request(1, job.uid, ProviderNetwork.WHOLE_JOB),
                job.patterns.values(), p -> p == first.details
                        ? List.of(shared, new Provider(1), new Provider(2)) : List.of(shared, new Provider(3)),
                provider -> {
                    int id = ((Provider) provider).x();
                    var dim = id == 3 ? ResourceLocation.parse("minecraft:overworld") : DIM;
                    var face = id == 2 ? Direction.SOUTH : Direction.NORTH;
                    return new ProviderLookup.Host(new Location(dim, BlockPos.ZERO, face), "Cable provider");
                });
        assertEquals(3, result.entries().size());
        assertEquals(List.of(2, 1, 1), result.entries().stream().map(ProviderNetwork.Entry::patterns).toList());
        assertEquals(256, job.inMachines(first));
        assertEquals(0, job.inMachines(second));
    }

    @Test
    public void invalidPatternDoesNotQueryAnyProvider() {
        for (int id : List.of(-2, 99)) {
            var result = ProviderLookup.find(new Request(2, job.uid, id), job.patterns.values(),
                    p -> { throw new AssertionError("unrelated pattern"); }, ProviderLookupTest::locate);
            assertTrue(result.entries().isEmpty());
            assertFalse(result.message().isEmpty());
        }
    }

    @Test
    public void unavailableHostsDoNotHideOtherProvidersOrStopTheRoundRobinIteratorEarly() {
        var visited = new AtomicInteger();
        var result = ProviderLookup.find(new Request(1, job.uid, first.id), job.patterns.values(),
                p -> () -> IntStream.range(0, ProviderNetwork.MAX_PROVIDERS + 5)
                        .peek(i -> visited.incrementAndGet()).mapToObj(i -> (ICraftingProvider) new Provider(i)).iterator(),
                provider -> {
                    if (((Provider) provider).x() == 0) throw new IllegalStateException("Unloaded");
                    return locate(provider);
                });
        assertEquals(ProviderNetwork.MAX_PROVIDERS + 5, visited.get());
        assertEquals(ProviderNetwork.MAX_PROVIDERS, result.entries().size());
        assertFalse(result.message().isEmpty());
    }

    private static ProviderLookup.Host locate(ICraftingProvider provider) {
        return new ProviderLookup.Host(new Location(DIM, new BlockPos(((Provider) provider).x(), 64, 0), null), "Provider");
    }

    private record Provider(int x) implements ICraftingProvider {
        public List<IPatternDetails> getAvailablePatterns() { throw new AssertionError(); }
        public boolean pushPattern(IPatternDetails pattern, KeyCounter[] inputs) { throw new AssertionError(); }
        public boolean isBusy() { return true; }
    }

    private record Pattern(GenericStack... outputs) implements IPatternDetails {
        public AEItemKey getDefinition() { throw new UnsupportedOperationException(); }
        public IInput[] getInputs() { return new IInput[0]; }
        public GenericStack[] getOutputs() { return outputs; }
    }
}

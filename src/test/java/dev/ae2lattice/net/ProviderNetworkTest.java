package dev.ae2lattice.net;

import java.util.List;

import dev.ae2lattice.net.ProviderNetwork.Entry;
import dev.ae2lattice.net.ProviderNetwork.Location;
import dev.ae2lattice.net.ProviderNetwork.Request;
import dev.ae2lattice.net.ProviderNetwork.Result;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import org.junit.Test;

import static org.junit.Assert.*;

public class ProviderNetworkTest {
    @Test
    public void requestsAndLocationsRoundTripForOnePatternOrTheWholeJob() {
        var b = new FriendlyByteBuf(Unpooled.buffer());
        try {
            var dim = ResourceLocation.parse("javd:void");
            var pos = new BlockPos(-486, 78, -132);
            var block = new Entry(new Location(dim, pos, null), "ME Extended Pattern Provider", 7, 3);
            var part = new Entry(new Location(dim, pos.above(), Direction.NORTH), "Mixer", 7, 1);
            for (int pattern : List.of(7, ProviderNetwork.WHOLE_JOB)) {
                var request = new Request(18, Long.MIN_VALUE + 3, pattern);
                request.write(b);
                assertEquals(request, Request.read(b));
                var result = new Result(request, List.of(block, part), "");
                result.write(b);
                assertEquals(result, Result.read(b));
                var error = Result.error(request, "Job unavailable");
                error.write(b);
                assertEquals(error, Result.read(b));
            }
            assertFalse(b.isReadable());
        } finally { b.release(); }
    }

    @Test
    public void invalidLocationCountsFailBeforeAllocation() {
        for (int count : List.of(-1, ProviderNetwork.MAX_PROVIDERS + 1, Integer.MAX_VALUE)) {
            var b = new FriendlyByteBuf(Unpooled.buffer());
            try {
                new Request(1, 2, 3).write(b);
                b.writeUtf("");
                b.writeVarInt(count);
                assertThrows(IllegalArgumentException.class, () -> Result.read(b));
            } finally { b.release(); }
        }
    }
}

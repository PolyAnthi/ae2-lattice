package dev.ae2lattice.net;

import java.util.ArrayList;
import java.util.List;

import org.jetbrains.annotations.Nullable;

import dev.ae2lattice.Lattice;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

/** On-demand provider positions, kept separate from machine snapshots and counts. */
public final class ProviderNetwork {
    public static final int WHOLE_JOB = -1;
    public static final int MAX_PROVIDERS = 1024;
    public static final int MAX_NAME = 96;
    public static final int MAX_DIMENSION = 128;
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            ResourceLocation.fromNamespaceAndPath(Lattice.MOD_ID, "pattern_providers"), () -> "1",
            NetworkCompatibility.ACCEPT_PATTERN_PROVIDERS, NetworkCompatibility.ACCEPT_PATTERN_PROVIDERS);

    public record Request(int id, long job, int pattern) {
        void write(FriendlyByteBuf b) {
            b.writeVarInt(id);
            b.writeLong(job);
            b.writeVarInt(pattern);
        }

        static Request read(FriendlyByteBuf b) {
            return new Request(b.readVarInt(), b.readLong(), b.readVarInt());
        }
    }

    public record Location(ResourceLocation dimension, BlockPos pos, @Nullable Direction side) {}
    public record Entry(Location location, String name, int firstPattern, int patterns) {}

    public record Result(Request request, List<Entry> entries, String message) {
        public static Result error(Request request, String message) {
            return new Result(request, List.of(), message);
        }

        void write(FriendlyByteBuf b) {
            request.write(b);
            b.writeUtf(message, 160);
            b.writeVarInt(entries.size());
            for (var entry : entries) {
                var location = entry.location();
                b.writeUtf(location.dimension().toString(), MAX_DIMENSION);
                b.writeBlockPos(location.pos());
                b.writeBoolean(location.side() != null);
                if (location.side() != null) b.writeEnum(location.side());
                b.writeUtf(entry.name(), MAX_NAME);
                b.writeVarInt(entry.firstPattern());
                b.writeVarInt(entry.patterns());
            }
        }

        static Result read(FriendlyByteBuf b) {
            var request = Request.read(b);
            String message = b.readUtf(160);
            int count = b.readVarInt();
            if (count < 0 || count > MAX_PROVIDERS) throw new IllegalArgumentException("Invalid provider count");
            var entries = new ArrayList<Entry>(count);
            for (int i = 0; i < count; i++) {
                var dim = ResourceLocation.parse(b.readUtf(MAX_DIMENSION));
                var location = new Location(dim, b.readBlockPos(), b.readBoolean() ? b.readEnum(Direction.class) : null);
                entries.add(new Entry(location, b.readUtf(MAX_NAME), b.readVarInt(), b.readVarInt()));
            }
            return new Result(request, List.copyOf(entries), message);
        }
    }

    public static void register() {
        CHANNEL.messageBuilder(Request.class, 0, NetworkDirection.PLAY_TO_SERVER)
                .encoder(Request::write).decoder(Request::read).consumerMainThread((request, context) -> {
                    var player = context.get().getSender();
                    if (player != null && CHANNEL.isRemotePresent(player.connection.connection))
                        dev.ae2lattice.server.ServerFeatures.providers(player, request);
                }).add();
        CHANNEL.messageBuilder(Result.class, 1, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(Result::write).decoder(Result::read).consumerMainThread((result, context) ->
                        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                                dev.ae2lattice.client.ClientFeatures.acceptProviders(result))).add();
    }

    public static void send(ServerPlayer player, Result result) {
        if (CHANNEL.isRemotePresent(player.connection.connection))
            CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), result);
    }

    private ProviderNetwork() {}
}

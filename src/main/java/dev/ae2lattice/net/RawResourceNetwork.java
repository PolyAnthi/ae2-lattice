package dev.ae2lattice.net;

import dev.ae2lattice.Lattice;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

public final class RawResourceNetwork {
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(new ResourceLocation(Lattice.MOD_ID, "raw_resources"),
            () -> "1", NetworkCompatibility.ACCEPT_RAW_RESOURCES, NetworkCompatibility.ACCEPT_RAW_RESOURCES);
    public record Request(int request, long job, int pattern) {
        public void write(FriendlyByteBuf b) { b.writeVarInt(request); b.writeLong(job); b.writeVarInt(pattern); }
        public static Request read(FriendlyByteBuf b) { return new Request(b.readVarInt(), b.readLong(), b.readVarInt()); }
    }
    public static void register() {
        CHANNEL.messageBuilder(Request.class, 0, NetworkDirection.PLAY_TO_SERVER)
                .encoder(Request::write).decoder(Request::read).consumerMainThread((request, context) -> {
                    var player = context.get().getSender();
                    if (player != null && CHANNEL.isRemotePresent(player.connection.connection))
                        dev.ae2lattice.server.ServerFeatures.rawResources(player, request);
                }).add();
        CHANNEL.messageBuilder(RawResourceData.class, 1, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(RawResourceData::write).decoder(RawResourceData::read).consumerMainThread((data, context) ->
                        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> dev.ae2lattice.client.ClientFeatures.acceptRaw(data))).add();
    }
    public static void send(ServerPlayer player, RawResourceData data) {
        if (!CHANNEL.isRemotePresent(player.connection.connection)) return;
        var buffer = new FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
        try {
            data.write(buffer);
            if (buffer.readableBytes() > 900_000) data = RawResourceData.error(data.request(), data.job(), data.pattern(), "Resource details are too large to send");
        } finally { buffer.release(); }
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), data);
    }
    private RawResourceNetwork() {}
}

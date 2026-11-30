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

/** Presence means the peer supports suspending new dispatches. It never implies freezing machines. */
public final class CraftingControlNetwork {
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(new ResourceLocation(Lattice.MOD_ID, "crafting_control"),
            () -> "1", NetworkCompatibility.ACCEPT_CRAFTING_CONTROL, NetworkCompatibility.ACCEPT_CRAFTING_CONTROL);
    public record Request(long job, boolean suspended) {
        public void write(FriendlyByteBuf b) { b.writeLong(job); b.writeBoolean(suspended); }
        public static Request read(FriendlyByteBuf b) { return new Request(b.readLong(), b.readBoolean()); }
    }
    public record Status(long job, boolean suspended) {
        public void write(FriendlyByteBuf b) { b.writeLong(job); b.writeBoolean(suspended); }
        public static Status read(FriendlyByteBuf b) { return new Status(b.readLong(), b.readBoolean()); }
    }
    public static void register() {
        CHANNEL.messageBuilder(Request.class, 0, NetworkDirection.PLAY_TO_SERVER)
                .encoder(Request::write).decoder(Request::read).consumerMainThread((request, context) -> {
                    var player = context.get().getSender();
                    if (player != null && CHANNEL.isRemotePresent(player.connection.connection))
                        dev.ae2lattice.server.ServerFeatures.suspend(player, request);
                }).add();
        CHANNEL.messageBuilder(Status.class, 1, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(Status::write).decoder(Status::read).consumerMainThread((status, context) ->
                        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> dev.ae2lattice.client.ClientFeatures.acceptControl(status))).add();
    }
    public static void send(ServerPlayer player, long job, boolean suspended) {
        if (CHANNEL.isRemotePresent(player.connection.connection))
            CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new Status(job, suspended));
    }
    private CraftingControlNetwork() {}
}

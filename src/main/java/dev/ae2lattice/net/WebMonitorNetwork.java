package dev.ae2lattice.net;

import java.util.ArrayList;
import java.util.List;

import org.jetbrains.annotations.Nullable;

import appeng.menu.me.crafting.CraftingStatusMenu.CraftingCpuListEntry;
import dev.ae2lattice.Lattice;
import dev.ae2lattice.server.WebMonitorSessions;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

/** Read-only browser traffic has its own negotiated channel and never drives the open menu. */
public final class WebMonitorNetwork {
    public static final int MAX_CPUS = 1024;
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            ResourceLocation.fromNamespaceAndPath(Lattice.MOD_ID, "web_monitor"), () -> "1",
            NetworkCompatibility.ACCEPT_WEB_MONITOR, NetworkCompatibility.ACCEPT_WEB_MONITOR);

    public enum Action { OPEN, POLL, CLOSE }

    /** OPEN carries the live container id. POLL optionally selects a CPU by its AE2 menu serial. */
    public record Request(int session, Action action, int value) {
        void write(FriendlyByteBuf b) {
            b.writeVarInt(session);
            b.writeEnum(action);
            b.writeVarInt(value);
        }

        static Request read(FriendlyByteBuf b) {
            return new Request(b.readVarInt(), b.readEnum(Action.class), b.readVarInt());
        }
    }

    public record Update(int session, int selected, List<CraftingCpuListEntry> cpus, boolean blocked,
            @Nullable SnapshotData snapshot) {
        public static Update closed(int session) {
            return new Update(session, 0, List.of(), false, null);
        }

        void write(FriendlyByteBuf b) {
            b.writeVarInt(session);
            b.writeBoolean(snapshot != null);
            if (snapshot == null) return;
            b.writeVarInt(selected);
            b.writeVarInt(cpus.size());
            for (var cpu : cpus) cpu.writeToPacket(b);
            b.writeBoolean(blocked);
            snapshot.write(b);
        }

        static Update read(FriendlyByteBuf b) {
            int session = b.readVarInt();
            if (!b.readBoolean()) return closed(session);
            int selected = b.readVarInt(), count = b.readVarInt();
            if (count < 0 || count > MAX_CPUS) throw new IllegalArgumentException("Invalid monitor CPU count");
            var cpus = new ArrayList<CraftingCpuListEntry>(count);
            for (int i = 0; i < count; i++) cpus.add(CraftingCpuListEntry.readFromPacket(b));
            return new Update(session, selected, cpus, b.readBoolean(), SnapshotData.read(b));
        }
    }

    public static void register() {
        CHANNEL.messageBuilder(Request.class, 0, NetworkDirection.PLAY_TO_SERVER)
                .encoder(Request::write).decoder(Request::read).consumerMainThread((request, context) -> {
                    var player = context.get().getSender();
                    if (player != null && CHANNEL.isRemotePresent(player.connection.connection)
                            && LatticeNetwork.clientHasLattice(player)) WebMonitorSessions.handle(player, request);
                }).add();
        CHANNEL.messageBuilder(Update.class, 1, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(Update::write).decoder(Update::read).consumerMainThread((update, context) ->
                        DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                                () -> () -> dev.ae2lattice.client.WebDashboard.accept(update))).add();
    }

    public static void send(ServerPlayer player, Update update) {
        if (CHANNEL.isRemotePresent(player.connection.connection)) {
            CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), update);
        }
    }

    private WebMonitorNetwork() {}
}

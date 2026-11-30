package dev.ae2lattice.client;

import dev.ae2lattice.Lattice;
import dev.ae2lattice.LatticeConfig;
import dev.ae2lattice.update.ReleaseCheck;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.network.ConnectionData;
import net.minecraftforge.network.NetworkHooks;
import org.jetbrains.annotations.Nullable;

final class ClientUpdateNotice {
    private static final UpdateNoticeState STATE = new UpdateNoticeState();

    static void joined(ClientPlayerNetworkEvent.LoggingIn event) {
        long session = STATE.joined();
        var minecraft = Minecraft.getInstance();
        if (!LatticeConfig.UPDATE_NOTICE.get() || minecraft.isLocalServer()) return;
        var connection = minecraft.getConnection();
        if (connection == null) return;
        String current = ModList.get().getModContainerById(Lattice.MOD_ID).orElseThrow().getModInfo().getVersion().toString();
        check(session, connection, current, null);
        // Forge's existing login metadata includes versions, even for old Lattice builds. Do not
        // infer a version from protocol 9, the server-list ping, or our own installed version.
        String serverVersion = serverVersion(NetworkHooks.getConnectionData(connection.getConnection()));
        if (serverVersion != null) {
            var server = minecraft.getCurrentServer();
            String address = server != null ? server.ip : String.valueOf(connection.getConnection().getRemoteAddress());
            check(session, connection, serverVersion, address);
        }
    }

    @Nullable
    static String serverVersion(@Nullable ConnectionData data) {
        var mod = data == null ? null : data.getModData().get(Lattice.MOD_ID);
        return mod == null || mod.getRight() == null || mod.getRight().isBlank() ? null : mod.getRight();
    }

    private static void check(long session, ClientPacketListener connection, String current, @Nullable String server) {
        var minecraft = Minecraft.getInstance();
        ReleaseCheck.latestVersion(current).thenAccept(latest -> minecraft.execute(() -> {
            if (minecraft.getConnection() != connection || minecraft.player == null || !LatticeConfig.UPDATE_NOTICE.get()) return;
            latest.ifPresent(version -> {
                boolean show = server == null ? STATE.show(session, version) : STATE.showServer(session, server, current, version);
                if (show) minecraft.player.displayClientMessage(notice(server != null, current, version), false);
            });
        }));
    }

    static Component notice(boolean server, String current, String latest) {
        var download = Component.literal("[Download]").withStyle(style -> style.withColor(ChatFormatting.AQUA)
                .withUnderlined(true).withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, ReleaseCheck.RELEASES_URL)));
        String prefix = server ? "[Lattice] Server Lattice is outdated: " : "[Lattice] Update available: ";
        return Component.literal(prefix + current + " → " + latest + ". ")
                .withStyle(ChatFormatting.YELLOW).append(download);
    }

    static void left(ClientPlayerNetworkEvent.LoggingOut event) { STATE.left(); }
    private ClientUpdateNotice() {}
}

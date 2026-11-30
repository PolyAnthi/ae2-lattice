package dev.ae2lattice.client;

import dev.ae2lattice.Lattice;
import dev.ae2lattice.LatticeConfig;
import dev.ae2lattice.update.ReleaseCheck;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.fml.ModList;

final class ClientUpdateNotice {
    private static final UpdateNoticeState STATE = new UpdateNoticeState();

    static void joined(ClientPlayerNetworkEvent.LoggingIn event) {
        long session = STATE.joined();
        var minecraft = Minecraft.getInstance();
        if (!LatticeConfig.UPDATE_NOTICE.get() || minecraft.isLocalServer()) return;
        var connection = minecraft.getConnection();
        String current = ModList.get().getModContainerById(Lattice.MOD_ID).orElseThrow().getModInfo().getVersion().toString();
        ReleaseCheck.latestVersion(current).thenAccept(latest -> minecraft.execute(() -> {
            if (minecraft.getConnection() != connection || minecraft.player == null || !LatticeConfig.UPDATE_NOTICE.get()) return;
            latest.ifPresent(version -> {
                if (!STATE.show(session, version)) return;
                var download = Component.literal("[Download]").withStyle(style -> style.withColor(ChatFormatting.AQUA)
                        .withUnderlined(true).withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, ReleaseCheck.RELEASES_URL)));
                minecraft.player.displayClientMessage(Component.literal("[Lattice] Update available: " + current + " → " + version + ". ")
                        .withStyle(ChatFormatting.YELLOW).append(download), false);
            });
        }));
    }

    static void left(ClientPlayerNetworkEvent.LoggingOut event) { STATE.left(); }
    private ClientUpdateNotice() {}
}

package dev.ae2lattice.client;

import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.common.MinecraftForge;

public final class ClientInit {
    public static void init() {
        MinecraftForge.EVENT_BUS.register(TreeOverlay.class);
        MinecraftForge.EVENT_BUS.register(Highlighter.class);
        MinecraftForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> {
            WebDashboard.stop();
            Highlighter.clear();
            ClientState.reset();
        });
        MinecraftForge.EVENT_BUS.addListener(WebDashboard::tick);
        MinecraftForge.EVENT_BUS.addListener((net.minecraftforge.event.GameShuttingDownEvent e) -> WebDashboard.stop());
        MinecraftForge.EVENT_BUS.addListener(ClientUpdateNotice::joined);
        MinecraftForge.EVENT_BUS.addListener(ClientUpdateNotice::left);
        net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext.get().getModEventBus().addListener(
                (net.minecraftforge.client.event.RegisterClientTooltipComponentFactoriesEvent e) ->
                        e.register(IconLine.class, IconLine.Client::new));
    }

    private ClientInit() {}
}

package dev.ae2lattice.client;

import dev.ae2lattice.net.CraftingControlNetwork;
import dev.ae2lattice.net.ProviderNetwork;
import dev.ae2lattice.net.RawResourceData;
import dev.ae2lattice.net.RawResourceNetwork;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraftforge.network.simple.SimpleChannel;

/** Optional feature state is never inferred from a mod version or sent on the base channel. */
public final class ClientFeatures {
    private static int request;
    private static long rawJob, rawStarted;
    private static int rawPattern;
    static RawResourceData raw;
    private static ProviderNetwork.Request providerRequest;
    private static long providerStarted;
    static ProviderNetwork.Result providers;
    private static long controlJob;
    static Boolean suspended;
    static long controlRequestedAt;

    private static boolean present(SimpleChannel channel) {
        var connection = Minecraft.getInstance().getConnection();
        return connection != null && channel.isRemotePresent(connection.getConnection());
    }
    static boolean hasRaw() { return present(RawResourceNetwork.CHANNEL); }
    static boolean hasControl() { return present(CraftingControlNetwork.CHANNEL); }
    static boolean hasProviders() { return present(ProviderNetwork.CHANNEL); }

    static void requestProviders(int pattern) {
        providers = null;
        providerStarted = Util.getMillis();
        providerRequest = new ProviderNetwork.Request(++request, ClientState.MODEL.jobUid, pattern);
        if (!hasProviders()) {
            providers = ProviderNetwork.Result.error(providerRequest, "Update Lattice on the server to locate pattern providers.");
            return;
        }
        ProviderNetwork.CHANNEL.sendToServer(providerRequest);
    }

    public static void acceptProviders(ProviderNetwork.Result data) {
        if (providers != null || !currentProviderReply(ClientState.MODEL, providerRequest, data)) return;
        providers = data;
        TreeOverlay.onProviders(data);
    }

    static boolean currentProviderReply(TreeModel model, ProviderNetwork.Request pending, ProviderNetwork.Result data) {
        return model.hasJob && data.request().equals(pending) && model.jobUid == data.request().job();
    }

    static void requestRaw(int pattern) {
        request++;
        rawJob = ClientState.MODEL.jobUid;
        rawPattern = pattern;
        rawStarted = Util.getMillis();
        raw = null;
        if (!hasRaw()) {
            raw = RawResourceData.error(request, rawJob, pattern, "Raw resources needs the optional server update; this server does not provide network pattern lookups");
            return;
        }
        RawResourceNetwork.CHANNEL.sendToServer(new RawResourceNetwork.Request(request, rawJob, pattern));
    }
    static void checkTimeout() {
        if (providers == null && providerRequest != null && Util.getMillis() - providerStarted > 10_000)
            providers = ProviderNetwork.Result.error(providerRequest, "No response from the server. Refresh to retry.");
        if (raw == null && rawStarted != 0 && Util.getMillis() - rawStarted > 10_000)
            raw = RawResourceData.error(request, rawJob, rawPattern, "No response from the server. Reopen Raw resources to retry");
    }
    public static void acceptRaw(RawResourceData data) {
        if (data.request() == request && data.job() == ClientState.MODEL.jobUid && data.job() == rawJob && data.pattern() == rawPattern) raw = data;
    }
    public static void acceptControl(CraftingControlNetwork.Status status) {
        if (!ClientState.MODEL.hasJob || status.job() != ClientState.MODEL.jobUid) return;
        controlJob = status.job();
        suspended = status.suspended();
        controlRequestedAt = 0;
    }
    static void toggleSuspended() {
        if (!hasControl() || suspended == null || controlJob != ClientState.MODEL.jobUid) return;
        long now = Util.getMillis();
        if (controlRequestedAt != 0 && now - controlRequestedAt < 3000) return;
        controlRequestedAt = now;
        CraftingControlNetwork.CHANNEL.sendToServer(new CraftingControlNetwork.Request(controlJob, !suspended));
    }
    static void jobChanged() { reset(); }
    static void reset() {
        request++;
        raw = null;
        rawStarted = 0;
        providerRequest = null;
        providers = null;
        controlJob = 0;
        suspended = null;
        controlRequestedAt = 0;
    }
    private ClientFeatures() {}
}

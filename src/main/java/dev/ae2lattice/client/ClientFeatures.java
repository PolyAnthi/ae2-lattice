package dev.ae2lattice.client;

import dev.ae2lattice.net.CraftingControlNetwork;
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
    private static long controlJob;
    static Boolean suspended;
    static long controlRequestedAt;

    private static boolean present(SimpleChannel channel) {
        var connection = Minecraft.getInstance().getConnection();
        return connection != null && channel.isRemotePresent(connection.getConnection());
    }
    static boolean hasRaw() { return present(RawResourceNetwork.CHANNEL); }
    static boolean hasControl() { return present(CraftingControlNetwork.CHANNEL); }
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
        controlJob = 0;
        suspended = null;
        controlRequestedAt = 0;
    }
    private ClientFeatures() {}
}

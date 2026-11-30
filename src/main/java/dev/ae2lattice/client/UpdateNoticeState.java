package dev.ae2lattice.client;

import java.util.HashSet;
import java.util.Set;

/** Used only on the client thread; discard late checks after disconnect and avoid reconnect spam. */
final class UpdateNoticeState {
    private long session;
    private final Set<String> shown = new HashSet<>();
    private final Set<ServerNotice> shownServers = new HashSet<>();
    private record ServerNotice(String server, String current, String latest) {}

    long joined() { return ++session; }
    void left() { ++session; }
    boolean show(long requestedSession, String version) {
        return requestedSession == session && shown.add(version);
    }
    boolean showServer(long requestedSession, String server, String current, String latest) {
        return requestedSession == session && shownServers.add(new ServerNotice(server, current, latest));
    }
}

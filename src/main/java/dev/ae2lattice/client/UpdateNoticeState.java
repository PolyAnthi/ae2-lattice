package dev.ae2lattice.client;

import java.util.HashSet;
import java.util.Set;

/** Used only on the client thread; discard late checks after disconnect and avoid reconnect spam. */
final class UpdateNoticeState {
    private long session;
    private final Set<String> shown = new HashSet<>();

    long joined() { return ++session; }
    void left() { ++session; }
    boolean show(long requestedSession, String version) {
        return requestedSession == session && shown.add(version);
    }
}

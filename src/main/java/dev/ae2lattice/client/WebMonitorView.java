package dev.ae2lattice.client;

import com.google.gson.JsonObject;

import dev.ae2lattice.ProviderFilter;
import dev.ae2lattice.net.WebMonitorNetwork.Action;
import dev.ae2lattice.net.WebMonitorNetwork.Request;
import dev.ae2lattice.net.WebMonitorNetwork.Update;

/** A browser owns a separate model so opening, closing or switching the in-game CPU cannot
 * replace its recipe structure. Only the game thread accesses this state. */
final class WebMonitorView {
    final int session;
    private final TreeModel model = new TreeModel();
    private Update latest;
    private long receivedAt, nextPoll;

    WebMonitorView(int session) {
        this.session = session;
    }

    Request poll(long now, LocalWebServer.Selection selection) {
        int serial = 0;
        if (selection != null && selection.session() == session && latest != null
                && latest.cpus().stream().anyMatch(cpu -> cpu.serial() == selection.serial())) {
            serial = selection.serial();
        }
        if (serial == 0 && now < nextPoll) return null;
        nextPoll = now + 1000;
        return new Request(session, Action.POLL, serial);
    }

    boolean accept(Update update, long now) {
        if (update.session() != session) return true;
        if (update.snapshot() == null) return false;
        if (latest == null || update.selected() != latest.selected()) model.clear();
        model.apply(update.snapshot(), now);
        latest = update;
        receivedAt = now;
        return true;
    }

    JsonObject capture(WebSnapshot data, long now) {
        if (latest == null || now - receivedAt > 10_000) return WebSnapshot.state("waiting");
        var snapshot = latest.snapshot();
        JsonObject page;
        if (latest.blocked()) page = WebSnapshot.state("blocked");
        else if (!snapshot.hasJob) page = data.empty(snapshot.emptyReason, ProviderFilter.withoutProviders(snapshot.finished));
        else page = data.tree(model, snapshot.suspended);
        page.addProperty("session", session);
        data.addCpus(page, latest.cpus(), latest.selected());
        return page;
    }
}

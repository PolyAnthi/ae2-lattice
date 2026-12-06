package dev.ae2lattice.update;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** One installation's state. Checks run on one worker; shutdown may stop it during a download. */
final class UpdateSession {
    private final Path target;
    private final boolean installWhileRunning;
    private String installedVersion;
    private String installedHash;
    private UpdateDownload.Prepared pending;
    private boolean stopped;

    UpdateSession(Path target, String version, String hash, boolean installWhileRunning) {
        this.target = target;
        this.installedVersion = version;
        this.installedHash = hash;
        this.installWhileRunning = installWhileRunning;
    }

    void check(UpdateDownload.Fetcher fetcher, BooleanSupplier enabled, Consumer<String> log) throws IOException {
        final String newest;
        final String expectedHash;
        synchronized (this) {
            if (stopped || !enabled.getAsBoolean()) return;
            // Retry a verified download after an installation failure, even if GitHub is now offline.
            installPending(enabled, log);
            newest = pending == null ? installedVersion : pending.version();
            expectedHash = installedHash;
        }
        var result = UpdateDownload.prepare(target, newest, expectedHash, fetcher);
        if (result.isEmpty()) return;
        var prepared = result.get();
        synchronized (this) {
            if (stopped || !enabled.getAsBoolean()) {
                Files.deleteIfExists(prepared.staged());
                return;
            }
            var prior = pending;
            pending = prepared;
            log.accept("Lattice " + prepared.version() + " downloaded and verified"
                    + (installWhileRunning ? "; installing for the next launch" : "; will install after this process exits"));
            if (prior != null) {
                try { Files.deleteIfExists(prior.staged()); }
                catch (IOException failure) { log.accept("Could not remove superseded Lattice download: " + failure); }
            }
            installPending(enabled, log);
        }
    }

    private void installPending(BooleanSupplier enabled, Consumer<String> log) throws IOException {
        if (!installWhileRunning || pending == null || !enabled.getAsBoolean()) return;
        var prepared = pending;
        UpdateInstaller.install(prepared.target(), prepared.staged(), prepared.originalHash(), prepared.updateHash());
        // The loaded mod remains the old version. Later checks must compare against the file now on disk.
        installedVersion = prepared.version();
        installedHash = prepared.updateHash();
        pending = null;
        log.accept("Lattice " + installedVersion + " installed on disk; restart to activate. Verified backup retained in "
                + target.getParent().resolve(".lattice-updates"));
    }

    synchronized UpdateDownload.Prepared stop() {
        stopped = true;
        return pending;
    }
}

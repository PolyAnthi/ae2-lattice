package dev.ae2lattice.update;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

import dev.ae2lattice.Lattice;

/** Metadata-only checks for join notices. Never downloads or installs a JAR. */
public final class ReleaseCheck {
    public static final String RELEASES_URL = "https://github.com/" + UpdateRelease.REPOSITORY + "/releases";
    private static final ReleaseCheck CLIENT = new ReleaseCheck(AutoUpdater::fetch,
            Executors.newSingleThreadExecutor(task -> {
                var thread = new Thread(task, "Lattice update notice");
                thread.setDaemon(true);
                return thread;
            }), System::nanoTime);

    private final UpdateDownload.Fetcher fetcher;
    private final Executor executor;
    private final LongSupplier clock;
    private long checkedAt;
    private CompletableFuture<Optional<String>> cached;

    ReleaseCheck(UpdateDownload.Fetcher fetcher, Executor executor, LongSupplier clock) {
        this.fetcher = fetcher;
        this.executor = executor;
        this.clock = clock;
    }

    public static CompletableFuture<Optional<String>> latestVersion(String current) {
        return CLIENT.check(current);
    }

    synchronized CompletableFuture<Optional<String>> check(String current) {
        if (UpdateRelease.normalize(current) == null) return CompletableFuture.completedFuture(Optional.empty());
        long now = clock.getAsLong();
        // One release lookup serves both the client and any server versions, including when the client
        // is already current. Cache failures too, so reconnects cannot hammer GitHub while offline.
        if (cached == null || cached.isDone()
                && now - checkedAt >= TimeUnit.HOURS.toNanos(UpdateConfig.CHECK_INTERVAL_HOURS)) {
            checkedAt = now;
            cached = CompletableFuture.supplyAsync(() -> {
                try { return UpdateDownload.find("0.0.0", fetcher).map(UpdateRelease::version); }
                catch (Exception failure) {
                    Lattice.LOG.debug("Lattice update notice check unavailable: {}", failure.getMessage());
                    return Optional.empty();
                }
            }, executor);
        }
        return cached.thenApply(latest -> latest.filter(version -> UpdateRelease.compare(version, current) > 0));
    }
}

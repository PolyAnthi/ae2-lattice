package dev.ae2lattice.update;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import dev.ae2lattice.Lattice;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.loading.FMLPaths;

/** Opt-in, local-only release updater for either physical client or dedicated server. */
public final class AutoUpdater {
    private static final Set<String> HOSTS = Set.of("api.github.com", "github.com",
            "release-assets.githubusercontent.com", "objects.githubusercontent.com");
    private static ScheduledExecutorService worker;

    public static synchronized void start() {
        if (worker != null || !UpdateConfig.enabled()) return;
        try {
            Path target = ModList.get().getModFileById(Lattice.MOD_ID).getFile().getFilePath().toRealPath();
            Path mods = FMLPaths.MODSDIR.get().toRealPath();
            String current = ModList.get().getModContainerById(Lattice.MOD_ID).orElseThrow().getModInfo().getVersion().toString();
            if (!target.getParent().equals(mods) || !target.getFileName().toString().endsWith(".jar")
                    || UpdateRelease.normalize(current) == null) {
                Lattice.LOG.info("Lattice updater skipped: not a stable standalone JAR in the mods directory");
                return;
            }
            String loadedHash = UpdateInstaller.digest(target);
            // Linux keeps Forge's open ZIP filesystem on the old inode after an atomic rename.
            // Do not truncate the loaded file, or rely on a child surviving a container shutdown.
            boolean liveInstall = System.getProperty("os.name").equalsIgnoreCase("Linux");
            var session = new UpdateSession(target, current, loadedHash, liveInstall);
            worker = Executors.newSingleThreadScheduledExecutor(task -> {
                var thread = new Thread(task, "Lattice release check");
                thread.setDaemon(true);
                return thread;
            });
            report(target, "Lattice updater enabled; running " + current + ", checking every " + UpdateConfig.CHECK_INTERVAL_HOURS
                    + " hours. " + (liveInstall ? "Verified updates install while running; restart activates them."
                    : "Verified updates install through a helper after exit."), false);
            Runtime.getRuntime().addShutdownHook(new Thread(() -> onExit(target, session, liveInstall), "Lattice update at exit"));
            worker.scheduleWithFixedDelay(() -> check(target, session), 0, UpdateConfig.CHECK_INTERVAL_HOURS, TimeUnit.HOURS);
        } catch (Exception failure) {
            Lattice.LOG.warn("Lattice updater could not start: {}", failure.getMessage());
        }
    }

    private static void check(Path target, UpdateSession session) {
        try {
            session.check(AutoUpdater::fetch, UpdateConfig::enabled, message -> report(target, message, false));
        } catch (Exception failure) {
            report(target, "Lattice update check/install failed; keeping the installed JAR and any verified pending download: "
                    + failure, true);
        }
    }

    private static void onExit(Path target, UpdateSession session, boolean liveInstall) {
        // Catch releases published during a play session, without letting an offline endpoint hold exit forever.
        if (UpdateConfig.enabled() && worker != null) {
            try { worker.submit(() -> check(target, session)).get(20, TimeUnit.SECONDS); }
            catch (Exception unavailable) {
                report(target, "Lattice final update check did not finish; keeping the last installed or verified update", false);
            }
        }
        var prepared = session.stop();
        if (worker != null) worker.shutdownNow();
        if (prepared == null || !UpdateConfig.enabled()) return;
        if (liveInstall) {
            report(target, "Lattice " + prepared.version() + " remains staged after an installation failure; check earlier updater errors. "
                    + "No post-exit helper is used on Linux.", true);
            return;
        }
        try {
            // This helper contains only JDK references, not Forge/Minecraft or the loaded Lattice JAR.
            Path directory = prepared.staged().getParent();
            Path helperRoot = directory.resolve("helper");
            String resource = UpdateInstaller.class.getName().replace('.', '/') + ".class";
            Path helperFile = helperRoot.resolve(resource);
            Files.createDirectories(helperFile.getParent());
            if (!helperFile.getParent().toRealPath().startsWith(directory.toRealPath())) throw new IOException("Invalid helper directory");
            try (var in = UpdateInstaller.class.getResourceAsStream("/" + resource)) {
                if (in == null) throw new IOException("Update helper is missing");
                Files.write(helperFile, in.readAllBytes(), StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING,
                        LinkOption.NOFOLLOW_LINKS);
            }
            boolean windows = System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win");
            Path java = Path.of(System.getProperty("java.home"), "bin", windows ? "javaw.exe" : "java");
            var process = new ProcessBuilder(java.toString(), "-cp", helperRoot.toString(), UpdateInstaller.class.getName(),
                    Long.toString(ProcessHandle.current().pid()), prepared.target().toString(), prepared.staged().toString(),
                    prepared.originalHash(), prepared.updateHash());
            process.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.appendTo(directory.resolve("updater.log").toFile()));
            process.start();
            report(target, "Lattice updater helper started for " + prepared.version()
                    + "; will replace the JAR after exit and keep a verified backup in " + directory, false);
        } catch (Exception failure) {
            report(target, "Lattice updater helper could not start; installed JAR unchanged: " + failure, true);
        }
    }

    private static void report(Path target, String message, boolean warning) {
        // Log4j may already be shutting down when our exit hook runs; retain a separate diagnostic log.
        if (warning) Lattice.LOG.warn("{}", message);
        else Lattice.LOG.info("{}", message);
        try {
            Path directory = target.getParent().resolve(".lattice-updates");
            Files.createDirectories(directory);
            if (!directory.equals(directory.toRealPath())) throw new IOException("Invalid update log directory");
            Files.writeString(directory.resolve("updater.log"), Instant.now() + " " + message + System.lineSeparator(),
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND, LinkOption.NOFOLLOW_LINKS);
        } catch (Exception failure) {
            Lattice.LOG.warn("Could not write Lattice updater.log: {}", failure.toString());
        }
    }

    static byte[] fetch(URI uri, long limit) throws IOException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        for (int redirects = 0; redirects <= 5; redirects++) {
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                    || !HOSTS.contains(uri.getHost().toLowerCase(Locale.ROOT))
                    || uri.getUserInfo() != null || uri.getPort() != -1 && uri.getPort() != 443) {
                throw new IOException("Update URL is not a trusted GitHub HTTPS endpoint");
            }
            var connection = (HttpURLConnection) uri.toURL().openConnection();
            connection.setConnectTimeout(10_000);
            connection.setReadTimeout(15_000);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("User-Agent", "AE2-Lattice-Updater");
            connection.setRequestProperty("Accept", "api.github.com".equals(uri.getHost()) ? "application/vnd.github+json" : "application/octet-stream");
            try {
                int status = connection.getResponseCode();
                if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
                    String location = connection.getHeaderField("Location");
                    if (location == null) throw new IOException("Update redirect is missing a location");
                    uri = uri.resolve(location);
                    continue;
                }
                if (status != 200) throw new IOException("GitHub returned HTTP " + status);
                if (connection.getContentLengthLong() > limit) throw new IOException("Update response exceeds size limit");
                try (var input = connection.getInputStream(); var data = new ByteArrayOutputStream()) {
                    byte[] buffer = new byte[8192];
                    int count;
                    while ((count = input.read(buffer)) != -1) {
                        if (Thread.currentThread().isInterrupted() || System.nanoTime() > deadline) throw new IOException("Update download interrupted or timed out");
                        if ((long) data.size() + count > limit) throw new IOException("Update response exceeds size limit");
                        data.write(buffer, 0, count);
                    }
                    return data.toByteArray();
                }
            } finally {
                connection.disconnect();
            }
        }
        throw new IOException("Too many update redirects");
    }

    private AutoUpdater() {}
}

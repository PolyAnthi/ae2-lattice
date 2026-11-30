package dev.ae2lattice.update;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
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
    private static volatile UpdateDownload.Prepared pending;
    private static volatile boolean stopping;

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
            worker = Executors.newSingleThreadScheduledExecutor(task -> {
                var thread = new Thread(task, "Lattice release check");
                thread.setDaemon(true);
                return thread;
            });
            Runtime.getRuntime().addShutdownHook(new Thread(() -> onExit(target, current, loadedHash), "Lattice update at exit"));
            worker.scheduleWithFixedDelay(() -> check(target, current, loadedHash), 0, UpdateConfig.CHECK_INTERVAL_HOURS, TimeUnit.HOURS);
        } catch (Exception failure) {
            Lattice.LOG.warn("Lattice updater could not start: {}", failure.getMessage());
        }
    }

    private static void check(Path target, String current, String loadedHash) {
        if (stopping || !UpdateConfig.enabled()) return;
        try {
            var prior = pending;
            String newest = prior == null ? current : prior.version();
            var result = UpdateDownload.prepare(target, newest, loadedHash, AutoUpdater::fetch);
            if (result.isEmpty()) return;
            var prepared = result.get();
            synchronized (AutoUpdater.class) {
                if (stopping || !UpdateConfig.enabled()) {
                    Files.deleteIfExists(prepared.staged());
                    return;
                }
                pending = prepared;
            }
            if (prior != null) Files.deleteIfExists(prior.staged());
            Lattice.LOG.info("Lattice {} downloaded and verified; will install after this process exits", prepared.version());
        } catch (Exception failure) {
            Lattice.LOG.warn("Lattice update check failed; installed JAR unchanged: {}", failure.getMessage());
        }
    }

    private static void onExit(Path target, String current, String loadedHash) {
        // Catch releases published during a play session, without letting an offline endpoint hold exit forever.
        if (UpdateConfig.enabled() && worker != null) {
            try { worker.submit(() -> check(target, current, loadedHash)).get(20, TimeUnit.SECONDS); }
            catch (Exception unavailable) {
                Lattice.LOG.info("Lattice final update check did not finish; using any previously verified download");
            }
        }
        final UpdateDownload.Prepared prepared;
        synchronized (AutoUpdater.class) {
            stopping = true;
            prepared = pending;
        }
        if (worker != null) worker.shutdownNow();
        if (prepared == null || !UpdateConfig.enabled()) return;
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
            Lattice.LOG.info("Lattice updater will replace the JAR after exit; previous JAR retained in {}", directory);
        } catch (Exception failure) {
            Lattice.LOG.warn("Lattice update was not installed; installed JAR unchanged: {}", failure.getMessage());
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

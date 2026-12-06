package dev.ae2lattice.update;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.*;

public class UpdateSessionTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    private final ArrayList<String> messages = new ArrayList<>();

    @Test
    public void liveUpdatesInstallImmediatelyAndLaterChecksUseTheVersionOnDisk() throws Exception {
        Path target = installed();
        String originalHash = UpdateInstaller.digest(target);
        var session = new UpdateSession(target, "1.0.7", originalHash, true);
        var downloads = new AtomicInteger();
        var first = release("1.0.8", downloads);
        session.check(first, () -> true, messages::add);
        assertArrayEquals(UpdateTest.jar("1.0.8", "9", "1.20.1"), Files.readAllBytes(target));
        String firstHash = UpdateInstaller.digest(target);
        session.check(first, () -> true, messages::add);
        assertEquals("Same release must not be downloaded again", 1, downloads.get());
        session.check(release("1.0.9", downloads), () -> true, messages::add);
        assertEquals(2, downloads.get());
        assertArrayEquals(UpdateTest.jar("1.0.9", "9", "1.20.1"), Files.readAllBytes(target));
        assertEquals(originalHash, UpdateInstaller.digest(backup(target, originalHash)));
        assertEquals(firstHash, UpdateInstaller.digest(backup(target, firstHash)));
        assertTrue(messages.stream().anyMatch(message -> message.contains("1.0.8 installed on disk; restart to activate")));
        assertNull("Successful live installs must not be passed to a shutdown helper", session.stop());
    }

    @Test
    public void deferredUpdatesKeepTheLoadedJarAndHandOnlyTheNewestDownloadToTheHelper() throws Exception {
        Path target = installed();
        byte[] original = Files.readAllBytes(target);
        var session = new UpdateSession(target, "1.0.7", UpdateInstaller.digest(target), false);
        var downloads = new AtomicInteger();
        session.check(release("1.0.8", downloads), () -> true, messages::add);
        session.check(release("1.0.8", downloads), () -> true, messages::add);
        session.check(release("1.0.9", downloads), () -> true, messages::add);
        assertEquals(2, downloads.get());
        assertArrayEquals(original, Files.readAllBytes(target));
        var pending = session.stop();
        assertEquals("1.0.9", pending.version());
        try (var files = Files.list(pending.staged().getParent())) { assertEquals(1, files.count()); }
        UpdateInstaller.install(target, pending.staged(), pending.originalHash(), pending.updateHash());
        assertArrayEquals(UpdateTest.jar("1.0.9", "9", "1.20.1"), Files.readAllBytes(target));
    }

    @Test
    public void failedInstallKeepsTheOldJarAndRetriesVerifiedDownloadEvenWhenOffline() throws Exception {
        Path target = installed();
        String originalHash = UpdateInstaller.digest(target);
        Files.createDirectory(target.getParent().resolve(".lattice-updates"));
        Path backup = Files.writeString(backup(target, originalHash), "bad backup");
        var session = new UpdateSession(target, "1.0.7", originalHash, true);
        assertThrows(IOException.class, () -> session.check(release("1.0.8", new AtomicInteger()), () -> true, messages::add));
        assertEquals(originalHash, UpdateInstaller.digest(target));
        // Once the unsafe backup is fixed, retry installation before trying the unavailable network.
        Files.delete(backup);
        assertThrows(IOException.class, () -> session.check((uri, limit) -> {
            assertArrayEquals(UpdateTest.jar("1.0.8", "9", "1.20.1"), Files.readAllBytes(target));
            throw new IOException("offline");
        }, () -> true, messages::add));
        assertNull(session.stop());
        assertEquals(originalHash, UpdateInstaller.digest(backup));
    }

    @Test
    public void manualReplacementAfterLiveUpdateIsNotOverwritten() throws Exception {
        Path target = installed();
        var session = new UpdateSession(target, "1.0.7", UpdateInstaller.digest(target), true);
        session.check(release("1.0.8", new AtomicInteger()), () -> true, messages::add);
        Files.writeString(target, "manual replacement");
        assertThrows(IOException.class, () -> session.check((uri, limit) -> {
            fail("Do not download over a manually changed installation");
            return null;
        }, () -> true, messages::add));
        assertEquals("manual replacement", Files.readString(target));
    }

    @Test
    public void corruptPendingDownloadIsRecheckedBeforeRetry() throws Exception {
        Path target = installed();
        String originalHash = UpdateInstaller.digest(target);
        Path updates = Files.createDirectory(target.getParent().resolve(".lattice-updates"));
        Path backup = Files.writeString(backup(target, originalHash), "bad backup");
        var session = new UpdateSession(target, "1.0.7", originalHash, true);
        assertThrows(IOException.class, () -> session.check(release("1.0.8", new AtomicInteger()), () -> true, messages::add));
        try (var files = Files.list(updates)) {
            Files.writeString(files.filter(file -> file.toString().endsWith(".download")).findFirst().orElseThrow(), "corrupt");
        }
        Files.delete(backup);
        assertThrows(IOException.class, () -> session.check((uri, limit) -> {
            fail("Unsafe pending update must fail before checking GitHub");
            return null;
        }, () -> true, messages::add));
        assertEquals(originalHash, UpdateInstaller.digest(target));
        assertNotNull(session.stop());
    }

    @Test
    public void disablingDuringDownloadDiscardsItWithoutInstalling() throws Exception {
        Path target = installed();
        String originalHash = UpdateInstaller.digest(target);
        var session = new UpdateSession(target, "1.0.7", originalHash, true);
        var enabled = new AtomicBoolean(false);
        session.check((uri, limit) -> { fail("Disabled updater must not contact GitHub"); return null; }, enabled::get, messages::add);
        enabled.set(true);
        var fetcher = release("1.0.8", new AtomicInteger());
        session.check((uri, limit) -> {
            byte[] response = fetcher.get(uri, limit);
            if (!uri.equals(UpdateDownload.RELEASES)) enabled.set(false);
            return response;
        }, enabled::get, messages::add);
        assertEquals(originalHash, UpdateInstaller.digest(target));
        try (var files = Files.list(target.getParent().resolve(".lattice-updates"))) { assertEquals(0, files.count()); }
        assertNull(session.stop());
    }

    @Test
    public void shutdownDoesNotWaitForAnUnfinishedDownloadOrAllowItToInstallLater() throws Exception {
        Path target = installed();
        String originalHash = UpdateInstaller.digest(target);
        var session = new UpdateSession(target, "1.0.7", originalHash, true);
        var entered = new CountDownLatch(1);
        var finishDownload = new CountDownLatch(1);
        var executor = Executors.newFixedThreadPool(2);
        try {
            var fetcher = release("1.0.8", new AtomicInteger());
            var check = executor.submit(() -> {
                session.check((uri, limit) -> {
                    if (!uri.equals(UpdateDownload.RELEASES)) {
                        entered.countDown();
                        try {
                            if (!finishDownload.await(5, TimeUnit.SECONDS)) throw new IOException("Test download timed out");
                        } catch (InterruptedException interrupted) { throw new IOException(interrupted); }
                    }
                    return fetcher.get(uri, limit);
                }, () -> true, messages::add);
                return null;
            });
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            assertNull(executor.submit(session::stop).get(2, TimeUnit.SECONDS));
            finishDownload.countDown();
            check.get(5, TimeUnit.SECONDS);
            assertEquals(originalHash, UpdateInstaller.digest(target));
            try (var files = Files.list(target.getParent().resolve(".lattice-updates"))) { assertEquals(0, files.count()); }
            session.check((uri, limit) -> { fail("Stopped session must not check again"); return null; }, () -> true, messages::add);
        } finally {
            finishDownload.countDown();
            executor.shutdownNow();
        }
    }

    private Path installed() throws IOException {
        Path mods = temp.newFolder("mods with spaces").toPath().toRealPath();
        return Files.write(mods.resolve("lattice.jar"), UpdateTest.jar("1.0.7", "9", "1.20.1"));
    }

    private static Path backup(Path target, String hash) {
        return target.getParent().resolve(".lattice-updates").resolve(target.getFileName() + "." + hash + ".bak");
    }

    private static UpdateDownload.Fetcher release(String version, AtomicInteger downloads) throws IOException {
        byte[] jar = UpdateTest.jar(version, "9", "1.20.1");
        byte[] metadata = UpdateTest.metadata(UpdateTest.release(version, jar));
        return (uri, limit) -> {
            if (uri.equals(UpdateDownload.RELEASES)) return metadata;
            downloads.incrementAndGet();
            return jar;
        };
    }
}

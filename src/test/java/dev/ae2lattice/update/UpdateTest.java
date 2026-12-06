package dev.ae2lattice.update;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import com.electronwill.nightconfig.core.file.CommentedFileConfig;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.*;

public class UpdateTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    @After public void unloadConfig() { UpdateConfig.SPEC.setConfig(null); }

    @Test
    public void updatesDefaultOffAndOptInSurvivesReload() throws Exception {
        Path file = temp.newFile("updates.toml").toPath();
        try (var config = CommentedFileConfig.builder(file).sync().build()) {
            config.load();
            UpdateConfig.SPEC.setConfig(config);
            assertFalse(UpdateConfig.enabled());
            AutoUpdater.start(); // Off must return before accessing ModList or starting network work.
            UpdateConfig.ENABLED.set(true);
            UpdateConfig.ENABLED.save();
        }
        UpdateConfig.SPEC.setConfig(null);
        try (var config = CommentedFileConfig.builder(file).sync().build()) {
            config.load();
            UpdateConfig.SPEC.setConfig(config);
            assertTrue(UpdateConfig.enabled());
        }
    }

    @Test
    public void versionsAreNumericAndNeverDowngradeOrInstallPrereleases() throws Exception {
        byte[] jar = jar("1.0.10", "9", "1.20.1");
        var releases = new JsonArray();
        releases.add(release("1.0.10", jar));
        releases.add(release("1.0.9", jar));
        assertEquals("1.0.10", UpdateRelease.select(releases, "1.0.9").orElseThrow().version());
        assertTrue(UpdateRelease.select(releases, "1.0.10").isEmpty());
        assertTrue(UpdateRelease.select(releases, "2.0.0").isEmpty());
        assertTrue(UpdateRelease.select(releases, "1.0.4-dev").isEmpty());
        assertTrue(UpdateRelease.compare("1.10.0", "1.9.99") > 0);
    }

    @Test
    public void rejectsDraftPrereleaseMissingDigestAndWrongGameAssets() throws Exception {
        var releases = new JsonArray();
        byte[] jar = jar("1.0.5", "9", "1.20.1");
        var draft = release("1.0.5", jar);
        draft.addProperty("draft", true);
        releases.add(draft);
        var prerelease = release("1.0.6", jar);
        prerelease.addProperty("prerelease", true);
        releases.add(prerelease);
        var noDigest = release("1.0.7", jar);
        asset(noDigest).remove("digest");
        releases.add(noDigest);
        var wrongGame = release("1.0.8", jar);
        asset(wrongGame).addProperty("name", "ae2lattice-1.21.1-1.0.8.jar");
        releases.add(wrongGame);
        assertTrue(UpdateRelease.select(releases, "1.0.4").isEmpty());
    }

    @Test
    public void rejectsExternalDownloadsAndDuplicateAssets() throws Exception {
        byte[] jar = jar("1.0.5", "9", "1.20.1");
        var releases = new JsonArray();
        var external = release("1.0.5", jar);
        asset(external).addProperty("browser_download_url", "https://example.com/lattice.jar");
        releases.add(external);
        var duplicate = release("1.0.6", jar);
        duplicate.getAsJsonArray("assets").add(asset(duplicate).deepCopy());
        releases.add(duplicate);
        assertTrue(UpdateRelease.select(releases, "1.0.4").isEmpty());
        assertThrows(IOException.class, () -> AutoUpdater.fetch(java.net.URI.create("http://github.com/test"), 100));
        assertThrows(IOException.class, () -> AutoUpdater.fetch(java.net.URI.create("https://example.com/test"), 100));
    }

    @Test
    public void downloadIsVerifiedAndStagedWithoutChangingInstalledJar() throws Exception {
        Path target = installed();
        byte[] old = Files.readAllBytes(target);
        byte[] jar = jar("1.0.5", "9", "1.20.1");
        var calls = new AtomicInteger();
        var prepared = UpdateDownload.prepare(target, "1.0.4", hash(old), (uri, limit) -> {
            calls.incrementAndGet();
            return uri.equals(UpdateDownload.RELEASES) ? metadata(release("1.0.5", jar)) : jar;
        }).orElseThrow();
        assertEquals(2, calls.get());
        assertArrayEquals(old, Files.readAllBytes(target));
        assertArrayEquals(jar, Files.readAllBytes(prepared.staged()));
        assertEquals(target.getParent().resolve(".lattice-updates"), prepared.staged().getParent());
        assertTrue(prepared.staged().toString().endsWith(".download"));
        assertEquals(hash(old), prepared.originalHash());
    }

    @Test
    public void emptyReleaseListAndOfflineChecksLeaveInstalledJarUntouched() throws Exception {
        Path target = installed();
        byte[] old = Files.readAllBytes(target);
        assertTrue(UpdateDownload.prepare(target, "1.0.4", hash(old), (uri, limit) -> "[]".getBytes(StandardCharsets.UTF_8)).isEmpty());
        assertThrows(IOException.class, () -> UpdateDownload.prepare(target, "1.0.4", hash(old), (uri, limit) -> { throw new IOException("offline"); }));
        assertArrayEquals(old, Files.readAllBytes(target));
        assertFalse(Files.exists(target.getParent().resolve(".lattice-updates")));
    }

    @Test
    public void failedOrTruncatedDownloadRemovesPartialFileAndKeepsInstalledJar() throws Exception {
        Path target = installed();
        byte[] jar = jar("1.0.5", "9", "1.20.1");
        assertThrows(IOException.class, () -> UpdateDownload.prepare(target, "1.0.4", UpdateInstaller.digest(target), (uri, limit) ->
                uri.equals(UpdateDownload.RELEASES) ? metadata(release("1.0.5", jar)) : new byte[10]));
        try (var files = Files.list(target.getParent().resolve(".lattice-updates"))) { assertEquals(0, files.count()); }
        assertEquals("old mod", Files.readString(target));
    }

    @Test
    public void manualReplacementSinceStartupOrDuringDownloadIsNeverOverwritten() throws Exception {
        Path target = installed();
        String loadedHash = UpdateInstaller.digest(target);
        byte[] jar = jar("1.0.5", "9", "1.20.1");
        Files.writeString(target, "manual update");
        assertThrows(IOException.class, () -> UpdateDownload.prepare(target, "1.0.4", loadedHash,
                (uri, limit) -> { fail("A manually replaced JAR must not trigger a download"); return null; }));
        assertEquals("manual update", Files.readString(target));
        Files.writeString(target, "old mod");
        assertThrows(IOException.class, () -> UpdateDownload.prepare(target, "1.0.4", loadedHash, (uri, limit) -> {
            if (uri.equals(UpdateDownload.RELEASES)) return metadata(release("1.0.5", jar));
            Files.writeString(target, "manual update");
            return jar;
        }));
        assertEquals("manual update", Files.readString(target));
        try (var files = Files.list(target.getParent().resolve(".lattice-updates"))) { assertEquals(0, files.count()); }
    }

    @Test
    public void checksumAndManifestMustAgreeWithTheReleaseAndCompatibilityContract() throws Exception {
        Path file = temp.newFile("candidate.download").toPath();
        byte[] good = jar("1.0.5", "9", "1.20.1");
        var selected = UpdateRelease.select(array(release("1.0.5", good)), "1.0.4").orElseThrow();
        Files.write(file, new byte[good.length]);
        assertThrows(IOException.class, () -> selected.verify(file));
        for (byte[] incompatible : new byte[][] {jar("1.0.6", "9", "1.20.1"), jar("1.0.5", "10", "1.20.1"), jar("1.0.5", "9", "1.21.1")}) {
            Files.write(file, incompatible);
            var release = UpdateRelease.select(array(release("1.0.5", incompatible)), "1.0.4").orElseThrow();
            assertThrows(IOException.class, () -> release.verify(file));
        }
    }

    @Test
    public void installKeepsBackupAndRefusesChangedInstalledOrDownloadedFiles() throws Exception {
        Path target = installed();
        Path updates = Files.createDirectory(target.getParent().resolve(".lattice-updates"));
        Path staged = Files.writeString(updates.resolve("new.download"), "new mod");
        String oldHash = UpdateInstaller.digest(target), newHash = UpdateInstaller.digest(staged);
        Files.writeString(target, "manually replaced mod");
        assertThrows(IOException.class, () -> UpdateInstaller.install(target, staged, oldHash, newHash));
        assertEquals("manually replaced mod", Files.readString(target));
        Files.writeString(target, "old mod");
        Files.writeString(staged, "corrupt download");
        assertThrows(IOException.class, () -> UpdateInstaller.install(target, staged, oldHash, newHash));
        assertEquals("old mod", Files.readString(target));
        Files.writeString(staged, "new mod");
        UpdateInstaller.install(target, staged, oldHash, newHash);
        assertEquals("new mod", Files.readString(target));
        assertFalse(Files.exists(staged));
        assertEquals("old mod", Files.readString(updates.resolve(target.getFileName() + "." + oldHash + ".bak")));
    }

    @Test
    public void invalidBackupOrOutsideStagingPathCannotReplaceJar() throws Exception {
        Path target = installed();
        Path updates = Files.createDirectory(target.getParent().resolve(".lattice-updates"));
        Path staged = Files.writeString(updates.resolve("new.download"), "new mod");
        String oldHash = UpdateInstaller.digest(target), newHash = UpdateInstaller.digest(staged);
        Path outside = Files.writeString(target.getParent().resolve("outside.download"), "new mod");
        assertThrows(IOException.class, () -> UpdateInstaller.install(target, outside, oldHash, newHash));
        Files.writeString(updates.resolve(target.getFileName() + "." + oldHash + ".bak"), "bad backup");
        assertThrows(IOException.class, () -> UpdateInstaller.install(target, staged, oldHash, newHash));
        assertEquals("old mod", Files.readString(target));
    }

    private Path installed() throws IOException {
        // Match the canonical installation path used by AutoUpdater, including Windows TEMP aliases.
        Path mods = temp.newFolder("mods").toPath().toRealPath();
        return Files.writeString(mods.resolve("lattice.jar"), "old mod");
    }

    static byte[] jar(String version, String protocol, String minecraft) throws IOException {
        var manifest = new Manifest();
        var a = manifest.getMainAttributes();
        a.put(Attributes.Name.MANIFEST_VERSION, "1.0");
        a.putValue("Specification-Title", "ae2lattice");
        a.putValue("Implementation-Version", version);
        a.putValue("Lattice-Update-Repository", UpdateRelease.REPOSITORY);
        a.putValue("Lattice-Minecraft", minecraft);
        a.putValue("Lattice-Loader", "forge");
        a.putValue("Lattice-Base-Protocol", protocol);
        a.putValue("Lattice-Update-Format", "1");
        var data = new ByteArrayOutputStream();
        try (var jar = new JarOutputStream(data)) {
            var manifestEntry = new JarEntry("META-INF/MANIFEST.MF");
            manifestEntry.setTime(0);
            jar.putNextEntry(manifestEntry);
            manifest.write(jar);
            jar.closeEntry();
            for (String name : new String[] {"META-INF/mods.toml", "dev/ae2lattice/Lattice.class"}) {
                var entry = new JarEntry(name);
                entry.setTime(0);
                jar.putNextEntry(entry);
                jar.write(("test fixture " + version).getBytes(StandardCharsets.UTF_8));
                jar.closeEntry();
            }
        }
        return data.toByteArray();
    }

    static JsonObject release(String version, byte[] jar) {
        var release = new JsonObject();
        release.addProperty("tag_name", "v" + version);
        release.addProperty("draft", false);
        release.addProperty("prerelease", false);
        release.addProperty("published_at", "2026-11-30T00:00:00Z");
        var asset = new JsonObject();
        String name = "ae2lattice-1.20.1-" + version + ".jar";
        asset.addProperty("name", name);
        asset.addProperty("state", "uploaded");
        asset.addProperty("size", jar.length);
        asset.addProperty("digest", "sha256:" + hash(jar));
        asset.addProperty("browser_download_url", "https://github.com/" + UpdateRelease.REPOSITORY + "/releases/download/v" + version + "/" + name);
        release.add("assets", array(asset));
        return release;
    }

    private static String hash(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch (Exception impossible) { throw new AssertionError(impossible); }
    }
    private static JsonObject asset(JsonObject release) { return release.getAsJsonArray("assets").get(0).getAsJsonObject(); }
    private static JsonArray array(JsonObject object) { var array = new JsonArray(); array.add(object); return array; }
    static byte[] metadata(JsonObject release) { return array(release).toString().getBytes(StandardCharsets.UTF_8); }
}

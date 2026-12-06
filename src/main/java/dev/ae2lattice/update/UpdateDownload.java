package dev.ae2lattice.update;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Optional;

import com.google.gson.JsonParser;

/** Download/validation only stages files; UpdateSession decides when verified updates can be installed. */
final class UpdateDownload {
    static final URI RELEASES = URI.create("https://api.github.com/repos/" + UpdateRelease.REPOSITORY + "/releases?per_page=100");
    interface Fetcher { byte[] get(URI uri, long limit) throws IOException; }
    record Prepared(Path target, Path staged, String originalHash, String updateHash, String version) {}

    static Optional<UpdateRelease> find(String current, Fetcher fetcher) throws IOException {
        if (UpdateRelease.normalize(current) == null) return Optional.empty();
        byte[] metadata = fetcher.get(RELEASES, 2 * 1024 * 1024);
        try {
            return UpdateRelease.select(JsonParser.parseString(new String(metadata, StandardCharsets.UTF_8)).getAsJsonArray(), current);
        } catch (RuntimeException malformed) {
            throw new IOException("Invalid GitHub release response", malformed);
        }
    }

    static Optional<Prepared> prepare(Path target, String current, String originalHash, Fetcher fetcher) throws IOException {
        if (UpdateRelease.normalize(current) == null) return Optional.empty();
        if (!Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS) || !target.getFileName().toString().endsWith(".jar")) {
            throw new IOException("Updater requires a regular installed JAR");
        }
        target = target.toRealPath();
        if (!originalHash.equals(UpdateInstaller.digest(target))) throw new IOException("Installed JAR changed outside the updater");
        var release = find(current, fetcher);
        if (release.isEmpty()) return Optional.empty();
        var selected = release.get();
        Path directory = target.getParent().resolve(".lattice-updates");
        Files.createDirectories(directory);
        if (!directory.toRealPath().equals(directory)) throw new IOException("Update directory is a symbolic link");
        Path staged = Files.createTempFile(directory, "lattice-" + selected.version() + "-", ".download");
        boolean ready = false;
        try {
            byte[] data = fetcher.get(selected.download(), selected.size());
            if (data.length != selected.size()) throw new IOException("Incomplete update download");
            Files.write(staged, data);
            selected.verify(staged);
            if (!originalHash.equals(UpdateInstaller.digest(target))) throw new IOException("Installed JAR changed during download");
            ready = true;
            return Optional.of(new Prepared(target, staged, originalHash, selected.sha256(), selected.version()));
        } finally {
            if (!ready) Files.deleteIfExists(staged);
        }
    }

    private UpdateDownload() {}
}

package dev.ae2lattice.update;

import java.io.IOException;
import java.math.BigInteger;
import java.net.URI;
import java.nio.file.Path;
import java.util.Optional;
import java.util.jar.JarFile;
import java.util.regex.Pattern;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

/** Only published, stable, newer releases with an exact compatible asset and a GitHub SHA-256 digest. */
record UpdateRelease(String version, URI download, String sha256, long size) {
    static final String REPOSITORY = "PolyAnthi/ae2-lattice";
    static final String MINECRAFT = "1.20.1";
    static final long MAX_BYTES = 32 * 1024 * 1024;
    private static final Pattern VERSION = Pattern.compile("v?(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)");
    private static final Pattern DIGEST = Pattern.compile("sha256:[0-9a-fA-F]{64}");

    static Optional<UpdateRelease> select(JsonArray releases, String current) {
        if (normalize(current) == null) return Optional.empty();
        UpdateRelease best = null;
        for (var element : releases) {
            try {
                var release = element.getAsJsonObject();
                if (release.get("draft").getAsBoolean() || release.get("prerelease").getAsBoolean()
                        || release.get("published_at") == null || release.get("published_at").isJsonNull()) continue;
                String tag = release.get("tag_name").getAsString();
                String version = normalize(tag);
                if (version == null || compare(version, current) <= 0 || best != null && compare(version, best.version) <= 0) continue;
                String filename = "ae2lattice-" + MINECRAFT + "-" + version + ".jar";
                UpdateRelease candidate = null;
                int matches = 0;
                for (var assetElement : release.getAsJsonArray("assets")) {
                    JsonObject asset = assetElement.getAsJsonObject();
                    if (!filename.equals(asset.get("name").getAsString())) continue;
                    matches++;
                    String digest = asset.get("digest").getAsString();
                    long size = asset.get("size").getAsLong();
                    URI download = URI.create(asset.get("browser_download_url").getAsString());
                    URI expected = URI.create("https://github.com/" + REPOSITORY + "/releases/download/" + tag + "/" + filename);
                    if ("uploaded".equals(asset.get("state").getAsString()) && DIGEST.matcher(digest).matches()
                            && size > 0 && size <= MAX_BYTES && expected.equals(download)) {
                        candidate = new UpdateRelease(version, download, digest.substring(7).toLowerCase(java.util.Locale.ROOT), size);
                    }
                }
                if (matches == 1 && candidate != null) best = candidate;
            } catch (RuntimeException malformed) {
                // A malformed release is not an instruction to change the installation.
            }
        }
        return Optional.ofNullable(best);
    }

    static String normalize(String version) {
        if (version == null || !VERSION.matcher(version).matches()) return null;
        return version.startsWith("v") ? version.substring(1) : version;
    }

    static int compare(String first, String second) {
        String a = normalize(first), b = normalize(second);
        if (a == null || b == null) throw new IllegalArgumentException("Not a stable release version");
        var partsA = a.split("\\.");
        var partsB = b.split("\\.");
        for (int i = 0; i < 3; i++) {
            int comparison = new BigInteger(partsA[i]).compareTo(new BigInteger(partsB[i]));
            if (comparison != 0) return comparison;
        }
        return 0;
    }

    void verify(Path file) throws IOException {
        if (java.nio.file.Files.size(file) != size || !sha256.equals(UpdateInstaller.digest(file))) {
            throw new IOException("Update size or SHA-256 does not match the release asset");
        }
        try (var jar = new JarFile(file.toFile())) {
            var manifest = jar.getManifest();
            if (manifest == null) throw new IOException("Update has no manifest");
            var attributes = manifest.getMainAttributes();
            if (!version.equals(attributes.getValue("Implementation-Version"))
                    || !"ae2lattice".equals(attributes.getValue("Specification-Title"))
                    || !REPOSITORY.equals(attributes.getValue("Lattice-Update-Repository"))
                    || !MINECRAFT.equals(attributes.getValue("Lattice-Minecraft"))
                    || !"forge".equals(attributes.getValue("Lattice-Loader"))
                    || !"9".equals(attributes.getValue("Lattice-Base-Protocol"))
                    || !"1".equals(attributes.getValue("Lattice-Update-Format"))
                    || jar.getJarEntry("META-INF/mods.toml") == null
                    || jar.getJarEntry("dev/ae2lattice/Lattice.class") == null) {
                throw new IOException("Update is not a compatible Lattice release from this fork");
            }
        }
    }
}

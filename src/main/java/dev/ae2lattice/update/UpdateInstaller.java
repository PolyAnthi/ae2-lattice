package dev.ae2lattice.update;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.concurrent.TimeUnit;

/** Atomic installer; also a standalone JDK-only helper for platforms with loaded-JAR locks. */
public final class UpdateInstaller {
    public static void main(String[] args) {
        try {
            if (args.length != 5) throw new IOException("Invalid update arguments");
            long parent = Long.parseLong(args[0]);
            if (parent == ProcessHandle.current().pid()) throw new IOException("Cannot wait for self");
            System.out.println(Instant.now() + " Lattice updater helper started; waiting for process " + parent);
            var process = ProcessHandle.of(parent);
            if (process.isPresent()) process.get().onExit().get(180, TimeUnit.SECONDS);
            System.out.println(Instant.now() + " Parent exited; verifying and installing Lattice update");
            Path target = Path.of(args[1]), staged = Path.of(args[2]);
            // Allow brief antivirus/launcher locks to clear after the game JVM exits.
            IOException failure = null;
            for (int attempt = 0; attempt < 30; attempt++) {
                try {
                    install(target, staged, args[3], args[4]);
                    System.out.println(Instant.now() + " Lattice update installed: " + target.getFileName());
                    return;
                } catch (java.nio.file.FileSystemException locked) {
                    failure = locked;
                    Thread.sleep(1000);
                }
            }
            throw failure;
        } catch (Exception failure) {
            System.err.println(Instant.now() + " Lattice update not installed: " + failure);
            System.exit(1);
        }
    }

    static void install(Path target, Path staged, String originalHash, String updateHash) throws IOException {
        target = target.toAbsolutePath().normalize();
        staged = staged.toAbsolutePath().normalize();
        Path mods = target.getParent();
        Path updates = mods.resolve(".lattice-updates");
        if (!mods.equals(mods.toRealPath()) || !updates.equals(updates.toRealPath())
                || !staged.getParent().equals(updates) || !staged.getFileName().toString().endsWith(".download")
                || !target.getFileName().toString().endsWith(".jar")
                || !Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)
                || !Files.isRegularFile(staged, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Update paths are not regular files in this installation");
        }
        if (!originalHash.equals(digest(target))) throw new IOException("Installed JAR changed after the update was prepared");
        if (!updateHash.equals(digest(staged))) throw new IOException("Staged update checksum changed");
        Path backup = updates.resolve(target.getFileName() + "." + originalHash + ".bak");
        if (!Files.exists(backup, LinkOption.NOFOLLOW_LINKS)) Files.copy(target, backup);
        if (!Files.isRegularFile(backup, LinkOption.NOFOLLOW_LINKS) || !originalHash.equals(digest(backup))) {
            throw new IOException("Could not verify the backup; keeping the installed JAR");
        }
        if (!originalHash.equals(digest(target)) || !updateHash.equals(digest(staged))) {
            throw new IOException("Installed or staged JAR changed while verifying the backup");
        }
        // Never remove the installed JAR first. Unsupported atomic replacement leaves it untouched.
        Files.move(staged, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    static String digest(Path file) throws IOException {
        try {
            var sha = MessageDigest.getInstance("SHA-256");
            try (var in = Files.newInputStream(file)) {
                byte[] buffer = new byte[8192];
                int count;
                while ((count = in.read(buffer)) != -1) sha.update(buffer, 0, count);
            }
            return HexFormat.of().formatHex(sha.digest());
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    private UpdateInstaller() {}
}

package dev.ae2lattice.update;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import cpw.mods.jarhandling.SecureJar;
import cpw.mods.jarhandling.impl.SimpleJarMetadata;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.*;

public class UpdateLoadedJarTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void forgeReadsTheOriginalArchiveAfterAtomicReplacement() throws Exception {
        Path mods = temp.newFolder("mods with spaces").toPath().toRealPath();
        Path target = Files.write(mods.resolve("lattice.jar"), UpdateTest.jar("1.0.7", "9", "1.20.1"));
        Path updates = Files.createDirectory(mods.resolve(".lattice-updates"));
        Path staged = Files.write(updates.resolve("new.download"), UpdateTest.jar("1.0.8", "9", "1.20.1"));
        // Use Forge's actual archive reader in a fresh JVM with its required module opens.
        // This also ensures no test JVM archive locks leak into TemporaryFolder cleanup on Windows.
        String classpath = location(ArchiveProbe.class) + File.pathSeparator + location(UpdateInstaller.class)
                + File.pathSeparator + location(SecureJar.class);
        Path output = temp.getRoot().toPath().resolve("probe.log");
        var process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "--add-opens=java.base/java.lang.invoke=ALL-UNNAMED", "--add-opens=java.base/java.util.jar=ALL-UNNAMED",
                "-cp", classpath, ArchiveProbe.class.getName(), target.toString(), staged.toString())
                .redirectErrorStream(true).redirectOutput(output.toFile()).start();
        try {
            assertTrue("Archive probe timed out", process.waitFor(20, TimeUnit.SECONDS));
            assertEquals(Files.readString(output), 0, process.exitValue());
            System.out.print(Files.readString(output));
            if (System.getProperty("os.name").equalsIgnoreCase("Linux")) {
                assertTrue(Files.readString(output), Files.readString(output).contains("Old archive retained; new opens read the update"));
                assertArrayEquals(UpdateTest.jar("1.0.8", "9", "1.20.1"), Files.readAllBytes(target));
            }
        } finally {
            if (process.isAlive()) process.destroyForcibly().waitFor(5, TimeUnit.SECONDS);
        }
    }

    private static String location(Class<?> type) throws Exception {
        return Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
    }

    public static class ArchiveProbe {
        public static void main(String[] args) throws Exception {
            Path target = Path.of(args[0]), staged = Path.of(args[1]);
            String originalHash = UpdateInstaller.digest(target), updateHash = UpdateInstaller.digest(staged);
            var loaded = open(target);
            try {
                UpdateInstaller.install(target, staged, originalHash, updateHash);
            } catch (FileSystemException locked) {
                // Windows may lock open JARs, which is why production retains its after-exit helper.
                if (System.getProperty("os.name").equalsIgnoreCase("Linux")) throw locked;
                if (!originalHash.equals(UpdateInstaller.digest(target)) || !updateHash.equals(UpdateInstaller.digest(staged))) {
                    throw new AssertionError("Failed atomic replacement changed a file", locked);
                }
                System.out.println("Loaded archive locked; installed and staged files preserved for helper");
                return;
            }
            // These entries have not been read before replacement: exercise lazy class/resource reads.
            verify(loaded, "1.0.7");
            verify(open(target), "1.0.8");
            if (!updateHash.equals(UpdateInstaller.digest(target))) throw new AssertionError("New JAR missing");
            System.out.println("Old archive retained; new opens read the update");
        }

        private static SecureJar open(Path target) {
            return SecureJar.from(ignored -> new SimpleJarMetadata("test.lattice", "1", Set.of("dev.ae2lattice"), List.of()), target);
        }

        private static void verify(SecureJar jar, String version) throws Exception {
            for (String entry : List.of("dev/ae2lattice/Lattice.class", "META-INF/mods.toml")) {
                try (var input = jar.moduleDataProvider().open(entry).orElseThrow()) {
                    String actual = new String(input.readAllBytes(), StandardCharsets.UTF_8);
                    if (!("test fixture " + version).equals(actual)) throw new AssertionError(entry + ": " + actual);
                }
            }
        }
    }
}

package dev.ae2lattice.update;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.*;

public class UpdateInstallerProcessTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void helperRunsWithoutForgeAndWaitsForParentBeforeReplacingJar() throws Exception {
        // Production passes canonical paths; Windows TEMP can contain an 8.3 alias such as RUNNER~1.
        Path mods = temp.newFolder("mods with spaces").toPath().toRealPath();
        Path updates = Files.createDirectory(mods.resolve(".lattice-updates"));
        Path target = Files.writeString(mods.resolve("lattice.jar"), "old mod");
        Path staged = Files.writeString(updates.resolve("new.download"), "new mod");
        Path helper = temp.newFolder("helper only").toPath();
        String resource = UpdateInstaller.class.getName().replace('.', '/') + ".class";
        Path classFile = helper.resolve(resource);
        Files.createDirectories(classFile.getParent());
        try (var in = UpdateInstaller.class.getResourceAsStream("/" + resource)) {
            assertNotNull(in);
            Files.copy(in, classFile);
        }
        String javaExecutable = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        String tests = Path.of(WaitingParent.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
        var parent = new ProcessBuilder(javaExecutable, "-cp", tests, WaitingParent.class.getName()).start();
        Process installer = null;
        try {
            assertTrue(parent.isAlive());
            installer = new ProcessBuilder(javaExecutable, "-cp", helper.toString(), UpdateInstaller.class.getName(),
                    Long.toString(parent.pid()), target.toString(), staged.toString(),
                    UpdateInstaller.digest(target), UpdateInstaller.digest(staged)).redirectErrorStream(true).start();
            assertFalse(installer.waitFor(300, TimeUnit.MILLISECONDS));
            assertEquals("old mod", Files.readString(target));
            assertTrue(parent.waitFor(10, TimeUnit.SECONDS));
            assertTrue(installer.waitFor(15, TimeUnit.SECONDS));
            assertEquals(new String(installer.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8), 0, installer.exitValue());
            assertEquals("new mod", Files.readString(target));
        } finally {
            if (parent.isAlive()) parent.destroyForcibly();
            if (installer != null && installer.isAlive()) installer.destroyForcibly();
        }
    }

    public static class WaitingParent {
        public static void main(String[] args) throws Exception { Thread.sleep(2500); }
    }
}

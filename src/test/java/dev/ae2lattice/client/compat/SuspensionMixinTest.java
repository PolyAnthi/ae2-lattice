package dev.ae2lattice.client.compat;

import java.nio.file.Path;
import java.util.zip.ZipFile;
import org.junit.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.Mixins;
import org.spongepowered.asm.mixin.transformer.IMixinTransformer;
import static org.junit.Assert.*;

public class SuspensionMixinTest {
    @Test
    public void suspensionCancelsDispatchButNeverCancelsReturningItems() throws Exception {
        var transformer = HeadlessMixinService.transformer();
        String target = "appeng.crafting.execution.CraftingCpuLogic";
        String resource = target.replace('.', '/') + ".class";
        try (var input = getClass().getClassLoader().getResourceAsStream(resource)) {
            assertNotNull(input);
            verify(transformer, target, input.readAllBytes());
        }
        // Also exercise the user's released AE2 fork when provided; no fixture is bundled in the mod.
        String fixture = System.getenv("LATTICE_TEST_AE2_JAR");
        if (fixture != null && !fixture.isBlank()) {
            try (var jar = new ZipFile(Path.of(fixture).toFile()); var input = jar.getInputStream(jar.getEntry(resource))) {
                verify(transformer, target, input.readAllBytes());
            }
        }
    }
    private static void verify(IMixinTransformer transformer, String target, byte[] bytes) {
        var node = new ClassNode();
        new ClassReader(transformer.transformClass(MixinEnvironment.getDefaultEnvironment(), target, bytes)).accept(node, 0);
        var dispatch = method(node, "executeCrafting");
        assertEquals(1, calls(dispatch, "ae2lattice$suspendDispatch"));
        assertEquals(1, calls(dispatch, "isCancelled"));
        assertEquals(0, calls(method(node, "insert"), "isCancelled"));
        assertEquals(0, calls(method(node, "tickCraftingLogic"), "isCancelled"));
        assertEquals(1, calls(method(node, "insert"), "ae2lattice$observeReturn"));
    }
    private static MethodNode method(ClassNode node, String name) {
        return node.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow();
    }
    private static long calls(MethodNode method, String part) {
        long count = 0;
        for (var instruction : method.instructions) if (instruction instanceof MethodInsnNode call && call.name.contains(part)) count++;
        return count;
    }
}

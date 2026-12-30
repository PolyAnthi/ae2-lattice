package dev.ae2lattice.client.compat;

import java.util.zip.ZipFile;

import org.junit.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.spongepowered.asm.mixin.MixinEnvironment;

import static org.junit.Assert.*;

public class ProviderDispatchMixinTest {
    @Test
    public void providerLocationsUseTheHostHoldingThePattern() throws Exception {
        check("appeng.helpers.patternprovider.PatternProviderLogic", node -> {
            assertTrue(node.interfaces.contains("dev/ae2lattice/mixin/PatternProviderLogicAccessor"));
            var getter = node.methods.stream().filter(m -> m.name.equals("ae2lattice$getHost")).findFirst().orElseThrow();
            for (var insn : getter.instructions) {
                if (insn instanceof FieldInsnNode field && field.getOpcode() == Opcodes.GETFIELD
                        && field.name.equals("host")) return;
            }
            fail("The provider accessor must read the host directly");
        });
    }

    @Test
    public void capturesTheChosenFaceBeforeAe2ClearsItAndDoesNotInterceptRetries() throws Exception {
        check("appeng.helpers.patternprovider.PatternProviderLogic", ProviderDispatchMixinTest::verifyDispatch);
    }

    @Test
    public void storageHookOnlyObservesTheExtractionResult() throws Exception {
        check("appeng.me.storage.NetworkStorage", node -> {
            int observations = 0;
            for (var method : node.methods) {
                for (var insn : method.instructions) {
                    if (!(insn instanceof MethodInsnNode call)) continue;
                    if (call.name.contains("ae2lattice$observePull")) {
                        assertEquals("extract", method.name);
                        observations++;
                    }
                    if (method.name.equals("extract")) assertNotEquals("isCancelled", call.name);
                }
            }
            assertEquals(1, observations);
        });
    }

    private static void check(String target, java.util.function.Consumer<ClassNode> verify) throws Exception {
        var resource = target.replace('.', '/') + ".class";
        try (var input = ProviderDispatchMixinTest.class.getClassLoader().getResourceAsStream(resource)) {
            assertNotNull(input);
            verify.accept(transform(target, input.readAllBytes()));
        }
        var fixture = System.getenv("LATTICE_TEST_AE2_JAR");
        if (fixture != null && !fixture.isBlank()) {
            try (var jar = new ZipFile(fixture); var input = jar.getInputStream(jar.getEntry(resource))) {
                verify.accept(transform(target, input.readAllBytes()));
            }
        }
    }

    private static ClassNode transform(String target, byte[] bytes) throws Exception {
        var transformer = HeadlessMixinService.transformer();
        var node = new ClassNode();
        new ClassReader(transformer.transformClass(MixinEnvironment.getDefaultEnvironment(), target, bytes))
                .accept(node, 0);
        return node;
    }

    private static void verifyDispatch(ClassNode node) {
        int reset = -1, assigned = -1, capture = -1, flush = -1;
        for (var method : node.methods) {
            for (var insn : method.instructions) {
                if (insn instanceof MethodInsnNode call && call.name.contains("ae2lattice$recordDispatch")) {
                    assertEquals("pushPattern", method.name);
                    assertEquals(-1, capture);
                    capture = method.instructions.indexOf(insn);
                }
                if (!method.name.equals("pushPattern")) continue;
                if (insn instanceof FieldInsnNode field && field.name.equals("sendDirection")
                        && field.getOpcode() == Opcodes.PUTFIELD) assigned = method.instructions.indexOf(insn);
                if (insn instanceof MethodInsnNode call) {
                    if (call.name.contains("ae2lattice$clearDispatch")) reset = method.instructions.indexOf(insn);
                    if (call.name.equals("sendStacksOut")) flush = method.instructions.indexOf(insn);
                    assertFalse(call.name.equals("isCancelled"));
                }
            }
        }
        assertTrue(reset >= 0 && reset < assigned && assigned < capture && capture < flush);
    }
}

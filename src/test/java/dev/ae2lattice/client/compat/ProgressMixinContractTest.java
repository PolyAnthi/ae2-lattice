package dev.ae2lattice.client.compat;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;

import com.google.gson.JsonParser;
import org.junit.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.VarInsnNode;

import static org.junit.Assert.*;

public class ProgressMixinContractTest {
    @Test
    public void emiHookMatchesTheRealWidgetsPhaseLocalBeforeItsDirectionTransform() throws Exception {
        // Inspect the released EMI API class, not a reimplementation of its renderer.
        var node = readClass("dev/emi/emi/api/widget/AnimatedTextureWidget.class");
        assertTrue(node.fields.stream().anyMatch(f -> f.name.equals("time") && f.desc.equals("I")));
        var render = node.methods.stream().filter(m -> m.name.equals("render") || m.name.equals("m_88315_"))
                .findFirst().orElseThrow();
        assertEquals("(Lnet/minecraft/client/gui/GuiGraphics;IIF)V", render.desc);
        VarInsnNode phaseStore = null;
        for (var insn : render.instructions) {
            if (insn.getOpcode() == Opcodes.ISTORE) {
                phaseStore = (VarInsnNode) insn;
                break;
            }
        }
        assertNotNull(phaseStore);
        // mouseX/mouseY are the first two ints; the first int local is the modulo animation phase.
        assertEquals(6, phaseStore.var); // slot 5 is the EmiDrawContext reference
        assertEquals(Opcodes.L2I, phaseStore.getPrevious().getOpcode());
        assertEquals(Opcodes.LREM, phaseStore.getPrevious().getPrevious().getOpcode());
        assertTrue(render.localVariables.stream().anyMatch(v -> v.index == 6 && v.desc.equals("I")));
    }

    @Test
    public void hooksAreClientOnlyAndAllTargetsRemainOptional() throws Exception {
        try (var stream = getClass().getClassLoader().getResourceAsStream("ae2lattice.mixins.json")) {
            assertNotNull(stream);
            var config = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            for (String name : List.of("EmiAnimatedTextureMixin", "LdlibProgressTextureMixin", "ModularUiProgressMixin", "GtRecipeWidgetMixin")) {
                String entry = "client." + name;
                assertTrue(config.getAsJsonArray("client").asList().stream().anyMatch(v -> v.getAsString().equals(entry)));
                assertFalse(config.getAsJsonArray("mixins").asList().stream().anyMatch(v -> v.getAsString().equals(entry)));
                var node = readClass("dev/ae2lattice/mixin/client/" + name + ".class");
                assertTrue("Optional target: " + name, node.invisibleAnnotations.stream()
                        .anyMatch(a -> a.desc.equals("Lorg/spongepowered/asm/mixin/Pseudo;")));
            }
        }
    }

    private ClassNode readClass(String path) throws Exception {
        try (var stream = getClass().getClassLoader().getResourceAsStream(path)) {
            assertNotNull(path, stream);
            var node = new ClassNode();
            new ClassReader(stream).accept(node, 0);
            return node;
        }
    }
}

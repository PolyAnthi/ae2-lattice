package dev.ae2lattice.client.compat;

import org.junit.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.Mixins;
import org.spongepowered.asm.mixin.transformer.IMixinTransformer;

import static org.junit.Assert.*;

public class LdlibProgressMixinTest {
    @Test
    public void redirectsAllFourProgressReadsInMonifactorysReleasedLdlib() throws Exception {
        String target = "com.lowdragmc.lowdraglib.gui.texture.ProgressTexture";
        byte[] original;
        try (var stream = getClass().getClassLoader().getResourceAsStream(target.replace('.', '/') + ".class")) {
            assertNotNull(stream);
            original = stream.readAllBytes();
        }
        var originalDraw = drawMethod(readClass(original));
        assertEquals(4, progressReads(originalDraw));
        for (var instruction : originalDraw.instructions) {
            // The earlier ModifyVariable hook silently did nothing on this released version.
            assertNotEquals(Opcodes.DSTORE, instruction.getOpcode());
        }

        HeadlessMixinService.bootstrap();
        Mixins.addConfiguration("lattice-progress-test.mixins.json");
        var constructor = Class.forName("org.spongepowered.asm.mixin.transformer.MixinTransformer")
                .getDeclaredConstructor();
        constructor.setAccessible(true);
        var transformer = (IMixinTransformer) constructor.newInstance();
        var transformed = readClass(transformer.transformClass(MixinEnvironment.getDefaultEnvironment(), target, original));
        var draw = drawMethod(transformed);
        assertEquals("Every texture coordinate must use the machine fraction", 0, progressReads(draw));
        long calls = 0;
        for (var instruction : draw.instructions) {
            if (instruction instanceof MethodInsnNode call && call.name.contains("ae2lattice$machineProgress")) calls++;
        }
        assertEquals("The optional injector must actually apply", 4, calls);
        assertTrue(transformed.methods.stream().anyMatch(m -> m.name.contains("ae2lattice$machineProgress")));
    }

    private static long progressReads(MethodNode method) {
        long count = 0;
        for (var instruction : method.instructions) {
            if (instruction instanceof FieldInsnNode field && field.getOpcode() == Opcodes.GETFIELD
                    && field.name.equals("progress") && field.desc.equals("D")) count++;
        }
        return count;
    }

    private static MethodNode drawMethod(ClassNode node) {
        return node.methods.stream().filter(m -> m.name.equals("drawInternal")).findFirst().orElseThrow();
    }

    private static ClassNode readClass(byte[] bytes) {
        var node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }
}

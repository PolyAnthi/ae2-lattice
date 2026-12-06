package dev.ae2lattice.client.compat;

import org.junit.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.spongepowered.asm.mixin.MixinEnvironment;

import static org.junit.Assert.*;

public class GtRecipeWidgetMixinTest {
    private static final String WIDGET = "com.gregtechceu.gtceu.integration.xei.widgets.GTRecipeWidget";

    @Test public void optionalHookActuallyRunsAfterTheReleasedGtWidgetIsInitialized() throws Exception {
        byte[] original = bytes(WIDGET);
        var transformed = read(HeadlessMixinService.transformer().transformClass(MixinEnvironment.getDefaultEnvironment(), WIDGET, original));
        var constructor = transformed.methods.stream().filter(m -> m.name.equals("<init>")).findFirst().orElseThrow();
        int initialize = -1, hook = -1, index = 0;
        for (var instruction : constructor.instructions) {
            if (instruction instanceof MethodInsnNode call) {
                if (call.name.equals("addButtons")) initialize = index;
                if (call.name.contains("ae2lattice$selectMachineTier")) hook = index;
            }
            index++;
        }
        assertTrue("Tier refresh needs the existing labels and buttons", initialize >= 0 && hook > initialize);
        assertTrue(transformed.methods.stream().anyMatch(method -> method.name.contains("ae2lattice$selectMachineTier")));
    }

    @Test public void installedGtProvidesTheDefinitionAndPreviewApisWeUse() throws Exception {
        var widget = read(bytes(WIDGET));
        assertTrue(widget.fields.stream().anyMatch(f -> f.name.equals("minTier") && f.desc.equals("I")));
        assertTrue(widget.fields.stream().anyMatch(f -> f.name.equals("recipe") && f.desc.equals("Lcom/gregtechceu/gtceu/api/recipe/GTRecipe;")));
        assertTrue(widget.methods.stream().anyMatch(m -> m.name.equals("setTier") && m.desc.equals("(I)V")));
        var refresh = widget.methods.stream().filter(m -> m.name.equals("setRecipeOC")).findFirst().orElseThrow();
        assertEquals("(IZ)V", refresh.desc);
        boolean refreshesText = false, refreshesContents = false;
        for (var instruction : refresh.instructions) {
            if (instruction instanceof MethodInsnNode call) {
                if (call.name.equals("setRecipeOverclockWidget")) refreshesText = true;
                if (call.name.equals("setRecipeWidget")) refreshesContents = true;
            }
        }
        assertTrue(refreshesText && refreshesContents);
        assertMethod("com.gregtechceu.gtceu.api.item.MetaMachineItem", "getDefinition", "()Lcom/gregtechceu/gtceu/api/machine/MachineDefinition;");
        assertMethod("com.gregtechceu.gtceu.api.machine.MachineDefinition", "getTier", "()I");
        assertMethod("com.gregtechceu.gtceu.api.recipe.GTRecipe", "getInputEUt", "()Lcom/gregtechceu/gtceu/api/recipe/ingredient/EnergyStack;");
        assertMethod("com.gregtechceu.gtceu.api.recipe.ingredient.EnergyStack", "isEmpty", "()Z");
    }

    @Test public void gtCreatesFreshWidgetsForEachEmiRenderInsteadOfMutatingSharedRecipeWidgets() throws Exception {
        var recipe = read(bytes("com.gregtechceu.gtceu.integration.emi.recipe.GTEmiRecipe"));
        var factory = recipe.methods.stream().filter(m -> m.name.startsWith("lambda$new$")).findFirst().orElseThrow();
        assertTrue(java.util.stream.StreamSupport.stream(factory.instructions.spliterator(), false)
                .anyMatch(i -> i instanceof MethodInsnNode call && call.getOpcode() == Opcodes.INVOKESPECIAL
                        && call.owner.equals(WIDGET.replace('.', '/')) && call.name.equals("<init>")));
        var widgets = recipe.methods.stream().filter(m -> m.name.equals("addWidgets")).findFirst().orElseThrow();
        assertTrue(java.util.stream.StreamSupport.stream(widgets.instructions.spliterator(), false)
                .anyMatch(i -> i instanceof MethodInsnNode call && call.owner.equals("java/util/function/Supplier") && call.name.equals("get")));
        var base = read(bytes("com.lowdragmc.lowdraglib.emi.ModularEmiRecipe"));
        var constructor = base.methods.stream().filter(m -> m.name.equals("<init>")).findFirst().orElseThrow();
        for (var instruction : constructor.instructions) {
            if (instruction instanceof FieldInsnNode field && field.name.equals("widget") && field.getOpcode() == Opcodes.PUTFIELD) {
                assertEquals("LDLib must keep the original fresh-widget supplier", Opcodes.ALOAD, field.getPrevious().getOpcode());
                assertEquals(1, ((org.objectweb.asm.tree.VarInsnNode) field.getPrevious()).var);
                return;
            }
        }
        fail("Missing widget supplier");
    }

    private static void assertMethod(String type, String name, String descriptor) throws Exception {
        assertTrue(type + "." + name, read(bytes(type)).methods.stream().anyMatch(m -> m.name.equals(name) && m.desc.equals(descriptor)));
    }
    private static byte[] bytes(String type) throws Exception {
        try (var stream = GtRecipeWidgetMixinTest.class.getClassLoader().getResourceAsStream(type.replace('.', '/') + ".class")) {
            assertNotNull(type, stream);
            return stream.readAllBytes();
        }
    }
    private static ClassNode read(byte[] bytes) {
        var node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }
}

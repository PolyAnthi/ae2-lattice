package dev.ae2lattice.client.compat;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.launch.MixinBootstrap;
import org.spongepowered.asm.launch.platform.container.ContainerHandleVirtual;
import org.spongepowered.asm.launch.platform.container.IContainerHandle;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.service.*;

/** Runs the real Mixin transformer against released bytecode without starting Minecraft. */
final class HeadlessMixinService extends MixinServiceAbstract implements IClassProvider, IClassBytecodeProvider {
    private final ClassLoader loader = getClass().getClassLoader();
    private static org.spongepowered.asm.mixin.transformer.IMixinTransformer transformer;

    static org.spongepowered.asm.mixin.transformer.IMixinTransformer transformer() throws Exception {
        if (transformer == null) {
            bootstrap();
            // All configurations must be present before Mixin prepares its default phase.
            org.spongepowered.asm.mixin.Mixins.addConfiguration("lattice-progress-test.mixins.json");
            org.spongepowered.asm.mixin.Mixins.addConfiguration("lattice-cpu-test.mixins.json");
            var constructor = Class.forName("org.spongepowered.asm.mixin.transformer.MixinTransformer").getDeclaredConstructor();
            constructor.setAccessible(true);
            transformer = (org.spongepowered.asm.mixin.transformer.IMixinTransformer) constructor.newInstance();
        }
        return transformer;
    }

    static void bootstrap() throws Exception {
        // The production ModLauncher service expects a running game. Install this test-only host
        // before Mixin initialises; keep the production transformer and injection logic unchanged.
        var constructor = MixinService.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        var singleton = constructor.newInstance();
        setField(singleton, "service", new HeadlessMixinService());
        setField(singleton, "propertyService", new Properties());
        setField(null, "instance", singleton);
        MixinBootstrap.init();
        MixinEnvironment.getDefaultEnvironment().setSide(MixinEnvironment.Side.CLIENT);
    }

    private static void setField(Object instance, String name, Object value) throws Exception {
        var field = MixinService.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(instance, value);
    }

    @Override public String getName() { return "Lattice regression tests"; }
    @Override public boolean isValid() { return true; }
    @Override public MixinEnvironment.Phase getInitialPhase() { return MixinEnvironment.Phase.DEFAULT; }
    @Override public IClassProvider getClassProvider() { return this; }
    @Override public IClassBytecodeProvider getBytecodeProvider() { return this; }
    @Override public ITransformerProvider getTransformerProvider() { return null; }
    @Override public IClassTracker getClassTracker() { return null; }
    @Override public IMixinAuditTrail getAuditTrail() { return null; }
    @Override public Collection<String> getPlatformAgents() { return List.of(); }
    @Override public IContainerHandle getPrimaryContainer() { return new ContainerHandleVirtual("lattice-tests"); }
    @Override public InputStream getResourceAsStream(String name) { return loader.getResourceAsStream(name); }
    @Override public URL[] getClassPath() { return new URL[0]; }
    @Override public Class<?> findClass(String name) throws ClassNotFoundException { return findClass(name, false); }
    @Override public Class<?> findClass(String name, boolean initialize) throws ClassNotFoundException {
        return Class.forName(name, initialize, loader);
    }
    @Override public Class<?> findAgentClass(String name, boolean initialize) throws ClassNotFoundException {
        return findClass(name, initialize);
    }
    @Override public ClassNode getClassNode(String name) throws ClassNotFoundException, IOException {
        return getClassNode(name, false);
    }
    @Override public ClassNode getClassNode(String name, boolean runTransformers) throws ClassNotFoundException, IOException {
        try (var stream = getResourceAsStream(name.replace('.', '/') + ".class")) {
            if (stream == null) throw new ClassNotFoundException(name);
            var node = new ClassNode();
            new ClassReader(stream).accept(node, 0);
            return node;
        }
    }

    private static final class Properties implements IGlobalPropertyService {
        private record Key(String name) implements IPropertyKey {}
        private final Map<IPropertyKey, Object> values = new HashMap<>();
        @Override public IPropertyKey resolveKey(String name) { return new Key(name); }
        @SuppressWarnings("unchecked")
        @Override public <T> T getProperty(IPropertyKey key) { return (T) values.get(key); }
        @Override public void setProperty(IPropertyKey key, Object value) { values.put(key, value); }
        @Override public <T> T getProperty(IPropertyKey key, T defaultValue) {
            T value = getProperty(key);
            return value == null ? defaultValue : value;
        }
        @Override public String getPropertyString(IPropertyKey key, String defaultValue) {
            Object value = values.get(key);
            return value == null ? defaultValue : value.toString();
        }
    }
}

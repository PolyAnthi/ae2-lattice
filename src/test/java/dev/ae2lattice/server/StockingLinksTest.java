package dev.ae2lattice.server;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import appeng.api.implementations.blockentities.IChestOrDrive;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.storage.IStorageProvider;
import org.junit.Test;

import static org.junit.Assert.*;

public class StockingLinksTest {
    // MegaCells 2.4.6 mounts cells on the subnet using these AE2 interfaces.
    private interface CellDock extends IChestOrDrive, IStorageProvider {}

    @Test
    public void cellStorageOnTheInterfaceGridDoesNotHideInputsOrGetProbedAsAMachine() throws Exception {
        var provider = grid(List.of(), null);
        var inspected = new ArrayList<Class<?>>();
        var subnet = grid(List.of(CellDock.class), inspected);
        var bus = gt("MEStockingBusPartMachine");
        var consumer = grid(List.of(CellDock.class, bus), inspected);
        var links = new StockingLinks();
        links.visit(subnet, provider);
        assertFalse(links.maySwitch());
        links.visitReader(subnet, provider, node(consumer, true));
        assertEquals(List.of(bus), inspected);
    }

    @Test
    public void onlyStockingInputClassesOnTheConsumerGridAreInspectedOnce() throws Exception {
        var provider = grid(List.of(), null);
        var interfaces = grid(List.of(), null);
        var bus = gt("MEStockingBusPartMachine");
        var hatch = gt("MEStockingHatchPartMachine");
        var inspected = new ArrayList<Class<?>>();
        var consumers = grid(List.of(bus, hatch, gt("MEInputBusPartMachine"), gt("MEOutputBusPartMachine"),
                gt("MEOutputHatchPartMachine"), Object.class), inspected);
        var links = new StockingLinks();
        links.visit(provider, provider);
        links.visitReader(interfaces, provider, node(provider, true));
        links.visitReader(interfaces, provider, node(interfaces, true));
        assertFalse(links.maySwitch());
        links.visitReader(interfaces, provider, node(consumers, true));
        links.visitReader(interfaces, provider, node(consumers, true));
        assertTrue(links.maySwitch());
        assertEquals(List.of(bus, hatch), inspected);
    }

    @Test
    public void unpoweredToggleRequestsAnotherScanWithoutAccessingADetachedGrid() {
        var links = new StockingLinks();
        var provider = grid(List.of(), null);
        var subnet = grid(List.of(), null);
        links.visitReader(subnet, provider, node(null, false));
        assertTrue(links.maySwitch());
        assertTrue(links.targets().isEmpty());
    }

    private static Class<?> gt(String name) throws ClassNotFoundException {
        return Class.forName("com.gregtechceu.gtceu.integration.ae2.machine." + name, false,
                StockingLinksTest.class.getClassLoader());
    }

    private static IGrid grid(List<Class<?>> types, List<Class<?>> inspected) {
        return (IGrid) Proxy.newProxyInstance(IGrid.class.getClassLoader(), new Class<?>[]{IGrid.class},
                (proxy, method, args) -> {
                    assertNotNull("Must not enumerate the provider grid or loop back to the source subnet", inspected);
                    return switch (method.getName()) {
                        case "getMachineClasses" -> types;
                        case "getMachineNodes" -> {
                            inspected.add((Class<?>) args[0]);
                            yield List.of();
                        }
                        default -> throw new AssertionError(method);
                    };
                });
    }

    private static IGridNode node(IGrid grid, boolean online) {
        return (IGridNode) Proxy.newProxyInstance(IGridNode.class.getClassLoader(), new Class<?>[]{IGridNode.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "isOnline" -> online;
                    case "getGrid" -> {
                        assertTrue("A detached node no longer has a grid", online);
                        yield grid;
                    }
                    default -> throw new AssertionError(method);
                });
    }
}

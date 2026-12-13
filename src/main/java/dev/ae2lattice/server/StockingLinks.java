package dev.ae2lattice.server;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

import org.jetbrains.annotations.Nullable;

import appeng.api.config.Settings;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.parts.IPartHost;
import appeng.helpers.InterfaceLogicHost;
import appeng.parts.AEBasePart;
import appeng.parts.storagebus.StorageBusPart;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/** GT stocking inputs pull from their AE2 grid, so following only outward-facing storage
 * buses misses them. All observations here are local to one provider lookup. */
final class StockingLinks {
    private final Set<IGrid> inspected = Collections.newSetFromMap(new IdentityHashMap<>());
    private final List<MachineResolver.Target> targets = new ArrayList<>();
    private boolean maySwitch;

    List<MachineResolver.Target> targets() { return targets; }
    boolean maySwitch() { return maySwitch; }

    void visit(IGrid subnet, IGrid providerGrid) {
        if (subnet == providerGrid) return;
        inspectInputs(subnet);
        // A second interface on this subnet can expose it to a storage bus on the consuming grid.
        // Only follow that physical connection. Never walk the consuming grid's other interfaces.
        for (var type : subnet.getMachineClasses()) {
            if (!InterfaceLogicHost.class.isAssignableFrom(type)) continue;
            for (var member : subnet.getMachineNodes(type)) {
                if (!(member.getOwner() instanceof InterfaceLogicHost host)) continue;
                var be = host.getBlockEntity();
                if (be == null || be.getLevel() == null) continue;
                var level = be.getLevel();
                for (var face : Direction.values()) {
                    if (host instanceof AEBasePart part && part.getSide() != face) continue;
                    var adjacent = be.getBlockPos().relative(face);
                    if (!level.isLoaded(adjacent) || !(level.getBlockEntity(adjacent) instanceof IPartHost cable)
                            || !(cable.getPart(face.getOpposite()) instanceof StorageBusPart bus)) continue;
                    if (!bus.getConfigManager().getSetting(Settings.ACCESS).isAllowExtraction()) continue;
                    visitReader(subnet, providerGrid, bus.getGridNode());
                }
            }
        }
    }

    void visitReader(IGrid subnet, IGrid providerGrid, @Nullable IGridNode node) {
        // A toggle bus can leave a storage bus unpowered between turns. A detached node has no grid.
        if (node == null || !node.isOnline()) {
            maySwitch = true;
            return;
        }
        var consumer = node.getGrid();
        if (consumer == providerGrid || consumer == subnet) return;
        maySwitch = true;
        inspectInputs(consumer);
    }

    private void inspectInputs(IGrid grid) {
        if (!inspected.add(grid)) return;
        for (var type : grid.getMachineClasses()) {
            if (!isStockingInput(type)) continue;
            maySwitch = true;
            for (var node : grid.getMachineNodes(type)) {
                // Storage buses and GTCEu both use isOnline. A switching grid may still be booting.
                if (!node.isOnline()) continue;
                var level = node.getLevel();
                addControllers(node.getOwner(), level::isLoaded, pos -> MachineResolver.describe(level, pos));
            }
        }
    }

    void addControllers(Object input, Predicate<BlockPos> loaded, Function<BlockPos, MachineResolver.Target> describe) {
        var machines = MachineResolver.resolveMachine(input, null, loaded, describe);
        for (var controller : machines.targets()) targets.add(controller.ambiguous());
    }

    private static boolean isStockingInput(Class<?> type) {
        // Optional integration. Ordinary ME inputs, outputs and pattern buffers are different devices.
        for (var current = type; current != null; current = current.getSuperclass()) {
            if (current.getName().equals("com.gregtechceu.gtceu.integration.ae2.machine.MEStockingBusPartMachine")
                    || current.getName().equals("com.gregtechceu.gtceu.integration.ae2.machine.MEStockingHatchPartMachine")) {
                return true;
            }
        }
        return false;
    }
}

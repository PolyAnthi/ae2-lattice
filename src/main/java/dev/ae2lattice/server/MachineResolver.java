package dev.ae2lattice.server;

import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Predicate;

import org.jetbrains.annotations.Nullable;

import appeng.api.implementations.blockentities.IChestOrDrive;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.IGrid;
import appeng.parts.AEBasePart;
import appeng.helpers.patternprovider.PatternProviderLogic;
import dev.ae2lattice.ProviderFilter;
import dev.ae2lattice.mixin.PatternProviderLogicAccessor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlastFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.SmokerBlockEntity;
import net.minecraftforge.common.capabilities.ForgeCapabilities;

/**
 * Figures out which block in the world a crafting provider is actually feeding.
 * Read-only: only looks at block states, block entities and capabilities.
 */
public final class MachineResolver {

    public record Target(BlockPos pos, ResourceKey<Level> dim, ItemStack icon, Component name,
            boolean requiresRecipeMatch, @Nullable RecipeType<?> directType) {
        public Target(BlockPos pos, ResourceKey<Level> dim, ItemStack icon, Component name, boolean requiresRecipeMatch) {
            this(pos, dim, icon, name, requiresRecipeMatch, null);
        }

        Target ambiguous() { return new Target(pos, dim, icon, name, true, directType); }
    }

    public static List<Target> resolve(ICraftingProvider provider) {
        return discover(provider, false).targets();
    }

    /** Read once by the CPU's existing successful-push hook. Scans never consume dispatch evidence. */
    public interface DispatchSource {
        @Nullable Direction ae2lattice$takeDispatchSide();
    }

    record DirectPush(ResourceKey<Level> dim, BlockPos pos) {
        boolean matches(Target route) {
            // The face identifies only the immediate neighbour, never a destination beyond a tunnel or hatch.
            return route.directType() != null && dim.equals(route.dim()) && pos.equals(route.pos());
        }
    }

    record Discovery(List<Target> targets, boolean stockingRoute, @Nullable DirectPush push) {}

    static Discovery discover(ICraftingProvider provider, boolean dispatched) {
        var out = new ArrayList<Target>(2);
        var stocking = new StockingLinks();
        DirectPush push = null;
        try {
            if (provider instanceof PatternProviderLogic ppl) {
                var side = dispatched && provider instanceof DispatchSource source ? source.ae2lattice$takeDispatchSide() : null;
                var host = ((PatternProviderLogicAccessor) (Object) ppl).ae2lattice$getHost();
                BlockEntity be = host.getBlockEntity();
                if (be == null || be.getLevel() == null) return new Discovery(out, false, null);
                Level level = be.getLevel();
                BlockPos pos = be.getBlockPos();
                if (side != null) push = new DirectPush(level.dimension(), pos.relative(side));
                var routes = new ArrayList<Route>();
                for (Direction dir : host.getTargets()) {
                    routes.add(new Route(level, pos.relative(dir), dir.getOpposite(), null, false));
                }
                var providerGrid = ppl.getGrid();
                var subnets = new LinkedHashSet<IGrid>();
                out.addAll(followRoutes(routes, providerGrid, subnets));
                // Preserve normal destinations even if an optional stocking integration fails.
                if (providerGrid != null) {
                    for (var subnet : subnets) stocking.visit(subnet, providerGrid);
                }
            } else {
                // Non-AE2 providers, e.g. GregTech's ME Pattern Buffer (a multiblock part).
                var lvl = invoke(provider, "getLevel");
                var p = invoke(provider, "getPos");
                if (lvl instanceof Level level && p instanceof BlockPos pos) {
                    var machines = resolveMachine(provider, pos, level::isLoaded, target -> describe(level, target));
                    out.addAll(resolvedTargets(machines.targets(), machines.complete()));
                }
            }
        } catch (Throwable ignored) {
            // never let observation break crafting
        }
        // Pulling from a grid never proves which controller took a dispatch, even if just one
        // is connected during this tick. Keep these candidates out of dedicated-route detection.
        out.addAll(stocking.targets());
        return new Discovery(uniqueTargets(out), stocking.maySwitch(), push);
    }

    private record Route(Level level, BlockPos pos, Direction face, @Nullable Component name, boolean shared) {}
    private record RouteKey(ResourceKey<Level> dimension, BlockPos pos, Direction face) {}

    /** Follow transport parts before inspecting the endpoint, including nested tunnels and subnet buses. */
    private static List<Target> followRoutes(List<Route> starts, @Nullable IGrid providerGrid, Set<IGrid> subnets) {
        var pending = new ArrayDeque<>(starts);
        var visited = new HashSet<RouteKey>();
        var out = new ArrayList<Target>();
        boolean complete = true;
        while (!pending.isEmpty()) {
            var route = pending.remove();
            var level = route.level();
            if (!visited.add(new RouteKey(level.dimension(), route.pos(), route.face()))) continue;
            if (!level.isLoaded(route.pos())) { complete = false; continue; }
            var be = level.getBlockEntity(route.pos());
            if (be == null) continue;
            Object candidate = be;
            if (be instanceof appeng.api.parts.IPartHost host) {
                var part = host.getPart(route.face());
                if (part != null) candidate = part;
            }
            // Their pattern/return inventories are not evidence of a processing destination.
            if (ProviderFilter.isProviderHost(candidate) || ProviderFilter.isProviderHost(be)) continue;
            // MegaCells ME Cell Docks implement AE2's drive API. A cell buffers ingredients for
            // the subnet and should never be mistaken for a processor via a sided inventory.
            if (candidate instanceof IChestOrDrive) continue;
            if (candidate instanceof AEBasePart part && P2PLinks.isTransport(part)) {
                var outputs = P2PLinks.outputs(part);
                if (outputs.isEmpty()) complete = false;
                for (var output : outputs) complete &= enqueueFacing(pending, output, route.name());
                continue; // A tunnel is transport, never the machine being observed.
            }
            if (candidate instanceof appeng.helpers.InterfaceLogicHost
                    && candidate instanceof appeng.api.networking.security.IActionHost host) {
                var node = host.getActionableNode();
                var grid = node == null ? null : node.getGrid();
                if (grid != null && grid != providerGrid) {
                    if (!subnets.add(grid)) continue;
                    var name = customName(candidate);
                    if (name == null) name = route.name();
                    for (var type : grid.getMachineClasses()) {
                        if (!appeng.parts.storagebus.StorageBusPart.class.isAssignableFrom(type)) continue;
                        for (var member : grid.getMachineNodes(type)) {
                            if (member.getOwner() instanceof appeng.parts.storagebus.StorageBusPart bus) {
                                complete &= enqueueFacing(pending, bus, name);
                            }
                        }
                    }
                    continue;
                }
                complete = false;
                continue;
            }
            boolean accepts = be.getCapability(ForgeCapabilities.ITEM_HANDLER, route.face()).isPresent()
                    || be.getCapability(ForgeCapabilities.FLUID_HANDLER, route.face()).isPresent()
                    || appeng.api.implementations.blockentities.ICraftingMachine.of(level, route.pos(), route.face(), be) != null;
            if (!accepts) continue;
            var meta = invoke(be, "getMetaMachine");
            var machines = resolveMachine(meta, route.pos(), level::isLoaded,
                    pos -> describe(level, pos));
            complete &= machines.complete();
            var directType = directRecipeType(route.shared(), be, meta);
            for (var target : machines.targets()) {
                if (ProviderFilter.isProviderIcon(target.icon())) continue;
                out.add(new Target(target.pos(), target.dim(), target.icon(),
                        route.name() != null ? route.name() : target.name(), route.shared(), directType));
            }
        }
        return resolvedTargets(out, complete);
    }

    /** An adjacent inventory or a hatch leading to a controller isn't a direct processor. */
    @Nullable
    static RecipeType<?> directRecipeType(boolean shared, @Nullable BlockEntity be, @Nullable Object meta) {
        if (shared) return null;
        if (be instanceof appeng.blockentity.crafting.MolecularAssemblerBlockEntity) return RecipeType.CRAFTING;
        if (be instanceof BlastFurnaceBlockEntity) return RecipeType.BLASTING;
        if (be instanceof SmokerBlockEntity) return RecipeType.SMOKING;
        if (be instanceof AbstractFurnaceBlockEntity) return RecipeType.SMELTING;
        if (method(meta, "getControllers").isPresent() || method(meta, "getRecipeLogic").isEmpty()) return null;
        return invoke(meta, "getRecipeType") instanceof RecipeType<?> type ? type : null;
    }

    private static boolean enqueueFacing(ArrayDeque<Route> pending, AEBasePart part, @Nullable Component name) {
        var be = part.getBlockEntity();
        var side = part.getSide();
        if (be == null || be.getLevel() == null || side == null) return false;
        pending.add(new Route(be.getLevel(), be.getBlockPos().relative(side), side.getOpposite(), name, true));
        return true;
    }

    /** A single resolved destination is dedicated. A bank of like processors on the provider's own
     * faces can be previewed before dispatch. Only a known push face or recipe match identifies a recipient. */
    static List<Target> resolvedTargets(List<Target> targets, boolean complete) {
        var unique = uniqueTargets(targets);
        if (complete && unique.size() == 1) {
            var only = unique.get(0);
            return List.of(new Target(only.pos(), only.dim(), only.icon(), only.name(), false));
        }
        var direct = unique.stream().map(Target::directType).filter(java.util.Objects::nonNull).toList();
        if (complete && direct.size() >= 2 && direct.stream().distinct().count() == 1) return unique;
        return unique.stream().map(t -> new Target(t.pos(), t.dim(), t.icon(), t.name(), true)).toList();
    }

    static List<Target> uniqueTargets(List<Target> targets) {
        var unique = new LinkedHashMap<String, Target>();
        for (var target : targets) {
            if (ProviderFilter.isProviderIcon(target.icon())) continue;
            String key = target.dim().location() + "@" + target.pos().asLong();
            unique.merge(key, target, (first, next) -> first.requiresRecipeMatch() && !next.requiresRecipeMatch() ? next : first);
        }
        // Several outputs are possible routes, not proof that each received this pattern.
        return unique.size() > 1 ? unique.values().stream().map(Target::ambiguous).toList()
                : new ArrayList<>(unique.values());
    }

    static Target describe(Level level, BlockPos pos) {
        var state = level.getBlockState(pos);
        ItemStack icon;
        try {
            icon = state.getBlock().getCloneItemStack(level, pos, state);
        } catch (Throwable t) {
            icon = ItemStack.EMPTY;
        }
        if (icon.isEmpty()) icon = new ItemStack(state.getBlock());
        Component name = icon.isEmpty() ? state.getBlock().getName() : icon.getHoverName();
        // a custom (anvil) name on the block wins
        var custom = customName(level.getBlockEntity(pos));
        if (custom != null) name = custom;
        return new Target(pos.immutable(), level.dimension(), icon.copyWithCount(1), name, false);
    }

    /** Custom name given in an anvil (blocks, AE2 parts, GregTech machines), if any. */
    @Nullable
    private static Component customName(@Nullable Object o) {
        if (o == null) return null;
        if (o instanceof net.minecraft.world.Nameable n && n.hasCustomName()) return n.getCustomName();
        // AE2 parts / GT machines expose it without implementing Nameable
        if (invoke(o, "hasCustomName") instanceof Boolean b && b && invoke(o, "getCustomName") instanceof Component c) return c;
        var mm = invoke(o, "getMetaMachine");
        if (mm != null && invoke(mm, "hasCustomName") instanceof Boolean b2 && b2
                && invoke(mm, "getCustomName") instanceof Component c2) return c2;
        return null;
    }

    record MachineTargets(List<Target> targets, boolean complete) {}

    /** A shared GT hatch can belong to several controllers. Resolve all of them before deciding
     * whether the route is dedicated; each controller's own active recipe is probed by SnapshotBuilder. */
    static MachineTargets resolveMachine(@Nullable Object machine, @Nullable BlockPos fallback, Predicate<BlockPos> loaded,
            Function<BlockPos, Target> describe) {
        var positions = new LinkedHashSet<BlockPos>();
        boolean complete = true;
        if (method(machine, "getControllers").isEmpty()) {
            if (fallback != null) positions.add(fallback); // Pull-only inputs have no standalone destination.
        } else {
            var controllers = invoke(machine, "getControllers");
            if (!(controllers instanceof Collection<?> list)) return new MachineTargets(List.of(), false);
            if (list.isEmpty() && fallback != null) positions.add(fallback);
            for (var controller : list) {
                Object self = invoke(controller, "self");
                Object pos = invoke(self != null ? self : controller, "getPos");
                if (pos instanceof BlockPos bp) positions.add(bp.immutable());
                else complete = false;
            }
        }
        var targets = new ArrayList<Target>();
        for (var pos : positions) {
            if (!loaded.test(pos)) { complete = false; continue; }
            try {
                targets.add(describe.apply(pos));
            } catch (Throwable unreadable) {
                // A missing/broken controller must not turn its sibling into a dedicated destination.
                complete = false;
            }
        }
        return new MachineTargets(List.copyOf(targets), complete);
    }

    private static final Map<String, Optional<Method>> METHODS = new ConcurrentHashMap<>();

    private static Optional<Method> method(@Nullable Object target, String name) {
        if (target == null) return Optional.empty();
        var cls = target.getClass();
        return METHODS.computeIfAbsent(cls.getName() + "#" + name, k -> {
            try {
                return Optional.of(cls.getMethod(name));
            } catch (Throwable t) {
                return Optional.empty();
            }
        });
    }

    @Nullable
    private static Object invoke(@Nullable Object target, String name) {
        var m = method(target, name);
        if (m.isEmpty()) return null;
        try {
            return m.get().invoke(target);
        } catch (Throwable t) {
            return null;
        }
    }

    private MachineResolver() {}
}

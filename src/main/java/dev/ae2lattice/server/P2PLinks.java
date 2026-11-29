package dev.ae2lattice.server;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import appeng.parts.AEBasePart;
import appeng.parts.p2p.FluidP2PTunnelPart;
import appeng.parts.p2p.ItemP2PTunnelPart;
import appeng.parts.p2p.P2PTunnelPart;

/** Read-only transport lookup. MAE2 stays optional and is accessed through its public part getters. */
final class P2PLinks {
    private static final Set<String> MAE_TRANSPORTS = Set.of(
            "stone.mae2.parts.p2p.PatternP2PTunnelPart",
            "stone.mae2.parts.p2p.multi.PatternMultiP2PTunnel$Part",
            "stone.mae2.parts.p2p.multi.ItemMultiP2PTunnel$Part",
            "stone.mae2.parts.p2p.multi.FluidMultiP2PTunnel$Part");

    static boolean isTransport(AEBasePart part) {
        if (part instanceof ItemP2PTunnelPart || part instanceof FluidP2PTunnelPart) return true;
        for (Class<?> type = part.getClass(); type != null; type = type.getSuperclass()) {
            if (MAE_TRANSPORTS.contains(type.getName())) return true;
        }
        return false;
    }

    static List<AEBasePart> outputs(AEBasePart input) {
        if (!input.isActive() || !Boolean.FALSE.equals(Reflect.invoke(input, "isOutput"))) return List.of();
        if (input instanceof P2PTunnelPart<?> single) {
            if (single.getFrequency() == 0) return List.of();
            return single.getOutputs().stream().filter(p -> p.isOutput() && p.isActive())
                    .map(p -> (AEBasePart) p).toList();
        }
        var node = input.getGridNode();
        var grid = node == null ? null : node.getGrid();
        if (grid == null) return List.of();
        var candidates = new ArrayList<Object>();
        // MAE2 keys connections by grid, tunnel class, and frequency. Never scan another network.
        for (var member : grid.getMachineNodes(input.getClass())) candidates.add(member.getOwner());
        return matchingOutputs(input, candidates).stream().filter(AEBasePart.class::isInstance)
                .map(AEBasePart.class::cast).toList();
    }

    static List<Object> matchingOutputs(Object input, Iterable<?> sameGridParts) {
        var frequency = Reflect.invoke(input, "getFrequency");
        var type = Reflect.invoke(input, "getTunnelClass");
        if (!(frequency instanceof Number f) || f.intValue() == 0 || !(type instanceof Class<?>)
                || !Boolean.FALSE.equals(Reflect.invoke(input, "isOutput"))
                || !Boolean.TRUE.equals(Reflect.invoke(input, "isActive"))) return List.of();
        var outputs = new ArrayList<Object>();
        for (var part : sameGridParts) {
            var otherFrequency = Reflect.invoke(part, "getFrequency");
            if (otherFrequency instanceof Number other && other.intValue() == f.intValue()
                    && type.equals(Reflect.invoke(part, "getTunnelClass"))
                    && Boolean.TRUE.equals(Reflect.invoke(part, "isOutput"))
                    && Boolean.TRUE.equals(Reflect.invoke(part, "isActive"))) outputs.add(part);
        }
        // Do not call MAE2's getTunnel(): it can create a tunnel and mutate its network service.
        return outputs;
    }

    private P2PLinks() {}
}

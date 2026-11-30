package dev.ae2lattice.net;

import java.util.ArrayList;
import java.util.List;
import appeng.api.stacks.GenericStack;
import net.minecraft.network.FriendlyByteBuf;

/** Optional response, completely separate from the protocol-9 job snapshot. */
public record RawResourceData(int request, long job, int pattern, GenericStack target,
        List<GenericStack> raw, List<GenericStack> surplus, boolean choices, String error) {
    public static RawResourceData error(int request, long job, int pattern, String message) {
        return new RawResourceData(request, job, pattern, null, List.of(), List.of(), false, message);
    }
    public void write(FriendlyByteBuf buffer) {
        buffer.writeVarInt(request);
        buffer.writeLong(job);
        buffer.writeVarInt(pattern);
        GenericStack.writeBuffer(target, buffer);
        writeStacks(raw, buffer);
        writeStacks(surplus, buffer);
        buffer.writeBoolean(choices);
        buffer.writeUtf(error, 256);
    }
    public static RawResourceData read(FriendlyByteBuf buffer) {
        return new RawResourceData(buffer.readVarInt(), buffer.readLong(), buffer.readVarInt(),
                GenericStack.readBuffer(buffer), readStacks(buffer), readStacks(buffer), buffer.readBoolean(), buffer.readUtf(256));
    }
    private static void writeStacks(List<GenericStack> stacks, FriendlyByteBuf buffer) {
        if (stacks.size() > 512) throw new IllegalArgumentException("Too many resources");
        buffer.writeVarInt(stacks.size());
        for (var stack : stacks) GenericStack.writeBuffer(stack, buffer);
    }
    private static List<GenericStack> readStacks(FriendlyByteBuf buffer) {
        int size = buffer.readVarInt();
        if (size < 0 || size > 512) throw new IllegalArgumentException("Invalid resource count");
        var stacks = new ArrayList<GenericStack>(size);
        for (int i = 0; i < size; i++) {
            var stack = GenericStack.readBuffer(buffer);
            if (stack == null || stack.amount() <= 0) throw new IllegalArgumentException("Invalid resource quantity");
            stacks.add(stack);
        }
        return List.copyOf(stacks);
    }
}

package dev.ae2lattice.client;

import dev.ae2lattice.net.ProviderNetwork.Location;
import dev.ae2lattice.net.ProviderNetwork.Request;
import dev.ae2lattice.net.ProviderNetwork.Result;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import org.junit.Test;

import static org.junit.Assert.*;

public class ProviderHighlightTest {
    @Test
    public void staleReplyCannotHighlightOrCloseAnotherJob() {
        var model = new TreeModel();
        model.hasJob = true;
        model.jobUid = 20;
        var request = new Request(2, 20, 3);
        var data = Result.error(request, "empty");
        assertTrue(ClientFeatures.currentProviderReply(model, request, data));
        assertFalse(ClientFeatures.currentProviderReply(model, new Request(3, 20, 3), data));
        assertFalse(ClientFeatures.currentProviderReply(model, new Request(2, 20, -1), data));
        assertFalse(ClientFeatures.currentProviderReply(model, null, data));
        model.jobUid = 21;
        assertFalse(ClientFeatures.currentProviderReply(model, request, data));
        model.jobUid = 20;
        model.hasJob = false;
        assertFalse(ClientFeatures.currentProviderReply(model, request, data));
    }

    @Test
    public void cablePartsHighlightTheCorrectFaceAndBlocksKeepTheFullOutline() {
        var dim = ResourceLocation.parse("minecraft:overworld");
        var pos = new BlockPos(-4, 64, 10);
        var full = new AABB(pos);
        assertEquals(full, Highlighter.bounds(new Location(dim, pos, null)));
        for (var face : Direction.values()) {
            var box = Highlighter.bounds(new Location(dim, pos, face));
            var center = full.getCenter().add(face.getStepX() * .375, face.getStepY() * .375, face.getStepZ() * .375);
            assertEquals(center, box.getCenter());
            assertFalse(box.intersects(Highlighter.bounds(new Location(dim, pos, face.getOpposite()))));
        }
    }
}

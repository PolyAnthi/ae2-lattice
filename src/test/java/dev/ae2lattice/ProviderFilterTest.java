package dev.ae2lattice;

import java.util.EnumSet;
import appeng.api.stacks.AEItemKey;
import appeng.helpers.patternprovider.PatternProviderLogic;
import appeng.helpers.patternprovider.PatternProviderLogicHost;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.junit.Test;
import static org.junit.Assert.*;

public class ProviderFilterTest {
    @Test
    public void oldServerProviderIconsAreRecognisedWithoutDiscardingProcessingBlocks() {
        for (String id : new String[] { "ae2:pattern_provider", "ae2:cable_pattern_provider",
                "expatternprovider:ex_pattern_provider", "expatternprovider:ex_pattern_provider_part" }) {
            assertTrue(id, ProviderFilter.isProviderItemId(new ResourceLocation(id)));
        }
        for (String id : new String[] { "ae2:molecular_assembler", "expatternprovider:ex_molecular_assembler",
                "expatternprovider:assembler_matrix_core", "gtceu:me_pattern_buffer", "gtceu:mv_mixer",
                "another_mod:pattern_provider" }) {
            assertFalse(id, ProviderFilter.isProviderItemId(new ResourceLocation(id)));
        }
    }

    @Test
    public void serverIdentifiesProviderHostsWithoutCallingIntoTheWorld() {
        var provider = new PatternProviderLogicHost() {
            public PatternProviderLogic getLogic() { throw new AssertionError(); }
            public BlockEntity getBlockEntity() { throw new AssertionError(); }
            public EnumSet<Direction> getTargets() { throw new AssertionError(); }
            public void saveChanges() { throw new AssertionError(); }
            public AEItemKey getTerminalIcon() { throw new AssertionError(); }
            public ItemStack getMainMenuIcon() { throw new AssertionError(); }
        };
        assertTrue(ProviderFilter.isProviderHost(provider));
        assertFalse(ProviderFilter.isProviderHost(new Object()));
        assertFalse(ProviderFilter.isProviderHost(null));
        assertFalse(ProviderFilter.isProviderIcon(null));
    }
}

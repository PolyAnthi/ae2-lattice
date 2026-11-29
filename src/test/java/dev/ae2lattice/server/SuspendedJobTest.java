package dev.ae2lattice.server;

import net.minecraft.nbt.CompoundTag;
import org.junit.Test;
import static org.junit.Assert.*;

public class SuspendedJobTest {
    @Test
    public void suspensionRoundTripsOnlyInsideLatticeTracking() {
        var job = new JobTrack(null);
        job.suspended = true;
        var data = job.writeTag();
        assertEquals(1, data.getInt("version"));
        var restored = new JobTrack(null);
        restored.readTag(data, null);
        assertTrue(restored.suspended);
        restored.suspended = false;
        var resumed = new JobTrack(null);
        resumed.readTag(restored.writeTag(), null);
        assertFalse(resumed.suspended);
    }
    @Test
    public void olderAndAbsentTrackingStartUnsuspended() {
        var legacy = new CompoundTag();
        legacy.putInt("version", 1);
        var restored = new JobTrack(null);
        restored.readTag(legacy, null);
        assertFalse(restored.suspended);
        restored.readTag(new CompoundTag(), null);
        assertFalse(restored.suspended);
    }
}

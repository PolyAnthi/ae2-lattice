package dev.ae2lattice.client;

import java.nio.file.Files;

import com.electronwill.nightconfig.core.file.CommentedFileConfig;
import dev.ae2lattice.LatticeConfig;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.*;

public class UpdateNoticeTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    @After public void unloadConfig() { LatticeConfig.CLIENT_SPEC.setConfig(null); }

    @Test
    public void disconnectedAndPreviousServerChecksCannotConsumeTheNotice() {
        var state = new UpdateNoticeState();
        long first = state.joined();
        state.left();
        assertFalse(state.show(first, "1.0.6"));
        long second = state.joined();
        assertFalse(state.show(first, "1.0.6"));
        assertTrue(state.show(second, "1.0.6"));
    }

    @Test
    public void reconnectsDoNotRepeatVersionButLaterReleaseCanBeShown() {
        var state = new UpdateNoticeState();
        assertTrue(state.show(state.joined(), "1.0.6"));
        state.left();
        long rejoined = state.joined();
        assertFalse(state.show(rejoined, "1.0.6"));
        assertTrue(state.show(rejoined, "1.0.7"));
    }

    @Test
    public void oldClientConfigDefaultsToNoticeAndOptOutPersists() throws Exception {
        var path = temp.newFile("client.toml").toPath();
        Files.writeString(path, "[view]\nanimations = false\n");
        try (var config = CommentedFileConfig.builder(path).sync().build()) {
            config.load();
            LatticeConfig.CLIENT_SPEC.setConfig(config);
            assertTrue(LatticeConfig.UPDATE_NOTICE.get());
            assertFalse(LatticeConfig.ANIMATIONS.get());
            LatticeConfig.UPDATE_NOTICE.set(false);
            LatticeConfig.UPDATE_NOTICE.save();
        }
        LatticeConfig.CLIENT_SPEC.setConfig(null);
        try (var config = CommentedFileConfig.builder(path).sync().build()) {
            config.load();
            LatticeConfig.CLIENT_SPEC.setConfig(config);
            assertFalse(LatticeConfig.UPDATE_NOTICE.get());
        }
    }
}

package dev.ae2lattice;

import java.nio.file.Files;
import com.electronwill.nightconfig.core.file.CommentedFileConfig;
import dev.ae2lattice.LatticeConfig.Theme;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.*;

public class ThemeConfigTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();

    @After
    public void unloadConfig() { LatticeConfig.CLIENT_SPEC.setConfig(null); }

    @Test
    public void previousClientConfigKeepsItsSettingsAndDefaultsToClassic() throws Exception {
        var file = temp.newFile("client.toml").toPath();
        Files.writeString(file, "[view]\ndefaultView = \"GRID\"\nlastViewWasTree = false\nanimations = false\n");
        try (var config = CommentedFileConfig.builder(file).sync().build()) {
            config.load();
            LatticeConfig.CLIENT_SPEC.setConfig(config);
            assertEquals(Theme.CLASSIC, LatticeConfig.THEME.get());
            assertEquals(LatticeConfig.DefaultView.GRID, LatticeConfig.DEFAULT_VIEW.get());
            assertFalse(LatticeConfig.LAST_VIEW_TREE.get());
            assertFalse(LatticeConfig.ANIMATIONS.get());
            assertTrue(LatticeConfig.SIMPLIFY_ZOOMED_OUT.get());
            assertEquals(8765, LatticeConfig.WEB_PORT.get().intValue());
        }
    }

    @Test
    public void toolbarCyclesAllThemesAndSavesEachSelectionAcrossReloads() throws Exception {
        var file = temp.newFile("client.toml").toPath();
        for (var expected : new Theme[] { Theme.DRACULA, Theme.NORD, Theme.CLASSIC }) {
            try (var config = CommentedFileConfig.builder(file).sync().build()) {
                config.load();
                LatticeConfig.CLIENT_SPEC.setConfig(config);
                LatticeConfig.cycleTheme();
                assertEquals(expected, LatticeConfig.THEME.get());
            }
            LatticeConfig.CLIENT_SPEC.setConfig(null);
            try (var reloaded = CommentedFileConfig.builder(file).sync().build()) {
                reloaded.load();
                LatticeConfig.CLIENT_SPEC.setConfig(reloaded);
                assertEquals(expected, LatticeConfig.THEME.get());
            }
        }
    }

    @Test
    public void unrecognisedThemeFallsBackToClassic() throws Exception {
        var file = temp.newFile("client.toml").toPath();
        Files.writeString(file, "[view]\ntheme = \"FUTURE_THEME\"\n");
        try (var config = CommentedFileConfig.builder(file).sync().build()) {
            config.load();
            LatticeConfig.CLIENT_SPEC.setConfig(config);
            assertEquals(Theme.CLASSIC, LatticeConfig.THEME.get());
        }
    }
}

package dev.ae2lattice.client;

import java.nio.file.Files;
import java.util.Map;

import com.electronwill.nightconfig.core.file.CommentedFileConfig;
import dev.ae2lattice.LatticeConfig;
import dev.ae2lattice.update.ReleaseCheck;
import net.minecraft.network.chat.ClickEvent;
import net.minecraftforge.network.ConnectionData;
import org.apache.commons.lang3.tuple.Pair;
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
    public void serverNoticesAreIndependentOfClientNoticesAndScopedToServerAndVersions() {
        var state = new UpdateNoticeState();
        long session = state.joined();
        assertTrue(state.show(session, "1.0.6"));
        assertTrue(state.showServer(session, "server-a:25565", "1.0.1", "1.0.6"));
        state.left();
        session = state.joined();
        assertFalse(state.showServer(session, "server-a:25565", "1.0.1", "1.0.6"));
        assertTrue(state.showServer(session, "server-b:25565", "1.0.1", "1.0.6"));
        assertTrue(state.showServer(session, "server-a:25565", "1.0.4", "1.0.6"));
        assertTrue(state.showServer(session, "server-a:25565", "1.0.4", "1.0.7"));
    }

    @Test
    public void lateServerChecksCannotShowOnAnotherServerOrConsumeAFutureNotice() {
        var state = new UpdateNoticeState();
        long first = state.joined();
        state.left();
        assertFalse(state.showServer(first, "server-a", "1.0.1", "1.0.6"));
        long second = state.joined();
        assertFalse(state.showServer(first, "server-a", "1.0.1", "1.0.6"));
        assertTrue(state.showServer(second, "server-a", "1.0.1", "1.0.6"));
    }

    @Test
    public void oldServerVersionComesFromExistingForgeMetadataWithoutNewLatticePackets() throws Exception {
        // Forge has sent name/version pairs during login since before the delivered Lattice builds.
        var oldServer = connectionData(Map.of("ae2lattice", Pair.of("Lattice", "1.0.1")));
        assertEquals("1.0.1", ClientUpdateNotice.serverVersion(oldServer));
        var newServer = connectionData(Map.of("ae2lattice", Pair.of("Lattice", "1.0.6")));
        assertEquals("1.0.6", ClientUpdateNotice.serverVersion(newServer));
        assertEquals("1.0.1", ClientUpdateNotice.serverVersion(oldServer));
    }

    @Test
    public void absentModVanillaAndOldHandshakesWithoutVersionsStayOptional() throws Exception {
        assertNull(ClientUpdateNotice.serverVersion(null));
        assertNull(ClientUpdateNotice.serverVersion(connectionData(Map.of())));
        assertNull(ClientUpdateNotice.serverVersion(connectionData(Map.of("ae2", Pair.of("AE2", "15.5.4")))));
        assertNull(ClientUpdateNotice.serverVersion(connectionData(Map.of("ae2lattice", Pair.of("", "")))));
    }

    @Test
    public void serverMessageNamesTheInstalledServerVersionAndKeepsTrustedDownloadLink() {
        var notice = ClientUpdateNotice.notice(true, "1.0.1", "1.0.6");
        assertEquals("[Lattice] Server Lattice is outdated: 1.0.1 → 1.0.6. [Download]", notice.getString());
        var link = notice.getSiblings().get(0).getStyle().getClickEvent();
        assertNotNull(link);
        assertEquals(ClickEvent.Action.OPEN_URL, link.getAction());
        assertEquals(ReleaseCheck.RELEASES_URL, link.getValue());
        assertEquals("[Lattice] Update available: 1.0.5 → 1.0.6. [Download]",
                ClientUpdateNotice.notice(false, "1.0.5", "1.0.6").getString());
    }

    private static ConnectionData connectionData(Map<String, Pair<String, String>> mods) throws Exception {
        var constructor = ConnectionData.class.getDeclaredConstructor(Map.class, Map.class);
        constructor.setAccessible(true);
        return constructor.newInstance(mods, Map.of());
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

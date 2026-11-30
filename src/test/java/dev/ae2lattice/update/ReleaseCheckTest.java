package dev.ae2lattice.update;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.Test;

import static org.junit.Assert.*;

public class ReleaseCheckTest {
    @Test
    public void joinsShareAsyncMetadataCheckWithoutFetchingJarAndRefreshAfterTwoHours() throws Exception {
        var tasks = new ArrayDeque<Runnable>();
        var clock = new AtomicLong();
        var requests = new AtomicInteger();
        var metadata = UpdateTest.metadata(UpdateTest.release("1.0.5", UpdateTest.jar("1.0.5", "9", "1.20.1")));
        var checker = new ReleaseCheck((uri, limit) -> {
            assertEquals("Notices must never request the JAR", UpdateDownload.RELEASES, uri);
            requests.incrementAndGet();
            return metadata;
        }, tasks::add, clock::get);
        var first = checker.check("1.0.4");
        assertFalse(first.isDone());
        assertEquals(0, requests.get());
        assertSame(first, checker.check("1.0.4"));
        tasks.remove().run();
        assertEquals("1.0.5", first.join().orElseThrow());
        clock.set(TimeUnit.HOURS.toNanos(2) - 1);
        assertSame(first, checker.check("1.0.4"));
        clock.incrementAndGet();
        var refreshed = checker.check("1.0.4");
        assertNotSame(first, refreshed);
        tasks.remove().run();
        assertEquals(2, requests.get());
        assertEquals("1.0.5", refreshed.join().orElseThrow());
    }

    @Test
    public void offlineChecksAreSilentCachedAndRetryAfterTwoHours() {
        var clock = new AtomicLong();
        var requests = new AtomicInteger();
        var checker = new ReleaseCheck((uri, limit) -> {
            requests.incrementAndGet();
            throw new IOException("offline");
        }, Runnable::run, clock::get);
        assertTrue(checker.check("1.0.4").join().isEmpty());
        assertTrue(checker.check("1.0.4").join().isEmpty());
        assertEquals(1, requests.get());
        clock.set(TimeUnit.HOURS.toNanos(2));
        assertTrue(checker.check("1.0.4").join().isEmpty());
        assertEquals(2, requests.get());
    }

    @Test
    public void currentAndDevelopmentVersionsDoNotProduceNotices() throws Exception {
        var requests = new AtomicInteger();
        var metadata = UpdateTest.metadata(UpdateTest.release("1.0.5", UpdateTest.jar("1.0.5", "9", "1.20.1")));
        var checker = new ReleaseCheck((uri, limit) -> { requests.incrementAndGet(); return metadata; }, Runnable::run, () -> 0);
        assertTrue(checker.check("1.0.5-dev").join().isEmpty());
        assertEquals(0, requests.get());
        assertTrue(checker.check("1.0.5").join().isEmpty());
        assertTrue(checker.check("1.0.6").join().isEmpty());
        var malformed = new ReleaseCheck((uri, limit) -> "unavailable".getBytes(StandardCharsets.UTF_8), Runnable::run, () -> 0);
        assertTrue(malformed.check("1.0.4").join().isEmpty());
    }
}

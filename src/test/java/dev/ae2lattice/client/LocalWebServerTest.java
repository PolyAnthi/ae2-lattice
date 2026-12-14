package dev.ae2lattice.client;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import org.junit.Test;

import static org.junit.Assert.*;

public class LocalWebServerTest {
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();

    private HttpResponse<String> request(URI link, String path, String method, String token, String origin)
            throws Exception {
        var request = HttpRequest.newBuilder(link.resolve(path)).timeout(Duration.ofSeconds(3))
                .method(method, HttpRequest.BodyPublishers.noBody());
        if (token != null) request.header("Authorization", "Bearer " + token);
        if (origin != null) request.header("Origin", origin);
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    public void servesOnlyBundledAssetsAndPrivateReadOnlySnapshots() throws Exception {
        try (var server = new LocalWebServer(0)) {
            var link = server.link();
            assertEquals("127.0.0.1", link.getHost());
            String token = link.getFragment();
            assertNotNull(token);
            for (String path : new String[] { "/", "/dashboard.js", "/dashboard.css", "/logo.png",
                    "/WhoThsFont-Regular.ttf", "/OFL.txt" }) {
                var response = request(link, path, "GET", null, null);
                assertEquals(200, response.statusCode());
                assertFalse(response.body().isBlank());
                assertFalse(response.body().contains(token));
                assertTrue(response.headers().firstValue("Content-Security-Policy").orElseThrow()
                        .contains("frame-ancestors 'none'"));
            }
            assertEquals(404, request(link, "/META-INF/mods.toml", "GET", token, null).statusCode());
            String api = "/api/status";
            server.publish("{\"state\":\"idle\"}");
            assertEquals(403, request(link, api, "GET", null, null).statusCode());
            assertEquals(403, request(link, api, "GET", "wrong", null).statusCode());
            assertEquals(403, request(link, api, "GET", token, "https://example.org").statusCode());
            assertEquals(405, request(link, api, "POST", token, null).statusCode());
            assertFalse(server.hasViewer());
            var first = request(link, api, "GET", token, "http://" + link.getAuthority());
            assertEquals(200, first.statusCode());
            assertTrue(server.hasViewer());
            assertEquals("{\"state\":\"idle\"}", first.body());
            assertEquals("no-store", first.headers().firstValue("Cache-Control").orElseThrow());
            assertTrue(first.headers().firstValue("Access-Control-Allow-Origin").isEmpty());
            server.publish("{\"state\":\"closed\"}");
            assertEquals("{\"state\":\"closed\"}", request(link, api, "GET", token, null).body());
        }
    }

    @Test
    public void cpuSelectionRequiresThePrivateLinkAndOnlyQueuesTheMostRecentClick() throws Exception {
        try (var server = new LocalWebServer(0)) {
            var link = server.link();
            var token = link.getFragment();
            var path = "/api/cpu/17/2";
            assertEquals(405, request(link, path, "GET", token, null).statusCode());
            assertEquals(403, request(link, path, "POST", null, null).statusCode());
            assertEquals(403, request(link, path, "POST", "wrong", null).statusCode());
            assertEquals(403, request(link, path, "POST", token, "https://example.org").statusCode());
            assertEquals(400, request(link, "/api/cpu/17/9999999999", "POST", token, null).statusCode());
            assertEquals(405, request(link, "/api/cpu/17/-1", "POST", token, null).statusCode());
            assertNull(server.takeSelection());
            assertEquals(202, request(link, path, "POST", token, "http://" + link.getAuthority()).statusCode());
            assertEquals(202, request(link, "/api/cpu/17/3", "POST", token, null).statusCode());
            assertEquals(new LocalWebServer.Selection(17, 3), server.takeSelection());
            assertNull(server.takeSelection());
        }
    }

    @Test
    public void rejectsAnUnrelatedHostEvenWithTheCorrectToken() throws Exception {
        try (var server = new LocalWebServer(0); var socket = new Socket()) {
            var link = server.link();
            socket.connect(new InetSocketAddress(link.getHost(), link.getPort()), 3000);
            socket.setSoTimeout(3000);
            String request = "GET /api/status HTTP/1.1\r\nHost: example.org\r\nAuthorization: Bearer "
                    + link.getFragment() + "\r\nConnection: close\r\n\r\n";
            socket.getOutputStream().write(request.getBytes(StandardCharsets.US_ASCII));
            assertTrue(new String(socket.getInputStream().readNBytes(12), StandardCharsets.US_ASCII)
                    .startsWith("HTTP/1.1 403"));
        }
    }

    @Test
    public void shutdownReleasesPortAndInvalidatesThePreviousSession() throws Exception {
        URI link;
        try (var server = new LocalWebServer(0)) {
            link = server.link();
            assertThrows(IOException.class, () -> new LocalWebServer(link.getPort()).close());
        }
        try (var next = new LocalWebServer(link.getPort())) {
            assertNotEquals(link, next.link());
            assertEquals(403, request(link, "/api/status", "GET", link.getFragment(), null).statusCode());
        }
    }
}

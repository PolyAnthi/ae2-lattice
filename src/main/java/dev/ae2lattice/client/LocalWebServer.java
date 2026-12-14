package dev.ae2lattice.client;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/** No game objects on the HTTP thread. A click can only request a different monitored CPU. */
final class LocalWebServer implements AutoCloseable {
    record Selection(int session, int serial) {}
    private static final Pattern SELECT = Pattern.compile("/api/cpu/([1-9][0-9]{0,9})/([1-9][0-9]{0,9})");
    private final AtomicReference<Selection> selection = new AtomicReference<>();
    private record Asset(String type, byte[] bytes) {
        static Asset read(String type, String path) throws IOException {
            try (var stream = LocalWebServer.class.getResourceAsStream(path)) {
                if (stream == null) throw new IOException("Missing web resource " + path);
                return new Asset(type, stream.readAllBytes());
            }
        }
    }

    private static final String HOST = "127.0.0.1";
    private static final String JSON = "application/json; charset=utf-8";
    private static final Asset WAITING = new Asset(JSON, "{\"state\":\"waiting\"}".getBytes(StandardCharsets.UTF_8));
    private final Map<String, Asset> files;
    private final HttpServer server;
    private final String authority;
    private final String token = UUID.randomUUID().toString();
    private volatile long lastPoll = System.nanoTime() - TimeUnit.SECONDS.toNanos(10);
    private volatile Asset snapshot = WAITING;
    private volatile long published;

    LocalWebServer(int port) throws IOException {
        files = Map.of(
                "/", Asset.read("text/html; charset=utf-8", "/ae2lattice-web/index.html"),
                "/dashboard.css", Asset.read("text/css; charset=utf-8", "/ae2lattice-web/dashboard.css"),
                "/dashboard.js", Asset.read("text/javascript; charset=utf-8", "/ae2lattice-web/dashboard.js"),
                "/WhoThsFont-Regular.ttf", Asset.read("font/ttf", "/ae2lattice-web/WhoThsFont-Regular.ttf"),
                "/OFL.txt", Asset.read("text/plain; charset=utf-8", "/ae2lattice-web/OFL.txt"),
                "/logo.png", Asset.read("image/png", "/lattice_logo.png"));
        server = HttpServer.create(new InetSocketAddress(HOST, port), 8);
        int boundPort = server.getAddress().getPort();
        authority = boundPort == 80 ? HOST : HOST + ":" + boundPort;
        server.createContext("/", this::handle);
        server.start();
    }

    // A fragment stays out of HTTP request URLs and is never sent to the server as a referrer.
    URI link() {
        return URI.create("http://" + authority + "/#" + token);
    }

    boolean hasViewer() {
        return System.nanoTime() - lastPoll < TimeUnit.SECONDS.toNanos(3);
    }

    Selection takeSelection() {
        return selection.getAndSet(null);
    }

    void publish(String json) {
        snapshot = new Asset(JSON, json.getBytes(StandardCharsets.UTF_8));
        published = System.nanoTime();
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            var response = exchange.getResponseHeaders();
            response.set("Cache-Control", "no-store");
            response.set("Referrer-Policy", "no-referrer");
            response.set("X-Content-Type-Options", "nosniff");
            response.set("Cross-Origin-Resource-Policy", "same-origin");
            response.set("Content-Security-Policy", "default-src 'self'; img-src 'self' data:; object-src 'none'; "
                    + "base-uri 'none'; frame-ancestors 'none'; form-action 'none'");
            var headers = exchange.getRequestHeaders();
            String origin = headers.getFirst("Origin");
            if (!authority.equals(headers.getFirst("Host"))
                    || (origin != null && !origin.equals("http://" + authority))) {
                exchange.sendResponseHeaders(403, -1);
                return;
            }
            String path = exchange.getRequestURI().getRawPath();
            var select = SELECT.matcher(path);
            boolean changing = select.matches();
            String method = changing ? "POST" : "GET";
            if (!method.equals(exchange.getRequestMethod())) {
                response.set("Allow", method);
                exchange.sendResponseHeaders(405, -1);
                return;
            }
            Asset asset = files.get(path);
            if (changing || "/api/status".equals(path)) {
                if (!("Bearer " + token).equals(headers.getFirst("Authorization"))) {
                    exchange.sendResponseHeaders(403, -1);
                    return;
                }
                if (changing) {
                    try {
                        selection.set(new Selection(Integer.parseInt(select.group(1)), Integer.parseInt(select.group(2))));
                        exchange.sendResponseHeaders(202, -1);
                    } catch (NumberFormatException invalid) {
                        exchange.sendResponseHeaders(400, -1);
                    }
                    return;
                }
                lastPoll = System.nanoTime();
                // For example, a paused single-player client can stop ticking while HTTP still works.
                asset = lastPoll - published < TimeUnit.SECONDS.toNanos(5) ? snapshot : WAITING;
            }
            if (asset == null) {
                exchange.sendResponseHeaders(404, -1);
                return;
            }
            response.set("Content-Type", asset.type());
            exchange.sendResponseHeaders(200, asset.bytes().length);
            exchange.getResponseBody().write(asset.bytes());
        }
    }

    @Override
    public void close() {
        snapshot = WAITING;
        selection.set(null);
        server.stop(0);
    }
}

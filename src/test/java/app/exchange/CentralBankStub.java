package app.exchange;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

/** Answers in place of the European Central Bank. Out of order until it has something to publish. */
public final class CentralBankStub {

    private final HttpServer server;

    private final AtomicInteger requests = new AtomicInteger();

    private volatile String file;

    /** The file with the last 90 days. */
    private volatile String recent;

    private volatile boolean silent;

    public CentralBankStub() {
        try {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.createContext("/stats/eurofxref/eurofxref-daily.xml", exchange -> {
            requests.incrementAndGet();
            answer(exchange, file);
        });
        server.createContext("/stats/eurofxref/eurofxref-hist-90d.xml", exchange -> answer(exchange, recent));
        server.start();
    }

    private void answer(HttpExchange exchange, String file) throws IOException {
        if (silent) {
            // The connection stays open, and nothing ever comes
            return;
        }
        byte[] body = (file == null ? "Service unavailable" : file).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "text/xml");
        exchange.sendResponseHeaders(file == null ? 503 : 200, body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }

    public void publish(String newFile) {
        silent = false;
        file = newFile;
    }

    /** @param newFile null if it cannot be loaded */
    public void publishRecent(String newFile) {
        recent = newFile;
    }

    public void stopAnswering() {
        silent = true;
    }

    public String getUrl() {
        return "http://localhost:" + server.getAddress().getPort();
    }

    public int getRequests() {
        return requests.get();
    }

    public void close() {
        server.stop(0);
    }
}

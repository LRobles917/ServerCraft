package io.github.lrobles917.servercraft.download;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * A tiny HTTP server for tests, on a loopback port: records every request (method,
 * path, {@code x-api-key} header) and answers from a responder function. JDK-only, no
 * extra module needed. Each request is answered and the connection closed.
 */
public final class FakeHttpServer implements AutoCloseable {

    /**
     * One request as the server saw it.
     *
     * @param method the HTTP method
     * @param path   the path with query string, e.g. {@code /v1/mods/1/files/2}
     * @param apiKey the {@code x-api-key} header's value, or null when absent
     * @param head   the whole request as sent, for checking what it gives away
     */
    public record RecordedRequest(String method, String path, String apiKey, String head) {
    }

    /**
     * One answer the server sends.
     *
     * @param statusCode the HTTP status
     * @param contentType the {@code Content-Type}
     * @param body        the bytes to send
     * @param location    where a redirect points, or null for no {@code Location} header
     */
    public record Response(int statusCode, String contentType, byte[] body, String location) {

        public Response(final int statusCode, final String contentType, final byte[] body) {
            this(statusCode, contentType, body, null);
        }

        public static Response createRedirect(final String location) {
            return new Response(302, "text/plain", new byte[0], location);
        }
    }

    /**
     * Answers one request.
     */
    public interface Responder {
        Response respond(RecordedRequest request);
    }

    private final ServerSocket serverSocket;
    private final Responder responder;
    private final List<RecordedRequest> recordedRequests = new CopyOnWriteArrayList<>();
    private final Thread acceptThread;

    public FakeHttpServer(final Responder responder) throws IOException {
        this.responder = Objects.requireNonNull(responder, "responder");
        this.serverSocket = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        this.acceptThread = Thread.ofVirtual().start(this::acceptLoop);
    }

    /**
     * @return the base URI to point a client at
     */
    public URI getBaseUri() {
        return URI.create("http://127.0.0.1:" + serverSocket.getLocalPort());
    }

    /**
     * @return every request the server has answered, in order
     */
    public List<RecordedRequest> getRecordedRequests() {
        return new ArrayList<>(recordedRequests);
    }

    @Override
    public void close() throws IOException {
        serverSocket.close();
    }

    private void acceptLoop() {
        while (!serverSocket.isClosed()) {
            try (Socket connection = serverSocket.accept()) {
                handleConnection(connection);
            } catch (final IOException connectionFailure) {
                // The socket closed, or one client hung up; either way, keep serving.
            }
        }
    }

    private void handleConnection(final Socket connection) throws IOException {
        final RecordedRequest request = readRequest(connection.getInputStream());
        recordedRequests.add(request);
        final Response response = responder.respond(request);
        final byte[] body = response.body();
        final String responseHead = "HTTP/1.1 " + response.statusCode() + " "
                + reasonPhrase(response.statusCode()) + "\r\n"
                + "Content-Type: " + response.contentType() + "\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + (response.location() == null ? "" : "Location: " + response.location() + "\r\n")
                + "Connection: close\r\n"
                + "\r\n";
        final OutputStream output = connection.getOutputStream();
        output.write(responseHead.getBytes(StandardCharsets.US_ASCII));
        output.write(body);
        output.flush();
    }

    private static RecordedRequest readRequest(final InputStream input) throws IOException {
        final ByteArrayOutputStream requestBytes = new ByteArrayOutputStream();
        int firstTailByte = -1;
        int secondTailByte = -1;
        int thirdTailByte = -1;
        int fourthTailByte;
        while ((fourthTailByte = input.read()) != -1) {
            requestBytes.write(fourthTailByte);
            if (firstTailByte == '\r' && secondTailByte == '\n'
                    && thirdTailByte == '\r' && fourthTailByte == '\n') {
                break;
            }
            firstTailByte = secondTailByte;
            secondTailByte = thirdTailByte;
            thirdTailByte = fourthTailByte;
        }
        final String requestText = requestBytes.toString(StandardCharsets.US_ASCII);
        final String[] requestLines = requestText.split("\r\n");
        final String[] requestLineParts = requestLines.length == 0
                ? new String[0]
                : requestLines[0].split(" ");
        final String method = requestLineParts.length > 0 ? requestLineParts[0] : "";
        final String path = requestLineParts.length > 1 ? requestLineParts[1] : "";
        String apiKey = null;
        for (final String headerLine : requestLines) {
            if (headerLine.regionMatches(true, 0, "x-api-key:", 0, "x-api-key:".length())) {
                apiKey = headerLine.substring("x-api-key:".length()).trim();
            }
        }
        return new RecordedRequest(method, path, apiKey, requestText);
    }

    private static String reasonPhrase(final int statusCode) {
        return switch (statusCode) {
            case 200 -> "OK";
            case 302 -> "Found";
            case 403 -> "Forbidden";
            case 404 -> "Not Found";
            default -> "Status";
        };
    }
}

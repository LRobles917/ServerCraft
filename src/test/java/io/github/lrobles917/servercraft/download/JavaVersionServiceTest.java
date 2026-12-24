package io.github.lrobles917.servercraft.download;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;

import io.github.lrobles917.servercraft.core.OperationResult;
import org.junit.jupiter.api.Test;

/**
 * {@link JavaVersionService} against a fake of Mojang's version list.
 */
class JavaVersionServiceTest {

    private static final String VERSION_LIST = """
            {"latest": {"release": "1.21.1"}, "versions": [
              {"id": "1.21.1", "type": "release", "url": "/v1/packages/abc/1.21.1.json"},
              {"id": "1.2.5", "type": "release", "url": "/v1/packages/def/1.2.5.json"}
            ]}
            """;

    private static FakeHttpServer.Response respondAsMojang(final FakeHttpServer.RecordedRequest request) {
        return switch (request.path()) {
            case "/list.json" -> jsonResponse(VERSION_LIST);
            case "/v1/packages/abc/1.21.1.json" -> jsonResponse(
                    "{\"id\": \"1.21.1\", \"javaVersion\": {\"component\": \"java-runtime-delta\", \"majorVersion\": 21}}");
            case "/v1/packages/def/1.2.5.json" -> jsonResponse("{\"id\": \"1.2.5\"}");
            default -> new FakeHttpServer.Response(404, "text/plain", new byte[0]);
        };
    }

    private static FakeHttpServer.Response jsonResponse(final String json) {
        return new FakeHttpServer.Response(200, "application/json", json.getBytes(StandardCharsets.UTF_8));
    }

    private static OperationResult<Integer> findJavaVersion(final String minecraftVersion) throws IOException {
        try (FakeHttpServer server = new FakeHttpServer(JavaVersionServiceTest::respondAsMojang)) {
            final OperationResult<Integer> javaResult =
                    new JavaVersionService(server.getBaseUri().resolve("/list.json")).findJavaVersion(minecraftVersion);
            server.getRecordedRequests().forEach(request -> assertNull(request.apiKey()));
            return javaResult;
        }
    }

    @Test
    void theVersionMojangRecordsIsTheAnswer() throws IOException {
        assertEquals(21, findJavaVersion("1.21.1").getValue());
    }

    @Test
    void aVersionFromBeforeMojangRecordedJavaNeedsJava8() throws IOException {
        assertEquals(8, findJavaVersion("1.2.5").getValue());
    }

    @Test
    void anUnknownMinecraftVersionIsAReadableError() throws IOException {
        final OperationResult<Integer> javaResult = findJavaVersion("9.9.9");

        assertTrue(javaResult.isFailure());
        assertEquals("Unknown Minecraft version", javaResult.getError().getErrorTitle());
        assertTrue(javaResult.getError().getErrorMessage().contains("9.9.9"));
    }

    @Test
    void anUnreachableListIsAReadableError() {
        final OperationResult<Integer> javaResult =
                new JavaVersionService(URI.create("http://127.0.0.1:1/list.json")).findJavaVersion("1.21.1");

        assertTrue(javaResult.isFailure());
        assertEquals("Java version not found", javaResult.getError().getErrorTitle());
    }
}

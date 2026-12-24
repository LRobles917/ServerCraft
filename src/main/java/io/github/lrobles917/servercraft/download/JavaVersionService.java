package io.github.lrobles917.servercraft.download;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.core.UserFacingError;
import io.github.lrobles917.servercraft.json.JsonArray;
import io.github.lrobles917.servercraft.json.JsonNumber;
import io.github.lrobles917.servercraft.json.JsonObject;
import io.github.lrobles917.servercraft.json.JsonParser;
import io.github.lrobles917.servercraft.json.JsonString;
import io.github.lrobles917.servercraft.json.JsonSyntaxException;

/**
 * Finds the Java version a Minecraft version needs, from Mojang's own version list. The
 * wrong Java stops a server from starting, and each new Minecraft can need a newer one, so
 * ServerCraft asks instead of keeping a table that goes out of date.
 *
 * <p>This is asked once, when a pack is chosen. The answer is part of the
 * {@code PackDefinition}, so starting the server later needs no connection.
 */
public final class JavaVersionService implements Service {

    /**
     * Mojang's list of every Minecraft version, each with the address of its details.
     */
    public static final URI DEFAULT_VERSION_LIST =
            URI.create("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json");

    /**
     * What Minecraft ran on before Mojang started recording it.
     */
    static final int OLDEST_JAVA_VERSION = 8;

    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);

    private final URI versionListAddress;
    private final HttpClient httpClient;

    /**
     * Asks Mojang.
     */
    public JavaVersionService() {
        this(DEFAULT_VERSION_LIST);
    }

    /**
     * @param versionListAddress the version list's address, injectable so tests can point
     *                           at a fake
     */
    public JavaVersionService(final URI versionListAddress) {
        this.versionListAddress = Objects.requireNonNull(versionListAddress, "versionListAddress");
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(REQUEST_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    /**
     * @param minecraftVersion a Minecraft version, e.g. "1.21.1"
     * @return the major Java version it needs, e.g. 21, or a readable error; never throws
     */
    public OperationResult<Integer> findJavaVersion(final String minecraftVersion) {
        Objects.requireNonNull(minecraftVersion, "minecraftVersion");
        return fetchJsonObject(versionListAddress)
                .flatMap(versionList -> findVersionAddress(versionList, minecraftVersion))
                .flatMap(this::fetchJsonObject)
                .map(JavaVersionService::readJavaVersion);
    }

    private OperationResult<URI> findVersionAddress(final JsonObject versionList, final String minecraftVersion) {
        if (versionList.getValue("versions").orElse(null) instanceof JsonArray versions) {
            final Optional<URI> versionAddress = versions.values().stream()
                    .filter(JsonObject.class::isInstance)
                    .map(JsonObject.class::cast)
                    .filter(version -> readString(version, "id").equals(Optional.of(minecraftVersion)))
                    .findFirst()
                    .flatMap(version -> readString(version, "url"))
                    .map(versionListAddress::resolve);
            if (versionAddress.isPresent()) {
                return OperationResult.success(versionAddress.get());
            }
        }
        return OperationResult.failure(new UserFacingError(
                "Unknown Minecraft version",
                "Mojang's list has no Minecraft " + minecraftVersion + ".",
                versionListAddress.toString(),
                "Check the pack's Minecraft version."));
    }

    private static int readJavaVersion(final JsonObject versionDetails) {
        return versionDetails.getValue("javaVersion")
                .filter(JsonObject.class::isInstance)
                .flatMap(javaVersion -> ((JsonObject) javaVersion).getValue("majorVersion"))
                .filter(JsonNumber.class::isInstance)
                .map(majorVersion -> ((JsonNumber) majorVersion).intValue())
                .orElse(OLDEST_JAVA_VERSION);
    }

    private OperationResult<JsonObject> fetchJsonObject(final URI address) {
        final HttpRequest request = HttpRequest.newBuilder()
                .uri(address)
                .timeout(REQUEST_TIMEOUT)
                .header("Accept", "application/json")
                .GET()
                .build();
        final HttpResponse<String> response;
        try {
            response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (final IOException connectionException) {
            return OperationResult.failure(createLookupError(connectionException.toString()));
        } catch (final InterruptedException interruptedRequest) {
            Thread.currentThread().interrupt();
            return OperationResult.failure(createLookupError(interruptedRequest.toString()));
        }
        if (response.statusCode() != 200) {
            return OperationResult.failure(createLookupError(
                    address + " answered HTTP " + response.statusCode()));
        }
        try {
            return JsonParser.parse(response.body()) instanceof JsonObject answer
                    ? OperationResult.success(answer)
                    : OperationResult.failure(createLookupError(address + " is not a JSON object"));
        } catch (final JsonSyntaxException syntaxException) {
            return OperationResult.failure(createLookupError(address + ": " + syntaxException.getMessage()));
        }
    }

    private static Optional<String> readString(final JsonObject object, final String name) {
        return object.getValue(name)
                .filter(JsonString.class::isInstance)
                .map(value -> ((JsonString) value).value());
    }

    private static UserFacingError createLookupError(final String technicalDetail) {
        return new UserFacingError(
                "Java version not found",
                "ServerCraft could not ask Mojang which Java version this Minecraft needs.",
                technicalDetail,
                "Check the internet connection, then try again.");
    }
}

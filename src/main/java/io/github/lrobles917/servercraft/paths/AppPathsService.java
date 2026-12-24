package io.github.lrobles917.servercraft.paths;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.core.UserFacingError;

/**
 * The per-OS locations of ServerCraft's config, data, cache and log directories, so no
 * path is hardcoded to Linux and the launcher runs the same on Windows and macOS (#11):
 *
 * <ul>
 *   <li>Linux: {@code $XDG_CONFIG_HOME}, {@code $XDG_DATA_HOME}, {@code $XDG_CACHE_HOME}
 *       and {@code $XDG_STATE_HOME}, each resolved against {@code ~/.config},
 *       {@code ~/.local/share}, {@code ~/.cache} and {@code ~/.local/state} when unset,
 *       all under {@code servercraft}.</li>
 *   <li>Windows: {@code %APPDATA%\ServerCraft} for config, data and logs;
 *       {@code %LOCALAPPDATA%\ServerCraft\cache} for the cache.</li>
 *   <li>macOS: {@code ~/Library/Application Support/ServerCraft} for config and data,
 *       {@code ~/Library/Caches/servercraft} for the cache and
 *       {@code ~/Library/Logs/ServerCraft} for the log.</li>
 * </ul>
 *
 * <p>Constructed from an injected environment, OS name and home directory, so the layout
 * is unit tested headless; {@link #forCurrentSystem()} reads the real one.
 */
public final class AppPathsService implements Service {

    private final Path configDirectory;
    private final Path dataDirectory;
    private final Path cacheDirectory;
    private final Path logDirectory;

    /**
     * @param environment         the process environment, normally {@code System.getenv()}
     * @param operatingSystemName {@code System.getProperty("os.name")}; "Windows", "Mac OS X", "Linux"
     * @param userHome            the user's home directory
     */
    public AppPathsService(
            final Map<String, String> environment,
            final String operatingSystemName,
            final Path userHome) {
        Objects.requireNonNull(environment, "environment");
        Objects.requireNonNull(operatingSystemName, "operatingSystemName");
        Objects.requireNonNull(userHome, "userHome");
        final String operatingSystem = operatingSystemName.toLowerCase(Locale.ROOT);
        if (operatingSystem.contains("win")) {
            final Path roamingDirectory = resolveDirectory(
                    environment, "APPDATA", userHome.resolve("AppData").resolve("Roaming"));
            final Path localDirectory = resolveDirectory(
                    environment, "LOCALAPPDATA", userHome.resolve("AppData").resolve("Local"));
            this.configDirectory = roamingDirectory.resolve("ServerCraft");
            this.dataDirectory = roamingDirectory.resolve("ServerCraft");
            this.cacheDirectory = localDirectory.resolve("ServerCraft").resolve("cache");
            this.logDirectory = roamingDirectory.resolve("ServerCraft").resolve("logs");
        } else if (operatingSystem.contains("mac") || operatingSystem.contains("darwin")) {
            this.configDirectory = userHome.resolve("Library").resolve("Application Support")
                    .resolve("ServerCraft");
            this.dataDirectory = configDirectory;
            this.cacheDirectory = userHome.resolve("Library").resolve("Caches").resolve("servercraft");
            this.logDirectory = userHome.resolve("Library").resolve("Logs").resolve("ServerCraft");
        } else {
            this.configDirectory = resolveDirectory(
                    environment, "XDG_CONFIG_HOME", userHome.resolve(".config")).resolve("servercraft");
            this.dataDirectory = resolveDirectory(
                    environment, "XDG_DATA_HOME", userHome.resolve(".local").resolve("share"))
                    .resolve("servercraft");
            this.cacheDirectory = resolveDirectory(
                    environment, "XDG_CACHE_HOME", userHome.resolve(".cache")).resolve("servercraft");
            this.logDirectory = resolveDirectory(
                    environment, "XDG_STATE_HOME", userHome.resolve(".local").resolve("state"))
                    .resolve("servercraft");
        }
    }

    /**
     * @return the paths for the machine this process runs on
     */
    public static AppPathsService forCurrentSystem() {
        return new AppPathsService(
                System.getenv(),
                System.getProperty("os.name", ""),
                Path.of(System.getProperty("user.home")));
    }

    /**
     * @return where settings files live (the saved servers and the preferences)
     */
    public Path getConfigDirectory() {
        return configDirectory;
    }

    /**
     * @return where the server's runtime state lives: the generated {@code compose.yaml},
     *         {@code .env}, {@code data/} and {@code backups/} once #4 writes them
     */
    public Path getDataDirectory() {
        return dataDirectory;
    }

    /**
     * @return where downloadable files live, e.g. the server-files zip from #4
     */
    public Path getCacheDirectory() {
        return cacheDirectory;
    }

    /**
     * @return the directory {@code servercraft.log} is written to
     */
    public Path getLogDirectory() {
        return logDirectory;
    }

    /**
     * @return the launcher's log file
     */
    public Path getLogFile() {
        return logDirectory.resolve("servercraft.log");
    }

    /**
     * Creates the directories that must exist before anything can be written to them.
     * Only call this when writing is actually needed; reading paths never requires it.
     *
     * @return success, or an error telling the user which location could not be created
     */
    public OperationResult<Void> ensureDirectories() {
        try {
            Files.createDirectories(configDirectory);
            Files.createDirectories(dataDirectory);
            Files.createDirectories(cacheDirectory);
            Files.createDirectories(logDirectory);
            return OperationResult.success(null);
        } catch (final IOException | SecurityException directoryException) {
            return OperationResult.failure(new UserFacingError(
                    "Cannot create ServerCraft folders",
                    "ServerCraft could not create its config, data, cache or log folders.",
                    directoryException.toString(),
                    "Check that your home folder is writable, then start ServerCraft again."));
        }
    }

    private static Path resolveDirectory(
            final Map<String, String> environment, final String variableName, final Path fallback) {
        final String variableValue = environment.getOrDefault(variableName, "");
        return variableValue.isBlank() ? fallback : Path.of(variableValue);
    }
}

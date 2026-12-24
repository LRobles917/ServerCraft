package io.github.lrobles917.servercraft.update;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import io.github.lrobles917.servercraft.ServerCraftMain;
import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.core.UserFacingError;

/**
 * Knows which version of ServerCraft is running. The build writes it into
 * {@code version.txt} from the version in {@code build.gradle.kts}, the only place it is
 * set.
 */
public final class AppVersionService implements Service {

    private static final String VERSION_RESOURCE = "version.txt";

    /**
     * @return the running version, or a readable error; never throws
     */
    public OperationResult<AppVersion> readCurrentVersion() {
        try (InputStream versionStream = ServerCraftMain.class.getResourceAsStream(VERSION_RESOURCE)) {
            if (versionStream == null) {
                return OperationResult.failure(unknownVersionError("version.txt is missing"));
            }
            final String versionText = new String(versionStream.readAllBytes(), StandardCharsets.UTF_8).trim();
            return AppVersion.parse(versionText)
                    .map(OperationResult::success)
                    .orElseGet(() -> OperationResult.failure(unknownVersionError("version.txt says: " + versionText)));
        } catch (final IOException readException) {
            return OperationResult.failure(unknownVersionError(readException.toString()));
        }
    }

    private static UserFacingError unknownVersionError(final String technicalDetail) {
        return new UserFacingError(
                "ServerCraft doesn't know its version",
                "ServerCraft could not read its own version, so it can't tell whether an update is newer.",
                technicalDetail,
                "Install ServerCraft again from its releases page.");
    }
}

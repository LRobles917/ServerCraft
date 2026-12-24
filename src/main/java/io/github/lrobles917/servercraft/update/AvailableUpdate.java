package io.github.lrobles917.servercraft.update;

import java.net.URI;
import java.util.Objects;
import java.util.Optional;

/**
 * A newer release than the running one, and how this computer can get it.
 *
 * @param version        the new version
 * @param releasePageUrl its page on GitHub, with the release notes
 * @param installMethod  how this copy is updated
 * @param installer      the file to install, or empty when the update is done by hand
 */
public record AvailableUpdate(
        AppVersion version, URI releasePageUrl, InstallMethod installMethod, Optional<ReleaseFile> installer) {

    public AvailableUpdate {
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(releasePageUrl, "releasePageUrl");
        Objects.requireNonNull(installMethod, "installMethod");
        Objects.requireNonNull(installer, "installer");
    }

    /**
     * @return true when ServerCraft can install it; false when it can only open the page
     */
    public boolean isInstallable() {
        return installer.isPresent();
    }
}

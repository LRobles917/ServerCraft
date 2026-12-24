package io.github.lrobles917.servercraft.update;

/**
 * How this copy of ServerCraft was installed, which decides how it is updated.
 */
public enum InstallMethod {

    /** The Windows {@code .msi}, installed for one user without admin rights. */
    WINDOWS_INSTALLER("windows-x64.msi"),

    /** The {@code .rpm}, updated with {@code dnf}. */
    RPM_PACKAGE("linux-x86_64.rpm"),

    /** The {@code .deb}, updated with {@code apt-get}. */
    DEB_PACKAGE("linux-amd64.deb"),

    /**
     * Anything ServerCraft doesn't update itself: a Mac, a source checkout, another kind
     * of Linux. The release page is offered instead.
     */
    BY_HAND("");

    private final String installerFileSuffix;

    InstallMethod(final String installerFileSuffix) {
        this.installerFileSuffix = installerFileSuffix;
    }

    /**
     * @param version a published version
     * @return the name {@code packageInstaller} gives that version's installer
     */
    public String getInstallerFileName(final AppVersion version) {
        return "ServerCraft-" + version + "-" + installerFileSuffix;
    }
}

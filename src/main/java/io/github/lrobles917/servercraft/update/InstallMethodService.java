package io.github.lrobles917.servercraft.update;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.runtime.CommandOutput;
import io.github.lrobles917.servercraft.runtime.CommandRunner;

/**
 * Finds out how this copy of ServerCraft was installed. On Linux the package manager is
 * asked who owns the running app, so a copy that was only unpacked somewhere, or run from
 * a source checkout, is never replaced.
 */
public final class InstallMethodService implements Service {

    private static final Duration COMMAND_TIMEOUT = Duration.ofSeconds(20);
    /** The installers are only built for this architecture (Java's name for x86-64). */
    private static final String INSTALLER_ARCHITECTURE = "amd64";

    private final String operatingSystemName;
    private final String architectureName;
    private final Optional<Path> packagedAppPath;
    private final CommandRunner commandRunner;

    /**
     * @param operatingSystemName {@code System.getProperty("os.name")}
     * @param architectureName    {@code System.getProperty("os.arch")}
     * @param packagedAppPath     the installed app's binary, or empty when ServerCraft was
     *                            not opened through one
     * @param commandRunner       asks the package manager
     */
    public InstallMethodService(
            final String operatingSystemName,
            final String architectureName,
            final Optional<Path> packagedAppPath,
            final CommandRunner commandRunner) {
        this.operatingSystemName = Objects.requireNonNull(operatingSystemName, "operatingSystemName");
        this.architectureName = Objects.requireNonNull(architectureName, "architectureName");
        this.packagedAppPath = Objects.requireNonNull(packagedAppPath, "packagedAppPath");
        this.commandRunner = Objects.requireNonNull(commandRunner, "commandRunner");
    }

    /**
     * @return how this copy is updated; {@link InstallMethod#BY_HAND} when in doubt
     */
    public InstallMethod detectInstallMethod() {
        if (packagedAppPath.isEmpty() || !architectureName.equals(INSTALLER_ARCHITECTURE)) {
            return InstallMethod.BY_HAND;
        }
        final String operatingSystem = operatingSystemName.toLowerCase(Locale.ROOT);
        if (operatingSystem.startsWith("windows")) {
            return InstallMethod.WINDOWS_INSTALLER;
        }
        if (!operatingSystem.contains("linux")) {
            return InstallMethod.BY_HAND;
        }
        final String appPath = packagedAppPath.get().toString();
        if (isSuccessful("rpm", "-qf", appPath) && isSuccessful("dnf", "--version")) {
            return InstallMethod.RPM_PACKAGE;
        }
        if (isSuccessful("dpkg", "-S", appPath) && isSuccessful("apt-get", "--version")) {
            return InstallMethod.DEB_PACKAGE;
        }
        return InstallMethod.BY_HAND;
    }

    private boolean isSuccessful(final String... command) {
        final OperationResult<CommandOutput> commandResult = commandRunner.run(COMMAND_TIMEOUT, List.of(command));
        return commandResult.isSuccess() && commandResult.getValue().exitCode() == 0;
    }
}

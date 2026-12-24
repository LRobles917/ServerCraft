package io.github.lrobles917.servercraft.update;

import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleConsumer;

import io.github.lrobles917.servercraft.boot.BootStartService;
import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.core.UserFacingError;
import io.github.lrobles917.servercraft.paths.AppPathsService;
import io.github.lrobles917.servercraft.runtime.CommandRunner;

/**
 * Everything about updating ServerCraft that the window and {@code --headless update}
 * share: look for a newer release, download and verify its installer, install it, and
 * open the new version. Every call blocks, so the window makes them off its own thread.
 */
public final class UpdateService implements Service {

    private static final String UPDATES_DIRECTORY_NAME = "updates";

    private final AppVersionService versionService;
    private final InstallMethodService installMethodService;
    private final UpdateCheckService checkService;
    private final UpdateDownloadService downloadService;
    private final UpdateInstallService installService;
    private final ApplicationReopenService reopenService;

    /**
     * @param versionService       knows the running version
     * @param installMethodService knows how this copy was installed
     * @param checkService         asks GitHub for the latest release
     * @param downloadService      downloads and verifies an installer
     * @param installService       runs it
     * @param reopenService        opens the new version on Linux
     */
    public UpdateService(
            final AppVersionService versionService,
            final InstallMethodService installMethodService,
            final UpdateCheckService checkService,
            final UpdateDownloadService downloadService,
            final UpdateInstallService installService,
            final ApplicationReopenService reopenService) {
        this.versionService = Objects.requireNonNull(versionService, "versionService");
        this.installMethodService = Objects.requireNonNull(installMethodService, "installMethodService");
        this.checkService = Objects.requireNonNull(checkService, "checkService");
        this.downloadService = Objects.requireNonNull(downloadService, "downloadService");
        this.installService = Objects.requireNonNull(installService, "installService");
        this.reopenService = Objects.requireNonNull(reopenService, "reopenService");
    }

    /**
     * @param appPaths      the per-OS paths; downloads go into the cache folder
     * @param environment   the process environment
     * @param commandRunner runs the package manager
     * @return the service for the copy of ServerCraft that is running
     */
    public static UpdateService forCurrentSystem(
            final AppPathsService appPaths,
            final Map<String, String> environment,
            final CommandRunner commandRunner) {
        final Optional<Path> packagedAppPath =
                Optional.ofNullable(System.getProperty(BootStartService.PACKAGED_APP_PATH_PROPERTY))
                        .filter(appPath -> !appPath.isBlank())
                        .map(Path::of);
        final Path updatesDirectory = appPaths.getCacheDirectory().resolve(UPDATES_DIRECTORY_NAME);
        final UpdateSource updateSource = UpdateSource.fromEnvironment(environment);
        return new UpdateService(
                new AppVersionService(),
                new InstallMethodService(System.getProperty("os.name", ""), System.getProperty("os.arch", ""),
                        packagedAppPath, commandRunner),
                new UpdateCheckService(updateSource),
                new UpdateDownloadService(updateSource, updatesDirectory),
                new UpdateInstallService(updatesDirectory, packagedAppPath,
                        System.getProperty("user.name", "").equals("root"), commandRunner, ProcessBuilder::start),
                new ApplicationReopenService(packagedAppPath, ProcessBuilder::start));
    }

    /**
     * @return the running version, or a readable error
     */
    public OperationResult<AppVersion> readCurrentVersion() {
        return versionService.readCurrentVersion();
    }

    /**
     * @return a newer release, empty when this is the newest, or a readable error
     */
    public OperationResult<Optional<AvailableUpdate>> findUpdate() {
        return versionService.readCurrentVersion().flatMap(currentVersion ->
                checkService.findUpdate(currentVersion, installMethodService.detectInstallMethod()));
    }

    /**
     * @param update           an installable update
     * @param progressListener receives how much has arrived, from 0 to 1, on this thread
     * @param isCancelled      asked regularly; true stops the download
     * @return the verified installer, or a readable error
     */
    public OperationResult<Path> downloadUpdate(
            final AvailableUpdate update,
            final DoubleConsumer progressListener,
            final BooleanSupplier isCancelled) {
        return downloadService.downloadInstaller(
                update.version(), update.installer().orElseThrow(), progressListener, isCancelled);
    }

    /**
     * @param update           the update the installer belongs to
     * @param installerFile    the verified installer
     * @param reopenAfterwards true when the window should come back with the new version
     * @return where the update stands, or a readable error
     */
    public OperationResult<InstallOutcome> installUpdate(
            final AvailableUpdate update, final Path installerFile, final boolean reopenAfterwards) {
        if (reopenAfterwards && update.installMethod() != InstallMethod.WINDOWS_INSTALLER) {
            reopenService.prepareToReopen();
        }
        return installService.installUpdate(update.installMethod(), installerFile, reopenAfterwards);
    }

    /**
     * Opens the version that was just installed; the caller closes this one right after.
     *
     * @return success, or a readable error
     */
    public OperationResult<Void> reopenApplication() {
        return reopenService.reopenApplication();
    }

    /**
     * @return why the last Windows update failed, told once; empty when it didn't
     */
    public Optional<UserFacingError> takeLastInstallProblem() {
        return installService.takeLastInstallProblem();
    }
}

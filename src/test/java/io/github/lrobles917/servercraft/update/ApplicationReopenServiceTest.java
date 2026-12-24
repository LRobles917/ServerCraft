package io.github.lrobles917.servercraft.update;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link ApplicationReopenService} with a small script standing in for ServerCraft. Only
 * Linux reopens this way; Windows leaves it to the install script.
 */
@DisabledOnOs(OS.WINDOWS)
class ApplicationReopenServiceTest {

    @TempDir
    Path installDirectory;

    private final AtomicReference<Process> startedShell = new AtomicReference<>();

    private ApplicationReopenService serviceFor(final Path openedMarker) throws Exception {
        final Path appScript = installDirectory.resolve("Server Craft");
        Files.writeString(appScript, "#!/bin/sh\necho opened > '" + openedMarker + "'\n");
        Files.setPosixFilePermissions(appScript, PosixFilePermissions.fromString("rwxr-xr-x"));
        return new ApplicationReopenService(Optional.of(appScript), processBuilder -> {
            startedShell.set(processBuilder.start());
            return startedShell.get();
        });
    }

    @Test
    void theNewVersionOpensWhenAsked() throws Exception {
        final Path openedMarker = installDirectory.resolve("opened.txt");
        final ApplicationReopenService service = serviceFor(openedMarker);

        service.prepareToReopen();
        assertTrue(service.reopenApplication().isSuccess());

        assertTrue(startedShell.get().waitFor(10, TimeUnit.SECONDS));
        assertEquals("opened\n", Files.readString(openedMarker));
    }

    @Test
    void closingServerCraftWithoutRestartingOpensNothing() throws Exception {
        final Path openedMarker = installDirectory.resolve("opened.txt");
        serviceFor(openedMarker).prepareToReopen();

        // What the system does when ServerCraft ends.
        startedShell.get().getOutputStream().close();

        assertTrue(startedShell.get().waitFor(10, TimeUnit.SECONDS));
        assertFalse(Files.exists(openedMarker));
    }

    @Test
    void withoutPreparationItSaysToReopenByHand() throws Exception {
        assertTrue(serviceFor(installDirectory.resolve("opened.txt")).reopenApplication()
                .getError().getSuggestedAction().contains("open it again"));
    }
}
